package com.amurayada.music.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amurayada.music.downloader.VideoClipRange
import com.amurayada.music.downloader.formatClipTimestamp
import com.amurayada.music.ui.theme.LocalAuraPalette
import kotlin.math.roundToLong

internal fun parseDurationTextToMs(durationText: String): Long {
    val clean = durationText.trim()
    if (clean.isEmpty()) return 0L
    val parts = clean.split(':').map { it.trim().toLongOrNull() ?: return 0L }
    if (parts.any { it < 0L }) return 0L
    val totalSec = when (parts.size) {
        2 -> parts[0] * 60L + parts[1]
        3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
        else -> return 0L
    }
    return totalSec * 1000L
}

@Composable
fun VideoClipSelector(
    durationMs: Long,
    clipRange: VideoClipRange?,
    onClipRangeChange: (VideoClipRange?) -> Unit,
    modifier: Modifier = Modifier,
    resetKey: String = ""
) {
    if (durationMs < 10_000L) return

    val durationSec = (durationMs / 1000L).coerceAtLeast(10L)
    val palette = LocalAuraPalette.current
    var isExpanded by androidx.compose.runtime.saveable.rememberSaveable(resetKey, durationSec) {
        mutableStateOf(clipRange != null)
    }
    var showExactDialog by remember(resetKey, durationSec) { mutableStateOf(false) }

    val effectiveRange = remember(clipRange, durationSec) {
        clipRange?.takeIf { it.isValid(durationSec) } ?: VideoClipRange(0L, durationSec)
    }
    var draftRange by remember(effectiveRange, durationSec) {
        mutableStateOf(effectiveRange.startSec.toFloat()..effectiveRange.endSec.toFloat())
    }
    val displayRange = remember(draftRange, durationSec) {
        val rawStart = draftRange.start.roundToLong().coerceIn(0L, durationSec - 1L)
        val rawEnd = draftRange.endInclusive.roundToLong().coerceIn(rawStart + 1L, durationSec)
        VideoClipRange(rawStart, rawEnd)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (!isExpanded && clipRange == null) {
            Surface(
                onClick = { isExpanded = true },
                shape = RoundedCornerShape(50),
                color = palette.chipUnselectedBg,
                border = BorderStroke(1.dp, palette.border.copy(alpha = 0.8f)),
                modifier = Modifier.auraPressFeedback(pressedScale = 0.96f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCut,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Recortar tramo",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = isExpanded || clipRange != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Surface(
                color = palette.cardBgActive.copy(alpha = if (palette.isDark) 0.55f else 0.7f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(
                            onClick = { showExactDialog = true },
                            shape = RoundedCornerShape(50),
                            color = palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.12f),
                            border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .auraPressFeedback(pressedScale = 0.96f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCut,
                                    contentDescription = "Editar tramo exacto",
                                    tint = palette.accent,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "${formatClipTimestamp(displayRange.startSec)} → ${formatClipTimestamp(displayRange.endSec)}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.accent,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = null,
                                    tint = palette.accent.copy(alpha = 0.85f),
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }

                        TextButton(
                            onClick = {
                                isExpanded = false
                                onClipRangeChange(null)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "Quitar recorte",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    RangeSlider(
                        value = draftRange,
                        onValueChange = { rawRange ->
                            draftRange = rawRange
                        },
                        onValueChangeFinished = {
                            val rawStart = draftRange.start.roundToLong().coerceIn(0L, durationSec - 1L)
                            val rawEnd = draftRange.endInclusive.roundToLong().coerceIn(rawStart + 1L, durationSec)
                            if (rawStart == 0L && rawEnd == durationSec) {
                                onClipRangeChange(null)
                            } else {
                                onClipRangeChange(VideoClipRange(rawStart, rawEnd))
                            }
                        },
                        valueRange = 0f..durationSec.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent,
                            inactiveTrackColor = if (palette.isDark) {
                                palette.trackBg
                            } else {
                                palette.accent.copy(alpha = 0.22f)
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (durationSec >= 3600L) "0:00:00" else "00:00",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = palette.textSecondary,
                            fontSize = 10.5.sp
                        )
                        Text(
                            text = "Duración: ${formatClipTimestamp(displayRange.endSec - displayRange.startSec)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = palette.textSecondary,
                            fontSize = 10.5.sp
                        )
                        Text(
                            text = formatClipTimestamp(durationSec),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = palette.textSecondary,
                            fontSize = 10.5.sp
                        )
                    }
                }
            }
        }
    }

    if (showExactDialog) {
        VideoClipExactTimeDialog(
            initialRange = effectiveRange,
            durationSec = durationSec,
            onConfirm = { newRange ->
                if (newRange.startSec == 0L && newRange.endSec == durationSec) {
                    onClipRangeChange(null)
                } else {
                    onClipRangeChange(newRange)
                }
                isExpanded = true
                showExactDialog = false
            },
            onDismiss = { showExactDialog = false }
        )
    }
}

@Composable
private fun VideoClipExactTimeDialog(
    initialRange: VideoClipRange,
    durationSec: Long,
    onConfirm: (VideoClipRange) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAuraPalette.current
    val showHours = durationSec >= 3600L
    var startHr by remember { mutableStateOf((initialRange.startSec / 3600L).toString()) }
    var startMin by remember {
        mutableStateOf(
            if (showHours) ((initialRange.startSec % 3600L) / 60L).toString().padStart(2, '0')
            else (initialRange.startSec / 60L).toString()
        )
    }
    var startSec by remember { mutableStateOf((initialRange.startSec % 60L).toString().padStart(2, '0')) }
    var endHr by remember { mutableStateOf((initialRange.endSec / 3600L).toString()) }
    var endMin by remember {
        mutableStateOf(
            if (showHours) ((initialRange.endSec % 3600L) / 60L).toString().padStart(2, '0')
            else (initialRange.endSec / 60L).toString()
        )
    }
    var endSec by remember { mutableStateOf((initialRange.endSec % 60L).toString().padStart(2, '0')) }

    val parsedStartHr = if (showHours) startHr.trim().toLongOrNull() else 0L
    val parsedStartMin = startMin.trim().toLongOrNull()
    val parsedStartSec = startSec.trim().toLongOrNull()
    val parsedEndHr = if (showHours) endHr.trim().toLongOrNull() else 0L
    val parsedEndMin = endMin.trim().toLongOrNull()
    val parsedEndSec = endSec.trim().toLongOrNull()

    val startMinError = showHours && parsedStartMin != null && parsedStartMin !in 0L..59L
    val endMinError = showHours && parsedEndMin != null && parsedEndMin !in 0L..59L
    val startSecError = parsedStartSec != null && parsedStartSec !in 0L..59L
    val endSecError = parsedEndSec != null && parsedEndSec !in 0L..59L

    val computedRange = remember(parsedStartHr, parsedStartMin, parsedStartSec, parsedEndHr, parsedEndMin, parsedEndSec, showHours, durationSec) {
        val sh = parsedStartHr ?: return@remember null
        val sm = parsedStartMin ?: return@remember null
        val ss = parsedStartSec ?: return@remember null
        val eh = parsedEndHr ?: return@remember null
        val em = parsedEndMin ?: return@remember null
        val es = parsedEndSec ?: return@remember null
        if (sh < 0L || eh < 0L || sm < 0L || em < 0L) return@remember null
        if (showHours && (sm !in 0L..59L || em !in 0L..59L)) return@remember null
        if (ss !in 0L..59L || es !in 0L..59L) return@remember null
        val s = sh * 3600L + sm * 60L + ss
        val e = eh * 3600L + em * 60L + es
        if (e <= s || e > durationSec) return@remember null
        VideoClipRange(s, e)
    }

    val validationError = remember(parsedStartHr, parsedStartMin, parsedStartSec, parsedEndHr, parsedEndMin, parsedEndSec, showHours, durationSec) {
        when {
            parsedStartHr == null || parsedStartMin == null || parsedStartSec == null ||
                parsedEndHr == null || parsedEndMin == null || parsedEndSec == null ->
                "Ingresa valores numéricos válidos."
            parsedStartHr < 0L || parsedEndHr < 0L || parsedStartMin < 0L || parsedEndMin < 0L ->
                "Los valores no pueden ser negativos."
            showHours && (parsedStartMin !in 0L..59L || parsedEndMin !in 0L..59L) ->
                "Los minutos deben estar entre 0 y 59."
            parsedStartSec !in 0L..59L || parsedEndSec !in 0L..59L ->
                "Los segundos deben estar entre 0 y 59."
            else -> {
                val startTotal = parsedStartHr * 3600L + parsedStartMin * 60L + parsedStartSec
                val endTotal = parsedEndHr * 3600L + parsedEndMin * 60L + parsedEndSec
                when {
                    endTotal <= startTotal -> "El final debe ser mayor que el inicio."
                    endTotal > durationSec -> "El final no puede exceder ${formatClipTimestamp(durationSec)}."
                    else -> null
                }
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = palette.accent,
        unfocusedBorderColor = palette.border,
        focusedLabelColor = palette.accent,
        unfocusedLabelColor = palette.textSecondary,
        focusedTextColor = palette.textPrimary,
        unfocusedTextColor = palette.textPrimary,
        cursorColor = palette.accent
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardBg,
        title = {
            Text(
                text = "Tiempo exacto del recorte",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Duración total: ${formatClipTimestamp(durationSec)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = palette.textSecondary
                )

                Text(
                    text = if (showHours) "Inicio (h : min : seg)" else "Inicio (min : seg)",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (showHours) {
                        OutlinedTextField(
                            value = startHr,
                            onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) startHr = it },
                            label = { Text("Hr") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Next
                            ),
                            colors = fieldColors,
                            modifier = Modifier.weight(1f)
                        )
                        Text(":", fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    }
                    OutlinedTextField(
                        value = startMin,
                        onValueChange = { if (it.length <= (if (showHours) 2 else 4) && it.all(Char::isDigit)) startMin = it },
                        label = { Text("Min") },
                        isError = startMinError,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next
                        ),
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                    Text(":", fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    OutlinedTextField(
                        value = startSec,
                        onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) startSec = it },
                        label = { Text("Seg") },
                        isError = startSecError,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next
                        ),
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = if (showHours) "Fin (h : min : seg)" else "Fin (min : seg)",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (showHours) {
                        OutlinedTextField(
                            value = endHr,
                            onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) endHr = it },
                            label = { Text("Hr") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Next
                            ),
                            colors = fieldColors,
                            modifier = Modifier.weight(1f)
                        )
                        Text(":", fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    }
                    OutlinedTextField(
                        value = endMin,
                        onValueChange = { if (it.length <= (if (showHours) 2 else 4) && it.all(Char::isDigit)) endMin = it },
                        label = { Text("Min") },
                        isError = endMinError,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next
                        ),
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                    Text(":", fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    OutlinedTextField(
                        value = endSec,
                        onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) endSec = it },
                        label = { Text("Seg") },
                        isError = endSecError,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done
                        ),
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (validationError != null) {
                    Text(
                        text = validationError,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.danger
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val range = computedRange ?: return@Button
                    onConfirm(range)
                },
                enabled = computedRange != null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = palette.onAccent
                )
            ) {
                Text("Aplicar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = palette.textSecondary)
            }
        }
    )
}
