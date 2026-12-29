package com.example.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.data.ChittiMood
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

/**
 * Reliable dual-engine voice manager for Chitti:
 *
 * Output (Speaking):
 *   1. Gemini Natural Telugu TTS (`gemini-3.8-flash-lite-tts` / `gemini-3.8-flash-tts`)
 *      played directly via AudioTrack — works on every device & emulator with real Telugu!
 *   2. Automatic fallback to hardened Android TextToSpeech (AudioAttributes + installed-voice
 *      check + pending-utterance queue + te-IN -> en-IN -> default locale retry).
 *
 * Input (Listening):
 *   1. Primary: Direct `AudioRecord` 16kHz WAV capture sent straight to Gemini multimodal audio
 *      — never breaks from missing Google Speech Services or Telugu language packs!
 *   2. Optional / fallback: Hardened Android `SpeechRecognizer` on main looper.
 */
class ChittiVoiceManager(
    private val context: Context,
    private val onSpeechResult: (String) -> Unit,
    private val onAudioClipReady: (ByteArray) -> Unit,
    private val onSpeechError: (String) -> Unit
) {
    companion object {
        private const val TAG = "ChittiVoiceManager"
        private const val GOOGLE_TTS_PKG = "com.google.android.tts"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val geminiPlayer = GeminiAudioPlayer(context)

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInitRetried = false
    private var pendingDeviceSpeak: Pair<String, String>? = null
    private var speakJob: Job? = null
    private var recognizer: SpeechRecognizer? = null

    private val directRecorder = DirectAudioRecorder(
        onLevel = { level -> _rmsLevel.value = level },
        onAutoStop = { wav ->
            _isListening.value = false
            _partialTranscript.value = ""
            onAudioClipReady(wav)
        },
        onError = { msg ->
            _isListening.value = false
            _partialTranscript.value = ""
            onSpeechError(msg)
        }
    )

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isSynthesizing = MutableStateFlow(false)
    val isSynthesizing: StateFlow<Boolean> = _isSynthesizing.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _teluguVoiceAvailable = MutableStateFlow(true)
    val teluguVoiceAvailable: StateFlow<Boolean> = _teluguVoiceAvailable.asStateFlow()

    private val _activeVoiceEngine = MutableStateFlow("Gemini Telugu AI Voice")
    val activeVoiceEngine: StateFlow<String> = _activeVoiceEngine.asStateFlow()

    private var preferredRate = 1.0f
    private var preferredPitch = 1.08f
    private var preferredLangTag = "te-IN"
    private var preferredVoiceName = GeminiAudioPlayer.DEFAULT_VOICE
    private var preferredPersonalityId = "roaster"
    private var useCloudVoice = true

    init {
        initDeviceTts(enginePackage = null)
    }

    private fun initDeviceTts(enginePackage: String?) {
        try {
            val listener = TextToSpeech.OnInitListener { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    tts?.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    tts?.setSpeechRate(preferredRate)
                    tts?.setPitch(preferredPitch)
                    updateTeluguAvailability()
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                        }

                        override fun onDone(utteranceId: String?) {
                            _isSpeaking.value = false
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _isSpeaking.value = false
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            _isSpeaking.value = false
                            Log.w(TAG, "Device TTS utterance error code=$errorCode")
                        }
                    })
                    pendingDeviceSpeak?.let { (te, en) ->
                        pendingDeviceSpeak = null
                        speakWithDeviceTts(te, en)
                    }
                } else {
                    Log.w(TAG, "TTS init failed (status=$status, pkg=$enginePackage)")
                    if (!ttsInitRetried && enginePackage == null) {
                        ttsInitRetried = true
                        mainHandler.post { initDeviceTts(GOOGLE_TTS_PKG) }
                    }
                }
            }
            tts = if (enginePackage != null) {
                TextToSpeech(context.applicationContext, listener, enginePackage)
            } else {
                TextToSpeech(context.applicationContext, listener)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed creating TextToSpeech", e)
        }
    }

    private fun updateTeluguAvailability() {
        val engine = tts ?: return
        val hasInstalledTe = try {
            engine.voices?.any {
                it.locale.language.equals("te", ignoreCase = true) && !it.isNetworkConnectionRequired
            } == true || engine.isLanguageAvailable(Locale.forLanguageTag("te-IN")) >= TextToSpeech.LANG_AVAILABLE
        } catch (_: Exception) {
            false
        }
        _teluguVoiceAvailable.value = useCloudVoice || hasInstalledTe
    }

    fun updateVoiceConfig(
        langTag: String,
        rate: Float,
        pitch: Float,
        cloudVoiceEnabled: Boolean = true,
        voiceName: String = GeminiAudioPlayer.DEFAULT_VOICE,
        personalityId: String = "roaster"
    ) {
        preferredLangTag = langTag
        preferredRate = rate.coerceIn(0.6f, 1.5f)
        preferredPitch = pitch.coerceIn(0.6f, 1.5f)
        preferredVoiceName = voiceName.ifBlank { GeminiAudioPlayer.DEFAULT_VOICE }
        preferredPersonalityId = personalityId
        useCloudVoice = cloudVoiceEnabled
        _activeVoiceEngine.value = if (cloudVoiceEnabled) "Gemini AI ($preferredVoiceName)" else "Device TTS"
        updateTeluguAvailability()
        if (ttsReady) {
            tts?.setSpeechRate(preferredRate)
            tts?.setPitch(preferredPitch)
        }
    }

    fun isMediaVolumeMuted(): Boolean {
        return try {
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
        } catch (_: Exception) {
            false
        }
    }

    fun speak(
        teluguText: String,
        englishFallback: String = "",
        mood: ChittiMood = ChittiMood.HAPPY
    ) {
        val teClean = teluguText.replace("\n", " ").trim()
        val enClean = englishFallback.replace("\n", " ").trim()
        if (teClean.isEmpty() && enClean.isEmpty()) return

        if (isMediaVolumeMuted()) {
            onSpeechError("Your media volume is muted — turn up volume to hear Chitti!")
        }

        stopListening(cancelRecording = true)
        stopSpeaking()

        if (useCloudVoice) {
            speakJob = scope.launch {
                _isSynthesizing.value = true
                _activeVoiceEngine.value = "Gemini AI ($preferredVoiceName)"
                val textForCloud = teClean.ifBlank { enClean }
                val played = try {
                    geminiPlayer.synthesizeAndPlay(
                        text = textForCloud,
                        mood = mood,
                        voiceName = preferredVoiceName,
                        personalityId = preferredPersonalityId,
                        languageCode = "te-IN",
                        onStart = {
                            _isSynthesizing.value = false
                            _isSpeaking.value = true
                        },
                        onLevel = { level ->
                            _rmsLevel.value = level
                        },
                        onComplete = {
                            _isSpeaking.value = false
                            _rmsLevel.value = 0f
                        }
                    )
                } finally {
                    _isSynthesizing.value = false
                }

                if (!played) {
                    Log.w(TAG, "Falling back to device TextToSpeech")
                    _activeVoiceEngine.value = "Device TTS (fallback)"
                    speakWithDeviceTts(teClean, enClean)
                }
            }
        } else {
            speakWithDeviceTts(teClean, enClean)
        }
    }

    private fun speakWithDeviceTts(teluguText: String, englishFallback: String) {
        val engine = tts
        if (engine == null || !ttsReady) {
            pendingDeviceSpeak = teluguText to englishFallback
            if (engine == null) initDeviceTts(null)
            return
        }

        mainHandler.post {
            try {
                engine.setSpeechRate(preferredRate)
                engine.setPitch(preferredPitch)

                val teLocale = Locale.forLanguageTag("te-IN")
                val hasLocalTelugu = try {
                    val v = engine.voices?.firstOrNull {
                        it.locale.language.equals("te", ignoreCase = true) && !it.isNetworkConnectionRequired
                    }
                    if (v != null) {
                        engine.voice = v
                        true
                    } else {
                        engine.isLanguageAvailable(teLocale) >= TextToSpeech.LANG_AVAILABLE
                    }
                } catch (_: Exception) {
                    false
                }

                val textToSpeak: String
                if (hasLocalTelugu && teluguText.isNotBlank()) {
                    engine.setLanguage(teLocale)
                    textToSpeak = teluguText
                } else {
                    val enLocale = Locale.forLanguageTag("en-IN")
                    val enOk = engine.setLanguage(enLocale) >= TextToSpeech.LANG_AVAILABLE
                    if (!enOk) {
                        val usOk = engine.setLanguage(Locale.US) >= TextToSpeech.LANG_AVAILABLE
                        if (!usOk) engine.setLanguage(Locale.getDefault())
                    }
                    textToSpeak = englishFallback.ifBlank { teluguText }
                }

                if (textToSpeak.isBlank()) return@post
                val id = UUID.randomUUID().toString()
                val params = Bundle().apply {
                    putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
                }
                val result = engine.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, params, id)
                if (result == TextToSpeech.ERROR) {
                    onSpeechError("No working voice engine found on this device.")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Device TTS speak failed", e)
                onSpeechError("Could not play audio output: ${e.localizedMessage ?: "unknown error"}")
            }
        }
    }

    fun stopSpeaking() {
        speakJob?.cancel()
        speakJob = null
        _isSynthesizing.value = false
        geminiPlayer.stop()
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
        _isSpeaking.value = false
        _rmsLevel.value = 0f
    }

    /**
     * Starts listening. When [useDirectMic] is true (default), records 16kHz PCM WAV via
     * `AudioRecord` so Telugu/Telgish/English works on every device/emulator without relying
     * on broken system SpeechRecognizer packs. Tap again to stop & send!
     */
    fun startListening(langTag: String = preferredLangTag, useDirectMic: Boolean = true) {
        stopSpeaking()
        if (useDirectMic) {
            _partialTranscript.value = "Recording… tap Stop when done"
            val ok = directRecorder.start()
            _isListening.value = ok
            if (!ok) _partialTranscript.value = ""
        } else {
            startSystemSpeechRecognizer(langTag, isRetry = false)
        }
    }

    fun stopListening(cancelRecording: Boolean = false) {
        if (directRecorder.isRecording) {
            if (cancelRecording) {
                directRecorder.cancel()
                _isListening.value = false
                _partialTranscript.value = ""
            } else {
                val wav = directRecorder.stop()
                _isListening.value = false
                _partialTranscript.value = ""
                if (wav != null) {
                    onAudioClipReady(wav)
                } else {
                    onSpeechError("Recording was too short — hold or speak for a second!")
                }
            }
            return
        }

        mainHandler.post {
            try {
                recognizer?.stopListening()
            } catch (_: Exception) {
            }
            _isListening.value = false
            _rmsLevel.value = 0f
        }
    }

    private fun startSystemSpeechRecognizer(langTag: String, isRetry: Boolean) {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                Log.w(TAG, "SpeechRecognizer unavailable; falling back to Direct AudioRecord")
                startListening(langTag, useDirectMic = true)
                return@post
            }

            try {
                recognizer?.destroy()
                val sr = SpeechRecognizer.createSpeechRecognizer(context)
                recognizer = sr
                _partialTranscript.value = ""
                _rmsLevel.value = 0f

                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _isListening.value = true
                    }

                    override fun onBeginningOfSpeech() {
                        _isListening.value = true
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        _rmsLevel.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    }

                    override fun onBufferReceived(buffer: ByteArray?) = Unit

                    override fun onEndOfSpeech() {
                        _isListening.value = false
                        _rmsLevel.value = 0f
                    }

                    override fun onError(error: Int) {
                        _isListening.value = false
                        _rmsLevel.value = 0f
                        // Retry with en-IN if Telugu pack isn't installed on device
                        if (!isRetry && (error == 12 || error == 13 || error == SpeechRecognizer.ERROR_CLIENT)) {
                            Log.w(TAG, "SpeechRecognizer error=$error for $langTag, retrying with en-IN")
                            startSystemSpeechRecognizer("en-IN", isRetry = true)
                            return
                        }
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that — try speaking closer!"
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard. Tap the mic to try again."
                            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                "Network issue during speech recognition."
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                                "Microphone permission is required."
                            12, 13 -> "Telugu speech pack missing — switching to Direct Mic works best!"
                            else -> "Speech recognizer failed (code $error). Try Direct Mic mode in Studio!"
                        }
                        onSpeechError(msg)
                    }

                    override fun onResults(results: Bundle?) {
                        _isListening.value = false
                        _rmsLevel.value = 0f
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val best = matches?.firstOrNull()?.trim().orEmpty()
                        _partialTranscript.value = ""
                        if (best.isNotEmpty()) {
                            onSpeechResult(best)
                        } else {
                            onSpeechError("Didn't catch that — try again!")
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        _partialTranscript.value = matches?.firstOrNull()?.trim().orEmpty()
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, langTag)
                    putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                }
                sr.startListening(intent)
                _isListening.value = true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start SpeechRecognizer, falling back to Direct Mic", e)
                startListening(langTag, useDirectMic = true)
            }
        }
    }

    fun release() {
        stopSpeaking()
        directRecorder.cancel()
        mainHandler.post {
            try {
                recognizer?.destroy()
            } catch (_: Exception) {
            }
            recognizer = null
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {
            }
            tts = null
        }
    }
}
