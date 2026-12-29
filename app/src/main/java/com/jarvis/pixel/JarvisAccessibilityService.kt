package com.jarvis.pixel

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Lector y controlador de pantalla.
 *
 * - Guarda el texto visible para leerlo/resumirlo cuando se pide.
 * - Puede tocar botones por texto, deslizar, regresar, ir a inicio y
 *   escribir en el campo enfocado (control de aplicaciones).
 * - Si JARVIS dejó un mensaje de WhatsApp listo para enviar, toca el
 *   botón de enviar automáticamente.
 *
 * El texto solo sale del teléfono si el usuario pide analizarlo.
 */
object ScreenStore {
    @Volatile
    var latestText: String = ""

    @Volatile
    var latestPackage: String = ""

    @Volatile
    var updatedAt: Long = 0L

    /** Marca de tiempo hasta la que se puede auto-enviar en WhatsApp. */
    @Volatile
    var whatsAppSendUntil: Long = 0L
}

class JarvisAccessibilityService : AccessibilityService() {

    private var lastProcessedAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        captureNow()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || pkg == packageName) return

        // Auto-envío de WhatsApp: JARVIS abrió el chat con el mensaje
        // escrito y el usuario pidió enviarlo.
        if ((pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b") &&
            System.currentTimeMillis() < ScreenStore.whatsAppSendUntil
        ) {
            if (clickWhatsAppSend()) {
                ScreenStore.whatsAppSendUntil = 0L
            }
        }

        val now = System.currentTimeMillis()
        val isWindowChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (!isWindowChange && now - lastProcessedAt < 350) return
        lastProcessedAt = now
        captureNow(pkg)
    }

    /** Captura el texto de la ventana activa en este momento. */
    fun captureNow(knownPackage: String? = null): String {
        val root = rootInActiveWindow
            ?: windows.firstOrNull { it.isActive }?.root
            ?: windows.firstOrNull()?.root
            ?: return ScreenStore.latestText
        val pkg = knownPackage
            ?: root.packageName?.toString().orEmpty()
        if (pkg == packageName) return ScreenStore.latestText
        val texts = LinkedHashSet<String>()
        collectText(root, texts, depth = 0)
        val joined = texts.joinToString("\n").trim()
        if (joined.length >= 10) {
            ScreenStore.latestText = joined.take(12000)
            if (pkg.isNotEmpty()) ScreenStore.latestPackage = pkg
            ScreenStore.updatedAt = System.currentTimeMillis()
        }
        return ScreenStore.latestText
    }

    private fun collectText(
        node: AccessibilityNodeInfo?,
        out: LinkedHashSet<String>,
        depth: Int
    ) {
        if (node == null || depth > 16 || out.size > 260) return
        val text = node.text?.toString()?.trim().orEmpty()
        if (text.isNotEmpty()) out.add(text)
        val description = node.contentDescription?.toString()?.trim().orEmpty()
        if (description.isNotEmpty() && description != text) out.add(description)
        for (i in 0 until node.childCount) {
            collectText(node.getChild(i), out, depth + 1)
        }
    }

    /** Busca un nodo tocable cuyo texto o descripción contenga [label]. */
    fun clickByText(label: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findClickable(root, label.lowercase(), depth = 0) ?: return false
        var node: AccessibilityNodeInfo? = target
        while (node != null) {
            if (node.isClickable) {
                return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            node = node.parent
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun findClickable(
        node: AccessibilityNodeInfo?,
        labelLower: String,
        depth: Int
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 16) return null
        val text = node.text?.toString()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        if ((text.isNotEmpty() && text.contains(labelLower)) ||
            (desc.isNotEmpty() && desc.contains(labelLower))
        ) {
            return node
        }
        for (i in 0 until node.childCount) {
            val found = findClickable(node.getChild(i), labelLower, depth + 1)
            if (found != null) return found
        }
        return null
    }

    private fun clickWhatsAppSend(): Boolean {
        val root = rootInActiveWindow ?: return false
        val byId = root.findAccessibilityNodeInfosByViewId("com.whatsapp:id/send")
        val byIdBiz = root.findAccessibilityNodeInfosByViewId("com.whatsapp.w4b:id/send")
        val node = (byId + byIdBiz).firstOrNull { it.isClickable || it.isVisibleToUser }
        if (node != null) {
            var current: AccessibilityNodeInfo? = node
            while (current != null) {
                if (current.isClickable) {
                    return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                current = current.parent
            }
        }
        return clickByText("enviar")
    }

    fun scrollDown(): Boolean {
        val root = rootInActiveWindow ?: return false
        return scrollNode(root, forward = true, depth = 0)
    }

    fun scrollUp(): Boolean {
        val root = rootInActiveWindow ?: return false
        return scrollNode(root, forward = false, depth = 0)
    }

    private fun scrollNode(
        node: AccessibilityNodeInfo?,
        forward: Boolean,
        depth: Int
    ): Boolean {
        if (node == null || depth > 12) return false
        if (node.isScrollable) {
            val action = if (forward) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            } else {
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            }
            if (node.performAction(action)) return true
        }
        for (i in 0 until node.childCount) {
            if (scrollNode(node.getChild(i), forward, depth + 1)) return true
        }
        return false
    }

    /** Escribe texto en el campo editable enfocado. */
    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                text
            )
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun openNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)

    override fun onInterrupt() {
        // Sin acción.
    }

    companion object {
        @Volatile
        var instance: JarvisAccessibilityService? = null
    }
}
