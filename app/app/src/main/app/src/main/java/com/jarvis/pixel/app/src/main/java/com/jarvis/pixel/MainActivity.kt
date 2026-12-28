package com.jarvis.pixel

import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            JarvisHomeScreen()
        }
    }
}

@Composable
fun JarvisHomeScreen() {
    val context = LocalContext.current
    val audioManager = remember {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    var mediaVol by remember { mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()) }
    val maxMedia = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat() }

    var ringVol by remember { mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_RING).toFloat()) }
    val maxRing = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_RING).toFloat() }

    var alarmVol by remember { mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_ALARM).toFloat()) }
    val maxAlarm = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM).toFloat() }

    var statusText by remember { mutableStateOf("SISTEMA EN LÍNEA // PIXEL 7 PRO") }

    val cyan = Color(0xFF00E5FF)
    val darkBg = Color(0xFF040914)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(darkBg, Color(0xFF071626), darkBg)))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "J.A.R.V.I.S.",
            color = cyan,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 6.sp,
            fontFamily = FontFamily.Monospace
        )

        Text(
            text = statusText,
            color = cyan.copy(alpha = 0.7f),
            fontSize = 11.sp,
            letterSpacing = 2.sp,
            fontFamily = FontFamily.Monospace
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Núcleo animado tipo JARVIS
        JarvisArcCore(modifier = Modifier.size(220.dp), primaryColor = cyan)

        Spacer(modifier = Modifier.height(28.dp))

        // Panel de control de audio
        Surface(
            color = Color(0xFF0A1D2F).copy(alpha = 0.85f),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "CONTROL DE AUDIO",
                    color = cyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    fontFamily = FontFamily.Monospace
                )

                Spacer(modifier = Modifier.height(14.dp))

                VolumeSliderRow(
                    label = "MULTIMEDIA",
                    value = mediaVol,
                    max = maxMedia,
                    color = cyan,
                    onChange = { newVal ->
                        mediaVol = newVal
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVal.toInt(), 0)
                        statusText = "MULTIMEDIA: ${(newVal / maxMedia * 100).toInt()}%"
                    }
                )

                VolumeSliderRow(
                    label = "TIMBRE",
                    value = ringVol,
                    max = maxRing,
                    color = cyan,
                    onChange = { newVal ->
                        ringVol = newVal
                        audioManager.setStreamVolume(AudioManager.STREAM_RING, newVal.toInt(), 0)
                        statusText = "TIMBRE: ${(newVal / maxRing * 100).toInt()}%"
                    }
                )

                VolumeSliderRow(
                    label = "ALARMAS",
                    value = alarmVol,
                    max = maxAlarm,
                    color = cyan,
                    onChange = { newVal ->
                        alarmVol = newVal
                        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, newVal.toInt(), 0)
                        statusText = "ALARMAS: ${(newVal / maxAlarm * 100).toInt()}%"
                    }
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                            mediaVol = 0f
                            statusText = "AUDIO MULTIMEDIA SILENCIADO"
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10324A)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("SILENCIAR", color = cyan, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }

                    Button(
                        onClick = {
                            val half = (maxMedia * 0.5f).toInt()
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, half, 0)
                            mediaVol = half.toFloat()
                            statusText = "MULTIMEDIA AL 50%"
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10324A)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("50%", color = cyan, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

@Composable
fun VolumeSliderRow(
    label: String,
    value: Float,
    max: Float,
    color: Color,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            Text(
                text = "${(value / max * 100).toInt()}%",
                color = color,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = 0f..max,
            colors = SliderDefaults.colors(
                thumbColor = color,
                activeTrackColor = color,
                inactiveTrackColor = color.copy(alpha = 0.2f)
            )
        )
    }
}

@Composable
fun JarvisArcCore(modifier: Modifier = Modifier, primaryColor: Color) {
    val infiniteTransition = rememberInfiniteTransition(label = "jarvis")

    val rotationOuter by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing)),
        label = "outer"
    )

    val rotationInner by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(6000, easing = LinearEasing)),
        label = "inner"
    )

    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2, size.height / 2)
        val radius = size.minDimension / 2

        // Anillo exterior segmentado
        drawArc(
            color = primaryColor.copy(alpha = 0.85f),
            startAngle = rotationOuter,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2, radius * 2),
            style = Stroke(width = 6f, cap = StrokeCap.Round)
        )
        drawArc(
            color = primaryColor.copy(alpha = 0.5f),
            startAngle = rotationOuter + 180f,
            sweepAngle = 120f,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2, radius * 2),
            style = Stroke(width = 4f, cap = StrokeCap.Round)
        )

        // Anillo medio girando al revés
        val midR = radius * 0.75f
        drawArc(
            color = primaryColor.copy(alpha = 0.9f),
            startAngle = rotationInner,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(center.x - midR, center.y - midR),
            size = Size(midR * 2, midR * 2),
            style = Stroke(width = 8f, cap = StrokeCap.Round)
        )
        drawArc(
            color = primaryColor.copy(alpha = 0.45f),
            startAngle = rotationInner + 140f,
            sweepAngle = 150f,
            useCenter = false,
            topLeft = Offset(center.x - midR, center.y - midR),
            size = Size(midR * 2, midR * 2),
            style = Stroke(width = 5f, cap = StrokeCap.Round)
        )

        // Núcleo central pulsante
        drawCircle(
            color = primaryColor.copy(alpha = 0.25f),
            radius = radius * 0.48f * pulse,
            center = center
        )
        drawCircle(
            color = primaryColor,
            radius = radius * 0.24f * pulse,
            center = center
        )
    }
}
