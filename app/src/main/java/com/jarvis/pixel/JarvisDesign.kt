package com.jarvis.pixel

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Paletas personalizables de JARVIS Uno. Todo el color de la app sale de aquí. */
data class JarvisPalette(
    val id: String,
    val name: String,
    val primary: Color,
    val secondary: Color,
    val glow: Color,
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val onSurface: Color,
    val muted: Color
)

object JarvisPalettes {
    val Forja = JarvisPalette(
        "forja", "Forja", Color(0xFFFF7A1A), Color(0xFFFFB347), Color(0xFFFF5E00),
        Color(0xFF0B0705), Color(0xFF1A110A), Color(0xFF2A1B10),
        Color(0xFFFFF3E8), Color(0xFFC9A98F)
    )
    val Arc = JarvisPalette(
        "arc", "Reactor Arc", Color(0xFF38BDF8), Color(0xFFA5F3FC), Color(0xFF0EA5E9),
        Color(0xFF04090F), Color(0xFF0A1622), Color(0xFF12263A),
        Color(0xFFEAF6FF), Color(0xFF93B8CF)
    )
    val Esmeralda = JarvisPalette(
        "esmeralda", "Esmeralda", Color(0xFF34D399), Color(0xFFA7F3D0), Color(0xFF059669),
        Color(0xFF04100B), Color(0xFF0A1F16), Color(0xFF123527),
        Color(0xFFE9FFF5), Color(0xFF95C4AE)
    )
    val Violeta = JarvisPalette(
        "violeta", "Nebulosa", Color(0xFFA78BFA), Color(0xFFF0ABFC), Color(0xFF7C3AED),
        Color(0xFF0B0614), Color(0xFF1A102E), Color(0xFF2A1B4A),
        Color(0xFFF3EEFF), Color(0xFFB8A8D9)
    )
    val Carmesi = JarvisPalette(
        "carmesi", "Carmesí", Color(0xFFF43F5E), Color(0xFFFDA4AF), Color(0xFFE11D48),
        Color(0xFF100508), Color(0xFF220B12), Color(0xFF38121E),
        Color(0xFFFFEEF1), Color(0xFFD29AA6)
    )
    val all = listOf(Forja, Arc, Esmeralda, Violeta, Carmesi)
    fun byId(id: String): JarvisPalette = all.firstOrNull { it.id == id } ?: Forja
}

enum class OrbState { IDLE, LISTENING, THINKING, SPEAKING, ERROR }

/**
 * Orbe 2D de JARVIS Uno (restaurado en v4.3 a pedido de José, tras
 * retirar la animación 3D de v4.1/v4.2): núcleo con resplandor, anillos segmentados que giran
 * en sentidos opuestos, partículas en órbita y ecualizador radial que
 * reacciona al nivel de voz. Cada estado tiene su propio ritmo.
 */
@Composable
fun JarvisOrb(
    palette: JarvisPalette,
    state: OrbState,
    level: Float,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "orb")
    val speed = when (state) {
        OrbState.THINKING -> 2600
        OrbState.LISTENING -> 5200
        OrbState.SPEAKING -> 6800
        else -> 14000
    }
    val angle by transition.animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(speed, easing = LinearEasing), RepeatMode.Restart),
        label = "angle"
    )
    val pulse by transition.animateFloat(
        0.94f, 1.06f,
        infiniteRepeatable(
            tween(if (state == OrbState.IDLE) 2400 else 900),
            RepeatMode.Reverse
        ),
        label = "pulse"
    )
    // Guarda v4.2: un nivel NaN/Infinito no debe llegar al dibujo.
    val voice = level.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
    val energy = when (state) {
        OrbState.LISTENING, OrbState.SPEAKING -> 0.35f + voice * 0.65f
        OrbState.THINKING -> 0.55f
        OrbState.ERROR -> 0.25f
        OrbState.IDLE -> 0.3f
    }
    val primary = if (state == OrbState.ERROR) Color(0xFFEF4444) else palette.primary
    val secondary = if (state == OrbState.ERROR) Color(0xFFFCA5A5) else palette.secondary

    Canvas(modifier = modifier) {
        // Guarda v4.2: primera medición en cero = sin geometría válida;
        // degradados con radio cero pueden lanzar excepción al arrancar.
        if (!size.width.isFinite() || !size.height.isFinite() ||
            size.minDimension <= 1f || !angle.isFinite() || !pulse.isFinite()
        ) return@Canvas
        val center = Offset(size.width / 2f, size.height / 2f)
        val maxR = size.minDimension / 2f
        val coreR = maxR * 0.34f * pulse * (1f + voice * 0.10f)

        // Halo exterior
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    palette.glow.copy(alpha = 0.30f * energy + 0.08f),
                    palette.glow.copy(alpha = 0.10f * energy),
                    Color.Transparent
                ),
                center = center, radius = maxR
            ),
            radius = maxR, center = center
        )

        // Ecualizador radial (barras alrededor)
        val bars = 72
        for (i in 0 until bars) {
            val a = (i * 360f / bars + angle * 0.35f) * PI.toFloat() / 180f
            val wave = 0.5f + 0.5f * sin(i * 1.7f + angle * 0.09f)
            val len = maxR * (0.05f + 0.16f * energy * wave * (0.4f + voice))
            val r1 = maxR * 0.78f
            drawLine(
                color = primary.copy(alpha = 0.25f + 0.55f * energy * wave),
                start = Offset(center.x + cos(a) * r1, center.y + sin(a) * r1),
                end = Offset(center.x + cos(a) * (r1 + len), center.y + sin(a) * (r1 + len)),
                strokeWidth = maxR * 0.016f,
                cap = StrokeCap.Round
            )
        }

        // Anillos segmentados contrarrotantes
        fun ring(radius: Float, start: Float, sweep: Float, width: Float, color: Color) {
            drawArc(
                color = color,
                startAngle = start, sweepAngle = sweep, useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(width = width, cap = StrokeCap.Round)
            )
        }
        val rOut = maxR * 0.70f
        ring(rOut, angle, 118f, maxR * 0.035f, primary.copy(alpha = 0.95f))
        ring(rOut, angle + 150f, 62f, maxR * 0.035f, secondary.copy(alpha = 0.75f))
        ring(rOut, angle + 240f, 84f, maxR * 0.035f, primary.copy(alpha = 0.55f))
        val rMid = maxR * 0.585f
        ring(rMid, -angle * 1.35f, 96f, maxR * 0.026f, secondary.copy(alpha = 0.9f))
        ring(rMid, -angle * 1.35f + 140f, 150f, maxR * 0.026f, primary.copy(alpha = 0.6f))
        ring(rMid, -angle * 1.35f + 320f, 28f, maxR * 0.026f, secondary.copy(alpha = 0.8f))
        val rIn = maxR * 0.475f
        ring(rIn, angle * 0.7f + 40f, 200f, maxR * 0.020f, primary.copy(alpha = 0.85f))
        ring(rIn, angle * 0.7f + 280f, 46f, maxR * 0.020f, secondary.copy(alpha = 0.7f))

        // Marcas de calibración tipo instrumento
        for (i in 0 until 36) {
            val a = (i * 10f - angle * 0.22f) * PI.toFloat() / 180f
            val long = i % 9 == 0
            val r1 = maxR * 0.735f
            val r2 = r1 + maxR * (if (long) 0.045f else 0.022f)
            drawLine(
                color = secondary.copy(alpha = if (long) 0.8f else 0.35f),
                start = Offset(center.x + cos(a) * r1, center.y + sin(a) * r1),
                end = Offset(center.x + cos(a) * r2, center.y + sin(a) * r2),
                strokeWidth = maxR * 0.010f, cap = StrokeCap.Round
            )
        }

        // Partículas en órbita
        for (i in 0 until 26) {
            val orbit = maxR * (0.52f + (i % 5) * 0.055f)
            val a = (angle * (0.6f + (i % 4) * 0.23f) + i * 137.5f) * PI.toFloat() / 180f
            val twinkle = 0.35f + 0.65f * (0.5f + 0.5f * sin(angle * 0.12f + i * 2.1f))
            drawCircle(
                color = secondary.copy(alpha = twinkle * (0.35f + energy * 0.6f)),
                radius = maxR * (0.006f + (i % 3) * 0.004f),
                center = Offset(center.x + cos(a) * orbit, center.y + sin(a) * orbit * 0.96f)
            )
        }

        // Núcleo con degradado y brillo de lente
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    Color.White.copy(alpha = 0.95f),
                    secondary.copy(alpha = 0.95f),
                    primary.copy(alpha = 0.9f),
                    palette.glow.copy(alpha = 0.55f),
                    Color.Transparent
                ),
                center = Offset(center.x - coreR * 0.25f, center.y - coreR * 0.3f),
                radius = coreR * 1.9f
            ),
            radius = coreR * 1.55f, center = center
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.85f),
            radius = coreR * 0.20f * (1f + voice * 0.5f),
            center = center
        )
        // Filamentos de plasma
        for (i in 0 until 7) {
            val a = (angle * 1.8f + i * 51.4f) * PI.toFloat() / 180f
            val bend = 0.55f + 0.3f * sin(angle * 0.15f + i)
            drawLine(
                color = Color.White.copy(alpha = 0.28f + energy * 0.3f),
                start = center,
                end = Offset(
                    center.x + cos(a) * coreR * 1.25f,
                    center.y + sin(a + bend * 0.35f) * coreR * 1.25f
                ),
                strokeWidth = maxR * 0.008f, cap = StrokeCap.Round
            )
        }
    }
}

/** Fondo ambiental: degradado profundo con viñeta del color de la paleta. */
@Composable
fun JarvisBackdrop(palette: JarvisPalette, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(palette.background, palette.surface, palette.background)
                )
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        listOf(palette.glow.copy(alpha = 0.14f), Color.Transparent),
                        radius = 900f
                    )
                )
        )
        content()
    }
}
