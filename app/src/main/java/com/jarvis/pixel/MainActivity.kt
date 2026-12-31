package com.jarvis.pixel

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/**
 * JARVIS Uno — rediseño completo (v4.0), hecho solo para José.
 * Una sola conversación voz+texto, orbe por estados, interrupción
 * inmediata, memoria visible, cerebro Gemini + PC Ubuntu/Ollama.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val startListening = intent?.getBooleanExtra("escuchar", false) == true
        setContent { JarvisUnoApp(startListening) }
    }
}

private data class ChatTurn(override val role: String, override val text: String, val time: Long) : ChatTurnView

private fun normalize(value: String): String =
    Normalizer.normalize(value.lowercase(Locale("es", "MX")), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9ñ ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

private fun loadStringList(prefs: SharedPreferences, key: String): List<String> =
    JarvisPrefs.stringList(prefs, key)

private fun saveStringList(prefs: SharedPreferences, key: String, values: List<String>) {
    prefs.edit().putString(key, JSONArray(values).toString()).apply()
}

@Composable
private fun JarvisUnoApp(startListening: Boolean) {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("jarvis_prefs", Context.MODE_PRIVATE).also {
            JarvisPrefs.migrateLegacy(it)
        }
    }
    val scope = rememberCoroutineScope()

    var paletteId by remember { mutableStateOf(JarvisPrefs.string(prefs, "palette", "forja")) }
    val palette = JarvisPalettes.byId(paletteId)
    var onboarded by remember { mutableStateOf(JarvisPrefs.boolean(prefs, "uno_onboarded", false)) }
    var showSettings by remember { mutableStateOf(false) }
    var ownerName by remember { mutableStateOf(JarvisPrefs.string(prefs, "owner_name", "José").ifBlank { "José" }) }
    var assistantName by remember { mutableStateOf(JarvisPrefs.string(prefs, "assistant_name", "JARVIS").ifBlank { "JARVIS" }) }
    var apiKey by remember { mutableStateOf(JarvisPrefs.string(prefs, "gemini_api_key", "")) }
    var ollamaUrl by remember {
        mutableStateOf(JarvisPrefs.string(prefs, "ollama_url", "http://192.168.1.100:8765"))
    }
    var ollamaModel by remember {
        mutableStateOf(JarvisPrefs.string(prefs, "ollama_model", "qwen2.5:1.5b"))
    }
    var usePcFirst by remember { mutableStateOf(JarvisPrefs.boolean(prefs, "use_ollama", true)) }
    var pcConnected by remember { mutableStateOf(false) }

    var kindness by remember { mutableFloatStateOf(JarvisPrefs.float(prefs, "p_amabilidad", 80f, 0f, 100f)) }
    var sarcasm by remember { mutableFloatStateOf(JarvisPrefs.float(prefs, "p_sarcasmo", 55f, 0f, 100f)) }
    var mischief by remember { mutableFloatStateOf(JarvisPrefs.float(prefs, "p_picardia", 60f, 0f, 100f)) }
    var roughness by remember { mutableFloatStateOf(JarvisPrefs.float(prefs, "p_groseria", 25f, 0f, 100f)) }
    var learnEnabled by remember { mutableStateOf(JarvisPrefs.boolean(prefs, "learn_enabled", true)) }
    var onlyMyVoice by remember { mutableStateOf(JarvisPrefs.boolean(prefs, "only_my_voice", false)) }
    var continuous by remember { mutableStateOf(JarvisPrefs.boolean(prefs, "continuous", true)) }
    var speakReplies by remember { mutableStateOf(JarvisPrefs.boolean(prefs, "speak_replies", true)) }
    var britishVoice by remember { mutableStateOf(JarvisPrefs.boolean(prefs, "british_voice", false)) }
    var voiceRate by remember { mutableFloatStateOf(JarvisPrefs.float(prefs, "voice_rate", 1.0f, 0.5f, 1.6f)) }
    var voicePitch by remember { mutableFloatStateOf(JarvisPrefs.float(prefs, "voice_pitch", 1.0f, 0.5f, 1.6f)) }
    var homePlace by remember { mutableStateOf(JarvisPrefs.string(prefs, "place_home", "")) }
    var workPlace by remember { mutableStateOf(JarvisPrefs.string(prefs, "place_work", "")) }

    val turns = remember { mutableStateListOf<ChatTurn>() }
    var profileFacts by remember { mutableStateOf(loadStringList(prefs, "user_profile")) }
    var notes by remember { mutableStateOf(loadStringList(prefs, "jarvis_notes")) }
    var orbState by remember { mutableStateOf(OrbState.IDLE) }
    var voiceLevel by remember { mutableFloatStateOf(0f) }
    var status by remember { mutableStateOf("Tócame y háblame") }
    var partial by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var lastPhoto by remember { mutableStateOf<String?>(null) }
    var pendingConfirm by remember { mutableStateOf<(() -> Unit)?>(null) }
    var confirmText by remember { mutableStateOf("") }

    // ---------- TTS ----------
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    fun applyVoice(engine: TextToSpeech?) {
        engine ?: return
        val locale = if (britishVoice) Locale.UK else Locale("es", "MX")
        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA ||
            result == TextToSpeech.LANG_NOT_SUPPORTED
        ) engine.language = Locale("es")
        try {
            val best = engine.voices
                ?.filter { v ->
                    v.locale.language == locale.language &&
                        (britishVoice || v.locale.country.equals("MX", true) ||
                            v.locale.country.isEmpty())
                }
                ?.maxByOrNull { it.quality }
            if (best != null) engine.voice = best
        } catch (_: Exception) {
        }
        try {
            engine.setSpeechRate(
                voiceRate.takeIf { it.isFinite() }?.coerceIn(0.5f, 1.6f) ?: 1.0f
            )
            engine.setPitch(
                if (britishVoice) 0.82f
                else voicePitch.takeIf { it.isFinite() }?.coerceIn(0.5f, 1.6f) ?: 1.0f
            )
        } catch (_: Exception) {
        }
    }
    DisposableEffect(onboarded) {
        if (!onboarded) {
            // Nada de servicios pesados antes de pasar el onboarding:
            // el arranque debe pintar la primera pantalla y ya.
            return@DisposableEffect onDispose { }
        }
        val engine = try {
            TextToSpeech(context) { st ->
                if (st == TextToSpeech.SUCCESS) applyVoice(tts)
            }
        } catch (_: Exception) {
            null
        }
        if (engine == null) return@DisposableEffect onDispose { }
        tts = engine
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {
                Handler(Looper.getMainLooper()).post {
                    if (orbState != OrbState.LISTENING) orbState = OrbState.SPEAKING
                }
            }
            override fun onDone(id: String?) {
                Handler(Looper.getMainLooper()).post {
                    if (orbState == OrbState.SPEAKING) {
                        orbState = OrbState.IDLE
                        status = "Tócame y háblame"
                    }
                }
            }
            @Deprecated("deprecated")
            override fun onError(id: String?) {
                Handler(Looper.getMainLooper()).post { orbState = OrbState.IDLE }
            }
        })
        onDispose {
            try { engine.stop(); engine.shutdown() } catch (_: Exception) {}
            if (tts === engine) tts = null
        }
    }
    fun speak(text: String, flush: Boolean = true) {
        if (!speakReplies && flush) return
        val clean = text.replace(Regex("[*_#`>]"), "").take(1400)
        tts?.speak(
            clean,
            if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
            null, "jarvis-uno-${System.currentTimeMillis()}"
        )
    }
    fun stopSpeaking() {
        tts?.stop()
        if (orbState == OrbState.SPEAKING) orbState = OrbState.IDLE
    }

    // ---------- Historial / aprendizaje ----------
    fun saveTurns() {
        val arr = JSONArray()
        turns.takeLast(60).forEach {
            arr.put(JSONObject().put("r", it.role).put("t", it.text).put("h", it.time))
        }
        prefs.edit().putString("uno_history", arr.toString()).apply()
    }
    fun addTurn(role: String, text: String) {
        turns.add(ChatTurn(role, text, System.currentTimeMillis()))
        while (turns.size > 120) turns.removeAt(0)
        saveTurns()
    }
    LaunchedEffect(onboarded) {
        if (!onboarded) return@LaunchedEffect
        try {
            val raw = JarvisPrefs.string(prefs, "uno_history", "")
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    turns.add(ChatTurn(o.optString("r"), o.optString("t"), o.optLong("h")))
                }
            }
        } catch (_: Exception) {
        }
        if (turns.isEmpty() && onboarded) {
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val greet = when (hour) {
                in 5..11 -> "Buenos días"
                in 12..19 -> "Buenas tardes"
                else -> "Buenas noches"
            }
            addTurn(
                "assistant",
                "$greet, $ownerName. Soy $assistantName, tu asistente personal. " +
                    "Tócame el orbe y háblame, o escríbeme aquí abajo."
            )
        }
    }
    fun learnFact(fact: String) {
        val clean = fact.trim().trimEnd('.')
        if (clean.length < 6) return
        if (profileFacts.any { it.equals(clean, true) }) return
        profileFacts = (profileFacts + clean).takeLast(60)
        saveStringList(prefs, "user_profile", profileFacts)
    }
    fun learnFromMessage(message: String) {
        if (!learnEnabled) return
        val lower = message.lowercase(Locale("es", "MX"))
        val patterns = listOf(
            Regex("(?i)me gusta(?: mucho)? (.+)") to "Le gusta %s",
            Regex("(?i)prefiero (.+)") to "Prefiere %s",
            Regex("(?i)odio (.+)") to "Odia %s",
            Regex("(?i)trabajo en (.+)") to "Trabaja en %s",
            Regex("(?i)vivo en (.+)") to "Vive en %s",
            Regex("(?i)acuérdate de que (.+)") to "%s",
            Regex("(?i)recuerda que (.+)") to "%s"
        )
        for ((regex, template) in patterns) {
            val m = regex.find(lower) ?: continue
            val value = m.groupValues[1].trim().trimEnd('.', '!', '?')
            if (value.length in 3..90) learnFact(template.format(value))
        }
        val nameMatch = Regex("(?i)me llamo ([a-záéíóúñ]+)").find(lower)
        if (nameMatch != null) {
            ownerName = nameMatch.groupValues[1].replaceFirstChar { it.uppercase() }
            prefs.edit().putString("owner_name", ownerName).apply()
        }
    }

    // ---------- Cerebro ----------
    fun personalityPrompt(): String {
        fun level(v: Float) = when {
            v < 25 -> "muy baja"; v < 50 -> "baja"; v < 75 -> "media"; else -> "alta"
        }
        return "Personalidad ajustada por $ownerName: amabilidad ${level(kindness)}, " +
            "sarcasmo ${level(sarcasm)}, picardía ${level(mischief)}, " +
            "grosería leve ${level(roughness)} (nunca insultes en serio; es sazón). " +
            "Ingenio seco estilo JARVIS, español mexicano natural. El sarcasmo nunca " +
            "a costa de $ownerName si está frustrado, con prisa o en tema serio."
    }
    fun systemPrompt(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val mode = if (pcConnected)
            "Estás conectado a la PC Ubuntu de $ownerName (Ollama por hotspot)."
        else "Estás solo en el teléfono; su PC Ubuntu no está alcanzable ahora."
        val profile = if (profileFacts.isEmpty()) ""
        else "\nLo aprendido de $ownerName (úsalo natural, no lo recites): " +
            profileFacts.joinToString("; ") + "."
        val places = buildString {
            if (homePlace.isNotBlank()) append(" Casa: $homePlace.")
            if (workPlace.isNotBlank()) append(" Trabajo: $workPlace.")
        }
        return "Eres $assistantName, asistente personal exclusivo de $ownerName, creado " +
            "solo para él en su Pixel 7 Pro. Lo conoces y recuerdas la conversación. " +
            "$mode Hora local aprox: $hour:00.$places$profile\n" + personalityPrompt() +
            "\nResponde breve para voz (2-4 frases salvo detalle pedido). Puedes abrir " +
            "apps, rutas Maps, alarmas, recordatorios, notas, calendario, clima, leer " +
            "pantalla/notificaciones, mensajes y llamadas: el teléfono las ejecuta si " +
            "las pide directo. Nunca inventes precios ni datos; si falta uno, pregunta " +
            "una sola cosa. Nunca pidas ni repitas claves API."
    }
    suspend fun refreshPc(): Boolean {
        val ok = if (usePcFirst) OllamaClient.isReachable(ollamaUrl) else false
        pcConnected = ok
        return ok
    }
    LaunchedEffect(onboarded, usePcFirst, ollamaUrl) {
        if (!onboarded) return@LaunchedEffect
        while (true) {
            try { refreshPc() } catch (_: Exception) { pcConnected = false }
            delay(20000)
        }
    }
    suspend fun askBrain(
        prompt: String,
        imageBase64: String? = null,
        search: Boolean = false,
        onSentence: ((String) -> Unit)? = null
    ): Result<String> {
        val history = turns.takeLast(24).map { it.role to it.text }
        val needsGemini = imageBase64 != null || search
        if (!needsGemini && usePcFirst && refreshPc()) {
            val pcPrompt = buildString {
                history.takeLast(8).forEach {
                    append(if (it.first == "user") "$ownerName: " else "$assistantName: ")
                    append(it.second).append("\n")
                }
                append("$ownerName: ").append(prompt)
            }
            val result = if (onSentence != null)
                OllamaClient.askStreaming(ollamaUrl, ollamaModel, systemPrompt(), pcPrompt, onSentence)
            else OllamaClient.ask(ollamaUrl, ollamaModel, systemPrompt(), pcPrompt)
            if (result.isSuccess) return result
            pcConnected = false
        }
        if (apiKey.isBlank()) {
            return Result.failure(
                IllegalStateException(
                    "Me falta cerebro, $ownerName: pega tu clave de Gemini en el engrane " +
                        "o conecta tu PC con Ollama por el hotspot."
                )
            )
        }
        return GeminiClient.askWithImage(
            apiKey, systemPrompt(), prompt, imageBase64,
            useGoogleSearch = search, history = history
        )
    }
    fun reply(text: String, speakIt: Boolean = true) {
        addTurn("assistant", text)
        status = "Tócame y háblame"
        orbState = OrbState.IDLE
        if (speakIt) speak(text)
    }
    fun askAi(prompt: String, imageBase64: String? = null, search: Boolean = false) {
        orbState = OrbState.THINKING
        status = if (pcConnected && imageBase64 == null && !search)
            "Pensando en tu PC…" else "Pensando…"
        scope.launch {
            var spokeStreaming = false
            val result = askBrain(prompt, imageBase64, search) { sentence ->
                if (speakReplies && sentence.isNotBlank()) {
                    spokeStreaming = true
                    speak(sentence, flush = false)
                }
            }
            result.onSuccess { answer ->
                addTurn("assistant", answer)
                status = "Tócame y háblame"
                orbState = OrbState.IDLE
                if (!spokeStreaming) speak(answer)
                if (learnEnabled && apiKey.isNotBlank()) {
                    launch(Dispatchers.IO) {
                        val extraction = GeminiClient.ask(
                            apiKey,
                            "Extrae solo datos duraderos sobre $ownerName (gustos, rutinas, " +
                                "trabajo, familia, preferencias). Una línea por dato, máximo 2, " +
                                "o NADA si no hay nada nuevo.",
                            "$ownerName dijo: $prompt"
                        ).getOrNull().orEmpty()
                        withContext(Dispatchers.Main) {
                            extraction.lines().map { it.trim('-', ' ', '•') }
                                .filter { it.length in 8..110 && !it.equals("NADA", true) }
                                .forEach { learnFact(it) }
                        }
                    }
                }
            }.onFailure { error ->
                orbState = OrbState.ERROR
                reply(error.message ?: "Algo falló, $ownerName. Inténtalo otra vez.")
            }
        }
    }

    // ---------- Acciones nativas ----------
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun openIntent(intent: Intent, fail: String): Boolean = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        reply(fail)
        false
    }
    fun routeTo(destination: String, mode: String = "d") {
        val q = URLEncoder.encode(destination, "UTF-8")
        val nav = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q&mode=$mode"))
            .setPackage("com.google.android.apps.maps")
        if (!openIntent(nav, "No pude abrir Google Maps, $ownerName.")) {
            openIntent(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$q")
                ), "No pude abrir la ruta."
            )
        } else reply("Ruta lista hacia $destination. Buen camino, $ownerName.")
    }
    fun mapsSearch(query: String) {
        val q = URLEncoder.encode(query, "UTF-8")
        if (openIntent(
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q")),
                "No pude abrir Maps."
            )
        ) reply("Te muestro $query en Maps.")
    }
    fun findPhone(name: String): String? {
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) return null
        val target = normalize(name)
        var best: Pair<Int, String>? = null
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ), null, null, null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val display = cursor.getString(0) ?: continue
                    val number = cursor.getString(1) ?: continue
                    val norm = normalize(display)
                    val score = when {
                        norm == target -> 100
                        norm.startsWith(target) -> 80
                        norm.contains(target) -> 60
                        target.split(" ").any { it.length > 2 && norm.contains(it) } -> 40
                        else -> 0
                    }
                    if (score > 0 && (best == null || score > best!!.first)) {
                        best = score to number.filter { it.isDigit() || it == '+' }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return best?.second
    }
    fun openAppByName(rawName: String): Boolean {
        var name = normalize(rawName)
            .replace(Regex("\\b(por favor|la app|la aplicacion|app|aplicacion)\\b"), "")
            .trim()
        val aliases = mapOf(
            "whatsapp business" to "com.whatsapp.w4b",
            "whatsapp" to "com.whatsapp",
            "spotify" to "com.spotify.music",
            "youtube" to "com.google.android.youtube",
            "maps" to "com.google.android.apps.maps",
            "google maps" to "com.google.android.apps.maps",
            "chrome" to "com.android.chrome",
            "gmail" to "com.google.android.gm",
            "camara" to "com.google.android.GoogleCamera",
            "fotos" to "com.google.android.apps.photos",
            "reloj" to "com.google.android.deskclock",
            "ajustes" to "com.android.settings",
            "configuracion" to "com.android.settings"
        )
        aliases[name]?.let { pkg ->
            context.packageManager.getLaunchIntentForPackage(pkg)?.let {
                return openIntent(it, "No pude abrir $rawName.")
            }
        }
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = try {
            context.packageManager.queryIntentActivities(launcher, 0)
        } catch (_: Exception) {
            emptyList()
        }
        var bestScore = 0
        var bestIntent: Intent? = null
        for (info in apps) {
            val label = normalize(info.loadLabel(context.packageManager).toString())
            val score = when {
                label == name -> 100
                label.startsWith(name) -> 85
                label.contains(name) -> 70
                name.split(" ").filter { it.length > 2 }.any { label.contains(it) } -> 45
                else -> 0
            }
            if (score > bestScore) {
                bestScore = score
                bestIntent = Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(info.activityInfo.packageName, info.activityInfo.name)
            }
        }
        if (bestIntent != null && bestScore >= 45) {
            return openIntent(bestIntent, "No pude abrir $rawName.")
        }
        return false
    }
    fun mediaKey(code: Int, message: String) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        reply(message)
    }
    fun fetchWeather() {
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_COARSE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            reply("Necesito permiso de ubicación para el clima, $ownerName. Actívalo en el engrane.")
            return
        }
        orbState = OrbState.THINKING
        status = "Consultando el cielo…"
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val last = try {
            manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        } catch (_: Exception) {
            null
        }
        fun useLocation(location: Location?) {
            if (location == null) {
                reply("No alcanzo tu ubicación ahorita, $ownerName.")
                return
            }
            scope.launch {
                WeatherClient.currentSummary(location.latitude, location.longitude)
                    .onSuccess { reply(it) }
                    .onFailure { reply("No pude consultar el clima, $ownerName.") }
            }
        }
        if (last != null && System.currentTimeMillis() - last.time < 10 * 60 * 1000) {
            useLocation(last)
        } else {
            try {
                manager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER, 0L, 0f,
                    object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            manager.removeUpdates(this)
                            useLocation(location)
                        }
                        @Deprecated("deprecated")
                        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
                        override fun onProviderEnabled(p: String) {}
                        override fun onProviderDisabled(p: String) {}
                    }, Looper.getMainLooper()
                )
            } catch (_: Exception) {
                useLocation(last)
            }
        }
    }
    fun readScreen() {
        val service = JarvisAccessibilityService.instance
        if (service == null) {
            reply(
                "El lector de pantalla no está activado. En el engrane, en Permisos, " +
                    "activa Accesibilidad para $assistantName."
            )
            return
        }
        val text = service.captureNow().trim()
        if (text.isBlank()) {
            reply("No alcanzo a ver texto en esta pantalla, $ownerName.")
            return
        }
        askAi("Resume en español, breve y útil, lo que hay en esta pantalla:\n${text.take(3500)}")
    }

    // ---------- Comandos ----------
    fun runCommand(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return
        val lower = trimmed.lowercase(Locale("es", "MX"))
        val norm = normalize(trimmed)
        addTurn("user", trimmed)
        learnFromMessage(trimmed)
        stopSpeaking()

        // Confirmación pendiente (acciones con consecuencia)
        if (pendingConfirm != null &&
            (norm in listOf("si", "sí", "va", "dale", "hazlo", "confirmo", "ok") ||
                norm.startsWith("si "))
        ) {
            val action = pendingConfirm
            pendingConfirm = null
            action?.invoke()
            return
        }
        if (pendingConfirm != null && norm in listOf("no", "cancela", "mejor no")) {
            pendingConfirm = null
            reply("Cancelado, $ownerName. Sin rencores.")
            return
        }

        val alarmMatch = Regex(
            "(?i)(?:pon|crea|activa)?\\s*(?:una\\s+)?alarma.*?(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|de la mañana|de la tarde|de la noche)?"
        ).find(lower)
        val timerMatch = Regex(
            "(?i)(?:temporizador|timer).*?(\\d+)\\s*(minutos|min|segundos|seg|horas|hora)"
        ).find(lower)
        val routeMode = when {
            norm.contains("caminando") || norm.contains("a pie") -> "w"
            norm.contains("transporte") || norm.contains("camion") -> "r"
            norm.contains("bici") -> "b"
            else -> "d"
        }

        when {
            norm.contains("que puedes hacer") || norm.contains("tus capacidades") -> reply(
                "Puedo hablar contigo por voz o texto, abrir apps, crear rutas en Maps, " +
                    "alarmas, temporizadores, recordatorios, notas, calendario, clima, " +
                    "leer tu pantalla y notificaciones, mensajes, llamadas, linterna, " +
                    "música, analizar fotos y capturas, buscar en internet y pensar en " +
                    "tu PC Ubuntu cuando esté conectada. Y aprendo de ti, solo para ti."
            )
            alarmMatch != null && norm.contains("alarma") -> {
                var hour = alarmMatch.groupValues[1].toIntOrNull() ?: 7
                val minute = alarmMatch.groupValues[2].toIntOrNull() ?: 0
                val suffix = alarmMatch.groupValues[3]
                if ((suffix == "pm" || suffix.contains("tarde") || suffix.contains("noche")) &&
                    hour < 12
                ) hour += 12
                if ((suffix == "am" || suffix.contains("manana")) && hour == 12) hour = 0
                val intent = Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, "Despierta $ownerName")
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                if (openIntent(intent, "No pude crear la alarma."))
                    reply("Alarma puesta a las %02d:%02d, $ownerName.".format(hour, minute))
            }
            timerMatch != null -> {
                val amount = timerMatch.groupValues[1].toIntOrNull() ?: 5
                val unit = timerMatch.groupValues[2]
                val seconds = when {
                    unit.startsWith("hora") -> amount * 3600
                    unit.startsWith("min") -> amount * 60
                    else -> amount
                }
                val intent = Intent(AlarmClock.ACTION_SET_TIMER)
                    .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, assistantName)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                if (openIntent(intent, "No pude crear el temporizador."))
                    reply("Temporizador de $amount $unit corriendo.")
            }
            norm.startsWith("recuerdame") -> {
                val mins = Regex("(\\d+)\\s*minutos").find(norm)?.groupValues?.get(1)?.toIntOrNull()
                val what = trimmed.replace(
                    Regex("(?i)recu[eé]rdame( en \\d+ minutos)?"), ""
                ).trim().ifBlank { "tu recordatorio" }
                if (mins == null) {
                    reply("¿En cuántos minutos te lo recuerdo, $ownerName?")
                } else {
                    val alarmManager =
                        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                    val intent = Intent(context, ReminderReceiver::class.java)
                        .putExtra("texto", what)
                        .putExtra("asistente", assistantName)
                    val pending = PendingIntent.getBroadcast(
                        context, (System.currentTimeMillis() % 100000).toInt(), intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    try {
                        alarmManager.setAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP,
                            System.currentTimeMillis() + mins * 60_000L, pending
                        )
                        reply("Va. En $mins minutos te recuerdo: $what.")
                    } catch (_: Exception) {
                        reply("No pude programar el recordatorio, $ownerName.")
                    }
                }
            }
            norm.startsWith("agenda ") || norm.contains("crea un evento") -> {
                val title = trimmed.replace(
                    Regex("(?i)^(agenda|crea un evento)( un evento)?"), ""
                ).trim().ifBlank { "Evento" }
                val begin = System.currentTimeMillis() + 60 * 60 * 1000
                val intent = Intent(Intent.ACTION_INSERT)
                    .setData(CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.Events.TITLE, title)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + 60 * 60 * 1000)
                if (openIntent(intent, "No pude abrir el calendario."))
                    reply("Te abro el calendario con «$title» listo para guardar.")
            }
            norm.startsWith("anota ") || norm.startsWith("toma nota") -> {
                val note = trimmed.replace(Regex("(?i)^(anota|toma nota:? )"), "").trim()
                if (note.isNotBlank()) {
                    notes = notes + note
                    saveStringList(prefs, "jarvis_notes", notes)
                    reply("Anotado: $note")
                } else reply("¿Qué anoto, $ownerName?")
            }
            norm.contains("mis notas") -> reply(
                if (notes.isEmpty()) "No tienes notas guardadas conmigo, $ownerName."
                else "Tus notas: " + notes.takeLast(8).joinToString(". ")
            )
            norm.startsWith("mi trabajo es") || norm.startsWith("mi casa es") -> {
                val isWork = norm.contains("trabajo")
                val place = trimmed.substringAfter(" es ").trim()
                if (isWork) {
                    workPlace = place
                    prefs.edit().putString("place_work", place).apply()
                    reply("Guardado. Tu trabajo es $place. Di «llévame a mi trabajo» cuando quieras.")
                } else {
                    homePlace = place
                    prefs.edit().putString("place_home", place).apply()
                    reply("Guardado. Tu casa es $place.")
                }
            }
            (norm.contains("mi trabajo") || norm.contains("mi casa")) &&
                (norm.contains("ruta") || norm.contains("llevame") ||
                    norm.contains("como llego") || norm.contains("navega")) -> {
                val isWork = norm.contains("trabajo")
                val place = if (isWork) workPlace else homePlace
                if (place.isBlank()) {
                    reply(
                        "Aún no sé dónde es ${if (isWork) "tu trabajo" else "tu casa"}, " +
                            "$ownerName. Dime: «mi ${if (isWork) "trabajo" else "casa"} es…» " +
                            "con la dirección o el nombre como aparece en Maps."
                    )
                } else routeTo(place, routeMode)
            }
            norm.contains("ruta") || norm.contains("llevame") ||
                norm.contains("como llego") || norm.startsWith("navega a") -> {
                var destination = trimmed
                    .replace(Regex("(?i)^abre (google )?maps y "), "")
                    .replace(
                        Regex(
                            "(?i).*?(?:ruta|ll[eé]vame|c[oó]mo llego|navega)\\s+" +
                                "(?:para llegar\\s+)?(?:a|hacia|hasta)\\s+"
                        ), ""
                    )
                    .replace(Regex("(?i)\\s+(caminando|a pie|en transporte|en cami[oó]n|en bici|en coche|en auto)$"), "")
                    .trim()
                if (destination.isBlank() || destination.equals(trimmed, true)) {
                    reply("¿A dónde te llevo, $ownerName?")
                } else routeTo(destination, routeMode)
            }
            norm.startsWith("abre la pagina") || norm.startsWith("abre el sitio") -> {
                val site = trimmed.substringAfter(" ").substringAfter(" ").substringAfter(" ")
                    .trim().replace(" ", "")
                val url = if (site.startsWith("http")) site else "https://$site"
                if (openIntent(
                        Intent(Intent.ACTION_VIEW, Uri.parse(url)),
                        "No pude abrir esa página."
                    )
                ) reply("Abriendo $site.")
            }
            norm.startsWith("copia") -> {
                val text = trimmed.substringAfter(":").trim()
                    .ifBlank { turns.lastOrNull { it.role == "assistant" }?.text ?: "" }
                val clipboard =
                    context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText(assistantName, text))
                reply("Copiado al portapapeles.")
            }
            norm.startsWith("comparte") -> {
                val text = trimmed.substringAfter(":").trim()
                    .ifBlank { turns.lastOrNull { it.role == "assistant" }?.text ?: "" }
                val intent = Intent(Intent.ACTION_SEND)
                    .setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                openIntent(Intent.createChooser(intent, "Compartir"), "No pude compartir.")
            }
            norm.contains("ajustes de wifi") ->
                openIntent(Intent(Settings.ACTION_WIFI_SETTINGS), "No pude abrir Wi-Fi.")
            norm.contains("ajustes de bluetooth") ->
                openIntent(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "No pude abrir Bluetooth.")
            norm.contains("lee la pantalla") || norm.contains("que dice la pantalla") ||
                norm.contains("resume la pantalla") -> readScreen()
            norm.contains("lee mis correos") || norm.contains("correos nuevos") ||
                norm.contains("tengo correos") -> {
                val emails = MessageStore.recentEmails(3)
                if (emails.isEmpty()) reply(
                    "No veo correos recientes en tus notificaciones, $ownerName. " +
                        "Activa el acceso a notificaciones en el engrane si no está."
                ) else reply(
                    "Tus correos recientes: " + emails.joinToString(". ") {
                        "${it.sender}: ${it.text.take(120)}"
                    }
                )
            }
            norm.contains("lee mensajes") || norm.contains("ultimo mensaje") -> {
                val messages = MessageStore.recentMessages(3)
                if (messages.isEmpty()) reply("No veo mensajes recientes en notificaciones.")
                else reply(
                    "Mensajes recientes: " + messages.joinToString(". ") {
                        "${it.sender}: ${it.text.take(120)}"
                    }
                )
            }
            Regex("(?i)(?:manda|env[ií]a)(?:le)? (?:un )?(whatsapp|mensaje|sms) a (.+?)(?: que diga| diciendo|:) (.+)")
                .containsMatchIn(trimmed) -> {
                val m = Regex(
                    "(?i)(?:manda|env[ií]a)(?:le)? (?:un )?(whatsapp|mensaje|sms) a (.+?)(?: que diga| diciendo|:) (.+)"
                ).find(trimmed)!!
                val channel = m.groupValues[1].lowercase()
                val target = m.groupValues[2].trim()
                val body = m.groupValues[3].trim()
                val phone = findPhone(target)
                if (phone == null) {
                    reply(
                        "No encontré a $target en tus contactos, $ownerName. " +
                            "Revisa el nombre o el permiso de contactos."
                    )
                } else {
                    confirmText = "¿Mando por $channel a $target: «$body»?"
                    pendingConfirm = {
                        val digits = phone.filter { it.isDigit() }
                        val withCode = if (digits.length == 10) "52$digits" else digits
                        if (channel == "whatsapp") {
                            val url = "https://wa.me/$withCode?text=" +
                                URLEncoder.encode(body, "UTF-8")
                            if (openIntent(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(url)),
                                    "No pude abrir WhatsApp."
                                )
                            ) reply("WhatsApp abierto con el mensaje para $target. Tú tocas Enviar.")
                        } else {
                            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone"))
                                .putExtra("sms_body", body)
                            if (openIntent(intent, "No pude abrir mensajes."))
                                reply("Mensaje listo para $target. Tú tocas Enviar.")
                        }
                    }
                    reply(confirmText)
                }
            }
            norm.contains("clima") || norm.contains("temperatura") ||
                norm.contains("va a llover") || norm.contains("pronostico") -> fetchWeather()
            norm.contains("donde estoy") || norm.contains("mi ubicacion") -> {
                mapsSearch("mi ubicación")
            }
            Regex("(?i)(?:pon|reproduce|quiero escuchar) (.+?) en spotify")
                .containsMatchIn(trimmed) -> {
                val query = Regex("(?i)(?:pon|reproduce|quiero escuchar) (.+?) en spotify")
                    .find(trimmed)!!.groupValues[1]
                val intent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://open.spotify.com/search/" + URLEncoder.encode(query, "UTF-8"))
                ).setPackage("com.spotify.music")
                if (!openIntent(intent, "No pude abrir Spotify.")) {
                    openIntent(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse(
                                "https://open.spotify.com/search/" +
                                    URLEncoder.encode(query, "UTF-8")
                            )
                        ), "No pude abrir Spotify."
                    )
                }
                reply("Buscando $query en Spotify.")
            }
            norm.contains("pausa la musica") || norm == "pausa" ->
                mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE, "Música en pausa.")
            norm.contains("siguiente cancion") ->
                mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, "Siguiente canción.")
            norm.contains("cancion anterior") ->
                mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Canción anterior.")
            norm.contains("reanuda la musica") || norm.contains("pon play") ->
                mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, "A darle play.")
            norm.contains("enciende la linterna") || norm.contains("prende la linterna") ||
                norm.contains("apaga la linterna") -> {
                val on = !norm.contains("apaga")
                try {
                    val cameraManager =
                        context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                    val cameraId = cameraManager.cameraIdList.firstOrNull()
                    if (cameraId != null) {
                        cameraManager.setTorchMode(cameraId, on)
                        reply(if (on) "Linterna encendida." else "Linterna apagada.")
                    } else reply("No encontré la linterna, $ownerName.")
                } catch (_: Exception) {
                    reply("No pude controlar la linterna.")
                }
            }
            Regex("(?i)(?:llama|ll[aá]male|m[aá]rcale) a (.+)").containsMatchIn(trimmed) -> {
                val target = Regex("(?i)(?:llama|ll[aá]male|m[aá]rcale) a (.+)")
                    .find(trimmed)!!.groupValues[1].trim()
                val phone = findPhone(target)
                if (phone == null) reply("No encontré a $target en tus contactos.")
                else {
                    confirmText = "¿Llamo a $target?"
                    pendingConfirm = {
                        openIntent(
                            Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")),
                            "No pude abrir el teléfono."
                        )
                        reply("Marcador listo para $target.")
                    }
                    reply(confirmText)
                }
            }
            norm.contains("ve atras") -> {
                val service = JarvisAccessibilityService.instance
                if (service?.goBack() == true) reply("Listo, atrás.")
                else reply("Necesito accesibilidad activa para eso, $ownerName.")
            }
            norm.contains("ve a inicio") || norm.contains("pantalla de inicio") -> {
                val service = JarvisAccessibilityService.instance
                if (service?.goHome() == true) reply("A inicio.")
                else openIntent(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    "No pude ir a inicio."
                )
            }
            norm.contains("abre las notificaciones") -> {
                val service = JarvisAccessibilityService.instance
                if (service?.openNotifications() == true) reply("Notificaciones abiertas.")
                else reply("Necesito accesibilidad activa para eso.")
            }
            norm.contains("desliza hacia abajo") -> {
                if (JarvisAccessibilityService.instance?.scrollDown() == true) reply("Bajando.")
                else reply("Necesito accesibilidad activa para deslizar.")
            }
            norm.contains("desliza hacia arriba") -> {
                if (JarvisAccessibilityService.instance?.scrollUp() == true) reply("Subiendo.")
                else reply("Necesito accesibilidad activa para deslizar.")
            }
            Regex("(?i)(?:toca|pulsa|presiona) (.+)").containsMatchIn(trimmed) -> {
                val label = Regex("(?i)(?:toca|pulsa|presiona) (.+)")
                    .find(trimmed)!!.groupValues[1].trim()
                if (JarvisAccessibilityService.instance?.clickByText(label) == true)
                    reply("Toqué «$label».")
                else reply("No encontré «$label» en pantalla, $ownerName.")
            }
            norm.contains("sube el volumen") || norm.contains("baja el volumen") ||
                norm.contains("silencia") -> {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                when {
                    norm.contains("silencia") -> audio.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0
                    )
                    norm.contains("sube") -> audio.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE,
                        AudioManager.FLAG_SHOW_UI
                    )
                    else -> audio.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER,
                        AudioManager.FLAG_SHOW_UI
                    )
                }
                reply("Volumen ajustado.")
            }
            norm.contains("cerca de mi") || norm.contains("donde hay") ||
                norm.contains("en maps") -> {
                val query = trimmed
                    .replace(Regex("(?i)^b[uú]sca(me)? "), "")
                    .replace(Regex("(?i) en maps| en el mapa"), "")
                    .trim()
                mapsSearch(query)
            }
            Regex("(?i)(?:abre|abrir|inicia|lanza) (?:la app |la aplicaci[oó]n )?(.+)")
                .containsMatchIn(trimmed) &&
                !norm.contains("camara") && !norm.contains("notificaciones") -> {
                val appName = Regex(
                    "(?i)(?:abre|abrir|inicia|lanza) (?:la app |la aplicaci[oó]n )?(.+)"
                ).find(trimmed)!!.groupValues[1].trim()
                if (openAppByName(appName)) reply("Abriendo $appName.")
                else reply("No encontré la app $appName en tu Pixel, $ownerName.")
            }
            norm.contains("que ves") && lastPhoto != null -> {
                askAi("Describe lo que ves y dime lo importante para $ownerName.", lastPhoto)
            }
            else -> {
                val needsSearch = norm.startsWith("busca") || norm.contains("noticias") ||
                    norm.contains("precio de") || norm.contains("cuanto cuesta") ||
                    norm.contains("hoy") && (norm.contains("partido") || norm.contains("dolar"))
                askAi(trimmed, search = needsSearch)
            }
        }
    }

    // ---------- Escucha ----------
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    fun startListening() {
        stopSpeaking()
        if (onlyMyVoice && JarvisPrefs.string(prefs, "voice_print", "").isBlank()) {
            reply("Activa primero tu huella de voz en el engrane, $ownerName.")
            return
        }
        if (onlyMyVoice) {
            orbState = OrbState.LISTENING
            status = "Verificando tu voz… di tu orden"
            scope.launch(Dispatchers.IO) {
                val recording = VoicePrint.record(maxSeconds = 9)
                withContext(Dispatchers.Main) {
                    if (recording == null) {
                        orbState = OrbState.ERROR
                        reply("No te escuché bien, $ownerName. Otra vez, cerca del teléfono.")
                        return@withContext
                    }
                    val stored = VoicePrint.decode(JarvisPrefs.string(prefs, "voice_print", ""))
                    val similarity = VoicePrint.similarity(
                        VoicePrint.features(recording.pcm), stored
                    )
                    if (similarity < 0.72f) {
                        orbState = OrbState.ERROR
                        status = "Esa no es tu voz"
                        addTurn("assistant", "Esa no es la voz de $ownerName. Solo respondo a él.")
                        return@withContext
                    }
                    orbState = OrbState.THINKING
                    status = "Tu voz. Transcribiendo…"
                    launch {
                        val text = GeminiClient.transcribeAudio(apiKey, recording.wavBase64)
                            .getOrNull()?.trim().orEmpty()
                        if (text.isBlank()) reply("Te reconocí, pero no entendí la orden.")
                        else runCommand(text)
                    }
                }
            }
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            reply("El reconocimiento de voz no está disponible en este Pixel.")
            return
        }
        recognizer?.destroy()
        val speech = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = speech
        speech.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                orbState = OrbState.LISTENING
                status = "Te escucho, $ownerName"
            }
            override fun onBeginningOfSpeech() {
                status = "Te escucho…"
            }
            override fun onRmsChanged(rmsdB: Float) {
                voiceLevel = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                voiceLevel = 0f
                if (orbState == OrbState.LISTENING) {
                    orbState = OrbState.THINKING
                    status = "Entendido. Procesando…"
                }
            }
            override fun onError(error: Int) {
                voiceLevel = 0f
                partial = ""
                if (orbState == OrbState.LISTENING || orbState == OrbState.THINKING) {
                    orbState = OrbState.IDLE
                    status = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No te escuché. Tócame otra vez"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            "Falta permiso de micrófono"
                        else -> "Tócame y háblame"
                    }
                }
            }
            override fun onResults(results: Bundle?) {
                voiceLevel = 0f
                partial = ""
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isBlank()) {
                    orbState = OrbState.IDLE
                    status = "No te escuché. Tócame otra vez"
                } else runCommand(text)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            speech.startListening(intent)
        } catch (_: Exception) {
            reply("No pude abrir el micrófono, $ownerName.")
        }
    }
    fun enrollVoice(onDone: (String) -> Unit) {
        scope.launch(Dispatchers.IO) {
            val vectors = mutableListOf<FloatArray>()
            for (i in 1..3) {
                withContext(Dispatchers.Main) {
                    status = "Grabando tu voz $i de 3: di «Hola $assistantName, soy $ownerName»"
                    orbState = OrbState.LISTENING
                    toast("Muestra $i de 3: di «Hola $assistantName, soy $ownerName»")
                }
                val recording = VoicePrint.record(maxSeconds = 6)
                if (recording == null) {
                    withContext(Dispatchers.Main) {
                        orbState = OrbState.IDLE
                        onDone("No se grabó bien la muestra $i. Busca un lugar sin ruido.")
                    }
                    return@launch
                }
                vectors.add(VoicePrint.features(recording.pcm))
                delay(500)
            }
            val average = VoicePrint.average(vectors)
            prefs.edit().putString("voice_print", VoicePrint.encode(average))
                .putBoolean("only_my_voice", true).apply()
            withContext(Dispatchers.Main) {
                onlyMyVoice = true
                orbState = OrbState.IDLE
                status = "Tócame y háblame"
                onDone("Huella de voz guardada solo en tu Pixel. Ya respondo solo a ti.")
            }
        }
    }

    // ---------- Cámara / galería ----------
    fun bitmapToBase64(bitmap: Bitmap): String {
        val scaled = if (bitmap.width > 1280) {
            val ratio = 1280f / bitmap.width
            Bitmap.createScaledBitmap(
                bitmap, 1280, (bitmap.height * ratio).roundToInt(), true
            )
        } else bitmap
        val stream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, stream)
        return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val bitmap = result.data?.extras?.get("data") as? Bitmap
        if (bitmap != null) {
            val encoded = bitmapToBase64(bitmap)
            lastPhoto = encoded
            addTurn("user", "📷 Foto")
            askAi("Describe lo que ves y dime lo importante para $ownerName.", encoded)
        }
    }
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val bitmap = try {
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it)
                    }
                } catch (_: Exception) {
                    null
                }
                withContext(Dispatchers.Main) {
                    if (bitmap == null) reply("No pude leer esa imagen, $ownerName.")
                    else {
                        val encoded = bitmapToBase64(bitmap)
                        lastPhoto = encoded
                        addTurn("user", "🖼️ Captura")
                        askAi(
                            "Analiza esta captura: qué dice, qué importa y qué debería " +
                                "hacer $ownerName.",
                            encoded
                        )
                    }
                }
            }
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }
    fun requestCorePermissions() {
        val wanted = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.READ_CONTACTS
        )
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        permissionLauncher.launch(wanted.toTypedArray())
    }

    LaunchedEffect(startListening, onboarded) {
        if (startListening && onboarded) {
            delay(600)
            startListening()
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = palette.primary,
            secondary = palette.secondary,
            background = palette.background,
            surface = palette.surface,
            onSurface = palette.onSurface
        )
    ) {
        JarvisBackdrop(palette) {
            if (!onboarded) {
                OnboardingScreen(
                    palette = palette,
                    ownerName = ownerName,
                    assistantName = assistantName,
                    apiKey = apiKey,
                    onPalette = {
                        paletteId = it
                        prefs.edit().putString("palette", it).apply()
                    },
                    onOwner = {
                        ownerName = it
                        prefs.edit().putString("owner_name", it).apply()
                    },
                    onAssistant = {
                        assistantName = it
                        prefs.edit().putString("assistant_name", it).apply()
                    },
                    onApiKey = {
                        apiKey = GeminiClient.cleanApiKey(it)
                        prefs.edit().putString("gemini_api_key", apiKey).apply()
                    },
                    onPersonality = { s, m, r ->
                        sarcasm = s; mischief = m; roughness = r
                        prefs.edit()
                            .putFloat("p_sarcasmo", s)
                            .putFloat("p_picardia", m)
                            .putFloat("p_groseria", r).apply()
                    },
                    onPermissions = { requestCorePermissions() },
                    onFinish = {
                        prefs.edit().putBoolean("uno_onboarded", true).apply()
                        onboarded = true
                        requestCorePermissions()
                        reply(
                            "Listo, $ownerName. Soy $assistantName, hecho solo para ti. " +
                                "Tócame el orbe y dime qué necesitas."
                        )
                    }
                )
            } else if (showSettings) {
                SettingsScreen(
                    palette = palette,
                    prefs = prefs,
                    ownerName = ownerName,
                    assistantName = assistantName,
                    apiKey = apiKey,
                    ollamaUrl = ollamaUrl,
                    ollamaModel = ollamaModel,
                    usePcFirst = usePcFirst,
                    pcConnected = pcConnected,
                    kindness = kindness, sarcasm = sarcasm,
                    mischief = mischief, roughness = roughness,
                    learnEnabled = learnEnabled,
                    onlyMyVoice = onlyMyVoice,
                    continuous = continuous,
                    speakReplies = speakReplies,
                    britishVoice = britishVoice,
                    voiceRate = voiceRate, voicePitch = voicePitch,
                    homePlace = homePlace, workPlace = workPlace,
                    profileFacts = profileFacts,
                    notes = notes,
                    onClose = { showSettings = false },
                    onPalette = {
                        paletteId = it
                        prefs.edit().putString("palette", it).apply()
                    },
                    onOwner = {
                        ownerName = it
                        prefs.edit().putString("owner_name", it).apply()
                    },
                    onAssistant = {
                        assistantName = it
                        prefs.edit().putString("assistant_name", it).apply()
                    },
                    onApiKey = {
                        apiKey = GeminiClient.cleanApiKey(it)
                        prefs.edit().putString("gemini_api_key", apiKey).apply()
                    },
                    onOllamaUrl = {
                        ollamaUrl = it
                        prefs.edit().putString("ollama_url", it).apply()
                    },
                    onOllamaModel = {
                        ollamaModel = it
                        prefs.edit().putString("ollama_model", it).apply()
                    },
                    onUsePc = {
                        usePcFirst = it
                        prefs.edit().putBoolean("use_ollama", it).apply()
                    },
                    onPersonality = { k, s, m, r ->
                        kindness = k; sarcasm = s; mischief = m; roughness = r
                        prefs.edit()
                            .putFloat("p_amabilidad", k)
                            .putFloat("p_sarcasmo", s)
                            .putFloat("p_picardia", m)
                            .putFloat("p_groseria", r).apply()
                    },
                    onLearn = {
                        learnEnabled = it
                        prefs.edit().putBoolean("learn_enabled", it).apply()
                    },
                    onOnlyMyVoice = {
                        onlyMyVoice = it
                        prefs.edit().putBoolean("only_my_voice", it).apply()
                    },
                    onContinuous = {
                        continuous = it
                        prefs.edit().putBoolean("continuous", it).apply()
                    },
                    onSpeakReplies = {
                        speakReplies = it
                        prefs.edit().putBoolean("speak_replies", it).apply()
                    },
                    onBritish = {
                        britishVoice = it
                        prefs.edit().putBoolean("british_voice", it).apply()
                        applyVoice(tts)
                    },
                    onVoiceRate = {
                        voiceRate = it
                        prefs.edit().putFloat("voice_rate", it).apply()
                        applyVoice(tts)
                    },
                    onVoicePitch = {
                        voicePitch = it
                        prefs.edit().putFloat("voice_pitch", it).apply()
                        applyVoice(tts)
                    },
                    onHome = {
                        homePlace = it
                        prefs.edit().putString("place_home", it).apply()
                    },
                    onWork = {
                        workPlace = it
                        prefs.edit().putString("place_work", it).apply()
                    },
                    onEnroll = { enrollVoice { msg -> toast(msg); reply(msg) } },
                    onForgetFact = { fact ->
                        profileFacts = profileFacts - fact
                        saveStringList(prefs, "user_profile", profileFacts)
                    },
                    onClearProfile = {
                        profileFacts = emptyList()
                        saveStringList(prefs, "user_profile", emptyList())
                    },
                    onClearHistory = {
                        turns.clear()
                        prefs.edit().remove("uno_history").apply()
                    },
                    onClearNotes = {
                        notes = emptyList()
                        saveStringList(prefs, "jarvis_notes", emptyList())
                    },
                    onPermissions = { requestCorePermissions() },
                    onTestPc = { done ->
                        scope.launch {
                            val result = OllamaClient.testConnection(ollamaUrl)
                            pcConnected = result.isSuccess
                            done(
                                result.fold(
                                    { models ->
                                        "PC conectada. Modelos: " +
                                            models.joinToString(", ").ifBlank { ollamaModel }
                                    },
                                    { "Sin conexión: ${it.message}" }
                                )
                            )
                        }
                    },
                    onDiscoverPc = { done ->
                        scope.launch {
                            status = "Buscando tu PC en la red…"
                            val found = OllamaClient.discoverBridge()
                            if (found != null) {
                                ollamaUrl = found
                                prefs.edit().putString("ollama_url", found).apply()
                                pcConnected = true
                                done("PC encontrada en $found")
                            } else done(
                                "No encontré tu PC. Revisa hotspot encendido, " +
                                    "PC conectada y el puente corriendo."
                            )
                            status = "Tócame y háblame"
                        }
                    }
                )
            } else {
                HomeScreen(
                    palette = palette,
                    assistantName = assistantName,
                    ownerName = ownerName,
                    pcConnected = pcConnected,
                    usePcFirst = usePcFirst,
                    orbState = orbState,
                    voiceLevel = voiceLevel,
                    status = status,
                    partial = partial,
                    turns = turns,
                    input = input,
                    onInput = { input = it },
                    onOrbTap = {
                        if (orbState == OrbState.SPEAKING) {
                            stopSpeaking()
                            startListening()
                        } else if (orbState == OrbState.LISTENING) {
                            recognizer?.stopListening()
                        } else startListening()
                    },
                    onSend = {
                        val text = input.trim()
                        if (text.isNotBlank()) {
                            input = ""
                            runCommand(text)
                        }
                    },
                    onCamera = {
                        cameraLauncher.launch(Intent(MediaStore.ACTION_IMAGE_CAPTURE))
                    },
                    onGallery = { galleryLauncher.launch("image/*") },
                    onSettings = { showSettings = true },
                    onSuggestion = { runCommand(it) },
                    onStop = { stopSpeaking() }
                )
            }
        }
    }
}
