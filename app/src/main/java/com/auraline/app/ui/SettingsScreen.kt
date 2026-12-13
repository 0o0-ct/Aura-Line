package com.auraline.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.auraline.app.R
import com.auraline.app.audio.BootStartup
import com.auraline.app.domain.AuraLineViewModel
import com.auraline.core.domain.AudioOutputDevice
import com.auraline.core.domain.OutputRouteSource
import com.auraline.core.ui.components.AuraCard
import com.auraline.core.ui.components.AuraFilledSlider
import com.auraline.core.ui.components.AuraGlassSurface
import com.auraline.core.ui.components.AuraHaptics
import com.auraline.core.ui.components.AuraLineDivider
import com.auraline.core.ui.components.AuraSliderRow
import com.auraline.core.ui.components.AuraSwitch
import com.auraline.core.ui.components.SectionTitle
import com.auraline.core.ui.components.SelectableChip
import com.auraline.core.ui.components.StatusPill
import com.auraline.core.ui.components.auraLineBorder
import com.auraline.core.ui.components.hapticFeedback
import com.auraline.core.ui.theme.AuraDisplayFontFamily
import com.auraline.core.ui.theme.AuraMonoFontFamily
import com.auraline.core.ui.theme.AuraPalette
import com.auraline.core.ui.theme.AuraPalettes
import com.auraline.core.ui.theme.AuraShapes
import com.auraline.core.ui.theme.AuraTheme
import com.auraline.core.ui.theme.paletteFor
import com.auraline.core.ui.theme.readableOn
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    viewModel: AuraLineViewModel,
    onOpenDiagnostics: () -> Unit = {},
    onConfigureOutputDevice: (AudioOutputDevice) -> Unit = {},
    onRepeatTour: () -> Unit = {}
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    val context = LocalContext.current
    val isExpanded = LocalConfiguration.current.screenWidthDp >= 840
    val mediaProjectionManager =
        context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? android.media.projection.MediaProjectionManager

    fun notifyUser(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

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
            notifyUser("Modo captura activo: reproduce una app compatible para escucharla procesada.")
        } else {
            viewModel.setCaptureMode(false)
            notifyUser("Captura cancelada: el modo captura sigue apagado.")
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
    var previewPalette by remember { mutableStateOf<AuraPalette?>(null) }

    val activePaletteKey = remember(settings.theme.paletteKey) { paletteFor(settings.theme.paletteKey).key }

    val powerManager = context.getSystemService(PowerManager::class.java)
    val batteryExempt = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true

    val audioPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.runAudioCheck() else permissionDenied = true
    }

    val visualIdentityCard: @Composable () -> Unit = {
        AuraCard(modifier = Modifier.fillMaxWidth()) {
            val featuredKeys = listOf(
                "cuadruple_dinamico",
                "frambuesa",
                "ambar_dorado",
                "sol_poniente",
                "azul_electrico",
                "esmeralda_menta"
            )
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
                    color = colors.a1Text,
                    fontFamily = AuraDisplayFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.0.sp
                )
                SelectableChip(
                    text = if (showAllPalettes) stringResource(R.string.st_palette_curated) else stringResource(R.string.st_palette_explore),
                    selected = showAllPalettes,
                    onClick = { haptic(); showAllPalettes = !showAllPalettes }
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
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
                            key(palette.key) {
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
                        }
                        if (rowPalettes.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }

    val liquidGlassAndTourCard: @Composable () -> Unit = {
        AuraCard(modifier = Modifier.fillMaxWidth()) {
            SectionTitle(
                text = stringResource(R.string.st_glass_title),
                trailing = "${settings.glassIntensity}%"
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.st_glass_desc),
                color = colors.textSecondary,
                fontSize = 12.sp
            )
            Spacer(modifier = Modifier.height(10.dp))

            // Escenario de vista previa vivo para Cristal Líquido
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(82.dp)
                    .clip(AuraShapes.InnerCardShape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                colors.a3.copy(alpha = 0.35f),
                                colors.a1.copy(alpha = 0.35f),
                                colors.a2.copy(alpha = 0.35f),
                                colors.a4.copy(alpha = 0.35f)
                            )
                        )
                    )
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                AuraGlassSurface(
                    shape = AuraShapes.FloatingPillShape,
                    accentGlow = colors.accent,
                    glassIntensityOverride = settings.glassIntensity,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Capa flotante AuraLine",
                            color = colors.textPrimary,
                            fontFamily = AuraDisplayFontFamily,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (settings.glassIntensity == 0) "Opaco" else "${settings.glassIntensity}%",
                            color = colors.a1Text,
                            fontFamily = AuraMonoFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            AuraFilledSlider(
                value = settings.glassIntensity.toFloat(),
                valueRange = 0f..100f,
                onValueChange = { viewModel.setGlassIntensity(it.roundToInt()) },
                label = "Intensidad de cristal líquido"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.st_glass_mate),
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = stringResource(R.string.st_glass_liquid),
                    color = colors.a1Text,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            AuraLineDivider(alpha = 0.45f)
            Spacer(modifier = Modifier.height(6.dp))

            SettingSwitch(
                title = stringResource(R.string.st_backdrop_title),
                subtitle = stringResource(R.string.st_backdrop_desc),
                checked = settings.reactiveBackdrop,
                onCheckedChange = { viewModel.setReactiveBackdrop(it) }
            )

            Spacer(modifier = Modifier.height(6.dp))
            OutlinedButton(
                onClick = {
                    haptic()
                    onRepeatTour()
                },
                shape = AuraShapes.PillShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(R.string.st_tour_repeat),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    val bandsResolutionCard: @Composable () -> Unit = {
        AuraCard(modifier = Modifier.fillMaxWidth()) {
            SectionTitle(
                text = stringResource(R.string.st_eq_title),
                trailing = stringResource(R.string.st_bands_count, settings.numBands)
            )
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
    }

    val behaviorCard: @Composable () -> Unit = {
        AuraCard(modifier = Modifier.fillMaxWidth()) {
            SectionTitle(text = stringResource(R.string.st_behavior_title))
            Spacer(modifier = Modifier.height(4.dp))
            SettingSwitch(
                title = stringResource(R.string.st_profiles_title),
                subtitle = if (settings.profilesByOutput) {
                    "Perfil activo: ${engine.outputName ?: engine.routeLabel}"
                } else {
                    "Una sola curva global para todas las salidas"
                },
                checked = settings.profilesByOutput,
                onCheckedChange = {
                    viewModel.setProfilesByOutput(it)
                    notifyUser(
                        if (it) "Perfiles por salida activados: cada salida guarda y carga su curva."
                        else "Perfiles por salida desactivados: la misma curva para todas las salidas."
                    )
                }
            )
            if (settings.profilesByOutput) {
                val tunedBands = state.bands.count { kotlin.math.abs(it.gainDb) > 0.05f }
                Text(
                    text = "Se guardará la curva de ${engine.outputName ?: "esta salida"} " +
                        "($tunedBands banda(s) ajustada(s)). Al cambiar de salida se cargará la suya.",
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }
            SettingSwitch(
                title = "Auto-Protección (limitador)",
                subtitle = if (state.autoPreamp) {
                    "Armada: recorta los picos en el techo sin bajar el volumen medio."
                } else {
                    "Apagada: un Preamp alto puede saturar. El limitador manual sigue aparte."
                },
                checked = state.autoPreamp,
                onCheckedChange = {
                    viewModel.setAutoPreamp(it)
                    notifyUser(
                        if (it) "Auto-Protección activada: limitador armado en todas las cadenas."
                        else "Auto-Protección desactivada: el Preamp alto ya no está limitado."
                    )
                }
            )
            // Indicador visible con lectura de vuelta del efecto (no de la preferencia).
            val limiterConfirmed = engine.limiterActive
            val deviceProtection = !state.modules.limiter && state.outputLimiterCeilingDb < 0f
            val limiterPill = when {
                limiterConfirmed && deviceProtection && !state.autoPreamp -> "Protección del dispositivo"
                limiterConfirmed -> "Limitador activo"
                state.autoPreamp -> "Sin confirmar"
                else -> "Limitador inactivo"
            }
            val limiterDetail = when {
                limiterConfirmed -> "%.1f dBFS · %.0f:1 · %d cadena(s)".format(
                    engine.limiterThresholdDb,
                    engine.limiterRatio,
                    engine.limiterChains
                )
                state.autoPreamp -> "Solicitado; el efecto aún no confirma el limitador."
                else -> "Sin limitador automático; el manual está en Ajustar."
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusPill(
                    text = limiterPill,
                    color = when {
                        limiterConfirmed -> colors.positive
                        state.autoPreamp -> colors.warning
                        else -> colors.textSecondary
                    }
                )
                Text(
                    text = limiterDetail,
                    color = colors.textSecondary,
                    fontSize = 11.sp
                )
            }
            SettingSwitch(
                title = stringResource(R.string.st_haptic_title),
                subtitle = stringResource(R.string.st_haptic_desc),
                checked = settings.hapticFeedback,
                onCheckedChange = {
                    viewModel.setHapticFeedback(it)
                    if (it) {
                        AuraHaptics.vibrate(context, AuraHaptics.Style.TEST)
                        notifyUser("Respuesta háptica activada: deberías sentir dos pulsos.")
                    } else {
                        AuraHaptics.cancel(context)
                        notifyUser("Respuesta háptica desactivada: la app ya no vibrará.")
                    }
                }
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (settings.hapticFeedback) {
                        "Vibración directa del vibrador, perceptible en faders y botones."
                    } else {
                        "Apagada: ningún componente de AuraLine vibrará."
                    },
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = {
                        if (!settings.hapticFeedback) {
                            notifyUser("Activa Respuesta háptica para notar la prueba.")
                        } else {
                            val sent = AuraHaptics.vibrate(context, AuraHaptics.Style.TEST)
                            notifyUser(
                                if (sent) {
                                    "Prueba enviada: dos pulsos. Si no los sientes, revisa " +
                                        "Ajustes > Sonido y vibración > Intensidad de vibración."
                                } else {
                                    "Este dispositivo no expone un vibrador utilizable."
                                }
                            )
                        }
                    },
                    shape = AuraShapes.PillShape,
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Text("Probar vibración", color = colors.a1Text, fontSize = 12.sp)
                }
            }
            var bootSummary by remember { mutableStateOf(BootStartup.summary(context)) }
            LaunchedEffect(settings.autoStart) {
                bootSummary = BootStartup.summary(context)
            }
            SettingSwitch(
                title = stringResource(R.string.st_autostart_title),
                subtitle = stringResource(R.string.st_autostart_desc),
                checked = settings.autoStart,
                onCheckedChange = {
                    viewModel.setAutoStart(it)
                    bootSummary = BootStartup.summary(context)
                    notifyUser(
                        when {
                            !it -> "Inicio automático desactivado."
                            batteryExempt -> "Inicio automático activado: arrancará solo tras reiniciar."
                            else -> "Inicio automático activado. Activa también Protección de " +
                                "batería para que Samsung no lo suspenda."
                        }
                    )
                }
            )
            bootSummary?.let { summary ->
                Text(
                    text = "Último arranque automático: $summary",
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }
            SettingSwitch(
                title = stringResource(R.string.st_capture_title),
                subtitle = stringResource(R.string.st_capture_desc),
                checked = settings.captureMode,
                onCheckedChange = { enabled ->
                    if (enabled) {
                        val mgr = mediaProjectionManager
                        if (mgr != null) {
                            captureLauncher.launch(mgr.createScreenCaptureIntent())
                        } else {
                            notifyUser("Este dispositivo no ofrece captura de audio de otras apps.")
                        }
                    } else {
                        context.stopService(Intent(context, com.auraline.app.audio.CaptureAudioService::class.java))
                        viewModel.setCaptureMode(false)
                        notifyUser("Modo captura detenido.")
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
    }

    val outputAudioCard: @Composable () -> Unit = {
        AuraCard(modifier = Modifier.fillMaxWidth()) {
            SectionTitle(text = "Salida de audio")
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Elige la salida para el motor propio de AuraLine y confirma si Oboe controla el stream.",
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
                        if (device.isActiveRoute) append(" · ruta activa")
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
                            Text("Cambiar tipo", color = colors.a1Text)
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
                    text = "La salida guardada no está conectada. AuraLine la conservará hasta que se reconecte.",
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
    }

    val batteryAndCheckAndDiagCards: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
                        TextButton(
                            onClick = {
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
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.st_configure), color = colors.a1Text)
                        }
                    }
                }
            }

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
                    fontFamily = AuraMonoFontFamily,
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

                Button(
                    onClick = {
                        permissionDenied = false
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) viewModel.runAudioCheck() else audioPermission.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    enabled = !checking,
                    shape = AuraShapes.PillShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = colors.onAccent,
                        disabledContainerColor = colors.surfaceSunken,
                        disabledContentColor = colors.textSecondary
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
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
                            fontFamily = AuraMonoFontFamily,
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
                        fontFamily = AuraMonoFontFamily,
                        fontSize = 11.sp
                    )
                }
            }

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
                    fontFamily = AuraMonoFontFamily,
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
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.a2,
                        contentColor = colors.onA2
                    ),
                    shape = AuraShapes.PillShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text(
                        text = stringResource(R.string.set_diag_open),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = LocalHeaderHeight.current + 12.dp, bottom = LocalBottomBarHeight.current + 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (isExpanded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    visualIdentityCard()
                    liquidGlassAndTourCard()
                    bandsResolutionCard()
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    behaviorCard()
                    outputAudioCard()
                    batteryAndCheckAndDiagCards()
                }
            }
        } else {
            visualIdentityCard()
            liquidGlassAndTourCard()
            bandsResolutionCard()
            behaviorCard()
            outputAudioCard()
            batteryAndCheckAndDiagCards()
        }

        Text(
            text = stringResource(
                R.string.st_version_status,
                engine.sampleRateHz,
                stringResource(if (engine.globalScope) R.string.st_global else R.string.st_no_chain)
            ),
            color = colors.textSecondary,
            fontFamily = AuraMonoFontFamily,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 4.dp)
        )
    }

    previewPalette?.let { palette ->
        AlertDialog(
            onDismissRequest = { previewPalette = null },
            containerColor = colors.surfaceElevated,
            title = {
                Text(
                    text = palette.label,
                    color = colors.textPrimary,
                    fontFamily = AuraDisplayFontFamily,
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
                            .clip(AuraShapes.InnerCardShape)
                    ) {
                        palette.colors.forEach { swatch ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(swatch)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.setPalette(palette.key, palette.accent.toArgb())
                        previewPalette = null
                    },
                    shape = AuraShapes.PillShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = readableOn(palette.accent)
                    )
                ) {
                    Text(stringResource(R.string.st_apply), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { previewPalette = null }) {
                    Text(stringResource(R.string.st_cancel), color = colors.textSecondary)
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
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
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
    val shape = AuraShapes.InnerCardShape
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) colors.accent.copy(alpha = 0.14f) else colors.surfaceSunken, shape)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) colors.accent else colors.outline.copy(alpha = 0.25f),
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
    palette: AuraPalette,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    val shape = AuraShapes.InnerCardShape

    Column(
        modifier = modifier
            .height(94.dp)
            .clip(shape)
            .background(if (selected) colors.surfaceElevated else colors.surfaceSunken, shape)
            .then(
                if (selected) Modifier.auraLineBorder(width = 1.6.dp, shape = shape)
                else Modifier.border(1.dp, colors.outline.copy(alpha = 0.3f), shape)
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
                text = palette.label,
                color = if (selected) colors.textPrimary else colors.textSecondary,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Box(modifier = Modifier.size(7.dp).background(palette.a1, CircleShape))
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .clip(AuraShapes.MeterShape)
                .border(0.5.dp, colors.outline.copy(alpha = 0.25f), AuraShapes.MeterShape)
        ) {
            palette.colors.forEach { swatch ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(swatch)
                )
            }
        }
    }
}
