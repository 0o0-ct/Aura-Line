package com.auraline.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auraline.core.domain.OutputDeviceKind
import com.auraline.core.ui.components.AuraGlassSurface
import com.auraline.core.ui.components.AuraLineDivider
import com.auraline.core.ui.components.hapticFeedback
import com.auraline.core.ui.theme.AuraDisplayFontFamily
import com.auraline.core.ui.theme.AuraShapes
import com.auraline.core.ui.theme.AuraTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutputDeviceKindSheet(
    deviceName: String,
    selectedKind: OutputDeviceKind,
    suggestedKind: OutputDeviceKind?,
    allowForget: Boolean,
    onSelect: (OutputDeviceKind) -> Unit,
    onForget: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    var selection by remember(deviceName, selectedKind, suggestedKind) {
        mutableStateOf(suggestedKind ?: selectedKind.takeUnless { it == OutputDeviceKind.UNKNOWN })
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = AuraShapes.SheetShape,
        containerColor = colors.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (selectedKind == OutputDeviceKind.UNKNOWN) "¿Qué tipo de dispositivo es?" else "Tipo de salida",
                color = colors.textPrimary,
                fontFamily = AuraDisplayFontFamily,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            AuraGlassSurface(
                shape = AuraShapes.InnerCardShape,
                accentGlow = colors.a4,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = deviceName,
                    color = colors.a4Text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
            AuraLineDivider(alpha = 0.65f)
            OutputDeviceKind.values()
                .filter { it != OutputDeviceKind.UNKNOWN }
                .forEach { kind ->
                    val isSelected = selection == kind
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(AuraShapes.InnerCardShape)
                            .background(
                                if (isSelected) colors.accent.copy(alpha = 0.14f) else colors.surface,
                                AuraShapes.InnerCardShape
                            )
                            .border(
                                1.dp,
                                if (isSelected) colors.accent else colors.outline.copy(alpha = 0.3f),
                                AuraShapes.InnerCardShape
                            )
                            .clickable {
                                haptic()
                                selection = kind
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = {
                                haptic()
                                selection = kind
                            },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = colors.accent,
                                unselectedColor = colors.textSecondary
                            )
                        )
                        Text(
                            text = kind.label,
                            color = if (isSelected) colors.textPrimary else colors.textSecondary,
                            fontSize = 14.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (allowForget) {
                    TextButton(
                        onClick = onForget,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Olvidar", color = colors.textSecondary, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    TextButton(
                        onClick = { onSelect(OutputDeviceKind.UNKNOWN) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Omitir", color = colors.textSecondary, fontWeight = FontWeight.SemiBold)
                    }
                }
                Button(
                    onClick = { selection?.let { haptic(); onSelect(it) } },
                    enabled = selection != null,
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
                        text = if (allowForget) "Guardar" else "Continuar",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}