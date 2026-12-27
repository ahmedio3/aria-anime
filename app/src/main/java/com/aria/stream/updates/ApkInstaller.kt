package com.aria.stream.updates

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

sealed class InstallOutcome {
    data object Started : InstallOutcome()
    data object NeedsPermission : InstallOutcome()
    data class Failed(val reason: String) : InstallOutcome()
}

object ApkInstaller {

    fun canInstall(context: Context): Boolean =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            true
        } else {
            context.packageManager.canRequestPackageInstalls()
        }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun install(context: Context, apk: File): InstallOutcome {
        if (!canInstall(context)) return InstallOutcome.NeedsPermission
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.files",
                apk
            )
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            InstallOutcome.Started
        } catch (e: ActivityNotFoundException) {
            InstallOutcome.Failed("لا يوجد تطبيق لتثبيت الحزم")
        } catch (e: SecurityException) {
            InstallOutcome.Failed("ليس لديك إذن للتثبيت من هذا المصدر")
        } catch (e: Exception) {
            InstallOutcome.Failed("تعذر فتح المثبّت")
        }
    }
}
