package com.jarvis.pixel

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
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
import kotlin.math.sin
import kotlin.random.Random

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JarvisAssistantScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("jarvis_prefs", Context.MODE_PRIVATE) }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    var apiKey by remember { mutableStateOf(prefs.getString("gemini_api_key", "").orEmpty()) }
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
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
            )
            context.contentResolver.query(
                uri,
                projection,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$name%"),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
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
                    val number = phone.filter { it.isDigit() }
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
            val msg = "Te dejé el mensaje para $target listo. Solo toca enviar."
            replyText = msg
            statusText = "MENSAJE"
            speak(msg)
        } catch (e: Exception) {
            replyText = "No pude abrir la app de mensajes: ${e.message}"
        }
    }

    fun readScreen() {
        val screenText = ScreenStore.latestText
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
            if (apiKey.isBlank()) {
                val msg = "Esto dice la pantalla: ${excerpt.take(700)}"
                replyText = msg
                statusText = "PANTALLA"
                speak(msg)
                return@launch
            }
            val res = GeminiClient.ask(
                apiKey,
                "Eres JARVIS. Te paso el texto visible de la pantalla del usuario. " +
                    "Resúmelo en español de México, claro y breve, pensado para escucharse. " +
                    "Destaca lo importante: quién escribe, qué pide, fechas, montos o botones clave.",
                excerpt
            )
            res.onSuccess { out ->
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
            (lower.startsWith("busca ") || lower.startsWith("encuentra ") ||
                lower.contains("cerca de mí") || lower.contains("cerca de mi") ||
                lower.contains("dónde hay") || lower.contains("donde hay")) &&
                !lower.contains("internet") && !lower.contains("noticia") -> {
                val query = when {
                    lower.startsWith("busca ") -> trimmed.drop("busca ".length)
                    lower.startsWith("encuentra ") -> trimmed.drop("encuentra ".length)
                    else -> trimmed
                }.trim()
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
        if (!hasInternet) {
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
                    "sin listas largas ni URLs. " + personalityPrompt() + " " +
                    "Fecha y hora actuales: $now.$locationContext " +
                    "Si la pregunta requiere datos actuales (noticias, precios, horarios, " +
                    "tráfico, eventos), usa la búsqueda en internet y responde con el dato " +
                    "más reciente, mencionando la fuente por su nombre solo si importa."
            }
            // Búsqueda en tiempo real para preguntas de datos actuales.
            val realtimeKeywords = listOf(
                "hoy", "ahora", "noticia", "precio", "dólar", "dolar", "tipo de cambio",
                "partido", "marcador", "tráfico", "trafico", "abierto", "horario",
                "cerca", "restaurante", "evento", "concierto", "cartelera", "vuelo",
                "quién ganó", "quien gano", "elecciones", "bolsa", "bitcoin",
                "gasolina", "actual", "última hora", "ultima hora"
            )
            val useSearch = !translateMode && photo == null &&
                realtimeKeywords.any { lower.contains(it) }
            if (useSearch) {
                statusText = "BUSCANDO EN INTERNET..."
            }
            val res = GeminiClient.askWithImage(
                apiKey, systemPrompt, aiPrompt, photo, useGoogleSearch = useSearch
            )
            // La foto ya se usó; no la reenviamos en cada pregunta siguiente.
            lastPhotoBase64 = null
            res.onSuccess { out ->
                replyText = out
                statusText = "LISTO"
                speak(out)
            }.onFailure { err ->
                replyText = "Error: ${err.message}"
                statusText = "ERROR DE RED/API"
            }
        }
    }

    // Al volver de la cámara, analizar la foto sin esperar otra orden.
    LaunchedEffect(pendingPhotoAnalysis) {
        if (pendingPhotoAnalysis && lastPhotoBase64 != null) {
            pendingPhotoAnalysis = false
            runCommandOrAi("qué ves")
        }
    }

    fun startVoiceRecognition() {
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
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
        Text(
            text = "J.A.R.V.I.S.",
            color = cyan,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 6.sp,
            fontFamily = FontFamily.Monospace
        )
        Text(
            text = statusText,
            color = cyan.copy(alpha = 0.75f),
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace
        )

        Spacer(modifier = Modifier.height(14.dp))
        JarvisCoreRing(
            modifier = Modifier.size(170.dp),
            color = Color(0xFFFF7A00),
            active = isListening || isSpeaking,
            level = voiceLevel
        )
        Spacer(modifier = Modifier.height(12.dp))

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
            Text(if (isListening) "ESCUCHANDO..." else "HABLAR CON JARVIS", color = cyan)
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Apoyo visual: toma una foto y JARVIS describe lo que se ve
        OutlinedButton(onClick = { openCamera() }) {
            Text("VER CON CÁMARA", color = cyan, fontSize = 12.sp)
        }
        Text(
            text = "Apoyo visual: toma una foto y te describo lo que se ve.",
            color = Color.White.copy(alpha = 0.75f),
            fontSize = 11.sp
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Ubicación y clima en tiempo real
        OutlinedButton(onClick = { requestLocationAndWeather("both") }) {
            Text("UBICACIÓN Y CLIMA", color = cyan, fontSize = 12.sp)
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { readScreen() },
                modifier = Modifier.weight(1f)
            ) {
                Text("LEER PANTALLA", color = Color(0xFFFF7A00), fontSize = 11.sp)
            }
            OutlinedButton(
                onClick = { readEmails() },
                modifier = Modifier.weight(1f)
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

        // Respuesta actual
        Surface(
            color = Color(0xFF0A1D2F),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = replyText,
                color = Color.White,
                fontSize = 14.sp,
                modifier = Modifier.padding(14.dp)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Entrada manual + enviar
        OutlinedTextField(
            value = promptText,
            onValueChange = { promptText = it },
            label = { Text("Orden o pregunta") },
            placeholder = { Text("Escribe aquí tu pregunta...") },
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth(),
            singleLine = false
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = { runCommandOrAi(promptText) },
            colors = ButtonDefaults.buttonColors(containerColor = cyan),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("ENVIAR", color = darkBg, fontWeight = FontWeight.Bold)
        }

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
                modifier = Modifier.weight(1f)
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
                modifier = Modifier.weight(1f)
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
                onValueChange = {
                    onChange(it)
                    savePersonality()
                },
                valueRange = 0f..100f
            )
        }

        PersonalitySlider("Amabilidad", kindnessLevel) { kindnessLevel = it }
        PersonalitySlider("Sarcasmo", sarcasmLevel) { sarcasmLevel = it }
        PersonalitySlider("Picardía", playfulnessLevel) { playfulnessLevel = it }
        PersonalitySlider("Grosería leve", rudenessLevel) { rudenessLevel = it }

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

        // API Key de Gemini
        OutlinedTextField(
            value = apiKey,
            onValueChange = {
                apiKey = it
                prefs.edit().putString("gemini_api_key", it).apply()
            },
            label = { Text("Gemini API Key") },
            placeholder = { Text("Pega aquí tu clave de Gemini") },
            colors = fieldColors,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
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
            tween(if (active) 2600 else 9000, easing = LinearEasing)
        ),
        label = "angle"
    )
    val angleReverse by transition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            tween(if (active) 3800 else 13000, easing = LinearEasing)
        ),
        label = "angleReverse"
    )
    // Anillos naranjas que vibran con la voz: el radio y el grosor crecen
    // con el nivel de voz al hablar o al escuchar.
    val pulse = if (active) level.coerceIn(0f, 1f) else 0f
    Canvas(modifier = modifier) {
        val baseR = size.minDimension / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        val orange = color
        val amber = Color(0xFFFFB347)
        val deepOrange = Color(0xFFFF5500)

        // Resplandor central que late con la voz
        drawCircle(
            color = orange.copy(alpha = 0.16f + pulse * 0.30f),
            radius = baseR * (0.42f + pulse * 0.16f),
            center = c
        )
        drawCircle(
            color = amber.copy(alpha = 0.35f + pulse * 0.45f),
            radius = baseR * (0.20f + pulse * 0.08f),
            center = c
        )

        // Anillo exterior
        val rOuter = baseR * (0.96f + pulse * 0.03f)
        drawArc(
            color = deepOrange.copy(alpha = 0.85f),
            startAngle = angle,
            sweepAngle = 150f,
            useCenter = false,
            topLeft = Offset(c.x - rOuter, c.y - rOuter),
            size = Size(rOuter * 2f, rOuter * 2f),
            style = Stroke(width = 6f + pulse * 7f, cap = StrokeCap.Round)
        )
        drawArc(
            color = orange.copy(alpha = 0.45f),
            startAngle = angle + 190f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(c.x - rOuter, c.y - rOuter),
            size = Size(rOuter * 2f, rOuter * 2f),
            style = Stroke(width = 4f + pulse * 4f, cap = StrokeCap.Round)
        )

        // Anillo medio, gira al revés
        val rMid = baseR * (0.78f + pulse * 0.05f)
        drawArc(
            color = orange,
            startAngle = angleReverse,
            sweepAngle = 210f,
            useCenter = false,
            topLeft = Offset(c.x - rMid, c.y - rMid),
            size = Size(rMid * 2f, rMid * 2f),
            style = Stroke(width = 8f + pulse * 9f, cap = StrokeCap.Round)
        )

        // Anillo interior
        val rInner = baseR * (0.58f + pulse * 0.07f)
        drawArc(
            color = amber.copy(alpha = 0.9f),
            startAngle = angle * 1.4f,
            sweepAngle = 120f,
            useCenter = false,
            topLeft = Offset(c.x - rInner, c.y - rInner),
            size = Size(rInner * 2f, rInner * 2f),
            style = Stroke(width = 5f + pulse * 6f, cap = StrokeCap.Round)
        )
        drawArc(
            color = orange.copy(alpha = 0.5f),
            startAngle = angle * 1.4f + 170f,
            sweepAngle = 70f,
            useCenter = false,
            topLeft = Offset(c.x - rInner, c.y - rInner),
            size = Size(rInner * 2f, rInner * 2f),
            style = Stroke(width = 4f + pulse * 4f, cap = StrokeCap.Round)
        )
    }
}
