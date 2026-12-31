package com.jarvis.pixel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Burbuja JARVIS Uno: mini-orbe flotante sobre cualquier app.
 * Un toque abre el panel y escucha de inmediato, sin abrir la app.
 * Doble toque lee la pantalla. Arrastrar mueve. Mantener oculta.
 */
class JarvisOverlayService : Service() {

    companion object {
        const val ACTION_STOP = "com.jarvis.pixel.STOP_OVERLAY"
        @Volatile var isRunning: Boolean = false
    }

    private var windowManager: WindowManager? = null
    private var bubble: OrbView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panel: LinearLayout? = null
    private var panelStatus: TextView? = null
    private var panelText: TextView? = null
    private var panelOrb: OrbView? = null
    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())

    private val prefs by lazy { getSharedPreferences("jarvis_prefs", MODE_PRIVATE) }
    private val ownerName get() = JarvisPrefs.string(prefs, "owner_name", "José").ifBlank { "José" }
    private val assistantName get() = JarvisPrefs.string(prefs, "assistant_name", "JARVIS").ifBlank { "JARVIS" }
    private val paletteColor: Int
        get() = when (JarvisPrefs.string(prefs, "palette", "forja")) {
            "arc" -> Color.rgb(56, 189, 248)
            "esmeralda" -> Color.rgb(52, 211, 153)
            "violeta" -> Color.rgb(167, 139, 250)
            "carmesi" -> Color.rgb(244, 63, 94)
            else -> Color.rgb(255, 122, 26)
        }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale("es", "MX"))
                if (result == TextToSpeech.LANG_MISSING_DATA ||
                    result == TextToSpeech.LANG_NOT_SUPPORTED
                ) tts?.language = Locale("es")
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
        if (bubble == null) showBubble()
        isRunning = true
        return START_STICKY
    }

    override fun onDestroy() {
        bubble?.let { try { windowManager?.removeView(it) } catch (_: Exception) {} }
        bubble = null
        closePanel()
        recognizer?.destroy()
        scope.cancel()
        tts?.stop()
        tts?.shutdown()
        isRunning = false
        super.onDestroy()
    }

    private fun startAsForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    "jarvis_burbuja", "Burbuja JARVIS",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = Notification.Builder(this, "jarvis_burbuja")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("$assistantName flotante activo")
            .setContentText("Toca la burbuja y háblame, $ownerName")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    41, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else startForeground(41, notification)
        } catch (_: Exception) {
            try { startForeground(41, notification) } catch (_: Exception) {}
        }
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun showBubble() {
        windowManager = getSystemService(WindowManager::class.java)
        val size = (64 * resources.displayMetrics.density).toInt()
        val view = OrbView(this, paletteColor)
        val params = WindowManager.LayoutParams(
            size, size, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - size - 24
            y = resources.displayMetrics.heightPixels / 3
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var downTime = 0L
        var lastTap = 0L
        var moved = false
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params.x; startY = params.y
                    downTime = System.currentTimeMillis()
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (abs(dx) > 14 || abs(dy) > 14) moved = true
                    if (moved) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        try { windowManager?.updateViewLayout(view, params) }
                        catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val now = System.currentTimeMillis()
                    when {
                        moved -> snapToEdge(view, params)
                        now - downTime > 650 -> {
                            speak("Me oculto, $ownerName. Actívame en el engrane.")
                            stopSelf()
                        }
                        now - lastTap < 380 -> {
                            lastTap = 0
                            readScreenAloud()
                        }
                        else -> {
                            lastTap = now
                            handler.postDelayed({
                                if (lastTap == now) {
                                    if (panel == null) openPanel() else closePanel()
                                }
                            }, 400)
                        }
                    }
                    true
                }
                else -> false
            }
        }
        bubble = view
        bubbleParams = params
        try { windowManager?.addView(view, params) } catch (_: Exception) {}
    }

    private fun snapToEdge(view: View, params: WindowManager.LayoutParams) {
        val width = resources.displayMetrics.widthPixels
        params.x = if (params.x + view.width / 2 < width / 2) 16
        else width - view.width - 16
        try { windowManager?.updateViewLayout(view, params) } catch (_: Exception) {}
    }

    private fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis-overlay")
    }

    private fun readScreenAloud() {
        val service = JarvisAccessibilityService.instance
        if (service == null) {
            speak("Activa mi lector de pantalla en Accesibilidad, $ownerName.")
            return
        }
        val text = service.captureNow().trim()
        if (text.isBlank()) {
            speak("No alcanzo a ver texto en esta pantalla.")
            return
        }
        val spoken = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            .take(14).joinToString(". ").take(900)
        speak("En pantalla dice: $spoken")
    }

    private fun openPanel() {
        closePanel()
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(14), dp(18), dp(16))
            background = GradientDrawable().apply {
                cornerRadius = dp(28).toFloat()
                setColor(Color.argb(242, 16, 11, 8))
                setStroke(dp(1), paletteColor)
            }
        }
        val orb = OrbView(this, paletteColor)
        layout.addView(orb, LinearLayout.LayoutParams(dp(96), dp(96)))
        panelOrb = orb
        val statusView = TextView(this).apply {
            text = "Te escucho, $ownerName"
            setTextColor(paletteColor)
            textSize = 15f
            gravity = Gravity.CENTER
        }
        layout.addView(statusView)
        panelStatus = statusView
        val textView = TextView(this).apply {
            text = ""
            setTextColor(Color.rgb(255, 243, 232))
            textSize = 15f
            gravity = Gravity.CENTER
            maxLines = 5
        }
        layout.addView(
            textView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        )
        panelText = textView
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun panelButton(label: String, action: () -> Unit): Button =
            Button(this).apply {
                text = label
                setTextColor(Color.BLACK)
                background = GradientDrawable().apply {
                    cornerRadius = dp(50).toFloat()
                    setColor(paletteColor)
                }
                setOnClickListener { action() }
            }
        buttons.addView(panelButton("HABLAR") { listen() })
        buttons.addView(panelButton("ABRIR APP") {
            closePanel()
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        })
        buttons.addView(panelButton("CERRAR") { closePanel() })
        layout.addView(
            buttons,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        )
        val width = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        val params = WindowManager.LayoutParams(
            width, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(28)
        }
        panel = layout
        try { windowManager?.addView(layout, params) } catch (_: Exception) {}
        listen()
    }

    private fun closePanel() {
        panel?.let { try { windowManager?.removeView(it) } catch (_: Exception) {} }
        panel = null
        panelStatus = null
        panelText = null
        panelOrb = null
    }

    private fun listen() {
        tts?.stop()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            panelStatus?.text = "Voz no disponible en este Pixel"
            return
        }
        recognizer?.destroy()
        val speech = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = speech
        speech.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                panelStatus?.text = "Te escucho, $ownerName"
                panelOrb?.state = 1
                bubble?.state = 1
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                val level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                panelOrb?.level = level
                bubble?.level = level
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                panelStatus?.text = "Pensando…"
                panelOrb?.state = 2
            }
            override fun onError(error: Int) {
                panelStatus?.text = "No te escuché. Toca HABLAR"
                panelOrb?.state = 0
                bubble?.state = 0
            }
            override fun onResults(results: Bundle?) {
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isBlank()) {
                    panelStatus?.text = "No te escuché. Toca HABLAR"
                    panelOrb?.state = 0
                } else answer(text)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                panelText?.text = partialResults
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
        }
        try { speech.startListening(intent) } catch (_: Exception) {
            panelStatus?.text = "No pude abrir el micrófono"
        }
    }

    private fun answer(question: String) {
        panelText?.text = "“$question”"
        panelStatus?.text = "Pensando…"
        panelOrb?.state = 2
        val apiKey = JarvisPrefs.string(prefs, "gemini_api_key", "")
        val ollamaUrl = JarvisPrefs.string(prefs, "ollama_url", "http://192.168.1.100:8765")
        val model = JarvisPrefs.string(prefs, "ollama_model", "qwen2.5:1.5b")
        val system = "Eres $assistantName, asistente personal exclusivo de $ownerName. " +
            "Español mexicano, ingenio seco con picardía, breve para voz. " +
            "Si pide abrir apps, rutas o alarmas, dile que lo haga en la app " +
            "tocando ABRIR APP, salvo que solo sea conversación."
        scope.launch {
            var result: Result<String>? = null
            if (OllamaClient.isReachable(ollamaUrl)) {
                result = OllamaClient.ask(ollamaUrl, model, system, question)
            }
            if (result == null || result.isFailure) {
                result = if (apiKey.isNotBlank())
                    GeminiClient.ask(apiKey, system, question)
                else Result.failure(
                    IllegalStateException(
                        "Me falta cerebro: clave de Gemini o tu PC conectada."
                    )
                )
            }
            val text = result.fold(
                { it },
                { it.message ?: "Algo falló, $ownerName." }
            )
            panelStatus?.text = assistantName
            panelText?.text = text
            panelOrb?.state = 3
            bubble?.state = 3
            speak(text)
            handler.postDelayed({
                panelOrb?.state = 0
                bubble?.state = 0
            }, 6000)
        }
    }

    /**
     * Mini-orbe 3D: anillos toroidales inclinados con oclusión frente/atrás,
     * sombreado por luz y esfera con destello, igual que el orbe principal.
     */
    private class OrbView(context: Context, private val mainColor: Int) : View(context) {
        var state: Int = 0 // 0 idle, 1 escuchando, 2 pensando, 3 hablando
        var level: Float = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private var angle = 0f
        private val handler = Handler(Looper.getMainLooper())
        private val ticker = object : Runnable {
            override fun run() {
                angle = (angle + when (state) {
                    2 -> 3.4f; 1 -> 1.9f; 3 -> 1.4f; else -> 0.55f
                }) % 360f
                invalidate()
                handler.postDelayed(this, 24)
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            handler.post(ticker)
        }

        override fun onDetachedFromWindow() {
            handler.removeCallbacks(ticker)
            super.onDetachedFromWindow()
        }

        private fun shade(factor: Float, alpha: Int): Int {
            val r = (Color.red(mainColor) * factor).toInt().coerceIn(0, 255)
            val g = (Color.green(mainColor) * factor).toInt().coerceIn(0, 255)
            val b = (Color.blue(mainColor) * factor).toInt().coerceIn(0, 255)
            return Color.argb(alpha, r, g, b)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val maxR = minOf(width, height) / 2f
            val energy = when (state) {
                1, 3 -> 0.45f + level * 0.55f
                2 -> 0.65f
                else -> 0.35f
            }
            val t = Math.toRadians(angle.toDouble())

            // Halo
            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(
                cx, cy, maxR,
                intArrayOf(shade(1f, (95 * energy).toInt()), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, maxR, paint)
            paint.shader = null

            // Anillo inclinado: arco trasero oscuro, luego esfera, luego
            // arco delantero brillante y más grueso (perspectiva + luz).
            fun ring3d(radius: Float, tube: Float, tilt: Float, rot: Float, phase: Float, front: Boolean) {
                val ry = radius * cos(tilt.toDouble()).toFloat().coerceAtLeast(0.16f)
                canvas.save()
                canvas.rotate(rot, cx, cy)
                rect.set(cx - radius, cy - ry, cx + radius, cy + ry)
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                // Segmentos con huecos que giran (phase) en cada mitad.
                for (seg in 0 until 3) {
                    val start = phase + seg * 120f
                    // Recorta el segmento a la mitad trasera (180..360) o delantera (0..180).
                    var s = start % 360f
                    if (s < 0) s += 360f
                    val sweep = 86f
                    val lo = if (front) 0f else 180f
                    val hi = if (front) 180f else 360f
                    val a = maxOf(s, lo)
                    val b = minOf(s + sweep, hi)
                    if (b > a) {
                        val light = if (front) 1.25f else 0.45f
                        paint.color = shade(light, if (front) 255 else 165)
                        paint.strokeWidth = tube * (if (front) 1.18f else 0.82f)
                        canvas.drawArc(rect, a, b - a, false, paint)
                        if (front) {
                            paint.color = Color.argb(150, 255, 240, 220)
                            paint.strokeWidth = tube * 0.34f
                            canvas.drawArc(rect, a, (b - a) * 0.55f, false, paint)
                        }
                    }
                    // Segmento que cruza el borde de la mitad.
                    if (s + sweep > 360f) {
                        val a2 = maxOf(0f, lo)
                        val b2 = minOf(s + sweep - 360f, hi)
                        if (b2 > a2 && front) {
                            paint.color = shade(1.25f, 255)
                            paint.strokeWidth = tube * 1.18f
                            canvas.drawArc(rect, a2, b2 - a2, false, paint)
                        }
                    }
                }
                canvas.restore()
            }

            val tilt1 = 1.05f + 0.18f * sin(t * 0.7).toFloat()
            val tilt2 = 0.58f + 0.22f * sin(t * 0.53 + 1.7).toFloat()
            ring3d(maxR * 0.68f, maxR * 0.075f, tilt1, -24f, angle, front = false)
            ring3d(maxR * 0.54f, maxR * 0.06f, tilt2, 32f, -angle * 1.4f, front = false)

            // Esfera con terminador y destello
            val coreR = maxR * 0.30f * (1f + level * 0.16f)
            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(
                cx - coreR * 0.38f, cy - coreR * 0.42f, coreR * 1.75f,
                intArrayOf(Color.WHITE, shade(1.3f, 255), mainColor, shade(0.32f, 255)),
                floatArrayOf(0f, 0.32f, 0.68f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, coreR, paint)
            paint.shader = null
            paint.color = Color.argb(200, 255, 255, 255)
            canvas.drawCircle(cx - coreR * 0.34f, cy - coreR * 0.4f, coreR * 0.2f, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(cx, cy, coreR * 0.2f * (1f + level * 0.4f), paint)

            ring3d(maxR * 0.68f, maxR * 0.075f, tilt1, -24f, angle, front = true)
            ring3d(maxR * 0.54f, maxR * 0.06f, tilt2, 32f, -angle * 1.4f, front = true)

            // Partículas con profundidad (frente: grandes y brillantes)
            paint.style = Paint.Style.FILL
            for (i in 0 until 14) {
                val orbit = maxR * (0.5f + (i % 4) * 0.07f)
                val a = t * (0.7 + (i % 3) * 0.3) + i * 2.4
                val depth = (sin(a) * 0.5 + 0.5).toFloat()
                paint.color = Color.argb(
                    (70 + 170 * depth * energy).toInt().coerceAtMost(255), 255, 226, 190
                )
                canvas.drawCircle(
                    cx + (cos(a) * orbit).toFloat(),
                    cy + (sin(a) * orbit * 0.72).toFloat(),
                    maxR * 0.014f * (0.6f + depth), paint
                )
            }
        }
    }
}
