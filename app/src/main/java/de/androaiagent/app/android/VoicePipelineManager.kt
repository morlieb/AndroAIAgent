package de.androaiagent.app.android

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import de.androaiagent.app.core.voice.SpeechTextSanitizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

data class VoiceState(
    val isListening: Boolean = false,
    val partialTranscript: String = "",
    val rmsDb: Float = 0f,
    val isSpeaking: Boolean = false,
    val handsFreeActive: Boolean = false,
    val offlineSttActive: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Optimized on-device voice pipeline for AndroAIAgent:
 * - Main-thread SpeechRecognizer with inline partials, RMS meter, and barge-in cancellation
 * - API 33+ on-device recognizer with automatic single fallback to standard recognizer
 * - AudioFocus ducking + chunked UtteranceProgressListener TTS for smooth hands-free loops
 */
class VoicePipelineManager(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _state = MutableStateFlow(VoiceState())
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    private var recognizer: SpeechRecognizer? = null
    private var triedOnlineFallback = false
    private var activeLang = "de"
    private var activePreferOffline = true
    private var activeOnFinal: ((String) -> Unit)? = null
    private var activeOnFallbackIntentNeeded: (() -> Unit)? = null

    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    @Volatile private var activeSpeakSessionId: String? = null
    private val remainingChunks = AtomicInteger(0)
    @Volatile private var activeOnSpeakFinished: (() -> Unit)? = null
    private var pendingSpeakAction: (() -> Unit)? = null
    private var focusRequest: AudioFocusRequest? = null

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun setHandsFreeActive(active: Boolean) {
        _state.update { it.copy(handsFreeActive = active, errorMessage = if (active) null else it.errorMessage) }
        if (!active) {
            stopListening()
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun startListening(
        lang: String,
        preferOffline: Boolean = true,
        onFinal: (String) -> Unit,
        onFallbackIntentNeeded: () -> Unit = {}
    ) {
        mainHandler.post {
            if (!hasMicPermission()) {
                _state.update {
                    it.copy(
                        isListening = false,
                        errorMessage = if (lang == "en") "Microphone permission required." else "Mikrofon-Berechtigung fehlt."
                    )
                }
                return@post
            }
            // Barge-in: immediately interrupt ongoing TTS when the user starts speaking
            stopSpeakingInternal()

            activeLang = lang
            activePreferOffline = preferOffline
            activeOnFinal = onFinal
            activeOnFallbackIntentNeeded = onFallbackIntentNeeded
            triedOnlineFallback = false

            startRecognizerInternal(useOnDevice = preferOffline && supportsOnDeviceStt())
        }
    }

    private fun supportsOnDeviceStt(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    private fun startRecognizerInternal(useOnDevice: Boolean) {
        destroyRecognizerLocked()
        val sr = runCatching {
            if (useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else if (SpeechRecognizer.isRecognitionAvailable(context)) {
                SpeechRecognizer.createSpeechRecognizer(context)
            } else {
                null
            }
        }.getOrNull()

        if (sr == null) {
            if (useOnDevice && !triedOnlineFallback) {
                triedOnlineFallback = true
                startRecognizerInternal(useOnDevice = false)
                return
            }
            _state.update {
                it.copy(
                    isListening = false,
                    offlineSttActive = false,
                    errorMessage = if (activeLang == "en") "Inline STT unavailable — opening system dialog." else "Inline-STT nicht verfügbar — öffne System-Dialog."
                )
            }
            activeOnFallbackIntentNeeded?.invoke()
            return
        }

        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _state.update {
                    it.copy(
                        isListening = true,
                        partialTranscript = "",
                        rmsDb = 0f,
                        offlineSttActive = useOnDevice,
                        errorMessage = null
                    )
                }
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                _state.update { it.copy(rmsDb = normalized) }
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                _state.update { it.copy(rmsDb = 0f) }
            }

            override fun onError(error: Int) {
                // Retry once online if on-device recognizer lacks a language pack or fails
                val retryOnline = useOnDevice && !triedOnlineFallback && error in setOf(
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_SERVER,
                    SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
                    SpeechRecognizer.ERROR_CLIENT,
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                )
                if (retryOnline) {
                    triedOnlineFallback = true
                    mainHandler.post { startRecognizerInternal(useOnDevice = false) }
                    return
                }

                val isSilentNoMatch = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                val msg = if (isSilentNoMatch) null else errorText(error, activeLang)
                destroyRecognizerLocked()
                _state.update {
                    it.copy(
                        isListening = false,
                        partialTranscript = "",
                        rmsDb = 0f,
                        offlineSttActive = false,
                        errorMessage = msg
                    )
                }
                if (error == SpeechRecognizer.ERROR_CLIENT && !useOnDevice) {
                    activeOnFallbackIntentNeeded?.invoke()
                }
            }

            override fun onResults(results: Bundle?) {
                val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                val cb = activeOnFinal
                destroyRecognizerLocked()
                _state.update {
                    it.copy(
                        isListening = false,
                        partialTranscript = "",
                        rmsDb = 0f,
                        offlineSttActive = false,
                        errorMessage = null
                    )
                }
                if (best.isNotEmpty()) {
                    if (SpeechTextSanitizer.isVoiceStopPhrase(best)) {
                        _state.update { it.copy(handsFreeActive = false) }
                    } else {
                        cb?.invoke(best)
                    }
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isNotEmpty()) {
                    _state.update { it.copy(partialTranscript = partial) }
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val localeTag = if (activeLang == "en") "en-US" else "de-DE"
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, activePreferOffline)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
        }
        runCatching {
            sr.startListening(intent)
        }.onFailure {
            destroyRecognizerLocked()
            if (useOnDevice && !triedOnlineFallback) {
                triedOnlineFallback = true
                startRecognizerInternal(useOnDevice = false)
            } else {
                _state.update {
                    it.copy(
                        isListening = false,
                        offlineSttActive = false,
                        errorMessage = if (activeLang == "en") "Could not start voice input." else "Spracheingabe konnte nicht gestartet werden."
                    )
                }
                activeOnFallbackIntentNeeded?.invoke()
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            runCatching { recognizer?.stopListening() }
            destroyRecognizerLocked()
            _state.update {
                it.copy(
                    isListening = false,
                    partialTranscript = "",
                    rmsDb = 0f,
                    offlineSttActive = false
                )
            }
        }
    }

    private fun destroyRecognizerLocked() {
        val sr = recognizer ?: return
        recognizer = null
        runCatching { sr.cancel() }
        runCatching { sr.destroy() }
    }

    fun speak(
        text: String,
        lang: String,
        speechRate: Float = 1.05f,
        onFinished: (() -> Unit)? = null
    ) {
        val cleaned = SpeechTextSanitizer.cleanForSpeech(text, lang)
        val chunks = SpeechTextSanitizer.splitIntoChunks(cleaned, maxChunkChars = 280)
        if (chunks.isEmpty()) {
            onFinished?.invoke()
            return
        }
        val clampedRate = speechRate.coerceIn(0.75f, 1.50f)
        mainHandler.post {
            stopSpeakingInternal()
            val runSpeak = {
                executeSpeakLocked(chunks, lang, clampedRate, onFinished)
            }
            if (tts != null && ttsReady) {
                runSpeak()
            } else {
                pendingSpeakAction = runSpeak
                initTtsLocked()
            }
        }
    }

    private fun initTtsLocked() {
        if (tts != null) return
        val newTts = TextToSpeech(context.applicationContext) { status ->
            mainHandler.post {
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            if (utteranceId?.startsWith(activeSpeakSessionId ?: "#") == true) {
                                _state.update { it.copy(isSpeaking = true) }
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            handleUtteranceEnd(utteranceId, completedNormally = true)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            handleUtteranceEnd(utteranceId, completedNormally = false)
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            handleUtteranceEnd(utteranceId, completedNormally = false)
                        }
                    })
                    val pending = pendingSpeakAction
                    pendingSpeakAction = null
                    pending?.invoke()
                } else {
                    ttsReady = false
                    pendingSpeakAction = null
                    _state.update {
                        it.copy(
                            isSpeaking = false,
                            errorMessage = if (activeLang == "en") "TTS engine unavailable." else "Sprachausgabe nicht verfügbar."
                        )
                    }
                }
            }
        }
        tts = newTts
    }

    private fun executeSpeakLocked(
        chunks: List<String>,
        lang: String,
        speechRate: Float,
        onFinished: (() -> Unit)?
    ) {
        val engine = tts ?: run {
            onFinished?.invoke()
            return
        }
        val locale = if (lang == "en") Locale.US else Locale.GERMANY
        engine.language = locale
        engine.setSpeechRate(speechRate)
        engine.setPitch(1.0f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
        }
        requestAudioFocus()
        val sessionId = "aaa_${UUID.randomUUID().toString().take(8)}_"
        activeSpeakSessionId = sessionId
        activeOnSpeakFinished = onFinished
        remainingChunks.set(chunks.size)
        _state.update { it.copy(isSpeaking = true, errorMessage = null) }

        chunks.forEachIndexed { idx, chunk ->
            val mode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            engine.speak(chunk, mode, null, "${sessionId}$idx")
        }
    }

    private fun handleUtteranceEnd(utteranceId: String?, completedNormally: Boolean) {
        val sid = activeSpeakSessionId ?: return
        if (utteranceId == null || !utteranceId.startsWith(sid)) return
        val left = remainingChunks.decrementAndGet()
        if (left <= 0) {
            mainHandler.post {
                if (activeSpeakSessionId != sid) return@post
                val cb = activeOnSpeakFinished
                activeSpeakSessionId = null
                activeOnSpeakFinished = null
                abandonAudioFocus()
                _state.update { it.copy(isSpeaking = false) }
                if (completedNormally) cb?.invoke()
            }
        }
    }

    fun stopSpeaking() {
        mainHandler.post { stopSpeakingInternal() }
    }

    private fun stopSpeakingInternal() {
        activeSpeakSessionId = null
        activeOnSpeakFinished = null
        pendingSpeakAction = null
        remainingChunks.set(0)
        runCatching { tts?.stop() }
        abandonAudioFocus()
        _state.update { it.copy(isSpeaking = false) }
    }

    private fun requestAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener {}
                .build()
            focusRequest = req
            runCatching { audioManager.requestAudioFocus(req) }
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { req -> runCatching { audioManager.abandonAudioFocusRequest(req) } }
            focusRequest = null
        }
    }

    fun shutdown() {
        mainHandler.post {
            stopSpeakingInternal()
            destroyRecognizerLocked()
            runCatching { tts?.shutdown() }
            tts = null
            ttsReady = false
        }
    }

    private fun errorText(code: Int, lang: String): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> if (lang == "en") "Audio recording error." else "Audio-Aufnahmefehler."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> if (lang == "en") "Microphone permission denied." else "Mikrofon-Zugriff verweigert."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            if (lang == "en") "Speech network error." else "Netzwerkfehler bei Spracherkennung."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> if (lang == "en") "Speech recognizer busy." else "Spracherkennung belegt."
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            if (lang == "en") "Offline speech pack missing." else "Offline-Sprachpaket fehlt."
        else -> if (lang == "en") "Voice input error ($code)." else "Spracheingabe-Fehler ($code)."
    }
}
