package com.example.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

data class WeatherSnapshot(
    val city: String,
    val tempC: Int,
    val minC: Int,
    val maxC: Int,
    val rainChance: Int,
    val condition: String,
    val summary: String,
    val fetchedAtMillis: Long
)

object WeatherService {
    private const val TAG = "WeatherService"
    private const val CACHE_TTL_MS = 30 * 60 * 1000L

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    private val cache = mutableMapOf<String, WeatherSnapshot>()

    private val WMO = mapOf(
        0 to "Clear sky",
        1 to "Mostly clear",
        2 to "Partly cloudy",
        3 to "Cloudy",
        45 to "Foggy",
        48 to "Foggy",
        51 to "Light drizzle",
        53 to "Drizzle",
        55 to "Heavy drizzle",
        61 to "Light rain",
        63 to "Rain",
        65 to "Heavy rain",
        80 to "Rain showers",
        81 to "Rain showers",
        82 to "Heavy showers",
        95 to "Thunderstorm",
        96 to "Thunderstorm with hail",
        99 to "Thunderstorm with hail"
    )

    val WEATHER_TRIGGER_REGEX = Regex(
        "weather|rain|temperature|hot|cold|umbrella|వాతావరణం|వర్షం|వాన|ఎండ|చలి|టెంపరేచర్|గొడుగు|వెదర్",
        RegexOption.IGNORE_CASE
    )

    suspend fun fetchWeather(city: String): WeatherSnapshot? = withContext(Dispatchers.IO) {
        val cleanCity = city.trim()
        if (cleanCity.isEmpty()) return@withContext null

        val key = cleanCity.lowercase()
        val cached = cache[key]
        if (cached != null && System.currentTimeMillis() - cached.fetchedAtMillis < CACHE_TTL_MS) {
            return@withContext cached
        }

        try {
            val encoded = URLEncoder.encode(cleanCity, "UTF-8")
            val geoJson = getJson("https://geocoding-api.open-meteo.com/v1/search?count=1&name=$encoded")
            val results = geoJson.optJSONArray("results") ?: return@withContext null
            if (results.length() == 0) return@withContext null
            val place = results.getJSONObject(0)
            val resolvedName = place.optString("name", cleanCity)
            val lat = place.getDouble("latitude")
            val lon = place.getDouble("longitude")

            val wJson = getJson(
                "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,weather_code" +
                    "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                    "&forecast_days=1&timezone=auto"
            )
            val cur = wJson.getJSONObject("current")
            val daily = wJson.getJSONObject("daily")
            val tempC = cur.getDouble("temperature_2m").roundToInt()
            val code = cur.getInt("weather_code")
            val condition = WMO[code] ?: "Partly cloudy"
            val minC = daily.getJSONArray("temperature_2m_min").getDouble(0).roundToInt()
            val maxC = daily.getJSONArray("temperature_2m_max").getDouble(0).roundToInt()
            val rain = daily.getJSONArray("precipitation_probability_max").getInt(0)

            val snapshot = WeatherSnapshot(
                city = resolvedName,
                tempC = tempC,
                minC = minC,
                maxC = maxC,
                rainChance = rain,
                condition = condition,
                summary = "$resolvedName: ${tempC}°C, $condition, today $minC–${maxC}°C, rain chance $rain%",
                fetchedAtMillis = System.currentTimeMillis()
            )
            cache[key] = snapshot
            snapshot
        } catch (e: Exception) {
            Log.w(TAG, "Weather unavailable for $cleanCity: ${e.message}")
            null
        }
    }

    private fun getJson(url: String): JSONObject {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "chitti-android-companion")
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            return JSONObject(body)
        }
    }
}
