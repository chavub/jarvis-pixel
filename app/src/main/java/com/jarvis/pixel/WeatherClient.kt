package com.jarvis.pixel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Clima en tiempo real con Open-Meteo (gratis, sin clave de API).
 */
object WeatherClient {

    suspend fun currentSummary(latitude: Double, longitude: Double): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val endpoint = "https://api.open-meteo.com/v1/forecast" +
                    "?latitude=$latitude&longitude=$longitude" +
                    "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m" +
                    "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                    "&timezone=auto&forecast_days=1"
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15000
                    readTimeout = 20000
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                conn.disconnect()
                if (code !in 200..299) {
                    return@withContext Result.failure(RuntimeException("HTTP $code"))
                }

                val json = JSONObject(raw)
                val current = json.optJSONObject("current") ?: JSONObject()
                val daily = json.optJSONObject("daily") ?: JSONObject()

                val temp = current.optDouble("temperature_2m", Double.NaN)
                val feels = current.optDouble("apparent_temperature", Double.NaN)
                val humidity = current.optInt("relative_humidity_2m", -1)
                val wind = current.optDouble("wind_speed_10m", Double.NaN)
                val condition = describeWeatherCode(current.optInt("weather_code", -1))

                val maxTemp = daily.optJSONArray("temperature_2m_max")?.optDouble(0, Double.NaN)
                val minTemp = daily.optJSONArray("temperature_2m_min")?.optDouble(0, Double.NaN)
                val rainChance = daily.optJSONArray("precipitation_probability_max")?.optInt(0, -1)

                val summary = buildString {
                    append("Ahora hay ${formatTemp(temp)}")
                    if (!feels.isNaN()) append(", sensación de ${formatTemp(feels)}")
                    append(", $condition")
                    if (humidity >= 0) append(", humedad del $humidity%")
                    if (!wind.isNaN()) append(" y viento de ${wind.toInt()} km/h")
                    append(".")
                    if (maxTemp != null && !maxTemp.isNaN() && minTemp != null && !minTemp.isNaN()) {
                        append(" Hoy, máxima de ${formatTemp(maxTemp)} y mínima de ${formatTemp(minTemp)}")
                        if (rainChance != null && rainChance >= 0) {
                            append(", con $rainChance% de probabilidad de lluvia")
                        }
                        append(".")
                    }
                }
                Result.success(summary)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun formatTemp(value: Double): String =
        if (value.isNaN()) "temperatura no disponible"
        else String.format(Locale.US, "%.0f°C", value)

    private fun describeWeatherCode(code: Int): String = when (code) {
        0 -> "cielo despejado"
        1 -> "mayormente despejado"
        2 -> "parcialmente nublado"
        3 -> "nublado"
        45, 48 -> "con niebla"
        51, 53, 55 -> "con llovizna"
        56, 57 -> "con llovizna helada"
        61 -> "con lluvia ligera"
        63 -> "con lluvia moderada"
        65 -> "con lluvia fuerte"
        66, 67 -> "con lluvia helada"
        71, 73, 75 -> "con nieve"
        77 -> "con granos de nieve"
        80, 81, 82 -> "con chubascos"
        85, 86 -> "con chubascos de nieve"
        95 -> "con tormenta eléctrica"
        96, 99 -> "con tormenta y granizo"
        else -> "condiciones variables"
    }
}
