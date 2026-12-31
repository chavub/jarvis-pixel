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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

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

/*
 * Orbe 3D de JARVIS Uno (v4.1).
 *
 * No es una imagen ni un truco 2D: cada anillo es un toro definido en el
 * espacio, rotado en tres ejes (giro propio, inclinación y precesión),
 * proyectado con perspectiva real y sombreado con luz difusa + especular
 * desde arriba a la izquierda. El pintor respeta la profundidad: primero
 * se dibuja lo que está detrás del núcleo, luego la esfera y al final lo
 * que pasa por delante, así los anillos se ocultan entre sí y con el
 * núcleo como objetos sólidos. Las partículas orbitan en planos inclinados
 * y cambian de tamaño y brillo según su z.
 *
 * Rendimiento: los segmentos se calculan en buffers FloatArray reutilizados
 * (sin asignaciones por fotograma) y son unos cientos de líneas con cap
 * redondo; en el Pixel 7 Pro eso sobra para 60 fps.
 */

// Luz principal: arriba, izquierda y hacia el espectador (z negativo = frente).
private const val LIGHT_X = -0.42f
private const val LIGHT_Y = -0.58f
private const val LIGHT_Z = -0.70f

private class OrbBuffers {
    // Segmentos de anillo: x1,y1,x2,y2, z, ancho, difusa, especular, anillo
    val seg = FloatArray(3 * 120 * 9)
    var segCount = 0
    // Partículas: x, y, z, radio, alfa
    val part = FloatArray(40 * 5)
    var partCount = 0
}

@Composable
fun JarvisOrb(
    palette: JarvisPalette,
    state: OrbState,
    level: Float,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "orb3d")
    val speed = when (state) {
        OrbState.THINKING -> 2400
        OrbState.LISTENING -> 5200
        OrbState.SPEAKING -> 6800
        else -> 16000
    }
    val angle by transition.animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(speed, easing = LinearEasing), RepeatMode.Restart),
        label = "angle"
    )
    val pulse by transition.animateFloat(
        0.95f, 1.05f,
        infiniteRepeatable(
            tween(if (state == OrbState.IDLE) 2600 else 850),
            RepeatMode.Reverse
        ),
        label = "pulse"
    )
    val buffers = remember { OrbBuffers() }
    val plasmaPath = remember { Path() }
    val voice = level.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
    val energy = when (state) {
        OrbState.LISTENING, OrbState.SPEAKING -> 0.35f + voice * 0.65f
        OrbState.THINKING -> 0.6f
        OrbState.ERROR -> 0.25f
        OrbState.IDLE -> 0.32f
    }
    val primary = if (state == OrbState.ERROR) Color(0xFFEF4444) else palette.primary
    val secondary = if (state == OrbState.ERROR) Color(0xFFFCA5A5) else palette.secondary
    val deep = lerp(primary, Color.Black, 0.72f)

    Canvas(modifier = modifier) {
        // Primera medición puede llegar en cero: sin tamaño no hay geometría
        // válida (radios cero en degradados pueden lanzar excepción).
        if (!size.width.isFinite() || !size.height.isFinite() ||
            size.minDimension <= 1f || !angle.isFinite() || !pulse.isFinite()
        ) return@Canvas
        val shake = if (state == OrbState.ERROR) sin(angle * 0.55f) * size.minDimension * 0.006f else 0f
        val center = Offset(size.width / 2f + shake, size.height / 2f)
        val maxR = size.minDimension / 2f
        val coreR = maxR * 0.29f * pulse * (1f + voice * 0.12f)
        val focal = maxR * 3.4f // distancia focal: perspectiva suave pero real
        val rad = PI.toFloat() / 180f
        val t = angle * rad

        // ---------- Halo y sombra de contacto (profundidad ambiental) ----------
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    palette.glow.copy(alpha = 0.34f * energy + 0.08f),
                    palette.glow.copy(alpha = 0.12f * energy),
                    Color.Transparent
                ),
                center = center, radius = maxR
            ),
            radius = maxR, center = center
        )
        drawOval(
            brush = Brush.radialGradient(
                listOf(Color.Black.copy(alpha = 0.42f), Color.Transparent),
                center = Offset(center.x, center.y + maxR * 0.86f),
                radius = maxR * 0.62f
            ),
            topLeft = Offset(center.x - maxR * 0.62f, center.y + maxR * 0.78f),
            size = Size(maxR * 1.24f, maxR * 0.17f)
        )

        // ---------- Ecualizador radial trasero ----------
        val bars = 72
        for (i in 0 until bars) {
            val a = (i * 360f / bars + angle * 0.3f) * rad
            val wave = 0.5f + 0.5f * sin(i * 1.7f + angle * 0.09f)
            val len = maxR * (0.04f + 0.15f * energy * wave * (0.4f + voice))
            val r1 = maxR * 0.845f
            drawLine(
                color = primary.copy(alpha = 0.16f + 0.45f * energy * wave),
                start = Offset(center.x + cos(a) * r1, center.y + sin(a) * r1),
                end = Offset(center.x + cos(a) * (r1 + len), center.y + sin(a) * (r1 + len)),
                strokeWidth = maxR * 0.014f,
                cap = StrokeCap.Round
            )
        }
        // Marcas de calibración
        for (i in 0 until 36) {
            val a = (i * 10f - angle * 0.18f) * rad
            val long = i % 9 == 0
            val r1 = maxR * 0.805f
            val r2 = r1 + maxR * (if (long) 0.04f else 0.02f)
            drawLine(
                color = secondary.copy(alpha = if (long) 0.65f else 0.28f),
                start = Offset(center.x + cos(a) * r1, center.y + sin(a) * r1),
                end = Offset(center.x + cos(a) * r2, center.y + sin(a) * r2),
                strokeWidth = maxR * 0.009f, cap = StrokeCap.Round
            )
        }

        // ---------- Geometría 3D: tres toros + partículas ----------
        // Por anillo: radio, tubo, inclinación base, velocidad de precesión,
        // fase, periodo de segmentos (grados), fracción visible, giro propio.
        val openBoost = when (state) {
            OrbState.LISTENING -> voice * 0.35f
            OrbState.SPEAKING -> voice * 0.22f
            else -> 0f
        }
        val ringR = floatArrayOf(0.68f, 0.565f, 0.455f)
        val ringTube = floatArrayOf(0.034f, 0.027f, 0.021f)
        val ringTilt = floatArrayOf(
            0.88f + 0.20f * sin(t * 0.7f) - openBoost,
            0.48f + 0.24f * sin(t * 0.53f + 1.7f) + openBoost * 0.6f,
            1.08f + 0.16f * sin(t * 0.91f + 3.4f)
        )
        // Precesión oscilante: el conjunto respira en 3D sin aplanarse de canto.
        val ringPrec = floatArrayOf(
            -0.55f + 0.5f * sin(t * 0.55f),
            0.65f + 0.55f * sin(t * 0.42f + 1.2f),
            -1.05f + 0.45f * sin(t * 0.68f + 2.6f)
        )
        val ringPhase = floatArrayOf(t * 1.0f, -t * 1.45f, t * 0.8f + 0.7f)
        val ringPeriod = floatArrayOf(150f, 118f, 205f)
        val ringDuty = floatArrayOf(0.80f, 0.74f, 0.86f)
        val steps = 108

        var sc = 0
        for (ring in 0..2) {
            val radius = maxR * ringR[ring] * (1f + voice * 0.03f)
            val tube = maxR * ringTube[ring] * (1f + energy * 0.25f)
            val tilt = ringTilt[ring]
            val prec = ringPrec[ring]
            val cosT = cos(tilt); val sinT = sin(tilt)
            val cosP = cos(prec); val sinP = sin(prec)
            // Punto anterior proyectado para trazar el segmento continuo.
            var px = 0f; var py = 0f; var pz = 0f; var pDiff = 0f; var pSpec = 0f; var pScale = 1f
            var havePrev = false
            for (s in 0..steps) {
                val u = s.toFloat() / steps * 2f * PI.toFloat()
                // Segmentación: huecos que giran con el anillo.
                val segPos = ((u / rad + ringPhase[ring] / rad) % ringPeriod[ring] + ringPeriod[ring]) % ringPeriod[ring]
                val visible = segPos < ringPeriod[ring] * ringDuty[ring]
                // Punto del círculo mayor y su normal radial, en el plano del anillo.
                var x = cos(u) * radius
                var y = sin(u) * radius
                var z = 0f
                var nx = cos(u); var ny = sin(u); var nz = 0f
                // Inclinación sobre X.
                var ty = y * cosT - z * sinT
                var tz = y * sinT + z * cosT
                y = ty; z = tz
                ty = ny * cosT - nz * sinT
                tz = ny * sinT + nz * cosT
                ny = ty; nz = tz
                // Precesión sobre Y.
                var tx = x * cosP + z * sinP
                tz = -x * sinP + z * cosP
                x = tx; z = tz
                tx = nx * cosP + nz * sinP
                tz = -nx * sinP + nz * cosP
                nx = tx; nz = tz
                // La normal del tubo que mira a cámara mezcla radial y frente:
                // da el volumen redondo del toro en vez de una cinta plana.
                var mx = nx * 0.72f
                var my = ny * 0.72f
                var mz = nz * 0.72f - 0.69f
                val ml = sqrt(mx * mx + my * my + mz * mz)
                mx /= ml; my /= ml; mz /= ml
                val diff = max(0f, mx * LIGHT_X + my * LIGHT_Y + mz * LIGHT_Z)
                // Especular: reflejo de la luz hacia el espectador (0,0,-1).
                val hx = LIGHT_X; val hy = LIGHT_Y; val hz = LIGHT_Z - 1f
                val hl = sqrt(hx * hx + hy * hy + hz * hz)
                val spec = max(0f, (mx * hx + my * hy + mz * hz) / hl).pow(42f)
                val scale = focal / (focal + z).coerceAtLeast(focal * 0.35f)
                val sx = center.x + x * scale
                val sy = center.y + y * scale
                if (havePrev && visible && sc < buffers.seg.size / 9 &&
                    sx.isFinite() && sy.isFinite() && px.isFinite() && py.isFinite()
                ) {
                    val o = sc * 9
                    buffers.seg[o] = px; buffers.seg[o + 1] = py
                    buffers.seg[o + 2] = sx; buffers.seg[o + 3] = sy
                    buffers.seg[o + 4] = (pz + z) * 0.5f
                    buffers.seg[o + 5] = tube * 2f * (pScale + scale) * 0.5f
                    buffers.seg[o + 6] = (pDiff + diff) * 0.5f
                    buffers.seg[o + 7] = (pSpec + spec) * 0.5f
                    buffers.seg[o + 8] = ring.toFloat()
                    sc++
                }
                px = sx; py = sy; pz = z; pDiff = diff; pSpec = spec; pScale = scale
                havePrev = visible
            }
        }
        buffers.segCount = sc

        // Partículas en órbitas inclinadas con profundidad.
        var pc = 0
        for (i in 0 until 34) {
            val orbit = maxR * (0.50f + (i % 6) * 0.062f)
            val speedP = 0.5f + (i % 4) * 0.21f
            val u = t * speedP + i * 2.39996f // ángulo áureo: reparto uniforme
            val incl = 0.55f + (i % 5) * 0.24f
            var x = cos(u) * orbit
            var y = sin(u) * orbit * cos(incl)
            var z = sin(u) * orbit * sin(incl)
            val prec = t * 0.32f + i * 0.37f
            val tx = x * cos(prec) + z * sin(prec)
            z = -x * sin(prec) + z * cos(prec)
            x = tx
            val scale = focal / (focal + z).coerceAtLeast(focal * 0.35f)
            val depth = (1f - (z / maxR + 1f) * 0.5f).coerceIn(0f, 1f) // 1 = frente
            val twinkle = 0.45f + 0.55f * (0.5f + 0.5f * sin(angle * 0.11f + i * 2.1f))
            if (pc >= buffers.part.size / 5) break
            val o = pc * 5
            buffers.part[o] = center.x + x * scale
            buffers.part[o + 1] = center.y + y * scale
            buffers.part[o + 2] = z
            buffers.part[o + 3] = maxR * (0.005f + (i % 3) * 0.0035f) * scale * (0.55f + depth * 0.8f)
            buffers.part[o + 4] = twinkle * (0.18f + depth * 0.75f) * (0.4f + energy * 0.6f)
            pc++
        }
        buffers.partCount = pc

        fun drawSegments(front: Boolean) {
            for (i in 0 until buffers.segCount) {
                val o = i * 9
                val z = buffers.seg[o + 4]
                if ((z < 0f) != front) continue
                val diff = buffers.seg[o + 6]
                val spec = buffers.seg[o + 7]
                val ring = buffers.seg[o + 8].toInt()
                val base = if (ring == 1) secondary else primary
                // Sombreado: sombra profunda -> color -> luz -> destello blanco.
                var col = lerp(deep, base, 0.22f + diff * 0.78f)
                col = lerp(col, secondary, diff * diff * 0.45f)
                col = lerp(col, Color.White, spec * 0.65f)
                val depthFade = if (front) 1f else 0.62f
                val start = Offset(buffers.seg[o], buffers.seg[o + 1])
                val end = Offset(buffers.seg[o + 2], buffers.seg[o + 3])
                val width = buffers.seg[o + 5]
                if (front) {
                    // Bloom del tubo: halo ancho y tenue bajo el trazo sólido.
                    drawLine(
                        color = palette.glow.copy(alpha = 0.16f * energy + spec * 0.12f),
                        start = start, end = end,
                        strokeWidth = width * 2.6f, cap = StrokeCap.Round
                    )
                }
                drawLine(
                    color = col.copy(alpha = (0.55f + diff * 0.45f) * depthFade),
                    start = start, end = end,
                    strokeWidth = width, cap = StrokeCap.Round
                )
                if (spec > 0.35f) {
                    // Filo especular: línea fina de luz sobre el lomo del tubo.
                    drawLine(
                        color = Color.White.copy(alpha = spec * 0.75f * depthFade),
                        start = start, end = end,
                        strokeWidth = width * 0.32f, cap = StrokeCap.Round
                    )
                }
            }
        }
        fun drawParticles(front: Boolean) {
            for (i in 0 until buffers.partCount) {
                val o = i * 5
                if ((buffers.part[o + 2] < 0f) != front) continue
                val c = Offset(buffers.part[o], buffers.part[o + 1])
                val r = buffers.part[o + 3]
                drawCircle(
                    color = palette.glow.copy(alpha = buffers.part[o + 4] * 0.35f),
                    radius = r * 2.6f, center = c
                )
                drawCircle(
                    color = lerp(secondary, Color.White, 0.55f)
                        .copy(alpha = buffers.part[o + 4].coerceIn(0f, 1f)),
                    radius = r, center = c
                )
            }
        }

        // ---------- Pintor por profundidad: atrás -> esfera -> frente ----------
        drawParticles(front = false)
        drawSegments(front = false)

        // Bloom multicapa del núcleo.
        for (layer in 3 downTo 1) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(
                        palette.glow.copy(alpha = (0.20f * energy + 0.05f) / layer),
                        Color.Transparent
                    ),
                    center = center, radius = coreR * (1f + layer * 0.85f)
                ),
                radius = coreR * (1f + layer * 0.85f), center = center
            )
        }
        // Esfera: terminador suave, luz arriba-izquierda, borde inferior en sombra.
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    Color.White,
                    lerp(secondary, Color.White, 0.35f),
                    primary,
                    lerp(primary, deep, 0.55f),
                    deep
                ),
                center = Offset(center.x - coreR * 0.38f, center.y - coreR * 0.42f),
                radius = coreR * 1.72f
            ),
            radius = coreR, center = center
        )
        // Luz de borde (rim) en el lado opuesto a la luz principal.
        drawArc(
            color = secondary.copy(alpha = 0.55f + energy * 0.3f),
            startAngle = 18f, sweepAngle = 118f, useCenter = false,
            topLeft = Offset(center.x - coreR, center.y - coreR),
            size = Size(coreR * 2, coreR * 2),
            style = Stroke(width = maxR * 0.012f, cap = StrokeCap.Round)
        )
        // Filamentos de plasma curvos sobre la esfera.
        for (i in 0 until 7) {
            val a = t * 1.7f + i * 0.8976f
            val bend = 0.5f + 0.35f * sin(t * 2.2f + i * 1.3f)
            val ex = center.x + cos(a) * coreR * 0.92f
            val ey = center.y + sin(a) * coreR * 0.92f
            val cxp = center.x + cos(a + bend) * coreR * 0.52f
            val cyp = center.y + sin(a + bend) * coreR * 0.52f
            plasmaPath.reset()
            plasmaPath.moveTo(center.x, center.y)
            plasmaPath.quadraticBezierTo(cxp, cyp, ex, ey)
            drawPath(
                path = plasmaPath,
                color = Color.White.copy(alpha = 0.20f + energy * 0.28f),
                style = Stroke(width = maxR * 0.007f, cap = StrokeCap.Round)
            )
        }
        // Destello especular principal y corazón blanco.
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.95f), Color.Transparent),
                center = Offset(center.x - coreR * 0.36f, center.y - coreR * 0.42f),
                radius = coreR * 0.55f
            ),
            radius = coreR * 0.55f,
            center = Offset(center.x - coreR * 0.36f, center.y - coreR * 0.42f)
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.92f),
            radius = coreR * 0.17f * (1f + voice * 0.55f),
            center = center
        )

        drawSegments(front = true)
        drawParticles(front = true)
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
