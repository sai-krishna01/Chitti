package com.example.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import java.net.URLEncoder
import java.util.Locale

data class ParsedActionCommand(
    val kind: String,
    val args: List<String>
)

data class ActionExecutionResult(
    val success: Boolean,
    val label: String
)

/**
 * Executes safe, zero-permission / standard-permission Android phone actions
 * requested by Chitti via `#ACTION <kind> | <args...>` commands.
 *
 * Strictly Play-policy compliant: uses standard Intents + targeted `<queries>`
 * (no QUERY_ALL_PACKAGES, no invasive Accessibility spying).
 */
object ChittiDeviceActions {
    private const val TAG = "ChittiDeviceActions"

    private val APP_PACKAGE_MAP: Map<String, String> = mapOf(
        "youtube" to "com.google.android.youtube",
        "yt" to "com.google.android.youtube",
        "whatsapp" to "com.whatsapp",
        "wa" to "com.whatsapp",
        "whatsapp business" to "com.whatsapp.w4b",
        "instagram" to "com.instagram.android",
        "insta" to "com.instagram.android",
        "ig" to "com.instagram.android",
        "chrome" to "com.android.chrome",
        "browser" to "com.android.chrome",
        "maps" to "com.google.android.apps.maps",
        "google maps" to "com.google.android.apps.maps",
        "spotify" to "com.spotify.music",
        "gmail" to "com.google.android.gm",
        "mail" to "com.google.android.gm",
        "clock" to "com.google.android.deskclock",
        "alarm" to "com.google.android.deskclock",
        "calculator" to "com.google.android.calculator",
        "calc" to "com.google.android.calculator",
        "calendar" to "com.google.android.calendar",
        "telegram" to "org.telegram.messenger",
        "zomato" to "com.application.zomato",
        "swiggy" to "in.swiggy.android",
        "play store" to "com.android.vending",
        "playstore" to "com.android.vending",
        "gpay" to "com.google.android.apps.nbu.paisa.user",
        "google pay" to "com.google.android.apps.nbu.paisa.user",
        "phonepe" to "com.phonepe.app",
        "twitter" to "com.twitter.android",
        "x" to "com.twitter.android",
        "photos" to "com.google.android.apps.photos",
        "gallery" to "com.google.android.apps.photos"
    )

    fun execute(context: Context, command: ParsedActionCommand): ActionExecutionResult {
        val kind = command.kind.lowercase(Locale.US).trim()
        val args = command.args
        return try {
            when (kind) {
                "open_app" -> openApp(context, args.firstOrNull().orEmpty())
                "search_web", "google" -> searchWeb(context, args.joinToString(" ").trim())
                "search_youtube", "youtube_search" -> searchYouTube(context, args.joinToString(" ").trim())
                "open_maps", "maps" -> openMaps(context, args.joinToString(" ").trim())
                "open_url", "url" -> openUrl(context, args.firstOrNull().orEmpty())
                "dial", "call" -> openDialer(context, args.firstOrNull().orEmpty())
                "whatsapp" -> openWhatsApp(
                    context = context,
                    rawPhone = args.getOrNull(0).orEmpty(),
                    message = args.drop(1).joinToString(" ").trim()
                )
                "sms" -> openSms(
                    context = context,
                    rawPhone = args.getOrNull(0).orEmpty(),
                    message = args.drop(1).joinToString(" ").trim()
                )
                "set_alarm", "alarm" -> setAlarm(context, args)
                "set_timer", "timer" -> setTimer(context, args)
                "volume" -> adjustVolume(context, args.firstOrNull().orEmpty())
                "open_settings", "settings" -> openSettings(context, args.firstOrNull().orEmpty())
                "open_camera", "camera" -> openCamera(context)
                "copy" -> copyText(context, args.joinToString(" | ").trim())
                else -> ActionExecutionResult(false, "Unsupported action: $kind")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed executing action $kind", e)
            ActionExecutionResult(false, "Couldn't run $kind on this phone")
        }
    }

    private fun startSafely(context: Context, intent: Intent): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.onFailure {
            Log.w(TAG, "startActivity failed for $intent: ${it.message}")
        }.getOrDefault(false)
    }

    private fun openApp(context: Context, rawName: String): ActionExecutionResult {
        val name = rawName.trim().lowercase(Locale.US)
        if (name.isEmpty()) return ActionExecutionResult(false, "No app name specified")

        when (name) {
            "settings" -> return openSettings(context, "main")
            "camera" -> return openCamera(context)
            "phone", "dialer" -> return openDialer(context, "")
        }

        val pkg = APP_PACKAGE_MAP[name]
            ?: APP_PACKAGE_MAP.entries.firstOrNull { name.contains(it.key) || it.key.contains(name) }?.value

        if (pkg != null) {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)
            if (launch != null && startSafely(context, launch)) {
                return ActionExecutionResult(true, "Opened ${rawName.trim()}")
            }
            // Fallback: web/store page for common apps
            val webUrl = when (pkg) {
                "com.google.android.youtube" -> "https://m.youtube.com"
                "com.google.android.apps.maps" -> "https://maps.google.com"
                "com.instagram.android" -> "https://www.instagram.com"
                "com.twitter.android" -> "https://x.com"
                else -> null
            }
            if (webUrl != null && startSafely(context, Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)))) {
                return ActionExecutionResult(true, "Opened ${rawName.trim()} in browser")
            }
            return ActionExecutionResult(false, "${rawName.trim()} isn't installed on this phone")
        }

        // Try direct search on web as safe fallback
        return searchWeb(context, rawName.trim())
    }

    private fun searchWeb(context: Context, query: String): ActionExecutionResult {
        if (query.isBlank()) return ActionExecutionResult(false, "Empty search query")
        val encoded = URLEncoder.encode(query, "UTF-8")
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$encoded"))
        val ok = startSafely(context, intent)
        return ActionExecutionResult(ok, if (ok) "Searching Google: $query" else "Couldn't open browser")
    }

    private fun searchYouTube(context: Context, query: String): ActionExecutionResult {
        if (query.isBlank()) return openApp(context, "youtube")
        val encoded = URLEncoder.encode(query, "UTF-8")
        val ytUrl = Uri.parse("https://www.youtube.com/results?search_query=$encoded")
        val intent = Intent(Intent.ACTION_VIEW, ytUrl).apply {
            setPackage("com.google.android.youtube")
        }
        val ok = startSafely(context, intent) ||
            startSafely(context, Intent(Intent.ACTION_VIEW, ytUrl))
        return ActionExecutionResult(ok, if (ok) "Searching YouTube: $query" else "Couldn't open YouTube")
    }

    private fun openMaps(context: Context, place: String): ActionExecutionResult {
        if (place.isBlank()) return openApp(context, "maps")
        val encoded = URLEncoder.encode(place, "UTF-8")
        val geoUri = Uri.parse("geo:0,0?q=$encoded")
        val ok = startSafely(context, Intent(Intent.ACTION_VIEW, geoUri).setPackage("com.google.android.apps.maps")) ||
            startSafely(context, Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded")))
        return ActionExecutionResult(ok, if (ok) "Opened Maps: $place" else "Couldn't open Maps")
    }

    fun openUrl(context: Context, rawUrl: String): ActionExecutionResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ActionExecutionResult(false, "Empty URL")
        val candidate = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val parsed = runCatching { Uri.parse(candidate) }.getOrNull()
        val scheme = parsed?.scheme?.lowercase(Locale.US)
        if (parsed == null || (scheme != "http" && scheme != "https")) {
            return ActionExecutionResult(false, "Blocked unsafe link")
        }
        val ok = startSafely(context, Intent(Intent.ACTION_VIEW, parsed))
        return ActionExecutionResult(ok, if (ok) "Opened link" else "Couldn't open link")
    }

    private fun openDialer(context: Context, rawPhone: String): ActionExecutionResult {
        val digits = rawPhone.replace(Regex("[^+\\d]"), "")
        val uri = if (digits.isNotEmpty()) Uri.parse("tel:$digits") else Uri.parse("tel:")
        val ok = startSafely(context, Intent(Intent.ACTION_DIAL, uri))
        return ActionExecutionResult(ok, if (ok) "Opened Dialer" else "Couldn't open Dialer")
    }

    private fun openWhatsApp(context: Context, rawPhone: String, message: String): ActionExecutionResult {
        val digits = rawPhone.replace(Regex("[^\\d]"), "")
        val encodedMsg = URLEncoder.encode(message, "UTF-8")
        if (digits.isNotEmpty()) {
            val url = "https://wa.me/$digits?text=$encodedMsg"
            val ok = startSafely(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            return ActionExecutionResult(ok, if (ok) "Opened WhatsApp chat" else "Couldn't open WhatsApp")
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
            setPackage("com.whatsapp")
        }
        val ok = startSafely(context, shareIntent) || openApp(context, "whatsapp").success
        return ActionExecutionResult(ok, if (ok) "Opened WhatsApp" else "WhatsApp isn't installed")
    }

    private fun openSms(context: Context, rawPhone: String, message: String): ActionExecutionResult {
        val digits = rawPhone.replace(Regex("[^+\\d]"), "")
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$digits")).apply {
            putExtra("sms_body", message)
        }
        val ok = startSafely(context, intent)
        return ActionExecutionResult(ok, if (ok) "Opened Messages" else "Couldn't open Messages")
    }

    private fun setAlarm(context: Context, args: List<String>): ActionExecutionResult {
        val hour = args.getOrNull(0)?.trim()?.toIntOrNull()?.coerceIn(0, 23) ?: 7
        val minute = args.getOrNull(1)?.trim()?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val label = args.getOrNull(2)?.trim().orEmpty().ifBlank { "Chitti Alarm" }
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        val ok = startSafely(context, intent)
        return ActionExecutionResult(
            ok,
            if (ok) "Alarm set for %02d:%02d".format(hour, minute) else "Couldn't open Clock app"
        )
    }

    private fun setTimer(context: Context, args: List<String>): ActionExecutionResult {
        val seconds = args.getOrNull(0)?.trim()?.toIntOrNull()?.coerceIn(5, 86_400) ?: 60
        val label = args.getOrNull(1)?.trim().orEmpty().ifBlank { "Chitti Timer" }
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        val ok = startSafely(context, intent)
        val pretty = if (seconds >= 60) "${seconds / 60}m timer" else "${seconds}s timer"
        return ActionExecutionResult(ok, if (ok) "Started $pretty" else "Couldn't start timer")
    }

    private fun adjustVolume(context: Context, mode: String): ActionExecutionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val m = mode.trim().lowercase(Locale.US)
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val label = when (m) {
            "up", "increase", "louder" -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                "Turned volume up"
            }
            "down", "decrease", "lower", "quieter" -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                "Turned volume down"
            }
            "mute", "silent", "off" -> {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
                "Muted media volume"
            }
            "max", "full" -> {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, maxVol, AudioManager.FLAG_SHOW_UI)
                "Volume set to max"
            }
            else -> {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, (maxVol * 0.7f).toInt(), AudioManager.FLAG_SHOW_UI)
                "Adjusted media volume"
            }
        }
        return ActionExecutionResult(true, label)
    }

    private fun openSettings(context: Context, rawSection: String): ActionExecutionResult {
        val section = rawSection.trim().lowercase(Locale.US)
        val action = when (section) {
            "wifi", "wi-fi", "internet" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth", "bt" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "sound", "volume", "audio" -> Settings.ACTION_SOUND_SETTINGS
            "display", "brightness", "screen" -> Settings.ACTION_DISPLAY_SETTINGS
            "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val ok = startSafely(context, Intent(action)) || startSafely(context, Intent(Settings.ACTION_SETTINGS))
        return ActionExecutionResult(ok, if (ok) "Opened Settings" else "Couldn't open Settings")
    }

    private fun openCamera(context: Context): ActionExecutionResult {
        val ok = startSafely(context, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        return ActionExecutionResult(ok, if (ok) "Opened Camera" else "Couldn't open Camera")
    }

    private fun copyText(context: Context, text: String): ActionExecutionResult {
        if (text.isBlank()) return ActionExecutionResult(false, "Nothing to copy")
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Chitti", text))
        return ActionExecutionResult(true, "Copied to clipboard")
    }
}
