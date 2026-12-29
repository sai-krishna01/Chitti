package com.example.data

import android.util.Log
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChittiSettings
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class ParsedReminderCommand(
    val minutesFromNow: Double,
    val teluguMessage: String,
    val englishLabel: String
)

data class ParsedChittiReply(
    val mood: ChittiMood,
    val teluguText: String,
    val englishSubtitle: String,
    val heardTranscript: String = "",
    val facts: List<String>,
    val reminders: List<ParsedReminderCommand>
)

object ChittiReplyParser {
    private val MOOD_TAG_REGEX = Regex("^\\s*\\[([^\\]]+)]\\s*")
    private val COMMAND_REGEX = Regex("^\\s*#\\s*(REMIND|FACT|HEARD)\\b\\s*(.*)$", RegexOption.IGNORE_CASE)
    private val NUM_REGEX = Regex("[^\\d.]")

    fun parse(rawText: String, isFinal: Boolean = true): ParsedChittiReply {
        val lines = rawText.lines()
        val teluguLines = mutableListOf<String>()
        val englishLines = mutableListOf<String>()
        val facts = mutableListOf<String>()
        val reminders = mutableListOf<ParsedReminderCommand>()
        var heardTranscript = ""
        var mood: ChittiMood = ChittiMood.HAPPY
        var moodDetected = false

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            val cmdMatch = COMMAND_REGEX.matchEntire(trimmed)
            if (cmdMatch != null) {
                val kind = cmdMatch.groupValues[1].uppercase(Locale.US)
                val rest = cmdMatch.groupValues[2].trim()
                if (kind == "HEARD" && rest.isNotBlank()) {
                    heardTranscript = rest
                } else if (isFinal) {
                    if (kind == "FACT" && rest.isNotBlank()) {
                        facts.add(rest)
                    } else if (kind == "REMIND" && rest.isNotBlank()) {
                        val parts = rest.split("|").map { it.trim() }
                        val mins = parts.firstOrNull()?.replace(NUM_REGEX, "")?.toDoubleOrNull() ?: 0.0
                        val te = parts.getOrNull(1).orEmpty()
                        val en = parts.getOrNull(2).orEmpty().ifBlank { te }
                        if (mins > 0.0 && mins <= 60.0 * 24 * 7 && te.isNotBlank()) {
                            reminders.add(ParsedReminderCommand(mins, te, en))
                        }
                    }
                }
                continue
            }

            // Skip half-streamed command line while streaming
            if (!isFinal && trimmed.startsWith("#")) continue

            var lineContent = trimmed
            if (!moodDetected) {
                val mMatch = MOOD_TAG_REGEX.find(lineContent)
                if (mMatch != null) {
                    mood = ChittiMood.fromTag(mMatch.groupValues[1])
                    moodDetected = true
                    lineContent = lineContent.removeRange(mMatch.range).trim()
                }
            } else {
                lineContent = MOOD_TAG_REGEX.replace(lineContent, "").trim()
            }

            if (lineContent.isEmpty()) continue

            val parts = lineContent.split("|", limit = 2)
            val te = parts[0].trim()
            val en = parts.getOrNull(1)?.trim().orEmpty()
            if (te.isNotEmpty()) teluguLines.add(te)
            if (en.isNotEmpty()) englishLines.add(en)
        }

        return ParsedChittiReply(
            mood = mood,
            teluguText = teluguLines.joinToString("\n").ifBlank { rawText.trim() },
            englishSubtitle = englishLines.joinToString(" "),
            heardTranscript = heardTranscript,
            facts = facts,
            reminders = reminders
        )
    }
}

class ChittiAiService {
    companion object {
        private const val TAG = "ChittiAiService"
        private const val PRIMARY_MODEL = "gemini-4-hydrogen"
        private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
        private const val MAX_HISTORY_MESSAGES = 24

        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_PHRASES = listOf(
            "unavailable", "overloaded", "high demand",
            "resource exhausted", "resource_exhausted",
            "quota", "rate limit", "too many requests", "deadline exceeded"
        )
    }

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        systemPrompt: String
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
            temperature = 0.85f
            maxOutputTokens = 1024
        },
        systemInstruction = content { text(systemPrompt) }
    )

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase(Locale.US)
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; falling back to $FALLBACK_MODEL", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back to $FALLBACK_MODEL", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private fun buildHistoryContent(recentHistory: List<ChatMessageEntity>): List<Content> =
        recentHistory
            .takeLast(MAX_HISTORY_MESSAGES)
            .map { msg ->
                if (msg.isUser) {
                    content("user") { text(msg.teluguText) }
                } else {
                    val formatted = buildString {
                        append("[").append(msg.moodKey).append("] ")
                        append(msg.teluguText)
                        if (msg.englishSubtitle.isNotBlank()) {
                            append(" | ").append(msg.englishSubtitle)
                        }
                    }
                    content("model") { text(formatted) }
                }
            }

    private fun buildContextHeader(settings: ChittiSettings, weatherContext: String?): String {
        val now = Calendar.getInstance()
        val timeFmt = SimpleDateFormat("EEEE, h:mm a", Locale.US).format(Date())
        val hour = now.get(Calendar.HOUR_OF_DAY)
        val nightHint = if (hour >= 23 || hour < 6) " (late night, be slightly cozy/sleepy if fitting)" else ""

        return buildString {
            append("[Context: ").append(timeFmt).append(nightHint)
            append("; personality=").append(settings.personalityId)
            append("; dialect=").append(settings.dialectId)
            if (!weatherContext.isNullOrBlank()) {
                append("; live weather=").append(weatherContext)
            }
            append("]\n")
        }
    }

    suspend fun streamReply(
        userMessage: String,
        recentHistory: List<ChatMessageEntity>,
        settings: ChittiSettings,
        facts: List<String>,
        weatherContext: String?,
        onPartialUpdate: (ParsedChittiReply) -> Unit
    ): ParsedChittiReply {
        val systemPrompt = ChittiPresets.buildSystemPrompt(
            personalityId = settings.personalityId,
            dialectId = settings.dialectId,
            customDialect = settings.customDialect,
            useWords = settings.useWords,
            avoidWords = settings.avoidWords,
            facts = facts
        )

        val primary = createModel(PRIMARY_MODEL, ThinkingLevel.LOW, systemPrompt)
        val fallback = createModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, systemPrompt)
        val chatHistory = buildHistoryContent(recentHistory)
        val contextualPrompt = buildContextHeader(settings, weatherContext) + userMessage

        val rawResult = runWithFallback(primary, fallback) { model ->
            val chat = model.startChat(history = chatHistory)
            val buffer = StringBuilder()
            chat.sendMessageStream(contextualPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onPartialUpdate(ChittiReplyParser.parse(buffer.toString(), isFinal = false))
                }
            }
            buffer.toString()
        }

        if (rawResult.isBlank()) {
            throw IllegalStateException("Chitti returned an empty reply.")
        }
        return ChittiReplyParser.parse(rawResult, isFinal = true)
    }

    /**
     * Understands a recorded voice clip (Telugu, Telgish, or English WAV bytes) directly
     * with Gemini multimodal audio input, emits `#HEARD <transcript>`, and replies in character.
     */
    suspend fun streamReplyFromAudio(
        wavBytes: ByteArray,
        recentHistory: List<ChatMessageEntity>,
        settings: ChittiSettings,
        facts: List<String>,
        weatherContext: String?,
        onPartialUpdate: (ParsedChittiReply) -> Unit
    ): ParsedChittiReply {
        val systemPrompt = ChittiPresets.buildSystemPrompt(
            personalityId = settings.personalityId,
            dialectId = settings.dialectId,
            customDialect = settings.customDialect,
            useWords = settings.useWords,
            avoidWords = settings.avoidWords,
            facts = facts
        ) + "\n\n## Audio Input Rule\n" +
            "The user sent a voice recording in Telugu, Telgish, or English. " +
            "First, listen carefully and include ONE hidden line at the VERY END: " +
            "`#HEARD <exact short transcript of what the user said>`\n" +
            "If the audio is silent or unintelligible, still respond playfully asking them to repeat it."

        val primary = createModel(PRIMARY_MODEL, ThinkingLevel.LOW, systemPrompt)
        val fallback = createModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, systemPrompt)
        val chatHistory = buildHistoryContent(recentHistory)
        val promptContent = content {
            inlineData(wavBytes, "audio/wav")
            text(
                buildContextHeader(settings, weatherContext) +
                    "Listen to the user's voice message and respond as Chitti in character."
            )
        }

        val rawResult = runWithFallback(primary, fallback) { model ->
            val chat = model.startChat(history = chatHistory)
            val buffer = StringBuilder()
            chat.sendMessageStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onPartialUpdate(ChittiReplyParser.parse(buffer.toString(), isFinal = false))
                }
            }
            buffer.toString()
        }

        if (rawResult.isBlank()) {
            throw IllegalStateException("Chitti returned an empty reply.")
        }
        return ChittiReplyParser.parse(rawResult, isFinal = true)
    }
}
