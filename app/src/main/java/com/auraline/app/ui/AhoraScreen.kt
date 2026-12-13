package com.auraline.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.auraline.app.audio.DiagnosticTelemetry
import com.auraline.app.domain.AuraLineViewModel
import com.auraline.core.audio.AuraLineSpectrum
import com.auraline.core.domain.AudioRoute
import com.auraline.core.domain.EngineStatus
import com.auraline.core.domain.EqualizerState
import com.auraline.core.ui.components.AuraABButton
import com.auraline.core.ui.components.AuraGlassSurface
import com.auraline.core.ui.components.AuraLineDivider
import com.auraline.core.ui.components.AuraLiveResponseView
import com.auraline.core.ui.components.AuraPowerOrb
import com.auraline.core.ui.components.auraLineBorder
import com.auraline.core.ui.components.hapticFeedback
import com.auraline.core.ui.icons.WaveformIcon
import com.auraline.core.ui.theme.AuraDisplayFontFamily
import com.auraline.core.ui.theme.AuraMonoFontFamily
import com.auraline.core.ui.theme.AuraShapes
import com.auraline.core.ui.theme.AuraTheme
import kotlin.math.max

/**
 * Destino "Ahora" (Acento A1): Hero de espectro + orbe maestro y tablero bento multi-acento.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AhoraScreen(viewModel: AuraLineViewModel) {
    val state by viewModel.state.collectAsState()
    val engine by viewModel.engine.collectAsState()
    val telemetry by viewModel.nativeTelemetry.collectAsState()
    val spectrumLevels by AuraLineSpectrum.levels.collectAsState()
    val spectrumAvailable by AuraLineSpectrum.available.collectAsState()

    val haptic = hapticFeedback()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isWide = configuration.screenWidthDp >= 600

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasAudioPermission = granted }

    val spectrumOwner = remember { Any() }
    LaunchedEffect(hasAudioPermission) {
        if (!hasAudioPermission) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    DisposableEffect(spectrumOwner, hasAudioPermission) {
        AuraLineSpectrum.setConsumerActive(spectrumOwner, hasAudioPermission)
        onDispose { AuraLineSpectrum.setConsumerActive(spectrumOwner, false) }
    }

    var showRouteDetail by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = LocalHeaderHeight.current + 12.dp, bottom = LocalBottomBarHeight.current + 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. HERO CUT PANEL con curva en vivo + píldora flotante + AuraPowerOrb solapado
        AhoraHeroStage(
            state = state,
            engine = engine,
            hasAudioPermission = hasAudioPermission,
            spectrumAvailable = spectrumAvailable,
            onRequestAudioPermission = { audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
            onToggleMotor = { viewModel.toggleMotor(it) },
            onToggleBypass = { viewModel.setBypass(!state.bypass) },
            onOpenRouteDetails = {
                haptic()
                showRouteDetail = true
            }
        )

        // 2. BENTO GRID: Cadena de procesado (6 etapas) + Nivel dBFS / Preajuste
        ProcessingChainBento(state = state, engine = engine)

        if (isWide) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutputLevelGaugeTile(
                    state = state,
                    telemetry = telemetry,
                    spectrumLevels = spectrumLevels,
                    modifier = Modifier.weight(1f)
                )
                ActivePresetBentoTile(
                    state = state,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutputLevelGaugeTile(
                    state = state,
                    telemetry = telemetry,
                    spectrumLevels = spectrumLevels,
                    modifier = Modifier.weight(1f)
                )
                ActivePresetBentoTile(
                    state = state,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 3. SQUIRCLE TILES DE MÉTRICAS EN TIEMPO REAL
        MetricSquircleRow(
            engine = engine,
            onOpenRouteDetails = {
                haptic()
                showRouteDetail = true
            }
        )
    }

    if (showRouteDetail) {
        RouteDetailBottomSheet(
            engine = engine,
            motorEnabled = state.motorEnabled,
            onDismiss = { showRouteDetail = false }
        )
    }
}

@Composable
private fun AhoraHeroStage(
    state: EqualizerState,
    engine: EngineStatus,
    hasAudioPermission: Boolean,
    spectrumAvailable: Boolean,
    onRequestAudioPermission: () -> Unit,
    onToggleMotor: (Boolean) -> Unit,
    onToggleBypass: () -> Unit,
    onOpenRouteDetails: () -> Unit
) {
    val colors = AuraTheme.colors

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 42.dp)
                .clip(AuraShapes.CutHeroShape)
                .background(colors.surface, AuraShapes.CutHeroShape)
                .auraLineBorder(width = 1.5.dp, shape = AuraShapes.CutHeroShape, alpha = 0.85f)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Controles flotantes Cristal Líquido sobre el escenario del espectro
            AuraGlassSurface(
                shape = AuraShapes.FloatingPillShape,
                accentGlow = colors.a1,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(AuraShapes.PillShape)
                            .clickable(onClick = onOpenRouteDetails)
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WaveformIcon(
                            primary = colors.a1,
                            secondary = colors.a3,
                            size = 18.dp
                        )
                        Column {
                            Text(
                                text = engine.routeLabel.uppercase(),
                                color = colors.a1Text,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = engine.outputName ?: "Dispositivo principal",
                                color = colors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    AuraABButton(
                        active = state.bypass,
                        onToggle = { onToggleBypass() },
                        compact = true
                    )
                }
            }

            if (!hasAudioPermission) {
                Text(
                    text = "Permite el micrófono para visualizar el espectro de audio.",
                    color = colors.a3Text,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(AuraShapes.PillShape)
                        .background(colors.surfaceSunken, AuraShapes.PillShape)
                        .clickable(onClick = onRequestAudioPermission)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            } else if (!spectrumAvailable) {
                Text(
                    text = "El sistema no permite analizar la salida de audio.",
                    color = colors.textSecondary,
                    fontSize = 11.sp
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(216.dp)
                    .clip(AuraShapes.InnerCardShape)
                    .background(colors.surfaceSunken, AuraShapes.InnerCardShape)
                    .border(1.dp, colors.outline.copy(alpha = 0.32f), AuraShapes.InnerCardShape)
            ) {
                AuraLiveResponseView(
                    state = state,
                    sampleRateHz = if (engine.sampleRateHz > 0) engine.sampleRateHz.toFloat() else 48_000f,
                    isBluetooth = engine.route == AudioRoute.BLUETOOTH,
                    spectrumEnabled = hasAudioPermission && spectrumAvailable,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Spacer(modifier = Modifier.height(26.dp))
        }

        AuraPowerOrb(
            enabled = state.motorEnabled,
            onToggle = onToggleMotor,
            size = 88.dp
        )
    }
}

@Composable
private fun ProcessingChainBento(
    state: EqualizerState,
    engine: EngineStatus
) {
    val colors = AuraTheme.colors
    val stages = listOf(
        Triple("Preamp", state.motorEnabled && (state.preampDb != 0f || state.autoPreamp), colors.a1),
        Triple("EQ", state.motorEnabled && !state.bypass && state.modules.equalizer, colors.a2),
        Triple("Filtros", state.motorEnabled && !state.bypass && (state.filters.hpfEnabled || state.filters.lpfEnabled), colors.a4),
        Triple("Dinámica", state.motorEnabled && state.effectsEnabled && (state.modules.compressor || state.modules.gate), colors.a3),
        Triple("Reverb", state.motorEnabled && state.effectsEnabled && state.modules.reverb, colors.a2),
        Triple("Limitador", state.motorEnabled && engine.limiterActive, colors.a1)
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AuraShapes.CardShape)
            .background(colors.surface, AuraShapes.CardShape)
            .border(1.dp, colors.outline.copy(alpha = 0.45f), AuraShapes.CardShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "CADENA DE PROCESADO",
                color = colors.textPrimary,
                fontFamily = AuraDisplayFontFamily,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = "${engine.activeStages}/${engine.stages.size} activas",
                color = colors.a4Text,
                fontFamily = AuraMonoFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            stages.forEach { (name, active, stageAccent) ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(AuraShapes.InnerCardShape)
                        .background(
                            if (active) stageAccent.copy(alpha = 0.16f) else colors.surfaceSunken,
                            AuraShapes.InnerCardShape
                        )
                        .border(
                            1.dp,
                            if (active) stageAccent.copy(alpha = 0.72f) else colors.outline.copy(alpha = 0.25f),
                            AuraShapes.InnerCardShape
                        )
                        .padding(vertical = 8.dp, horizontal = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(if (active) stageAccent else colors.outline, CircleShape)
                    )
                    Text(
                        text = name,
                        color = if (active) colors.textPrimary else colors.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        AuraLineDivider(thickness = 1.dp, alpha = 0.5f)
    }
}

@Composable
private fun OutputLevelGaugeTile(
    state: EqualizerState,
    telemetry: DiagnosticTelemetry,
    spectrumLevels: FloatArray,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    val rmsAvgDbfs = if (telemetry.isNativeRunning) {
        max(telemetry.rmsL_dBFS, telemetry.rmsR_dBFS)
    } else if (state.motorEnabled && spectrumLevels.isNotEmpty()) {
        val peak = (spectrumLevels.maxOrNull() ?: 0f) / 100f
        if (peak > 0.01f) (-48f + peak * 46f).coerceIn(-60f, -1f) else -60f
    } else {
        -60f
    }
    val norm = ((rmsAvgDbfs + 60f) / 60f).coerceIn(0f, 1f)

    Column(
        modifier = modifier
            .height(166.dp)
            .clip(AuraShapes.CutAltShape)
            .background(colors.surfaceElevated, AuraShapes.CutAltShape)
            .border(1.dp, colors.a3.copy(alpha = 0.42f), AuraShapes.CutAltShape)
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "NIVEL DE SALIDA",
            color = colors.a3Text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.7.sp
        )

        Box(
            modifier = Modifier.size(86.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 7.dp.toPx()
                val inset = stroke * 0.7f
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                drawArc(
                    color = colors.surfaceSunken,
                    startAngle = 140f,
                    sweepAngle = 260f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
                drawArc(
                    brush = Brush.sweepGradient(listOf(colors.a1, colors.a3, colors.a2, colors.a1)),
                    startAngle = 140f,
                    sweepAngle = 260f * norm,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (state.motorEnabled) "%.1f".format(rmsAvgDbfs) else "--",
                    color = colors.textPrimary,
                    fontFamily = AuraMonoFontFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "dBFS",
                    color = colors.textSecondary,
                    fontFamily = AuraMonoFontFamily,
                    fontSize = 10.sp
                )
            }
        }

        Text(
            text = if (telemetry.clippingCount > 0) "Clippings: ${telemetry.clippingCount}" else "Sin recortes",
            color = if (telemetry.clippingCount > 0) colors.danger else colors.positive,
            fontFamily = AuraMonoFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun ActivePresetBentoTile(
    state: EqualizerState,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    Column(
        modifier = modifier
            .height(166.dp)
            .clip(AuraShapes.SquircleTileShape)
            .background(colors.surfaceElevated, AuraShapes.SquircleTileShape)
            .border(1.dp, colors.a2.copy(alpha = 0.42f), AuraShapes.SquircleTileShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "PREAJUSTE ACTIVO",
            color = colors.a2Text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.7.sp
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = state.presetName,
                color = colors.textPrimary,
                fontFamily = AuraDisplayFontFamily,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${state.bands.count { it.enabled }} bandas · ±${state.gainRangeDb.toInt()} dB",
                color = colors.textSecondary,
                fontFamily = AuraMonoFontFamily,
                fontSize = 11.sp
            )
        }
        Row(
            modifier = Modifier
                .clip(AuraShapes.PillShape)
                .background(colors.a4.copy(alpha = 0.16f), AuraShapes.PillShape)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(colors.a4, CircleShape)
            )
            Text(
                text = "Preamp %+.1f dB".format(state.preampDb),
                color = colors.a4Text,
                fontFamily = AuraMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun MetricSquircleRow(
    engine: EngineStatus,
    onOpenRouteDetails: () -> Unit
) {
    val colors = AuraTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MetricSquircleTile(
            label = "MUESTREO",
            value = if (engine.sampleRateHz > 0) "${engine.sampleRateHz} Hz" else "48000 Hz",
            accent = colors.a1Text,
            borderAccent = colors.a1,
            onClick = onOpenRouteDetails,
            modifier = Modifier.weight(1f)
        )
        MetricSquircleTile(
            label = "CANALES",
            value = "${engine.channels.coerceAtLeast(2)} ch",
            accent = colors.a3Text,
            borderAccent = colors.a3,
            onClick = onOpenRouteDetails,
            modifier = Modifier.weight(1f)
        )
        MetricSquircleTile(
            label = "SESIONES",
            value = "${engine.sessions.size}",
            accent = colors.a4Text,
            borderAccent = colors.a4,
            onClick = onOpenRouteDetails,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun MetricSquircleTile(
    label: String,
    value: String,
    accent: Color,
    borderAccent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    Column(
        modifier = modifier
            .clip(AuraShapes.SquircleTileShape)
            .background(colors.surface, AuraShapes.SquircleTileShape)
            .border(1.dp, borderAccent.copy(alpha = 0.35f), AuraShapes.SquircleTileShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            color = colors.textSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp
        )
        Text(
            text = value,
            color = accent,
            fontFamily = AuraMonoFontFamily,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RouteDetailBottomSheet(
    engine: EngineStatus,
    motorEnabled: Boolean,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState()
    val colors = AuraTheme.colors

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = AuraShapes.SheetShape,
        containerColor = colors.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Detalle de Ruta Audible",
                color = colors.textPrimary,
                fontFamily = AuraDisplayFontFamily,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (motorEnabled) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = if (motorEnabled) colors.positive else colors.warning,
                    modifier = Modifier.size(28.dp)
                )
                Column {
                    Text(
                        text = if (motorEnabled) "Motor procesando audio" else "Motor en espera",
                        color = colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Ruta: ${engine.routeLabel} (${engine.outputName ?: "Predeterminada"})",
                        color = colors.textSecondary,
                        fontSize = 13.sp
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AuraShapes.InnerCardShape)
                    .background(colors.surfaceSunken, AuraShapes.InnerCardShape)
                    .border(1.dp, colors.outline.copy(alpha = 0.3f), AuraShapes.InnerCardShape)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "PARÁMETROS TÉCNICOS",
                    color = colors.a1Text,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = "• Frecuencia de muestreo: ${engine.sampleRateHz} Hz",
                    color = colors.textPrimary,
                    fontFamily = AuraMonoFontFamily,
                    fontSize = 13.sp
                )
                Text(
                    text = "• Canales de salida: ${engine.channels}",
                    color = colors.textPrimary,
                    fontFamily = AuraMonoFontFamily,
                    fontSize = 13.sp
                )
                Text(
                    text = "• Sesiones de audio activas: ${engine.sessions.size}",
                    color = colors.textPrimary,
                    fontFamily = AuraMonoFontFamily,
                    fontSize = 13.sp
                )
                Text(
                    text = "• Etapas activas: ${engine.activeStages} de ${engine.stages.size}",
                    color = colors.textPrimary,
                    fontFamily = AuraMonoFontFamily,
                    fontSize = 13.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
