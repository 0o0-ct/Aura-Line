package com.auraline.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auraline.app.domain.AuraLineViewModel
import com.auraline.core.domain.AudioProcessingState
import com.auraline.core.domain.FactoryPreset
import com.auraline.core.domain.FactoryPresets
import com.auraline.core.domain.PresetCategory
import com.auraline.core.domain.SourceFocuses
import com.auraline.core.domain.UsageProfiles
import com.auraline.core.ui.components.AuraChip
import com.auraline.core.ui.components.AuraChipState
import com.auraline.core.ui.components.AuraDepth
import com.auraline.core.ui.components.AuraSurface
import com.auraline.core.ui.components.AuraSwitch
import com.auraline.core.ui.components.hapticFeedback
import com.auraline.core.ui.theme.AuraDisplayFontFamily
import com.auraline.core.ui.theme.AuraMonoFontFamily
import com.auraline.core.ui.theme.AuraShapes
import com.auraline.core.ui.theme.AuraTheme
import kotlin.math.log10

/**
 * Destino "Perfiles" (Acento A4): bóveda de preajustes con vista previa de curva,
 * perfiles reales por salida (UsageProfiles) y foco aditivo de fuente grave (SourceFocuses).
 */
@Composable
fun PerfilesScreen(viewModel: AuraLineViewModel) {
    val state by viewModel.state.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val engine by viewModel.engine.collectAsState()
    val presets by viewModel.presets.collectAsState()

    var newPresetName by remember { mutableStateOf("") }
    var factoryPresetSearch by remember { mutableStateOf("") }
    var factoryPresetCategory by remember { mutableStateOf<PresetCategory?>(PresetCategory.GENRES) }
    var selectedFocusKey by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = LocalHeaderHeight.current + 12.dp, bottom = LocalBottomBarHeight.current + 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        FactoryPresetVaultCard(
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

        OutputProfilesCard(
            profilesByOutput = settings.profilesByOutput,
            activeRouteProfileHint = state.presetName,
            onToggleProfilesByOutput = { viewModel.setProfilesByOutput(it) },
            onSelectUsageProfile = { viewModel.applyUsageProfile(it) }
        )

        LowSourceFocusCard(
            selectedFocusKey = selectedFocusKey,
            onSelectLowFocus = { key ->
                selectedFocusKey = key
                viewModel.focusLowSource(key)
            }
        )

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
private fun FactoryPresetVaultCard(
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
    val isWide = LocalConfiguration.current.screenWidthDp >= 600

    val categories = listOf<Pair<PresetCategory?, String>>(null to "Todos") +
        PresetCategory.entries.map { it to it.label }

    val audioNotice = when {
        !motorEnabled -> "El preajuste cambia la curva, pero no se procesa audio mientras el motor esté en pausa."
        captureMode -> "Modo captura activo: solo procesa apps que permiten capturar audio."
        processingState == AudioProcessingState.LIMITED_COMPATIBILITY ->
            "El fabricante limita el efecto global en algunas apps. Prueba Ajustes → Modo captura."
        processingState == AudioProcessingState.PROCESSING_ERROR ->
            "El motor reporta un error; revisa Diagnóstico."
        else -> null
    }

    val filteredPresets = remember(selectedCategory, searchQuery) {
        FactoryPresets.filter { preset ->
            (selectedCategory == null || preset.category == selectedCategory) &&
                (searchQuery.isBlank() || listOf(
                    preset.name,
                    preset.hint,
                    preset.description,
                    preset.recommendedUse
                ).any { it.contains(searchQuery, ignoreCase = true) })
        }
    }

    var inspectedPreset by remember(activePresetName) {
        mutableStateOf(
            FactoryPresets.firstOrNull { it.name == activePresetName } ?: FactoryPresets.firstOrNull()
        )
    }

    AuraSurface(depth = AuraDepth.Raised, shapeRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "BÓVEDA DE ECUALIZADORES",
                        color = colors.a4Text,
                        fontFamily = AuraDisplayFontFamily,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "${FactoryPresets.size} curvas calibradas por género, sala e instrumento",
                        color = colors.textSecondary,
                        fontSize = 12.sp
                    )
                }
                Text(
                    text = "${filteredPresets.size}",
                    color = colors.a4Text,
                    fontFamily = AuraMonoFontFamily,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }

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
                placeholder = { Text("Buscar género, uso o instrumento") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.textSecondary) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary,
                    focusedBorderColor = colors.a4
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
                        onClick = { haptic(); onCategorySelected(category) }
                    )
                }
            }

            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1.1f)
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PresetListBody(
                            presets = filteredPresets,
                            activePresetName = activePresetName,
                            onInspect = { inspectedPreset = it },
                            onApply = { haptic(); onApplyPreset(it.name) }
                        )
                    }
                    inspectedPreset?.let { preset ->
                        PresetInspectorPanel(
                            preset = preset,
                            isActive = preset.name == activePresetName,
                            onApply = { haptic(); onApplyPreset(preset.name) },
                            modifier = Modifier.weight(0.9f)
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PresetListBody(
                        presets = filteredPresets,
                        activePresetName = activePresetName,
                        onInspect = { inspectedPreset = it },
                        onApply = { haptic(); onApplyPreset(it.name) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetListBody(
    presets: List<FactoryPreset>,
    activePresetName: String,
    onInspect: (FactoryPreset) -> Unit,
    onApply: (FactoryPreset) -> Unit
) {
    val colors = AuraTheme.colors
    if (presets.isEmpty()) {
        Text(
            text = "No hay perfiles que coincidan con la búsqueda.",
            color = colors.textSecondary,
            fontSize = 13.sp,
            modifier = Modifier.padding(vertical = 8.dp)
        )
    } else {
        presets.forEach { preset ->
            val selected = preset.name == activePresetName
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AuraShapes.InnerCardShape)
                    .background(
                        if (selected) colors.a4.copy(alpha = 0.16f) else colors.surfaceSunken,
                        AuraShapes.InnerCardShape
                    )
                    .border(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) colors.a4 else colors.outline.copy(alpha = 0.25f),
                        shape = AuraShapes.InnerCardShape
                    )
                    .clickable {
                        onInspect(preset)
                        onApply(preset)
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MiniPresetCurve(
                    gains = preset.gains,
                    selected = selected,
                    modifier = Modifier.size(width = 58.dp, height = 34.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = preset.name,
                        color = if (selected) colors.a4Text else colors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = preset.hint,
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(AuraShapes.PillShape)
                        .background(
                            if (selected) colors.a4 else colors.surfaceElevated,
                            AuraShapes.PillShape
                        )
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (selected) "ACTIVO" else "APLICAR",
                        color = if (selected) colors.onA4 else colors.textSecondary,
                        fontFamily = AuraMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetInspectorPanel(
    preset: FactoryPreset,
    isActive: Boolean,
    onApply: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    Column(
        modifier = modifier
            .clip(AuraShapes.CutAltShape)
            .background(colors.surfaceSunken, AuraShapes.CutAltShape)
            .border(1.dp, colors.a4.copy(alpha = 0.4f), AuraShapes.CutAltShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = preset.name,
            color = colors.a4Text,
            fontFamily = AuraDisplayFontFamily,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        MiniPresetCurve(
            gains = preset.gains,
            selected = true,
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
        )
        Text(text = preset.description, color = colors.textPrimary, fontSize = 12.sp, lineHeight = 17.sp)
        Text(text = preset.tonalCurveSummary, color = colors.a1Text, fontFamily = AuraMonoFontFamily, fontSize = 11.sp)
        Text(text = "Uso: ${preset.recommendedUse}", color = colors.textSecondary, fontSize = 11.sp)
        Button(
            onClick = onApply,
            shape = AuraShapes.PillShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.a4,
                contentColor = colors.onA4
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
        ) {
            Text(
                text = if (isActive) "Preajuste activo" else "Aplicar preajuste",
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun MiniPresetCurve(
    gains: Map<Float, Float>,
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShapeCompat)
            .background(colors.surface)
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        val midY = size.height / 2f
        drawLine(
            color = colors.outline.copy(alpha = 0.3f),
            start = Offset(0f, midY),
            end = Offset(size.width, midY),
            strokeWidth = 1.dp.toPx()
        )
        val sorted = gains.entries.sortedBy { it.key }
        val logMin = log10(20f)
        val logMax = log10(20000f)
        val path = Path()
        if (sorted.isEmpty()) {
            path.moveTo(0f, midY)
            path.lineTo(size.width, midY)
        } else {
            val firstGain = sorted.first().value.coerceIn(-12f, 12f)
            path.moveTo(0f, midY - (firstGain / 12f) * (size.height * 0.42f))
            sorted.forEach { (freq, gain) ->
                val x = ((log10(freq.coerceIn(20f, 20000f)) - logMin) / (logMax - logMin)) * size.width
                val y = midY - (gain.coerceIn(-12f, 12f) / 12f) * (size.height * 0.42f)
                path.lineTo(x, y)
            }
            val lastGain = sorted.last().value.coerceIn(-12f, 12f)
            path.lineTo(size.width, midY - (lastGain / 12f) * (size.height * 0.42f))
        }
        drawPath(
            path = path,
            brush = Brush.horizontalGradient(
                if (selected) colors.auraLineStops else listOf(colors.textSecondary, colors.a4.copy(alpha = 0.75f))
            ),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

private val RoundedCornerShapeCompat = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OutputProfilesCard(
    profilesByOutput: Boolean,
    activeRouteProfileHint: String,
    onToggleProfilesByOutput: (Boolean) -> Unit,
    onSelectUsageProfile: (String) -> Unit
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()

    AuraSurface(depth = AuraDepth.Raised, shapeRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "PERFILES SEGÚN SALIDA",
                        color = colors.a1Text,
                        fontFamily = AuraDisplayFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Recuerda la curva para altavoz, cable o Bluetooth",
                        color = colors.textSecondary,
                        fontSize = 12.sp
                    )
                }
                AuraSwitch(checked = profilesByOutput, onCheckedChange = onToggleProfilesByOutput)
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                UsageProfiles.forEach { profile ->
                    AuraChip(
                        label = profile.name,
                        state = if (activeRouteProfileHint == profile.basePreset) AuraChipState.Preview else AuraChipState.Default,
                        onClick = {
                            haptic()
                            onSelectUsageProfile(profile.key)
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LowSourceFocusCard(
    selectedFocusKey: String?,
    onSelectLowFocus: (String) -> Unit
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    var showAll by remember { mutableStateOf(false) }
    val visibleFocuses = if (showAll) SourceFocuses else SourceFocuses.take(6)

    AuraSurface(depth = AuraDepth.Surface, shapeRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "FOCO DE FUENTE GRAVE",
                        color = colors.a3Text,
                        fontFamily = AuraDisplayFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                    Text(
                        text = "Suma energía selectiva sin borrar tu curva actual",
                        color = colors.textSecondary,
                        fontSize = 12.sp
                    )
                }
                AuraChip(
                    label = if (showAll) "Menos" else "Ver ${SourceFocuses.size}",
                    state = if (showAll) AuraChipState.Selected else AuraChipState.Default,
                    onClick = { haptic(); showAll = !showAll }
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                visibleFocuses.forEach { focus ->
                    AuraChip(
                        label = focus.source.name,
                        state = if (selectedFocusKey == focus.source.key) AuraChipState.Selected else AuraChipState.Default,
                        onClick = {
                            haptic()
                            onSelectLowFocus(focus.source.key)
                        }
                    )
                }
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

    AuraSurface(depth = AuraDepth.Surface, shapeRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "BIBLIOTECA DE PREAJUSTES",
                color = colors.a4Text,
                fontFamily = AuraDisplayFontFamily,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = newPresetName,
                    onValueChange = onNewPresetNameChange,
                    placeholder = { Text("Nombre del preajuste") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        focusedBorderColor = colors.a4
                    )
                )
                Button(
                    onClick = { haptic(); onSavePreset() },
                    enabled = newPresetName.isNotBlank(),
                    shape = AuraShapes.PillShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.a4,
                        contentColor = colors.onA4,
                        disabledContainerColor = colors.surfaceSunken,
                        disabledContentColor = colors.textSecondary
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Guardar", fontWeight = FontWeight.Bold)
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presets.forEach { presetName ->
                    val isSelected = presetName == activePresetName
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AuraShapes.InnerCardShape)
                            .background(
                                if (isSelected) colors.a4.copy(alpha = 0.16f) else colors.surfaceSunken,
                                AuraShapes.InnerCardShape
                            )
                            .border(
                                1.dp,
                                if (isSelected) colors.a4 else colors.outline.copy(alpha = 0.25f),
                                AuraShapes.InnerCardShape
                            )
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
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bookmark,
                                contentDescription = null,
                                tint = if (isSelected) colors.a4 else colors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = presetName,
                                color = if (isSelected) colors.a4Text else colors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = {
                                haptic()
                                onDeletePreset(presetName)
                            },
                            modifier = Modifier.size(48.dp)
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
