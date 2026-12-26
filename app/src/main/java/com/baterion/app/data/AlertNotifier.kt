package com.baterion.app.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.Manifest
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationCompat
import com.baterion.app.MainActivity
import com.baterion.app.R

/**
 * Publica las alertas de Baterion (límite de carga, temperatura, resumen).
 *
 * Puente al reloj: las alertas NO son localOnly y llevan WearableExtender,
 * así Android las puentea al Galaxy Watch / Wear OS vinculado igual que las
 * de cualquier app. La alerta de límite va por un canal de importancia alta
 * con sonido y vibración para que el reloj vibre; el resumen matutino va
 * por un canal normal. La notificación permanente del monitor, en cambio,
 * es localOnly (ver MonitorService): no debe molestar en el reloj.
 *
 * Sin badge en el icono en ningún canal (setShowBadge(false) +
 * BADGE_ICON_NONE), como pidió el usuario en la 2.0.2.
 */
object AlertNotifier {

    const val CHANNEL_MONITOR = "baterion_monitor_sin_badge"
    private const val CHANNEL_ALERTS = "baterion_alertas_reloj"
    private const val CHANNEL_SUMMARY = "baterion_resumen_sin_badge"
    private const val CHANNEL_LOUD = "baterion_desconecta_ya"
    private const val CHANNEL_UPDATES = "baterion_actualizaciones_v2"
    private const val OLD_CHANNEL_UPDATES = "baterion_actualizaciones_sin_badge"
    const val EXTRA_OPEN_UPDATE = "com.baterion.app.OPEN_UPDATE"
    private const val ID_UPDATE = 4001
    private const val OLD_CHANNEL_MONITOR = "baterion_monitor"
    private const val OLD_CHANNEL_ALERTS = "baterion_alerts"
    private const val OLD_CHANNEL_ALERTS_SIN_BADGE = "baterion_alerts_sin_badge"

    private val VIBRATION = longArrayOf(0, 250, 150, 250)

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        // Canales viejos: con badge, o con importancia normal (la importancia
        // de un canal ya creado no se puede subir; por eso canal nuevo).
        nm.deleteNotificationChannel(OLD_CHANNEL_UPDATES)
        nm.deleteNotificationChannel(OLD_CHANNEL_MONITOR)
        nm.deleteNotificationChannel(OLD_CHANNEL_ALERTS)
        nm.deleteNotificationChannel(OLD_CHANNEL_ALERTS_SIN_BADGE)
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MONITOR, "Monitor de batería",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Notificación permanente del monitor de Baterion"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ALERTS, "Alertas de batería",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Límite de carga y temperatura: suena y vibra " +
                    "en el teléfono y en el reloj"
                setShowBadge(false)
                enableVibration(true)
                vibrationPattern = VIBRATION
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SUMMARY, "Resumen de batería",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Resumen matutino del consumo nocturno"
                setShowBadge(false)
            }
        )
        // Canal nuevo en 2.1.4 con importancia alta, sonido y vibración:
        // el anterior era IMPORTANCE_DEFAULT sin sonido propio y, si el
        // usuario o One UI lo bajaban a LOW/MIN, la notificación se
        // publicaba silenciosa/oculta y la versión quedaba marcada como
        // avisada sin que él la viera. La importancia de un canal ya
        // creado no se puede subir: por eso canal nuevo.
        // «Desconecta ya» (2.3.0): canal de alarma con sonido fuerte.
        // Respeta No molestar: Android solo lo salta si el usuario da
        // acceso a No molestar a Baterion en los ajustes del sistema;
        // Baterion no lo pide ni lo finge.
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_LOUD, "Desconecta ya",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Aviso fuerte al llegar a tu límite de carga"
                setShowBadge(false)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 500, 200, 500, 200, 500)
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_UPDATES, "Actualizaciones de Baterion",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Aviso cuando hay una versión nueva de Baterion"
                setShowBadge(false)
                enableVibration(true)
                vibrationPattern = VIBRATION
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
            }
        )
    }

    /**
     * Notificación de «actualización disponible» cuando el usuario está
     * fuera de la app. Importancia alta con sonido y vibración, sin badge
     * y puenteada al reloj como las demás alertas (2.1.4; antes era
     * localOnly y silenciosa). Al tocarla se abre Baterion en el aviso de
     * actualización, desde donde se actualiza dentro de la propia app.
     */
    /** Devuelve true solo si la notificación se pudo publicar (permiso
     *  concedido y canal activo); si no, la versión no se marca avisada. */
    fun showUpdate(context: Context, info: UpdateInfo): Boolean {
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return false
        if (!nm.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) return false
        val channel = nm.getNotificationChannel(CHANNEL_UPDATES)
        // Por debajo de DEFAULT la notificación sería silenciosa u oculta:
        // no publicar ni marcar la versión como avisada (2.1.4).
        if (channel != null &&
            channel.importance < NotificationManager.IMPORTANCE_DEFAULT
        ) return false
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_UPDATE, true)
        }
        val pending = PendingIntent.getActivity(
            context, ID_UPDATE, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val summary = if (info.notes.isNotBlank()) info.notes
            else "Toca para actualizar dentro de la app."
        // Resumen en la línea corta; al expandirla, las novedades
        // completas. Al tocarla se abre el aviso con la lista entera.
        val bigText = if (info.changes.isNotEmpty())
            summary + "\n\nNovedades:\n" +
                info.changes.joinToString("\n") { "• $it" }
            else summary
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Actualización disponible: Baterion ${info.versionName}")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setNumber(0)
            .setLocalOnly(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setDefaults(NotificationCompat.DEFAULT_SOUND)
            .setVibrate(VIBRATION)
            .extend(
                NotificationCompat.WearableExtender()
                    .setHintShowBackgroundOnly(false)
                    .setBridgeTag("baterion_actualizaciones")
            )
            .build()
        nm.notify(ID_UPDATE, notification)
        return true
    }

    fun show(context: Context, alert: AlertEvent) {
        ensureChannels(context)
        val pending = PendingIntent.getActivity(
            context, alert.id, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val channel = when {
            alert.loud -> CHANNEL_LOUD
            alert.urgent -> CHANNEL_ALERTS
            else -> CHANNEL_SUMMARY
        }
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(alert.title)
            .setContentText(alert.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setNumber(0)
            // Puente al reloj: nunca localOnly en las alertas.
            .setLocalOnly(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .extend(
                NotificationCompat.WearableExtender()
                    .setHintShowBackgroundOnly(false)
                    .setBridgeTag("baterion_alertas")
            )
        if (alert.loud) {
            builder
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setDefaults(NotificationCompat.DEFAULT_SOUND)
                .setVibrate(longArrayOf(0, 500, 200, 500, 200, 500))
        } else if (alert.urgent) {
            builder
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setDefaults(NotificationCompat.DEFAULT_SOUND)
                .setVibrate(VIBRATION)
        } else {
            builder
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
        }
        context.getSystemService(NotificationManager::class.java)
            ?.notify(alert.id, builder.build())
    }
}
