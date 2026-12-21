package com.amurayada.music.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.amurayada.music.utils.AuraLogger
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * Helper liviano para lanzar la instalación segura de un APK previamente descargado.
 * (La consulta y descarga de actualizaciones vive en UpdateRepository / SettingsViewModel.)
 */
object UpdateManager {
    private const val TAG = "UpdateManager"

    fun installApk(context: Context, apkFile: File) {
        if (!com.amurayada.music.BuildConfig.ENABLE_SELF_UPDATER) {
            AuraLogger.i(TAG, "Auto-actualizador deshabilitado en variante Play Store")
            return
        }
        try {
            if (!apkFile.exists() || apkFile.length() == 0L) {
                AuraLogger.e(TAG, "APK descargado inválido o vacío")
                return
            }
            val pkgInfo = context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
            if (pkgInfo == null || pkgInfo.packageName != context.packageName) {
                AuraLogger.e(TAG, "El APK descargado es inválido o no coincide con el packageName esperado: ${pkgInfo?.packageName}")
                Toast.makeText(
                    context,
                    "El archivo descargado no es un APK válido",
                    Toast.LENGTH_LONG
                ).show()
                apkFile.delete()
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                Toast.makeText(
                    context,
                    "Activa 'Instalar aplicaciones desconocidas' para Aura Player y vuelve a intentar",
                    Toast.LENGTH_LONG
                ).show()
                val permIntent = Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(permIntent)
                return
            }

            val contentUri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )

            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
            context.startActivity(installIntent)
        } catch (e: Exception) {
            AuraLogger.e(TAG, "No se pudo lanzar el instalador de APK", e)
            Toast.makeText(
                context,
                "No se pudo abrir el instalador de APK: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
