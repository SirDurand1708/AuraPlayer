package com.amurayada.music.ui.screens.settings

import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.amurayada.music.R
import com.amurayada.music.ui.theme.LocalAuraPalette
import com.amurayada.music.ui.viewmodel.SettingsViewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

// Quick preset colors
private val PresetColors = listOf(
    Color(0xFF6200EE), Color(0xFFE91E63), Color(0xFFFF5722), 
    Color(0xFFFFC107), Color(0xFF4CAF50), Color(0xFF2196F3),
    Color(0xFF9C27B0), Color(0xFF00BCD4), Color(0xFF795548)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonalizationScreen(
    settingsViewModel: SettingsViewModel,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val customPrimaryColor by settingsViewModel.customPrimaryColor.collectAsState()
    val customBgUri by settingsViewModel.customBackgroundImageUri.collectAsState()
    val bgOpacity by settingsViewModel.backgroundImageOpacity.collectAsState()
    val bgBlur by settingsViewModel.backgroundImageBlur.collectAsState()
    val applyBgToPlayer by settingsViewModel.applyBackgroundToPlayer.collectAsState()
    val playerBgType by settingsViewModel.playerBackgroundType.collectAsState()
    val playerBgColor by settingsViewModel.playerBackgroundColor.collectAsState()
    val playerArtScale by settingsViewModel.playerAlbumArtScale.collectAsState()
    val palette = LocalAuraPalette.current

    var showColorDialog by rememberSaveable { mutableStateOf(false) }
    var showPlayerColorDialog by rememberSaveable { mutableStateOf(false) }
    var showResetConfirmDialog by rememberSaveable { mutableStateOf(false) }

    // Image Picker for Background
    val coroutineScope = rememberCoroutineScope()
    val bgImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            coroutineScope.launch {
                val path = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    settingsViewModel.copyImageToInternalStorage(context, it)
                }
                if (path != null) {
                    settingsViewModel.setCustomBackgroundImage(path)
                } else {
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_bg_copy_fail),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    val isGlassy = MaterialTheme.colorScheme.background == Color.Transparent
    val glassyContainerColor = if (isGlassy) {
        if (palette.isDark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val glassyBorderColor = if (isGlassy) {
        if (palette.isDark) Color.White.copy(alpha = 0.15f) else palette.border
    } else {
        Color.Transparent
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Personalización", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (isGlassy) Color.Transparent else MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = if (isGlassy) Color.Transparent else MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // ============ PLAYER PREVIEW ============
            val showCustomBgInPreview = applyBgToPlayer && customBgUri != null
            val previewScrimColor = if (palette.isDark) Color.Black else Color.White
            val currentPlayerBgColor = playerBgColor
            val effectiveCustomBg = if (!showCustomBgInPreview && playerBgType == "custom") {
                currentPlayerBgColor?.let { Color(it) } ?: palette.cardBg
            } else null
            val previewContentColor = when {
                showCustomBgInPreview && !palette.isDark -> palette.textPrimary
                effectiveCustomBg != null -> if (effectiveCustomBg.luminance() > 0.5f) Color(0xFF0F172A) else Color.White
                else -> Color.White
            }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isGlassy) Modifier.border(1.dp, glassyBorderColor, RoundedCornerShape(16.dp))
                        else Modifier
                    ),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = glassyContainerColor
                )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .let { mod ->
                            if (showCustomBgInPreview) {
                                mod
                            } else if (playerBgType == "auto") {
                                // Gradient based on accent color
                                val baseColor = palette.accent
                                mod.background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            baseColor.copy(alpha = 0.9f),
                                            baseColor.copy(alpha = 0.4f),
                                            Color.Black.copy(alpha = 0.8f)
                                        )
                                    )
                                )
                            } else if (effectiveCustomBg != null) {
                                mod.background(effectiveCustomBg)
                            } else {
                                mod
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (showCustomBgInPreview) {
                        val scrimAlpha = (1f - bgOpacity).coerceIn(0.10f, 0.90f)
                        AsyncImage(
                            model = customBgUri,
                            contentDescription = "Vista previa de fondo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (bgBlur > 0f) Modifier.blur(bgBlur.dp) else Modifier)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(previewScrimColor.copy(alpha = scrimAlpha))
                        )
                    }
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        // Album Art Preview
                        Box(
                            modifier = Modifier
                                .size((100 * playerArtScale).dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(previewContentColor.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = previewContentColor,
                                modifier = Modifier.size((40 * playerArtScale).dp)
                            )
                        }
                        
                        Spacer(modifier = Modifier.height(12.dp))
                        
                        Text(
                            text = "Título de Canción",
                            color = previewContentColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Text(
                            text = "Nombre del Artista",
                            color = previewContentColor.copy(alpha = 0.7f),
                            fontSize = 14.sp
                        )
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        // Fake progress bar
                        LinearProgressIndicator(
                            progress = { 0.4f },
                            modifier = Modifier
                                .fillMaxWidth(0.7f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = palette.accent,
                            trackColor = previewContentColor.copy(alpha = 0.3f)
                        )
                    }
                }
            }
            
            Text(
                text = if (showCustomBgInPreview) {
                    "Vista previa del reproductor • ${if (palette.isDark) "Modo oscuro" else "Modo claro"}"
                } else {
                    "Vista previa del reproductor"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )

            // ============ THEME SECTION ============
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = glassyContainerColor
                ),
                border = if (isGlassy) BorderStroke(1.dp, glassyBorderColor) else null
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SectionHeader(icon = Icons.Rounded.Palette, title = "Tema")

                    // Custom Primary Color
                    SettingRow(
                        icon = Icons.Rounded.ColorLens,
                        title = "Color de énfasis",
                        subtitle = if (customPrimaryColor != null) "Personalizado" else "Por defecto",
                        onClick = { showColorDialog = true },
                        trailing = {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(palette.accent)
                                    .border(2.dp, palette.border, CircleShape)
                            )
                        }
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    // Background Image
                    SettingRow(
                        icon = Icons.Rounded.Image,
                        title = "Imagen de fondo",
                        subtitle = if (customBgUri != null) "Imagen seleccionada" else "Sin imagen",
                        onClick = { bgImagePicker.launch("image/*") }
                    )

                    if (customBgUri != null) {
                        Spacer(Modifier.height(8.dp))

                        // Opacidad de la imagen (10% - 90%)
                        val opacityPercent = (bgOpacity * 100f).roundToInt().coerceIn(10, 90)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Opacidad de la imagen",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "$opacityPercent%",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent
                            )
                        }
                        Slider(
                            value = bgOpacity,
                            onValueChange = { settingsViewModel.setBackgroundImageOpacity(it) },
                            valueRange = 0.10f..0.90f,
                            colors = SliderDefaults.colors(
                                thumbColor = palette.accent,
                                activeTrackColor = palette.accent,
                                inactiveTrackColor = palette.trackBg
                            ),
                            modifier = Modifier.padding(bottom = 8.dp)
                        )

                        // Desenfoque (0 dp - 25 dp)
                        val blurDp = bgBlur.roundToInt().coerceIn(0, 25)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Desenfoque (Blur)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "$blurDp dp",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent
                            )
                        }
                        Slider(
                            value = bgBlur,
                            onValueChange = { settingsViewModel.setBackgroundImageBlur(it) },
                            valueRange = 0f..25f,
                            enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                            colors = SliderDefaults.colors(
                                thumbColor = palette.accent,
                                activeTrackColor = palette.accent,
                                inactiveTrackColor = palette.trackBg
                            )
                        )
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                            Text(
                                text = "Requiere Android 12+",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                        }

                        TextButton(
                            onClick = { settingsViewModel.setCustomBackgroundImage(null) },
                            modifier = Modifier.align(Alignment.End),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = palette.accent
                            )
                        ) {
                            Icon(Icons.Rounded.Delete, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Quitar")
                        }
                    }
                }
            }

            // ============ PLAYER SECTION ============
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = glassyContainerColor
                ),
                border = if (isGlassy) BorderStroke(1.dp, glassyBorderColor) else null
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SectionHeader(icon = Icons.Rounded.PlayCircle, title = "Reproductor")

                    // Player Background Mode
                    Text(
                        text = "Fondo",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(bottom = 8.dp, top = 4.dp)
                    )
                    
                    if (customBgUri != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = applyBgToPlayer,
                                    role = Role.Switch,
                                    onValueChange = { settingsViewModel.setApplyBackgroundToPlayer(it) }
                                )
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Wallpaper,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Usar fondo de la aplicación", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "Aplicar la imagen de fondo también al reproductor",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = applyBgToPlayer,
                                onCheckedChange = null,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = palette.onAccent,
                                    checkedTrackColor = palette.accent
                                )
                            )
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "auto" to "Degradado",
                            "custom" to "Color sólido"
                        ).forEach { (type, label) ->
                            FilterChip(
                                selected = playerBgType == type,
                                onClick = { settingsViewModel.setPlayerBackgroundType(type) },
                                label = { Text(label, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = palette.cardBgActive,
                                    selectedLabelColor = palette.accent
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = playerBgType == type,
                                    selectedBorderColor = palette.accent
                                ),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (playerBgType == "custom") {
                        Spacer(Modifier.height(12.dp))
                        SettingRow(
                            icon = Icons.Rounded.FormatPaint,
                            title = "Color de fondo",
                            subtitle = "Toca para personalizar",
                            onClick = { showPlayerColorDialog = true },
                            trailing = {
                                if (playerBgColor != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(Color(playerBgColor!!))
                                            .border(2.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                                    )
                                }
                            }
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                    // Album Art Scale
                    Text(
                        text = "Tamaño de portada: ${(playerArtScale * 100).toInt()}%",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        fontWeight = FontWeight.Medium
                    )
                    Slider(
                        value = playerArtScale,
                        onValueChange = { settingsViewModel.setPlayerAlbumArtScale(it) },
                        valueRange = 0.6f..1.4f,
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent,
                            inactiveTrackColor = palette.trackBg
                        ),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
            
            Spacer(Modifier.height(24.dp))
            
            // Reset Button
            Button(
                onClick = { showResetConfirmDialog = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Restablecer personalización")
            }
            
            Spacer(Modifier.height(32.dp))
        }
    }

    if (showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
            title = { Text(stringResource(R.string.settings_reset_personalization_title)) },
            text = { Text(stringResource(R.string.settings_reset_personalization_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showResetConfirmDialog = false
                        settingsViewModel.resetPersonalization()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.danger,
                        contentColor = Color.White
                    )
                ) {
                    Text(stringResource(R.string.settings_reset_personalization_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirmDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // ============ COLOR PICKER DIALOGS ============
    if (showColorDialog) {
        ColorPickerDialog(
            title = "Color de énfasis",
            currentColor = customPrimaryColor?.let { Color(it) },
            onColorSelected = { color ->
                settingsViewModel.setCustomPrimaryColor(color?.toArgb())
                showColorDialog = false
            },
            onDismiss = { showColorDialog = false }
        )
    }

    if (showPlayerColorDialog) {
        ColorPickerDialog(
            title = "Color del reproductor",
            currentColor = playerBgColor?.let { Color(it) },
            onColorSelected = { color ->
                color?.let { settingsViewModel.setPlayerBackgroundColor(it.toArgb()) }
                showPlayerColorDialog = false
            },
            onDismiss = { showPlayerColorDialog = false },
            showResetOption = false
        )
    }
}

@Composable
private fun SectionHeader(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String) {
    val palette = LocalAuraPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(bottom = 12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = palette.accent
        )
    }
}

@Composable
private fun SettingRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        trailing?.invoke()
    }
}

@Composable
private fun ColorPickerDialog(
    title: String,
    currentColor: Color?,
    onColorSelected: (Color?) -> Unit,
    onDismiss: () -> Unit,
    showResetOption: Boolean = true
) {
    val palette = LocalAuraPalette.current
    var selectedHue by remember(currentColor) { mutableFloatStateOf(currentColor?.let { getHue(it) } ?: getHue(palette.accent)) }
    var selectedSaturation by remember(currentColor) { mutableFloatStateOf(currentColor?.let { getSaturation(it) } ?: getSaturation(palette.accent)) }
    var selectedBrightness by remember(currentColor) { mutableFloatStateOf(currentColor?.let { getBrightness(it) } ?: getBrightness(palette.accent)) }
    
    val currentPickedColor = Color.hsv(selectedHue, selectedSaturation, selectedBrightness)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Color Preview
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(currentPickedColor)
                        .border(3.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                )
                
                // Hue Slider (Rainbow)
                Text("Tono", style = MaterialTheme.typography.labelSmall)
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = (0..360 step 30).map { Color.hsv(it.toFloat(), 1f, 1f) }
                            )
                        )
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                if (size.width > 0) {
                                    selectedHue = (offset.x / size.width * 360f).coerceIn(0f, 360f)
                                }
                            }
                        }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures { change, _ ->
                                change.consume()
                                if (size.width > 0) {
                                    selectedHue = (change.position.x / size.width * 360f).coerceIn(0f, 360f)
                                }
                            }
                        }
                ) {
                    val thumbSize = 16.dp
                    val travelWidth = (maxWidth - thumbSize).coerceAtLeast(0.dp)
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset(x = travelWidth * (selectedHue / 360f))
                            .size(thumbSize)
                            .clip(CircleShape)
                            .background(Color.White)
                            .border(2.dp, Color.Black.copy(alpha = 0.3f), CircleShape)
                    )
                }
                
                // Saturation Slider
                Text("Saturación", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = selectedSaturation,
                    onValueChange = { selectedSaturation = it },
                    colors = SliderDefaults.colors(
                        thumbColor = currentPickedColor,
                        activeTrackColor = currentPickedColor
                    )
                )
                
                // Brightness Slider
                Text("Brillo", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = selectedBrightness,
                    onValueChange = { selectedBrightness = it },
                    colors = SliderDefaults.colors(
                        thumbColor = currentPickedColor,
                        activeTrackColor = currentPickedColor
                    )
                )
                
                // Quick Presets
                Text("Preajustes rápidos", style = MaterialTheme.typography.labelSmall)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(PresetColors) { index, color ->
                        val isPresetSelected = currentPickedColor.toArgb() == color.toArgb()
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(color)
                                .then(
                                    if (isPresetSelected) {
                                        Modifier.border(3.dp, palette.textPrimary, CircleShape)
                                    } else {
                                        Modifier.border(1.dp, palette.border, CircleShape)
                                    }
                                )
                                .semantics {
                                    contentDescription = "Color predefinido ${index + 1}"
                                }
                                .clickable {
                                    selectedHue = getHue(color)
                                    selectedSaturation = getSaturation(color)
                                    selectedBrightness = getBrightness(color)
                                }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onColorSelected(currentPickedColor) },
                colors = ButtonDefaults.textButtonColors(contentColor = palette.accent)
            ) {
                Text("Aplicar")
            }
        },
        dismissButton = {
            Row {
                if (showResetOption) {
                    TextButton(
                        onClick = { onColorSelected(null) },
                        colors = ButtonDefaults.textButtonColors(contentColor = palette.textSecondary)
                    ) {
                        Text("Por defecto")
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(contentColor = palette.textSecondary)
                ) {
                    Text("Cancelar")
                }
            }
        }
    )
}

// Helper functions to extract HSV from Color
private fun getHue(color: Color): Float {
    val r = color.red
    val g = color.green
    val b = color.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    
    return when {
        delta == 0f -> 0f
        max == r -> 60f * (((g - b) / delta) % 6)
        max == g -> 60f * (((b - r) / delta) + 2)
        else -> 60f * (((r - g) / delta) + 4)
    }.let { if (it < 0) it + 360 else it }
}

private fun getSaturation(color: Color): Float {
    val max = maxOf(color.red, color.green, color.blue)
    val min = minOf(color.red, color.green, color.blue)
    return if (max == 0f) 0f else (max - min) / max
}

private fun getBrightness(color: Color): Float {
    return maxOf(color.red, color.green, color.blue)
}
