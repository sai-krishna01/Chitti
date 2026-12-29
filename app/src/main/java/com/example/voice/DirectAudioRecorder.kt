package com.example.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Direct 16 kHz mono 16-bit PCM WAV recorder using Android AudioRecord.
 * Avoids flaky SpeechRecognizer / missing language-pack failures on phones & emulators,
 * provides real-time RMS level for Chitti's visor audio bars, and produces WAV bytes
 * suitable for sending directly to Gemini multimodal audio input.
 */
class DirectAudioRecorder(
    private val onLevel: (Float) -> Unit,
    private val onAutoStop: (ByteArray) -> Unit,
    private val onError: (String) -> Unit
) {
    companion object {
        private const val TAG = "DirectAudioRecorder"
        private const val SAMPLE_RATE = 16000
        private const val MAX_RECORD_MS = 20_000L
        private const val MIN_BYTES = SAMPLE_RATE * 2 / 3 // ~0.33s minimum
    }

    @Volatile
    private var isRecordingFlag = false

    private var recordThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private val pcmStream = ByteArrayOutputStream()

    val isRecording: Boolean
        get() = isRecordingFlag

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (isRecordingFlag) return true

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            onError("Microphone hardware is not available on this device.")
            return false
        }

        val bufSize = maxOf(minBuf * 2, 4096)
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufSize
            )
        } catch (e: Exception) {
            Log.e(TAG, "AudioRecord creation failed", e)
            onError("Could not access microphone. Check mic permission.")
            return false
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            onError("Microphone could not initialize. Try closing other audio apps.")
            return false
        }

        synchronized(pcmStream) { pcmStream.reset() }
        audioRecord = recorder
        isRecordingFlag = true

        try {
            recorder.startRecording()
        } catch (e: Exception) {
            Log.e(TAG, "startRecording failed", e)
            isRecordingFlag = false
            recorder.release()
            audioRecord = null
            onError("Failed to start microphone recording.")
            return false
        }

        val startedAt = System.currentTimeMillis()
        recordThread = Thread({
            val buf = ByteArray(2048)
            var hitCap = false
            try {
                while (isRecordingFlag) {
                    val read = recorder.read(buf, 0, buf.size)
                    if (read > 0) {
                        synchronized(pcmStream) {
                            pcmStream.write(buf, 0, read)
                        }
                        onLevel(computeRms(buf, read))
                    } else if (read < 0) {
                        Log.w(TAG, "AudioRecord read error: $read")
                        break
                    }
                    if (System.currentTimeMillis() - startedAt >= MAX_RECORD_MS) {
                        hitCap = true
                        isRecordingFlag = false
                        break
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error while recording", e)
            } finally {
                onLevel(0f)
                try {
                    recorder.stop()
                } catch (_: Exception) {
                }
                try {
                    recorder.release()
                } catch (_: Exception) {
                }
                if (audioRecord === recorder) audioRecord = null

                if (hitCap) {
                    val wav = buildWavIfEnough()
                    if (wav != null) onAutoStop(wav)
                    else onError("Didn't catch any audio. Tap mic and speak closer!")
                }
            }
        }, "ChittiAudioRecorder").apply { start() }

        return true
    }

    /** Stops recording and returns the WAV bytes (or null if clip was too short). */
    fun stop(): ByteArray? {
        if (!isRecordingFlag) return null
        isRecordingFlag = false
        try {
            recordThread?.join(700L)
        } catch (_: InterruptedException) {
        }
        recordThread = null
        onLevel(0f)
        return buildWavIfEnough()
    }

    fun cancel() {
        isRecordingFlag = false
        try {
            recordThread?.join(400L)
        } catch (_: InterruptedException) {
        }
        recordThread = null
        synchronized(pcmStream) { pcmStream.reset() }
        onLevel(0f)
    }

    private fun buildWavIfEnough(): ByteArray? {
        val pcm = synchronized(pcmStream) {
            val bytes = pcmStream.toByteArray()
            pcmStream.reset()
            bytes
        }
        if (pcm.size < MIN_BYTES) return null
        return wrapPcmAsWav(pcm, SAMPLE_RATE, channels = 1, bitsPerSample = 16)
    }

    private fun computeRms(buf: ByteArray, len: Int): Float {
        val samples = len / 2
        if (samples <= 0) return 0f
        var sumSq = 0.0
        var i = 0
        while (i + 1 < len) {
            val lo = buf[i].toInt() and 0xFF
            val hi = buf[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val norm = sample / 32768.0
            sumSq += norm * norm
            i += 2
        }
        val rms = sqrt(sumSq / samples).toFloat()
        return (rms * 5.0f).coerceIn(0f, 1f)
    }

    private fun wrapPcmAsWav(
        pcm: ByteArray,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val totalSize = 36 + pcm.size
        val out = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray(Charsets.US_ASCII))
        out.putInt(totalSize)
        out.put("WAVE".toByteArray(Charsets.US_ASCII))
        out.put("fmt ".toByteArray(Charsets.US_ASCII))
        out.putInt(16) // PCM chunk size
        out.putShort(1.toShort()) // PCM format
        out.putShort(channels.toShort())
        out.putInt(sampleRate)
        out.putInt(byteRate)
        out.putShort(blockAlign.toShort())
        out.putShort(bitsPerSample.toShort())
        out.put("data".toByteArray(Charsets.US_ASCII))
        out.putInt(pcm.size)
        out.put(pcm)
        return out.array()
    }
}
