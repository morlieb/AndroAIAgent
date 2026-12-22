package de.androaiagent.app.core.inference

interface NativeTokenCallback {
    fun onToken(piece: String)
}

/**
 * JNI bridge to embedded libandroaiagent_llama.so (llama.cpp ARM64 + KleidiAI + OpenMP).
 * Gracefully marks itself unavailable under desktop JVM unit tests.
 */
object NativeLlamaBridge {
    @Volatile
    var isNativeAvailable: Boolean = false
        private set

    @Volatile
    var loadError: String = ""
        private set

    init {
        try {
            System.loadLibrary("androaiagent_llama")
            isNativeAvailable = true
        } catch (e: Throwable) {
            isNativeAvailable = false
            loadError = e.message ?: e.javaClass.simpleName
        }
    }

    external fun nativeInit(nativeLibDir: String): String

    external fun nativeLoadModel(
        modelPath: String,
        nCtx: Int,
        nThreadsDecode: Int,
        nThreadsPrefill: Int,
        flashAttn: Boolean,
        kvCacheQ8: Boolean
    ): String

    external fun nativeUnloadModel()

    external fun nativeCancel()

    external fun nativeGenerate(
        messagesJson: String,
        jsonSchema: String,
        maxTokens: Int,
        temperature: Float,
        enableThinking: Boolean,
        stopWordsJson: String,
        callback: NativeTokenCallback
    ): String

    /**
     * Runs an isolated, context-free MCP category routing call on KV-cache seq_id=1
     * without clearing or re-prefilling the main conversation on seq_id=0.
     */
    external fun nativeRouteMcp(
        messagesJson: String,
        jsonSchema: String,
        maxTokens: Int
    ): String

    external fun nativeBenchmark(pp: Int, tg: Int): String

    external fun nativeSystemInfo(): String
}
