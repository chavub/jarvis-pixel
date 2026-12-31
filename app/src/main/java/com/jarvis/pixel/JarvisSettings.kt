package com.jarvis.pixel

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun SettingsScreen(
    palette: JarvisPalette,
    prefs: SharedPreferences,
    ownerName: String,
    assistantName: String,
    apiKey: String,
    ollamaUrl: String,
    ollamaModel: String,
    usePcFirst: Boolean,
    pcConnected: Boolean,
    kindness: Float, sarcasm: Float, mischief: Float, roughness: Float,
    learnEnabled: Boolean,
    onlyMyVoice: Boolean,
    continuous: Boolean,
    speakReplies: Boolean,
    britishVoice: Boolean,
    voiceRate: Float, voicePitch: Float,
    homePlace: String, workPlace: String,
    profileFacts: List<String>,
    notes: List<String>,
    onClose: () -> Unit,
    onPalette: (String) -> Unit,
    onOwner: (String) -> Unit,
    onAssistant: (String) -> Unit,
    onApiKey: (String) -> Unit,
    onOllamaUrl: (String) -> Unit,
    onOllamaModel: (String) -> Unit,
    onUsePc: (Boolean) -> Unit,
    onPersonality: (Float, Float, Float, Float) -> Unit,
    onLearn: (Boolean) -> Unit,
    onOnlyMyVoice: (Boolean) -> Unit,
    onContinuous: (Boolean) -> Unit,
    onSpeakReplies: (Boolean) -> Unit,
    onBritish: (Boolean) -> Unit,
    onVoiceRate: (Float) -> Unit,
    onVoicePitch: (Float) -> Unit,
    onHome: (String) -> Unit,
    onWork: (String) -> Unit,
    onEnroll: () -> Unit,
    onForgetFact: (String) -> Unit,
    onClearProfile: () -> Unit,
    onClearHistory: () -> Unit,
    onClearNotes: () -> Unit,
    onPermissions: () -> Unit,
    onTestPc: ((String) -> Unit) -> Unit,
    onDiscoverPc: ((String) -> Unit) -> Unit
) {
    val context = LocalContext.current
    var pcMessage by remember { mutableStateOf("") }
    var bubbleOn by remember { mutableStateOf(JarvisOverlayService.isRunning) }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Tu $assistantName",
                    color = palette.onSurface, fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Todo esto vive solo en tu Pixel, $ownerName.",
                    color = palette.muted, fontSize = 13.sp
                )
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, "Cerrar", tint = palette.secondary)
            }
        }

        SectionTitle(palette, "IDENTIDAD Y COLOR")
        JarvisField(palette, "Tu nombre", ownerName, onOwner)
        Spacer(Modifier.height(10.dp))
        JarvisField(palette, "Nombre del asistente", assistantName, onAssistant)
        Spacer(Modifier.height(14.dp))
        PalettePicker(palette, onPalette)

        SectionTitle(palette, "PERSONALIDAD")
        PersonalitySlider(palette, "Amabilidad", kindness) {
            onPersonality(it, sarcasm, mischief, roughness)
        }
        PersonalitySlider(palette, "Sarcasmo", sarcasm) {
            onPersonality(kindness, it, mischief, roughness)
        }
        PersonalitySlider(palette, "Picardía", mischief) {
            onPersonality(kindness, sarcasm, it, roughness)
        }
        PersonalitySlider(palette, "Grosería leve", roughness) {
            onPersonality(kindness, sarcasm, mischief, it)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "Amable" to floatArrayOf(95f, 20f, 25f, 0f),
                "Con filo" to floatArrayOf(80f, 55f, 60f, 25f),
                "Sin filtro" to floatArrayOf(65f, 85f, 90f, 55f)
            ).forEach { (label, values) ->
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(palette.surfaceVariant)
                        .border(1.dp, palette.primary.copy(alpha = 0.4f), RoundedCornerShape(50))
                        .clickable {
                            onPersonality(values[0], values[1], values[2], values[3])
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(label, color = palette.onSurface, fontSize = 13.sp)
                }
            }
        }

        SectionTitle(palette, "VOZ")
        JarvisSwitch(
            palette, "Responder hablando",
            "Voz natural de México, frase por frase", speakReplies, onSpeakReplies
        )
        JarvisSwitch(
            palette, "Conversación continua",
            "Tras responder, vuelve a escucharte", continuous, onContinuous
        )
        JarvisSwitch(
            palette, "Voz británica",
            "Solo si la extrañas; la de México es la tuya", britishVoice, onBritish
        )
        PersonalitySlider(palette, "Velocidad", voiceRate * 100f) {
            onVoiceRate((it / 100f).coerceIn(0.6f, 1.5f))
        }
        PersonalitySlider(palette, "Tono", voicePitch * 100f) {
            onVoicePitch((it / 100f).coerceIn(0.7f, 1.4f))
        }

        SectionTitle(palette, "SOLO TU VOZ")
        JarvisSwitch(
            palette, "Solo mi voz",
            "El orbe verifica tu huella antes de obedecer. Filtro práctico, " +
                "no seguridad bancaria.", onlyMyVoice, onOnlyMyVoice
        )
        Button(
            onClick = onEnroll,
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.primary, contentColor = Color.Black
            ),
            shape = RoundedCornerShape(50),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Registrar mi voz (3 muestras)", fontWeight = FontWeight.Bold)
        }
        Text(
            "Se guarda una huella matemática en tu Pixel, no tus grabaciones.",
            color = palette.muted, fontSize = 12.sp
        )

        SectionTitle(palette, "APRENDIZAJE Y MEMORIA")
        JarvisSwitch(
            palette, "Aprender de mí",
            "Guarda gustos, rutinas y preferencias, visibles aquí",
            learnEnabled, onLearn
        )
        if (profileFacts.isEmpty()) {
            Text(
                "Aún no ha aprendido nada de ti. Dile «acuérdate de que…».",
                color = palette.muted, fontSize = 13.sp
            )
        } else {
            profileFacts.forEach { fact ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surface)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        fact, color = palette.onSurface, fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onForgetFact(fact) }) {
                        Icon(Icons.Filled.Close, "Olvidar", tint = palette.primary)
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            OutlinedButton(onClick = onClearProfile) {
                Text("Borrar todo lo aprendido", color = palette.primary)
            }
        }

        SectionTitle(palette, "CEREBRO")
        JarvisField(
            palette, "Clave de Gemini (oculta)", apiKey, onApiKey, password = true
        )
        Text(
            "Pega solo la clave. Si tu clave anterior se vio en una captura, " +
                "genera una nueva en AI Studio y borra la vieja.",
            color = palette.muted, fontSize = 12.sp
        )
        Spacer(Modifier.height(12.dp))
        JarvisSwitch(
            palette, "Usar mi PC primero",
            if (pcConnected) "Conectada ahora: Ubuntu/Ollama por hotspot"
            else "Sin conexión ahora: cae a Gemini solo",
            usePcFirst, onUsePc
        )
        JarvisField(palette, "Dirección de tu PC (puente)", ollamaUrl, onOllamaUrl)
        Spacer(Modifier.height(10.dp))
        JarvisField(palette, "Modelo Ollama", ollamaModel, onOllamaModel)
        Text(
            "Recomendado para tu PC: qwen2.5:1.5b. Los grandes la congelan.",
            color = palette.muted, fontSize = 12.sp
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { onDiscoverPc { pcMessage = it } },
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primary, contentColor = Color.Black
                ),
                shape = RoundedCornerShape(50),
                modifier = Modifier.weight(1f)
            ) { Text("Buscar mi PC", fontWeight = FontWeight.Bold) }
            OutlinedButton(
                onClick = { onTestPc { pcMessage = it } },
                shape = RoundedCornerShape(50),
                modifier = Modifier.weight(1f)
            ) { Text("Probar conexión", color = palette.primary) }
        }
        if (pcMessage.isNotBlank()) {
            Text(pcMessage, color = palette.secondary, fontSize = 13.sp)
        }

        SectionTitle(palette, "TUS LUGARES")
        JarvisField(palette, "Mi casa (dirección o nombre en Maps)", homePlace, onHome)
        Spacer(Modifier.height(10.dp))
        JarvisField(palette, "Mi trabajo (dirección o nombre en Maps)", workPlace, onWork)

        SectionTitle(palette, "BURBUJA FLOTANTE")
        JarvisSwitch(
            palette, "Burbuja sobre otras apps",
            "Un toque y hablas sin abrir la app. Arrastrar mueve, " +
                "mantener presionado oculta.",
            bubbleOn
        ) { want ->
            if (want) {
                if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(context)) {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } else {
                    val intent = Intent(context, JarvisOverlayService::class.java)
                    if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
                    else context.startService(intent)
                    bubbleOn = true
                }
            } else {
                context.startService(
                    Intent(context, JarvisOverlayService::class.java)
                        .setAction(JarvisOverlayService.ACTION_STOP)
                )
                bubbleOn = false
            }
        }

        SectionTitle(palette, "PERMISOS")
        OutlinedButton(onClick = onPermissions, modifier = Modifier.fillMaxWidth()) {
            Text("Micrófono, cámara, ubicación y contactos", color = palette.primary)
        }
        Spacer(Modifier.height(8.dp))
        PermissionButton(palette, "Accesibilidad · leer pantalla") {
            context.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        PermissionButton(palette, "Acceso a notificaciones") {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        PermissionButton(palette, "Batería sin restricciones") {
            try {
                context.startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }

        SectionTitle(palette, "TUS DATOS")
        if (notes.isNotEmpty()) {
            Text(
                "Notas guardadas: ${notes.size}",
                color = palette.muted, fontSize = 13.sp
            )
            OutlinedButton(onClick = onClearNotes) {
                Text("Borrar notas", color = palette.primary)
            }
        }
        OutlinedButton(onClick = onClearHistory) {
            Text("Borrar historial de conversación", color = palette.primary)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "JARVIS Uno v4.0 · Hecho solo para $ownerName · " +
                "Historial, memoria y huella viven en tu Pixel.",
            color = palette.muted, fontSize = 12.sp
        )
        Spacer(Modifier.height(30.dp))
    }
}

@Composable
private fun PermissionButton(
    palette: JarvisPalette,
    label: String,
    onClick: () -> Unit
) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = palette.primary)
    }
    Spacer(Modifier.height(8.dp))
}
