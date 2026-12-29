package com.jarvis.pixel

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.ConcurrentHashMap

data class CapturedMessage(
    val packageName: String,
    val sender: String,
    val text: String,
    val timestamp: Long
)

object MessageStore {
    val lastMessages = ConcurrentHashMap<String, CapturedMessage>()
    private val replyActions = ConcurrentHashMap<String, Notification.Action>()
    var latestSenderKey: String? = null

    // Historial reciente (correos y mensajes) para poder revisarlos.
    private val recent = ArrayDeque<CapturedMessage>()

    private val emailPackages = setOf(
        "com.google.android.gm",
        "com.microsoft.office.outlook",
        "com.yahoo.mobile.client.android.mail",
        "com.samsung.android.email.provider",
        "ch.protonmail.android"
    )

    fun addRecent(message: CapturedMessage) {
        synchronized(recent) {
            recent.addFirst(message)
            while (recent.size > 40) {
                recent.removeLast()
            }
        }
    }

    fun recentEmails(limit: Int = 3): List<CapturedMessage> = synchronized(recent) {
        recent.filter { it.packageName in emailPackages }.take(limit)
    }

    fun recentMessages(limit: Int = 3): List<CapturedMessage> = synchronized(recent) {
        recent.filter { it.packageName !in emailPackages }.take(limit)
    }

    fun latestEmailKey(): String? {
        val email = recentEmails(1).firstOrNull() ?: return null
        return "${email.packageName}|${email.sender}".lowercase()
    }

    fun saveAction(key: String, action: Notification.Action) {
        replyActions[key] = action
    }

    fun sendReply(key: String, replyText: String): Boolean {
        val action = replyActions[key] ?: return false
        val remoteInput = action.remoteInputs?.firstOrNull() ?: return false
        val intent = Intent()
        val bundle = Bundle().apply {
            putCharSequence(remoteInput.resultKey, replyText)
        }
        RemoteInput.addResultsToIntent(action.remoteInputs, intent, bundle)
        return try {
            action.actionIntent.send(null, 0, intent, null, null, null, null)
            true
        } catch (_: Exception) {
            false
        }
    }
}

class JarvisNotificationService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName) return
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val body = bigText.ifBlank { text }
        if (title.isEmpty() && body.isEmpty()) return

        val key = "${sbn.packageName}|$title".lowercase()
        val captured = CapturedMessage(
            packageName = sbn.packageName,
            sender = title.ifEmpty { sbn.packageName },
            text = body,
            timestamp = System.currentTimeMillis()
        )
        MessageStore.lastMessages[key] = captured
        MessageStore.addRecent(captured)
        MessageStore.latestSenderKey = key

        val replyAction = sbn.notification.actions?.firstOrNull { action ->
            action.remoteInputs?.isNotEmpty() == true
        }
        if (replyAction != null) {
            MessageStore.saveAction(key, replyAction)
        }
    }
}
