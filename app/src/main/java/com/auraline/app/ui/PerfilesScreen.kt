package com.auraline.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import com.auraline.core.ui.components.AuraChip
import com.auraline.core.ui.components.AuraChipState
import com.auraline.core.ui.components.AuraDepth
import com.auraline.core.ui.components.AuraSurface
import com.auraline.core.ui.components.AuraSwitch
import com.auraline.core.ui.components.hapticFeedback
import com.auraline.core.ui.theme.AuraTheme

/**
 * Destino "Perfiles": gestión de preajustes de fábrica, guardar/borrar preajustes de usuario,
 * perfiles de uso según la salida de audio (altavoz, auriculares, BT) y foco de fuente grave.
 */
@Composable
fun PerfilesScreen(viewModel: AuraLineViewModel) {
    val state by viewModel.state.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val presets by viewModel.presets.collectAsState()
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()

    var newPresetName by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = LocalHeaderHeight.current + 12.dp, bottom = LocalBottomBarHeight.current + 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Preajustes según Salida (Perfiles Inteligentes)
        OutputProfilesCard(
            profilesByOutput = settings.profilesByOutput,
            onToggleProfilesByOutput = { viewModel.setProfilesByOutput(it) },
            onSelectUsageProfile = { viewModel.applyUsageProfile(it) }
        )

        // 2. Foco de Fuente Grave (Bajos profundos / sub)
        LowSourceFocusCard(
            onSelectLowFocus = { viewModel.focusLowSource(it) }
        )

        // 3. Preajustes de Usuario (Guardar / Aplicar / Borrar)
        UserPresetsCard(
            activePresetName = state.presetName,
            presets = presets,
            newPresetName = newPresetName,
            onNewPresetNameChange = { newPresetName = it },
            onSavePreset = {
                if (newPresetName.isNotBlank()) {
                    viewModel.savePreset(newPresetName.trim())
                    newPresetName = ""
                }
            },
            onApplyPreset = { viewModel.applyPreset(it) },
            onDeletePreset = { viewModel.deletePreset(it) }
        )
    }
}

@Composable
private fun OutputProfilesCard(
    profilesByOutput: Boolean,
    onToggleProfilesByOutput: (Boolean) -> Unit,
    onSelectUsageProfile: (String) -> Unit
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()

    AuraSurface(
        depth = AuraDepth.Raised,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "PERFILES SEGÚN SALIDA",
                        color = colors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Cambia el perfil automáticamente al conectar dispositivos",
                        color = colors.textSecondary,
                        fontSize = 12.sp
                    )
                }
                AuraSwitch(checked = profilesByOutput, onCheckedChange = onToggleProfilesByOutput)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AuraChip(
                    label = "Altavoces",
                    state = AuraChipState.Default,
                    onClick = {
                        haptic()
                        onSelectUsageProfile("speaker")
                    }
                )
                AuraChip(
                    label = "Auriculares",
                    state = AuraChipState.Default,
                    onClick = {
                        haptic()
                        onSelectUsageProfile("headphones")
                    }
                )
                AuraChip(
                    label = "Bluetooth / Car",
                    state = AuraChipState.Default,
                    onClick = {
                        haptic()
                        onSelectUsageProfile("bluetooth")
                    }
                )
            }
        }
    }
}

@Composable
private fun LowSourceFocusCard(
    onSelectLowFocus: (String) -> Unit
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()

    AuraSurface(
        depth = AuraDepth.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "FOCO DE FUENTE GRAVE",
                color = colors.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp
            )
            Text(
                text = "Optimiza la respuesta acústica para sub-bajos y frecuencias profundas",
                color = colors.textSecondary,
                fontSize = 12.sp
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AuraChip(
                    label = "Sub-bass 30 Hz",
                    state = AuraChipState.Default,
                    onClick = {
                        haptic()
                        onSelectLowFocus("sub30")
                    }
                )
                AuraChip(
                    label = "Punch 60 Hz",
                    state = AuraChipState.Default,
                    onClick = {
                        haptic()
                        onSelectLowFocus("punch60")
                    }
                )
                AuraChip(
                    label = "Warm 100 Hz",
                    state = AuraChipState.Default,
                    onClick = {
                        haptic()
                        onSelectLowFocus("warm100")
                    }
                )
            }
        }
    }
}

@Composable
private fun UserPresetsCard(
    activePresetName: String,
    presets: List<String>,
    newPresetName: String,
    onNewPresetNameChange: (String) -> Unit,
    onSavePreset: () -> Unit,
    onApplyPreset: (String) -> Unit,
    onDeletePreset: (String) -> Unit
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()

    AuraSurface(
        depth = AuraDepth.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "BIBLIOTECA DE PREAJUSTES",
                color = colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp
            )

            // Crear nuevo preajuste
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = newPresetName,
                    onValueChange = onNewPresetNameChange,
                    placeholder = { Text("Nombre del preajuste") },
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        focusedBorderColor = colors.accent
                    )
                )
                AuraChip(
                    label = "Guardar",
                    state = AuraChipState.Selected,
                    onClick = {
                        haptic()
                        onSavePreset()
                    }
                )
            }

            // Lista de preajustes disponibles
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presets.forEach { presetName ->
                    val isSelected = presetName == activePresetName
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) colors.accent.copy(alpha = 0.2f) else colors.neumorphicCavity)
                            .clickable {
                                haptic()
                                onApplyPreset(presetName)
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bookmark,
                                contentDescription = null,
                                tint = if (isSelected) colors.accent else colors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = presetName,
                                color = if (isSelected) colors.accent else colors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                        IconButton(
                            onClick = {
                                haptic()
                                onDeletePreset(presetName)
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "Borrar preajuste",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
