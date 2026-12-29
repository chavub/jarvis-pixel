package com.jarvis.pixel

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Guarda el texto visible de la pantalla actual para que JARVIS pueda
 * leerlo o resumirlo cuando el usuario lo pide. El texto solo sale del
 * teléfono si el usuario pide analizarlo con Gemini.
 */
object ScreenStore {
    @Volatile
    var latestText: String = ""

    @Volatile
    var latestPackage: String = ""

    @Volatile
    var updatedAt: Long = 0L
}

class JarvisAccessibilityService : AccessibilityService() {

    private var lastProcessedAt = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || pkg == packageName) return

        val now = System.currentTimeMillis()
        val isWindowChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (!isWindowChange && now - lastProcessedAt < 700) return
        lastProcessedAt = now

        val root = rootInActiveWindow ?: return
        val texts = LinkedHashSet<String>()
        collectText(root, texts, depth = 0)
        val joined = texts.joinToString("\n").trim()
        if (joined.length >= 20) {
            ScreenStore.latestText = joined.take(12000)
            ScreenStore.latestPackage = pkg
            ScreenStore.updatedAt = now
        }
    }

    private fun collectText(
        node: AccessibilityNodeInfo?,
        out: LinkedHashSet<String>,
        depth: Int
    ) {
        if (node == null || depth > 14 || out.size > 220) return
        val text = node.text?.toString()?.trim().orEmpty()
        if (text.isNotEmpty()) out.add(text)
        val description = node.contentDescription?.toString()?.trim().orEmpty()
        if (description.isNotEmpty() && description != text) out.add(description)
        for (i in 0 until node.childCount) {
            collectText(node.getChild(i), out, depth + 1)
        }
    }

    override fun onInterrupt() {
        // Sin acción: solo leemos texto, no interrumpimos al usuario.
    }
}
