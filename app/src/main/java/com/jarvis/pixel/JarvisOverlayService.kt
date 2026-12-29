package com.jarvis.pixel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Burbuja flotante de JARVIS: núcleo de energía naranja animado sobre
 * otras apps, con resplandor, partículas en órbita y ecualizador radial.
 *
 * - Un toque: panel flotante de voz, habla con JARVIS sin abrir la app.
 * - Doble toque: lee en voz alta lo que hay en pantalla (segundo plano).
 * - Arrastrar: mueve la burbuja. Mantener presionado: la oculta.
 */
class JarvisOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var bubbleView: RingBubbleView? = null
    private var tts: TextToSpeech? = null
    private var panelView: LinearLayout? = null
    private var panelStatus: TextView? = null
    private var panelText: TextView? = null
    private var panelCore: RingBubbleView? = null
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale("es", "MX"))
                if (result == TextToSpeech.LANG_MISSING_DATA ||
                    result == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    tts?.language = Locale("es")
                }
            }
        }
        showBubble()
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (bubbleView == null) showBubble()
        isRunning = true
        return START_STICKY
    }

    override fun onDestroy() {
        bubbleView?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (_: Exception) {
            }
        }
        bubbleView = null
        closePanel()
        scope.cancel()
        tts?.stop()
        tts?.shutdown()
        tts = null
        isRunning = false
        super.onDestroy()
    }

    private fun speakLocal(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis-overlay")
    }

    private fun readScreenAloud() {
        val service = JarvisAccessibilityService.instance
        if (service == null) {
            speakLocal(
                "El lector de pantalla no está activado. Entra a JARVIS y " +
                    "toca Leer pantalla para activarlo en Accesibilidad."
            )
            return
        }
        val text = service.captureNow().trim()
        if (text.isBlank()) {
            speakLocal("No alcanzo a ver texto en esta pantalla.")
            return
        }
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val spoken = lines.take(14).joinToString(". ").take(900)
        speakLocal("En pantalla dice: $spoken")
    }

    private fun openJarvisListening() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            putExtra(MainActivity.EXTRA_AUTO_LISTEN, true)
        }
        startActivity(intent)
    }


    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun setPanel(status: String, text: String? = null) {
        panelStatus?.text = status
        if (text != null) panelText?.text = text
    }

    /** Panel flotante: hablar con JARVIS sin abrir la aplicación. */
    private fun showVoicePanel() {
        if (panelView != null) {
            startListening()
            return
        }
        val wm = windowManager ?: return
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(14), dp(18), dp(16))
            background = GradientDrawable().apply {
                cornerRadius = dp(28).toFloat()
                setColor(Color.argb(242, 5, 9, 20))
                setStroke(dp(1), Color.argb(180, 255, 122, 0))
            }
        }
        val core = RingBubbleView(this)
        panelCore = core
        panel.addView(core, LinearLayout.LayoutParams(dp(150), dp(150)))
        val status = TextView(this).apply {
            text = "Escuchando..."
            setTextColor(Color.rgb(255, 170, 80))
            textSize = 15f
            gravity = Gravity.CENTER
        }
        panelStatus = status
        panel.addView(status)
        val body = TextView(this).apply {
            text = "Di lo que necesitas."
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            maxLines = 6
        }
        panelText = body
        panel.addView(body, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun panelButton(label: String, action: () -> Unit): Button =
            Button(this).apply {
                text = label
                setTextColor(Color.rgb(255, 170, 80))
                setBackgroundColor(Color.argb(40, 255, 122, 0))
                setOnClickListener { action() }
            }
        row.addView(panelButton("HABLAR") { startListening() })
        row.addView(panelButton("ABRIR APP") {
            closePanel()
            openJarvisListening()
        })
        row.addView(panelButton("CERRAR") { closePanel() })
        panel.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) })

        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(36)
        }
        panelView = panel
        try {
            wm.addView(panel, params)
        } catch (_: Exception) {
            panelView = null
            openJarvisListening()
            return
        }
        startListening()
    }

    private fun closePanel() {
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
        listening = false
        panelView?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (_: Exception) {
            }
        }
        panelView = null
        panelStatus = null
        panelText = null
        panelCore = null
    }

    private fun startListening() {
        if (listening) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setPanel("Sin reconocimiento de voz", "Abre la app para escribir.")
            return
        }
        tts?.stop()
        val rec = recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also {
            recognizer = it
        }
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                listening = true
                setPanel("Escuchando...", "Di lo que necesitas.")
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                panelCore?.voiceLevel =
                    ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                bubbleView?.voiceLevel = panelCore?.voiceLevel ?: 0f
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                listening = false
                panelCore?.voiceLevel = 0f
                setPanel("Pensando...")
            }
            override fun onError(error: Int) {
                listening = false
                panelCore?.voiceLevel = 0f
                setPanel(
                    "No te escuché bien",
                    "Toca HABLAR e inténtalo otra vez."
                )
            }
            override fun onResults(results: Bundle?) {
                listening = false
                val heard = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (heard.isBlank()) {
                    setPanel("No te escuché bien", "Toca HABLAR otra vez.")
                } else {
                    askJarvis(heard)
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (!partial.isNullOrBlank()) setPanel("Escuchando...", partial)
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
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            rec.startListening(intent)
        } catch (_: Exception) {
            listening = false
            setPanel("No pude abrir el micrófono", "Revisa el permiso de micrófono.")
        }
    }

    private fun speakQueued(text: String) {
        val clean = text.replace(Regex("[*#`_>]"), "").trim()
        if (clean.isNotBlank()) {
            tts?.speak(clean, TextToSpeech.QUEUE_ADD, null, "jarvis-panel")
        }
    }

    private fun askJarvis(question: String) {
        setPanel("Pensando...", question)
        val prefs = getSharedPreferences("jarvis_prefs", Context.MODE_PRIVATE)
        val apiKey = GeminiClient.cleanApiKey(
            prefs.getString("gemini_api_key", "").orEmpty()
        )
        val hybrid = prefs.getBoolean("hybrid_ollama", false)
        val ollamaUrl = prefs.getString("ollama_url", "").orEmpty()
        var model = prefs.getString("ollama_model", "qwen2.5:1.5b").orEmpty()
        if (model.contains(":7b")) model = "qwen2.5:1.5b"
        // Prompt corto = respuesta más rápida en la PC.
        val system = "Eres JARVIS, asistente de José. Español mexicano " +
            "natural, amable, sarcástico con cariño y un poco de picardía. " +
            "Responde breve y directo, máximo 3 frases, sin markdown."
        scope.launch {
            var answered = false
            if (hybrid && ollamaUrl.isNotBlank()) {
                val full = StringBuilder()
                val result = withContext(Dispatchers.IO) {
                    OllamaClient.askStreaming(
                        ollamaUrl, model, system, question
                    ) { sentence ->
                        full.append(sentence).append(' ')
                        scope.launch {
                            setPanel("JARVIS", full.toString().trim())
                            speakQueued(sentence)
                        }
                    }
                }
                if (result.isSuccess && result.getOrNull()?.isNotBlank() == true) {
                    answered = true
                    setPanel("JARVIS", result.getOrNull())
                }
            }
            if (!answered) {
                if (apiKey.isBlank()) {
                    setPanel(
                        "Sin conexión con la PC",
                        "Revisa el hotspot y tu API Key en la app."
                    )
                    speakQueued("No pude conectar con tu computadora.")
                    return@launch
                }
                val result = GeminiClient.ask(apiKey, system, question)
                result.onSuccess { answer ->
                    setPanel("JARVIS", answer)
                    tts?.stop()
                    answer.split(Regex("(?<=[.!?])\\s+"))
                        .forEach { speakQueued(it) }
                }.onFailure { error ->
                    setPanel("Error", error.message ?: "Algo salió mal.")
                }
            }
        }
    }

    private fun startAsForeground() {
        val channelId = "jarvis_overlay"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager?.createNotificationChannel(
                NotificationChannel(
                    channelId,
                    "JARVIS flotante",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = Notification.Builder(this, channelId)
            .setContentTitle("JARVIS activo")
            .setContentText("Toca la burbuja para hablar. Doble toque lee la pantalla.")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(42, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(42, notification)
            }
        } catch (_: Exception) {
        }
    }

    private fun showBubble() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val sizePx = (92 * resources.displayMetrics.density).toInt()
        val layoutParams = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 320
        }

        val view = RingBubbleView(this)
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var downAt = 0L
        var longPressed = false
        var lastTapAt = 0L
        val handler = Handler(Looper.getMainLooper())

        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = layoutParams.x
                    startY = layoutParams.y
                    downAt = System.currentTimeMillis()
                    longPressed = false
                    handler.postDelayed({
                        if (abs(event.rawX - downX) < 24 && abs(event.rawY - downY) < 24) {
                            longPressed = true
                            stopSelf()
                        }
                    }, 700)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    layoutParams.x = startX + (event.rawX - downX).toInt()
                    layoutParams.y = startY + (event.rawY - downY).toInt()
                    try {
                        wm.updateViewLayout(view, layoutParams)
                    } catch (_: Exception) {
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacksAndMessages(null)
                    val moved = abs(event.rawX - downX) + abs(event.rawY - downY)
                    val elapsed = System.currentTimeMillis() - downAt
                    if (!longPressed && moved < 28 && elapsed < 450) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapAt < 380) {
                            // Doble toque: leer pantalla sin abrir la app.
                            lastTapAt = 0L
                            handler.removeCallbacksAndMessages(null)
                            readScreenAloud()
                        } else {
                            lastTapAt = now
                            handler.postDelayed({
                                if (lastTapAt == now) {
                                    lastTapAt = 0L
                                    openJarvisListening()
                                }
                            }, 400)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacksAndMessages(null)
                    true
                }
                else -> false
            }
        }

        bubbleView = view
        try {
            wm.addView(view, layoutParams)
        } catch (_: Exception) {
            stopSelf()
        }
    }

    companion object {
        const val ACTION_STOP = "com.jarvis.pixel.STOP_OVERLAY"

        @Volatile
        var isRunning: Boolean = false
    }
}

/**
 * Núcleo de energía: resplandor difuminado, anillos con degradado que
 * giran a distinta velocidad, partículas en órbita, marcas tipo reloj y
 * un ecualizador radial que respira. Mucho más "vivo" que arcos planos.
 */
private class RingBubbleView(context: Context) : View(context) {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        maskFilter = BlurMaskFilter(28f, BlurMaskFilter.Blur.NORMAL)
    }
    private var startTime = System.nanoTime()
    @Volatile var voiceLevel: Float = 0f

    init {
        // El desenfoque del resplandor necesita capa de software.
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val t = (System.nanoTime() - startTime) / 1_000_000_000f
        val cx = width / 2f
        val cy = height / 2f
        val baseR = minOf(width, height) / 2f
        val breathe = (sin(t * 2.1f) * 0.5f + 0.5f)
        val pulse = ((sin(t * 4.6f) * 0.5f + 0.5f) * 0.45f +
            voiceLevel * 0.85f).coerceIn(0f, 1.25f)

        // Resplandor exterior difuminado
        glowPaint.color = Color.argb((90 + breathe * 80).toInt(), 255, 110, 0)
        canvas.drawCircle(cx, cy, baseR * (0.72f + breathe * 0.08f), glowPaint)

        // Fondo oscuro con degradado radial (vidrio)
        fillPaint.shader = RadialGradient(
            cx - baseR * 0.25f, cy - baseR * 0.3f, baseR * 1.15f,
            intArrayOf(
                Color.argb(235, 26, 34, 54),
                Color.argb(240, 8, 12, 24),
                Color.argb(245, 3, 5, 12)
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, baseR * 0.97f, fillPaint)
        fillPaint.shader = null

        // Marcas tipo reloj en el borde
        strokePaint.shader = null
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0)
            val long = i % 5 == 0
            val r1 = baseR * if (long) 0.86f else 0.90f
            val r2 = baseR * 0.94f
            strokePaint.color = Color.argb(if (long) 170 else 80, 255, 150, 60)
            strokePaint.strokeWidth = if (long) 2.4f else 1.2f
            canvas.drawLine(
                cx + (cos(a) * r1).toFloat(), cy + (sin(a) * r1).toFloat(),
                cx + (cos(a) * r2).toFloat(), cy + (sin(a) * r2).toFloat(),
                strokePaint
            )
        }

        fun gradientArc(
            radius: Float,
            startDeg: Float,
            sweepDeg: Float,
            widthPx: Float,
            colors: IntArray
        ) {
            strokePaint.shader = SweepGradient(cx, cy, colors, null)
            strokePaint.strokeWidth = widthPx
            canvas.save()
            canvas.rotate(startDeg, cx, cy)
            canvas.drawArc(
                RectF(cx - radius, cy - radius, cx + radius, cy + radius),
                0f, sweepDeg, false, strokePaint
            )
            canvas.restore()
            strokePaint.shader = null
        }

        val orangeSweep = intArrayOf(
            Color.argb(0, 255, 85, 0),
            Color.rgb(255, 85, 0),
            Color.rgb(255, 170, 60),
            Color.rgb(255, 230, 180),
            Color.argb(0, 255, 122, 0)
        )
        gradientArc(baseR * 0.80f, t * 55f % 360f, 240f, 6f + pulse * 3f, orangeSweep)
        gradientArc(baseR * 0.66f, -t * 80f % 360f, 200f, 8f + pulse * 4f, orangeSweep)
        gradientArc(baseR * 0.52f, t * 120f % 360f, 150f, 5f + pulse * 3f, orangeSweep)

        // Ecualizador radial que respira
        for (i in 0 until 36) {
            val a = Math.toRadians(i * 10.0)
            val level = (sin(t * 5.2f + i * 0.85f) * 0.5f + 0.5f)
            val r1 = baseR * 0.34f
            val r2 = baseR * (0.38f + level * 0.10f)
            strokePaint.color = Color.argb((120 + level * 120).toInt(), 255, 140, 40)
            strokePaint.strokeWidth = 2.6f
            canvas.drawLine(
                cx + (cos(a) * r1).toFloat(), cy + (sin(a) * r1).toFloat(),
                cx + (cos(a) * r2).toFloat(), cy + (sin(a) * r2).toFloat(),
                strokePaint
            )
        }

        // Partículas en órbita
        for (i in 0 until 10) {
            val speed = 0.7f + i * 0.13f
            val a = t * speed + i * 2.399f
            val orbit = baseR * (0.58f + (i % 3) * 0.11f)
            val px = cx + cos(a.toDouble()).toFloat() * orbit
            val py = cy + sin(a.toDouble()).toFloat() * orbit
            val twinkle = (sin(t * 3f + i * 1.7f) * 0.5f + 0.5f)
            fillPaint.color = Color.argb((90 + twinkle * 150).toInt(), 255, 190, 110)
            canvas.drawCircle(px, py, 1.6f + twinkle * 2.2f, fillPaint)
        }

        // Núcleo con degradado y brillo
        fillPaint.shader = RadialGradient(
            cx - baseR * 0.06f, cy - baseR * 0.08f, baseR * 0.30f,
            intArrayOf(
                Color.rgb(255, 246, 220),
                Color.rgb(255, 180, 80),
                Color.rgb(255, 110, 0),
                Color.argb(0, 255, 85, 0)
            ),
            floatArrayOf(0f, 0.35f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, baseR * (0.27f + pulse * 0.03f), fillPaint)
        fillPaint.shader = null

        // Filamentos de plasma entre el núcleo y los anillos
        strokePaint.shader = null
        for (i in 0 until 7) {
            val a1 = t * (0.9f + i * 0.17f) + i * 0.897f
            val a2 = a1 + 0.55f + sin(t * 2.3f + i) * 0.22f
            val r1 = baseR * 0.30f
            val r2 = baseR * (0.62f + (i % 3) * 0.07f)
            val path = android.graphics.Path()
            path.moveTo(cx + cos(a1.toDouble()).toFloat() * r1,
                cy + sin(a1.toDouble()).toFloat() * r1)
            val midA = (a1 + a2) / 2f
            val midR = (r1 + r2) / 2f * (1f + sin(t * 3.1f + i * 2f) * 0.10f)
            path.quadTo(
                cx + cos(midA.toDouble()).toFloat() * midR,
                cy + sin(midA.toDouble()).toFloat() * midR,
                cx + cos(a2.toDouble()).toFloat() * r2,
                cy + sin(a2.toDouble()).toFloat() * r2
            )
            strokePaint.color = Color.argb(
                (36 + pulse * 70).toInt(), 255, 150, 60
            )
            strokePaint.strokeWidth = 1.6f + pulse * 1.4f
            canvas.drawPath(path, strokePaint)
        }

        // Destello de lente horizontal
        strokePaint.color = Color.argb((50 + pulse * 80).toInt(), 255, 210, 150)
        strokePaint.strokeWidth = 1.8f
        canvas.drawLine(cx - baseR * 0.92f, cy, cx + baseR * 0.92f, cy, strokePaint)

        // Reflejo de vidrio superior (volumen 3D)
        fillPaint.shader = RadialGradient(
            cx - baseR * 0.34f, cy - baseR * 0.48f, baseR * 0.75f,
            intArrayOf(
                Color.argb(52, 255, 255, 255),
                Color.argb(0, 255, 255, 255)
            ),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.save()
        canvas.clipPath(android.graphics.Path().apply {
            addCircle(cx, cy, baseR * 0.97f, android.graphics.Path.Direction.CW)
        })
        canvas.drawOval(
            RectF(cx - baseR * 0.85f, cy - baseR * 1.02f,
                cx + baseR * 0.55f, cy - baseR * 0.18f),
            fillPaint
        )
        canvas.restore()
        fillPaint.shader = null

        postInvalidateDelayed(16)
    }
}
