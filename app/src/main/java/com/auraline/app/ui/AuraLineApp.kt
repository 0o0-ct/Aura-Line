package com.auraline.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.auraline.app.audio.AudioForegroundService
import com.auraline.app.domain.AuraLineViewModel
import com.auraline.core.ui.components.AuraSwitch
import com.auraline.core.ui.components.LocalHapticsEnabled
import com.auraline.core.ui.components.LocalPowered
import com.auraline.core.ui.components.StatusPill
import com.auraline.core.ui.components.hapticFeedback
import com.auraline.core.ui.components.neumorphicConvex
import com.auraline.core.ui.theme.AuraTheme
import kotlinx.coroutines.launch

private data class Destination(
    val label: String,
    val icon: ImageVector
)

private val destinations = listOf(
    Destination("Ecualizador", Icons.Rounded.GraphicEq),
    Destination("Tono", Icons.Rounded.Tune),
    Destination("Ajustes", Icons.Rounded.Settings)
)

/** Ancho a partir del cual se usa riel lateral (tablets y plegables abiertos). */
private val ExpandedWidth = 600.dp

/** Ancho máximo del contenido en pantallas grandes para que los controles no se estiren. */
private val MaxContentWidth = 960.dp

@Composable
fun AuraLineApp(viewModel: AuraLineViewModel) {
    val colors = AuraTheme.colors
    val configuration = LocalConfiguration.current
    val expanded = configuration.screenWidthDp.dp >= ExpandedWidth
    val state by viewModel.state.collectAsState()
    val accent = if (state.motorEnabled) colors.accent else colors.textSecondary
    val settings by viewModel.settings.collectAsState()
    val engine by viewModel.engine.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val haptic = hapticFeedback()
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var autoChecked by rememberSaveable { mutableStateOf(false) }
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.motorEnabled) {
        if (state.motorEnabled) {
            runCatching { AudioForegroundService.start(context) }
        } else {
            runCatching { AudioForegroundService.stop(context) }
        }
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

    BackHandler(enabled = tab != 0 || showDiagnostics) {
        if (showDiagnostics) {
            showDiagnostics = false
        } else {
            tab = 0
        }
    }

    CompositionLocalProvider(
        LocalHapticsEnabled provides settings.hapticFeedback,
        LocalPowered provides state.motorEnabled
    ) {
        Box(modifier = Modifier.fillMaxSize().background(colors.background)) {
            // Fondo de lienzo ambiental (Apple ambient light blooms para iluminar el cristal translúcido)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val glowAlpha = if (state.motorEnabled) 0.14f else 0.04f
                        val centerOffset = Offset(size.width * 0.85f, size.height * 0.12f)
                        val glowRadius = size.width * 0.9f
                        val radialBrush = Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = glowAlpha), Color.Transparent),
                            center = centerOffset,
                            radius = glowRadius
                        )
                        onDrawBehind {
                            drawCircle(
                                brush = radialBrush,
                                radius = glowRadius,
                                center = centerOffset
                            )
                        }
                    }
            )

            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(snackbar) },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (expanded) {
                        SideRail(
                            selected = tab,
                            accent = accent,
                            modifier = Modifier.align(Alignment.CenterVertically),
                            onSelect = { index -> haptic(); tab = index }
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
                                .widthIn(max = MaxContentWidth)
                        ) {
                            if (showDiagnostics) {
                                DiagnosticsScreen(
                                    viewModel = viewModel,
                                    onBack = { showDiagnostics = false }
                                )
                            } else {
                                when (tab) {
                                    0 -> EqualizerScreen(viewModel = viewModel)
                                    1 -> ToneScreen(viewModel = viewModel)
                                    else -> SettingsScreen(
                                        viewModel = viewModel,
                                        onOpenDiagnostics = { showDiagnostics = true }
                                    )
                                }
                            }

                        }
                    }

                }
            }

            FloatingHeader(
                title = destinations[tab].label,
                state = state,
                engine = engine,
                onMotorChanged = { enabled ->
                    viewModel.toggleMotor(enabled)
                    scope.launch {
                        snackbar.showSnackbar(
                            if (enabled) "Motor de audio encendido" else "Motor de audio apagado"
                        )
                    }
                },
                modifier = Modifier.align(Alignment.TopCenter)
            )

            if (!expanded) {
                FloatingDock(
                    selected = tab,
                    accent = accent,
                    onSelect = { index -> haptic(); tab = index },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }
}

@Composable
private fun FloatingHeader(
    title: String,
    state: com.auraline.core.domain.EqualizerState,
    engine: com.auraline.core.domain.EngineStatus,
    onMotorChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0.0f to colors.background,
                    0.82f to colors.background.copy(alpha = 0.96f),
                    1.0f to Color.Transparent
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .padding(bottom = 14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = colors.textPrimary,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-1.1).sp,
                    lineHeight = 38.sp,
                    modifier = Modifier.semantics { heading() }
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    StatusPill(
                        text = if (state.motorEnabled) "Motor activo" else "Motor apagado",
                        color = if (state.motorEnabled) colors.positive else colors.textSecondary
                    )
                    Text(
                        text = buildString {
                            append(engine.route.label)
                            engine.outputName?.let { append(" · ").append(it) }
                            if (engine.sampleRateHz > 0) {
                                append(" · ").append(engine.sampleRateHz).append(" Hz")
                            }
                            append(" · ").append(engine.channels).append(" canales")
                        },
                        color = colors.textSecondary.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
            AuraSwitch(
                checked = state.motorEnabled,
                onCheckedChange = onMotorChanged
            )
        }
    }
}

/** Dock flotante inferior (teléfonos): cristal esmerilado estilo iOS/macOS. */
@Composable
private fun FloatingDock(
    selected: Int,
    accent: Color,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        val dockShape = RoundedCornerShape(32.dp)
        Row(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth(0.94f)
                .height(68.dp)
                .glassDock(dockShape)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            destinations.forEachIndexed { index, destination ->
                DockItem(
                    destination = destination,
                    selected = selected == index,
                    accent = accent,
                    modifier = Modifier.weight(1f).height(54.dp),
                    onClick = { onSelect(index) }
                )
            }
        }
    }
}

/** Riel lateral (tablets / pantallas ≥ 600 dp): mismo cristal, orientación vertical. */
@Composable
private fun SideRail(
    selected: Int,
    accent: Color,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit
) {
    val railShape = RoundedCornerShape(28.dp)
    Column(
        modifier = modifier
            .padding(start = 16.dp, top = 16.dp, bottom = 16.dp)
            .navigationBarsPadding()
            .width(112.dp)
            .glassDock(railShape)
            .padding(horizontal = 10.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        destinations.forEachIndexed { index, destination ->
            DockItem(
                destination = destination,
                selected = selected == index,
                accent = accent,
                modifier = Modifier.fillMaxWidth().height(76.dp),
                onClick = { onSelect(index) }
            )
        }
    }
}

@Composable
private fun Modifier.glassDock(shape: RoundedCornerShape): Modifier {
    val colors = AuraTheme.colors
    return this
        .shadow(
            elevation = 16.dp,
            shape = shape,
            spotColor = colors.neumorphicShadow,
            ambientColor = colors.neumorphicShadow.copy(alpha = 0.5f)
        )
        .background(colors.surfaceElevated, shape)
        .border(
            1.2.dp,
            Brush.verticalGradient(
                listOf(
                    colors.glassBorderTop,
                    Color.Transparent
                )
            ),
            shape
        )
}

@Composable
private fun DockItem(
    destination: Destination,
    selected: Boolean,
    accent: Color,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val colors = AuraTheme.colors
    val itemTextColor by animateColorAsState(
        targetValue = if (selected) accent else colors.textSecondary.copy(alpha = 0.65f),
        animationSpec = tween(durationMillis = 200),
        label = "tabText"
    )
    Column(
        modifier = modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = destination.icon,
            contentDescription = destination.label,
            tint = itemTextColor,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = destination.label,
            color = itemTextColor,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            letterSpacing = (-0.1).sp,
            maxLines = 1
        )
        if (selected) {
            Spacer(modifier = Modifier.height(2.dp))
            Box(
                modifier = Modifier
                    .size(width = 12.dp, height = 2.5.dp)
                    .background(accent, RoundedCornerShape(1.5.dp))
            )
        } else {
            Spacer(modifier = Modifier.height(4.5.dp))
        }
    }
}
