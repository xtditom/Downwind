package me.ditom.downwind.engine

/**
 * JNI entry points of the embedded CPython bridge (tools/native-probe/python_bridge.c).
 * Every call runs on [PythonEngine.worker], which owns the interpreter.
 */
internal object PythonRuntime {
    private external fun initialize(home: String): String?
    external fun runScript(script: String, argument: String, transport: EvaluationTransport? = null): String
    private external fun runTransfer(
        nativeDir: String, file: String, url: String, maxBytes: Long, scenario: String, callback: TransferPoll,
    ): String?

    val engine = PythonEngine(::initialize, ::runScript, ::runTransfer)
}
