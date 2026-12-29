package com.jarvis.pixel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Cliente para Ollama corriendo en la computadora de casa.
 *
 * Modo híbrido: estando en la red local (o por Tailscale), JARVIS le
 * pregunta primero a Ollama en la PC; si la PC no responde, cae a Gemini.
 * La PC debe tener Ollama escuchando en la red:
 *   OLLAMA_HOST=0.0.0.0:11434 ollama serve
 * y el modelo descargado, por ejemplo:  ollama pull qwen2.5:7b
 */
object OllamaClient {

    private fun baseUrl(raw: String): String {
        var url = raw.trim().trimEnd('/')
        if (url.isBlank()) url = "http://192.168.1.100:11434"
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "http://$url"
        }
        return url
    }

    /** Comprueba que la PC responda y devuelve los modelos disponibles. */
    suspend fun testConnection(rawUrl: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            try {
                val conn = (URL("${baseUrl(rawUrl)}/api/tags")
                    .openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 4000
                    readTimeout = 6000
                }
                val code = conn.responseCode
                val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.readText().orEmpty()
                if (code !in 200..299) {
                    return@withContext Result.failure(
                        IllegalStateException("La computadora respondió HTTP $code")
                    )
                }
                val models = mutableListOf<String>()
                val arr = JSONObject(raw).optJSONArray("models")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val name = arr.optJSONObject(i)?.optString("name").orEmpty()
                        if (name.isNotBlank()) models.add(name)
                    }
                }
                Result.success(models)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun ask(
        rawUrl: String,
        model: String,
        systemPrompt: String,
        userPrompt: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val conn = (URL("${baseUrl(rawUrl)}/api/chat")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                doOutput = true
                connectTimeout = 4000
                readTimeout = 90000
            }
            val body = JSONObject().apply {
                put("model", model.ifBlank { "qwen2.5:7b" })
                put("stream", false)
                put(
                    "messages",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("role", "system")
                                .put("content", systemPrompt)
                        )
                        .put(
                            JSONObject()
                                .put("role", "user")
                                .put("content", userPrompt)
                        )
                )
                put(
                    "options",
                    JSONObject()
                        .put("temperature", 0.8)
                        .put("num_predict", 512)
                )
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                it.write(body.toString())
            }
            val code = conn.responseCode
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.readText().orEmpty()
            if (code !in 200..299) {
                val detail = try {
                    JSONObject(raw).optString("error").takeIf { it.isNotBlank() }
                        ?: raw.take(200)
                } catch (_: Exception) {
                    raw.take(200)
                }
                return@withContext Result.failure(
                    IllegalStateException("Ollama HTTP $code: $detail")
                )
            }
            val text = JSONObject(raw)
                .optJSONObject("message")
                ?.optString("content")
                .orEmpty()
                .trim()
            if (text.isBlank()) {
                Result.failure(IllegalStateException("Ollama respondió vacío"))
            } else {
                Result.success(text)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
