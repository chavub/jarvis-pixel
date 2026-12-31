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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar

internal data class UiTurn(val role: String, val text: String)

@Composable
internal fun HomeScreen(
    palette: JarvisPalette,
    assistantName: String,
    ownerName: String,
    pcConnected: Boolean,
    usePcFirst: Boolean,
    orbState: OrbState,
    voiceLevel: Float,
    status: String,
    partial: String,
    turns: List<Any>,
    input: String,
    onInput: (String) -> Unit,
    onOrbTap: () -> Unit,
    onSend: () -> Unit,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onSettings: () -> Unit,
    onSuggestion: (String) -> Unit,
    onStop: () -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(turns.size) {
        if (turns.isNotEmpty()) listState.animateScrollToItem(turns.size - 1)
    }
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greet = when (hour) {
        in 5..11 -> "Buenos días"
        in 12..19 -> "Buenas tardes"
        else -> "Buenas noches"
    }
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    assistantName,
                    color = palette.onSurface,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 3.sp
                )
                Text(
                    "$greet, $ownerName · solo para ti",
                    color = palette.muted, fontSize = 13.sp
                )
            }
            EngineChip(palette, pcConnected, usePcFirst)
            Spacer(Modifier.width(6.dp))
            IconButton(onClick = onSettings) {
                Icon(Icons.Filled.Settings, "Ajustes", tint = palette.secondary)
            }
        }
        Box(
            modifier = Modifier.fillMaxWidth().height(238.dp),
            contentAlignment = Alignment.Center
        ) {
            JarvisOrb(
                palette, orbState, voiceLevel,
                modifier = Modifier.size(232.dp).clip(CircleShape).clickable { onOrbTap() }
            )
        }
        Text(
            text = if (partial.isNotBlank()) "“$partial”" else status,
            color = if (partial.isNotBlank()) palette.secondary else palette.muted,
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        if (orbState == OrbState.SPEAKING) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                OutlinedButton(onClick = onStop) {
                    Icon(Icons.Filled.Stop, null, tint = palette.primary)
                    Spacer(Modifier.width(6.dp))
                    Text("Interrumpir", color = palette.primary)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("¿Qué puedes hacer?", "Clima de hoy", "Llévame a mi trabajo")
                .forEach { suggestion ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(palette.surfaceVariant)
                            .border(1.dp, palette.primary.copy(alpha = 0.35f), RoundedCornerShape(50))
                            .clickable { onSuggestion(suggestion) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(suggestion, color = palette.onSurface, fontSize = 12.sp)
                    }
                }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(turns) { item ->
                val turn = item as? ChatTurnView ?: return@items
                ChatBubble(palette, turn.role, turn.text, assistantName, ownerName)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(palette.surface)
                .border(1.dp, palette.primary.copy(alpha = 0.30f), RoundedCornerShape(28.dp))
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            IconButton(onClick = onGallery) {
                Icon(Icons.Filled.Add, "Subir captura", tint = palette.secondary)
            }
            IconButton(onClick = onCamera) {
                Icon(Icons.Filled.CameraAlt, "Cámara", tint = palette.secondary)
            }
            OutlinedTextField(
                value = input,
                onValueChange = onInput,
                placeholder = { Text("Habla o escribe…", color = palette.muted) },
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = palette.onSurface,
                    unfocusedTextColor = palette.onSurface,
                    cursorColor = palette.primary
                ),
                maxLines = 3
            )
            IconButton(onClick = onOrbTap) {
                Icon(
                    Icons.Filled.Mic, "Hablar",
                    tint = if (orbState == OrbState.LISTENING) palette.primary
                    else palette.secondary
                )
            }
            Box(
                modifier = Modifier.size(44.dp).clip(CircleShape)
                    .background(palette.primary).clickable { onSend() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Send, "Enviar", tint = Color.Black)
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}

// Vista mínima para desacoplar la pantalla del modelo interno.
internal interface ChatTurnView {
    val role: String
    val text: String
}

@Composable
private fun EngineChip(palette: JarvisPalette, pcConnected: Boolean, usePcFirst: Boolean) {
    val (label, color) = when {
        pcConnected -> "● PC · Ubuntu/Ollama" to Color(0xFF4ADE80)
        usePcFirst -> "● Solo teléfono" to palette.secondary
        else -> "● Nube" to palette.secondary
    }
    Box(
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(palette.surfaceVariant)
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ChatBubble(
    palette: JarvisPalette,
    role: String,
    text: String,
    assistantName: String,
    ownerName: String
) {
    val isUser = role == "user"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .clip(
                    RoundedCornerShape(
                        topStart = 20.dp, topEnd = 20.dp,
                        bottomStart = if (isUser) 20.dp else 6.dp,
                        bottomEnd = if (isUser) 6.dp else 20.dp
                    )
                )
                .background(
                    if (isUser) palette.primary.copy(alpha = 0.92f) else palette.surface
                )
                .border(
                    1.dp,
                    if (isUser) Color.Transparent else palette.primary.copy(alpha = 0.22f),
                    RoundedCornerShape(20.dp)
                )
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                if (isUser) ownerName else assistantName,
                color = if (isUser) Color.Black.copy(alpha = 0.65f) else palette.secondary,
                fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text,
                color = if (isUser) Color.Black else palette.onSurface,
                fontSize = 15.sp, lineHeight = 21.sp
            )
        }
    }
}

@Composable
internal fun OnboardingScreen(
    palette: JarvisPalette,
    ownerName: String,
    assistantName: String,
    apiKey: String,
    onPalette: (String) -> Unit,
    onOwner: (String) -> Unit,
    onAssistant: (String) -> Unit,
    onApiKey: (String) -> Unit,
    onPersonality: (Float, Float, Float) -> Unit,
    onPermissions: () -> Unit,
    onFinish: () -> Unit
) {
    var step by remember { mutableIntStateOf(0) }
    var sarcasm by remember { mutableStateOf(55f) }
    var mischief by remember { mutableStateOf(60f) }
    var roughness by remember { mutableStateOf(25f) }
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(18.dp))
        JarvisOrb(palette, OrbState.IDLE, 0f, modifier = Modifier.size(190.dp))
        Text(
            "JARVIS UNO",
            color = palette.onSurface, fontSize = 30.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 4.sp
        )
        Text(
            "Un asistente hecho solo para ti.\nNadie más. Nada genérico.",
            color = palette.muted, textAlign = TextAlign.Center, fontSize = 15.sp
        )
        Spacer(Modifier.height(24.dp))
        when (step) {
            0 -> {
                SectionTitle(palette, "¿Cómo nos llamamos?")
                JarvisField(palette, "Tu nombre", ownerName, onOwner)
                Spacer(Modifier.height(12.dp))
                JarvisField(palette, "Nombre de tu asistente", assistantName, onAssistant)
                Spacer(Modifier.height(16.dp))
                SectionTitle(palette, "Elige tu color")
                PalettePicker(palette, onPalette)
            }
            1 -> {
                SectionTitle(palette, "Su carácter, a tu gusto")
                PersonalitySlider(palette, "Sarcasmo", sarcasm) { sarcasm = it }
                PersonalitySlider(palette, "Picardía", mischief) { mischief = it }
                PersonalitySlider(palette, "Grosería leve", roughness) { roughness = it }
                Text(
                    "Ingenio seco, amable y con filo. Nunca a tu costa " +
                        "cuando estés frustrado o con prisa.",
                    color = palette.muted, fontSize = 13.sp, textAlign = TextAlign.Center
                )
            }
            else -> {
                SectionTitle(palette, "Su cerebro")
                Text(
                    "Pega tu clave de Gemini (solo la clave) o déjalo para después " +
                        "y usa tu PC Ubuntu con Ollama por hotspot. La clave se guarda " +
                        "solo en tu Pixel y nunca se muestra.",
                    color = palette.muted, fontSize = 13.sp, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(12.dp))
                JarvisField(
                    palette, "Clave de Gemini (opcional)", apiKey, onApiKey,
                    password = true
                )
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = onPermissions) {
                    Text("Dar permisos básicos", color = palette.primary)
                }
                Text(
                    "Micrófono, cámara, ubicación y contactos. " +
                        "El resto se activa solo si tú quieres, en el engrane.",
                    color = palette.muted, fontSize = 12.sp, textAlign = TextAlign.Center
                )
            }
        }
        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (step > 0) {
                OutlinedButton(onClick = { step-- }) {
                    Text("Atrás", color = palette.primary)
                }
            }
            Button(
                onClick = {
                    if (step < 2) step++ else {
                        onPersonality(sarcasm, mischief, roughness)
                        onFinish()
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primary, contentColor = Color.Black
                ),
                shape = RoundedCornerShape(50)
            ) {
                Text(
                    if (step < 2) "Siguiente" else "Despertar a $assistantName",
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "Paso ${step + 1} de 3 · Todo se puede cambiar después en el engrane",
            color = palette.muted, fontSize = 12.sp
        )
    }
}

@Composable
internal fun SectionTitle(palette: JarvisPalette, text: String) {
    Text(
        text, color = palette.secondary, fontSize = 15.sp,
        fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
    )
}

@Composable
internal fun JarvisField(
    palette: JarvisPalette,
    label: String,
    value: String,
    onValue: (String) -> Unit,
    password: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(label, color = palette.muted) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation()
        else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (password) KeyboardType.Password else KeyboardType.Text
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = palette.primary,
            unfocusedBorderColor = palette.primary.copy(alpha = 0.35f),
            focusedTextColor = palette.onSurface,
            unfocusedTextColor = palette.onSurface,
            cursorColor = palette.primary,
            focusedContainerColor = palette.surface,
            unfocusedContainerColor = palette.surface
        ),
        shape = RoundedCornerShape(16.dp)
    )
}

@Composable
internal fun PalettePicker(palette: JarvisPalette, onPalette: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        JarvisPalettes.all.forEach { option ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier.size(52.dp).clip(CircleShape)
                        .background(option.primary)
                        .border(
                            if (option.id == palette.id) 3.dp else 1.dp,
                            if (option.id == palette.id) Color.White
                            else option.primary.copy(alpha = 0.4f),
                            CircleShape
                        )
                        .clickable { onPalette(option.id) }
                )
                Spacer(Modifier.height(5.dp))
                Text(option.name, color = palette.muted, fontSize = 10.sp)
            }
        }
    }
}

@Composable
internal fun PersonalitySlider(
    palette: JarvisPalette,
    label: String,
    value: Float,
    onValue: (Float) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = palette.onSurface, modifier = Modifier.width(118.dp))
        Slider(
            value = value,
            onValueChange = onValue,
            valueRange = 0f..100f,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = palette.primary,
                activeTrackColor = palette.primary,
                inactiveTrackColor = palette.surfaceVariant
            )
        )
        Text(
            value.toInt().toString(), color = palette.secondary,
            modifier = Modifier.width(34.dp), textAlign = TextAlign.End
        )
    }
}

@Composable
internal fun JarvisSwitch(
    palette: JarvisPalette,
    label: String,
    description: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, color = palette.onSurface, fontSize = 15.sp)
            if (description.isNotBlank()) {
                Text(description, color = palette.muted, fontSize = 12.sp)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onChecked,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = palette.primary,
                uncheckedTrackColor = palette.surfaceVariant
            )
        )
    }
}
