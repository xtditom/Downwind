#define PY_SSIZE_T_CLEAN
#include <Python.h>
#include <jni.h>
#include <pthread.h>
#include <stdio.h>

typedef struct {
    JNIEnv *env;
    jobject callback;
    jmethodID method;
    /* The thread whose JNI frame owns env and callback. Several downloads may run on different threads. */
    pthread_t owner;
} IsolatedTransport;

/* The callable may survive the script, but its JNI references may not. */
static _Thread_local IsolatedTransport *active_transport;

static PyObject *evaluate_isolated(PyObject *self, PyObject *source) {
    (void)self;
    IsolatedTransport *transport = active_transport;
    if (!transport || !PyBytes_Check(source) || PyBytes_GET_SIZE(source) > 8 * 1024 * 1024) {
        PyErr_SetString(PyExc_ValueError, "Isolated evaluation requires bounded source bytes");
        return NULL;
    }
    JNIEnv *env = transport->env;
    jsize size = (jsize)PyBytes_GET_SIZE(source);
    jbyteArray input = (*env)->NewByteArray(env, size);
    jbyteArray output = NULL;
    PyObject *result = NULL;
    if (input) {
        (*env)->SetByteArrayRegion(env, input, 0, size, (const jbyte *)PyBytes_AS_STRING(source));
        if (!(*env)->ExceptionCheck(env)) {
            Py_BEGIN_ALLOW_THREADS
            output = (*env)->CallObjectMethod(env, transport->callback, transport->method, input);
            Py_END_ALLOW_THREADS
        }
        (*env)->DeleteLocalRef(env, input);
    }
    if (!(*env)->ExceptionCheck(env) && output) {
        size = (*env)->GetArrayLength(env, output);
        if (size > 0 && size <= 256 * 1024 + 1) {
            result = PyBytes_FromStringAndSize(NULL, size);
            if (result) (*env)->GetByteArrayRegion(env, output, 0, size, (jbyte *)PyBytes_AS_STRING(result));
        }
    }
    if (output) (*env)->DeleteLocalRef(env, output);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        Py_CLEAR(result);
    }
    if (!result && !PyErr_Occurred()) PyErr_SetString(PyExc_RuntimeError, "Isolated transport failed");
    return result;
}

static PyMethodDef isolated_method = { "evaluate_isolated", evaluate_isolated, METH_O, NULL };

static PyObject *poll_transfer(PyObject *self, PyObject *args) {
    long long downloaded, total;
    if (!PyArg_ParseTuple(args, "LL", &downloaded, &total)) return NULL;
    IsolatedTransport *transport = PyCapsule_GetPointer(self, "downwind.transfer");
    if (!transport) return NULL;
    /* A JNIEnv is valid on its own thread only. From any other thread this is a clean engine failure (3). */
    if (!pthread_equal(transport->owner, pthread_self())) return PyLong_FromLong(3);
    JNIEnv *env = transport->env;
    jint status;
    Py_BEGIN_ALLOW_THREADS
    status = (*env)->CallIntMethod(env, transport->callback, transport->method, (jlong)downloaded, (jlong)total);
    Py_END_ALLOW_THREADS
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        status = 3;
    }
    return PyLong_FromLong(status);
}

static PyMethodDef transfer_method = { "poll_transfer", poll_transfer, METH_VARARGS, NULL };

static PyObject *transfer_string(JNIEnv *env, jstring value) {
    const char *bytes = (*env)->GetStringUTFChars(env, value, NULL);
    if (!bytes) return NULL;
    PyObject *string = PyUnicode_DecodeFSDefault(bytes);
    (*env)->ReleaseStringUTFChars(env, value, bytes);
    return string;
}

JNIEXPORT jstring JNICALL
Java_me_ditom_downwind_engine_PythonRuntime_runTransfer(
    JNIEnv *env, jobject instance, jstring native_dir, jstring file, jstring url,
    jlong max_bytes, jstring scenario, jobject callback
) {
    (void)instance;
    jclass type = (*env)->GetObjectClass(env, callback);
    if (!type) return NULL;
    jmethodID method = (*env)->GetMethodID(env, type, "poll", "(JJ)I");
    (*env)->DeleteLocalRef(env, type);
    if (!method) return NULL;

    PyGILState_STATE gil = PyGILState_Ensure();
    IsolatedTransport bridge = { .env = env, .callback = callback, .method = method, .owner = pthread_self() };
    // The fixture and downloader call synchronously. The capsule expires before JNI returns.
    PyObject *capsule = PyCapsule_New(&bridge, "downwind.transfer", NULL);
    PyObject *poll = capsule ? PyCFunction_New(&transfer_method, capsule) : NULL;
    PyObject *args[6] = {
        transfer_string(env, native_dir), transfer_string(env, file), transfer_string(env, url),
        PyLong_FromLongLong(max_bytes), transfer_string(env, scenario), poll,
    };
    PyObject *module = PyImport_ImportModule("downwind_media");
    PyObject *run = module ? PyObject_GetAttrString(module, "run") : NULL;
    PyObject *report = NULL;
    jstring result = NULL;
    if (run && args[0] && args[1] && args[2] && args[3] && args[4] && args[5]) {
        report = PyObject_Vectorcall(run, args, 6, NULL);
        const char *json = report ? PyUnicode_AsUTF8(report) : NULL;
        if (json) result = (*env)->NewStringUTF(env, json);
    }
    if (capsule) PyCapsule_SetName(capsule, "downwind.transfer.expired");
    Py_XDECREF(report);
    Py_XDECREF(run);
    Py_XDECREF(module);
    for (size_t i = 0; i < 6; i++) Py_XDECREF(args[i]);
    Py_XDECREF(capsule);
    PyErr_Clear();
    PyGILState_Release(gil);
    return result;
}

static jstring python_error(JNIEnv *env) {
    PyObject *error = PyErr_GetRaisedException();
    PyObject *description = error ? PyObject_Str(error) : NULL;
    const char *message = description ? PyUnicode_AsUTF8(description) : NULL;
    jstring result = (*env)->NewStringUTF(env, message ? message : "Unknown Python error");
    Py_XDECREF(description);
    Py_XDECREF(error);
    PyErr_Clear();
    return result;
}

JNIEXPORT jstring JNICALL
Java_me_ditom_downwind_engine_PythonRuntime_initialize(
    JNIEnv *env, jobject instance, jstring home
) {
    (void)instance;
    const char *path = (*env)->GetStringUTFChars(env, home, NULL);
    if (!path) {
        return NULL;
    }

    PyConfig config;
    PyConfig_InitIsolatedConfig(&config);
    config.install_signal_handlers = 0;
    config.site_import = 0;
    config.write_bytecode = 0;

    PyStatus status = PyConfig_SetBytesString(&config, &config.home, path);
    (*env)->ReleaseStringUTFChars(env, home, path);
    if (!PyStatus_Exception(status)) {
        status = Py_InitializeFromConfig(&config);
    }
    if (PyStatus_Exception(status)) {
        jstring error = (*env)->NewStringUTF(env, status.err_msg ? status.err_msg : "Python initialization failed");
        PyConfig_Clear(&config);
        return error;
    }
    PyConfig_Clear(&config);
    PyEval_SaveThread();
    return NULL;
}

JNIEXPORT jstring JNICALL
Java_me_ditom_downwind_engine_PythonRuntime_runScript(
    JNIEnv *env, jobject instance, jstring script, jstring executable, jobject callback
) {
    (void)instance;
    const char *script_path = (*env)->GetStringUTFChars(env, script, NULL);
    if (!script_path) {
        return NULL;
    }
    const char *executable_path = (*env)->GetStringUTFChars(env, executable, NULL);
    if (!executable_path) {
        (*env)->ReleaseStringUTFChars(env, script, script_path);
        return NULL;
    }

    PyGILState_STATE gil = PyGILState_Ensure();
    FILE *file = fopen(script_path, "r");
    PyObject *scope = PyDict_New();
    PyObject *path = PyUnicode_DecodeFSDefault(executable_path);
    PyObject *execution = NULL;
    jstring result = NULL;
    IsolatedTransport transport = { .env = env, .callback = callback, .owner = pthread_self() };
    IsolatedTransport *previous = active_transport;
    if (callback && scope) {
        jclass type = (*env)->GetObjectClass(env, callback);
        if (type) {
            transport.method = (*env)->GetMethodID(env, type, "evaluate", "([B)[B");
            (*env)->DeleteLocalRef(env, type);
        }
        if (transport.method) {
            PyObject *function = PyCFunction_New(&isolated_method, NULL);
            if (function) {
                if (PyDict_SetItemString(scope, "evaluate_isolated", function) == 0) {
                    active_transport = &transport;
                }
                Py_DECREF(function);
            }
        }
    }
    if (!file) {
        PyErr_SetFromErrnoWithFilename(PyExc_OSError, script_path);
    } else if ((!callback || active_transport == &transport) && scope && path
               && PyDict_SetItemString(scope, "probe_executable", path) == 0) {
        execution = PyRun_FileExFlags(file, script_path, Py_file_input, scope, scope, 0, NULL);
    }
    active_transport = previous;
    if (execution) {
        PyObject *report = PyDict_GetItemString(scope, "probe_report");
        if (report) {
            const char *message = PyUnicode_AsUTF8(report);
            if (message) {
                result = (*env)->NewStringUTF(env, message);
            }
        } else {
            PyErr_SetString(PyExc_RuntimeError, "No report returned by the Python probe");
        }
    }
    if (!result && !(*env)->ExceptionCheck(env)) {
        result = python_error(env);
    }

    Py_XDECREF(execution);
    Py_XDECREF(path);
    Py_XDECREF(scope);
    if (file) {
        fclose(file);
    }
    PyGILState_Release(gil);
    (*env)->ReleaseStringUTFChars(env, executable, executable_path);
    (*env)->ReleaseStringUTFChars(env, script, script_path);
    return result;
}
