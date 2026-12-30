package de.androaiagent.app.core.inference

interface NativeTokenCallback {
    fun onToken(piece: String)
}

/**
 * JNI bridge to embedded libandroaiagent_apex.so (Apex Infer v16 pure-C ABI).
 * Play-Store-safe ARMv8.0 baseline with runtime dotprod/i8mm dispatch + optional Vulkan 1.3 DP4A.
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
            System.loadLibrary("androaiagent_apex")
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
        kvCacheQ8: Boolean,
        doryLoops: Int,
        backendMode: String
    ): String

    external fun nativeUnloadModel()

    external fun nativeCancel()

    external fun nativeSetDoryLoops(loops: Int): String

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
