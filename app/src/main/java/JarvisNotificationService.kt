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
        if (title.isEmpty() && text.isEmpty()) return

        val key = "${sbn.packageName}|$title".lowercase()
        MessageStore.lastMessages[key] = CapturedMessage(
            packageName = sbn.packageName,
            sender = title.ifEmpty { sbn.packageName },
            text = text,
            timestamp = System.currentTimeMillis()
        )
        MessageStore.latestSenderKey = key

        val replyAction = sbn.notification.actions?.firstOrNull { action ->
            action.remoteInputs?.isNotEmpty() == true
        }
        if (replyAction != null) {
            MessageStore.saveAction(key, replyAction)
        }
    }
}
