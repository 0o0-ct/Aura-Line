package com.auraline.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auraline.app.domain.AuraLineViewModel
import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.ReverbPresets
import com.auraline.core.ui.components.AuraChip
import com.auraline.core.ui.components.AuraChipState
import com.auraline.core.ui.components.AuraDepth
import com.auraline.core.ui.components.AuraSlider
import com.auraline.core.ui.components.AuraSurface
import com.auraline.core.ui.components.AuraSwitch
import com.auraline.core.ui.components.hapticFeedback
import com.auraline.core.ui.theme.AuraTheme

/**
 * Destino "Sonido": controles de imagen estéreo y salida.
 */
@Composable
fun SonidoScreen(viewModel: AuraLineViewModel) {
    val state by viewModel.state.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = LocalHeaderHeight.current + 12.dp, bottom = LocalBottomBarHeight.current + 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Imagen Estéreo y Salida
        StereoVolumeCard(
            state = state,
            onBalanceChanged = { viewModel.setBalance(it) },
            onExpansionChanged = { viewModel.setExpansion(it) },
            onToggleMono = { viewModel.setMono(it) },
            onVolumeChanged = { viewModel.setVolume(it) }
        )
    }
}

@Composable
private fun MasterEffectsChainCard(
    state: EqualizerState,
    onToggleMaster: (Boolean) -> Unit
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()

    AuraSurface(
        depth = AuraDepth.Raised,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "CADENA DE PROCESADO Y EFECTOS",
                        color = colors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Puerta → Compresor/Limitador → Reverb → Estéreo",
                        color = colors.textSecondary,
                        fontSize = 12.sp
                    )
                }
                AuraSwitch(
                    checked = state.effectsEnabled,
                    onCheckedChange = {
                        haptic()
                        onToggleMaster(it)
                    }
                )
            }

            // Tira de módulos con estado visual
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.neumorphicCavity)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ChainStepItem("Puerta", state.modules.gate && state.effectsEnabled)
                Icon(imageVector = Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(14.dp))
                ChainStepItem("Compresor", state.modules.compressor && state.effectsEnabled)
                Icon(imageVector = Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(14.dp))
                ChainStepItem("Reverb", state.modules.reverb && state.effectsEnabled)
                Icon(imageVector = Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(14.dp))
                ChainStepItem("Estéreo", state.effectsEnabled)
            }
        }
    }
}

@Composable
private fun MotorActivationCard(onToggleMotor: (Boolean) -> Unit) {
    val colors = AuraTheme.colors

    AuraSurface(
        depth = AuraDepth.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Motor de audio apagado", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("Enciéndelo para aplicar estos ajustes a la reproducción.", color = colors.textSecondary, fontSize = 12.sp)
            }
            AuraSwitch(checked = false, onCheckedChange = onToggleMotor)
        }
    }
}

@Composable
private fun ChainStepItem(label: String, active: Boolean) {
    val colors = AuraTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(if (active) colors.accent else colors.textSecondary.copy(alpha = 0.4f), CircleShape)
        )
        Text(
            text = label,
            color = if (active) colors.textPrimary else colors.textSecondary,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun GateModuleCard(
    state: EqualizerState,
    onToggleGate: (Boolean) -> Unit,
    onThresholdChanged: (Float) -> Unit
) {
    val colors = AuraTheme.colors
    var expanded by remember { mutableStateOf(false) }

    AuraSurface(
        depth = AuraDepth.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(imageVector = Icons.Rounded.Hearing, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                    Column {
                        Text(text = "Puerta de Ruido (Gate)", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(text = "Atenúa siseos y ruido en silencios", color = colors.textSecondary, fontSize = 12.sp)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AuraSwitch(checked = state.modules.gate, onCheckedChange = onToggleGate)
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Expandir",
                        tint = colors.textSecondary,
                        modifier = Modifier
                            .clickable { expanded = !expanded }
                            .padding(4.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(text = "Umbral de Puerta", color = colors.textSecondary, fontSize = 12.sp)
                        Text(text = "%.1f dB".format(state.gate.thresholdDb), color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    AuraSlider(
                        value = state.gate.thresholdDb,
                        valueRange = -90f..-20f,
                        onValueChange = onThresholdChanged,
                        label = "Gate Threshold"
                    )
                }
            }
        }
    }
}

@Composable
private fun CompressorLimiterModuleCard(
    state: EqualizerState,
    onToggleCompressor: (Boolean) -> Unit,
    onThresholdChanged: (Float) -> Unit
) {
    val colors = AuraTheme.colors
    var expanded by remember { mutableStateOf(false) }

    AuraSurface(
        depth = AuraDepth.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(imageVector = Icons.Rounded.Compress, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                    Column {
                        Text(text = "Compresor y Limitador", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(text = "Controla la dinámica y evita el clipping", color = colors.textSecondary, fontSize = 12.sp)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AuraSwitch(checked = state.modules.compressor, onCheckedChange = onToggleCompressor)
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Expandir",
                        tint = colors.textSecondary,
                        modifier = Modifier
                            .clickable { expanded = !expanded }
                            .padding(4.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(text = "Umbral de Compresión", color = colors.textSecondary, fontSize = 12.sp)
                        Text(text = "%.1f dB".format(state.compressor.threshold), color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    AuraSlider(
                        value = state.compressor.threshold,
                        valueRange = -40f..0f,
                        onValueChange = onThresholdChanged,
                        label = "Compressor Threshold"
                    )
                }
            }
        }
    }
}

@Composable
private fun ReverbModuleCard(
    state: EqualizerState,
    onToggleReverb: (Boolean) -> Unit,
    onPresetSelected: (String) -> Unit
) {
    val colors = AuraTheme.colors
    val selectedPreset = ReverbPresets.firstOrNull { it.params == state.reverb }?.name

    AuraSurface(
        depth = AuraDepth.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(imageVector = Icons.Rounded.SurroundSound, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                    Column {
                        Text(text = "Reverberación", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(text = "Acústica ambiental y espacio virtual", color = colors.textSecondary, fontSize = 12.sp)
                    }
                }
                AuraSwitch(checked = state.modules.reverb, onCheckedChange = onToggleReverb)
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ReverbPresets.forEach { preset ->
                    AuraChip(
                        label = preset.name,
                        state = if (preset.name == selectedPreset) AuraChipState.Selected else AuraChipState.Default,
                        onClick = { onPresetSelected(preset.name) }
                    )
                }
            }
        }
    }
}

@Composable
private fun StereoVolumeCard(
    state: EqualizerState,
    onBalanceChanged: (Float) -> Unit,
    onExpansionChanged: (Float) -> Unit,
    onToggleMono: (Boolean) -> Unit,
    onVolumeChanged: (Float) -> Unit
) {
    val colors = AuraTheme.colors

    AuraSurface(
        depth = AuraDepth.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(imageVector = Icons.Rounded.VolumeUp, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                Text(text = "IMAGEN ESTÉREO Y SALIDA", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }

            // Balance L / R
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val balance = state.stereo.balance.coerceIn(-100f, 100f)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(text = "Balance L / R", color = colors.textSecondary, fontSize = 12.sp)
                    Text(
                        text = when {
                            balance < 0f -> "Izquierda ${-balance.toInt()}%"
                            balance > 0f -> "Derecha ${balance.toInt()}%"
                            else -> "Centro"
                        },
                        color = colors.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                AuraSlider(
                    value = balance,
                    valueRange = -100f..100f,
                    onValueChange = onBalanceChanged,
                    label = "Balance"
                )
            }

            // Expansión Estéreo
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(text = "Anchura Estéreo", color = colors.textSecondary, fontSize = 12.sp)
                    Text(text = "%.1f x".format(state.stereo.expansion), color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                AuraSlider(
                    value = state.stereo.expansion.coerceIn(1f, 2f),
                    valueRange = 1f..2f,
                    onValueChange = onExpansionChanged,
                    label = "Stereo Width"
                )
            }

            // Modo Mono
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Mezcla Mono", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                AuraSwitch(checked = state.stereo.mono, onCheckedChange = onToggleMono)
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(text = "Volumen multimedia", color = colors.textSecondary, fontSize = 12.sp)
                    Text(text = "%.0f%%".format(state.volume.percent), color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                AuraSlider(
                    value = state.volume.percent.coerceIn(0f, 100f),
                    valueRange = 0f..100f,
                    onValueChange = onVolumeChanged,
                    label = "Volumen multimedia"
                )
            }
        }
    }
}
