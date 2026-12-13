package com.auraline.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.auraline.app.audio.AudioForegroundService
import com.auraline.app.audio.BootReceiver
import com.auraline.app.domain.AuraLineViewModel
import com.auraline.core.domain.EngineStatus
import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.OutputDeviceKind
import com.auraline.core.ui.components.AuraBackdrop
import com.auraline.core.ui.components.AuraGlassSurface
import com.auraline.core.ui.components.AuraLineDivider
import com.auraline.core.ui.components.AuraStatus
import com.auraline.core.ui.components.AuraStatusPill
import com.auraline.core.ui.components.AuraStatusState
import com.auraline.core.ui.components.AuraSwitch
import com.auraline.core.ui.components.LocalHapticsEnabled
import com.auraline.core.ui.components.LocalPowered
import com.auraline.core.ui.components.hapticFeedback
import com.auraline.core.ui.icons.AhoraIcon
import com.auraline.core.ui.icons.AjustarIcon
import com.auraline.core.ui.icons.PerfilesIcon
import com.auraline.core.ui.icons.SettingsGearIcon
import com.auraline.core.ui.icons.SonidoIcon
import com.auraline.core.ui.theme.AuraDisplayFontFamily
import com.auraline.core.ui.theme.AuraLineTheme
import com.auraline.core.ui.theme.AuraMonoFontFamily
import com.auraline.core.ui.theme.AuraShapes
import com.auraline.core.ui.theme.AuraTheme
import com.auraline.core.ui.theme.readableOn
import kotlin.math.hypot
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

private data class Destination(
    val index: Int,
    val label: String
)

private val destinations = listOf(
    Destination(0, "Ahora"),
    Destination(1, "Ajustar"),
    Destination(2, "Sonido"),
    Destination(3, "Perfiles")
)

private val ExpandedWidth = 600.dp
private val MaxContentWidth = 1040.dp

val LocalHeaderHeight = androidx.compose.runtime.compositionLocalOf { 132.dp }
val LocalBottomBarHeight = androidx.compose.runtime.compositionLocalOf { 108.dp }

@Composable
fun AuraLineApp(viewModel: AuraLineViewModel) {
    val configuration = LocalConfiguration.current
    val expanded = configuration.screenWidthDp.dp >= ExpandedWidth
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(132.dp) }
    var dockHeight by remember { mutableStateOf(108.dp) }

    val state by viewModel.state.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val engine by viewModel.engine.collectAsState()
    val outputDevices by viewModel.outputDevices.collectAsState()
    val pendingDeviceKindPrompt by viewModel.pendingDeviceKindPrompt.collectAsState()

    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(Unit) {
        (context as? Activity)?.let { FaderJankMonitor.install(it) }
        onDispose { }
    }

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // Avisos de comportamiento (perfil guardado/cargado, etc.) como snackbar: el cambio
    // de salida se percibe aunque el usuario no esté mirando los faders.
    LaunchedEffect(viewModel) {
        viewModel.notices.collect { message -> snackbar.showSnackbar(message) }
    }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var fadersFullscreen by rememberSaveable { mutableStateOf(false) }
    var autoChecked by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    var editingOutputDeviceKey by remember { mutableStateOf<String?>(null) }
    var tourStep by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(state.motorEnabled) {
        if (state.motorEnabled) {
            runCatching { AudioForegroundService.start(context) }
        } else {
            runCatching { AudioForegroundService.stop(context) }
        }
    }

    // El receptor de arranque queda siempre habilitado en el manifest y decide leyendo
    // la preferencia en onReceive. Así una reinstalación no pierde el inicio automático.
    LaunchedEffect(Unit) {
        BootReceiver.setEnabled(context, true)
    }

    LaunchedEffect(state.motorEnabled, settings.autoCheck) {
        if (!state.motorEnabled || !settings.autoCheck || autoChecked) return@LaunchedEffect
        autoChecked = true
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.runAudioCheck()
            viewModel.setAutoCheck(false)
        }
    }

    DisposableEffect(activity, fadersFullscreen) {
        if (activity == null || !fadersFullscreen) {
            onDispose { }
        } else {
            val previousOrientation = activity.requestedOrientation
            val insetsController = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                insetsController.show(WindowInsetsCompat.Type.systemBars())
                activity.requestedOrientation = previousOrientation
            }
        }
    }

    BackHandler(enabled = tab != 0 || showSettings || showDiagnostics) {
        when {
            showDiagnostics -> showDiagnostics = false
            showSettings -> showSettings = false
            else -> tab = 0
        }
    }

    BackHandler(enabled = fadersFullscreen) {
        fadersFullscreen = false
    }

    val activeSection = if (showSettings || showDiagnostics) 0 else tab

    AuraLineTheme(
        paletteKey = settings.theme.paletteKey,
        darkTheme = true,
        sectionIndex = activeSection,
        glassIntensity = settings.glassIntensity
    ) {
        val colors = AuraTheme.colors
        val haptic = hapticFeedback()

        // Onda expansiva al cambiar de paleta
        var lastPaletteKey by remember { mutableStateOf(settings.theme.paletteKey) }
        var rippleTrigger by remember { mutableIntStateOf(0) }
        LaunchedEffect(settings.theme.paletteKey) {
            if (settings.theme.paletteKey != lastPaletteKey) {
                lastPaletteKey = settings.theme.paletteKey
                rippleTrigger++
            }
        }

        CompositionLocalProvider(
            LocalHapticsEnabled provides settings.hapticFeedback,
            LocalPowered provides state.motorEnabled,
            LocalHeaderHeight provides headerHeight,
            LocalBottomBarHeight provides if (expanded) 16.dp else dockHeight
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.background)
            ) {
                // Fondo ambiental reactivo al espectro
                AuraBackdrop(enabled = settings.reactiveBackdrop)

                Scaffold(
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    snackbarHost = { SnackbarHost(snackbar) }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (expanded && !showSettings && !showDiagnostics && !fadersFullscreen) {
                            SideRail(
                                selected = tab,
                                onSelect = { index ->
                                    haptic()
                                    tab = index
                                },
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .padding(top = (headerHeight * 0.45f).coerceAtLeast(16.dp))
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .then(
                                        if (fadersFullscreen) Modifier.fillMaxWidth()
                                        else Modifier.widthIn(max = MaxContentWidth)
                                    )
                            ) {
                                when {
                                    showDiagnostics -> DiagnosticsScreen(
                                        viewModel = viewModel,
                                        onBack = { showDiagnostics = false }
                                    )
                                    showSettings -> SettingsScreen(
                                        viewModel = viewModel,
                                        onOpenDiagnostics = { showDiagnostics = true },
                                        onConfigureOutputDevice = { device ->
                                            editingOutputDeviceKey = device.stableKey
                                        },
                                        onRepeatTour = {
                                            tourStep = 0
                                            viewModel.setHasCompletedTour(false)
                                            showSettings = false
                                        }
                                    )
                                    else -> when (tab) {
                                        0 -> AhoraScreen(viewModel = viewModel)
                                        1 -> AdjustScreen(
                                            viewModel = viewModel,
                                            fadersFullscreen = fadersFullscreen,
                                            onToggleFadersFullscreen = {
                                                fadersFullscreen = !fadersFullscreen
                                            }
                                        )
                                        2 -> SonidoScreen(viewModel = viewModel)
                                        else -> PerfilesScreen(viewModel = viewModel)
                                    }
                                }
                            }
                        }
                    }
                }

                if (!fadersFullscreen) {
                    ExpressiveHeader(
                        title = when {
                            showDiagnostics -> "Diagnóstico"
                            showSettings -> "Ajustes"
                            else -> destinations[tab].label
                        },
                        sectionIndex = activeSection,
                        state = state,
                        engine = engine,
                        showSettings = showSettings,
                        onOpenSettings = {
                            haptic()
                            if (showDiagnostics) showDiagnostics = false
                            showSettings = !showSettings
                        },
                        onMotorChanged = { enabled ->
                            viewModel.toggleMotor(enabled)
                            scope.launch {
                                snackbar.showSnackbar(
                                    if (enabled) "Motor de audio encendido" else "Motor de audio apagado"
                                )
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .onGloballyPositioned { coords ->
                                with(density) { headerHeight = coords.size.height.toDp() }
                            }
                    )
                }

                if (!expanded && !showSettings && !showDiagnostics && !fadersFullscreen) {
                    FloatingDock(
                        selected = tab,
                        onSelect = { index ->
                            haptic()
                            tab = index
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .onGloballyPositioned { coords ->
                                with(density) { dockHeight = coords.size.height.toDp() }
                            }
                    )
                }

                val editingDevice = editingOutputDeviceKey?.let { key ->
                    outputDevices.firstOrNull { it.stableKey == key }
                }
                val pendingDevice = pendingDeviceKindPrompt?.let { prompt ->
                    outputDevices.firstOrNull { it.stableKey == prompt.deviceKey }
                }
                val sheetDevice = editingDevice ?: pendingDevice
                if (sheetDevice != null) {
                    val isOnboardingPrompt = editingDevice == null
                    OutputDeviceKindSheet(
                        deviceName = sheetDevice.displayName,
                        selectedKind = sheetDevice.kind,
                        suggestedKind = if (isOnboardingPrompt) pendingDeviceKindPrompt?.suggestedKind else null,
                        allowForget = !isOnboardingPrompt,
                        onSelect = { kind ->
                            viewModel.setOutputDeviceKind(sheetDevice.stableKey, kind)
                            editingOutputDeviceKey = null
                        },
                        onForget = {
                            viewModel.forgetOutputDeviceKind(sheetDevice.stableKey)
                            editingOutputDeviceKey = null
                        },
                        onDismiss = {
                            if (isOnboardingPrompt) {
                                viewModel.setOutputDeviceKind(sheetDevice.stableKey, OutputDeviceKind.UNKNOWN)
                            }
                            editingOutputDeviceKey = null
                        }
                    )
                }

                AnimatedVisibility(
                    visible = !settings.hasCompletedTour && !showSettings && !showDiagnostics && !fadersFullscreen,
                    enter = fadeIn(tween(220)),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    CoachTourOverlay(
                        step = tourStep,
                        onNext = {
                            if (tourStep < 2) {
                                tourStep++
                            } else {
                                tourStep = 0
                                viewModel.setHasCompletedTour(true)
                            }
                        },
                        onSkip = {
                            tourStep = 0
                            viewModel.setHasCompletedTour(true)
                        }
                    )
                }

                if (rippleTrigger > 0) {
                    PaletteRippleOverlay(
                        triggerKey = rippleTrigger,
                        accentColor = colors.accent
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun ExpressiveHeader(
    title: String,
    sectionIndex: Int,
    state: EqualizerState,
    engine: EngineStatus,
    showSettings: Boolean,
    onOpenSettings: () -> Unit,
    onMotorChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    val sectionColor = colors.accentForSection(sectionIndex)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        colors.background.copy(alpha = 0.94f),
                        colors.background.copy(alpha = 0.80f),
                        colors.background.copy(alpha = 0.0f)
                    )
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 5.dp, height = 28.dp)
                        .clip(AuraShapes.PillShape)
                        .background(sectionColor)
                )
                Text(
                    text = title,
                    color = colors.textPrimary,
                    fontFamily = AuraDisplayFontFamily,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.8).sp,
                    lineHeight = 34.sp,
                    modifier = Modifier.semantics { heading() }
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.size(48.dp)
                ) {
                    SettingsGearIcon(
                        primary = if (showSettings) colors.accent else colors.textPrimary,
                        secondary = if (showSettings) colors.a3 else colors.a2,
                        size = 24.dp
                    )
                }
                AuraSwitch(
                    checked = state.motorEnabled,
                    onCheckedChange = onMotorChanged
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)
        ) {
            AuraStatusPill(
                status = AuraStatus(
                    text = if (state.motorEnabled) "Motor activo" else "Motor en pausa",
                    state = if (state.motorEnabled) AuraStatusState.Active else AuraStatusState.Neutral
                )
            )
            Text(
                text = buildString {
                    append(engine.routeLabel)
                    engine.outputName?.let { append(" · ").append(it) }
                    if (engine.sampleRateHz > 0) {
                        append(" · ").append(engine.sampleRateHz).append(" Hz")
                    }
                },
                color = colors.textSecondary,
                fontFamily = AuraMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        AuraLineDivider(thickness = 1.5.dp, alpha = 0.78f)
    }
}

@Composable
private fun DestinationIcon(
    index: Int,
    primary: Color,
    secondary: Color
) {
    when (index) {
        0 -> AhoraIcon(primary = primary, secondary = secondary, size = 22.dp)
        1 -> AjustarIcon(primary = primary, secondary = secondary, size = 22.dp)
        2 -> SonidoIcon(primary = primary, secondary = secondary, size = 22.dp)
        else -> PerfilesIcon(primary = primary, secondary = secondary, size = 22.dp)
    }
}

/** Dock flotante inferior (teléfonos): Cristal Líquido con expansión elástica de destino activo. */
@Composable
private fun FloatingDock(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        AuraGlassSurface(
            shape = AuraShapes.DockShape,
            accentGlow = colors.accentForSection(selected),
            pressSquish = true,
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth(0.98f)
                .height(70.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                destinations.forEach { destination ->
                    val isSelected = selected == destination.index
                    val itemWeight by animateFloatAsState(
                        targetValue = if (isSelected) 1.55f else 1f,
                        animationSpec = spring(dampingRatio = 0.68f, stiffness = 420f),
                        label = "dockWeight"
                    )
                    val destAccent = colors.accentForSection(destination.index)
                    val destSecondary = colors.accentForSection((destination.index + 1) % 4)
                    val fg by animateColorAsState(
                        targetValue = if (isSelected) readableOn(destAccent) else colors.textSecondary,
                        animationSpec = tween(200),
                        label = "dockFg"
                    )
                    val bgColor by animateColorAsState(
                        targetValue = if (isSelected) destAccent else Color.Transparent,
                        animationSpec = tween(200),
                        label = "dockBg"
                    )

                    Row(
                        modifier = Modifier
                            .weight(itemWeight)
                            .fillMaxHeight()
                            .then(
                                if (isSelected) {
                                    Modifier.shadow(
                                        elevation = 10.dp,
                                        shape = AuraShapes.PillShape,
                                        ambientColor = destAccent.copy(alpha = 0.5f),
                                        spotColor = destAccent.copy(alpha = 0.6f)
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .clip(AuraShapes.PillShape)
                            .background(bgColor, AuraShapes.PillShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab,
                                onClick = { onSelect(destination.index) }
                            )
                            .semantics {
                                this.selected = isSelected
                                contentDescription = destination.label
                            }
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isSelected) {
                            DestinationIcon(
                                index = destination.index,
                                primary = fg,
                                secondary = fg.copy(alpha = 0.8f)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = destination.label,
                                color = fg,
                                fontFamily = AuraDisplayFontFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                DestinationIcon(
                                    index = destination.index,
                                    primary = colors.textSecondary,
                                    secondary = destSecondary.copy(alpha = 0.6f)
                                )
                                Text(
                                    text = destination.label,
                                    color = colors.textSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Riel lateral (tablets / plegables ≥ 600 dp): Cristal Líquido vertical. */
@Composable
private fun SideRail(
    selected: Int,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit
) {
    val colors = AuraTheme.colors
    AuraGlassSurface(
        shape = AuraShapes.RailShape,
        accentGlow = colors.accentForSection(selected),
        pressSquish = true,
        modifier = modifier
            .padding(start = 16.dp, top = 16.dp, bottom = 16.dp)
            .navigationBarsPadding()
            .width(104.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            destinations.forEach { destination ->
                val isSelected = selected == destination.index
                val destAccent = colors.accentForSection(destination.index)
                val destSecondary = colors.accentForSection((destination.index + 1) % 4)
                val fg = if (isSelected) readableOn(destAccent) else colors.textSecondary

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp)
                        .clip(AuraShapes.InnerCardShape)
                        .background(
                            if (isSelected) destAccent else Color.Transparent,
                            AuraShapes.InnerCardShape
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                            onClick = { onSelect(destination.index) }
                        )
                        .semantics {
                            this.selected = isSelected
                            contentDescription = destination.label
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    DestinationIcon(
                        index = destination.index,
                        primary = if (isSelected) fg else colors.textSecondary,
                        secondary = if (isSelected) fg.copy(alpha = 0.8f) else destSecondary.copy(alpha = 0.65f)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = destination.label,
                        color = fg,
                        fontFamily = AuraDisplayFontFamily,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun CoachTourOverlay(
    step: Int,
    onNext: () -> Unit,
    onSkip: () -> Unit
) {
    val colors = AuraTheme.colors
    val steps = listOf(
        Triple(
            "La línea Aura de 4 acentos",
            "Cada sección de AuraLine adopta su propio color (Ahora, Ajustar, Sonido y Perfiles) y se funden en la curva en vivo y el orbe maestro.",
            colors.a1
        ),
        Triple(
            "Faders, perillas y panel XY",
            "Arrastra faders con burbuja de dB, haz doble toque para restablecer valores y controla el estéreo en el plano 2D.",
            colors.a2
        ),
        Triple(
            "Cristal líquido y perfiles",
            "Ajusta la transparencia flotante en Ajustes o activa perfiles según tu salida de audio. Puedes repetir esta guía cuando quieras.",
            colors.a4
        )
    )
    val (title, body, stepAccent) = steps[step.coerceIn(0, steps.lastIndex)]

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        AuraGlassSurface(
            shape = AuraShapes.CardShape,
            accentGlow = stepAccent,
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "RECORRIDO · ${step + 1} / 3",
                        color = stepAccent,
                        fontFamily = AuraMonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (i in 0..2) {
                            Box(
                                modifier = Modifier
                                    .size(width = if (i == step) 20.dp else 7.dp, height = 7.dp)
                                    .clip(AuraShapes.PillShape)
                                    .background(if (i == step) stepAccent else colors.outline)
                            )
                        }
                    }
                }

                Text(
                    text = title,
                    color = colors.textPrimary,
                    fontFamily = AuraDisplayFontFamily,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = body,
                    color = colors.textSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
                AuraLineDivider(alpha = 0.75f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onSkip,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Omitir", color = colors.textSecondary, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = onNext,
                        shape = AuraShapes.PillShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = stepAccent,
                            contentColor = readableOn(stepAccent)
                        ),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = if (step < 2) "Siguiente" else "Empezar",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PaletteRippleOverlay(
    triggerKey: Int,
    accentColor: Color
) {
    val progress = remember(triggerKey) { Animatable(0f) }
    LaunchedEffect(triggerKey) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
        )
    }
    if (progress.value < 1f) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val maxR = hypot(size.width, size.height) * 0.75f
            val r = maxR * progress.value
            val alpha = (1f - progress.value) * 0.28f
            drawCircle(
                color = accentColor.copy(alpha = alpha),
                radius = r,
                center = center
            )
        }
    }
}
