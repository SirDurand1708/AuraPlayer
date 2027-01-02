package com.amurayada.music.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amurayada.music.ui.theme.LocalAuraPalette

/**
 * Reusable dialog for managing the optional YouTube Music session.
 * - When logged out: explains clearly why connecting helps (age-restricted / private / anti-bot downloads + YT playlists).
 * - When logged in: displays Connected state with "Renovar sesión" and "Cerrar sesión" actions.
 */
@Composable
fun YouTubeSessionDialog(
    isLoggedIn: Boolean,
    onDismiss: () -> Unit,
    onLogin: (clearExistingCookies: Boolean) -> Unit,
    onLogout: () -> Unit
) {
    val palette = LocalAuraPalette.current
    val accent = palette.accent

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardBg,
        titleContentColor = palette.textPrimary,
        textContentColor = palette.textSecondary,
        shape = RoundedCornerShape(24.dp),
        icon = {
            val iconTint = if (isLoggedIn) palette.accentGreen else accent
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(iconTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isLoggedIn) Icons.Rounded.CheckCircle else Icons.Rounded.PlayCircleOutline,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(28.dp)
                )
            }
        },
        title = {
            Text(
                text = if (isLoggedIn) "Sesión de YouTube conectada" else "Sesión de YouTube (opcional)",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isLoggedIn) {
                    Surface(
                        color = palette.accentGreen.copy(alpha = 0.10f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, palette.accentGreen.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = palette.accentGreen,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Cookies cifradas activas en este dispositivo.",
                                color = palette.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Text(
                        text = "Se usa automáticamente solo cuando una descarga falla por restricción de edad, video privado o verificación anti-bot, y para acceder a tus playlists de YouTube Music.",
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                } else {
                    Text(
                        text = "No es obligatorio para descargar canciones normales, pero conectar tu cuenta permite:",
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "• Descargar videos con restricción de edad, privados o anti-bot.",
                            fontSize = 13.sp,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "• Ver y descargar tus playlists de YouTube Music desde la pestaña Descargas.",
                            fontSize = 13.sp,
                            color = palette.textPrimary
                        )
                    }
                    Text(
                        text = "Tus cookies se guardan cifradas localmente y puedes cerrar sesión en cualquier momento.",
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                }
            }
        },
        confirmButton = {
            if (isLoggedIn) {
                Button(
                    onClick = {
                        onDismiss()
                        onLogin(true)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = palette.onAccent
                    )
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Renovar sesión", maxLines = 1, softWrap = false)
                }
            } else {
                Button(
                    onClick = {
                        onDismiss()
                        onLogin(false)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = palette.onAccent
                    )
                ) {
                    Text("Iniciar sesión", maxLines = 1, softWrap = false)
                }
            }
        },
        dismissButton = {
            if (isLoggedIn) {
                TextButton(
                    onClick = {
                        onLogout()
                        onDismiss()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = palette.danger)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Cerrar sesión", maxLines = 1, softWrap = false)
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("Ahora no", color = palette.textSecondary, maxLines = 1, softWrap = false)
                }
            }
        }
    )
}
