package com.example.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.util.Log
import com.example.data.ChittiMood
import com.example.firebase.ensureFirebaseInitialized
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.SpeechMetadata
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

data class ChittiVoiceOption(
    val id: String,
    val label: String,
    val vibe: String
)

/**
 * Generates expressive, human-like Telugu/English speech via Firebase AI Logic Gemini TTS
 * (`gemini-3.1-flash-tts-preview` first, with fallback to `gemini-3.8-flash-tts` and
 * `gemini-3.8-flash-lite-tts`), and plays raw PCM/WAV audio directly through AudioTrack
 * with accurate sample-rate detection, clean tail draining, and RMS lip-sync.
 */
class GeminiAudioPlayer(private val context: Context) {
    companion object {
        private const val TAG = "GeminiAudioPlayer"
        private val TTS_MODELS = listOf(
            "gemini-3.1-flash-tts-preview",
            "gemini-3.8-flash-tts",
            "gemini-3.8-flash-lite-tts"
        )
        const val DEFAULT_VOICE = "Kore"
        private const val TTS_TIMEOUT_MS = 22_000L
        private val RATE_REGEX = Regex("rate=(\\d+)", RegexOption.IGNORE_CASE)

        val VOICE_OPTIONS: List<ChittiVoiceOption> = listOf(
            ChittiVoiceOption("Kore", "Kore", "Warm & friendly"),
            ChittiVoiceOption("Aoede", "Aoede", "Expressive & natural"),
            ChittiVoiceOption("Puck", "Puck", "Playful & witty"),
            ChittiVoiceOption("Charon", "Charon", "Calm & deep"),
            ChittiVoiceOption("Fenrir", "Fenrir", "Bold & lively")
        )
    }

    private data class SynthesizedAudio(
        val bytes: ByteArray,
        val mimeType: String
    )

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var cancelled = false

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null

    @OptIn(PublicPreviewAPI::class)
    private fun buildTtsModel(modelName: String, voiceName: String, languageCode: String) =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.AUDIO)
                speechConfig = SpeechConfig(
                    voice = Voice(voiceName.ifBlank { DEFAULT_VOICE }),
                    languageCode = languageCode
                )
            }
        )

    private fun moodAndPersonalityToStyle(mood: ChittiMood, personalityId: String): String {
        val basePersona = when (personalityId) {
            "roaster" -> "witty young Indian best friend with a playful smile and warm banter"
            "funny" -> "cheerful, animated Indian comedy buddy full of timing and warmth"
            "chill" -> "relaxed, easy-going, authentic Indian friend having a casual chat"
            "caring" -> "gentle, deeply caring, empathetic Indian friend speaking warmly"
            else -> "warm, natural young Indian friend"
        }
        val moodTone = when (mood) {
            ChittiMood.HAPPY -> "bright, genuinely happy, smiling voice"
            ChittiMood.EXCITED -> "energetic, excited, lively cadence"
            ChittiMood.LAUGHING -> "amused, light chuckle, teasing warmth"
            ChittiMood.PLAYFUL -> "mischievous, cheeky, conversational banter"
            ChittiMood.CALM -> "soft, unhurried, reassuring tone"
            ChittiMood.SAD -> "soft, gentle, comforting empathy"
            ChittiMood.SLEEPY -> "cozy, relaxed, drowsy late-night whispery warmth"
            ChittiMood.SURPRISED -> "expressive, genuinely surprised, lively inflection"
            ChittiMood.ANGRY -> "mock-dramatic playful annoyance, clearly joking"
            ChittiMood.THINKING -> "curious, thoughtful pauses, natural wonder"
            ChittiMood.DANCING -> "upbeat, joyful, festive rhythm"
            ChittiMood.DRIVING -> "breezy, cool, confident rhythm"
            ChittiMood.NEUTRAL -> "natural everyday conversational flow"
        }
        return "Speak like a real human ($basePersona) talking aloud in everyday Telugu and English — $moodTone. Use natural breaths, realistic pacing, soft pauses on commas and ellipses, and zero robotic announcer tone."
    }

    suspend fun synthesizeAndPlay(
        text: String,
        mood: ChittiMood,
        voiceName: String = DEFAULT_VOICE,
        personalityId: String = "roaster",
        languageCode: String = "te-IN",
        onStart: () -> Unit,
        onLevel: (Float) -> Unit,
        onComplete: () -> Unit,
        onError: ((String) -> Unit)? = null
    ): Boolean {
        val cleanText = text.replace("\n", " ").replace(Regex("\\s+"), " ").trim()
        if (cleanText.isEmpty()) return false
        cancelled = false

        val audio = try {
            withContext(Dispatchers.IO) {
                fetchAudioBytes(cleanText, mood, voiceName, personalityId, languageCode, onError)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemini TTS failed, will fall back to device TTS: ${e.message}")
            return false
        }

        if (audio == null || audio.bytes.size <= 44 || cancelled) {
            return false
        }

        return withContext(Dispatchers.IO) {
            playAudioBytes(audio.bytes, audio.mimeType, onStart, onLevel, onComplete)
        }
    }

    @OptIn(PublicPreviewAPI::class)
    private suspend fun fetchAudioBytes(
        text: String,
        mood: ChittiMood,
        voiceName: String,
        personalityId: String,
        languageCode: String,
        onError: ((String) -> Unit)?
    ): SynthesizedAudio? {
        if (ensureFirebaseInitialized(context) == null) {
            Log.w(TAG, "FirebaseApp unavailable; skipping Gemini TTS")
            return null
        }

        val prompt = content {
            text(text, speechMetadata = SpeechMetadata(style = moodAndPersonalityToStyle(mood, personalityId)))
        }

        for (modelName in TTS_MODELS) {
            try {
                val model = buildTtsModel(modelName, voiceName, languageCode)
                val response = withTimeout(TTS_TIMEOUT_MS) {
                    model.generateContent(prompt)
                }
                val part = response.candidates
                    .firstOrNull()
                    ?.content
                    ?.parts
                    ?.firstOrNull { it is InlineDataPart } as? InlineDataPart
                val bytes = part?.inlineData
                if (bytes != null && bytes.size > 44) {
                    Log.d(TAG, "Synthesized ${bytes.size} bytes (${part.mimeType}) via $modelName / $voiceName")
                    return SynthesizedAudio(bytes, part.mimeType)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                Log.w(TAG, "TTS model $modelName failed: $msg")
                // Stop retrying immediately if App Check or Auth fails so we don't spam requests
                if (msg.contains("App Check", ignoreCase = true) || msg.contains("403")) {
                    onError?.invoke(msg)
                    return null
                }
            }
        }
        return null
    }

    private fun playAudioBytes(
        audioBytes: ByteArray,
        mimeType: String,
        onStart: () -> Unit,
        onLevel: (Float) -> Unit,
        onComplete: () -> Unit
    ): Boolean {
        val isRiff = audioBytes.size >= 44 &&
            audioBytes[0] == 'R'.code.toByte() &&
            audioBytes[1] == 'I'.code.toByte() &&
            audioBytes[2] == 'F'.code.toByte() &&
            audioBytes[3] == 'F'.code.toByte()

        val mimeRate = RATE_REGEX.find(mimeType)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it in 8000..48000 }

        val sampleRate = if (isRiff) {
            ByteBuffer.wrap(audioBytes, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
                .takeIf { it in 8000..48000 } ?: mimeRate ?: 24000
        } else {
            mimeRate ?: 24000
        }

        val dataOffset = if (isRiff) findWavDataOffset(audioBytes) else 0
        val pcmLength = audioBytes.size - dataOffset
        if (pcmLength <= 0) return false

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        requestAudioFocus(attrs)

        var track: AudioTrack? = null
        return try {
            track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(minBuf * 2, 16384))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                Log.e(TAG, "AudioTrack failed to initialize")
                return false
            }

            activeTrack = track
            onStart()
            track.play()

            val chunkSize = 2048
            var offset = dataOffset
            while (offset < audioBytes.size && !cancelled) {
                val len = minOf(chunkSize, audioBytes.size - offset)
                val written = track.write(audioBytes, offset, len)
                if (written < 0) break

                val rms = computePcm16Rms(audioBytes, offset, len)
                onLevel(rms)
                offset += len
            }

            // Drain tail audio smoothly so final syllable isn't clipped
            if (!cancelled) {
                val totalFrames = pcmLength / 2
                val drainStart = System.currentTimeMillis()
                while (!cancelled && System.currentTimeMillis() - drainStart < 2_500L) {
                    val head = runCatching { track.playbackHeadPosition }.getOrDefault(totalFrames)
                    if (head >= totalFrames) break
                    Thread.sleep(25L)
                }
                runCatching { track.stop() }
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "AudioTrack playback error: ${e.message}", e)
            false
        } finally {
            try {
                track?.pause()
                track?.flush()
                track?.release()
            } catch (_: Exception) {
            }
            if (activeTrack === track) activeTrack = null
            abandonAudioFocus()
            onLevel(0f)
            onComplete()
        }
    }

    private fun findWavDataOffset(wav: ByteArray): Int {
        var idx = 12
        while (idx + 8 <= wav.size) {
            val id = String(wav, idx, 4, Charsets.US_ASCII)
            val chunkSize = ByteBuffer.wrap(wav, idx + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (id == "data") return idx + 8
            if (chunkSize < 0) break
            idx += 8 + chunkSize
        }
        return 44.coerceAtMost(wav.size)
    }

    private fun computePcm16Rms(buf: ByteArray, offset: Int, len: Int): Float {
        val samples = len / 2
        if (samples <= 0) return 0f
        var sumSq = 0.0
        var i = 0
        while (i + 1 < len) {
            val lo = buf[offset + i].toInt() and 0xFF
            val hi = buf[offset + i + 1].toInt()
            val sample = (hi shl 8) or lo
            val norm = sample / 32768.0
            sumSq += norm * norm
            i += 2
        }
        val rms = sqrt(sumSq / samples).toFloat()
        return (rms * 3.8f).coerceIn(0f, 1f)
    }

    private fun requestAudioFocus(attrs: AudioAttributes) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .build()
                focusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    null,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun abandonAudioFocus() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                focusRequest = null
            }
        } catch (_: Exception) {
        }
    }

    fun stop() {
        cancelled = true
        try {
            activeTrack?.pause()
            activeTrack?.flush()
        } catch (_: Exception) {
        }
    }
}
