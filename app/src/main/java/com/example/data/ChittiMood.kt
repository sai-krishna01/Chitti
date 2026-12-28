package com.example.data

import androidx.compose.ui.graphics.Color

enum class ChittiMood(
    val key: String,
    val label: String,
    val glowColor: Color,
    val emoji: String
) {
    NEUTRAL("neutral", "Chill", Color(0xFF50F0FF), "🙂"),
    HAPPY("happy", "Happy", Color(0xFF50F0FF), "😄"),
    EXCITED("excited", "Excited", Color(0xFF5AF5FF), "🤩"),
    CALM("calm", "Calm", Color(0xFF5ADCFF), "😌"),
    THINKING("thinking", "Thinking", Color(0xFF50F0FF), "🤔"),
    SURPRISED("surprised", "Surprised", Color(0xFF5AF5FF), "😮"),
    SAD("sad", "Sad", Color(0xFF5AA0FF), "🥺"),
    SLEEPY("sleepy", "Sleepy", Color(0xFF46AADC), "😴"),
    PLAYFUL("playful", "Playful", Color(0xFF50F0FF), "😜"),
    ANGRY("angry", "Angry", Color(0xFFFF462D), "😤"),
    LAUGHING("laughing", "Laughing", Color(0xFF50F0FF), "😂"),
    DANCING("dancing", "Dancing", Color(0xFF5AF5FF), "💃"),
    DRIVING("driving", "Cruising", Color(0xFF5AF5FF), "😎");

    companion object {
        private val TELUGU_MOOD_MAP = mapOf(
            "సంతోషం" to HAPPY, "సంతోషంగా" to HAPPY, "హ్యాపీ" to HAPPY,
            "బాధ" to SAD, "బాధగా" to SAD, "చింతగా" to SAD,
            "ఆశ్చర్యం" to SURPRISED, "ఆశ్చర్యంగా" to SURPRISED,
            "ఆలోచన" to THINKING, "ఆలోచిస్తూ" to THINKING,
            "కోపం" to ANGRY, "కోపంగా" to ANGRY,
            "నవ్వు" to LAUGHING, "నవ్వుతూ" to LAUGHING,
            "ఉత్సాహం" to EXCITED, "ఉత్సాహంగా" to EXCITED,
            "ప్రశాంతం" to CALM, "ప్రశాంతంగా" to CALM,
            "సరదా" to PLAYFUL, "సరదాగా" to PLAYFUL,
            "నిద్ర" to SLEEPY, "నిద్రగా" to SLEEPY,
            "డాన్స్" to DANCING, "డ్రైవింగ్" to DRIVING,
        )

        fun fromTag(raw: String?): ChittiMood {
            val clean = raw.orEmpty().trim().lowercase()
            return entries.firstOrNull { it.key == clean }
                ?: TELUGU_MOOD_MAP[raw?.trim().orEmpty()]
                ?: HAPPY
        }
    }
}

enum class ChittiActivity {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}
