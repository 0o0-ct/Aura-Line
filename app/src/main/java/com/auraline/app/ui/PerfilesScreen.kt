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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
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
import com.auraline.core.domain.AudioProcessingState
import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.FactoryPreset
import com.auraline.core.domain.FactoryPresets
import com.auraline.core.domain.PresetCategory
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
    val engine by viewModel.engine.collectAsState()
    val presets by viewModel.presets.collectAsState()
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()

    var newPresetName by remember { mutableStateOf("") }
    var factoryPresetSearch by remember { mutableStateOf("") }
    var factoryPresetCategory by remember { mutableStateOf<PresetCategory?>(PresetCategory.GENRES) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = LocalHeaderHeight.current + 12.dp, bottom = LocalBottomBarHeight.current + 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        FactoryPresetLibraryCard(
            activePresetName = state.presetName,
            motorEnabled = state.motorEnabled,
            captureMode = settings.captureMode,
            processingState = engine.processingState,
            searchQuery = factoryPresetSearch,
            onSearchQueryChange = { factoryPresetSearch = it },
            selectedCategory = factoryPresetCategory,
            onCategorySelected = { factoryPresetCategory = it },
            onApplyPreset = { viewModel.applyFactoryPreset(it) }
        )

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
private fun FactoryPresetLibraryCard(
    activePresetName: String,
    motorEnabled: Boolean,
    captureMode: Boolean,
    processingState: AudioProcessingState,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    selectedCategory: PresetCategory?,
    onCategorySelected: (PresetCategory?) -> Unit,
    onApplyPreset: (String) -> Unit
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    val categories = listOf<Pair<PresetCategory?, String>>(null to "Todos") +
        PresetCategory.values().map { it to it.label }
    val audioNotice = when {
        !motorEnabled -> "El preset cambia la curva, pero no se procesa audio mientras el motor esté apagado. Enciéndelo con el interruptor superior."
        captureMode -> "Modo captura activo: solo procesa apps que permiten capturar audio; la fuente original podría oírse duplicada."
        processingState == AudioProcessingState.LIMITED_COMPATIBILITY -> "Samsung no garantiza que el efecto global alcance otras apps. Para probarlo, activa Ajustes → Modo captura (experimental) y autoriza la captura; puede duplicar audio y algunas apps la bloquean."
        processingState == AudioProcessingState.AVAILABLE_NO_SESSION ||
            processingState == AudioProcessingState.SESSION_CONTROLLED ||
            processingState == AudioProcessingState.SESSION_DETECTED_UNVERIFIED ->
            "La curva está aplicada, pero Android no confirma una sesión de reproducción compatible. En Samsung, prueba Ajustes → Modo captura (experimental) con autorización del sistema."
        processingState == AudioProcessingState.PROCESSING_ERROR -> "El motor reporta un error de procesamiento; revisa Diagnóstico antes de evaluar el preset."
        else -> null
    }
    val filteredPresets = FactoryPresets.filter { preset ->
        (selectedCategory == null || preset.category == selectedCategory) &&
            (searchQuery.isBlank() || listOf(
                preset.name,
                preset.hint,
                preset.description,
                preset.recommendedUse
            ).any { it.contains(searchQuery, ignoreCase = true) })
    }

    AuraSurface(
        depth = AuraDepth.Raised,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "BÓVEDA DE ECUALIZADORES",
                color = colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = "${FactoryPresets.size} perfiles de fábrica por género, uso e instrumento. Toca uno para aplicarlo a las bandas.",
                color = colors.textSecondary,
                fontSize = 12.sp
            )
            audioNotice?.let { notice ->
                Text(
                    text = notice,
                    color = colors.warning,
                    fontSize = 11.sp
                )
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Buscar género, subgénero o perfil") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary,
                    focusedBorderColor = colors.accent
                )
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                categories.forEach { (category, label) ->
                    AuraChip(
                        label = label,
                        state = if (category == selectedCategory) AuraChipState.Selected else AuraChipState.Default,
                        onClick = {
                            haptic()
                            onCategorySelected(category)
                        }
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (filteredPresets.isEmpty()) {
                    Text(
                        text = "No hay perfiles que coincidan con la búsqueda.",
                        color = colors.textSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    filteredPresets.forEach { preset ->
                        FactoryPresetItem(
                            preset = preset,
                            selected = preset.name == activePresetName,
                            onClick = {
                                haptic()
                                onApplyPreset(preset.name)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FactoryPresetItem(
    preset: FactoryPreset,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = AuraTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.accent.copy(alpha = 0.2f) else colors.neumorphicCavity)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = preset.name,
                color = if (selected) colors.accent else colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = preset.hint,
                color = colors.textSecondary,
                fontSize = 12.sp
            )
            Text(
                text = preset.recommendedUse,
                color = colors.textSecondary,
                fontSize = 11.sp
            )
        }
        Text(
            text = if (selected) "ACTIVO" else "APLICAR",
            color = colors.accent,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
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
