package com.auraline.core.ui.components

import android.graphics.Paint as AndroidPaint
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.auraline.core.audio.AuraLineSpectrum
import com.auraline.core.audio.AuraLineSpectrumMath
import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.generateEqualizerBands
import com.auraline.core.ui.dsp.CompositeResponseCalculator
import com.auraline.core.ui.theme.AuraTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.runtime.withFrameNanos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max

private val SpectrumFrequencyTicks = listOf(20f, 50f, 100f, 200f, 500f, 1_000f, 2_000f, 5_000f, 10_000f, 20_000f)
private val SpectrumFrequencyLabels = listOf("20", "50", "100", "200", "500", "1k", "2k", "5k", "10k", "20k")
private val SpectrumZoneEdges = listOf(20f, 60f, 250f, 4_000f, 20_000f)
private val SpectrumZoneLabels = listOf("SUB", "GRAVES", "MEDIOS", "AGUDOS")

/** Analizador de alta resolución y curva del EQ, ambos alineados en la misma escala logarítmica. */
@Composable
fun AuraLiveResponseView(
    state: EqualizerState,
    sampleRateHz: Float,
    isBluetooth: Boolean = false,
    spectrumEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    val density = LocalDensity.current
    val animation = rememberAnimatedSpectrum(AuraLineSpectrum.responseLevels, spectrumEnabled)
    val rangeDb = state.gainRangeDb.coerceIn(6f, 36f)
    val zoneColors = remember(colors.a3, colors.a1, colors.a2, colors.a4) {
        listOf(colors.a3, colors.a1, colors.a2, colors.a4)
    }
    val auraLineBrush = remember(colors.a1, colors.a2, colors.a3, colors.a4) {
        Brush.horizontalGradient(listOf(colors.a1, colors.a2, colors.a3, colors.a4))
    }
    val dbTicks = remember(rangeDb) { floatArrayOf(rangeDb, rangeDb / 2f, 0f, -rangeDb / 2f, -rangeDb) }
    val dbLabels = remember(rangeDb) {
        listOf("+${rangeDb.toInt()}", "+${(rangeDb / 2f).toInt()}", "0", "-${(rangeDb / 2f).toInt()}", "-${rangeDb.toInt()}")
    }
    val titleTextSize = with(density) { 9.sp.toPx() }
    val curve = remember(state, sampleRateHz, isBluetooth) {
        CompositeResponseCalculator.calculateCurvePoints(
            state = state,
            numPoints = 256,
            sampleRateHz = sampleRateHz,
            isBluetooth = isBluetooth
        )
    }
    val bands = remember(state.bands, state.numBands) {
        state.bands.ifEmpty { generateEqualizerBands(state.numBands) }
    }
    val spectrumPath = remember { Path() }
    val spectrumFill = remember { Path() }
    val peakPath = remember { Path() }
    val curvePath = remember { Path() }
    val positiveFill = remember { Path() }
    val negativeFill = remember { Path() }
    val titlePaint = remember { AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG) }
    val accentBrush = remember(colors.accent) {
        Brush.verticalGradient(listOf(colors.accent.copy(alpha = 0.30f), colors.accent.copy(alpha = 0.015f)))
    }
    val positiveBrush = remember(colors.positive) {
        Brush.verticalGradient(listOf(colors.positive.copy(alpha = 0.16f), colors.positive.copy(alpha = 0.025f)))
    }
    val negativeBrush = remember(colors.danger) {
        Brush.verticalGradient(listOf(colors.danger.copy(alpha = 0.15f), colors.danger.copy(alpha = 0.02f)))
    }
    val spectrumGlowStroke = remember(density) { with(density) { Stroke(5.dp.toPx(), cap = StrokeCap.Round) } }
    val spectrumStroke = remember(density) { with(density) { Stroke(1.8.dp.toPx(), cap = StrokeCap.Round) } }
    val peakStroke = remember(density) { with(density) { Stroke(1.dp.toPx(), cap = StrokeCap.Round) } }
    val curveGlowStroke = remember(density) { with(density) { Stroke(5.dp.toPx(), cap = StrokeCap.Round) } }
    val curveStroke = remember(density) { with(density) { Stroke(1.8.dp.toPx(), cap = StrokeCap.Round) } }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .semantics {
                contentDescription = if (state.bypass) {
                    "Respuesta en tiempo real, bypass A/B activo"
                } else {
                    "Respuesta en tiempo real, ecualizado"
                }
            }
    ) {
        animation.frame.intValue
        val plotLeft = 34.dp.toPx()
        val plotRight = size.width - 8.dp.toPx()
        val plotTop = 22.dp.toPx()
        val plotBottom = size.height - 25.dp.toPx()
        val plotWidth = (plotRight - plotLeft).coerceAtLeast(0f)
        val plotHeight = (plotBottom - plotTop).coerceAtLeast(0f)
        if (plotWidth <= 0f || plotHeight <= 0f) return@Canvas

        val logRange = log10(AuraLineSpectrumMath.MAX_HZ / AuraLineSpectrumMath.MIN_HZ)
        fun xFor(frequencyHz: Float): Float =
            plotLeft + (log10(frequencyHz.coerceIn(20f, 20_000f) / 20f) / logRange) * plotWidth
        fun yForDb(db: Float): Float = plotTop + ((rangeDb - db.coerceIn(-rangeDb, rangeDb)) / (2f * rangeDb)) * plotHeight
        fun spectrumY(index: Int): Float = plotBottom - animation.levels[index].coerceIn(0f, 1f) * plotHeight * 0.40f

        var strongestZone = 0
        var strongestEnergy = -1f
        for (zone in SpectrumZoneLabels.indices) {
            val leftFraction = log10(SpectrumZoneEdges[zone] / 20f) / logRange
            val rightFraction = log10(SpectrumZoneEdges[zone + 1] / 20f) / logRange
            val startIndex = (leftFraction * animation.levels.size).toInt().coerceIn(0, animation.levels.lastIndex)
            val endIndex = (rightFraction * animation.levels.size).toInt().coerceIn(startIndex + 1, animation.levels.size)
            var energy = 0f
            for (index in startIndex until endIndex) energy += animation.levels[index]
            energy /= (endIndex - startIndex)
            if (energy > strongestEnergy) {
                strongestZone = zone
                strongestEnergy = energy
            }
            drawRect(
                color = zoneColors[zone].copy(alpha = 0.035f),
                topLeft = androidx.compose.ui.geometry.Offset(xFor(SpectrumZoneEdges[zone]), plotTop),
                size = androidx.compose.ui.geometry.Size(
                    xFor(SpectrumZoneEdges[zone + 1]) - xFor(SpectrumZoneEdges[zone]),
                    plotHeight
                )
            )
        }

        val paint = drawContext.canvas.nativeCanvas
        titlePaint.textSize = titleTextSize
        titlePaint.textAlign = AndroidPaint.Align.CENTER
        for (zone in SpectrumZoneLabels.indices) {
            titlePaint.color = zoneColors[zone].copy(alpha = if (zone == strongestZone) 0.95f else 0.55f).toArgb()
            val center = (xFor(SpectrumZoneEdges[zone]) + xFor(SpectrumZoneEdges[zone + 1])) / 2f
            paint.drawText(SpectrumZoneLabels[zone], center, 12.dp.toPx(), titlePaint)
        }

        val zeroY = yForDb(0f)
        for (tickIndex in dbTicks.indices) {
            val db = dbTicks[tickIndex]
            val y = yForDb(db)
            drawLine(
                color = colors.outline.copy(alpha = if (db == 0f) 0.52f else 0.22f),
                start = androidx.compose.ui.geometry.Offset(plotLeft, y),
                end = androidx.compose.ui.geometry.Offset(plotRight, y),
                strokeWidth = if (db == 0f) 1.2.dp.toPx() else 0.7.dp.toPx()
            )
            titlePaint.textAlign = AndroidPaint.Align.RIGHT
            titlePaint.color = colors.textSecondary.toArgb()
            paint.drawText(dbLabels[tickIndex], plotLeft - 5.dp.toPx(), y + 3.dp.toPx(), titlePaint)
        }
        for (index in SpectrumFrequencyTicks.indices) {
            val x = xFor(SpectrumFrequencyTicks[index])
            drawLine(
                color = colors.outline.copy(alpha = 0.24f),
                start = androidx.compose.ui.geometry.Offset(x, plotTop),
                end = androidx.compose.ui.geometry.Offset(x, plotBottom),
                strokeWidth = 0.7.dp.toPx()
            )
            titlePaint.textAlign = when (index) {
                0 -> AndroidPaint.Align.LEFT
                SpectrumFrequencyTicks.lastIndex -> AndroidPaint.Align.RIGHT
                else -> AndroidPaint.Align.CENTER
            }
            titlePaint.color = colors.textSecondary.toArgb()
            paint.drawText(SpectrumFrequencyLabels[index], x, size.height - 5.dp.toPx(), titlePaint)
        }

        val levels = animation.levels
        val lastSpectrumIndex = levels.lastIndex
        spectrumPath.reset()
        peakPath.reset()
        for (index in levels.indices) {
            val x = plotLeft + plotWidth * index / lastSpectrumIndex
            val y = spectrumY(index)
            if (index == 0) {
                spectrumPath.moveTo(x, y)
                peakPath.moveTo(x, plotBottom - animation.peaks[index] * plotHeight * 0.40f)
            } else {
                val previousX = plotLeft + plotWidth * (index - 1) / lastSpectrumIndex
                val previousY = spectrumY(index - 1)
                val span = x - previousX
                spectrumPath.cubicTo(
                    previousX + span / 3f,
                    previousY,
                    x - span / 3f,
                    y,
                    x,
                    y
                )
                peakPath.lineTo(x, plotBottom - animation.peaks[index] * plotHeight * 0.40f)
            }
        }
        spectrumFill.reset()
        spectrumFill.addPath(spectrumPath)
        spectrumFill.lineTo(plotRight, plotBottom)
        spectrumFill.lineTo(plotLeft, plotBottom)
        spectrumFill.close()
        drawPath(path = spectrumFill, brush = accentBrush)
        drawPath(
            path = spectrumPath,
            color = colors.accent.copy(alpha = 0.18f + animation.pulse * 0.18f),
            style = spectrumGlowStroke
        )
        drawPath(path = spectrumPath, color = colors.accent.copy(alpha = 0.92f), style = spectrumStroke)
        drawPath(path = peakPath, color = colors.textPrimary.copy(alpha = 0.48f), style = peakStroke)
        drawLine(
            color = colors.accent.copy(alpha = 0.10f + animation.pulse * 0.30f),
            start = androidx.compose.ui.geometry.Offset(plotLeft, plotBottom),
            end = androidx.compose.ui.geometry.Offset(plotRight, plotBottom),
            strokeWidth = (1f + animation.pulse * 2f).dp.toPx()
        )

        positiveFill.reset()
        negativeFill.reset()
        curvePath.reset()
        for (index in curve.indices) {
            val point = curve[index]
            val x = xFor(point.first)
            val y = yForDb(point.second)
            if (index == 0) {
                curvePath.moveTo(x, y)
            } else {
                val before = curve[index - 1]
                val after = curve[(index + 1).coerceAtMost(curve.lastIndex)]
                val beforeX = xFor(before.first)
                val beforeY = yForDb(before.second)
                val afterX = xFor(after.first)
                val afterY = yForDb(after.second)
                val span = x - beforeX
                curvePath.cubicTo(
                    beforeX + span / 3f,
                    beforeY + (y - beforeY) / 3f,
                    x - span / 3f,
                    y - (afterY - beforeY) / 6f,
                    x,
                    y
                )
                if (point.second > 0f && before.second > 0f) {
                    positiveFill.moveTo(beforeX, zeroY)
                    positiveFill.lineTo(beforeX, beforeY)
                    positiveFill.lineTo(x, y)
                    positiveFill.lineTo(x, zeroY)
                    positiveFill.close()
                } else if (point.second < 0f && before.second < 0f) {
                    negativeFill.moveTo(beforeX, zeroY)
                    negativeFill.lineTo(beforeX, beforeY)
                    negativeFill.lineTo(x, y)
                    negativeFill.lineTo(x, zeroY)
                    negativeFill.close()
                }
            }
        }
        drawPath(path = positiveFill, brush = positiveBrush)
        drawPath(path = negativeFill, brush = negativeBrush)
        if (state.bypass) {
            drawPath(path = curvePath, color = colors.warning.copy(alpha = 0.22f), style = curveGlowStroke)
            drawPath(path = curvePath, color = colors.warning, style = curveStroke)
        } else {
            drawPath(path = curvePath, brush = auraLineBrush, alpha = 0.24f, style = curveGlowStroke)
            drawPath(path = curvePath, brush = auraLineBrush, style = curveStroke)
        }

        for (bandIndex in bands.indices) {
            val band = bands[bandIndex]
            if (!band.enabled) continue
            val x = xFor(band.frequencyHz)
            val y = yForDb(if (state.bypass) 0f else band.gainDb)
            val dotColor = if (state.bypass) colors.warning else colors.bandAccent(band.frequencyHz)
            drawCircle(colors.surfaceSunken, radius = 4.2.dp.toPx(), center = androidx.compose.ui.geometry.Offset(x, y))
            drawCircle(dotColor, radius = 2.4.dp.toPx(), center = androidx.compose.ui.geometry.Offset(x, y))
        }

        if (!animation.hasSignal.value) {
            titlePaint.textAlign = AndroidPaint.Align.CENTER
            titlePaint.color = colors.textSecondary.copy(alpha = 0.8f).toArgb()
            val message = if (spectrumEnabled) "SIN SEÑAL · REPRODUCE MÚSICA" else "ESPECTRO NO DISPONIBLE"
            paint.drawText(message, (plotLeft + plotRight) / 2f, plotBottom - 8.dp.toPx(), titlePaint)
        }
    }
}

internal class AnimatedSpectrumState(pointCount: Int) {
    var levels = FloatArray(pointCount)
    var scratch = FloatArray(pointCount)
    val target = FloatArray(pointCount)
    val previousCapture = FloatArray(pointCount)
    val peaks = FloatArray(pointCount)
    val frame: MutableIntState = mutableIntStateOf(0)
    val hasSignal: MutableState<Boolean> = mutableStateOf(false)
    var pulse = 0f
    var pendingTransient = 0f
    var lastAudibleNanos = System.nanoTime()
}

/** Capa de espectro sobre una curva interactiva; su estado invalida solo este Canvas. */
@Composable
fun AuraLiveSpectrumLayer(
    spectrum: StateFlow<FloatArray>,
    accent: Color,
    textSecondary: Color,
    modifier: Modifier = Modifier,
    leftInset: Dp = 34.dp,
    rightInset: Dp = 10.dp,
    topInset: Dp = 10.dp,
    bottomInset: Dp = 22.dp,
    amplitudeFraction: Float = 0.36f
) {
    val animation = rememberAnimatedSpectrum(spectrum)
    val linePath = remember { Path() }
    val areaPath = remember { Path() }
    val peakPath = remember { Path() }
    val fillBrush = remember(accent) {
        Brush.verticalGradient(listOf(accent.copy(alpha = 0.15f), accent.copy(alpha = 0.01f)))
    }
    val density = LocalDensity.current
    val lineStroke = remember(density) { with(density) { Stroke(1.7.dp.toPx(), cap = StrokeCap.Round) } }
    val peakStroke = remember(density) { with(density) { Stroke(1.dp.toPx(), cap = StrokeCap.Round) } }
    val hasSignal = animation.hasSignal.value

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = "Analizador de espectro de salida"
                    stateDescription = if (hasSignal) "RTA en vivo" else "RTA sin señal"
                }
        ) {
            animation.frame.intValue
            val left = leftInset.toPx()
            val right = size.width - rightInset.toPx()
            val top = topInset.toPx()
            val baseline = size.height - bottomInset.toPx()
            val width = (right - left).coerceAtLeast(0f)
            val height = (baseline - top).coerceAtLeast(0f)
            if (width <= 0f || height <= 0f) return@Canvas

            linePath.reset()
            peakPath.reset()
            val lastIndex = animation.levels.lastIndex
            for (index in animation.levels.indices) {
                val x = left + width * index / lastIndex
                val y = baseline - animation.levels[index] * height * amplitudeFraction
                val peakY = baseline - animation.peaks[index] * height * amplitudeFraction
                if (index == 0) {
                    linePath.moveTo(x, y)
                    peakPath.moveTo(x, peakY)
                } else {
                    val previousX = left + width * (index - 1) / lastIndex
                    val previousY = baseline - animation.levels[index - 1] * height * amplitudeFraction
                    val span = x - previousX
                    linePath.cubicTo(previousX + span / 3f, previousY, x - span / 3f, y, x, y)
                    peakPath.lineTo(x, peakY)
                }
            }
            areaPath.reset()
            areaPath.addPath(linePath)
            areaPath.lineTo(right, baseline)
            areaPath.lineTo(left, baseline)
            areaPath.close()
            drawPath(path = areaPath, brush = fillBrush)
            drawPath(path = linePath, color = accent, style = lineStroke)
            drawPath(path = peakPath, color = textSecondary.copy(alpha = 0.38f), style = peakStroke)
            drawLine(
                color = accent.copy(alpha = 0.08f + animation.pulse * 0.20f),
                start = androidx.compose.ui.geometry.Offset(left, baseline),
                end = androidx.compose.ui.geometry.Offset(right, baseline),
                strokeWidth = (1f + animation.pulse).dp.toPx()
            )
        }
        Text(
            text = if (hasSignal) "RTA EN VIVO" else "RTA · SIN SEÑAL",
            color = if (hasSignal) accent else textSecondary,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = topInset, end = rightInset)
        )
    }
}

@Composable
internal fun rememberAnimatedSpectrum(
    spectrum: StateFlow<FloatArray>,
    enabled: Boolean = true
): AnimatedSpectrumState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val reduceMotion = remember(context) {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE) == 0f }
            .getOrDefault(false)
    }
    var isForeground by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            isForeground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val animation = remember(spectrum) { AnimatedSpectrumState(AuraLineSpectrumMath.DEFAULT_RESOLUTION) }
    LaunchedEffect(spectrum, animation, isForeground, reduceMotion, enabled) {
        if (!isForeground) return@LaunchedEffect
        if (!enabled) {
            animation.levels.fill(0f)
            animation.scratch.fill(0f)
            animation.target.fill(0f)
            animation.previousCapture.fill(0f)
            animation.peaks.fill(0f)
            animation.pendingTransient = 0f
            animation.pulse = 0f
            animation.hasSignal.value = false
            animation.frame.intValue++
            return@LaunchedEffect
        }
        val collector: Job = launch {
            spectrum.collect { incoming ->
                val count = minOf(incoming.size, animation.target.size)
                val transient = AuraLineSpectrumMath.detectBassTransient(animation.previousCapture, incoming)
                animation.pendingTransient = max(animation.pendingTransient, transient)
                animation.target.fill(0f)
                for (index in 0 until count) {
                    animation.target[index] = incoming[index].coerceIn(0f, 1f)
                    animation.previousCapture[index] = incoming[index]
                }
                val signal = containsSignal(animation.target)
                if (signal) animation.lastAudibleNanos = System.nanoTime()
                if (animation.hasSignal.value != signal) animation.hasSignal.value = signal
                if (reduceMotion) {
                    for (index in animation.levels.indices) {
                        animation.levels[index] = animation.target[index] * 0.24f
                        animation.peaks[index] = animation.levels[index]
                    }
                    animation.pulse = 0f
                    animation.frame.intValue++
                }
            }
        }

        if (reduceMotion) {
            collector.join()
        } else {
            var previousFrameNanos = 0L
            while (true) {
                val frameNanos = withFrameNanos { it }
                if (previousFrameNanos != 0L && frameNanos - previousFrameNanos < 16_666_667L) continue
                val deltaSeconds = if (previousFrameNanos == 0L) 0f else (frameNanos - previousFrameNanos) / 1_000_000_000f
                previousFrameNanos = frameNanos
                AuraLineSpectrumMath.smoothSpectrumInto(
                    animation.levels,
                    animation.target,
                    deltaSeconds,
                    animation.scratch
                )
                val oldLevels = animation.levels
                animation.levels = animation.scratch
                animation.scratch = oldLevels
                for (index in animation.peaks.indices) {
                    animation.peaks[index] = max(animation.levels[index], animation.peaks[index] - deltaSeconds * 0.72f)
                }
                val elapsed = deltaSeconds.coerceIn(0f, 0.25f)
                animation.pulse = max(animation.pendingTransient, animation.pulse * exp(-elapsed / 0.42f))
                animation.pendingTransient = 0f
                animation.frame.intValue++

                if (!containsSignal(animation.target) && frameNanos - animation.lastAudibleNanos > 1_600_000_000L &&
                    maximum(animation.levels) < 0.004f && maximum(animation.peaks) < 0.01f
                ) {
                    spectrum.first { containsSignal(it) }
                    previousFrameNanos = 0L
                }
            }
        }
    }
    return animation
}

private fun containsSignal(levels: FloatArray): Boolean {
    for (level in levels) if (level > 0.035f) return true
    return false
}

private fun maximum(levels: FloatArray): Float {
    var maximum = 0f
    for (level in levels) if (level > maximum) maximum = level
    return maximum
}