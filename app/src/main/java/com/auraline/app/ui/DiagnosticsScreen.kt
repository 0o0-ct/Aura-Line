package com.auraline.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auraline.app.audio.GeneratorMode
import com.auraline.app.domain.AuraLineViewModel
import com.auraline.core.ui.components.AuraCard
import com.auraline.core.ui.components.AuraFilledSlider
import com.auraline.core.ui.components.AuraLineDivider
import com.auraline.core.ui.components.AuraSwitch
import com.auraline.core.ui.components.SectionTitle
import com.auraline.core.ui.components.SelectableChip
import com.auraline.core.ui.components.StatusPill
import com.auraline.core.ui.theme.AuraDisplayFontFamily
import com.auraline.core.ui.theme.AuraMonoFontFamily
import com.auraline.core.ui.theme.AuraShapes
import com.auraline.core.ui.theme.AuraTheme
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DiagnosticsScreen(
    viewModel: AuraLineViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engineStatus by viewModel.engine.collectAsState()
    val eqState by viewModel.state.collectAsState()
    val telemetry by viewModel.nativeTelemetry.collectAsState()

    var activeTone by remember { mutableStateOf<String?>(null) }
    var toneTrack by remember { mutableStateOf<AudioTrack?>(null) }

    fun stopTone() {
        toneTrack?.runCatching {
            stop()
            release()
        }
        toneTrack = null
        activeTone = null
    }

    fun playTone(type: String) {
        stopTone()
        activeTone = type
        scope.launch(Dispatchers.IO) {
            runCatching {
                val sampleRate = 48000
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(2048)
                @Suppress("DEPRECATION")
                val track = AudioTrack(
                    AudioManager.STREAM_MUSIC,
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2,
                    AudioTrack.MODE_STREAM
                )
                toneTrack = track
                track.play()

                val buffer = ShortArray(1024)
                var sweepFreq = 20.0
                while (activeTone == type) {
                    for (i in buffer.indices) {
                        val sample = when (type) {
                            "60Hz" -> sin(2.0 * Math.PI * 60.0 * i / sampleRate)
                            "1kHz" -> sin(2.0 * Math.PI * 1000.0 * i / sampleRate)
                            "8kHz" -> sin(2.0 * Math.PI * 8000.0 * i / sampleRate)
                            "Pink" -> (Math.random() * 2.0 - 1.0) * 0.3
                            "Sweep" -> {
                                sweepFreq += 0.5
                                if (sweepFreq > 20000.0) sweepFreq = 20.0
                                sin(2.0 * Math.PI * sweepFreq * i / sampleRate)
                            }
                            else -> 0.0
                        }
                        buffer[i] = (sample.coerceIn(-1.0, 1.0) * 16000).toInt().toShort()
                    }
                    track.write(buffer, 0, buffer.size)
                }
            }.onFailure {
                activeTone = null
                toneTrack = null
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { stopTone() }
    }

    fun generateReportText(): String = buildString {
        appendLine("=== INFORME DE DIAGNÓSTICO AURALINE ===")
        appendLine("Dispositivo: ${Build.MANUFACTURER.uppercase()} ${Build.MODEL} (${Build.DEVICE})")
        appendLine("Android SDK: ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})")
        appendLine("Motor AuraLine: ${if (engineStatus.running) "ENCENDIDO" else "APAGADO"}")
        appendLine("Procesamiento: ${engineStatus.processingState.label} · confirmado=${engineStatus.processingConfirmed}")
        appendLine("Ruta de audio: ${engineStatus.routeLabel} (${engineStatus.outputName ?: "no confirmada"})")
        appendLine("Dispositivo seleccionado: ${engineStatus.selectedOutputDeviceName ?: engineStatus.selectedOutputDeviceId}")
        appendLine("Solicitado a Oboe: ${engineStatus.requestedOutputDeviceId} · Abierto: ${engineStatus.openedOutputDeviceId ?: "no confirmado"}")
        appendLine("Frecuencia de muestreo: ${engineStatus.sampleRateHz} Hz · ${engineStatus.channels} canales")
        appendLine("Telemetría nativa: RMS L=%.1f dBFS, RMS R=%.1f dBFS, Peak L=%.1f dBFS, Peak R=%.1f dBFS".format(
            telemetry.rmsL_dBFS, telemetry.rmsR_dBFS, telemetry.peakL_dBFS, telemetry.peakR_dBFS
        ))
        appendLine("Reducción compresor (GR): %.2f dB · Clippings: %d · Bloques: %d".format(
            telemetry.compressorGainReductionDb, telemetry.clippingCount, telemetry.processedBlocks
        ))
        appendLine("A/B Bypass: ${if (eqState.bypass) "ACTIVADO" else "Desactivado"} · Preamp: ${eqState.preampDb} dB")
        appendLine("Sesiones activas: ${engineStatus.sessions.size}")
        engineStatus.stages.forEach { stage ->
            appendLine(" - ${stage.name}: ${if (stage.active) "ACTIVA" else "Inactiva"} (${stage.detail})")
        }
        engineStatus.lastError?.let { appendLine("Último error: $it") }
        appendLine("=====================================")
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = LocalHeaderHeight.current + 6.dp, bottom = LocalBottomBarHeight.current + 12.dp),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Diagnóstico Acústico",
                        fontFamily = AuraDisplayFontFamily,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver", tint = colors.textPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = colors.textPrimary
                )
            )
        },
        containerColor = Color.Transparent
    ) { innerPadding ->
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Telemetría Nativa L/R + GR + Clipping
            item {
                AuraCard(modifier = Modifier.fillMaxWidth()) {
                    SectionTitle(
                        text = "Telemetría en Vivo (Oboe / DSP)",
                        trailing = if (telemetry.isNativeRunning) "ACTIVO" else "SESIÓN"
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    TelemetryDbMeterRow(label = "Canal L", rmsDb = telemetry.rmsL_dBFS, peakDb = telemetry.peakL_dBFS, accent = colors.a1)
                    Spacer(modifier = Modifier.height(8.dp))
                    TelemetryDbMeterRow(label = "Canal R", rmsDb = telemetry.rmsR_dBFS, peakDb = telemetry.peakR_dBFS, accent = colors.a4)
                    Spacer(modifier = Modifier.height(10.dp))
                    AuraLineDivider(alpha = 0.5f)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("REDUCCIÓN GR", color = colors.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "-%.1f dB".format(abs(telemetry.compressorGainReductionDb)),
                                color = colors.a2Text,
                                fontFamily = AuraMonoFontFamily,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("CLIPPINGS", color = colors.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "${telemetry.clippingCount}",
                                color = if (telemetry.clippingCount > 0) colors.danger else colors.positive,
                                fontFamily = AuraMonoFontFamily,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("BLOQUES DSP", color = colors.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "${telemetry.processedBlocks}",
                                color = colors.a3Text,
                                fontFamily = AuraMonoFontFamily,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // 2. Dispositivo y OS
            item {
                AuraCard(modifier = Modifier.fillMaxWidth()) {
                    SectionTitle(text = "Dispositivo y OS", trailing = "API ${Build.VERSION.SDK_INT}")
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "${Build.MANUFACTURER.uppercase()} ${Build.MODEL} (${Build.DEVICE})",
                        color = colors.textPrimary,
                        fontFamily = AuraDisplayFontFamily,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Android ${Build.VERSION.RELEASE} · Kernel ${System.getProperty("os.version") ?: "N/A"}",
                        color = colors.textSecondary,
                        fontFamily = AuraMonoFontFamily,
                        fontSize = 12.sp
                    )
                }
            }

            // 3. Estado del Motor DSP y Etapas
            item {
                AuraCard(modifier = Modifier.fillMaxWidth()) {
                    SectionTitle(
                        text = "Estado del Motor DSP",
                        trailing = engineStatus.processingState.label
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Ruta activa: ${engineStatus.routeLabel} (${engineStatus.outputName ?: "Salida principal"})",
                        color = colors.textPrimary,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "${engineStatus.sampleRateHz} Hz · ${engineStatus.channels} canales · ${engineStatus.sessions.size} sesión(es)",
                        color = colors.textSecondary,
                        fontFamily = AuraMonoFontFamily,
                        fontSize = 12.sp
                    )
                    Text(
                        text = engineStatus.stateDescription,
                        color = colors.textSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    engineStatus.stages.forEach { stage ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = stage.name, color = colors.textPrimary, fontSize = 13.sp)
                            StatusPill(
                                text = if (stage.active) "ACTIVA" else "INACTIVA",
                                color = if (stage.active) colors.positive else colors.textSecondary
                            )
                        }
                    }
                }
            }

            // 4. Generador Nativo DSP + Tonos AudioTrack
            item {
                AuraCard(modifier = Modifier.fillMaxWidth()) {
                    SectionTitle(
                        text = "Generador Interno DSP",
                        trailing = telemetry.generatorMode.name
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GeneratorMode.entries.forEach { mode ->
                            SelectableChip(
                                text = when (mode) {
                                    GeneratorMode.OFF -> "Apagado"
                                    GeneratorMode.PINK_NOISE -> "Ruido Rosa"
                                    GeneratorMode.WHITE_NOISE -> "Ruido Blanco"
                                    GeneratorMode.SINE_SWEEP -> "Barrido"
                                },
                                selected = telemetry.generatorMode == mode,
                                onClick = { viewModel.setGeneratorMode(mode) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Nivel generador nativo", color = colors.textSecondary, fontSize = 12.sp)
                        Text(
                            text = "${(telemetry.generatorLevel * 100).toInt()}%",
                            color = colors.a1Text,
                            fontFamily = AuraMonoFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    AuraFilledSlider(
                        value = telemetry.generatorLevel,
                        valueRange = 0f..1f,
                        onValueChange = { viewModel.setGeneratorLevel(it) },
                        label = "Nivel de generador"
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    AuraLineDivider(alpha = 0.45f)
                    Spacer(modifier = Modifier.height(10.dp))

                    SectionTitle(text = "Tonos de Prueba (AudioTrack)", trailing = activeTone ?: "Apagado")
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("60Hz", "1kHz", "8kHz", "Pink", "Sweep").forEach { tone ->
                            SelectableChip(
                                text = tone,
                                selected = activeTone == tone,
                                onClick = { if (activeTone == tone) stopTone() else playTone(tone) }
                            )
                        }
                    }
                    if (activeTone != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { stopTone() },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.danger),
                            shape = AuraShapes.PillShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Detener")
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Detener Tono", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 5. Comparación A/B en Vivo
            item {
                AuraCard(modifier = Modifier.fillMaxWidth()) {
                    SectionTitle(text = "Comparación A/B en Vivo")
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (eqState.bypass) "Bypass Activo (Señal Virgen)" else "Procesado Activo",
                                color = if (eqState.bypass) colors.warning else colors.positive,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Alterna entre el audio ecualizado y el original.",
                                color = colors.textSecondary,
                                fontSize = 11.sp
                            )
                        }
                        AuraSwitch(
                            checked = eqState.bypass,
                            onCheckedChange = { viewModel.setBypass(it) }
                        )
                    }
                }
            }

            // 6. Exportar informe
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            val text = generateReportText()
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("AuraLine Diagnostic", text))
                            Toast.makeText(context, "Informe copiado al portapapeles", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceElevated),
                        shape = AuraShapes.PillShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copiar", tint = colors.textPrimary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Copiar Informe", color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Button(
                        onClick = {
                            val text = generateReportText()
                            val sendIntent = Intent().apply {
                                action = Intent.ACTION_SEND
                                putExtra(Intent.EXTRA_TEXT, text)
                                type = "text/plain"
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Compartir Informe AuraLine"))
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = colors.onAccent
                        ),
                        shape = AuraShapes.PillShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = "Compartir")
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Compartir", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryDbMeterRow(
    label: String,
    rmsDb: Float,
    peakDb: Float,
    accent: Color
) {
    val colors = AuraTheme.colors
    val rmsFrac = ((rmsDb + 90f) / 90f).coerceIn(0f, 1f)
    val peakFrac = ((peakDb + 90f) / 90f).coerceIn(0f, 1f)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(
                text = "RMS %.1f · Pico %.1f dBFS".format(rmsDb, peakDb),
                color = accent,
                fontFamily = AuraMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(AuraShapes.PillShape)
                .background(colors.surfaceSunken, AuraShapes.PillShape)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRoundRect(
                    color = accent.copy(alpha = 0.85f),
                    topLeft = Offset.Zero,
                    size = Size(size.width * rmsFrac, size.height),
                    cornerRadius = CornerRadius(size.height / 2f)
                )
                val peakX = (size.width * peakFrac).coerceIn(2.dp.toPx(), size.width - 2.dp.toPx())
                drawLine(
                    color = colors.a2,
                    start = Offset(peakX, 0f),
                    end = Offset(peakX, size.height),
                    strokeWidth = 2.dp.toPx()
                )
            }
        }
    }
}
