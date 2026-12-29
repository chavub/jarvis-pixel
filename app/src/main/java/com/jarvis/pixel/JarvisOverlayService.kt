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
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.sin

/**
 * Burbuja flotante de JARVIS: anillos naranjas animados sobre otras apps.
 * Tocar abre JARVIS, arrastrar mueve la burbuja y mantener presionado la cierra.
 */
class JarvisOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var bubbleView: RingBubbleView? = null
    private var params: WindowManager.LayoutParams? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        showBubble()
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (bubbleView == null) {
            showBubble()
        }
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
        isRunning = false
        super.onDestroy()
    }

    private fun startAsForeground() {
        val channelId = "jarvis_overlay"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "JARVIS flotante",
                NotificationManager.IMPORTANCE_LOW
            )
            manager?.createNotificationChannel(channel)
        }
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = Notification.Builder(this, channelId)
            .setContentTitle("JARVIS activo")
            .setContentText("Toca la burbuja naranja para hablar con JARVIS.")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    42,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(42, notification)
            }
        } catch (_: Exception) {
            // Si el sistema no permite el servicio en primer plano,
            // la burbuja igual se muestra mientras el proceso viva.
        }
    }

    private fun showBubble() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val sizePx = (82 * resources.displayMetrics.density).toInt()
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
        params = layoutParams

        val view = RingBubbleView(this)
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var downAt = 0L
        val longPressHandler = Handler(Looper.getMainLooper())
        var longPressed = false

        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = layoutParams.x
                    startY = layoutParams.y
                    downAt = System.currentTimeMillis()
                    longPressed = false
                    longPressHandler.postDelayed({
                        if (abs(event.rawX - downX) < 24 && abs(event.rawY - downY) < 24) {
                            longPressed = true
                            stopSelf()
                        }
                    }, 650)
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
                    longPressHandler.removeCallbacksAndMessages(null)
                    val moved = abs(event.rawX - downX) + abs(event.rawY - downY)
                    val elapsed = System.currentTimeMillis() - downAt
                    if (!longPressed && moved < 28 && elapsed < 450) {
                        val intent = Intent(this, MainActivity::class.java).apply {
                            addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                            )
                        }
                        startActivity(intent)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    longPressHandler.removeCallbacksAndMessages(null)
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

/** Anillos naranjas animados, iguales a los de la pantalla principal. */
private class RingBubbleView(context: Context) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private var angle = 0f
    private var tick = 0

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val baseR = minOf(width, height) / 2f
        val pulse = (sin(tick * 0.35) * 0.5 + 0.5).toFloat()

        // Fondo oscuro circular
        fillPaint.color = Color.argb(225, 4, 9, 20)
        canvas.drawCircle(cx, cy, baseR * 0.98f, fillPaint)

        // Resplandor
        fillPaint.color = Color.argb((60 + pulse * 70).toInt(), 255, 122, 0)
        canvas.drawCircle(cx, cy, baseR * (0.40f + pulse * 0.10f), fillPaint)

        fun arc(radius: Float, start: Float, sweep: Float, color: Int, widthPx: Float) {
            paint.color = color
            paint.strokeWidth = widthPx
            canvas.drawArc(
                RectF(cx - radius, cy - radius, cx + radius, cy + radius),
                start,
                sweep,
                false,
                paint
            )
        }

        arc(baseR * 0.88f, angle, 150f, Color.rgb(255, 85, 0), 7f + pulse * 4f)
        arc(baseR * 0.88f, angle + 190f, 90f, Color.argb(150, 255, 122, 0), 5f)
        arc(baseR * 0.68f, -angle * 0.8f, 215f, Color.rgb(255, 122, 0), 9f + pulse * 5f)
        arc(baseR * 0.48f, angle * 1.4f, 125f, Color.rgb(255, 179, 71), 6f + pulse * 4f)

        // Núcleo
        fillPaint.color = Color.rgb(255, 122, 0)
        canvas.drawCircle(cx, cy, baseR * (0.16f + pulse * 0.04f), fillPaint)
        fillPaint.color = Color.rgb(255, 224, 178)
        canvas.drawCircle(cx, cy, baseR * 0.07f, fillPaint)

        angle = (angle + 3.2f) % 360f
        tick++
        postInvalidateDelayed(50)
    }
}
