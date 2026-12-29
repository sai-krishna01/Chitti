package com.example.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ChittiSettings(
    val personalityId: String = "roaster",
    val dialectId: String = "telgish",
    val customDialect: String = "",
    val useWords: String = "రా, రేయ్, ఒరేయ్, అరేయ్",
    val avoidWords: String = "",
    val city: String = "Hyderabad",
    val autoSpeak: Boolean = true,
    val useCloudVoice: Boolean = true,
    val voiceName: String = "Kore",
    val useDirectMic: Boolean = true,
    val webSearchEnabled: Boolean = true,
    val phoneActionsEnabled: Boolean = true,
    val speechLangTag: String = "te-IN",
    val voiceRate: Float = 1.0f,
    val voicePitch: Float = 1.08f,
    val darkTheme: Boolean = true
)

class ChittiSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("chitti_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<ChittiSettings> = _settings.asStateFlow()

    private fun readSettings(): ChittiSettings = ChittiSettings(
        personalityId = prefs.getString("personality", "roaster") ?: "roaster",
        dialectId = prefs.getString("dialect", "telgish") ?: "telgish",
        customDialect = prefs.getString("custom_dialect", "") ?: "",
        useWords = prefs.getString("use_words", "రా, రేయ్, ఒరేయ్, అరేయ్") ?: "రా, రేయ్, ఒరేయ్, అరేయ్",
        avoidWords = prefs.getString("avoid_words", "") ?: "",
        city = prefs.getString("city", "Hyderabad") ?: "Hyderabad",
        autoSpeak = prefs.getBoolean("auto_speak", true),
        useCloudVoice = prefs.getBoolean("use_cloud_voice", true),
        voiceName = prefs.getString("voice_name", "Kore") ?: "Kore",
        useDirectMic = prefs.getBoolean("use_direct_mic", true),
        webSearchEnabled = prefs.getBoolean("web_search_enabled", true),
        phoneActionsEnabled = prefs.getBoolean("phone_actions_enabled", true),
        speechLangTag = prefs.getString("speech_lang", "te-IN") ?: "te-IN",
        voiceRate = prefs.getFloat("voice_rate", 1.0f),
        voicePitch = prefs.getFloat("voice_pitch", 1.08f),
        darkTheme = prefs.getBoolean("dark_theme", true)
    )

    fun update(transform: (ChittiSettings) -> ChittiSettings) {
        val next = transform(_settings.value)
        prefs.edit()
            .putString("personality", next.personalityId)
            .putString("dialect", next.dialectId)
            .putString("custom_dialect", next.customDialect)
            .putString("use_words", next.useWords)
            .putString("avoid_words", next.avoidWords)
            .putString("city", next.city)
            .putBoolean("auto_speak", next.autoSpeak)
            .putBoolean("use_cloud_voice", next.useCloudVoice)
            .putString("voice_name", next.voiceName)
            .putBoolean("use_direct_mic", next.useDirectMic)
            .putBoolean("web_search_enabled", next.webSearchEnabled)
            .putBoolean("phone_actions_enabled", next.phoneActionsEnabled)
            .putString("speech_lang", next.speechLangTag)
            .putFloat("voice_rate", next.voiceRate)
            .putFloat("voice_pitch", next.voicePitch)
            .putBoolean("dark_theme", next.darkTheme)
            .apply()
        _settings.value = next
    }
}
