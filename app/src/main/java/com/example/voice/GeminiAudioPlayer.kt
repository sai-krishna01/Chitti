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

/**
 * Generates natural Telugu/English speech via Firebase AI Logic Gemini TTS
 * (`gemini-3.8-flash-lite-tts` with fallback to `gemini-3.8-flash-tts`)
 * and plays returned WAV/PCM bytes directly through AudioTrack with AudioFocus.
 *
 * Works even on phones/emulators with no local Telugu TTS voice pack installed.
 */
class GeminiAudioPlayer(private val context: Context) {
    companion object {
        private const val TAG = "GeminiAudioPlayer"
        private const val PRIMARY_TTS_MODEL = "gemini-3.8-flash-lite-tts"
        private const val FALLBACK_TTS_MODEL = "gemini-3.8-flash-tts"
        private const val DEFAULT_VOICE = "Kore"
        private const val TTS_TIMEOUT_MS = 20_000L
    }

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var cancelled = false

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null

    @OptIn(PublicPreviewAPI::class)
    private fun buildTtsModel(modelName: String, languageCode: String) =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.AUDIO)
                speechConfig = SpeechConfig(
                    voice = Voice(DEFAULT_VOICE),
                    languageCode = languageCode
                )
            }
        )

    private fun moodToStyle(mood: ChittiMood): String = when (mood) {
        ChittiMood.HAPPY -> "cheerful, warm, friendly young companion"
        ChittiMood.EXCITED -> "excited, bright, energetic and joyful"
        ChittiMood.LAUGHING -> "playful, giggling and amused best friend"
        ChittiMood.PLAYFUL -> "teasing, witty, playful and fun"
        ChittiMood.CALM -> "gentle, soothing, calm and caring"
        ChittiMood.SAD -> "soft, empathetic, comforting and gentle"
        ChittiMood.SLEEPY -> "sleepy, cozy, soft and relaxed"
        ChittiMood.SURPRISED -> "surprised, expressive and lively"
        ChittiMood.ANGRY -> "mock-annoyed, playful dramatic friend"
        ChittiMood.THINKING -> "curious, thoughtful and conversational"
        ChittiMood.DANCING -> "upbeat, festive and enthusiastic"
        ChittiMood.DRIVING -> "breezy, cool and confident"
        ChittiMood.NEUTRAL -> "natural, warm and conversational"
    }

    /**
     * Synthesizes [text] and plays it immediately. Returns `true` if audio played successfully,
     * `false` if Gemini TTS failed so the caller can fall back to on-device Android TTS.
     */
    suspend fun synthesizeAndPlay(
        text: String,
        mood: ChittiMood,
        languageCode: String = "te-IN",
        onStart: () -> Unit,
        onLevel: (Float) -> Unit,
        onComplete: () -> Unit
    ): Boolean {
        val cleanText = text.replace("\n", " ").trim()
        if (cleanText.isEmpty()) return false
        cancelled = false

        val wavBytes = try {
            withContext(Dispatchers.IO) {
                fetchAudioBytes(cleanText, mood, languageCode)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemini TTS failed, will fall back to device TTS: ${e.message}")
            return false
        }

        if (wavBytes == null || wavBytes.size <= 44 || cancelled) {
            return false
        }

        return withContext(Dispatchers.IO) {
            playWavBytes(wavBytes, onStart, onLevel, onComplete)
        }
    }

    @OptIn(PublicPreviewAPI::class)
    private suspend fun fetchAudioBytes(
        text: String,
        mood: ChittiMood,
        languageCode: String
    ): ByteArray? {
        if (ensureFirebaseInitialized(context) == null) {
            Log.w(TAG, "FirebaseApp unavailable; skipping Gemini TTS")
            return null
        }

        val prompt = content {
            text(text, speechMetadata = SpeechMetadata(style = moodToStyle(mood)))
        }

        // Try fast flash-lite TTS first, fall back to full flash TTS if needed
        for (modelName in listOf(PRIMARY_TTS_MODEL, FALLBACK_TTS_MODEL)) {
            try {
                val model = buildTtsModel(modelName, languageCode)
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
                    Log.d(TAG, "Synthesized ${bytes.size} bytes using $modelName ($languageCode)")
                    return bytes
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "TTS model $modelName failed: ${e.message}")
            }
        }
        return null
    }

    private fun playWavBytes(
        wavBytes: ByteArray,
        onStart: () -> Unit,
        onLevel: (Float) -> Unit,
        onComplete: () -> Unit
    ): Boolean {
        val isRiff = wavBytes.size >= 44 &&
            wavBytes[0] == 'R'.code.toByte() &&
            wavBytes[1] == 'I'.code.toByte() &&
            wavBytes[2] == 'F'.code.toByte() &&
            wavBytes[3] == 'F'.code.toByte()

        val sampleRate = if (isRiff) {
            ByteBuffer.wrap(wavBytes, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
                .takeIf { it in 8000..48000 } ?: 24000
        } else {
            24000
        }

        val dataOffset = if (isRiff) findWavDataOffset(wavBytes) else 0
        val pcmLength = wavBytes.size - dataOffset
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
                .setBufferSizeInBytes(maxOf(minBuf, 8192))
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
            while (offset < wavBytes.size && !cancelled) {
                val len = minOf(chunkSize, wavBytes.size - offset)
                val written = track.write(wavBytes, offset, len)
                if (written < 0) break

                // Compute live RMS level for mouth lip-sync animation
                val rms = computePcm16Rms(wavBytes, offset, len)
                onLevel(rms)
                offset += len
            }

            // Wait briefly so the tail drains cleanly
            if (!cancelled) {
                try {
                    track.stop()
                } catch (_: Exception) {
                }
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
            activeTrack?.stop()
        } catch (_: Exception) {
        }
    }
}
