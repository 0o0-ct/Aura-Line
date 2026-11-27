package com.auraline.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auraline.app.domain.AuraLineViewModel
import com.auraline.core.audio.AuraLineSpectrum
import com.auraline.core.domain.EqBand
import com.auraline.core.domain.EqualizerState
import com.auraline.core.ui.components.AuraABButton
import com.auraline.core.ui.components.AuraBandFader
import com.auraline.core.ui.components.AuraDepth
import com.auraline.core.ui.components.AuraSegmentedButton
import com.auraline.core.ui.components.AuraSlider
import com.auraline.core.ui.components.AuraSurface
import com.auraline.core.ui.components.AuraSwitch
import com.auraline.core.ui.components.SelectableChip
import com.auraline.core.ui.components.hapticFeedback
import com.auraline.core.ui.dsp.CompositeResponseCalculator
import com.auraline.core.ui.theme.AuraTheme
import kotlin.math.abs
import kotlin.math.log10

private enum class AdjustViewMode { GRAPH, FADERS }

/**
 * Pantalla principal "Ajustar": reúne el gráfico de respuesta real (≥45% de altura en portrait),
 * nodos táctiles interactivos, espectro en vivo detrás de la curva, vista de faders alternativa,
 * controles de tono plegables, selector de presets y filtros auxiliares.
 */
@Composable
fun AdjustScreen(viewModel: AuraLineViewModel) {
    val state by viewModel.state.collectAsState()
    val engine by viewModel.engine.collectAsState()
    val presets by viewModel.presets.collectAsState()
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()

    val configuration = LocalConfiguration.current
    val isWideScreen = configuration.screenWidthDp >= 600

    var selectedViewMode by rememberSaveable { mutableStateOf(AdjustViewMode.GRAPH) }
    var selectedBandId by rememberSaveable { mutableStateOf<Int?>(state.bands.firstOrNull()?.id) }

    var showPresetSheet by rememberSaveable { mutableStateOf(false) }
    var showFilterSheet by rememberSaveable { mutableStateOf(false) }
    var showToneSection by rememberSaveable { mutableStateOf(true) }

    val selectedBand = state.bands.firstOrNull { it.id == selectedBandId } ?: state.bands.firstOrNull()

    // Un único ScrollState para toda la pantalla: al tocar un fader solo cambia `enabled`,
    // no se añade/quita el modifier (evita recomposición, relayouteo y reinicio del scroll).
    val pageScrollState = rememberScrollState()
    var faderTouchActive by remember { mutableStateOf(false) }
    val onFaderTouch = remember { { active: Boolean -> faderTouchActive = active } }
    val selectBand = remember { { id: Int -> selectedBandId = id } }
    val onSetBandGain = remember(viewModel) { { id: Int, gain: Float -> viewModel.setBandGain(id, gain) } }
    val onResetBand = remember(viewModel) { { id: Int -> viewModel.resetBand(id) } }
    val onGroupGain = remember(viewModel) {
        { region: com.auraline.core.domain.AcousticRegion, delta: Float ->
            viewModel.setBandGroupGainOffset(region, delta)
        }
    }
    val onResetGroup = remember(viewModel) {
        { region: com.auraline.core.domain.AcousticRegion -> viewModel.resetBandGroup(region) }
    }

    // Snapshot estable del banco: mientras se arrastra NO se recompone (el pulgar se mueve
    // con estado local); el panel lee el valor en vivo y el banco se actualiza al soltar.
    var bandsSnapshot by remember { mutableStateOf(state.bands) }
    var liveGain by remember { mutableFloatStateOf(state.bands.firstOrNull()?.gainDb ?: 0f) }
    var liveBandId by remember { mutableStateOf<Int?>(null) }
    val onLiveValue = remember {
        { value: Float ->
            liveGain = value
            liveBandId = selectedBandId
            Unit
        }
    }
    LaunchedEffect(state.bands, faderTouchActive) {
        if (!faderTouchActive) bandsSnapshot = state.bands
    }
    val displayedBand = if (faderTouchActive && liveBandId == selectedBand?.id && selectedBand != null) {
        selectedBand.copy(gainDb = liveGain)
    } else {
        selectedBand
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(pageScrollState, enabled = !faderTouchActive)
            .padding(horizontal = 16.dp)
            .padding(top = LocalHeaderHeight.current + 12.dp, bottom = LocalBottomBarHeight.current + 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        // BARRA DE ACCIONES SUPERIORES - Fila 1: A/B y Selector de vista (Gráfico vs Faders)
        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AuraABButton(
                active = state.bypass,
                onToggle = { haptic(); viewModel.setBypass(!state.bypass) }
            )

            if (!isWideScreen) {
                AuraSegmentedButton(
                    options = listOf(
                        AdjustViewMode.GRAPH to "Gráfico",
                        AdjustViewMode.FADERS to "Faders"
                    ),
                    selected = selectedViewMode,
                    onSelect = { selectedViewMode = it }
                )
            }
        }

        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        // BARRA DE ACCIONES SUPERIORES - Fila 2: Selector de Preajuste y Filtros
        // Usamos SelectableChip para consistencia visual con hover states y bordes
        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SelectableChip(
                text = "Preajuste: ${state.presetName}",
                selected = true,
                onClick = { haptic(); showPresetSheet = true }
            )
            SelectableChip(
                text = "Filtros Avanzados",
                selected = false,
                onClick = { haptic(); showFilterSheet = true }
            )
        }

        // Selector de rango de ganancia (±6 … ±36 dB)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(6f, 12f, 24f, 30f, 36f).forEach { value ->
                SelectableChip(
                    text = "±${value.toInt()} dB",
                    selected = state.gainRangeDb.toInt() == value.toInt(),
                    onClick = { haptic(); viewModel.setGainRange(value) }
                )
            }
        }

        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        // GRÁFICO PRINCIPAL DE RESPUESTA COMPUESTA Y ESPECTRO
        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        if (isWideScreen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(modifier = Modifier.weight(1.2f).fillMaxHeight()) {
                    InteractiveResponseGraph(
                        state = state,
                        sampleRateHz = if (engine.sampleRateHz > 0) engine.sampleRateHz.toFloat() else 48_000f,
                        selectedBandId = selectedBand?.id,
                        onSelectBand = selectBand,
                        onSetBandGain = onSetBandGain,
                        onResetBand = onResetBand
                    )
                }
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    FadersRowView(
                        bands = bandsSnapshot,
                        gainRangeDb = state.gainRangeDb,
                        selectedBandId = selectedBand?.id,
                        onSelectBand = selectBand,
                        onSetBandGain = onSetBandGain,
                        onResetBand = onResetBand,
                        onGroupGain = onGroupGain,
                        onResetGroup = onResetGroup,
                        onFaderTouch = onFaderTouch,
                        onLiveValue = onLiveValue
                    )
                }
            }
        } else {
            if (selectedViewMode == AdjustViewMode.GRAPH) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(290.dp)
                ) {
                    InteractiveResponseGraph(
                        state = state,
                        sampleRateHz = if (engine.sampleRateHz > 0) engine.sampleRateHz.toFloat() else 48_000f,
                        selectedBandId = selectedBand?.id,
                        onSelectBand = selectBand,
                        onSetBandGain = onSetBandGain,
                        onResetBand = onResetBand
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                ) {
                    FadersRowView(
                        bands = bandsSnapshot,
                        gainRangeDb = state.gainRangeDb,
                        selectedBandId = selectedBand?.id,
                        onSelectBand = selectBand,
                        onSetBandGain = onSetBandGain,
                        onResetBand = onResetBand,
                        onGroupGain = onGroupGain,
                        onResetGroup = onResetGroup,
                        onFaderTouch = onFaderTouch,
                        onLiveValue = onLiveValue
                    )
                }
            }
        }

        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        // HOJA/PANEL INFERIOR DE INSPECCIÓN Y AJUSTE FINO DE LA BANDA SELECCIONADA
        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        if (displayedBand != null) {
            SelectedBandInspectorCard(
                band = displayedBand,
                gainRangeDb = state.gainRangeDb,
                onGainChanged = { viewModel.setBandGain(displayedBand!!.id, it) },
                onToggleEnabled = { viewModel.setBandEnabled(displayedBand!!.id, it) },
                onReset = { viewModel.resetBand(displayedBand!!.id) }
            )
        }

        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        // PREAMPLIFICADOR Y PROTECCIÓN AUTOHEADROOM - Sección "Ajustar"
        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        key(state.preampDb, state.autoPreamp) {
            PreampControlCard(
                state = state,
                onSetPreamp = { haptic(); viewModel.setPreamp(it) },
                onToggleAutoPreamp = { haptic(); viewModel.setAutoPreamp(it) }
            )
        }

        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        // SECCIÓN DE TONO RÁPIDO - Sección "Sonido"
        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        key(state.tone, showToneSection) {
            ToneSectionCard(
                state = state,
                expanded = showToneSection,
                onToggleExpanded = { showToneSection = !showToneSection },
                onSetTone = { bass, mid, treble -> haptic(); viewModel.setTone(bass, mid, treble) },
                onSetSubBass = { haptic(); viewModel.setSubBass(it) }
            )
        }
    }

    if (showPresetSheet) {
        PresetsBottomSheet(
            activePresetName = state.presetName,
            presets = presets,
            onApplyPreset = {
                viewModel.applyPreset(it)
                showPresetSheet = false
            },
            onSaveCurrentPreset = { name ->
                viewModel.savePreset(name)
            },
            onDismiss = { showPresetSheet = false }
        )
    }

    if (showFilterSheet) {
        AuxiliaryFiltersBottomSheet(
            state = state,
            onSetHpf = { enabled, freq -> haptic(); viewModel.setHpf(enabled, freq) },
            onSetLpf = { enabled, freq -> haptic(); viewModel.setLpf(enabled, freq) },
            onSetLowShelf = { haptic(); viewModel.setLowShelf(it) },
            onSetHighShelf = { haptic(); viewModel.setHighShelf(it) },
            onResetFilters = { haptic(); viewModel.resetEqFilters() },
            onDismiss = { showFilterSheet = false }
        )
    }
}

/**
 * Gráfico interactivo en Canvas con curva real compuesta, cuadrícula logarítmica (20Hz-20kHz),
 * ejes cada 3 dB, espectro en vivo animado en fondo y nodos táctiles por banda (área táctil ≥ 48 dp).
 *
 * Drag-and-select: cuando se arrastra sobre la ÚLTIMA banda (la de frecuencia más alta o última
 * en la lista), en lugar de resetearse, se desliza hacia abajo preservando un margen superior de
 * ~16dp para que todas las opciones sigan visibles. Se usa animateFloatAsState para la transición.
 */
@Composable
private fun InteractiveResponseGraph(
    state: EqualizerState,
    sampleRateHz: Float,
    selectedBandId: Int?,
    onSelectBand: (Int) -> Unit,
    onSetBandGain: (Int, Float) -> Unit,
    onResetBand: (Int) -> Unit
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    val spectrumLevels by AuraLineSpectrum.levels.collectAsState()

    val logMin = log10(20f)
    val logMax = log10(20000f)
    val gainRange = state.gainRangeDb.coerceAtLeast(6f)

    var canvasSize by remember { mutableStateOf(Size.Zero) }
    var draggingBandId by remember { mutableStateOf<Int?>(null) }
    var lastHapticGain by remember { mutableFloatStateOf(0f) }

    // Animación para la banda arrastrada (deslizamiento hacia abajo cuando es la última)
    var draggedBandOffsetY by remember { mutableFloatStateOf(0f) }
    val animatedDragOffset by animateFloatAsState(
        targetValue = draggedBandOffsetY,
        animationSpec = tween(
            durationMillis = 250,
            easing = LinearOutSlowInEasing
        )
    )

    // Identificar la última banda por frecuencia (mayor Hz) para el comportamiento especial de drag
    val lastBand = state.bands.maxByOrNull { it.frequencyHz }

    AuraSurface(
        depth = AuraDepth.Raised,
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.neumorphicCavity)
                .onSizeChanged { canvasSize = Size(it.width.toFloat(), it.height.toFloat()) }
                .pointerInput(state.bands, gainRange) {
                    coroutineScope {
                        launch {
                            detectTapGestures(
                        onDoubleTap = { offset ->
                            val clickedBand = findNearestBand(offset, state.bands, canvasSize, logMin, logMax, gainRange)
                            if (clickedBand != null) {
                                haptic()
                                onResetBand(clickedBand.id)
                            }
                        },
                        onTap = { offset ->
                            val clickedBand = findNearestBand(offset, state.bands, canvasSize, logMin, logMax, gainRange)
                            if (clickedBand != null) {
                                haptic()
                                onSelectBand(clickedBand.id)
                            }
                        }
                    )
                        }
                    launch {
                        detectDragGestures(
                        onDragStart = { offset ->
                            val target = findNearestBand(offset, state.bands, canvasSize, logMin, logMax, gainRange)
                            if (target != null) {
                                draggingBandId = target.id
                                onSelectBand(target.id)
                            }
                        },
                        onDrag = { change, dragAmount ->
                            val bandId = draggingBandId ?: return@detectDragGestures
                            change.consume()
                            val deltaNorm = dragAmount.y / canvasSize.height
                            val deltaDb = -deltaNorm * (gainRange * 2f)
                            val currentBand = state.bands.firstOrNull { it.id == bandId } ?: return@detectDragGestures

                            // Si es la última banda y se arrastra hacia abajo, permitir deslizamiento
                            // con animación y margen superior de 16dp
                            if (lastBand != null && bandId == lastBand.id && dragAmount.y > 0) {
                                // Animar el desplazamiento hacia abajo manteniendo el margen superior
                                draggedBandOffsetY = (draggedBandOffsetY + dragAmount.y).coerceIn(0f, canvasSize.height * 0.6f)
                            }

                            val newGain = (currentBand.gainDb + deltaDb).coerceIn(-gainRange, gainRange)

                            // Haptic al cruzar 0 dB
                            if ((lastHapticGain > 0f && newGain <= 0f) || (lastHapticGain < 0f && newGain >= 0f)) {
                                haptic()
                            }
                            lastHapticGain = newGain

                            onSetBandGain(bandId, newGain)
                        },
                        onDragEnd = { draggingBandId = null; draggedBandOffsetY = 0f },
                        onDragCancel = { draggingBandId = null; draggedBandOffsetY = 0f }
                    )
                        }
                    }
                }
        ) {
            // Espacio reservado ("mini space") en la parte superior para que el usuario
            // siempre vea todas las opciones igualmente (~16dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp)
            )

            // Capa 1: Cuadrícula logarítmica y ejes en dB
            Canvas(modifier = Modifier.fillMaxSize()) {
                val gridColor = colors.outline.copy(alpha = 0.18f)
                val textColor = colors.textSecondary.copy(alpha = 0.6f)

                // Eje X logarítmico: 20, 50, 100, 200, 500, 1k, 2k, 5k, 10k, 20k
                val frequencies = listOf(20f, 50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f, 20000f)
                frequencies.forEach { freq ->
                    val normX = (log10(freq) - logMin) / (logMax - logMin)
                    val x = normX * size.width
                    drawLine(
                        color = gridColor,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                // Eje Y en pasos de 3 dB
                val stepDb = 3f
                var db = -gainRange
                while (db <= gainRange) {
                    val normY = (db - (-gainRange)) / (gainRange * 2f)
                    val y = size.height * (1f - normY)
                    drawLine(
                        color = if (abs(db) < 0.1f) colors.outline.copy(alpha = 0.45f) else gridColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = if (abs(db) < 0.1f) 1.5.dp.toPx() else 1.dp.toPx()
                    )
                    db += stepDb
                }
            }

            // Capa 2: Espectro en vivo en fondo
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (state.motorEnabled && spectrumLevels.isNotEmpty()) {
                    val numBars = spectrumLevels.size
                    val barWidth = size.width / numBars
                    for (i in spectrumLevels.indices) {
                        val level = (spectrumLevels[i] / 100f).coerceIn(0f, 1f)
                        val h = size.height * level * 0.85f
                        drawRect(
                            color = colors.accent.copy(alpha = 0.18f),
                            topLeft = Offset(i * barWidth + 1.dp.toPx(), size.height - h),
                            size = Size((barWidth - 2.dp.toPx()).coerceAtLeast(1f), h)
                        )
                    }
                }
            }

            // Capa 3: Curva compuesta real
            Canvas(modifier = Modifier.fillMaxSize()) {
                val points = CompositeResponseCalculator.calculateCurvePoints(
                    state = state,
                    numPoints = 140,
                    sampleRateHz = sampleRateHz
                )
                if (points.isNotEmpty()) {
                    val path = Path()
                    val fillPath = Path()

                    points.forEachIndexed { i, (freq, gainDb) ->
                        val normX = (log10(freq) - logMin) / (logMax - logMin)
                        val x = normX * size.width
                        val normY = ((gainDb - (-gainRange)) / (gainRange * 2f)).coerceIn(0f, 1f)
                        val y = size.height * (1f - normY)

                        if (i == 0) {
                            path.moveTo(x, y)
                            fillPath.moveTo(x, size.height)
                            fillPath.lineTo(x, y)
                        } else {
                            path.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    fillPath.lineTo(size.width, size.height)
                    fillPath.close()

                    val curveColor = if (state.bypass) colors.warning else colors.accent
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            listOf(curveColor.copy(alpha = 0.28f), Color.Transparent)
                        )
                    )
                    drawPath(
                        path = path,
                        color = curveColor,
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }
            }

            // Capa 4: Nodos interactivos por banda
            Canvas(modifier = Modifier.fillMaxSize()) {
                state.bands.forEach { band ->
                    if (!band.enabled) return@forEach
                    val normX = (log10(band.frequencyHz) - logMin) / (logMax - logMin)
                    val cx = normX * size.width
                    // Los nodos deben coincidir con la curva, que incluye el preamp.
                    val nodeGain = (band.gainDb + state.preampDb).coerceIn(-gainRange, gainRange)
                    val normY = ((nodeGain - (-gainRange)) / (gainRange * 2f)).coerceIn(0f, 1f)
                    var cy = size.height * (1f - normY)

                    // Si es la última banda y está siendo arrastrada hacia abajo, aplicar offset animado
                    if (lastBand != null && band.id == lastBand.id && draggingBandId == band.id) {
                        cy += animatedDragOffset
                    }

                    val isSelected = band.id == selectedBandId
                    val nodeRadius = if (isSelected) 8.dp.toPx() else 5.dp.toPx()

                    drawCircle(
                        color = if (isSelected) colors.accent else colors.textPrimary,
                        radius = nodeRadius,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = colors.background,
                        radius = nodeRadius * 0.5f,
                        center = Offset(cx, cy)
                    )
                }
            }

            // Etiquetas de ejes (Hz y dB) + marca 0 dB
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("20", "50", "100", "200", "500", "1k", "2k", "5k", "10k", "20k").forEach { label ->
                    Text(
                        text = label,
                        fontSize = 9.sp,
                        color = colors.textSecondary.copy(alpha = 0.7f)
                    )
                }
            }
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = "+${gainRange.toInt()}", fontSize = 9.sp, color = colors.textSecondary.copy(alpha = 0.7f))
                Text(text = "0", fontSize = 9.sp, color = colors.textSecondary.copy(alpha = 0.9f), fontWeight = FontWeight.Bold)
                Text(text = "-${gainRange.toInt()}", fontSize = 9.sp, color = colors.textSecondary.copy(alpha = 0.7f))
            }
        }
    }
}

private fun findNearestBand(
    touch: Offset,
    bands: List<EqBand>,
    canvasSize: Size,
    logMin: Float,
    logMax: Float,
    gainRange: Float
): EqBand? {
    if (canvasSize.width <= 0f) return null
    var minDistance = Float.MAX_VALUE
    var closest: EqBand? = null

    bands.forEach { band ->
        val normX = (log10(band.frequencyHz) - logMin) / (logMax - logMin)
        val cx = normX * canvasSize.width
        val normY = ((band.gainDb - (-gainRange)) / (gainRange * 2f)).coerceIn(0f, 1f)
        val cy = canvasSize.height * (1f - normY)

        val dx = touch.x - cx
        val dy = touch.y - cy
        val dist = dx * dx + dy * dy
        if (dist < minDistance) {
            minDistance = dist
            closest = band
        }
    }
    // Radio de captura táctil ~ 48 dp (aprox 2300 px^2)
    return if (minDistance <= 40000f) closest else null
}

/**
 * Fila de faders con scroll horizontal. Cada banda muestra su fader y valor de ganancia.
 * Incluye espacio superior reservado (~16dp) para consistencia con el gráfico.
 */
@Composable
private fun FadersRowView(
    bands: List<EqBand>,
    gainRangeDb: Float,
    selectedBandId: Int?,
    onSelectBand: (Int) -> Unit,
    onSetBandGain: (Int, Float) -> Unit,
    onResetBand: (Int) -> Unit,
    onGroupGain: (com.auraline.core.domain.AcousticRegion, Float) -> Unit = { _, _ -> },
    onResetGroup: (com.auraline.core.domain.AcousticRegion) -> Unit = { },
    onFaderTouch: (Boolean) -> Unit = {},
    onLiveValue: (Float) -> Unit = {}
) {
    val colors = AuraTheme.colors
    val scrollState = rememberScrollState()
    val haptic = hapticFeedback()
    val scope = rememberCoroutineScope()
    // Callbacks estables: sin ellos, cada evento de arrastre recompone los 25 faders.
    val faderInteractionStart = remember(onFaderTouch) { { onFaderTouch(true) } }
    val faderInteractionEnd = remember(onFaderTouch) { { onFaderTouch(false) } }
    // Modificadores estables: evitan re-medir el banco de 25 faders en cada evento.
    val surfaceModifier = remember { Modifier.fillMaxSize() }
    val columnModifier = remember { Modifier.fillMaxSize() }
    val bankRowModifier = remember(scrollState) {
        Modifier.fillMaxSize().horizontalScroll(scrollState).padding(vertical = 10.dp)
    }
    val lineCanvasModifier = remember { Modifier.fillMaxSize() }
    val miniRowModifier = remember { Modifier.fillMaxWidth().height(24.dp) }
    val chipsRowModifier = remember { Modifier.fillMaxWidth() }

    AuraSurface(
        depth = AuraDepth.Raised,
        modifier = surfaceModifier
    ) {
        Column(
            modifier = columnModifier,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Minimapa: tira de 25 bandas en miniatura
            Row(
                modifier = miniRowModifier,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                bands.forEachIndexed { index, band ->
                    val isSelected = band.id == selectedBandId
                    val onMiniClick = remember(index, band.id, haptic, onSelectBand, scrollState, scope) {
                        {
                            haptic()
                            onSelectBand(band.id)
                            scope.launch { scrollState.scrollTo(index * 74) }
                            Unit
                        }
                    }
                    // Cada banda pinta su propia ganancia (no solo la seleccionada).
                    MiniBandItem(
                        isSelected = isSelected,
                        gainFraction = (abs(band.gainDb) / gainRangeDb.coerceAtLeast(1f)).coerceIn(0f, 1f),
                        isPositive = band.gainDb >= 0f,
                        onClick = onMiniClick
                    )
                }
            }
            // Chips por región espectral (Sub / Graves / Medios / Agudos)
            Row(
                modifier = chipsRowModifier,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val regionChips = remember(haptic, onGroupGain) {
                    listOf(
                        "Sub" to com.auraline.core.domain.AcousticRegion.SUBBASS,
                        "Graves" to com.auraline.core.domain.AcousticRegion.DEEP_BASS,
                        "Medios" to com.auraline.core.domain.AcousticRegion.MID,
                        "Agudos" to com.auraline.core.domain.AcousticRegion.TREBLE
                    ).map { (label, region) ->
                        label to {
                            haptic()
                            onGroupGain(region, 0f)
                            Unit
                        }
                    }
                }
                regionChips.forEach { (label, onClick) ->
                    SelectableChip(text = label, selected = false, onClick = onClick)
                }
                val onResetAllGroups = remember(haptic, onResetGroup) {
                    {
                        haptic()
                        listOf(
                            com.auraline.core.domain.AcousticRegion.SUBBASS,
                            com.auraline.core.domain.AcousticRegion.DEEP_BASS,
                            com.auraline.core.domain.AcousticRegion.MID,
                            com.auraline.core.domain.AcousticRegion.TREBLE
                        ).forEach { onResetGroup(it) }
                        Unit
                    }
                }
                SelectableChip(
                    text = "Reset grupo",
                    icon = Icons.Rounded.RestartAlt,
                    selected = false,
                    onClick = onResetAllGroups
                )
            }
            // Banco de faders con línea de 0 dB
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Row(
                    modifier = bankRowModifier,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    bands.forEach { band ->
                        // key(band.id) + callbacks estables => arrastrar un fader no recompone los otros 24.
                        key(band.id) {
                            val isSelected = band.id == selectedBandId
                            val labelText = if (band.frequencyHz >= 1000f) {
                                "%.1fk".format(band.frequencyHz / 1000f)
                            } else {
                                "${band.frequencyHz.toInt()}"
                            }
                            val bandGainRange = remember(gainRangeDb) {
                                -gainRangeDb..gainRangeDb
                            }
                            val onGainChange = remember(onSetBandGain, band.id) {
                                { gain: Float -> onSetBandGain(band.id, gain) }
                            }
                            val onBandReset = remember(onResetBand, band.id) {
                                { onResetBand(band.id) }
                            }
                            val onBandColumnClick = remember(haptic, onSelectBand, band.id) {
                                {
                                    haptic()
                                    onSelectBand(band.id)
                                }
                            }
                            val onBandSelect = remember(onSelectBand, band.id) {
                                { onSelectBand(band.id) }
                            }

                            FaderColumnItem(
                                gainDb = band.gainDb,
                                labelText = labelText,
                                isSelected = isSelected,
                                bandGainRange = bandGainRange,
                                onGainChange = onGainChange,
                                onBandReset = onBandReset,
                                onBandColumnClick = onBandColumnClick,
                                onBandSelect = onBandSelect,
                                onLiveValue = onLiveValue,
                                onInteractionStart = faderInteractionStart,
                                onInteractionEnd = faderInteractionEnd
                            )
                        }
                    }
                // Línea de 0 dB a lo largo del banco
                Canvas(modifier = lineCanvasModifier) {
                    val centerY = size.height / 2f
                    drawLine(
                        color = colors.outline.copy(alpha = 0.5f),
                        start = Offset(0f, centerY),
                        end = Offset(size.width, centerY),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }
        }
    }
}
}

/** Celda del minimapa: componente skippable (parámetros primitivos) para no recompondner las 25 al arrastrar. */
@Composable
private fun RowScope.MiniBandItem(
    isSelected: Boolean,
    gainFraction: Float,
    isPositive: Boolean,
    onClick: () -> Unit
) {
    val colors = AuraTheme.colors
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clip(RoundedCornerShape(2.dp))
            .background(colors.surfaceElevated, RoundedCornerShape(2.dp))
            .then(
                if (isSelected) Modifier.border(1.5.dp, colors.accent, RoundedCornerShape(2.dp))
                else Modifier
            )
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .align(if (isPositive) Alignment.TopCenter else Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(gainFraction)
                .background(if (isPositive) colors.accent else colors.warning)
        )
    }
}

/** Columna de un fader: aislada para que el arrastre no recomponga las otras 24 bandas. */
@Composable
private fun FaderColumnItem(
    gainDb: Float,
    labelText: String,
    isSelected: Boolean,
    bandGainRange: ClosedFloatingPointRange<Float>,
    onGainChange: (Float) -> Unit,
    onBandReset: () -> Unit,
    onBandColumnClick: () -> Unit,
    onBandSelect: () -> Unit,
    onLiveValue: (Float) -> Unit,
    onInteractionStart: () -> Unit,
    onInteractionEnd: () -> Unit
) {
    val colors = AuraTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (isSelected) colors.accent.copy(alpha = 0.15f) else Color.Transparent,
                RoundedCornerShape(12.dp)
            )
            .border(
                if (isSelected) 1.5.dp else 1.dp,
                if (isSelected) colors.accent.copy(alpha = 0.4f) else colors.outline.copy(alpha = 0.2f),
                RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onBandColumnClick)
            .padding(horizontal = 4.dp, vertical = 6.dp)
    ) {
        Text(
            text = "%.1f dB".format(gainDb),
            color = if (isSelected) colors.accent else colors.textSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        AuraBandFader(
            value = gainDb,
            valueRange = bandGainRange,
            onValueChange = onGainChange,
            onReset = onBandReset,
            label = labelText,
            // Selección en el primer toque, antes de que empiece el arrastre.
            onSelect = onBandSelect,
            onLiveValue = onLiveValue,
            onInteractionStart = onInteractionStart,
            onInteractionEnd = onInteractionEnd
        )
    }
}

/**
 * Tarjeta de inspección y ajuste fino de la banda seleccionada.
 * Tarjeta visualmente distinta con estilo propio.
 */
@Composable
private fun SelectedBandInspectorCard(
    band: EqBand,
    gainRangeDb: Float,
    onGainChanged: (Float) -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onReset: () -> Unit
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()

    val freqLabel = if (band.frequencyHz >= 1000f) {
        "%.1f kHz".format(band.frequencyHz / 1000f)
    } else {
        "${band.frequencyHz.toInt()} Hz"
    }

    AuraSurface(
        depth = AuraDepth.Surface,
        shapeRadius = 16.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Fila 1: Título y controles de activación
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Banda seleccionada",
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = freqLabel,
                        color = colors.accent,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AuraSwitch(
                        checked = band.enabled,
                        onCheckedChange = { haptic(); onToggleEnabled(it) }
                    )
                    IconButton(
                        onClick = {
                            haptic()
                            onReset()
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "Restablecer banda",
                            tint = colors.textSecondary
                        )
                    }
                }
            }

            // Fila 2: ajuste fino VISIBLE con botones ± 0,1 dB (no hay sensibilidad oculta).
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.neumorphicCavity)
                    .border(1.dp, colors.outline.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            haptic()
                            onGainChanged((band.gainDb - 0.1f).coerceIn(-gainRangeDb, gainRangeDb))
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceElevated)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = "Bajar 0.1 dB",
                            tint = colors.textPrimary
                        )
                    }

                    Text(
                        text = "%+.1f dB".format(band.gainDb),
                        color = colors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(76.dp),
                        textAlign = TextAlign.Center
                    )

                    IconButton(
                        onClick = {
                            haptic()
                            onGainChanged((band.gainDb + 0.1f).coerceIn(-gainRangeDb, gainRangeDb))
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceElevated)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Subir 0.1 dB",
                            tint = colors.textPrimary
                        )
                    }
                }

                // En su propia fila para que «Restablecer» no se corte en pantallas estrechas.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    SelectableChip(
                        text = "Restablecer",
                        icon = Icons.Rounded.RestartAlt,
                        selected = abs(band.gainDb) < 0.05f,
                        onClick = {
                            haptic()
                            onReset()
                        }
                    )
                }
            }
        }
    }
}

/**
 * Tarjeta de preamplificador y protección AutoHeadroom.
 * Sección "Ajustar" visualmente distinta.
 */
@Composable
private fun PreampControlCard(
    state: EqualizerState,
    onSetPreamp: (Float) -> Unit,
    onToggleAutoPreamp: (Boolean) -> Unit
) {
    val colors = AuraTheme.colors

    AuraSurface(
        depth = AuraDepth.Surface,
        shapeRadius = 16.dp,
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
                        text = "Preamplificador",
                        color = colors.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = "Ajuste de ganancia de entrada y headroom",
                        color = colors.textSecondary,
                        fontSize = 11.sp
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.autoPreamp) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.positive.copy(alpha = 0.15f))
                                .border(1.dp, colors.positive.copy(alpha = 0.5f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "AutoHeadroom",
                                color = colors.positive,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Text(
                        text = "%+.1f dB".format(state.preampDb),
                        color = colors.accent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            AuraSlider(
                value = state.preampDb,
                valueRange = -15f..15f,
                onValueChange = onSetPreamp,
                label = "Preamp",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Tarjeta de controles de tono rápido (Sub-bajo, graves, medios, agudos).
 * Sección "Sonido" visualmente distinta.
 */
@Composable
private fun ToneSectionCard(
    state: EqualizerState,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSetTone: (Float, Float, Float) -> Unit,
    onSetSubBass: (Float) -> Unit
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()

    AuraSurface(
        depth = AuraDepth.Surface,
        shapeRadius = 16.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleExpanded() },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "SONIDO — CONTROLES DE TONO RÁPIDO",
                        color = colors.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier
                        .graphicsLayer {
                            rotationZ = if (expanded) 90f else 0f
                        }
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(animationSpec = tween(200)) + slideInVertically(
                    initialOffsetY = { -20 },
                    animationSpec = tween(200)
                ),
                exit = fadeOut(animationSpec = tween(200)) + slideOutVertically(
                    targetOffsetY = { -20 },
                    animationSpec = tween(200)
                )
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ToneSliderRow(
                        label = "Sub-bajo",
                        value = state.tone.subDb,
                        valueRange = -12f..12f,
                        onValueChange = { haptic(); onSetSubBass(it) }
                    )
                    ToneSliderRow(
                        label = "Graves",
                        value = state.tone.bassDb,
                        valueRange = -12f..12f,
                        onValueChange = { haptic(); onSetTone(it, state.tone.midDb, state.tone.trebleDb) }
                    )
                    ToneSliderRow(
                        label = "Medios",
                        value = state.tone.midDb,
                        valueRange = -12f..12f,
                        onValueChange = { haptic(); onSetTone(state.tone.bassDb, it, state.tone.trebleDb) }
                    )
                    ToneSliderRow(
                        label = "Agudos",
                        value = state.tone.trebleDb,
                        valueRange = -12f..12f,
                        onValueChange = { haptic(); onSetTone(state.tone.bassDb, state.tone.midDb, it) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ToneSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    val colors = AuraTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = label,
            color = colors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(70.dp)
        )
        Box(modifier = Modifier.weight(1f)) {
            AuraSlider(
                value = value,
                valueRange = valueRange,
                onValueChange = onValueChange,
                label = label,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Text(
            text = "%+.1f dB".format(value),
            color = colors.accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(55.dp),
            textAlign = TextAlign.End
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PresetsBottomSheet(
    activePresetName: String,
    presets: List<String>,
    onApplyPreset: (String) -> Unit,
    onSaveCurrentPreset: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AuraTheme.colors
    val sheetState = rememberModalBottomSheetState()

    var searchQuery by remember { mutableStateOf("") }
    var newPresetName by remember { mutableStateOf("") }
    var isSaving by remember { mutableStateOf(false) }

    val filtered = presets.filter { it.contains(searchQuery, ignoreCase = true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PERFILES — PREAJUSTES Y CURVAS",
                    color = colors.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                SelectableChip(
                    text = "+ Guardar nuevo",
                    selected = isSaving,
                    onClick = { isSaving = !isSaving }
                )
            }

            if (isSaving) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newPresetName,
                        onValueChange = { newPresetName = it },
                        placeholder = { Text("Nombre del preajuste") },
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = colors.textPrimary,
                            unfocusedTextColor = colors.textPrimary,
                            focusedBorderColor = colors.accent
                        )
                    )
                    SelectableChip(
                        text = "Guardar",
                        selected = true,
                        onClick = {
                            if (newPresetName.isNotBlank()) {
                                onSaveCurrentPreset(newPresetName.trim())
                                isSaving = false
                                newPresetName = ""
                            }
                        }
                    )
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Buscar preajuste...") },
                leadingIcon = { Icon(imageVector = Icons.Rounded.Search, contentDescription = null, tint = colors.textSecondary) },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary,
                    focusedBorderColor = colors.accent
                )
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filtered.forEach { presetName ->
                    val isSelected = presetName == activePresetName
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isSelected) colors.accent.copy(alpha = 0.2f) else colors.neumorphicCavity,
                                RoundedCornerShape(12.dp)
                            )
                            .border(
                                if (isSelected) 1.5.dp else 1.dp,
                                if (isSelected) colors.accent.copy(alpha = 0.6f) else colors.outline.copy(alpha = 0.2f),
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onApplyPreset(presetName) }
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = presetName,
                            color = if (isSelected) colors.accent else colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                        if (isSelected) {
                            Text(
                                text = "ACTIVO",
                                color = colors.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuxiliaryFiltersBottomSheet(
    state: EqualizerState,
    onSetHpf: (Boolean, Float) -> Unit,
    onSetLpf: (Boolean, Float) -> Unit,
    onSetLowShelf: (Float) -> Unit,
    onSetHighShelf: (Float) -> Unit,
    onResetFilters: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AuraTheme.colors
    val sheetState = rememberModalBottomSheetState()
    val haptic = hapticFeedback()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PERFILES — FILTROS AUXILIARES",
                    color = colors.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = { haptic(); onResetFilters() }) {
                    Icon(imageVector = Icons.Rounded.RestartAlt, contentDescription = "Restablecer filtros", tint = colors.textSecondary)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // HPF
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(text = "FILTRO PASO-ALTO (HPF)", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(text = "Corta frecuencias inferiores a ${state.filters.hpfCutoffHz.toInt()} Hz", color = colors.textSecondary, fontSize = 12.sp)
                    }
                    AuraSwitch(
                        checked = state.filters.hpfEnabled,
                        onCheckedChange = { haptic(); onSetHpf(it, state.filters.hpfCutoffHz) }
                    )
                }

                // LPF
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(text = "FILTRO PASO-BAJO (LPF)", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(text = "Corta frecuencias superiores a ${state.filters.lpfCutoffHz.toInt()} Hz", color = colors.textSecondary, fontSize = 12.sp)
                    }
                    AuraSwitch(
                        checked = state.filters.lpfEnabled,
                        onCheckedChange = { haptic(); onSetLpf(it, state.filters.lpfCutoffHz) }
                    )
                }

                // Low Shelf
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text = "ESTANTERÍA GRAVE (LOW SHELF): %+.1f dB".format(state.filters.lowShelfGainDb), color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    AuraSlider(
                        value = state.filters.lowShelfGainDb,
                        valueRange = -12f..12f,
                        onValueChange = { haptic(); onSetLowShelf(it) },
                        label = "Low Shelf",
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // High Shelf
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text = "ESTANTERÍA AGUDA (HIGH SHELF): %+.1f dB".format(state.filters.highShelfGainDb), color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    AuraSlider(
                        value = state.filters.highShelfGainDb,
                        valueRange = -12f..12f,
                        onValueChange = { haptic(); onSetHighShelf(it) },
                        label = "High Shelf",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}
