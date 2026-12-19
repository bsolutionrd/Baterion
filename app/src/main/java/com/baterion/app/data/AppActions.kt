package com.baterion.app.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast

/** Acciones que abren ajustes exactos del sistema. Baterion nunca cambia
 *  ajustes por el usuario: lo lleva a la pantalla y él toca. */
object AppActions {

    private fun start(context: Context, intent: Intent): Boolean = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (e: Exception) {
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
        start(context, Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")))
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

    /** Abre una URL https en el navegador (descarga de la actualización). */
    fun openUrl(context: Context, url: String): Boolean =
        if (url.startsWith("https://"))
            start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        else false
}
