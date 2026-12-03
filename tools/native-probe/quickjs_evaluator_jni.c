#define _GNU_SOURCE
#include <jni.h>
#include <signal.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>
#include <time.h>
#include "quickjs.h"

enum {
    OK, EVALUATION_ERROR, OUTPUT_LIMIT, INTERRUPTED, NO_OUTPUT,
    BAD_INPUT, BAD_JSON, TIMEOUT, CANCELLED, WORKER_DIED, BUSY,
    PROTOCOL_ERROR
};

#define SOURCE_LIMIT (8 * 1024 * 1024)
#define OUTPUT_CEILING (256 * 1024)
#define HEAP_LIMIT (64 * 1024 * 1024)
#define STACK_LIMIT (512 * 1024)

typedef struct {
    int64_t deadline_ms;
    int status;
    char *output;
    size_t length;
} Evaluation;

static int interrupt(JSContext *context, void *opaque) {
    (void)context;
    const Evaluation *job = opaque;
    struct timespec now;
    return clock_gettime(CLOCK_BOOTTIME, &now) != 0
        || (int64_t)now.tv_sec * 1000 + now.tv_nsec / 1000000 >= job->deadline_ms;
}

static JSValue log_result(JSContext *context, JSValueConst receiver, int argc, JSValueConst *argv) {
    (void)receiver;
    Evaluation *job = JS_GetContextOpaque(context);
    if (job->status != OK || job->output || argc != 1 || !JS_IsString(argv[0])) {
        if (job->status == OK) job->status = EVALUATION_ERROR;
        return JS_ThrowTypeError(context, "Expected one result string");
    }
    size_t length;
    const char *output = JS_ToCStringLen2(context, &length, argv[0], false);
    if (!output) {
        job->status = EVALUATION_ERROR;
        return JS_ThrowTypeError(context, "Could not encode result");
    }
    if (length > OUTPUT_CEILING) {
        job->status = OUTPUT_LIMIT;
    } else {
        job->output = malloc(length ? length : 1);
        if (job->output) {
            memcpy(job->output, output, length);
            job->length = length;
        } else {
            job->status = EVALUATION_ERROR;
        }
    }
    JS_FreeCString(context, output);
    return job->status == OK ? JS_UNDEFINED : JS_ThrowTypeError(context, "Result rejected");
}

static void evaluate(Evaluation *job, const char *source, size_t length) {
    JSRuntime *runtime = JS_NewRuntime();
    job->status = EVALUATION_ERROR;
    if (!runtime) return;
    JS_SetMemoryLimit(runtime, HEAP_LIMIT);
    JS_SetMaxStackSize(runtime, STACK_LIMIT);
    JS_SetInterruptHandler(runtime, interrupt, job);
    JSContext *context = JS_NewContext(runtime);
    if (context) {
        JS_SetContextOpaque(context, job);
        JSValue global = JS_GetGlobalObject(context);
        JSValue console = JS_NewObject(context);
        JSValue logger = JS_NewCFunction2(context, log_result, "log", 1, JS_CFUNC_generic, 0);
        if (!JS_IsException(console) && !JS_IsException(logger)) {
            int added = JS_SetPropertyStr(context, console, "log", logger);
            logger = JS_UNDEFINED;
            if (added > 0) {
                added = JS_SetPropertyStr(context, global, "console", console);
                console = JS_UNDEFINED;
                if (added > 0) {
                    job->status = OK;
                    JSValue value = JS_Eval(context, source, length, "<ejs>", JS_EVAL_TYPE_GLOBAL);
                    if (interrupt(context, job)) job->status = INTERRUPTED;
                    if (job->status == OK) {
                        if (JS_IsException(value)) job->status = EVALUATION_ERROR;
                        else if (!job->output) job->status = NO_OUTPUT;
                    }
                    JS_FreeValue(context, value);
                }
            }
        }
        JS_FreeValue(context, logger);
        JS_FreeValue(context, console);
        JS_FreeValue(context, global);
        JS_FreeContext(context);
    }
    JS_FreeRuntime(runtime);
}

JNIEXPORT jstring JNICALL
Java_me_ditom_downwind_probe_IsolatedEvaluatorService_nativeVersion(JNIEnv *env, jobject service) {
    (void)service;
    return (*env)->NewStringUTF(env, JS_GetVersion());
}

JNIEXPORT jboolean JNICALL
Java_me_ditom_downwind_probe_IsolatedEvaluatorService_armLimits(
    JNIEnv *env, jobject service, jint wall_ms, jint cpu_seconds
) {
    (void)env;
    (void)service;
    struct rlimit cpu = { (rlim_t)cpu_seconds, (rlim_t)cpu_seconds };
    if (setrlimit(RLIMIT_CPU, &cpu) != 0) return JNI_FALSE;
    struct sigevent event = { .sigev_notify = SIGEV_SIGNAL, .sigev_signo = SIGKILL };
    timer_t timer;
    if (timer_create(CLOCK_MONOTONIC, &event, &timer) != 0) return JNI_FALSE;
    struct itimerspec duration = { .it_value = { wall_ms / 1000, (wall_ms % 1000) * 1000000L } };
    if (timer_settime(timer, 0, &duration, NULL) == 0) return JNI_TRUE;
    timer_delete(timer);
    return JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_me_ditom_downwind_probe_IsolatedEvaluatorService_blockForWallProbe(JNIEnv *env, jobject service) {
    (void)env;
    (void)service;
    struct timespec duration = { .tv_sec = 4 };
    nanosleep(&duration, NULL);
}

JNIEXPORT jbyteArray JNICALL
Java_me_ditom_downwind_probe_IsolatedEvaluatorService_nativeEvaluate(
    JNIEnv *env, jobject service, jbyteArray input, jlong deadline_ms
) {
    (void)service;
    jsize length = (*env)->GetArrayLength(env, input);
    Evaluation job = { .deadline_ms = deadline_ms, .status = BAD_INPUT };
    if (length > 0 && length <= SOURCE_LIMIT) {
        char *source = malloc((size_t)length + 1);
        if (source) {
            (*env)->GetByteArrayRegion(env, input, 0, length, (jbyte *)source);
            if (!(*env)->ExceptionCheck(env) && !memchr(source, 0, (size_t)length)) {
                source[length] = 0;
                evaluate(&job, source, (size_t)length);
            }
            free(source);
        } else {
            job.status = EVALUATION_ERROR;
        }
    }
    size_t result_length = job.status == OK ? job.length : 0;
    jbyte code = (jbyte)job.status;
    jbyteArray result = NULL;
    if (!(*env)->ExceptionCheck(env)) {
        result = (*env)->NewByteArray(env, (jsize)result_length + 1);
        if (result) {
            (*env)->SetByteArrayRegion(env, result, 0, 1, &code);
            if (result_length) {
                (*env)->SetByteArrayRegion(env, result, 1, (jsize)result_length, (const jbyte *)job.output);
            }
        }
    }
    free(job.output);
    return result;
}
