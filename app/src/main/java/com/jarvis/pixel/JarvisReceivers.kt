package com.jarvis.pixel

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import androidx.core.app.NotificationCompat

/** Recordatorios programados por voz: notificación clara, sin nube. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = intent.getStringExtra("texto") ?: "Tu recordatorio"
        val assistant = intent.getStringExtra("asistente") ?: "JARVIS"
        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    "jarvis_recordatorios", "Recordatorios de $assistant",
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, "jarvis_recordatorios")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("$assistant te recuerda")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            manager.notify((System.currentTimeMillis() % 100000).toInt(), notification)
        } catch (_: SecurityException) {
        }
    }
}

/** Filtro de llamadas: números muy cortos/desconocidos se silencian. */
class JarvisCallScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        val number = callDetails.handle?.schemeSpecificPart.orEmpty()
            .filter { it.isDigit() }
        val suspicious = number.isNotEmpty() && number.length < 7
        val response = CallResponse.Builder()
            .setDisallowCall(suspicious)
            .setRejectCall(suspicious)
            .setSkipCallLog(false)
            .setSkipNotification(suspicious)
            .build()
        respondToCall(callDetails, response)
    }
}
