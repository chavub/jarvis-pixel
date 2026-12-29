package com.jarvis.pixel

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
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
import kotlinx.coroutines.launch
import java.util.Locale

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

    var mediaVol by remember {
        mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat())
    }
    val maxMedia = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat() }

    val tts = remember {
        var instance: TextToSpeech? = null
        instance = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                instance?.language = Locale("es", "MX")
                instance?.setPitch(0.92f)
                instance?.setSpeechRate(1.03f)
            }
        }
        instance
    }

    DisposableEffect(Unit) {
        onDispose {
            tts?.stop()
            tts?.shutdown()
        }
    }

    fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_utt")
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

    fun runCommandOrAi(input: String) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return
        val lower = trimmed.lowercase()

        // Comandos locales rápidos
        when {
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
            val systemPrompt = if (translateMode) {
                "Eres JARVIS. Traduce en tiempo real lo que diga el usuario al idioma $targetLang. Responde solo la traducción clara y natural."
            } else {
                "Eres JARVIS, un asistente personal directo, breve y útil. Responde en español."
            }
            val res = GeminiClient.askWithImage(apiKey, systemPrompt, aiPrompt, photo)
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
        }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
                statusText = "ESCUCHANDO..."
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                promptText = text
                runCommandOrAi(text)
                recognizer.destroy()
            }

            override fun onError(error: Int) {
                isListening = false
                statusText = "ERROR VOZ ($error)"
                recognizer.destroy()
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        recognizer.startListening(intent)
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
        JarvisCoreRing(modifier = Modifier.size(160.dp), color = cyan, active = isListening)
        Spacer(modifier = Modifier.height(12.dp))

        // Botón principal de micrófono
        FilledTonalButton(
            onClick = { startVoiceRecognition() },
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
fun JarvisCoreRing(modifier: Modifier = Modifier, color: Color, active: Boolean) {
    val transition = rememberInfiniteTransition(label = "core")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(if (active) 2200 else 8000, easing = LinearEasing)
        ),
        label = "angle"
    )
    Canvas(modifier = modifier) {
        val r = size.minDimension / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(c.x - r, c.y - r),
            size = Size(r * 2f, r * 2f),
            style = Stroke(width = 7f, cap = StrokeCap.Round)
        )
        drawCircle(
            color = color.copy(alpha = if (active) 0.45f else 0.2f),
            radius = r * 0.4f,
            center = c
        )
    }
}
