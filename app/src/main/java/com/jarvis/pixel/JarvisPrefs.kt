package com.jarvis.pixel

import android.content.SharedPreferences
import org.json.JSONArray

/**
 * Lectura segura de preferencias.
 *
 * Las versiones anteriores de JARVIS guardaron algunos valores con otros
 * nombres y tipos (por ejemplo, personalidad como Int en
 * personality_kindness). SharedPreferences lanza ClassCastException si se
 * pide un tipo distinto al guardado, y eso en la primera composición se ve
 * como "la app se cierra al abrir". Aquí nunca se usa getString/getFloat/
 * getBoolean directo sobre datos heredados: se lee el mapa crudo, se
 * convierte lo convertible, se descarta lo corrupto y se reescribe el
 * valor ya migrado con el tipo correcto.
 */
internal object JarvisPrefs {

    private fun raw(prefs: SharedPreferences, key: String): Any? = try {
        prefs.all[key]
    } catch (_: Exception) {
        null
    }

    fun string(prefs: SharedPreferences, key: String, default: String): String {
        val value = when (val v = raw(prefs, key)) {
            is String -> v
            is Number, is Boolean -> v.toString()
            else -> return default
        }
        if (raw(prefs, key) !is String) {
            try { prefs.edit().putString(key, value).apply() } catch (_: Exception) {}
        }
        return value
    }

    fun boolean(prefs: SharedPreferences, key: String, default: Boolean): Boolean {
        val value = when (val v = raw(prefs, key)) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> when (v.trim().lowercase()) {
                "true", "1", "si", "sí" -> true
                "false", "0", "no" -> false
                else -> return default
            }
            else -> return default
        }
        if (raw(prefs, key) !is Boolean) {
            try { prefs.edit().putBoolean(key, value).apply() } catch (_: Exception) {}
        }
        return value
    }

    fun float(
        prefs: SharedPreferences,
        key: String,
        default: Float,
        min: Float,
        max: Float
    ): Float {
        val parsed = when (val v = raw(prefs, key)) {
            is Number -> v.toFloat()
            is String -> v.trim().replace(',', '.').toFloatOrNull()
            is Boolean -> if (v) 1f else 0f
            else -> null
        }
        val value = if (parsed == null || !parsed.isFinite()) default
        else parsed.coerceIn(min, max)
        if (parsed != null && value.isFinite() &&
            (raw(prefs, key) !is Float || value != parsed)
        ) {
            try { prefs.edit().putFloat(key, value).apply() } catch (_: Exception) {}
        }
        return value
    }

    /** Lee una lista guardada como JSON; acepta el formato viejo de notas
     *  en texto plano, una por línea. Nunca lanza. */
    fun stringList(prefs: SharedPreferences, key: String): List<String> {
        val text = string(prefs, key, "")
        if (text.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(text)
            List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        } catch (_: Exception) {
            // Formato heredado (v3.x): notas separadas por saltos de línea.
            text.lines().map { it.trim().trimStart('-', '•', ' ') }
                .filter { it.isNotBlank() }
        }
    }

    /**
     * Migra claves de versiones anteriores a las de JARVIS Uno, solo si la
     * clave nueva aún no existe. Idempotente y sin lanzar excepciones.
     */
    fun migrateLegacy(prefs: SharedPreferences) {
        try {
            val editor = prefs.edit()
            var changed = false
            fun has(key: String) = try { prefs.contains(key) } catch (_: Exception) { false }

            // Personalidad: v3.x guardaba Int en personality_*.
            val personality = listOf(
                "personality_kindness" to "p_amabilidad",
                "personality_sarcasm" to "p_sarcasmo",
                "personality_playfulness" to "p_picardia",
                "personality_rudeness" to "p_groseria"
            )
            for ((oldKey, newKey) in personality) {
                if (!has(newKey) && has(oldKey)) {
                    val value = float(prefs, oldKey, Float.NaN, 0f, 100f)
                    if (value.isFinite()) {
                        editor.putFloat(newKey, value); changed = true
                    }
                }
            }
            // Interruptores renombrados.
            if (!has("use_ollama") && has("hybrid_ollama")) {
                editor.putBoolean("use_ollama", boolean(prefs, "hybrid_ollama", true))
                changed = true
            }
            if (!has("continuous") && has("continuous_conversation")) {
                editor.putBoolean(
                    "continuous", boolean(prefs, "continuous_conversation", true)
                )
                changed = true
            }
            if (!has("british_voice") && has("natural_voice_mx")) {
                editor.putBoolean(
                    "british_voice", !boolean(prefs, "natural_voice_mx", true)
                )
                changed = true
            }
            // Historial: v3.x usaba chat_history con el mismo formato JSON.
            if (!has("uno_history") && has("chat_history")) {
                val old = string(prefs, "chat_history", "")
                if (old.isNotBlank()) {
                    editor.putString("uno_history", old); changed = true
                }
            }
            if (changed) editor.apply()
        } catch (_: Exception) {
            // La migración jamás debe tumbar el arranque; los getters seguros
            // de arriba siguen protegiendo cada lectura.
        }
    }
}
