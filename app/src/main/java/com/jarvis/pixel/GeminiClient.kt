package com.jarvis.pixel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object GeminiClient {
    // Usa un modelo disponible en tu clave de AI Studio; si cambian nombres, ajústalo aquí.
    private const val MODEL = "gemini-3.5-flash-lite"

    suspend fun ask(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String
    ): Result<String> = askWithImage(apiKey, systemPrompt, userPrompt, null)

    suspend fun askWithImage(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        imageBase64: String?,
        useGoogleSearch: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Falta tu API Key de Gemini"))
        }
        try {
            // La clave va en la cabecera x-goog-api-key; el parámetro ?key=
            // en la URL ya no es aceptado por la API de Gemini.
            val endpoint =
                "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("x-goog-api-key", apiKey.trim())
                doOutput = true
                connectTimeout = 20000
                readTimeout = 30000
            }

            val parts = JSONArray().put(JSONObject().put("text", userPrompt))
            if (!imageBase64.isNullOrBlank()) {
                parts.put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject()
                            .put("mimeType", "image/jpeg")
                            .put("data", imageBase64)
                    )
                )
            }

            val body = JSONObject().apply {
                put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemPrompt))
                    )
                )
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", parts)
                    )
                )
                if (useGoogleSearch) {
                    // Información en tiempo real: Gemini consulta la Búsqueda
                    // de Google antes de responder (grounding).
                    put(
                        "tools",
                        JSONArray().put(JSONObject().put("google_search", JSONObject()))
                    )
                }
                put(
                    "generationConfig",
                    JSONObject()
                        .put("temperature", 0.7)
                        .put("maxOutputTokens", 1024)
                )
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body.toString())
                writer.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()

            if (code !in 200..299) {
                return@withContext Result.failure(RuntimeException("HTTP $code: $raw"))
            }

            // Con búsqueda en tiempo real la respuesta puede venir en
            // varias partes de texto: se unen todas.
            val partsArray = JSONObject(raw)
                .optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
            val text = buildString {
                if (partsArray != null) {
                    for (i in 0 until partsArray.length()) {
                        append(partsArray.optJSONObject(i)?.optString("text").orEmpty())
                    }
                }
            }.trim()

            Result.success(text.ifBlank { "Sin respuesta de texto." })
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
