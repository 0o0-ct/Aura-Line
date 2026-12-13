package com.auraline.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auraline.app.domain.AuraLineViewModel
import com.auraline.core.domain.EqualizerState
import com.auraline.core.ui.components.AuraDepth
import com.auraline.core.ui.components.AuraFilledSlider
import com.auraline.core.ui.components.AuraSurface
import com.auraline.core.ui.components.AuraSwitch
import com.auraline.core.ui.components.AuraXYPad
import com.auraline.core.ui.theme.AuraDisplayFontFamily
import com.auraline.core.ui.theme.AuraMonoFontFamily
import com.auraline.core.ui.theme.AuraTheme

/**
 * Destino "Sonido": imagen estéreo 2D y salida (volumen real del sistema).
 */
@Composable
fun SonidoScreen(viewModel: AuraLineViewModel) {
    val state by viewModel.state.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = LocalHeaderHeight.current + 12.dp, bottom = LocalBottomBarHeight.current + 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!state.motorEnabled) {
            MotorOffNoticeCard(onToggleMotor = { viewModel.toggleMotor(it) })
        }

        StereoStageCard(
            state = state,
            onStereoChanged = { balancePct, expansion ->
                viewModel.setBalance(balancePct)
                viewModel.setExpansion(expansion)
            },
            onToggleMono = { viewModel.setMono(it) },
            onVolumeChanged = { viewModel.setVolume(it) }
        )
    }
}

@Composable
private fun MotorOffNoticeCard(onToggleMotor: (Boolean) -> Unit) {
    val colors = AuraTheme.colors
    AuraSurface(
        depth = AuraDepth.Surface,
        shapeRadius = 22.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "Motor de audio en pausa",
                    color = colors.a3Text,
                    fontFamily = AuraDisplayFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Enciende el motor para aplicar los cambios en tiempo real.",
                    color = colors.textSecondary,
                    fontSize = 12.sp
                )
            }
            AuraSwitch(checked = false, onCheckedChange = onToggleMotor)
        }
    }
}

@Composable
private fun StereoStageCard(
    state: EqualizerState,
    onStereoChanged: (balancePct: Float, expansion: Float) -> Unit,
    onToggleMono: (Boolean) -> Unit,
    onVolumeChanged: (Float) -> Unit
) {
    val colors = AuraTheme.colors
    val balancePct = state.stereo.balance.coerceIn(-100f, 100f)
    val expansion = state.stereo.expansion.coerceIn(0f, 2f)

    AuraSurface(depth = AuraDepth.Raised, shapeRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                Text(
                    text = "IMAGEN ESTÉREO 2D Y SALIDA",
                    color = colors.a3Text,
                    fontFamily = AuraDisplayFontFamily,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp
                )
                Text(
                    text = "Arrastra en el plano XY · doble toque para centrar",
                    color = colors.textSecondary,
                    fontSize = 11.sp
                )
            }

            AuraXYPad(
                balance = balancePct / 100f,
                expansion = expansion,
                onChange = { bx, ey ->
                    onStereoChanged(
                        (bx * 100f).coerceIn(-100f, 100f),
                        ey.coerceIn(0f, 2f)
                    )
                },
                accentColor = colors.a3
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = when {
                        balancePct < -1f -> "Balance: L ${(-balancePct).toInt()}%"
                        balancePct > 1f -> "Balance: R ${balancePct.toInt()}%"
                        else -> "Balance: Centro"
                    },
                    color = colors.a1Text,
                    fontFamily = AuraMonoFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Anchura: %.2f×".format(expansion),
                    color = colors.a3Text,
                    fontFamily = AuraMonoFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Mezcla Mono",
                    color = colors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                AuraSwitch(checked = state.stereo.mono, onCheckedChange = onToggleMono)
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(text = "Volumen multimedia (sistema)", color = colors.textSecondary, fontSize = 12.sp)
                    Text(
                        text = "%.0f%%".format(state.volume.percent),
                        color = colors.a3Text,
                        fontFamily = AuraMonoFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                AuraFilledSlider(
                    value = state.volume.percent.coerceIn(0f, 100f),
                    valueRange = 0f..100f,
                    onValueChange = onVolumeChanged,
                    label = "Volumen multimedia del sistema",
                    trackHeight = 30.dp
                )
            }
        }
    }
}
