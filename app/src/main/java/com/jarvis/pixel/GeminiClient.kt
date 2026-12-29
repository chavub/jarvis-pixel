package com.jarvis.pixel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object GeminiClient {
    // Modelo principal y respaldos: si el principal no acepta la búsqueda
    // de Google o no está disponible para la clave, se prueba el siguiente
    // en lugar de mostrar el error crudo (ese era el "error de búsqueda").
    private val MODELS = listOf(
        "gemini-3.5-flash-lite",
        "gemini-2.5-flash",
        "gemini-2.0-flash"
    )

    /**
     * Limpia la clave pegada: si el campo trae texto extra (comandos,
     * saltos de línea, la URL de GitHub), extrae solo la clave real.
     * Sin esto, Android rechaza la cabecera con "Unexpected char 0x0a".
     */
    fun cleanApiKey(raw: String): String {
        val match = Regex("""(AQ\.[A-Za-z0-9_\-]{20,}|AIza[A-Za-z0-9_\-]{20,})""")
            .find(raw)
        if (match != null) return match.value
        return raw.filter { !it.isWhitespace() }
    }

    suspend fun ask(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String
    ): Result<String> = askWithImage(apiKey, systemPrompt, userPrompt, null)

    /** Transcribe audio WAV (para el modo "solo mi voz"). */
    suspend fun transcribeAudio(apiKey: String, wavBase64: String): Result<String> =
        askWithImage(
            apiKey,
            "Transcribe el audio en español de México. Responde SOLO la " +
                "transcripción exacta, sin comillas ni explicación.",
            "Transcribe este audio.",
            wavBase64,
            useGoogleSearch = false,
            history = emptyList(),
            mediaMimeType = "audio/wav"
        )

    suspend fun askWithImage(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        imageBase64: String?,
        useGoogleSearch: Boolean = false,
        history: List<Pair<String, String>> = emptyList(),
        mediaMimeType: String = "image/jpeg"
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = cleanApiKey(apiKey)
        if (cleanKey.isBlank() || cleanKey.contains("git") ||
            cleanKey.contains("http") || cleanKey.length < 20
        ) {
            return@withContext Result.failure(
                IllegalArgumentException(
                    "El campo de la API Key trae texto que no es la clave. " +
                        "Bórralo todo y pega solo tu clave de Gemini."
                )
            )
        }
        var lastError: Exception? = null
        val attempts = mutableListOf<Pair<String, Boolean>>()
        if (useGoogleSearch) MODELS.forEach { attempts.add(it to true) }
        MODELS.forEach { attempts.add(it to false) }

        for ((model, withSearch) in attempts) {
            try {
                val text = requestOnce(model, cleanKey, systemPrompt, userPrompt, imageBase64, withSearch, history, mediaMimeType)
                if (text.isNotBlank()) return@withContext Result.success(text)
                lastError = IllegalStateException("Gemini respondió vacío")
            } catch (e: Exception) {
                lastError = e
                val msg = (e.message ?: "").lowercase()
                if (msg.contains("api key") || msg.contains("api_key") ||
                    msg.contains("permission") || msg.contains("401") || msg.contains("403")
                ) break
            }
        }
        Result.failure(IllegalStateException(friendlyError(lastError)))
    }

    private fun friendlyError(e: Exception?): String {
        val msg = e?.message ?: "error desconocido"
        val lower = msg.lowercase()
        return when {
            lower.contains("api key") || lower.contains("api_key") ->
                "Tu API Key de Gemini no es válida o expiró. Genera una nueva en AI Studio y pégala en la app."
            lower.contains("quota") || lower.contains("429") ->
                "Se acabó la cuota gratuita de Gemini por ahora. Espera unos minutos o usa el modo Ollama en casa."
            lower.contains("unable to resolve host") ||
                lower.contains("failed to connect") || lower.contains("timeout") ->
                "No pude conectarme a internet para llegar a Gemini. Revisa tu Wi-Fi o datos."
            lower.contains("unexpected char") || lower.contains("header") ->
                "El campo de la API Key trae texto extra pegado. Bórralo " +
                    "todo y pega solo tu clave de Gemini."
            else -> "Gemini devolvió un error. Revisa tu conexión e inténtalo otra vez."
        }
    }

    private fun requestOnce(
        model: String,
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        imageBase64: String?,
        useGoogleSearch: Boolean,
        history: List<Pair<String, String>> = emptyList(),
        mediaMimeType: String = "image/jpeg"
    ): String {
        val endpoint =
            "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("x-goog-api-key", apiKey.trim())
            doOutput = true
            connectTimeout = 20000
            readTimeout = 45000
        }
        val parts = JSONArray().put(JSONObject().put("text", userPrompt))
        if (!imageBase64.isNullOrBlank()) {
            parts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject().put("mimeType", mediaMimeType).put("data", imageBase64)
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
            val contents = JSONArray()
            history.takeLast(20).forEach { (role, text) ->
                contents.put(
                    JSONObject()
                        .put("role", if (role == "assistant") "model" else "user")
                        .put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", text))
                        )
                )
            }
            contents.put(JSONObject().put("role", "user").put("parts", parts))
            put("contents", contents)
            if (useGoogleSearch) {
                put(
                    "tools",
                    JSONArray().put(JSONObject().put("google_search", JSONObject()))
                )
            }
            put(
                "generationConfig",
                JSONObject().put("temperature", 0.8).put("maxOutputTokens", 1024)
            )
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val raw = stream?.bufferedReader(Charsets.UTF_8)?.readText().orEmpty()
        if (code !in 200..299) {
            val detail = try {
                JSONObject(raw).optJSONObject("error")?.optString("message")
                    ?.takeIf { it.isNotBlank() } ?: raw.take(300)
            } catch (_: Exception) {
                raw.take(300)
            }
            throw IllegalStateException("HTTP $code: $detail")
        }
        val partsArray = JSONObject(raw)
            .optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts")
            ?: throw IllegalStateException("Gemini devolvió una respuesta vacía")
        val sb = StringBuilder()
        for (i in 0 until partsArray.length()) {
            val text = partsArray.optJSONObject(i)?.optString("text").orEmpty()
            if (text.isNotBlank()) sb.append(text)
        }
        return sb.toString().trim()
    }
}
