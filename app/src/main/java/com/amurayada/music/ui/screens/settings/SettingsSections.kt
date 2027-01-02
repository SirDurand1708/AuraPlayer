package com.amurayada.music.ui.screens.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.amurayada.music.R
import com.amurayada.music.ui.viewmodel.SettingsViewModel
import com.amurayada.music.utils.LocalCrashLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun LazyListScope.settingsBatteryUpdatesAndAboutSections(
    context: Context,
    settingsViewModel: SettingsViewModel,
    isIgnoringBatteryOptimizations: Boolean,
    dismissedUpdateDialogVersion: String?,
    onDismissUpdateDialog: (String) -> Unit,
    onResetDismissedUpdateDialog: () -> Unit,
    showCrashLogDialog: Boolean,
    onOpenCrashLogDialog: () -> Unit,
    crashLogSizeKb: Long,
    onCrashLogLoaded: (sizeKb: Long, text: String?) -> Unit
) {
    if (!isIgnoringBatteryOptimizations && com.amurayada.music.BuildConfig.ENABLE_SELF_UPDATER) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.BatteryAlert,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Text(
                            text = stringResource(R.string.settings_battery_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_battery_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            try {
                                val intent = Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                try {
                                    context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                } catch (_: Exception) {
                                    Toast.makeText(context, context.getString(R.string.downloads_battery_toast_hint), Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    ) {
                        Text(stringResource(R.string.downloads_battery_allow_bg))
                    }
                }
            }
        }
    }

    if (com.amurayada.music.BuildConfig.ENABLE_SELF_UPDATER) {
    item {
        val updateStatus by settingsViewModel.updateStatus.collectAsState()

        LaunchedEffect(updateStatus) {
            if (updateStatus is SettingsViewModel.UpdateStatus.ReadyToInstall) {
                val apk = (updateStatus as SettingsViewModel.UpdateStatus.ReadyToInstall).apkFile
                if (settingsViewModel.consumeAutoInstallPrompt(apk.absolutePath)) {
                    settingsViewModel.installApk(context, apk)
                }
            }
        }

        if (updateStatus is SettingsViewModel.UpdateStatus.UpdateAvailable) {
            val release = (updateStatus as SettingsViewModel.UpdateStatus.UpdateAvailable).release
            if (dismissedUpdateDialogVersion != release.versionName) {
                AlertDialog(
                    onDismissRequest = { onDismissUpdateDialog(release.versionName) },
                    icon = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null) },
                    title = { Text(stringResource(R.string.settings_update_available_title, release.versionName)) },
                    text = {
                        Column(
                            modifier = Modifier
                                .heightIn(max = 320.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.settings_update_current, settingsViewModel.CURRENT_VERSION),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = release.body.ifBlank { stringResource(R.string.settings_update_default_notes) },
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                onDismissUpdateDialog(release.versionName)
                                if (release.downloadUrl.endsWith(".apk", ignoreCase = true)) {
                                    settingsViewModel.downloadAndInstallApk(release.downloadUrl)
                                } else {
                                if (settingsViewModel.isTrustedUpdateDownloadUrl(release.downloadUrl)) {
                                    try {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.downloadUrl)))
                                    } catch (_: Exception) {
                                        Toast.makeText(context, context.getString(R.string.settings_no_app_for_link), Toast.LENGTH_SHORT).show()
                                    }
                                } else {
                                    Toast.makeText(context, context.getString(R.string.settings_no_app_for_link), Toast.LENGTH_SHORT).show()
                                }
                                }
                            }
                        ) {
                            Text(stringResource(R.string.settings_update_download_install))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { onDismissUpdateDialog(release.versionName) }) {
                            Text(stringResource(R.string.action_later))
                        }
                    }
                )
            }
        }

        SettingsSection(title = stringResource(R.string.settings_updates_section), icon = Icons.Rounded.SystemUpdate) {
            val isUpdateBusy = updateStatus is SettingsViewModel.UpdateStatus.Checking ||
                updateStatus is SettingsViewModel.UpdateStatus.Downloading
            SettingsItem(
                title = stringResource(R.string.settings_update_check),
                subtitle = stringResource(R.string.settings_update_installed, settingsViewModel.CURRENT_VERSION),
                icon = Icons.Rounded.Refresh,
                enabled = !isUpdateBusy,
                onClick = {
                    onResetDismissedUpdateDialog()
                    settingsViewModel.checkForUpdates()
                }
            )

            when (val status = updateStatus) {
                is SettingsViewModel.UpdateStatus.Checking -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(stringResource(R.string.settings_update_checking), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                is SettingsViewModel.UpdateStatus.UpdateAvailable -> {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(stringResource(R.string.settings_update_available_banner, status.release.versionName), fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Button(
                                onClick = {
                                    if (status.release.downloadUrl.endsWith(".apk", ignoreCase = true)) {
                                        settingsViewModel.downloadAndInstallApk(status.release.downloadUrl)
                                    } else {
                                        if (settingsViewModel.isTrustedUpdateDownloadUrl(status.release.downloadUrl)) {
                                            try {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(status.release.downloadUrl)))
                                            } catch (_: Exception) {
                                                Toast.makeText(context, context.getString(R.string.settings_no_app_for_link), Toast.LENGTH_SHORT).show()
                                            }
                                        } else {
                                            Toast.makeText(context, context.getString(R.string.settings_no_app_for_link), Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.settings_update_download_install))
                            }
                        }
                    }
                }
                is SettingsViewModel.UpdateStatus.Downloading -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_update_downloading, (status.progress * 100).toInt()),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        LinearProgressIndicator(
                            progress = { status.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                is SettingsViewModel.UpdateStatus.ReadyToInstall -> {
                    Button(
                        onClick = { settingsViewModel.installApk(context, status.apkFile) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                    ) {
                        Text(stringResource(R.string.settings_update_install_apk))
                    }
                }
                is SettingsViewModel.UpdateStatus.UpToDate -> {
                    SettingsItem(
                        title = stringResource(R.string.settings_update_uptodate),
                        subtitle = stringResource(R.string.settings_update_uptodate_sub),
                        icon = Icons.Rounded.CheckCircle,
                        onClick = { settingsViewModel.checkForUpdates() }
                    )
                }
                is SettingsViewModel.UpdateStatus.Error -> {
                    SettingsItem(
                        title = stringResource(R.string.settings_update_error),
                        subtitle = status.message,
                        icon = Icons.Rounded.Error,
                        onClick = { settingsViewModel.checkForUpdates() }
                    )
                }
                SettingsViewModel.UpdateStatus.Idle -> Unit
            }
        }
    }
    }

    item {
        SettingsSection(title = stringResource(R.string.settings_about_section), icon = Icons.Rounded.Info) {
            SettingsItem(
                title = stringResource(R.string.settings_about_name),
                subtitle = stringResource(R.string.settings_about_name_sub),
                icon = Icons.Rounded.PlayCircle,
                showChevron = false,
                onClick = { }
            )
            SettingsItem(
                title = stringResource(R.string.settings_about_version),
                subtitle = stringResource(R.string.settings_about_version_sub, settingsViewModel.CURRENT_VERSION),
                icon = Icons.Rounded.Numbers,
                showChevron = false,
                onClick = { }
            )
            SettingsItem(
                title = stringResource(R.string.settings_about_dev),
                subtitle = "OmniVault Team / SirDurand",
                icon = Icons.Rounded.Code,
                showChevron = true,
                onClick = {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/SirDurand1708/AuraPlayer"))
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        Toast.makeText(context, context.getString(R.string.settings_no_app_for_link), Toast.LENGTH_SHORT).show()
                    }
                }
            )
            SettingsItem(
                title = stringResource(R.string.settings_about_copy_diag),
                subtitle = stringResource(R.string.settings_about_copy_diag_sub),
                icon = Icons.Rounded.BugReport,
                showChevron = false,
                onClick = {
                    try {
                        val stat = StatFs(context.filesDir.absolutePath)
                        val freeMb = stat.availableBytes / (1024L * 1024L)
                        val diag = buildString {
                            appendLine("App: Aura Player / OmniVault v${settingsViewModel.CURRENT_VERSION}")
                            appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL}")
                            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                            appendLine("Espacio libre interno: $freeMb MB")
                        }
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("AuraPlayerDiag", diag))
                        Toast.makeText(context, context.getString(R.string.settings_about_diag_copied), Toast.LENGTH_SHORT).show()
                    } catch (_: Exception) {
                        Toast.makeText(context, context.getString(R.string.settings_export_fail), Toast.LENGTH_SHORT).show()
                    }
                }
            )
            LaunchedEffect(showCrashLogDialog) {
                val sizeBytes = withContext(Dispatchers.IO) {
                    LocalCrashLogger.getLogSizeBytes(context)
                }
                val sizeKb = (sizeBytes + 1023L) / 1024L
                val logText = if (showCrashLogDialog) {
                    withContext(Dispatchers.IO) { LocalCrashLogger.readLogs(context) }
                } else null
                onCrashLogLoaded(sizeKb, logText)
            }
            SettingsItem(
                title = stringResource(R.string.settings_about_crash_log),
                subtitle = if (crashLogSizeKb > 0L) {
                    stringResource(R.string.settings_about_crash_log_size, crashLogSizeKb)
                } else {
                    stringResource(R.string.settings_about_crash_log_empty)
                },
                icon = Icons.AutoMirrored.Rounded.Article,
                showChevron = true,
                onClick = onOpenCrashLogDialog
            )
            SettingsItem(
                title = stringResource(R.string.settings_about_license),
                subtitle = stringResource(R.string.settings_about_license_sub),
                icon = Icons.Rounded.VerifiedUser,
                showChevron = false,
                onClick = { }
            )
        }
    }
}
