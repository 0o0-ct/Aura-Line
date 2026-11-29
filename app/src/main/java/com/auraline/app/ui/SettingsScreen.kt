package com.auraline.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.auraline.app.R
import com.auraline.app.domain.AuraLineViewModel
import com.auraline.core.domain.AudioOutputDevice
import com.auraline.core.domain.OutputRouteSource
import com.auraline.core.ui.components.AuraCard
import com.auraline.core.ui.components.AuraSliderRow
import com.auraline.core.ui.components.AuraSwitch
import com.auraline.core.ui.components.SelectableChip
import com.auraline.core.ui.components.SectionTitle
import com.auraline.core.ui.components.StatusPill
import com.auraline.core.ui.components.hapticFeedback
import com.auraline.core.ui.components.neumorphicConvex
import com.auraline.core.ui.components.neumorphicConcave
import com.auraline.core.ui.theme.AuraPalettes
import com.auraline.core.ui.theme.AuraTheme

@Composable
fun SettingsScreen(
    viewModel: AuraLineViewModel,
    onOpenDiagnostics: () -> Unit = {},
    onConfigureOutputDevice: (AudioOutputDevice) -> Unit = {}
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    val context = LocalContext.current
    val activity = context as? Activity
    val mediaProjectionManager =
        context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? android.media.projection.MediaProjectionManager
    val captureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val dataIntent = result.data
            val intent = Intent(context, com.auraline.app.audio.CaptureAudioService::class.java).apply {
                putExtra(com.auraline.app.audio.CaptureAudioService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(com.auraline.app.audio.CaptureAudioService.EXTRA_DATA, dataIntent)
            }
            ContextCompat.startForegroundService(context, intent)
            viewModel.setCaptureMode(true)
        } else {
            viewModel.setCaptureMode(false)
        }
    }
    val settings by viewModel.settings.collectAsState()
    val state by viewModel.state.collectAsState()
    val engine by viewModel.engine.collectAsState()
    val outputDevices by viewModel.outputDevices.collectAsState()
    val checking by viewModel.checking.collectAsState()
    val checkResult by viewModel.checkResult.collectAsState()

    var permissionDenied by remember { mutableStateOf(false) }
    var showAllPalettes by remember { mutableStateOf(false) }
    var previewPalette by remember { mutableStateOf<com.auraline.core.ui.theme.AuraPalette?>(null) }

    val powerManager = context.getSystemService(PowerManager::class.java)
    val batteryExempt = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true

    val audioPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.runAudioCheck()
        } else {
            permissionDenied = true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = LocalHeaderHeight.current + 12.dp, bottom = LocalBottomBarHeight.current + 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // APARIENCIA: solo preferencias de presentación en esta pestaña.
        // (El perfil de uso vive en Tono y los módulos de audio en Ecualizador.)

        // Paleta curada con acceso opcional a las 30 variantes existentes.
        AuraCard(modifier = Modifier.fillMaxWidth()) {
            val featuredKeys = listOf("p25", "p20", "p1", "p9", "p15", "p4")
            val visiblePalettes = if (showAllPalettes) {
                AuraPalettes
            } else {
                featuredKeys.mapNotNull { key -> AuraPalettes.firstOrNull { it.key == key } }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.st_visual_identity),
                    color = colors.textSecondary.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                )
                SelectableChip(
                    text = if (showAllPalettes) stringResource(R.string.st_palette_curated) else stringResource(R.string.st_palette_explore),
                    selected = showAllPalettes,
                    onClick = { showAllPalettes = !showAllPalettes }
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.st_palette_desc),
                color = colors.textSecondary,
                fontSize = 12.sp
            )
            Spacer(modifier = Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                visiblePalettes.chunked(2).forEach { rowPalettes ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowPalettes.forEach { palette ->
                            PalettePreviewCard(
                                palette = palette,
                                selected = settings.theme.paletteKey == palette.key,
                                onClick = {
                                    haptic()
                                    previewPalette = palette
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (rowPalettes.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // Resolución de bandas
        AuraCard(modifier = Modifier.fillMaxWidth()) {
            SectionTitle(text = stringResource(R.string.st_eq_title), trailing = stringResource(R.string.st_bands_count, settings.numBands))
            Spacer(modifier = Modifier.height(6.dp))
            AuraSliderRow(
                label = stringResource(R.string.st_band_resolution),
                valueText = stringResource(R.string.st_bands_count, settings.numBands),
                value = settings.numBands.toFloat(),
                valueRange = 20f..25f,
                onValueChange = { viewModel.setNumBands(it.toInt()) }
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.st_bands_hint),
                color = colors.textSecondary,
                fontSize = 11.sp
            )
        }

        // Comportamiento del sistema
        AuraCard(modifier = Modifier.fillMaxWidth()) {
            SectionTitle(text = stringResource(R.string.st_behavior_title))
            Spacer(modifier = Modifier.height(4.dp))
            SettingSwitch(
                title = stringResource(R.string.st_profiles_title),
                subtitle = stringResource(R.string.st_profiles_desc),
                checked = settings.profilesByOutput,
                onCheckedChange = { viewModel.setProfilesByOutput(it) }
            )
            SettingSwitch(
                title = "AutoPreamp / Headroom automático",
                subtitle = "Atenúa automáticamente para evitar clipping cuando subes los faders. Desactívalo si quieres el nivel real sin reducción automática.",
                checked = state.autoPreamp,
                onCheckedChange = { viewModel.setAutoPreamp(it) }
            )
            SettingSwitch(
                title = stringResource(R.string.st_haptic_title),
                subtitle = stringResource(R.string.st_haptic_desc),
                checked = settings.hapticFeedback,
                onCheckedChange = { viewModel.setHapticFeedback(it) }
            )
            SettingSwitch(
                title = stringResource(R.string.st_autostart_title),
                subtitle = stringResource(R.string.st_autostart_desc),
                checked = settings.autoStart,
                onCheckedChange = { viewModel.setAutoStart(it) }
            )
            SettingSwitch(
                title = stringResource(R.string.st_capture_title),
                subtitle = stringResource(R.string.st_capture_desc),
                checked = settings.captureMode,
                onCheckedChange = { enabled ->
                    if (enabled) {
                        val mgr = mediaProjectionManager
                        if (mgr != null) {
                            captureLauncher.launch(mgr.createScreenCaptureIntent())
                        }
                    } else {
                        context.stopService(Intent(context, com.auraline.app.audio.CaptureAudioService::class.java))
                        viewModel.setCaptureMode(false)
                    }
                }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.st_capture_warning),
                color = colors.warning,
                fontSize = 11.sp
            )
        }

        // Salida de audio
        AuraCard(modifier = Modifier.fillMaxWidth()) {
            SectionTitle(text = "Salida de audio")
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Elige la salida para el motor propio de AuraLine. Las apps externas siguen la ruta del sistema; aquí se indica si Oboe confirma su stream o si la ruta es una consulta o estimación.",
                color = colors.textSecondary,
                fontSize = 12.sp
            )
            Spacer(modifier = Modifier.height(10.dp))

            OutputDeviceRow(
                title = "Predeterminada del sistema",
                subtitle = when (engine.outputRouteSource) {
                    OutputRouteSource.CONFIRMADA_OBOE -> "Ruta activa confirmada por Oboe: ${engine.routeLabel}"
                    OutputRouteSource.CONSULTA_SISTEMA -> "Ruta consultada al sistema: ${engine.routeLabel}"
                    OutputRouteSource.ESTIMADA_PRIORIDAD,
                    OutputRouteSource.SELECCION_USUARIO -> "Ruta activa: ${engine.routeLabel}"
                    null -> "Ruta activa no identificada: ${engine.routeLabel}"
                },
                selected = settings.selectedOutputDeviceId == 0,
                active = settings.selectedOutputDeviceId == 0 && engine.outputRouteConfirmed,
                onClick = { viewModel.setSelectedOutputDevice(0) }
            )

            outputDevices.forEach { device ->
                Spacer(modifier = Modifier.height(8.dp))
                OutputDeviceRow(
                    title = device.displayName,
                    subtitle = buildString {
                        append(device.typeLabel)
                        if (device.isActiveRoute) append(" · ruta activa confirmada")
                        if (device.isSelected) append(" · seleccionada")
                        append(" · ${device.kind.label}")
                    },
                    selected = device.isSelected,
                    active = device.isActiveRoute,
                    onClick = { viewModel.setSelectedOutputDevice(device.id) }
                )
                if (!device.isBuiltInSpeaker) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { onConfigureOutputDevice(device) }) {
                            Text("Cambiar tipo", color = colors.accent)
                        }
                        TextButton(onClick = { viewModel.forgetOutputDeviceKind(device.stableKey) }) {
                            Text("Olvidar", color = colors.textSecondary)
                        }
                    }
                }
            }

            if (settings.selectedOutputDeviceId != 0 && outputDevices.none { it.id == settings.selectedOutputDeviceId }) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "La salida guardada no está conectada. AuraLine conservará la preferencia y usará la salida predeterminada hasta que se reconecte.",
                    color = colors.warning,
                    fontSize = 11.sp
                )
            }

            if (engine.outputSelectionMessage.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = engine.outputSelectionMessage,
                    color = if (engine.outputSelectionApplied) colors.textSecondary else colors.warning,
                    fontSize = 11.sp
                )
            }
        }

        // Protección de batería
        AuraCard(modifier = Modifier.fillMaxWidth()) {
            SectionTitle(text = stringResource(R.string.st_background_title))
            Text(
                text = stringResource(R.string.st_background_desc),
                color = colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 8.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(
                    text = if (batteryExempt) stringResource(R.string.st_battery_protected) else stringResource(R.string.st_battery_unprotected),
                    color = if (batteryExempt) colors.positive else colors.warning
                )
                if (!batteryExempt) {
                    TextButton(onClick = {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        val success = runCatching { context.startActivity(intent) }.isSuccess
                        if (!success) {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }.onFailure {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    })
                                }
                            }
                        }
                    }) {
                        Text(stringResource(R.string.st_configure), color = colors.accent)
                    }
                }
            }
        }

        // Comprobación acústica: parámetros reales del motor, no párrafos descriptivos
        AuraCard(modifier = Modifier.fillMaxWidth()) {
            SectionTitle(
                text = stringResource(R.string.set_check_title),
                trailing = engine.routeLabel
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.eq_engine_route, engine.routeLabel),
                color = colors.textPrimary,
                fontSize = 13.sp
            )
            Text(
                text = stringResource(
                    R.string.eq_engine_format,
                    engine.sampleRateHz,
                    engine.channels,
                    engine.sessions.size
                ),
                color = colors.textSecondary,
                fontSize = 12.sp
            )
            Text(
                text = stringResource(R.string.set_check_intro),
                color = colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            Text(
                text = stringResource(R.string.set_check_requirements),
                color = colors.textSecondary,
                fontSize = 11.sp,
                modifier = Modifier.padding(bottom = 10.dp)
            )

            // Botón estilo Apple Pill
            Button(
                onClick = {
                    permissionDenied = false
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        viewModel.runAudioCheck()
                    } else {
                        audioPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                enabled = !checking,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.background,
                    disabledContainerColor = colors.surfaceElevated,
                    disabledContentColor = colors.textSecondary
                ),
                modifier = Modifier.height(44.dp)
            ) {
                Text(
                    text = stringResource(if (checking) R.string.set_check_measuring else R.string.set_check_button),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.set_check_auto),
                        color = colors.textPrimary,
                        fontSize = 14.sp
                    )
                    Text(
                        text = stringResource(R.string.set_check_auto_desc),
                        color = colors.textSecondary,
                        fontSize = 11.sp
                    )
                }
                AuraSwitch(
                    checked = settings.autoCheck,
                    onCheckedChange = { viewModel.setAutoCheck(it) }
                )
            }

            if (permissionDenied) {
                Text(
                    text = stringResource(R.string.set_check_no_permission),
                    color = colors.warning,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            checkResult?.let { result ->
                Spacer(modifier = Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(
                        text = stringResource(if (result.passed) R.string.set_verified else R.string.set_no_change),
                        color = if (result.passed) colors.positive else colors.warning
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = stringResource(R.string.set_result_delta, result.deltaDb),
                        color = colors.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = result.message,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
                Text(
                    text = stringResource(
                        R.string.set_result_reference,
                        result.referenceDb,
                        result.processedDb
                    ),
                    color = colors.textSecondary,
                    fontSize = 11.sp
                )
            }
        }

        // Diagnóstico e Informe del Sistema
        AuraCard(modifier = Modifier.fillMaxWidth()) {
            SectionTitle(text = stringResource(R.string.set_diag_title))
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(
                    R.string.eq_engine_stages_count,
                    engine.activeStages,
                    engine.stages.size
                ),
                color = colors.textPrimary,
                fontSize = 13.sp
            )
            Text(
                text = stringResource(R.string.set_diag_desc),
                color = colors.textSecondary,
                fontSize = 11.sp
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onOpenDiagnostics,
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
            ) {
                Text(
                    text = stringResource(R.string.set_diag_open),
                    color = colors.onAccent,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }

        Text(
            text = stringResource(
                R.string.st_version_status,
                engine.sampleRateHz,
                stringResource(if (engine.globalScope) R.string.st_global else R.string.st_no_chain)
            ),
            color = colors.textSecondary,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 4.dp)
        )

        Spacer(modifier = Modifier.height(96.dp))
    }

    previewPalette?.let { palette ->
        AlertDialog(
            onDismissRequest = { previewPalette = null },
            containerColor = colors.surfaceElevated,
            title = {
                Text(
                    text = palette.label,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.st_palette_preview_desc),
                        color = colors.textSecondary,
                        fontSize = 13.sp
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clip(RoundedCornerShape(16.dp))
                    ) {
                        palette.colors.forEach { color ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(color)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.setPalette(palette.key, palette.accent.value.toInt())
                        previewPalette = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = com.auraline.core.ui.theme.readableOn(palette.accent)
                    )
                ) {
                    Text(stringResource(R.string.st_apply), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { previewPalette = null }) {
                    Text(stringResource(R.string.st_cancel), color = colors.accent)
                }
            }
        )
    }
}

@Composable
fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = AuraTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(text = subtitle, color = colors.textSecondary, fontSize = 11.sp)
        }
        AuraSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }

}

@Composable
private fun OutputDeviceRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    active: Boolean,
    onClick: () -> Unit
) {
    val colors = AuraTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) colors.accent.copy(alpha = 0.10f) else colors.surfaceElevated.copy(alpha = 0.35f))
            .border(
                width = if (selected) 1.dp else 0.5.dp,
                color = if (selected) colors.accent.copy(alpha = 0.55f) else colors.outline.copy(alpha = 0.25f),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(text = subtitle, color = colors.textSecondary, fontSize = 11.sp)
        }
        if (active) {
            StatusPill(text = "Activa", color = colors.positive)
            Spacer(modifier = Modifier.width(8.dp))
        }
        Box(
            modifier = Modifier
                .size(18.dp)
                .border(1.5.dp, if (selected) colors.accent else colors.outline, CircleShape)
                .padding(3.dp)
        ) {
            if (selected) Box(Modifier.fillMaxSize().background(colors.accent, CircleShape))
        }
    }
}

@Composable
private fun PalettePreviewCard(
    palette: com.auraline.core.ui.theme.AuraPalette,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    val shape = RoundedCornerShape(18.dp)

    Column(
        modifier = modifier
            .height(94.dp)
            .then(
                if (selected) Modifier.neumorphicConcave(
                    radius = 18.dp,
                    shadowColor = colors.neumorphicCavity,
                    highlightColor = colors.accent.copy(alpha = 0.45f),
                    elevation = 3.dp
                ) else Modifier.neumorphicConvex(
                    radius = 18.dp,
                    shadowColor = colors.neumorphicShadow,
                    highlightColor = colors.neumorphicHighlight,
                    elevation = 3.dp
                )
            )
            .background(if (selected) colors.surfaceElevated else colors.surface, shape)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) colors.accent else colors.outline.copy(alpha = 0.25f),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = palette.label.substringAfter(": ").ifBlank { palette.label },
                color = if (selected) colors.accent else colors.textPrimary,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Box(modifier = Modifier.size(7.dp).background(colors.accent, CircleShape))
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .clip(RoundedCornerShape(10.dp))
                .border(0.5.dp, colors.outline.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
        ) {
            palette.colors.forEach { color ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(color)
                )
            }
        }
    }
}
