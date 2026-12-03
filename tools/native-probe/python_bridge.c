#define PY_SSIZE_T_CLEAN
#include <Python.h>
#include <jni.h>
#include <stdio.h>

typedef struct {
    JNIEnv *env;
    jobject callback;
    jmethodID method;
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
Java_me_ditom_downwind_probe_PythonProbe_initialize(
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
Java_me_ditom_downwind_probe_PythonProbe_runScript(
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
    IsolatedTransport transport = { .env = env, .callback = callback };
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
