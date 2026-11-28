package com.auraline.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PowerSettingsNew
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.auraline.app.domain.AuraLineViewModel
import com.auraline.core.audio.AuraLineSpectrum
import com.auraline.core.domain.AudioRoute
import com.auraline.core.domain.EngineStatus
import com.auraline.core.domain.EqualizerState
import com.auraline.core.ui.components.AuraABButton
import com.auraline.core.ui.components.AuraDepth
import com.auraline.core.ui.components.AuraLiveResponseView
import com.auraline.core.ui.components.AuraSurface
import com.auraline.core.ui.components.AuraSwitch
import com.auraline.core.ui.components.hapticFeedback
import com.auraline.core.ui.theme.AuraTheme

/**
 * Destino "Ahora": resumen visual inmediato y control directo del instrumento de audio.
 * Criterio de 3 segundos: ver si el motor procesa, sobre qué ruta, la curva compacta y el perfil activo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AhoraScreen(viewModel: AuraLineViewModel) {
    val state by viewModel.state.collectAsState()
    val engine by viewModel.engine.collectAsState()
    val haptic = hapticFeedback()
    val context = LocalContext.current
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
            .padding(top = LocalHeaderHeight.current + 12.dp, bottom = LocalBottomBarHeight.current + 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Tarjeta a ancho completo de estado del motor
        EngineStatusCard(
            state = state,
            engine = engine,
            onToggleMotor = { viewModel.toggleMotor(it) },
            onOpenRouteDetails = { showRouteDetail = true }
        )

        // 2. Tira de Ruta de Señal: Fuente -> AuraLine -> Salida
        SignalRouteStrip(
            engine = engine,
            motorEnabled = state.motorEnabled,
            onClick = {
                haptic()
                showRouteDetail = true
            }
        )

        // 3. Respuesta en frecuencia real compacta con espectro en vivo
        CompactResponseCard(
            state = state,
            engine = engine,
            hasAudioPermission = hasAudioPermission,
            onRequestAudioPermission = {
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            },
            onToggleBypass = { viewModel.setBypass(!state.bypass) }
        )

        // 4. Perfil y Preset activo
        ActiveProfileCard(state = state)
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
private fun EngineStatusCard(
    state: EqualizerState,
    engine: EngineStatus,
    onToggleMotor: (Boolean) -> Unit,
    onOpenRouteDetails: () -> Unit
) {
    val colors = AuraTheme.colors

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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(
                                if (state.motorEnabled) colors.accent.copy(alpha = 0.2f) else colors.surfaceElevated
                            )
                            .border(
                                1.dp,
                                if (state.motorEnabled) colors.accent else colors.outline,
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = null,
                            tint = if (state.motorEnabled) colors.accent else colors.textSecondary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Column {
                        Text(
                            text = if (state.motorEnabled) "MOTOR AUDIBLE ACTIVO" else "MOTOR EN ESPERA",
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = if (state.motorEnabled) "Procesando salida en tiempo real" else "Usa el interruptor superior para activar",
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // Datos de audio sin rodeos ni párrafos
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.neumorphicCavity)
                    .clickable { onOpenRouteDetails() }
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "RUTA AUDIBLE: ${engine.routeLabel.uppercase()}",
                        color = colors.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = buildString {
                            append(engine.outputName ?: "Dispositivo principal")
                            if (engine.sampleRateHz > 0) {
                                append(" · ").append(engine.sampleRateHz).append(" Hz")
                            }
                            if (engine.channels > 0) {
                                append(" · ").append(engine.channels).append(" ch")
                            }
                        },
                        color = colors.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Ver detalles",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun SignalRouteStrip(
    engine: EngineStatus,
    motorEnabled: Boolean,
    onClick: () -> Unit
) {
    val colors = AuraTheme.colors
    val activeColor = if (motorEnabled) colors.positive else colors.textSecondary

    AuraSurface(
        depth = AuraDepth.Surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RouteStepNode("Fuente", activeColor)
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(16.dp)
            )
            RouteStepNode("AuraLine", if (motorEnabled) colors.accent else colors.textSecondary)
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(16.dp)
            )
            RouteStepNode(engine.routeLabel, activeColor)
        }
    }
}

@Composable
private fun RouteStepNode(label: String, color: Color) {
    val colors = AuraTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape)
        )
        Text(
            text = label,
            color = colors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun CompactResponseCard(
    state: EqualizerState,
    engine: EngineStatus,
    hasAudioPermission: Boolean,
    onRequestAudioPermission: () -> Unit,
    onToggleBypass: () -> Unit
) {
    val colors = AuraTheme.colors
    val spectrumAvailable by AuraLineSpectrum.available.collectAsState()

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
                Text(
                    text = "RESPUESTA EN TIEMPO REAL",
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                AuraABButton(
                    active = state.bypass,
                    onToggle = { onToggleBypass() },
                    compact = true
                )
            }

            if (!hasAudioPermission) {
                Text(
                    text = "Permite el micrófono para visualizar el espectro de audio.",
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable(onClick = onRequestAudioPermission)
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
                    .height(210.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.neumorphicCavity)
                    .border(1.dp, colors.outline.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
            ) {
                AuraLiveResponseView(
                    state = state,
                    sampleRateHz = if (engine.sampleRateHz > 0) engine.sampleRateHz.toFloat() else 48_000f,
                    isBluetooth = engine.route == AudioRoute.BLUETOOTH,
                    spectrumEnabled = hasAudioPermission && spectrumAvailable,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}


@Composable
private fun ActiveProfileCard(state: EqualizerState) {
    val colors = AuraTheme.colors

    AuraSurface(
        depth = AuraDepth.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "PREAJUSTE ACTIVO",
                color = colors.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.presetName,
                    color = colors.accent,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${state.bands.count { it.enabled }} bandas activas",
                    color = colors.textSecondary,
                    fontSize = 12.sp
                )
            }
        }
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
        containerColor = colors.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Detalle de Ruta Audible",
                color = colors.textPrimary,
                fontSize = 20.sp,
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
                        text = if (motorEnabled) "Motor procesando audio" else "Motor detenido",
                        color = colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Ruta: ${engine.routeLabel} (${engine.outputName ?: "Defecto"})",
                        color = colors.textSecondary,
                        fontSize = 13.sp
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.neumorphicCavity)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "PARÁMETROS TÉCNICOS",
                    color = colors.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = "• Frecuencia de muestreo: ${engine.sampleRateHz} Hz",
                    color = colors.textPrimary,
                    fontSize = 13.sp
                )
                Text(
                    text = "• Canales de salida: ${engine.channels}",
                    color = colors.textPrimary,
                    fontSize = 13.sp
                )
                Text(
                    text = "• Sesiones de audio activas: ${engine.sessions.size}",
                    color = colors.textPrimary,
                    fontSize = 13.sp
                )
                Text(
                    text = "• Etapas activas: ${engine.activeStages} de ${engine.stages.size}",
                    color = colors.textPrimary,
                    fontSize = 13.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
