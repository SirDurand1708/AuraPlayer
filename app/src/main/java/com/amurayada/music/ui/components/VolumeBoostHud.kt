package com.amurayada.music.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeMute
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amurayada.music.R
import com.amurayada.music.ui.theme.LocalAuraPalette
import kotlin.math.roundToInt

/**
 * Opción A — Cápsula Ultrafina (Single-Line Top Pill ~52dp):
 * Rediseño compacto aprobado en Stitch (`projects/6917572864022552708`).
 * Comprime icono mute/unmute, barra deslizable 0–300%, lectura %,
 * accesos rápidos 100/200/300 y cierre en una sola cápsula flotante.
 */
@Composable
fun VolumeBoostHud(
    visible: Boolean,
    percent: Int,
    onPercentChange: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalAuraPalette.current
    val amberAccent = if (palette.isDark) Color(0xFFFFB300) else Color(0xFFD97706)
    val redAccent = Color(0xFFFF5252)
    val targetColor = when {
        percent > 200 -> redAccent
        percent > 100 -> amberAccent
        else -> palette.accent
    }
    val activeColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 150),
        label = "volumeHudActiveColor"
    )
    val icon = when {
        percent <= 0 -> Icons.AutoMirrored.Rounded.VolumeMute
        percent <= 50 -> Icons.AutoMirrored.Rounded.VolumeDown
        percent <= 100 -> Icons.AutoMirrored.Rounded.VolumeUp
        else -> Icons.Rounded.GraphicEq
    }

    val clampedPercent = percent.coerceIn(0, 300)
    val animatedFraction by animateFloatAsState(
        targetValue = clampedPercent / 300f,
        animationSpec = tween(durationMillis = 90),
        label = "volumeHudFraction"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(150)) + slideInVertically(tween(180)) { -it / 2 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { -it / 2 }
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Cápsula única ultrafina (~48–52dp de alto)
                Surface(
                    color = palette.cardBg.copy(alpha = 0.95f),
                    shape = CircleShape,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (clampedPercent > 100) activeColor.copy(alpha = 0.65f) else palette.border
                    ),
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 400.dp)
                        .heightIn(min = 48.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // 1. Icono mute/unmute rápido (0% ↔ 100%)
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(activeColor.copy(alpha = 0.14f))
                                .clickable {
                                    onPercentChange(if (clampedPercent == 0) 100 else 0)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = stringResource(R.string.volume_title),
                                tint = activeColor,
                                modifier = Modifier.size(17.dp)
                            )
                        }

                        // 2. Barra continua compacta (0–300%) con marcas sutiles en 100% y 200%
                        var trackWidthPx by remember { mutableIntStateOf(1) }
                        val currentOnPercentChange by rememberUpdatedState(onPercentChange)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(28.dp)
                                .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1) }
                                .pointerInput(Unit) {
                                    detectTapGestures { offset ->
                                        val ratio = (offset.x / trackWidthPx.toFloat()).coerceIn(0f, 1f)
                                        currentOnPercentChange((ratio * 300f).roundToInt().coerceIn(0, 300))
                                    }
                                }
                                .pointerInput(Unit) {
                                    detectHorizontalDragGestures { change, _ ->
                                        change.consume()
                                        val ratio = (change.position.x / trackWidthPx.toFloat()).coerceIn(0f, 1f)
                                        currentOnPercentChange((ratio * 300f).roundToInt().coerceIn(0, 300))
                                    }
                                },
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(palette.trackBg)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(animatedFraction.coerceIn(0f, 1f))
                                        .clip(CircleShape)
                                        .background(activeColor)
                                )
                                // Muescas discretas de referencia en 100% y 200%
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .fillMaxWidth(1f / 3f)
                                        .fillMaxHeight()
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterEnd)
                                            .width(1.5.dp)
                                            .fillMaxHeight()
                                            .background(palette.cardBg.copy(alpha = 0.65f))
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .fillMaxWidth(2f / 3f)
                                        .fillMaxHeight()
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterEnd)
                                            .width(1.5.dp)
                                            .fillMaxHeight()
                                            .background(palette.cardBg.copy(alpha = 0.65f))
                                    )
                                }
                            }
                        }

                        // 3. Lectura numérica tabular
                        Text(
                            text = "$clampedPercent%",
                            color = activeColor,
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )

                        // 4. Mini presets integrados (100 / 200 / 300)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(100, 200, 300).forEach { preset ->
                                val selected = (preset == 100 && clampedPercent in 95..105) ||
                                    (preset == 200 && clampedPercent in 195..205) ||
                                    (preset == 300 && clampedPercent >= 295)
                                val presetColor = when (preset) {
                                    200 -> amberAccent
                                    300 -> redAccent
                                    else -> palette.accent
                                }
                                val selectedTextColor = when (preset) {
                                    300 -> Color.White
                                    200 -> Color.Black
                                    else -> palette.onAccent
                                }
                                Surface(
                                    onClick = { onPercentChange(preset) },
                                    shape = CircleShape,
                                    color = if (selected) presetColor else palette.chipUnselectedBg,
                                    border = if (selected) null else BorderStroke(0.75.dp, palette.chipUnselectedBorder)
                                ) {
                                    Text(
                                        text = "$preset",
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) selectedTextColor else palette.textSecondary,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        // 5. Botón compacto de cierre
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(palette.textPrimary.copy(alpha = 0.08f))
                                .clickable { onDismiss() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.close_label),
                                tint = palette.textSecondary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }

                // Micro-etiqueta flotante únicamente cuando el boost > 100%
                AnimatedVisibility(
                    visible = clampedPercent > 100,
                    enter = fadeIn(tween(120)),
                    exit = fadeOut(tween(100))
                ) {
                    Surface(
                        color = palette.cardBg.copy(alpha = 0.92f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, activeColor.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = stringResource(R.string.super_volume_title),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = activeColor,
                            letterSpacing = 0.8.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}
