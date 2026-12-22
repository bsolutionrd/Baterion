package com.baterion.app.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import android.widget.Toast

/** Acciones que abren ajustes exactos del sistema. Baterion nunca cambia
 *  ajustes por el usuario: lo lleva a la pantalla y él toca. */
object AppActions {

    private fun start(context: Context, intent: Intent): Boolean = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        android.util.Log.w("Baterion", "No se pudo abrir ${intent.action}", e)
        false
    }

    private fun component(context: Context, pkg: String, cls: String): Boolean =
        start(context, Intent().setComponent(ComponentName(pkg, cls)))

    fun openUsageAccess(context: Context): Boolean =
        start(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))

    fun openAppInfo(context: Context, pkg: String): Boolean = start(
        context,
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
    )

    /** Suspender = llevar a la info de la app, donde Samsung deja limitar/deshabilitar. */
    fun suspendApp(context: Context, pkg: String): Boolean = openAppInfo(context, pkg)

    /** Intent del desinstalador del sistema, para lanzarlo desde la
     *  actividad de Baterion (sin tarea nueva: con FLAG_ACTIVITY_NEW_TASK
     *  el diálogo de Samsung quedaba sobre una pantalla en negro). */
    fun uninstallIntent(pkg: String): Intent =
        Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:$pkg"))

    fun uninstallFallbackIntent(pkg: String): Intent =
        Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))

    /** ¿Sigue instalado el paquete? Para no afirmar una desinstalación
     *  que no ocurrió (cancelada o fallida). */
    fun isInstalled(context: Context, pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: Exception) {
        false
    }

    fun uninstallApp(context: Context, pkg: String, isSystem: Boolean) {
        if (isSystem) {
            Toast.makeText(
                context,
                "No se puede desinstalar: es una app del sistema. Puedes limitarla en Ajustes.",
                Toast.LENGTH_LONG
            ).show()
            openAppInfo(context, pkg)
            return
        }
        // Ruta principal: el desinstalador explícito del sistema. Requiere
        // REQUEST_DELETE_PACKAGES en el manifiesto (Android 9+); sin ese
        // permiso la actividad se cerraba en silencio y el botón no hacía
        // nada. Respaldo: ACTION_DELETE clásico, y por último la info de
        // la app con aviso. Nunca botón muerto.
        val uri = Uri.parse("package:$pkg")
        if (start(context, Intent(Intent.ACTION_UNINSTALL_PACKAGE, uri))) return
        if (start(context, Intent(Intent.ACTION_DELETE, uri))) return
        Toast.makeText(
            context,
            "Android no abrió el desinstalador. Te llevo a la información " +
                "de la app para desinstalarla desde ahí.",
            Toast.LENGTH_LONG
        ).show()
        openAppInfo(context, pkg)
    }

    /** ¿Puede Baterion instalar la actualización descargada? (Android 8+) */
    fun canInstallPackages(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    /** Ajustes → permitir «instalar apps desconocidas» para Baterion. */
    fun openUnknownSourcesSettings(context: Context): Boolean = start(
        context,
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )
    )

    /** Abre el instalador del sistema con el APK ya descargado en la app. */
    fun installApk(context: Context, apk: File): Boolean {
        if (!apk.exists() || apk.length() == 0L) return false
        val uri = try {
            FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", apk
            )
        } catch (e: Exception) {
            return false
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return start(context, intent)
    }

    fun openBatterySettings(context: Context): Boolean {
        // Cuidado del dispositivo (Samsung) -> Batería; si no, ajustes de batería genéricos.
        if (component(context, "com.samsung.android.lool",
                "com.samsung.android.sm.battery.ui.BatteryActivity")) return true
        if (component(context, "com.samsung.android.lool",
                "com.samsung.android.sm.ui.care.SmartManagerDashBoardActivity")) return true
        return start(context, Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) ||
            start(context, Intent(Settings.ACTION_SETTINGS))
    }

    fun openBackgroundLimits(context: Context): Boolean {
        // Límites de uso en segundo plano (suspensión profunda) en Samsung.
        if (component(context, "com.samsung.android.lool",
                "com.samsung.android.sm.battery.ui.setting.BackgroundUsageLimitsActivity")) return true
        return openBatterySettings(context)
    }

    fun openAlwaysOnDisplay(context: Context): Boolean {
        if (component(context, "com.samsung.android.app.aodservice",
                "com.samsung.android.app.aodservice.settings.AodSettingsActivity")) return true
        return start(context, Intent(Settings.ACTION_DISPLAY_SETTINGS))
    }

    fun openDisplaySettings(context: Context): Boolean =
        start(context, Intent(Settings.ACTION_DISPLAY_SETTINGS))

    fun openBatterySaverSettings(context: Context): Boolean =
        start(context, Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) ||
            openBatterySettings(context)

    fun openWirelessSettings(context: Context): Boolean =
        start(context, Intent(Settings.ACTION_WIRELESS_SETTINGS)) ||
            start(context, Intent(Settings.ACTION_SETTINGS))

    fun openLocationSettings(context: Context): Boolean =
        start(context, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))

    fun openOneUiHomeInfo(context: Context): Boolean =
        openAppInfo(context, "com.sec.android.app.launcher")

    fun openAutoRestart(context: Context): Boolean {
        if (component(context, "com.samsung.android.lool",
                "com.samsung.android.sm.battery.ui.setting.AutoRestartActivity")) return true
        return openBatterySettings(context)
    }

    fun openWriteSettings(context: Context): Boolean = start(
        context,
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
    )

    fun canWriteSettings(context: Context): Boolean = Settings.System.canWrite(context)

    fun shareText(context: Context, title: String, text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        start(context, Intent.createChooser(intent, title))
    }

    const val SPONSORS_URL = "https://github.com/sponsors/bsolutionrd"
    fun openDonate(context: Context): Boolean =
        start(context, Intent(Intent.ACTION_VIEW, Uri.parse(SPONSORS_URL)))
}
