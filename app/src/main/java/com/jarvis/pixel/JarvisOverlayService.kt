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
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Burbuja flotante de JARVIS: núcleo de energía naranja animado sobre
 * otras apps, con resplandor, partículas en órbita y ecualizador radial.
 *
 * - Un toque: abre JARVIS y empieza a escuchar de inmediato.
 * - Doble toque: lee en voz alta lo que hay en pantalla (segundo plano).
 * - Arrastrar: mueve la burbuja. Mantener presionado: la oculta.
 */
class JarvisOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var bubbleView: RingBubbleView? = null
    private var tts: TextToSpeech? = null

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
        val pulse = (sin(t * 4.6f) * 0.5f + 0.5f)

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

        postInvalidateDelayed(16)
    }
}
