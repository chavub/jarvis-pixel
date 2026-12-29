package com.jarvis.pixel

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.PowerManager
import android.view.KeyEvent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.ContactsContract
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class MainActivity : ComponentActivity() {

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_AUTO_LISTEN, false)) {
            autoListenRequested.value = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.getBooleanExtra(EXTRA_AUTO_LISTEN, false) == true) {
            autoListenRequested.value = true
        }
        setContent {
            // Tema oscuro: sin esto, Material usa el esquema claro y el texto
            // de los campos sale oscuro sobre el fondo oscuro (ilegible).
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF00E5FF),
                    background = Color(0xFF040914),
                    surface = Color(0xFF0A1D2F),
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                JarvisAssistantScreen()
            }
        }
    }

    companion object {
        const val EXTRA_AUTO_LISTEN = "auto_listen"

        /** La burbuja flotante pide abrir JARVIS escuchando de inmediato. */
        val autoListenRequested = mutableStateOf(false)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JarvisAssistantScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("jarvis_prefs", Context.MODE_PRIVATE) }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    var apiKey by remember { mutableStateOf(GeminiClient.cleanApiKey(prefs.getString("gemini_api_key", "").orEmpty())) }
    var promptText by remember { mutableStateOf("") }
    var replyText by remember { mutableStateOf("Listo. Configura tu API Key y activa permisos.") }
    var statusText by remember { mutableStateOf("EN ESPERA // PIXEL 7 PRO") }
    var isListening by remember { mutableStateOf(false) }
    var translateMode by remember { mutableStateOf(false) }
    var targetLang by remember { mutableStateOf("en-US") }
    var lastPhotoBase64 by remember { mutableStateOf<String?>(null) }
    var lastPhotoBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var pendingPhotoAnalysis by remember { mutableStateOf(false) }
    // Voz natural de México por defecto; la británica queda como opción.
    var naturalVoiceMode by remember {
        mutableStateOf(prefs.getBoolean("natural_voice_mx", true))
    }
    var isSpeaking by remember { mutableStateOf(false) }
    var voiceLevel by remember { mutableFloatStateOf(0f) }
    var lastUtteranceId by remember { mutableStateOf("") }
    var continuousConversation by remember {
        mutableStateOf(prefs.getBoolean("continuous_conversation", false))
    }
    var pendingListen by remember { mutableStateOf(false) }
    var locationInfoText by remember { mutableStateOf("") }
    var weatherInfoText by remember { mutableStateOf("") }
    var lastLatitude by remember { mutableStateOf<Double?>(null) }
    var lastLongitude by remember { mutableStateOf<Double?>(null) }
    var pendingLocationAction by remember { mutableStateOf("both") }

    // Personalidad ajustable (0 a 100), guardada en preferencias.
    var kindnessLevel by remember {
        mutableFloatStateOf(prefs.getInt("personality_kindness", 80).toFloat())
    }
    var sarcasmLevel by remember {
        mutableFloatStateOf(prefs.getInt("personality_sarcasm", 55).toFloat())
    }
    var playfulnessLevel by remember {
        mutableFloatStateOf(prefs.getInt("personality_playfulness", 60).toFloat())
    }
    var rudenessLevel by remember {
        mutableFloatStateOf(prefs.getInt("personality_rudeness", 25).toFloat())
    }
    var overlayRunning by remember { mutableStateOf(JarvisOverlayService.isRunning) }

    // Modo híbrido Ollama en la computadora de casa.
    var hybridOllama by remember {
        mutableStateOf(prefs.getBoolean("hybrid_ollama", false))
    }
    var ollamaUrl by remember {
        mutableStateOf(prefs.getString("ollama_url", "http://192.168.1.100:8765").orEmpty())
    }
    var ollamaModel by remember {
        mutableStateOf(prefs.getString("ollama_model", "qwen2.5:1.5b").orEmpty())
    }
    var ollamaStatus by remember { mutableStateOf("") }
    // Detección automática: ¿estamos conectados a la PC (Ollama) o
    // solo en el teléfono? Se revisa solo, sin tocar botones.
    var pcConnected by remember { mutableStateOf(false) }
    var pcLastCheckMs by remember { mutableStateOf(0L) }

    suspend fun refreshPcConnection(force: Boolean = false): Boolean {
        if (!hybridOllama) {
            pcConnected = false
            return false
        }
        val nowMs = System.currentTimeMillis()
        if (!force && nowMs - pcLastCheckMs < 15000) return pcConnected
        pcLastCheckMs = nowMs
        pcConnected = OllamaClient.isReachable(ollamaUrl)
        return pcConnected
    }
    fun modeContext(): String =
        if (pcConnected) {
            "Modo actual: estás conectado a la computadora Ubuntu de José " +
                "vía Ollama por la red local/hotspot; piensas en la PC, pero " +
                "las acciones del teléfono (alarmas, apps, WhatsApp, " +
                "linterna, pantalla) se ejecutan nativamente en el Pixel."
        } else {
            "Modo actual: estás SOLO en el teléfono de José, NO estás " +
                "conectado a Ubuntu ni a Ollama en este momento; nunca digas " +
                "que sí lo estás. Las acciones del teléfono (alarmas, " +
                "temporizadores, abrir apps, WhatsApp, linterna, leer " +
                "pantalla) las ejecutas nativamente en el Pixel sin la PC."
        }
    var showSettings by remember { mutableStateOf(false) }

    // Módulo de aprendizaje: JARVIS aprende de José y su personalidad.
    var learnEnabled by remember {
        mutableStateOf(prefs.getBoolean("learn_enabled", true))
    }
    var userProfile by remember {
        val loaded = mutableListOf<String>()
        try {
            val arr = org.json.JSONArray(
                prefs.getString("user_profile", "[]") ?: "[]"
            )
            for (i in 0 until arr.length()) loaded.add(arr.getString(i))
        } catch (_: Exception) {
        }
        mutableStateOf<List<String>>(loaded)
    }
    // Solo mi voz: huella vocal registrada de José.
    var onlyMyVoice by remember {
        mutableStateOf(prefs.getBoolean("only_my_voice", false))
    }
    var voiceEnrolled by remember {
        mutableStateOf(prefs.getString("voice_print", "").orEmpty().isNotBlank())
    }
    var voiceStatus by remember { mutableStateOf("") }

    fun saveProfile() {
        val arr = org.json.JSONArray()
        userProfile.forEach { arr.put(it) }
        prefs.edit().putString("user_profile", arr.toString()).apply()
    }
    fun profilePrompt(): String =
        if (userProfile.isEmpty()) ""
        else " Lo que has aprendido de José: " +
            userProfile.joinToString("; ") +
            ". Úsalo para personalizar respuestas y anticiparte, sin " +
            "recitarlo como lista."
    fun learnFact(fact: String) {
        val clean = fact.trim().trimEnd('.')
        if (clean.length < 8 || clean.length > 140) return
        if (userProfile.any { it.equals(clean, ignoreCase = true) }) return
        userProfile = (userProfile + clean).takeLast(40)
        saveProfile()
    }
    fun learnFromMessage(message: String) {
        if (!learnEnabled) return
        val lower = message.lowercase()
        // Aprendizaje local inmediato de gustos y datos declarados.
        listOf(
            "me gusta ", "me encanta ", "prefiero ", "odio ",
            "no me gusta ", "mi comida favorita es ", "trabajo en ",
            "vivo en ", "me llamo ", "mi nombre es "
        ).forEach { marker ->
            val idx = lower.indexOf(marker)
            if (idx >= 0) {
                learnFact("José dijo: " + message.substring(idx).take(100))
            }
        }
        // Extracción con Gemini en segundo plano (personalidad, rutinas,
        // gustos, familia, trabajo, forma de hablar).
        if (apiKey.isNotBlank() && message.length > 25) {
            scope.launch {
                val res = GeminiClient.ask(
                    apiKey,
                    "Extrae datos duraderos sobre José y su personalidad " +
                        "del mensaje: gustos, rutinas, trabajo, familia, " +
                        "preferencias, forma de ser. Responde SOLO un JSON " +
                        "array de frases cortas en español, máximo 3. Si no " +
                        "hay nada duradero, responde [].",
                    message
                )
                res.onSuccess { out ->
                    try {
                        val start = out.indexOf('[')
                        val end = out.lastIndexOf(']')
                        if (start >= 0 && end > start) {
                            val arr = org.json.JSONArray(
                                out.substring(start, end + 1)
                            )
                            for (i in 0 until arr.length()) {
                                learnFact(arr.getString(i))
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    // Historial de conversación persistente: JARVIS recuerda el hilo
    // (como Gemini) para continuar tareas y confirmaciones con "sí".
    var chatHistory by remember {
        val loaded = mutableListOf<Pair<String, String>>()
        try {
            val arr = org.json.JSONArray(
                prefs.getString("chat_history", "[]") ?: "[]"
            )
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                loaded.add(item.getString("role") to item.getString("text"))
            }
        } catch (_: Exception) {
        }
        mutableStateOf<List<Pair<String, String>>>(loaded)
    }
    fun rememberTurn(role: String, text: String) {
        if (text.isBlank()) return
        chatHistory = (chatHistory + (role to text.take(1500))).takeLast(30)
        val arr = org.json.JSONArray()
        chatHistory.forEach { turn ->
            arr.put(
                org.json.JSONObject()
                    .put("role", turn.first)
                    .put("text", turn.second)
            )
        }
        prefs.edit().putString("chat_history", arr.toString()).apply()
    }
    fun historyTranscript(): String =
        chatHistory.takeLast(12).joinToString("\n") { turn ->
            (if (turn.first == "assistant") "JARVIS: " else "José: ") + turn.second
        }

    fun saveOllamaSettings() {
        prefs.edit()
            .putBoolean("hybrid_ollama", hybridOllama)
            .putString("ollama_url", ollamaUrl.trim())
            .putString("ollama_model", ollamaModel.trim())
            .apply()
    }

    /**
     * Cerebro híbrido: en casa pregunta primero a Ollama en la PC
     * (rápido en red local, sin gastar cuota); si la PC no responde,
     * o si la pregunta necesita búsqueda en internet/foto, usa Gemini.
     */
    suspend fun askAi(
        systemPrompt: String,
        userPrompt: String,
        useSearch: Boolean = false,
        imageBase64: String? = null
    ): Result<String> {
        if (hybridOllama && refreshPcConnection() && !useSearch && imageBase64 == null) {
            val local = OllamaClient.ask(
                ollamaUrl, ollamaModel, systemPrompt,
                "Historial:\n" + historyTranscript() +
                    "\nJosé: " + userPrompt
            )
            if (local.isSuccess) return local
            pcConnected = false
            if (apiKey.isBlank()) {
                return Result.failure(
                    IllegalStateException(
                        "No pude llegar a Ollama en tu computadora " +
                            "(${local.exceptionOrNull()?.message}). Revisa que la PC esté " +
                            "encendida, en la misma red y con Ollama escuchando en la red."
                    )
                )
            }
            // La PC no respondió: respaldo automático con Gemini.
        }
        return GeminiClient.askWithImage(
            apiKey, systemPrompt, userPrompt, imageBase64,
            useGoogleSearch = useSearch,
            history = chatHistory
        )
    }

    fun savePersonality() {
        prefs.edit()
            .putInt("personality_kindness", kindnessLevel.toInt())
            .putInt("personality_sarcasm", sarcasmLevel.toInt())
            .putInt("personality_playfulness", playfulnessLevel.toInt())
            .putInt("personality_rudeness", rudenessLevel.toInt())
            .apply()
    }

    fun personalityPrompt(): String {
        fun level(value: Float): String = when {
            value < 20 -> "casi nada"
            value < 45 -> "un poco"
            value < 70 -> "bastante"
            else -> "mucho"
        }
        return "Personalidad ajustada por el usuario: amabilidad ${level(kindnessLevel)} " +
            "(${kindnessLevel.toInt()}/100), sarcasmo ${level(sarcasmLevel)} " +
            "(${sarcasmLevel.toInt()}/100), picardía y humor pícaro mexicano " +
            "${level(playfulnessLevel)} (${playfulnessLevel.toInt()}/100), " +
            "grosería leve ${level(rudenessLevel)} (${rudenessLevel.toInt()}/100). " +
            "Sé sarcástico con cariño, nunca cruel: la broma va sobre la situación, " +
            "no contra el usuario. Si la grosería es mayor a cero, puedes soltar " +
            "de vez en cuando una expresión leve y coloquial de México, con medida " +
            "y solo si el momento lo aguanta; nada de insultos fuertes ni ofensas. " +
            "La amabilidad manda: aunque bromees, siempre ayuda de verdad."
    }

    var mediaVol by remember {
        mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat())
    }
    val maxMedia = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat() }

    // Voz natural en español de México: se elige la mejor voz es-MX del
    // teléfono (de red y alta calidad si existe, suena mucho menos robótica
    // que la local) con tono y ritmo normales. Como opción queda la voz
    // británica grave estilo película.
    fun applyVoice(engine: TextToSpeech?) {
        engine ?: return
        try {
            if (naturalVoiceMode) {
                val mexicanVoices = engine.voices.orEmpty().filter {
                    it.locale.language == "es" && it.locale.country == "MX"
                }.ifEmpty {
                    engine.voices.orEmpty().filter { it.locale.language == "es" }
                }
                val preferred = mexicanVoices.maxByOrNull { voice ->
                    var score = voice.quality
                    if (voice.isNetworkConnectionRequired) score += 1000
                    if (voice.locale.country == "MX") score += 500
                    score
                }
                if (preferred != null) {
                    engine.voice = preferred
                } else {
                    engine.language = Locale("es", "MX")
                }
                engine.setPitch(1.0f)
                engine.setSpeechRate(1.0f)
            } else {
                val britishVoices = engine.voices.orEmpty().filter {
                    it.locale.language == "en" && it.locale.country == "GB"
                }
                val preferred = britishVoices.maxByOrNull { voice ->
                    var score = voice.quality
                    val name = voice.name.lowercase()
                    if (name.contains("male") || name.contains("-gbb") || name.contains("-gbd")) {
                        score += 1000
                    }
                    if (voice.isNetworkConnectionRequired) score += 100
                    score
                }
                if (preferred != null) {
                    engine.voice = preferred
                } else {
                    engine.language = Locale.UK
                }
                engine.setPitch(0.82f)
                engine.setSpeechRate(0.96f)
            }
        } catch (_: Exception) {
            // Si el motor de voz no acepta la voz elegida, se queda la actual.
        }
    }

    val tts = remember {
        var instance: TextToSpeech? = null
        instance = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                applyVoice(instance)
                instance?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        isSpeaking = true
                    }

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == lastUtteranceId) {
                            isSpeaking = false
                            voiceLevel = 0f
                            // Conversación fluida: al terminar de hablar, escucha otra vez.
                            if (continuousConversation) {
                                pendingListen = true
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        isSpeaking = false
                        voiceLevel = 0f
                    }
                })
            }
        }
        instance
    }

    LaunchedEffect(naturalVoiceMode) {
        applyVoice(tts)
    }

    // Nivel de voz simulado mientras JARVIS habla, para que los anillos
    // vibren al ritmo de la voz (Android no entrega la amplitud del TTS).
    LaunchedEffect(isSpeaking) {
        if (isSpeaking) {
            var tick = 0
            while (isSpeaking) {
                tick++
                val wave = (sin(tick * 0.9) * 0.5 + 0.5).toFloat()
                voiceLevel = (0.35f + wave * 0.45f + Random.nextFloat() * 0.2f)
                    .coerceIn(0f, 1f)
                delay(80)
            }
        } else {
            voiceLevel = 0f
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            tts?.stop()
            tts?.shutdown()
        }
    }

    fun speak(text: String) {
        val clean = text
            .replace(Regex("[#*_`>]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isEmpty()) return
        // Frase por frase, con pausas naturales: suena mucho menos robótico
        // que leer todo el párrafo de corrido.
        val sentences = clean.split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val stamp = System.currentTimeMillis()
        sentences.forEachIndexed { index, sentence ->
            val utteranceId = "jarvis_${stamp}_$index"
            if (index == sentences.lastIndex) {
                lastUtteranceId = utteranceId
            }
            tts?.speak(
                sentence,
                if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                null,
                utteranceId
            )
        }
    }

    /** Habla una frase encolada, sin interrumpir lo anterior (streaming). */
    fun speakQueued(text: String) {
        val clean = text.replace(Regex("[#*_`>]"), "").trim()
        if (clean.isEmpty()) return
        val utteranceId = "jarvis_stream_${System.nanoTime()}"
        lastUtteranceId = utteranceId
        tts?.speak(clean, TextToSpeech.QUEUE_ADD, null, utteranceId)
    }

    fun toggleOverlay() {
        if (JarvisOverlayService.isRunning) {
            context.startService(
                Intent(context, JarvisOverlayService::class.java).apply {
                    action = JarvisOverlayService.ACTION_STOP
                }
            )
            overlayRunning = false
            statusText = "BURBUJA OCULTA"
            return
        }
        if (!Settings.canDrawOverlays(context)) {
            val msg = "Para aparecer flotando sobre otras apps necesito el permiso " +
                "de mostrar sobre otras aplicaciones. Te abro el ajuste."
            replyText = msg
            speak(msg)
            try {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            } catch (_: Exception) {
                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            }
            return
        }
        val intent = Intent(context, JarvisOverlayService::class.java)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
        overlayRunning = true
        statusText = "JARVIS FLOTANTE ACTIVO"
        replyText = "Ahí me quedo flotando, con mis anillos naranjas. " +
            "Tócame para abrirme, arrástrame para moverme y mantén presionado para ocultarme."
        speak("Ahí me quedo flotando. Tócame cuando me necesites.")
    }


    // Apoyo visual: se abre la app de cámara del teléfono (no requiere el
    // permiso CAMERA porque la foto la toma la app de cámara) y al volver,
    // la foto se manda automáticamente a Gemini para que la describa.
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap != null) {
            val out = java.io.ByteArrayOutputStream()
            bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out)
            lastPhotoBitmap = bitmap
            lastPhotoBase64 =
                android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
            statusText = "CAPTURA LISTA PARA ANALIZAR"
            if (apiKey.isBlank()) {
                replyText = "Foto lista. Pega tu Gemini API Key abajo y pregúntame qué se ve."
            } else {
                replyText = "Foto lista. Analizando lo que se ve..."
                pendingPhotoAnalysis = true
            }
        } else {
            statusText = "CAPTURA CANCELADA"
        }
    }

    // Subir captura de pantalla o imagen de la galería para analizarla.
    val imagePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            try {
                val input = context.contentResolver.openInputStream(uri)
                val original = android.graphics.BitmapFactory.decodeStream(input)
                input?.close()
                if (original != null) {
                    val maxSide = 1280
                    val scale = minOf(
                        1f,
                        maxSide.toFloat() / maxOf(original.width, original.height)
                    )
                    val bitmap = if (scale < 1f) {
                        android.graphics.Bitmap.createScaledBitmap(
                            original,
                            (original.width * scale).toInt(),
                            (original.height * scale).toInt(),
                            true
                        )
                    } else {
                        original
                    }
                    val out = java.io.ByteArrayOutputStream()
                    bitmap.compress(
                        android.graphics.Bitmap.CompressFormat.JPEG, 85, out
                    )
                    lastPhotoBitmap = bitmap
                    lastPhotoBase64 = android.util.Base64.encodeToString(
                        out.toByteArray(), android.util.Base64.NO_WRAP
                    )
                    statusText = "CAPTURA LISTA PARA ANALIZAR"
                    replyText = "Captura recibida. Analizando lo que se ve..."
                    pendingPhotoAnalysis = true
                }
            } catch (e: Exception) {
                replyText = "No pude abrir esa imagen: ${e.message}"
            }
        }
    }

    fun openCamera() {
        try {
            cameraLauncher.launch(null)
        } catch (e: Exception) {
            statusText = "CÁMARA NO DISPONIBLE"
            replyText = "No pude abrir la cámara: ${e.message}"
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            statusText = "PERMISO DE MICRÓFONO DENEGADO"
        }
    }

    val callRoleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        statusText = "ROL DE LLAMADAS ACTUALIZADO"
    }

    // --- Ubicación y clima en tiempo real ---
    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun handleLocation(location: Location, action: String) {
        lastLatitude = location.latitude
        lastLongitude = location.longitude
        scope.launch {
            val place = withContext(Dispatchers.IO) {
                try {
                    @Suppress("DEPRECATION")
                    val addresses = Geocoder(context, Locale("es", "MX"))
                        .getFromLocation(location.latitude, location.longitude, 1)
                    val address = addresses?.firstOrNull()
                    listOfNotNull(
                        address?.subLocality,
                        address?.locality,
                        address?.adminArea
                    ).distinct().joinToString(", ").ifBlank {
                        address?.getAddressLine(0).orEmpty()
                    }
                } catch (_: Exception) {
                    ""
                }
            }
            val coords = String.format(
                Locale.US, "%.5f, %.5f", location.latitude, location.longitude
            )
            locationInfoText = if (place.isNotBlank()) {
                "Ubicación: $place ($coords)"
            } else {
                "Ubicación: $coords"
            }

            var weatherSummary = ""
            if (action == "weather" || action == "both") {
                statusText = "CONSULTANDO CLIMA..."
                val weather = WeatherClient.currentSummary(location.latitude, location.longitude)
                weather.onSuccess { summary ->
                    weatherSummary = summary
                    weatherInfoText = summary
                }.onFailure { err ->
                    weatherSummary = "No pude consultar el clima: ${err.message}"
                    weatherInfoText = weatherSummary
                }
            }

            val msg = when (action) {
                "location" -> if (place.isNotBlank()) {
                    "Se encuentra en $place, señor. Coordenadas: $coords."
                } else {
                    "Su ubicación es $coords, señor."
                }
                "weather" -> if (place.isNotBlank()) {
                    "En $place, señor: $weatherSummary"
                } else {
                    weatherSummary
                }
                else -> buildString {
                    if (place.isNotBlank()) append("Se encuentra en $place, señor. ")
                    append(weatherSummary)
                }
            }
            replyText = msg
            statusText = "LISTO"
            speak(msg)
        }
    }

    fun fetchLocation(action: String) {
        val locationManager =
            context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (locationManager == null) {
            replyText = "No pude acceder al servicio de ubicación."
            return
        }
        statusText = "OBTENIENDO UBICACIÓN..."
        try {
            val providers = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )
            val lastKnown = providers
                .mapNotNull { provider ->
                    try {
                        locationManager.getLastKnownLocation(provider)
                    } catch (_: Exception) {
                        null
                    }
                }
                .maxByOrNull { it.time }
            val isFresh = lastKnown != null &&
                System.currentTimeMillis() - lastKnown.time < 10 * 60 * 1000
            if (isFresh && lastKnown != null) {
                handleLocation(lastKnown, action)
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val provider = if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    LocationManager.GPS_PROVIDER
                } else {
                    LocationManager.NETWORK_PROVIDER
                }
                locationManager.getCurrentLocation(
                    provider,
                    CancellationSignal(),
                    context.mainExecutor
                ) { location ->
                    if (location != null) {
                        handleLocation(location, action)
                    } else if (lastKnown != null) {
                        handleLocation(lastKnown, action)
                    } else {
                        statusText = "SIN UBICACIÓN"
                        replyText = "No pude obtener su ubicación. Active la ubicación del teléfono e inténtelo de nuevo."
                        speak(replyText)
                    }
                }
            } else if (lastKnown != null) {
                handleLocation(lastKnown, action)
            } else {
                statusText = "SIN UBICACIÓN"
                replyText = "No pude obtener su ubicación. Active la ubicación del teléfono e inténtelo de nuevo."
                speak(replyText)
            }
        } catch (e: SecurityException) {
            statusText = "PERMISO DE UBICACIÓN DENEGADO"
            replyText = "Necesito permiso de ubicación para darle el clima y decirle dónde está."
        } catch (e: Exception) {
            statusText = "ERROR DE UBICACIÓN"
            replyText = "No pude obtener su ubicación: ${e.message}"
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) {
            fetchLocation(pendingLocationAction)
        } else {
            statusText = "PERMISO DE UBICACIÓN DENEGADO"
            replyText = "Sin permiso de ubicación no puedo darle el clima de su zona ni decirle dónde está, señor."
            speak(replyText)
        }
    }

    fun requestLocationAndWeather(action: String) {
        pendingLocationAction = action
        if (hasLocationPermission()) {
            fetchLocation(action)
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    fun openMapsSearch(query: String) {
        val lat = lastLatitude
        val lon = lastLongitude
        val uri = if (lat != null && lon != null) {
            Uri.parse("geo:$lat,$lon?q=${Uri.encode(query)}")
        } else {
            Uri.parse("geo:0,0?q=${Uri.encode(query)}")
        }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            val msg = "Abriendo en Maps: $query, señor."
            replyText = msg
            statusText = "MAPS"
            speak(msg)
        } catch (e: Exception) {
            replyText = "No pude abrir Maps: ${e.message}"
        }
    }


    // --- Correos, mensajes y lectura de pantalla ---
    fun readEmails() {
        val emails = MessageStore.recentEmails(3)
        if (emails.isEmpty()) {
            val msg = "No tengo correos recientes capturados. Revisa que el acceso a " +
                "notificaciones esté activado y que Gmail te avise de los correos nuevos; " +
                "en cuanto llegue uno, te lo puedo leer."
            replyText = msg
            statusText = "SIN CORREOS"
            speak(msg)
            return
        }
        val msg = buildString {
            append("Tienes ${emails.size} correo(s) reciente(s). ")
            emails.forEachIndexed { index, email ->
                append("${index + 1}. De ${email.sender}: ${email.text}. ")
            }
        }
        replyText = msg
        statusText = "CORREOS"
        speak(msg)
    }

    fun composeEmail(recipient: String, subject: String, body: String) {
        try {
            val intent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:${Uri.encode(recipient)}")
                if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
                if (body.isNotBlank()) putExtra(Intent.EXTRA_TEXT, body)
            }
            context.startActivity(intent)
            val msg = "Te abrí el correo listo para enviar. Solo revisa y toca enviar."
            replyText = msg
            statusText = "CORREO"
            speak(msg)
        } catch (e: Exception) {
            replyText = "No pude abrir la app de correo: ${e.message}"
        }
    }

    fun normalizeText(value: String): String {
        val normalized = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
        return normalized.replace(Regex("\\p{Mn}+"), "").lowercase().trim()
    }

    fun findPhoneForName(name: String): String? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        return try {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.TYPE
            )
            val wanted = normalizeText(name)
            var best: Pair<Int, String>? = null
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val number = cursor.getString(0).orEmpty()
                    val display = normalizeText(cursor.getString(1).orEmpty())
                    val type = cursor.getInt(2)
                    if (number.isBlank() || display.isBlank()) continue
                    var score = when {
                        display == wanted -> 100
                        display.startsWith(wanted) -> 80
                        display.split(" ").any { it == wanted } -> 70
                        display.contains(wanted) -> 50
                        wanted.split(" ").all { display.contains(it) } -> 40
                        else -> 0
                    }
                    if (score == 0) continue
                    if (type == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE) score += 10
                    if (best == null || score > best!!.first) best = score to number
                }
            }
            best?.second
        } catch (_: Exception) {
            null
        }
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val msg = if (granted) {
            "Listo, ya puedo buscar contactos. Repíteme a quién le mando el mensaje."
        } else {
            "Sin permiso de contactos solo puedo mandar mensajes a números que me digas."
        }
        replyText = msg
        speak(msg)
    }

    fun sendMessageTo(channel: String, target: String, body: String) {
        val digitsOnly = target.filter { it.isDigit() || it == '+' }
        val looksLikePhone = digitsOnly.count { it.isDigit() } >= 7 &&
            target.all { it.isDigit() || it in "+ -()" }
        val phone = if (looksLikePhone) {
            digitsOnly
        } else {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                return
            }
            findPhoneForName(target)
        }
        try {
            when {
                channel.contains("whatsapp") && phone != null -> {
                    var number = phone.filter { it.isDigit() }
                    // WhatsApp pide lada de país: número mexicano de 10 dígitos.
                    if (number.length == 10) number = "52$number"
                    // El lector de pantalla tocará "Enviar" solo.
                    ScreenStore.whatsAppSendUntil = System.currentTimeMillis() + 45_000
                    val intent = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://wa.me/$number?text=${Uri.encode(body)}")
                    ).apply { setPackage("com.whatsapp") }
                    context.startActivity(intent)
                }
                channel.contains("whatsapp") -> {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        setPackage("com.whatsapp")
                        putExtra(Intent.EXTRA_TEXT, body)
                    }
                    context.startActivity(intent)
                }
                phone != null -> {
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone")).apply {
                        putExtra("sms_body", body)
                    }
                    context.startActivity(intent)
                }
                else -> {
                    val msg = "No encontré a $target en tus contactos. Dime su número y lo mando."
                    replyText = msg
                    speak(msg)
                    return
                }
            }
            val msg = if (channel.contains("whatsapp") &&
                JarvisAccessibilityService.instance != null
            ) {
                "Enviando el WhatsApp a $target."
            } else {
                "Te dejé el mensaje para $target listo. Solo toca enviar."
            }
            replyText = msg
            statusText = "MENSAJE"
            speak(msg)
        } catch (e: Exception) {
            replyText = "No pude abrir la app de mensajes: ${e.message}"
        }
    }


    // --- Control de aplicaciones ---
    fun openAppByName(appName: String): Boolean {
        var wanted = normalizeText(appName)
            .replace(Regex("\\b(por favor|porfavor|jarvis)\\b"), "")
            .replace(Regex("^(abre|abrir|inicia|lanza)\\s+"), "")
            .replace(Regex("^(la|el|una|un)\\s+"), "")
            .replace(Regex("^(app|aplicacion)\\s+"), "")
            .replace(Regex("^(la|el)\\s+"), "")
            .trim().trimEnd('.', '!', '?')
        if (wanted.isBlank()) return false
        val known = mapOf(
            "spotify" to "com.spotify.music",
            "whatsapp" to "com.whatsapp",
            "whatsapp business" to "com.whatsapp.w4b",
            "wa business" to "com.whatsapp.w4b",
            "youtube" to "com.google.android.youtube",
            "gmail" to "com.google.android.gm",
            "correo" to "com.google.android.gm",
            "maps" to "com.google.android.apps.maps",
            "mapas" to "com.google.android.apps.maps",
            "chrome" to "com.android.chrome",
            "telegram" to "org.telegram.messenger",
            "instagram" to "com.instagram.android",
            "facebook" to "com.facebook.katana",
            "messenger" to "com.facebook.orca",
            "tiktok" to "com.zhiliaoapp.musically",
            "netflix" to "com.netflix.mediaclient",
            "camara" to "com.google.android.GoogleCamera",
            "fotos" to "com.google.android.apps.photos",
            "ajustes" to "com.android.settings",
            "configuracion" to "com.android.settings",
            "telefono" to "com.google.android.dialer",
            "mensajes" to "com.google.android.apps.messaging",
            "reloj" to "com.google.android.deskclock",
            "calculadora" to "com.google.android.calculator",
            "archivos" to "com.google.android.apps.nbu.files",
            "files" to "com.google.android.apps.nbu.files",
            "drive" to "com.google.android.apps.docs",
            "calendario" to "com.google.android.calendar",
            "contactos" to "com.google.android.contacts",
            "gemini" to "com.google.android.apps.bard",
            "play store" to "com.android.vending",
            "tienda" to "com.android.vending",
            "waze" to "com.waze",
            "amazon" to "com.amazon.mShop.android.shopping",
            "mercado libre" to "com.mercadolibre",
            "bbva" to "com.bancomer.mbanking",
            "x" to "com.twitter.android",
            "twitter" to "com.twitter.android"
        )
        val pm = context.packageManager
        fun launch(pkg: String): Boolean {
            return try {
                val intent = pm.getLaunchIntentForPackage(pkg) ?: return false
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            } catch (_: Exception) {
                false
            }
        }
        known[wanted]?.let { if (launch(it)) return true }
        // Alias parcial: "spotify por favor", "whatsapp business", etc.
        known.entries.firstOrNull { wanted.startsWith(it.key) }
            ?.let { if (launch(it.value)) return true }
        return try {
            // Apps con icono en el lanzador: siempre visibles y abribles.
            val launcherIntent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
            val launchables = pm.queryIntentActivities(launcherIntent, 0)
            fun labelOf(info: android.content.pm.ResolveInfo): String =
                normalizeText(info.loadLabel(pm).toString())
            val wantedTokens = wanted.split(" ").filter { it.length > 2 }
            val match = launchables.firstOrNull { labelOf(it) == wanted }
                ?: launchables.firstOrNull { labelOf(it).startsWith(wanted) }
                ?: launchables.firstOrNull { labelOf(it).contains(wanted) }
                ?: launchables.firstOrNull { info ->
                    wantedTokens.isNotEmpty() &&
                        wantedTokens.all { labelOf(info).contains(it) }
                }
                ?: launchables.firstOrNull { info ->
                    normalizeText(info.activityInfo.packageName).contains(wanted)
                }
            if (match != null) {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    setClassName(
                        match.activityInfo.packageName,
                        match.activityInfo.name
                    )
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            } else {
                val apps = pm.getInstalledApplications(0)
                val appMatch = apps.firstOrNull {
                    normalizeText(pm.getApplicationLabel(it).toString())
                        .contains(wanted)
                }
                appMatch != null && launch(appMatch.packageName)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun openAppCommand(appName: String) {
        val clean = appName.trim().trimEnd('.', '!')
        if (openAppByName(clean)) {
            val msg = "Abriendo $clean."
            replyText = msg
            statusText = "APP"
            speak(msg)
        } else {
            val msg = "No encontré la app $clean instalada en tu teléfono."
            replyText = msg
            speak(msg)
        }
    }

    fun spotifySearch(query: String) {
        val q = query.trim()
        try {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("spotify:search:${Uri.encode(q)}")
            ).apply { setPackage("com.spotify.music") }
            context.startActivity(intent)
            val msg = "Buscando en Spotify: $q. Toca la canción y a darle."
            replyText = msg
            statusText = "SPOTIFY"
            speak(msg)
        } catch (_: Exception) {
            openAppCommand("spotify")
        }
    }

    fun mediaKey(keyCode: Int, msg: String) {
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        replyText = msg
        statusText = "MÚSICA"
        speak(msg)
    }

    var flashlightOn by remember { mutableStateOf(false) }

    fun setFlashlight(on: Boolean) {
        try {
            val cameraManager =
                context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (cameraId != null) {
                cameraManager.setTorchMode(cameraId, on)
                flashlightOn = on
                val msg = if (on) "Linterna encendida." else "Linterna apagada."
                replyText = msg
                speak(msg)
                return
            }
        } catch (_: Exception) {
        }
        replyText = "No pude controlar la linterna."
        speak(replyText)
    }

    fun callContact(target: String) {
        val digitsOnly = target.filter { it.isDigit() || it == '+' }
        val looksLikePhone = digitsOnly.count { it.isDigit() } >= 7 &&
            target.all { it.isDigit() || it in "+ -()" }
        val phone = if (looksLikePhone) digitsOnly else findPhoneForName(target)
        if (phone == null) {
            val msg = "No encontré a $target en tus contactos."
            replyText = msg
            speak(msg)
            return
        }
        val canCall = ContextCompat.checkSelfPermission(
            context, Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        try {
            val intent = Intent(
                if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL,
                Uri.parse("tel:$phone")
            )
            context.startActivity(intent)
            val msg = if (canCall) "Llamando a $target." else
                "Te dejé la llamada a $target lista, solo toca llamar."
            replyText = msg
            speak(msg)
        } catch (e: Exception) {
            replyText = "No pude llamar: ${e.message}"
        }
    }

    fun accessibilityAction(action: String, arg: String = "") {
        val service = JarvisAccessibilityService.instance
        if (service == null) {
            val msg = "Para controlar la pantalla necesito el lector activado. " +
                "Te abro Accesibilidad, activa JARVIS y vuelve."
            replyText = msg
            speak(msg)
            try {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (_: Exception) {
            }
            return
        }
        val ok = when (action) {
            "back" -> service.goBack()
            "home" -> service.goHome()
            "recents" -> service.openRecents()
            "notifications" -> service.openNotifications()
            "scroll_down" -> service.scrollDown()
            "scroll_up" -> service.scrollUp()
            "click" -> service.clickByText(arg)
            "type" -> service.typeText(arg)
            else -> false
        }
        val msg = if (ok) "Listo." else "No pude hacerlo en esta pantalla."
        replyText = msg
        speak(msg)
    }

    fun readScreen() {
        // Captura fresca en este instante, no solo lo último guardado.
        val screenText = JarvisAccessibilityService.instance?.captureNow()
            ?: ScreenStore.latestText
        if (screenText.isBlank()) {
            val msg = "Todavía no puedo leer la pantalla. Activa JARVIS en " +
                "Accesibilidad y luego abre la app que quieras que te lea."
            replyText = msg
            statusText = "LECTURA DE PANTALLA APAGADA"
            speak(msg)
            try {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (_: Exception) {
            }
            return
        }
        statusText = "LEYENDO PANTALLA..."
        scope.launch {
            val excerpt = screenText.take(6000)
            if (apiKey.isBlank() && !hybridOllama) {
                val msg = "Esto dice la pantalla: ${excerpt.take(700)}"
                replyText = msg
                statusText = "PANTALLA"
                speak(msg)
                return@launch
            }
            val res = askAi(
                "Eres JARVIS. Te paso el texto visible de la pantalla del usuario. " +
                    "Resúmelo en español de México, claro y breve, pensado para escucharse. " +
                    "Destaca lo importante: quién escribe, qué pide, fechas, montos o botones clave.",
                excerpt
            )
            res.onSuccess { out ->
                rememberTurn("user", "Lee la pantalla")
                rememberTurn("assistant", out)
                replyText = out
                statusText = "PANTALLA"
                speak(out)
            }.onFailure {
                val msg = "Esto dice la pantalla: ${excerpt.take(700)}"
                replyText = msg
                statusText = "PANTALLA"
                speak(msg)
            }
        }
    }

    fun runCommandOrAi(input: String) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return
        val lower = trimmed.lowercase()

        // Alarmas y temporizador: nativos del teléfono, sin PC ni IA.
        val alarmMatch = Regex(
            "(?i)(?:pon|programa|crea|activa)?\\s*(?:una\\s+)?alarma\\s+(?:a\\s+las\\s+|para\\s+las\\s+)?(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.|de la mañana|de la tarde|de la noche)?"
        ).find(lower)
        val wakeMatch = Regex(
            "(?i)despiértame\\s+(?:a\\s+las\\s+)?(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.|de la mañana|de la tarde|de la noche)?"
        ).find(lower)
        val alarm = alarmMatch ?: wakeMatch
        if (alarm != null) {
            var hour = alarm.groupValues[1].toIntOrNull() ?: 7
            val minute = alarm.groupValues[2].toIntOrNull() ?: 0
            val meridiem = alarm.groupValues[3]
            when {
                meridiem.contains("pm") || meridiem.contains("p.m") ||
                    meridiem.contains("tarde") || meridiem.contains("noche") ->
                    if (hour < 12) hour += 12
                meridiem.contains("am") || meridiem.contains("a.m") ||
                    meridiem.contains("mañana") ->
                    if (hour == 12) hour = 0
            }
            try {
                val intent = Intent(android.provider.AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(android.provider.AlarmClock.EXTRA_HOUR, hour)
                    putExtra(android.provider.AlarmClock.EXTRA_MINUTES, minute)
                    putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, "JARVIS")
                    putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                val msg = "Alarma programada en tu teléfono a las " +
                    "%02d:%02d.".format(hour, minute)
                replyText = msg
                statusText = "ALARMA CREADA"
                speak(msg)
            } catch (e: Exception) {
                replyText = "No pude crear la alarma: ${e.message}"
                speak(replyText)
            }
            return
        }
        val timerMatch = Regex(
            "(?i)(?:pon|programa|crea)?\\s*(?:un\\s+)?temporizador\\s+(?:de\\s+)?(\\d+)\\s*(segundos|minutos|horas)"
        ).find(lower)
        if (timerMatch != null) {
            val amount = timerMatch.groupValues[1].toIntOrNull() ?: 1
            val seconds = when (timerMatch.groupValues[2]) {
                "segundos" -> amount
                "horas" -> amount * 3600
                else -> amount * 60
            }
            try {
                val intent = Intent(android.provider.AlarmClock.ACTION_SET_TIMER).apply {
                    putExtra(android.provider.AlarmClock.EXTRA_LENGTH, seconds)
                    putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, "JARVIS")
                    putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                val msg = "Temporizador de $amount ${timerMatch.groupValues[2]} " +
                    "programado en tu teléfono."
                replyText = msg
                statusText = "TEMPORIZADOR CREADO"
                speak(msg)
            } catch (e: Exception) {
                replyText = "No pude crear el temporizador: ${e.message}"
                speak(replyText)
            }
            return
        }

        // Capacidades nativas ampliadas (paridad con Muse).
        fun replyAndSpeak(msg: String) {
            replyText = msg
            statusText = "LISTO"
            speak(msg)
        }
        when {
            lower.contains("qué puedes hacer") || lower.contains("que puedes hacer") ||
                lower.contains("tus capacidades") -> {
                replyAndSpeak(
                    "Puedo conversar y recordar el hilo, aprender de ti, " +
                        "reconocer solo tu voz, buscar en internet, ver con " +
                        "la cámara y analizar capturas, leer tu pantalla y " +
                        "correos, mandar WhatsApp y SMS, llamar, abrir apps, " +
                        "poner música en Spotify, programar alarmas, " +
                        "temporizadores, recordatorios y eventos, darte " +
                        "ubicación y clima, navegar en Maps, tomar notas, " +
                        "traducir y pensar en tu PC con Ollama cuando esté " +
                        "conectada. Pídeme algo."
                )
                return
            }
            lower.startsWith("recuérdame") || lower.startsWith("recuerdame") -> {
                val mins = Regex("(\\d+)\\s*minutos").find(lower)
                    ?.groupValues?.get(1)?.toIntOrNull()
                val what = trimmed.substringAfter("que", trimmed).trim()
                if (mins != null) {
                    val cal = java.util.Calendar.getInstance()
                    cal.add(java.util.Calendar.MINUTE, mins)
                    try {
                        val intent = Intent(
                            android.provider.AlarmClock.ACTION_SET_ALARM
                        ).apply {
                            putExtra(
                                android.provider.AlarmClock.EXTRA_HOUR,
                                cal.get(java.util.Calendar.HOUR_OF_DAY)
                            )
                            putExtra(
                                android.provider.AlarmClock.EXTRA_MINUTES,
                                cal.get(java.util.Calendar.MINUTE)
                            )
                            putExtra(
                                android.provider.AlarmClock.EXTRA_MESSAGE,
                                "Recordatorio: $what"
                            )
                            putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                        replyAndSpeak("Recordatorio en $mins minutos: $what")
                    } catch (e: Exception) {
                        replyAndSpeak("No pude crear el recordatorio: ${e.message}")
                    }
                } else {
                    replyAndSpeak("Dime en cuántos minutos te recuerdo.")
                }
                return
            }
            lower.contains("crea un evento") || lower.contains("agenda un evento") ||
                lower.startsWith("agenda ") -> {
                val title = trimmed
                    .substringAfter("evento", trimmed)
                    .removePrefix(":").trim()
                    .ifBlank { "Evento JARVIS" }
                try {
                    val intent = Intent(Intent.ACTION_INSERT).apply {
                        data = android.provider.CalendarContract.Events.CONTENT_URI
                        putExtra(android.provider.CalendarContract.Events.TITLE, title)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    replyAndSpeak("Te abro el calendario para agendar: $title")
                } catch (e: Exception) {
                    replyAndSpeak("No pude abrir el calendario: ${e.message}")
                }
                return
            }
            lower.startsWith("anota ") || lower.startsWith("toma nota") ||
                lower.startsWith("nota:") -> {
                val note = trimmed
                    .removePrefix("anota").removePrefix("toma nota")
                    .removePrefix("nota:").trim()
                val notes = prefs.getString("jarvis_notes", "").orEmpty()
                prefs.edit().putString(
                    "jarvis_notes",
                    (notes + "\n• " + note).trim()
                ).apply()
                replyAndSpeak("Anotado: $note")
                return
            }
            lower.contains("mis notas") || lower.contains("lee mis notas") -> {
                val notes = prefs.getString("jarvis_notes", "").orEmpty()
                replyAndSpeak(
                    if (notes.isBlank()) "No tienes notas guardadas conmigo."
                    else "Tus notas: $notes"
                )
                return
            }
            lower.startsWith("mi trabajo es ") ||
                lower.startsWith("mi casa es ") ||
                lower.startsWith("guarda mi trabajo") ||
                lower.startsWith("guarda mi casa") -> {
                val isWork = lower.contains("trabajo")
                val place = trimmed
                    .substringAfter(" es ", "")
                    .substringAfter(" en ", "")
                    .trim().trimEnd('.')
                if (place.isBlank()) {
                    replyAndSpeak(
                        "Dime la dirección o el nombre del lugar, " +
                            "por ejemplo: mi trabajo es Coffee Extreme."
                    )
                } else {
                    prefs.edit().putString(
                        if (isWork) "place_work" else "place_home", place
                    ).apply()
                    replyAndSpeak(
                        "Guardado. Tu ${if (isWork) "trabajo" else "casa"} " +
                            "es $place. Pídeme: llévame a mi " +
                            if (isWork) "trabajo." else "casa."
                    )
                }
                return
            }
            lower.contains("ruta a mi trabajo") ||
                lower.contains("ruta para llegar a mi trabajo") ||
                lower.contains("llévame a mi trabajo") ||
                lower.contains("llevame a mi trabajo") ||
                lower.contains("cómo llego a mi trabajo") ||
                lower.contains("como llego a mi trabajo") ||
                lower.contains("ruta a mi casa") ||
                lower.contains("llévame a mi casa") ||
                lower.contains("llevame a mi casa") ||
                lower.contains("cómo llego a mi casa") ||
                lower.contains("como llego a mi casa") -> {
                val isWork = lower.contains("trabajo")
                val dest = prefs.getString(
                    if (isWork) "place_work" else "place_home", ""
                ).orEmpty()
                if (dest.isBlank()) {
                    replyAndSpeak(
                        "Aún no sé dónde está tu " +
                            (if (isWork) "trabajo" else "casa") +
                            ". Dime: mi " +
                            (if (isWork) "trabajo" else "casa") +
                            " es, y la dirección o nombre del lugar."
                    )
                } else {
                    val mode = when {
                        lower.contains("caminando") || lower.contains("a pie") -> "w"
                        lower.contains("transporte") || lower.contains("camión") ||
                            lower.contains("camion") -> "r"
                        lower.contains("bici") -> "b"
                        else -> "d"
                    }
                    try {
                        val intent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse(
                                "google.navigation:q=${Uri.encode(dest)}&mode=$mode"
                            )
                        ).apply {
                            setPackage("com.google.android.apps.maps")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                        replyAndSpeak(
                            "Abriendo Google Maps con la ruta a tu " +
                                (if (isWork) "trabajo" else "casa") +
                                ": $dest."
                        )
                    } catch (e: Exception) {
                        replyAndSpeak("No pude abrir Maps: ${e.message}")
                    }
                }
                return
            }
            (lower.contains("ruta") || lower.contains("cómo llego") ||
                lower.contains("como llego") || lower.contains("llévame") ||
                lower.contains("llevame")) &&
                !lower.contains("mi trabajo") && !lower.contains("mi casa") -> {
                var dest = trimmed
                listOf(
                    Regex("(?i).*?(?:ruta|llévame|llevame|cómo llego|como llego)\\s+(?:para llegar\\s+)?(?:a|hacia|hasta)\\s+"),
                    Regex("(?i)^(?:abre|abrir)\\s+(?:google\\s+)?maps\\s+y\\s+")
                ).forEach { dest = dest.replace(it, "") }
                dest = dest.trim().trimEnd('.', '!')
                    .removeSuffix(" por favor").trim()
                if (dest.isBlank() || dest.length < 3 ||
                    normalizeText(dest) in listOf("google maps", "maps", "mapas")
                ) {
                    replyAndSpeak("¿A qué lugar quieres que cree la ruta?")
                } else {
                    val mode = when {
                        lower.contains("caminando") || lower.contains("a pie") -> "w"
                        lower.contains("transporte") || lower.contains("camión") ||
                            lower.contains("camion") -> "r"
                        lower.contains("bici") -> "b"
                        else -> "d"
                    }
                    try {
                        val intent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse(
                                "google.navigation:q=${Uri.encode(dest)}&mode=$mode"
                            )
                        ).apply {
                            setPackage("com.google.android.apps.maps")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                        replyAndSpeak("Creando la ruta a $dest en Google Maps.")
                    } catch (e: Exception) {
                        try {
                            val web = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse(
                                    "https://www.google.com/maps/dir/?api=1" +
                                        "&destination=${Uri.encode(dest)}"
                                )
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(web)
                            replyAndSpeak("Creando la ruta a $dest.")
                        } catch (e2: Exception) {
                            replyAndSpeak("No pude crear la ruta: ${e2.message}")
                        }
                    }
                }
                return
            }
            lower.contains("google maps") &&
                (lower.contains("ruta") || lower.contains("llévame") ||
                    lower.contains("llevame") || lower.contains("cómo llego") ||
                    lower.contains("como llego")) -> {
                val dest = trimmed
                    .substringAfter(" a ", "")
                    .substringAfter(" hacia ", "")
                    .trim().trimEnd('.')
                if (dest.isBlank() || dest.length < 3) {
                    replyAndSpeak("¿A dónde quieres la ruta en Google Maps?")
                } else {
                    try {
                        val intent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("google.navigation:q=${Uri.encode(dest)}")
                        ).apply {
                            setPackage("com.google.android.apps.maps")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                        replyAndSpeak("Ruta en Google Maps hacia $dest.")
                    } catch (e: Exception) {
                        replyAndSpeak("No pude abrir Maps: ${e.message}")
                    }
                }
                return
            }
            lower.startsWith("llévame a ") || lower.startsWith("llevame a ") ||
                lower.startsWith("navega a ") || lower.startsWith("cómo llego a ") ||
                lower.startsWith("como llego a ") -> {
                val dest = trimmed.substringAfter(" a ").trim()
                try {
                    val intent = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("google.navigation:q=${Uri.encode(dest)}")
                    ).apply {
                        setPackage("com.google.android.apps.maps")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    replyAndSpeak("Navegando a $dest.")
                } catch (e: Exception) {
                    replyAndSpeak("No pude abrir Maps: ${e.message}")
                }
                return
            }
            lower.startsWith("abre la página") || lower.startsWith("abre la pagina") ||
                lower.startsWith("abre el sitio") -> {
                val site = trimmed.substringAfterLast(" ").trim()
                val url = if (site.startsWith("http")) site else "https://$site"
                try {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(url))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    replyAndSpeak("Abriendo $site.")
                } catch (e: Exception) {
                    replyAndSpeak("No pude abrir la página: ${e.message}")
                }
                return
            }
            lower.contains("copia esto") || lower.startsWith("copia:") -> {
                val text = trimmed.substringAfter(":", trimmed).trim()
                val clipboard = context.getSystemService(
                    Context.CLIPBOARD_SERVICE
                ) as android.content.ClipboardManager
                clipboard.setPrimaryClip(
                    android.content.ClipData.newPlainText("JARVIS", text)
                )
                replyAndSpeak("Copiado al portapapeles.")
                return
            }
            lower.contains("comparte esto") || lower.startsWith("comparte:") -> {
                val text = trimmed.substringAfter(":", trimmed).trim()
                try {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(
                        Intent.createChooser(intent, "Compartir")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    replyAndSpeak("Elige con quién compartirlo.")
                } catch (e: Exception) {
                    replyAndSpeak("No pude compartir: ${e.message}")
                }
                return
            }
            lower.contains("ajustes de wifi") || lower.contains("ajustes de wi-fi") -> {
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                replyAndSpeak("Abriendo ajustes de Wi-Fi.")
                return
            }
            lower.contains("ajustes de bluetooth") -> {
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                replyAndSpeak("Abriendo ajustes de Bluetooth.")
                return
            }
        }

        // Comandos locales rápidos
        when {
            lower.contains("lee la pantalla") || lower.contains("qué dice la pantalla") ||
                lower.contains("que dice la pantalla") || lower.contains("resume la pantalla") ||
                lower.contains("qué hay en la pantalla") || lower.contains("que hay en la pantalla") -> {
                readScreen()
                return
            }
            lower.contains("lee mis correos") || lower.contains("lee los correos") ||
                lower.contains("revisa mis correos") || lower.contains("revisa los correos") ||
                lower.contains("último correo") || lower.contains("ultimo correo") ||
                lower.contains("correos nuevos") || lower.contains("tengo correos") -> {
                readEmails()
                return
            }
            lower.startsWith("responde el correo") -> {
                val body = trimmed.substringAfter("diciendo", "").trim()
                    .ifBlank { trimmed.removePrefix("responde el correo").trim() }
                val key = MessageStore.latestEmailKey()
                val ok = key != null && body.isNotEmpty() && MessageStore.sendReply(key, body)
                val msg = if (ok) {
                    "Respuesta al correo enviada."
                } else {
                    "Ese correo no se puede responder desde la notificación. Te abro el correo para que lo respondas."
                }
                replyText = msg
                speak(msg)
                if (!ok) composeEmail("", "", body)
                return
            }
            lower.contains("escribe un correo") || lower.contains("manda un correo") ||
                lower.contains("envía un correo") || lower.contains("envia un correo") -> {
                val emailRegex = Regex(
                    "(?i)correo a (\\S+@\\S+)\\s*(?:asunto (.+?))?\\s*(?:mensaje|diciendo) (.+)"
                )
                val match = emailRegex.find(trimmed)
                if (match != null) {
                    composeEmail(
                        recipient = match.groupValues[1],
                        subject = match.groupValues[2].trim(),
                        body = match.groupValues[3].trim()
                    )
                } else {
                    val body = trimmed
                        .substringAfter("diciendo", "")
                        .ifBlank { trimmed.substringAfter("correo", "").trim() }
                    composeEmail("", "", body.trim())
                }
                return
            }
            Regex(
                "(?i)(?:manda|envía|envia|escribe)(?: un)? (whatsapp|sms|mensaje de texto|mensaje) a (.+?) (?:diciendo|que diga) (.+)"
            ).containsMatchIn(trimmed) -> {
                val match = Regex(
                    "(?i)(?:manda|envía|envia|escribe)(?: un)? (whatsapp|sms|mensaje de texto|mensaje) a (.+?) (?:diciendo|que diga) (.+)"
                ).find(trimmed)
                if (match != null) {
                    sendMessageTo(
                        channel = match.groupValues[1].lowercase(),
                        target = match.groupValues[2].trim(),
                        body = match.groupValues[3].trim()
                    )
                    return
                }
            }
            lower.contains("silencia") || lower.contains("mute") -> {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                mediaVol = 0f
                val msg = "Multimedia silenciado."
                replyText = msg
                speak(msg)
                return
            }
            lower.contains("volumen al 50") || lower.contains("mitad de volumen") -> {
                val half = (maxMedia * 0.5f).toInt()
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, half, 0)
                mediaVol = half.toFloat()
                val msg = "Volumen multimedia al 50 por ciento."
                replyText = msg
                speak(msg)
                return
            }
            lower.startsWith("responde ") -> {
                val key = MessageStore.latestSenderKey
                val body = trimmed.drop("responde ".length).trim()
                val ok = key != null && body.isNotEmpty() && MessageStore.sendReply(key, body)
                val msg = if (ok) "Respuesta enviada." else "No encontré una notificación respondible reciente."
                replyText = msg
                speak(msg)
                return
            }
            lower.contains("lee mensajes") || lower.contains("último mensaje") -> {
                val msgData = MessageStore.latestSenderKey?.let { MessageStore.lastMessages[it] }
                val msg = if (msgData != null) {
                    "Último mensaje de ${msgData.sender}: ${msgData.text}"
                } else {
                    "Aún no he recibido mensajes."
                }
                replyText = msg
                speak(msg)
                return
            }
            lower.contains("dónde estoy") || lower.contains("donde estoy") ||
                lower.contains("mi ubicación") || lower.contains("mi ubicacion") -> {
                requestLocationAndWeather("location")
                return
            }
            lower.contains("clima") || lower.contains("temperatura") ||
                lower.contains("va a llover") || lower.contains("qué tiempo hace") ||
                lower.contains("que tiempo hace") || lower.contains("pronóstico") ||
                lower.contains("pronostico") -> {
                requestLocationAndWeather("weather")
                return
            }
            // --- Control de aplicaciones ---
            Regex("(?i)(?:pon|reproduce|busca|quiero escuchar) (.+?) en spotify")
                .containsMatchIn(trimmed) -> {
                val match = Regex("(?i)(?:pon|reproduce|busca|quiero escuchar) (.+?) en spotify")
                    .find(trimmed)
                spotifySearch(match?.groupValues?.get(1).orEmpty())
                return
            }
            lower.contains("pausa la música") || lower.contains("pausa la musica") ||
                lower == "pausa" || lower.contains("detén la música") ||
                lower.contains("deten la musica") -> {
                mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE, "Música en pausa.")
                return
            }
            lower.contains("siguiente canción") || lower.contains("siguiente cancion") ||
                lower.contains("cambia la canción") || lower.contains("cambia la cancion") -> {
                mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, "Siguiente canción.")
                return
            }
            lower.contains("canción anterior") || lower.contains("cancion anterior") -> {
                mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Canción anterior.")
                return
            }
            lower.contains("reanuda la música") || lower.contains("reanuda la musica") ||
                lower.contains("sigue la música") || lower.contains("pon play") -> {
                mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, "A darle play.")
                return
            }
            lower.contains("enciende la linterna") || lower.contains("prende la linterna") -> {
                setFlashlight(true)
                return
            }
            lower.contains("apaga la linterna") -> {
                setFlashlight(false)
                return
            }
            Regex("(?i)(?:llama|llámale|llamale|márcale|marcal[ea]) a (.+)")
                .containsMatchIn(trimmed) -> {
                val match = Regex("(?i)(?:llama|llámale|llamale|márcale|marcal[ea]) a (.+)")
                    .find(trimmed)
                callContact(match?.groupValues?.get(1)?.trim().orEmpty())
                return
            }
            lower == "regresa" || lower == "atrás" || lower == "atras" ||
                lower.contains("ve atrás") || lower.contains("ve atras") -> {
                accessibilityAction("back")
                return
            }
            lower.contains("ve a inicio") || lower.contains("pantalla de inicio") ||
                lower == "inicio" -> {
                accessibilityAction("home")
                return
            }
            lower.contains("apps recientes") || lower.contains("aplicaciones recientes") -> {
                accessibilityAction("recents")
                return
            }
            lower.contains("abre las notificaciones") ||
                lower.contains("muestra las notificaciones") -> {
                accessibilityAction("notifications")
                return
            }
            lower.contains("desliza hacia abajo") || lower.contains("baja la pantalla") -> {
                accessibilityAction("scroll_down")
                return
            }
            lower.contains("desliza hacia arriba") || lower.contains("sube la pantalla") -> {
                accessibilityAction("scroll_up")
                return
            }
            Regex("(?i)(?:toca|pulsa|presiona|dale clic a|haz clic en) (.+)")
                .containsMatchIn(trimmed) -> {
                val match = Regex("(?i)(?:toca|pulsa|presiona|dale clic a|haz clic en) (.+)")
                    .find(trimmed)
                accessibilityAction("click", match?.groupValues?.get(1)?.trim().orEmpty())
                return
            }
            Regex("(?i)escribe en (?:la pantalla|el campo) (.+)")
                .containsMatchIn(trimmed) -> {
                val match = Regex("(?i)escribe en (?:la pantalla|el campo) (.+)")
                    .find(trimmed)
                accessibilityAction("type", match?.groupValues?.get(1)?.trim().orEmpty())
                return
            }
            Regex("(?i)(?:abre|abrir|inicia|lanza) (?:la app |la aplicación |la aplicacion )?(.+)")
                .containsMatchIn(trimmed) &&
                !lower.contains("cámara") && !lower.contains("camara") &&
                !lower.contains("notificaciones") -> {
                val match = Regex(
                    "(?i)(?:abre|abrir|inicia|lanza) (?:la app |la aplicación |la aplicacion )?(.+)"
                ).find(trimmed)
                openAppCommand(match?.groupValues?.get(1)?.trim().orEmpty())
                return
            }
            ((lower.contains("cerca de mí") || lower.contains("cerca de mi") ||
                lower.contains("dónde hay") || lower.contains("donde hay") ||
                lower.contains("en maps") || lower.contains("en el mapa")) &&
                !lower.contains("internet") && !lower.contains("noticia")) -> {
                val query = trimmed
                    .replace(Regex("(?i)^busca(me)? "), "")
                    .replace(Regex("(?i) en maps| en el mapa"), "")
                    .trim()
                if (query.isNotEmpty()) {
                    openMapsSearch(query)
                    return
                }
            }
            lower.contains("abre la cámara") || lower.contains("abre la camara") ||
                lower.contains("ver con cámara") || lower.contains("ver con camara") -> {
                openCamera()
                return
            }
            (lower.contains("qué ves") || lower.contains("que ves")) && lastPhotoBase64 == null -> {
                replyText = "Primero toma una foto y luego te digo qué se ve."
                openCamera()
                return
            }
        }

        // Sin internet no hay Gemini: avisar claro en vez de fallar en silencio.
        val connectivity =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val capabilities = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
        val hasInternet = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        if (!hasInternet && !pcConnected) {
            statusText = "SIN INTERNET"
            replyText = "No tengo conexión a internet. Revisa tu Wi-Fi o datos móviles e inténtalo de nuevo."
            speak(replyText)
            return
        }

        statusText = "PROCESANDO..."
        val photo = lastPhotoBase64
        val aiPrompt = if (lower.contains("qué ves") || lower.contains("que ves")) {
            "Describe con detalle lo que se ve en la foto."
        } else {
            trimmed
        }
        scope.launch {
            val now = java.text.SimpleDateFormat(
                "EEEE d 'de' MMMM 'de' yyyy, HH:mm", Locale("es", "MX")
            ).format(java.util.Date())
            val locationContext = if (locationInfoText.isNotBlank()) {
                " ${locationInfoText}."
            } else {
                ""
            }
            val systemPrompt = if (translateMode) {
                "Eres JARVIS. Traduce en tiempo real lo que diga el usuario al idioma $targetLang. Responde solo la traducción clara y natural."
            } else {
                "Eres JARVIS, un asistente personal con personalidad: tranquilo, " +
                    "preciso y con un toque de ingenio. Habla en español de México, " +
                    "natural y fluido, como una conversación real, nada robótico ni acartonado. " +
                    "Frases cortas y claras, pensado para escucharse en voz alta: " +
                    "sin listas largas ni URLs. " + personalityPrompt() +
                    profilePrompt() + " " +
                    "Fecha y hora actuales: $now.$locationContext " +
                    "Si la pregunta requiere datos actuales (noticias, precios, horarios, " +
                    "tráfico, eventos), usa la búsqueda en internet y responde con el dato " +
                    "más reciente, mencionando la fuente por su nombre solo si importa. " +
                    "Tus capacidades en el teléfono: conversar con historial, " +
                    "aprender de José, buscar en internet, cámara y capturas, " +
                    "leer pantalla y correos, WhatsApp/SMS, llamadas, abrir " +
                    "apps, Spotify, alarmas, temporizadores, recordatorios, " +
                    "eventos, ubicación y clima, Maps, notas y traducción. " +
                    "Si José pide una acción que la app ejecuta nativamente, " +
                    "confírmala breve sin decir que no puedes. " +
                    modeContext() + " La computadora de José tiene Ubuntu con " +
                    "Ollama y JARVIS Bridge por el hotspot de su teléfono; nunca " +
                    "supongas Windows ni Mac. Recuerdas el historial de esta " +
                    "conversación: si José confirma con sí, hazlo, adelante o " +
                    "similar, continúa de inmediato la tarea que propusiste, sin " +
                    "volver a preguntar ni empezar de cero."
            }
            // Búsqueda en tiempo real para preguntas de datos actuales.
            val realtimeKeywords = listOf(
                "hoy", "ahora", "noticia", "precio", "dólar", "dolar", "tipo de cambio",
                "partido", "marcador", "tráfico", "trafico", "abierto", "horario",
                "cerca", "restaurante", "evento", "concierto", "cartelera", "vuelo",
                "quién ganó", "quien gano", "elecciones", "bolsa", "bitcoin",
                "gasolina", "actual", "última hora", "ultima hora"
            )
            val explicitSearch = lower.contains("busca") ||
                lower.contains("búscame") || lower.contains("buscame") ||
                lower.contains("investiga") || lower.contains("en internet") ||
                lower.contains("en google")
            val useSearch = !translateMode && photo == null &&
                (explicitSearch || realtimeKeywords.any { lower.contains(it) })
            if (useSearch) {
                statusText = "BUSCANDO EN INTERNET..."
            }
            // Híbrido con la PC: streaming frase por frase para que
            // JARVIS empiece a hablar sin esperar toda la respuesta.
            var spokeStreaming = false
            val usePc = hybridOllama && !useSearch && photo == null &&
                !translateMode && refreshPcConnection()
            val res = if (usePc) {
                statusText = "PENSANDO EN TU PC..."
                val streamed = OllamaClient.askStreaming(
                    ollamaUrl, ollamaModel, systemPrompt,
                    "Historial:\n" + historyTranscript() +
                        "\nJosé: " + aiPrompt
                ) { sentence ->
                    spokeStreaming = true
                    speakQueued(sentence)
                }
                if (streamed.isSuccess) {
                    streamed
                } else if (apiKey.isNotBlank()) {
                    pcConnected = false
                    // La PC no respondió: respaldo con Gemini.
                    askAi(systemPrompt, aiPrompt, useSearch = false)
                } else {
                    streamed
                }
            } else {
                askAi(systemPrompt, aiPrompt, useSearch = useSearch, imageBase64 = photo)
            }
            // La foto ya se usó; no la reenviamos en cada pregunta siguiente.
            lastPhotoBase64 = null
            res.onSuccess { out ->
                rememberTurn("user", aiPrompt)
                rememberTurn("assistant", out)
                learnFromMessage(aiPrompt)
                replyText = out
                statusText = "LISTO"
                if (!spokeStreaming) speak(out)
            }.onFailure { err ->
                replyText = "Error: ${err.message}"
                statusText = "ERROR DE RED/API"
            }
        }
    }

    // Detección automática de la PC cada 20 segundos.
    LaunchedEffect(hybridOllama, ollamaUrl) {
        while (true) {
            refreshPcConnection(force = true)
            kotlinx.coroutines.delay(20000)
        }
    }

    // Al volver de la cámara, analizar la foto sin esperar otra orden.
    LaunchedEffect(pendingPhotoAnalysis) {
        if (pendingPhotoAnalysis && lastPhotoBase64 != null) {
            pendingPhotoAnalysis = false
            runCommandOrAi("qué ves")
        }
    }

    fun enrollVoice() {
        val hasPerm = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        scope.launch {
            val vectors = mutableListOf<FloatArray>()
            for (sample in 1..3) {
                voiceStatus = "Muestra $sample de 3: di «Hola JARVIS, soy José»"
                statusText = "GRABANDO TU VOZ $sample/3"
                speak("Di: Hola JARVIS, soy José")
                kotlinx.coroutines.delay(1600)
                val recording = withContext(Dispatchers.IO) {
                    VoicePrint.record(maxSeconds = 5, stopOnSilence = true)
                }
                if (recording == null) {
                    voiceStatus = "No escuché la muestra $sample. Inténtalo otra vez."
                    return@launch
                }
                vectors.add(VoicePrint.features(recording.pcm))
            }
            val print = VoicePrint.average(vectors)
            prefs.edit().putString("voice_print", VoicePrint.encode(print)).apply()
            voiceEnrolled = true
            onlyMyVoice = true
            prefs.edit().putBoolean("only_my_voice", true).apply()
            voiceStatus = "Tu voz quedó registrada. Solo responderé a tu voz."
            statusText = "VOZ REGISTRADA"
            speak("Tu voz quedó registrada, José. Solo responderé a tu voz.")
        }
    }

    fun recordVerifyAndTranscribe() {
        scope.launch {
            isListening = true
            statusText = "ESCUCHANDO TU VOZ..."
            val recording = withContext(Dispatchers.IO) {
                VoicePrint.record(maxSeconds = 10, stopOnSilence = true)
            }
            isListening = false
            if (recording == null) {
                statusText = "NO TE ESCUCHÉ"
                replyText = "No escuché nada. Toca el botón y habla."
                return@launch
            }
            val enrolled = VoicePrint.decode(
                prefs.getString("voice_print", "").orEmpty()
            )
            val similarity = VoicePrint.similarity(
                VoicePrint.features(recording.pcm), enrolled
            )
            voiceStatus = "Parecido con tu voz: ${(similarity * 100).toInt()}%"
            if (similarity < 0.72f) {
                statusText = "VOZ NO RECONOCIDA"
                replyText = "Esa no es la voz de José. No respondo."
                speak("Esa no es la voz de José.")
                return@launch
            }
            statusText = "TRANSCRIBIENDO..."
            val res = GeminiClient.transcribeAudio(apiKey, recording.wavBase64)
            res.onSuccess { text ->
                val clean = text.trim()
                if (clean.isNotBlank()) {
                    promptText = clean
                    runCommandOrAi(clean)
                }
            }.onFailure { err ->
                replyText = "No pude transcribir: ${err.message}"
                statusText = "ERROR"
            }
        }
    }

    fun startVoiceRecognition() {
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (onlyMyVoice && voiceEnrolled) {
            recordVerifyAndTranscribe()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            statusText = "STT NO DISPONIBLE"
            return
        }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE,
                if (translateMode) "es-MX" else Locale.getDefault().toLanguageTag()
            )
            // Resultados parciales para una conversación más fluida.
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
                statusText = "ESCUCHANDO..."
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                voiceLevel = 0f
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                promptText = text
                runCommandOrAi(text)
                recognizer.destroy()
            }

            override fun onError(error: Int) {
                isListening = false
                voiceLevel = 0f
                statusText = "ERROR VOZ ($error)"
                recognizer.destroy()
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                voiceLevel = ((rmsdB + 2f) / 10f).coerceIn(0f, 1f)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (partial.isNotBlank()) {
                    promptText = partial
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        recognizer.startListening(intent)
    }

    // Al tocar la burbuja flotante, JARVIS abre y escucha de inmediato.
    val autoListenRequested by MainActivity.autoListenRequested
    LaunchedEffect(autoListenRequested) {
        if (autoListenRequested) {
            MainActivity.autoListenRequested.value = false
            delay(450)
            pendingListen = true
        }
    }

    // Conversación continua: tras hablar JARVIS, vuelve a escuchar solo.
    LaunchedEffect(pendingListen) {
        if (pendingListen) {
            pendingListen = false
            if (continuousConversation) {
                delay(450)
                startVoiceRecognition()
            }
        }
    }

    val cyan = Color(0xFF00E5FF)
    val darkBg = Color(0xFF040914)

    // Campos de texto legibles: fondo oscuro sólido, letras blancas y
    // borde/etiqueta en cian, tanto al escribir la pregunta como la API Key.
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = Color(0xFF0A1D2F),
        unfocusedContainerColor = Color(0xFF0A1D2F),
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        cursorColor = cyan,
        focusedBorderColor = cyan,
        unfocusedBorderColor = cyan.copy(alpha = 0.55f),
        focusedLabelColor = cyan,
        unfocusedLabelColor = cyan.copy(alpha = 0.85f),
        focusedPlaceholderColor = Color.White.copy(alpha = 0.55f),
        unfocusedPlaceholderColor = Color.White.copy(alpha = 0.55f)
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(darkBg, Color(0xFF071626), darkBg)))
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "J.A.R.V.I.S.",
                color = cyan,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 6.sp,
                fontFamily = FontFamily.Monospace
            )
            OutlinedButton(onClick = { showSettings = !showSettings }) {
                Text(
                    if (showSettings) "✕ CERRAR" else "⚙",
                    color = Color(0xFFFF7A00),
                    fontSize = 18.sp
                )
            }
        }
        if (showSettings) {
            Text(
                text = "CONFIGURACIÓN",
                color = Color(0xFFFF7A00),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp
            )
        }
        Text(
            text = statusText,
            color = cyan.copy(alpha = 0.75f),
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace
        )

        Spacer(modifier = Modifier.height(14.dp))
        JarvisCoreRing(
            modifier = Modifier.size(if (showSettings) 110.dp else 270.dp),
            color = Color(0xFFFF7A00),
            active = isListening || isSpeaking,
            level = voiceLevel
        )
        Spacer(modifier = Modifier.height(12.dp))

        Text(
            if (pcConnected) "● CONECTADO A TU PC · UBUNTU / OLLAMA"
            else "● SOLO TELÉFONO",
            color = if (pcConnected) Color(0xFFFF7A00) else cyan,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(4.dp))

        // Botón principal de micrófono
        FilledTonalButton(
            onClick = {
                tts?.stop()
                startVoiceRecognition()
            },
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFF0E334B))
        ) {
            Icon(Icons.Default.Mic, contentDescription = null, tint = cyan)
            Spacer(modifier = Modifier.width(8.dp))
            Text(if (isListening) "ESCUCHANDO..." else "TOCA PARA HABLAR CON JARVIS", color = cyan)
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (!showSettings) {
        Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { openCamera() },
                    modifier = Modifier.fillMaxWidth(0.48f)
                ) {
                    Text("VER CON CÁMARA", color = cyan, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { imagePickerLauncher.launch("image/*") },
                    modifier = Modifier.fillMaxWidth(0.48f)
                ) {
                    Text("SUBIR CAPTURA", color = Color(0xFFFF7A00), fontSize = 12.sp)
                }
            }
            Text(
                text = "Toma una foto o sube una captura y te analizo lo que se ve.",
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 11.sp
            )
        }
        if (showSettings) {
        Spacer(modifier = Modifier.height(8.dp))

        // Ubicación y clima en tiempo real
        OutlinedButton(onClick = { requestLocationAndWeather("both") }) {
            Text("UBICACIÓN Y CLIMA", color = cyan, fontSize = 12.sp)
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { readScreen() },
                modifier = Modifier.fillMaxWidth(0.48f)
            ) {
                Text("LEER PANTALLA", color = Color(0xFFFF7A00), fontSize = 11.sp)
            }
            OutlinedButton(
                onClick = { readEmails() },
                modifier = Modifier.fillMaxWidth(0.48f)
            ) {
                Text("MIS CORREOS", color = Color(0xFFFF7A00), fontSize = 11.sp)
            }
        }
        Text(
            text = "Prueba: «lee la pantalla», «lee mis correos», «manda un WhatsApp a Ana diciendo ya voy».",
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 11.sp
        )
        if (locationInfoText.isNotBlank() || weatherInfoText.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                color = Color(0xFF0A1D2F),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    if (locationInfoText.isNotBlank()) {
                        Text(locationInfoText, color = cyan, fontSize = 12.sp)
                    }
                    if (weatherInfoText.isNotBlank()) {
                        Text(weatherInfoText, color = Color.White, fontSize = 13.sp)
                    }
                }
            }
        }

        }
        // Miniatura de la última foto capturada
        lastPhotoBitmap?.let { bitmap ->
            Spacer(modifier = Modifier.height(10.dp))
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Última foto capturada",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .background(Color(0xFF0A1D2F), RoundedCornerShape(14.dp))
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (!showSettings) {
        // Conversación en burbujas, estilo Muse.
        val chatListState = rememberLazyListState()
        LaunchedEffect(chatHistory.size, replyText) {
            val total = chatHistory.size + 1
            if (total > 0) chatListState.animateScrollToItem(total - 1)
        }
        LazyColumn(
            state = chatListState,
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (chatHistory.isEmpty()) {
                item {
                    Surface(
                        color = Color(0xFF0A1D2F),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(0.88f)
                    ) {
                        Text(
                            text = replyText,
                            color = Color.White,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }
            items(chatHistory) { turn ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (turn.first == "user") {
                        Arrangement.End
                    } else {
                        Arrangement.Start
                    }
                ) {
                    Surface(
                        color = if (turn.first == "user") {
                            Color(0xFF0E334B)
                        } else {
                            Color(0xFF0A1D2F)
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(0.88f)
                    ) {
                        Text(
                            text = turn.second,
                            color = Color.White,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }
            if (statusText.contains("PENSANDO") ||
                statusText.contains("PROCESANDO") ||
                statusText.contains("BUSCANDO")
            ) {
                item {
                    Text(
                        text = "JARVIS está pensando…",
                        color = cyan.copy(alpha = 0.8f),
                        fontSize = 12.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Sugerencias rápidas
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("¿Qué puedes hacer?", "¿Cómo está el clima?", "Lee la pantalla")
                .forEach { suggestion ->
                    OutlinedButton(onClick = { runCommandOrAi(suggestion) }) {
                        Text(suggestion, color = cyan, fontSize = 11.sp)
                    }
                }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Barra de entrada: captura, texto, micrófono y enviar.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = { imagePickerLauncher.launch("image/*") }
            ) {
                Text("＋", color = Color(0xFFFF7A00), fontSize = 16.sp)
            }
            OutlinedTextField(
                value = promptText,
                onValueChange = { promptText = it },
                placeholder = { Text("Pregúntale a JARVIS…") },
                colors = fieldColors,
                modifier = Modifier.weight(1f),
                singleLine = false,
                shape = RoundedCornerShape(24.dp)
            )
            OutlinedButton(onClick = {
                tts?.stop()
                startVoiceRecognition()
            }) {
                Icon(Icons.Default.Mic, contentDescription = "Hablar", tint = cyan)
            }
            Button(
                onClick = {
                    val toSend = promptText
                    promptText = ""
                    runCommandOrAi(toSend)
                },
                colors = ButtonDefaults.buttonColors(containerColor = cyan),
                shape = RoundedCornerShape(24.dp)
            ) {
                Text("➤", color = darkBg, fontWeight = FontWeight.Bold)
            }
        }

        }
        if (showSettings) {
        Spacer(modifier = Modifier.height(12.dp))

        // Traductor rápido
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Modo traductor ($targetLang)", color = Color.White, fontSize = 13.sp)
            Switch(checked = translateMode, onCheckedChange = { translateMode = it })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("en-US", "ja-JP", "fr-FR", "es-MX").forEach { lang ->
                FilterChip(
                    selected = targetLang == lang,
                    onClick = { targetLang = lang },
                    label = { Text(lang, fontSize = 11.sp) }
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Voz estilo JARVIS y conversación continua
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Voz natural (México)", color = Color.White, fontSize = 13.sp)
            Switch(
                checked = naturalVoiceMode,
                onCheckedChange = {
                    naturalVoiceMode = it
                    prefs.edit().putBoolean("natural_voice_mx", it).apply()
                    applyVoice(tts)
                    speak(
                        if (it) "Perfecto, así sueno más natural. ¿En qué te ayudo?"
                        else "A sus órdenes, señor."
                    )
                }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Conversación continua", color = Color.White, fontSize = 13.sp)
            Switch(
                checked = continuousConversation,
                onCheckedChange = {
                    continuousConversation = it
                    prefs.edit().putBoolean("continuous_conversation", it).apply()
                }
            )
        }
        Text(
            text = "Con conversación continua, JARVIS vuelve a escuchar al terminar de hablar.",
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 11.sp
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Volumen multimedia
        Text(
            "Volumen multimedia: ${(mediaVol / maxMedia * 100).toInt()}%",
            color = cyan,
            fontSize = 12.sp
        )
        Slider(
            value = mediaVol,
            onValueChange = {
                mediaVol = it
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, it.toInt(), 0)
            },
            valueRange = 0f..maxMedia
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Permisos del sistema
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                },
                modifier = Modifier.fillMaxWidth(0.48f)
            ) {
                Text("Notificaciones", color = cyan, fontSize = 11.sp)
            }
            OutlinedButton(
                onClick = {
                    val roleManager = context.getSystemService(RoleManager::class.java)
                    if (roleManager?.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) == true) {
                        callRoleLauncher.launch(
                            roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(0.48f)
            ) {
                Text("Filtro spam", color = cyan, fontSize = 11.sp)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Personalidad ajustable
        Text(
            "Personalidad de JARVIS",
            color = Color(0xFFFF7A00),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = false,
                onClick = {
                    kindnessLevel = 90f; sarcasmLevel = 25f
                    playfulnessLevel = 40f; rudenessLevel = 0f
                    savePersonality()
                    speak("Modo amable activado. A tus órdenes, con toda la calma del mundo.")
                },
                label = { Text("Amable", fontSize = 11.sp) }
            )
            FilterChip(
                selected = false,
                onClick = {
                    kindnessLevel = 80f; sarcasmLevel = 70f
                    playfulnessLevel = 65f; rudenessLevel = 20f
                    savePersonality()
                    speak("Sarcasmo calibrado. No te preocupes, sigo siendo un encanto.")
                },
                label = { Text("Sarcástico", fontSize = 11.sp) }
            )
            FilterChip(
                selected = false,
                onClick = {
                    kindnessLevel = 75f; sarcasmLevel = 60f
                    playfulnessLevel = 90f; rudenessLevel = 45f
                    savePersonality()
                    speak("Órale, modo pícaro. Esto se va a poner bueno.")
                },
                label = { Text("Con picardía", fontSize = 11.sp) }
            )
        }

        PersonalitySlider("Amabilidad", kindnessLevel) { kindnessLevel = it; savePersonality() }
        PersonalitySlider("Sarcasmo", sarcasmLevel) { sarcasmLevel = it; savePersonality() }
        PersonalitySlider("Picardía", playfulnessLevel) { playfulnessLevel = it; savePersonality() }
        PersonalitySlider("Grosería leve", rudenessLevel) { rudenessLevel = it; savePersonality() }

        Spacer(modifier = Modifier.height(6.dp))

        // Burbuja flotante animada en segundo plano
        Button(
            onClick = { toggleOverlay() },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF7A00)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (overlayRunning) "OCULTAR JARVIS FLOTANTE"
                else "MOSTRAR JARVIS FLOTANTE",
                color = Color(0xFF1A0D00),
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = "Aparece como anillos naranjas animados sobre otras apps. " +
                "Tócalo para abrir JARVIS, arrástralo para moverlo, mantén presionado para ocultarlo.",
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 11.sp
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Cerebro híbrido: Ollama en la computadora de casa
        Text(
            "Ollama en tu computadora (híbrido)",
            color = Color(0xFFFF7A00),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Usar Ollama en casa primero",
                color = Color.White,
                fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth(0.48f)
            )
            Switch(
                checked = hybridOllama,
                onCheckedChange = {
                    hybridOllama = it
                    saveOllamaSettings()
                }
            )
        }
        OutlinedTextField(
            value = ollamaUrl,
            onValueChange = {
                ollamaUrl = it
                saveOllamaSettings()
            },
            label = { Text("Dirección de la PC (ej. http://192.168.1.100:8765)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color(0xFF0A1D2F),
                unfocusedContainerColor = Color(0xFF0A1D2F),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0xFFFF7A00),
                unfocusedBorderColor = Color.White.copy(alpha = 0.5f),
                focusedLabelColor = Color(0xFFFF7A00),
                unfocusedLabelColor = Color.White.copy(alpha = 0.7f)
            )
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = ollamaModel,
            onValueChange = {
                ollamaModel = it
                saveOllamaSettings()
            },
            label = { Text("Modelo (ej. qwen2.5:1.5b, ligero)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color(0xFF0A1D2F),
                unfocusedContainerColor = Color(0xFF0A1D2F),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0xFFFF7A00),
                unfocusedBorderColor = Color.White.copy(alpha = 0.5f),
                focusedLabelColor = Color(0xFFFF7A00),
                unfocusedLabelColor = Color.White.copy(alpha = 0.7f)
            )
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = {
                if (!OllamaClient.hasLocalNetwork()) {
                    ollamaStatus = "No detecto red local. Conéctate al Wi-Fi " +
                        "de tu casa o enciende el hotspot del teléfono con la " +
                        "computadora conectada a él, y vuelve a buscar."
                    speak("Conéctate al Wi-Fi o enciende el hotspot.")
                    return@Button
                }
                ollamaStatus = "Buscando tu computadora en la red local..."
                scope.launch {
                    val found = OllamaClient.discoverBridge()
                    if (found != null) {
                        ollamaUrl = found
                        hybridOllama = true
                        saveOllamaSettings()
                        ollamaStatus = "Encontré tu computadora en $found. " +
                            "Ahora toca PROBAR CONEXIÓN."
                        speak("Encontré tu computadora. Ya quedó configurada.")
                    } else {
                        ollamaStatus = "No encontré el puente en tu red. Revisa que " +
                            "la PC esté encendida, en el mismo Wi-Fi y que hayas " +
                            "corrido el instalador de JARVIS Bridge en Ubuntu."
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF7A00)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                "BUSCAR MI PC EN LA RED",
                color = Color(0xFF1A0D00),
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                if (!OllamaClient.hasLocalNetwork()) {
                    ollamaStatus = "No detecto red local. La computadora debe " +
                        "estar en el mismo Wi-Fi que el teléfono, o conectada " +
                        "al hotspot que comparte tu teléfono."
                    speak("No detecto la red local con tu computadora.")
                    return@OutlinedButton
                }
                ollamaStatus = "Probando conexión con tu computadora..."
                scope.launch {
                    OllamaClient.testConnection(ollamaUrl)
                        .onSuccess { models ->
                            ollamaStatus = if (models.isEmpty()) {
                                "Conectado, pero la PC no tiene modelos. Descarga uno con: ollama pull qwen2.5:1.5b"
                            } else {
                                "Conectado. Modelos en tu PC: ${models.joinToString(", ")}"
                            }
                            speak("Conexión con tu computadora lista.")
                        }
                        .onFailure { err ->
                            ollamaStatus = "No pude conectar: ${err.message}. Revisa que la PC " +
                                "esté encendida, en la misma red Wi-Fi y Ollama escuchando en la red."
                        }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("PROBAR CONEXIÓN CON LA PC")
        }
        if (ollamaStatus.isNotBlank()) {
            Text(
                ollamaStatus,
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 11.sp
            )
        }
        Text(
            text = "En casa JARVIS le pregunta primero a tu PC (sin gastar cuota y " +
                "con menos espera de red); si la PC no responde, usa Gemini solo. " +
                "La búsqueda en internet y la cámara siguen con Gemini.",
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 11.sp
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Que Android no duerma a JARVIS en segundo plano
        OutlinedButton(
            onClick = {
                try {
                    val powerManager =
                        context.getSystemService(Context.POWER_SERVICE) as PowerManager
                    if (!powerManager.isIgnoringBatteryOptimizations(context.packageName)) {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    } else {
                        replyText = "JARVIS ya puede trabajar en segundo plano sin que Android lo duerma."
                        speak(replyText)
                    }
                } catch (_: Exception) {
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        )
                    } catch (_: Exception) {
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("PERMITIR SEGUNDO PLANO (BATERÍA)")
        }

        Spacer(modifier = Modifier.height(14.dp))

        // API Key de Gemini
        OutlinedTextField(
            value = apiKey,
            onValueChange = {
                val cleaned = GeminiClient.cleanApiKey(it)
                apiKey = cleaned
                prefs.edit().putString("gemini_api_key", cleaned).apply()
            },
            label = { Text("Gemini API Key (se guarda oculta)") },
            placeholder = { Text("Pega aquí solo tu clave de Gemini") },
            colors = fieldColors,
            singleLine = true,
            visualTransformation =
                androidx.compose.ui.text.input.PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            "APRENDIZAJE Y TU VOZ",
            color = Color(0xFFFF7A00),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Aprender de mí", color = Color.White, fontSize = 13.sp)
            Switch(
                checked = learnEnabled,
                onCheckedChange = {
                    learnEnabled = it
                    prefs.edit().putBoolean("learn_enabled", it).apply()
                }
            )
        }
        Text(
            if (userProfile.isEmpty()) {
                "Aún no he aprendido nada de ti. Platica conmigo y voy " +
                    "guardando tus gustos, rutinas y personalidad."
            } else {
                "Lo que he aprendido de ti:\n" +
                    userProfile.joinToString("\n") { "• $it" }
            },
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 12.sp
        )
        OutlinedButton(onClick = {
            userProfile = emptyList()
            saveProfile()
        }) {
            Text("BORRAR LO APRENDIDO", color = Color(0xFFFF7A00), fontSize = 12.sp)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Solo mi voz", color = Color.White, fontSize = 13.sp)
            Switch(
                checked = onlyMyVoice,
                onCheckedChange = {
                    onlyMyVoice = it
                    prefs.edit().putBoolean("only_my_voice", it).apply()
                }
            )
        }
        Text(
            if (voiceEnrolled) {
                "Tu huella de voz está registrada. Con «Solo mi voz» " +
                    "activado, verifico que seas tú antes de responder."
            } else {
                "Registra tu voz con 3 muestras para que JARVIS solo " +
                    "responda cuando hables tú."
            },
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 12.sp
        )
        if (voiceStatus.isNotBlank()) {
            Text(voiceStatus, color = cyan, fontSize = 12.sp)
        }
        Button(
            onClick = { enrollVoice() },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF7A00)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (voiceEnrolled) "VOLVER A REGISTRAR MI VOZ" else "REGISTRAR MI VOZ",
                color = Color(0xFF1A0D00),
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(onClick = {
            chatHistory = emptyList()
            prefs.edit().remove("chat_history").apply()
            replyText = "Historial borrado. Empezamos de cero."
        }) {
            Text("BORRAR HISTORIAL DE CONVERSACIÓN", color = Color(0xFFFF7A00), fontSize = 12.sp)
        }
        }
    }
}

@Composable
fun PersonalitySlider(
    label: String,
    value: Float,
    onChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = Color.White, fontSize = 13.sp)
        Text("${value.toInt()}%", color = Color(0xFFFF7A00), fontSize = 13.sp)
    }
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = 0f..100f
    )
}

@Composable
fun JarvisCoreRing(
    modifier: Modifier = Modifier,
    color: Color,
    active: Boolean,
    level: Float = 0f
) {
    val transition = rememberInfiniteTransition(label = "core")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(if (active) 3400 else 11000, easing = LinearEasing)
        ),
        label = "angle"
    )
    val breathe by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(2600, easing = LinearEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "breathe"
    )
    // Nivel de voz suavizado: la animación reacciona sin brincos.
    val pulse = if (active) level.coerceIn(0f, 1f) else 0f
    val energy = (breathe * 0.35f + pulse * 0.85f).coerceIn(0f, 1.2f)

    Canvas(modifier = modifier) {
        val baseR = size.minDimension / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        val orange = color
        val amber = Color(0xFFFFB347)
        val deepOrange = Color(0xFFFF5500)
        val pale = Color(0xFFFFE6C4)

        // Resplandor en capas (halo de energía)
        for (i in 5 downTo 1) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        orange.copy(alpha = 0.10f + energy * 0.10f),
                        Color.Transparent
                    ),
                    center = c,
                    radius = baseR * (0.45f + i * 0.11f + energy * 0.05f)
                ),
                radius = baseR * (0.45f + i * 0.11f + energy * 0.05f),
                center = c
            )
        }

        // Marcas tipo reloj en el borde exterior
        for (i in 0 until 72) {
            val a = Math.toRadians(i * 5.0)
            val long = i % 6 == 0
            val r1 = baseR * if (long) 0.90f else 0.935f
            val r2 = baseR * 0.975f
            drawLine(
                color = orange.copy(alpha = if (long) 0.65f else 0.28f),
                start = Offset(
                    c.x + (cos(a) * r1).toFloat(),
                    c.y + (sin(a) * r1).toFloat()
                ),
                end = Offset(
                    c.x + (cos(a) * r2).toFloat(),
                    c.y + (sin(a) * r2).toFloat()
                ),
                strokeWidth = if (long) 2.6f else 1.3f,
                cap = StrokeCap.Round
            )
        }

        fun gradientArc(radius: Float, start: Float, sweep: Float, width: Float) {
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color.Transparent,
                        deepOrange,
                        orange,
                        amber,
                        pale,
                        Color.Transparent
                    ),
                    center = c
                ),
                startAngle = start,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(c.x - radius, c.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width = width, cap = StrokeCap.Round)
            )
        }

        gradientArc(baseR * (0.84f + energy * 0.015f), angle, 250f, 6f + energy * 6f)
        gradientArc(baseR * (0.70f + energy * 0.02f), -angle * 1.35f, 215f, 9f + energy * 8f)
        gradientArc(baseR * (0.56f + energy * 0.025f), angle * 1.9f, 160f, 5f + energy * 6f)

        // Ecualizador radial que baila con la voz
        for (i in 0 until 48) {
            val a = Math.toRadians(i * 7.5)
            val wave = (sin(angle * 0.06f + i * 0.9f) * 0.5f + 0.5f)
            val lvl = (wave * 0.35f + pulse * (0.4f + wave * 0.6f)).coerceIn(0f, 1f)
            val r1 = baseR * 0.36f
            val r2 = baseR * (0.40f + lvl * 0.11f)
            drawLine(
                color = amber.copy(alpha = 0.35f + lvl * 0.6f),
                start = Offset(
                    c.x + (cos(a) * r1).toFloat(),
                    c.y + (sin(a) * r1).toFloat()
                ),
                end = Offset(
                    c.x + (cos(a) * r2).toFloat(),
                    c.y + (sin(a) * r2).toFloat()
                ),
                strokeWidth = 3f,
                cap = StrokeCap.Round
            )
        }

        // Partículas en órbita con parpadeo
        for (i in 0 until 14) {
            val speed = 0.6f + i * 0.11f
            val a = Math.toRadians((angle * speed + i * 137.5f).toDouble())
            val orbit = baseR * (0.60f + (i % 4) * 0.085f)
            val twinkle = (sin(angle * 0.09f + i * 1.9f) * 0.5f + 0.5f)
            drawCircle(
                color = pale.copy(alpha = 0.25f + twinkle * 0.7f),
                radius = 1.8f + twinkle * 2.6f,
                center = Offset(
                    c.x + (cos(a) * orbit).toFloat(),
                    c.y + (sin(a) * orbit).toFloat()
                )
            )
        }

        // Núcleo con degradado y brillo especular
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFF6DC),
                    amber,
                    orange,
                    deepOrange.copy(alpha = 0.0f)
                ),
                center = Offset(c.x - baseR * 0.05f, c.y - baseR * 0.07f),
                radius = baseR * (0.34f + energy * 0.04f)
            ),
            radius = baseR * (0.34f + energy * 0.04f),
            center = c
        )
        // Filamentos de plasma núcleo -> anillos
        for (i in 0 until 9) {
            val a1 = Math.toRadians((angle * (0.8f + i * 0.13f) + i * 51.4f).toDouble())
            val a2 = a1 + 0.6 + sin(angle * 0.05f + i) * 0.2
            val r1 = baseR * 0.32f
            val r2 = baseR * (0.64f + (i % 3) * 0.07f)
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(c.x + (cos(a1) * r1).toFloat(), c.y + (sin(a1) * r1).toFloat())
                for (step in 1..8) {
                    val f = step / 8f
                    val aa = a1 + (a2 - a1) * f
                    val rr = r1 + (r2 - r1) * f +
                        sin(f * 3.14159f) * baseR * 0.045f
                    lineTo(
                        c.x + (cos(aa) * rr).toFloat(),
                        c.y + (sin(aa) * rr).toFloat()
                    )
                }
            }
            drawPath(
                path = path,
                color = amber.copy(alpha = 0.10f + energy * 0.22f),
                style = Stroke(width = 1.8f + energy * 1.6f, cap = StrokeCap.Round)
            )
        }
        // Destello de lente
        drawLine(
            color = pale.copy(alpha = 0.18f + energy * 0.25f),
            start = Offset(c.x - baseR * 0.95f, c.y),
            end = Offset(c.x + baseR * 0.95f, c.y),
            strokeWidth = 2f,
            cap = StrokeCap.Round
        )
        // Reflejo de vidrio superior
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(c.x - baseR * 0.30f, c.y - baseR * 0.55f),
                radius = baseR * 0.8f
            ),
            topLeft = Offset(c.x - baseR * 0.85f, c.y - baseR * 1.0f),
            size = Size(baseR * 1.4f, baseR * 0.85f)
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.75f),
            radius = baseR * 0.045f,
            center = Offset(c.x - baseR * 0.07f, c.y - baseR * 0.09f)
        )
    }
}
