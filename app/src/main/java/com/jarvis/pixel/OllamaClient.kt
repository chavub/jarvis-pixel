package com.jarvis.pixel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withPermit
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
 * y el modelo descargado, por ejemplo:  ollama pull qwen2.5:1.5b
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

    /**
     * Detección automática y rápida: ¿la PC con Ollama está alcanzable
     * ahora mismo? Timeout corto para no frenar la conversación.
     */
    suspend fun isReachable(rawUrl: String): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val health = (URL("${baseUrl(rawUrl)}/api/health")
                    .openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 1200
                    readTimeout = 1500
                }
                if (health.responseCode in 200..299) {
                    val json = JSONObject(
                        health.inputStream.bufferedReader(Charsets.UTF_8).readText()
                    )
                    return@withContext json.optString("bridge") == "jarvis-bridge" &&
                        json.optBoolean("ollama")
                }
            } catch (_: Exception) {
            }
            try {
                val conn = (URL("${baseUrl(rawUrl)}/api/tags")
                    .openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 1200
                    readTimeout = 1500
                }
                conn.responseCode in 200..299
            } catch (_: Exception) {
                false
            }
        }

    /** Comprueba que la PC responda y devuelve los modelos disponibles. */
    suspend fun testConnection(rawUrl: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            try {
                // JARVIS Bridge en la PC: /api/health dice si Ollama vive.
                try {
                    val health = (URL("${baseUrl(rawUrl)}/api/health")
                        .openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 4000
                        readTimeout = 6000
                    }
                    if (health.responseCode in 200..299) {
                        val rawHealth = health.inputStream
                            .bufferedReader(Charsets.UTF_8).readText()
                        val json = JSONObject(rawHealth)
                        if (json.optString("bridge") == "jarvis-bridge") {
                            if (!json.optBoolean("ollama")) {
                                return@withContext Result.failure(
                                    IllegalStateException(
                                        "El puente responde, pero Ollama no está corriendo en la PC"
                                    )
                                )
                            }
                            val models = mutableListOf<String>()
                            val arr = json.optJSONArray("models")
                            if (arr != null) {
                                for (i in 0 until arr.length()) {
                                    val name = arr.optString(i)
                                    if (name.isNotBlank()) models.add(name)
                                }
                            }
                            return@withContext Result.success(models)
                        }
                    }
                } catch (_: Exception) {
                    // No es el puente: se prueba Ollama directo abajo.
                }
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
                put("model", model.ifBlank { "qwen2.5:1.5b" })
                put("stream", false)
                put("keep_alive", "60m")
                put("session", "pixel")
                put("system", systemPrompt)
                put("prompt", userPrompt)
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
                        .put("num_predict", 220)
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

    /**
     * Respuesta en streaming: llama [onSentence] con cada frase completa
     * en cuanto el modelo la termina, para que JARVIS empiece a hablar
     * sin esperar toda la respuesta. Devuelve el texto completo.
     * Funciona con JARVIS Bridge (puerto 8765) y con Ollama directo.
     */
    suspend fun askStreaming(
        rawUrl: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        onSentence: (String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val conn = (URL("${baseUrl(rawUrl)}/api/chat")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                doOutput = true
                connectTimeout = 4000
                readTimeout = 180000
            }
            val body = JSONObject().apply {
                put("model", model.ifBlank { "qwen2.5:1.5b" })
                put("stream", true)
                put("keep_alive", "60m")
                put("session", "pixel")
                put("system", systemPrompt)
                put("prompt", userPrompt)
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
                        .put("num_ctx", 1024)
                        .put("num_predict", 220)
                )
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                it.write(body.toString())
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                val raw = conn.errorStream?.bufferedReader(Charsets.UTF_8)
                    ?.readText().orEmpty()
                return@withContext Result.failure(
                    IllegalStateException("PC HTTP $code: ${raw.take(200)}")
                )
            }
            val full = StringBuilder()
            val pending = StringBuilder()
            conn.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (line.isBlank()) continue
                    val chunk = try {
                        JSONObject(line)
                    } catch (_: Exception) {
                        continue
                    }
                    val piece = chunk.optJSONObject("message")
                        ?.optString("content").orEmpty()
                        .ifBlank { chunk.optString("response") }
                    if (piece.isEmpty()) continue
                    full.append(piece)
                    pending.append(piece)
                    // Emitir frases completas en cuanto cierran.
                    var text = pending.toString()
                    while (true) {
                        val end = text.indexOfFirst {
                            it == '.' || it == '!' || it == '?' || it == '\n'
                        }
                        if (end < 0 || end >= text.length - 1) break
                        val sentence = text.substring(0, end + 1).trim()
                        if (sentence.length >= 12) {
                            withContext(Dispatchers.Main) { onSentence(sentence) }
                        }
                        text = text.substring(end + 1)
                    }
                    pending.clear()
                    pending.append(text)
                }
            }
            val tail = pending.toString().trim()
            if (tail.isNotBlank()) {
                withContext(Dispatchers.Main) { onSentence(tail) }
            }
            val result = full.toString().trim()
            if (result.isBlank()) {
                Result.failure(IllegalStateException("La PC respondió vacío"))
            } else {
                Result.success(result)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Busca JARVIS Bridge en la red Wi-Fi local: prueba el puerto 8765
     * en las direcciones de la subred del teléfono y confirma con
     * /api/health. Devuelve la URL lista para guardar, o null.
     */
    suspend fun discoverBridge(): String? = withContext(Dispatchers.IO) {
        val localIp = try {
            java.net.NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull {
                    it is java.net.Inet4Address && it.isSiteLocalAddress
                }?.hostAddress
        } catch (_: Exception) {
            null
        } ?: return@withContext null

        val prefix = localIp.substringBeforeLast('.')
        val semaphore = kotlinx.coroutines.sync.Semaphore(40)
        kotlinx.coroutines.coroutineScope {
            val jobs = (1..254).map { host ->
                async {
                    semaphore.withPermit {
                        val candidate = "$prefix.$host"
                        if (candidate == localIp) return@withPermit null
                        try {
                            val conn = (URL("http://$candidate:8765/api/health")
                                .openConnection() as HttpURLConnection).apply {
                                requestMethod = "GET"
                                connectTimeout = 350
                                readTimeout = 600
                            }
                            if (conn.responseCode in 200..299) {
                                val raw = conn.inputStream
                                    .bufferedReader(Charsets.UTF_8).readText()
                                if (JSONObject(raw).optString("bridge") == "jarvis-bridge") {
                                    return@withPermit "http://$candidate:8765"
                                }
                            }
                        } catch (_: Exception) {
                        }
                        null
                    }
                }
            }
            jobs.mapNotNull { it.await() }.firstOrNull()
        }
    }

    /**
     * ¿Hay una red local donde pueda estar la PC? Vale el Wi-Fi de casa
     * y también el hotspot: cuando el teléfono comparte internet, él crea
     * la red local y la PC se conecta a él, aunque la salida sea LTE.
     */
    fun hasLocalNetwork(): Boolean {
        return try {
            java.net.NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .any { it is java.net.Inet4Address && it.isSiteLocalAddress }
        } catch (_: Exception) {
            false
        }
    }
}
