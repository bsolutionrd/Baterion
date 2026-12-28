package com.baterion.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.baterion.app.MainActivity
import com.baterion.app.R
import com.baterion.app.domain.StatusBarBattery

/**
 * Icono de batería propio de Baterion sobre la barra de estado
 * (2.6.4, «Solo icono» en Samsung moderno): Samsung ya no deja
 * quitar el número de su píldora, así que Baterion oculta la
 * píldora entera con `icon_blacklist` y dibuja este icono — sin
 * número, con el nivel real y rayo al cargar — en la esquina
 * superior derecha, donde estaba la píldora.
 *
 * Es un overlay del usuario, elegido por él en Mods: ventana no
 * tocable ni enfocable, servicio en primer plano con notificación
 * visible (specialUse) y permiso «mostrar sobre otras apps»
 * concedido por el usuario. Se detiene al elegir otra opción, al
 * restaurar el original o al apagar el maestro de Mods; si el
 * permiso se revoca, el servicio se para solo.
 */
class BatteryIconOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var iconView: BatteryIconView? = null
    private var batteryReceiver: BroadcastReceiver? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        if (!Settings.canDrawOverlays(this)) {
            // Permiso revocado o nunca concedido: sin ventana no
            // hay icono; no quedarse corriendo en vacío.
            running = false
            stopSelf()
            return START_NOT_STICKY
        }
        createChannel()
        startForegroundWith(notification())
        if (!showIcon()) {
            running = false
            stopSelf()
            return START_NOT_STICKY
        }
        registerBatteryReceiver()
        running = true
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        batteryReceiver?.let {
            try { unregisterReceiver(it) } catch (e: Exception) {}
        }
        batteryReceiver = null
        iconView?.let { view ->
            try { windowManager?.removeView(view) } catch (e: Exception) {}
        }
        iconView = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Giro / tema claro-oscuro: recolocar y repintar con el
        // color que toca; la gravedad END sigue la esquina.
        iconView?.let { view ->
            view.refreshTheme()
            try {
                windowManager?.updateViewLayout(view, layoutParams())
            } catch (e: Exception) {
                // Si la ventana ya no existe, el próximo arranque
                // del servicio la vuelve a poner.
            }
        }
    }

    /** Pone la ventana del icono; true si quedó puesta. */
    private fun showIcon(): Boolean {
        if (iconView != null) return true
        val wm = getSystemService(WindowManager::class.java) ?: return false
        val view = BatteryIconView(this)
        return try {
            wm.addView(view, layoutParams())
            windowManager = wm
            iconView = view
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Esquina superior derecha, dentro de la barra de estado:
     * ~36x22 dp, centrado vertical en la barra, sin tocar ni
     * robar foco. LAYOUT_IN_SCREEN para llegar a la franja de la
     * barra; los iconos del sistema se dibujan encima, así que si
     * Samsung ignora `icon_blacklist` su píldora se seguirá viendo
     * (el mensaje de Mods lo dice).
     */
    private fun layoutParams(): WindowManager.LayoutParams {
        val density = resources.displayMetrics.density
        val width = (36 * density).toInt()
        val height = (22 * density).toInt()
        val statusBarHeight = statusBarHeightPx()
        val y = ((statusBarHeight - height) / 2).coerceAtLeast(0)
        val params = WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.END
        params.x = (6 * density).toInt()
        params.y = y
        if (Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams
                    .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return params
    }

    private fun statusBarHeightPx(): Int {
        val id = resources.getIdentifier(
            "status_bar_height", "dimen", "android"
        )
        val fromRes = if (id > 0) {
            runCatching { resources.getDimensionPixelSize(id) }
                .getOrDefault(0)
        } else {
            0
        }
        return if (fromRes > 0) {
            fromRes
        } else {
            (24 * resources.displayMetrics.density).toInt()
        }
    }

    /**
     * Nivel real desde ACTION_BATTERY_CHANGED (sticky: al registrar
     * llega el estado actual sin esperar al próximo cambio).
     */
    private fun registerBatteryReceiver() {
        if (batteryReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                applyBatteryIntent(intent)
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(
                    receiver, filter, Context.RECEIVER_NOT_EXPORTED
                )
            } else {
                registerReceiver(receiver, filter)
            }
        } catch (e: Exception) {
            null
        }
        batteryReceiver = receiver
        sticky?.let { applyBatteryIntent(it) }
    }

    private fun applyBatteryIntent(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged != 0
        iconView?.setBattery(
            StatusBarBattery.overlayFillFraction(level, scale),
            charging
        )
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
            ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Icono de batería en la barra",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Icono propio de Baterion sin número " +
                    "en la barra de estado («Solo icono»)"
                setShowBadge(false)
            }
        )
    }

    private fun notification(): Notification {
        val pending = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or
                PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Solo icono en la barra")
            .setContentText(
                "Icono de batería de Baterion activo, sin número. " +
                    "Se cambia en Mods → Batería en la barra."
            )
            .setContentIntent(pending)
            .setOngoing(true)
            .setShowWhen(false)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setNumber(0)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setLocalOnly(true)
            .build()
    }

    private fun startForegroundWith(notif: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIF_ID, notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    companion object {
        private const val CHANNEL_ID = "baterion_icono_barra"
        private const val NOTIF_ID = 1007

        /** true con la ventana puesta (mismo proceso). */
        @Volatile
        var running: Boolean = false
            private set

        fun canDraw(context: Context): Boolean =
            Settings.canDrawOverlays(context)

        /** Arranca el servicio; false si Android no lo dejó. */
        fun start(context: Context): Boolean = try {
            context.startForegroundService(
                Intent(context, BatteryIconOverlayService::class.java)
            )
            true
        } catch (e: Exception) {
            false
        }

        fun stop(context: Context) {
            try {
                context.stopService(
                    Intent(context, BatteryIconOverlayService::class.java)
                )
            } catch (e: Exception) {
                // Ya parado: nada que hacer.
            }
            running = false
        }
    }
}

/**
 * Dibujo del icono: contorno de batería con terminal, relleno
 * según el nivel real y rayo cuando carga. Sin número. Color
 * según tema (blanco en oscuro, oscuro en claro) con halo del
 * color contrario para que se lea sobre cualquier barra.
 */
private class BatteryIconView(context: Context) : View(context) {

    private var fraction: Float = 0f
    private var charging: Boolean = false
    private var nightMode: Boolean = isNightMode()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setBattery(newFraction: Float, newCharging: Boolean) {
        fraction = newFraction.coerceIn(0f, 1f)
        charging = newCharging
        invalidate()
    }

    fun refreshTheme() {
        nightMode = isNightMode()
        invalidate()
    }

    private fun isNightMode(): Boolean =
        (resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val density = resources.displayMetrics.density
        val main = if (nightMode) Color.WHITE else Color.rgb(32, 33, 36)
        val halo = if (nightMode) {
            Color.argb(140, 0, 0, 0)
        } else {
            Color.argb(160, 255, 255, 255)
        }
        val low = fraction in 0.001f..0.20f && !charging
        val fillColor = if (low) Color.rgb(255, 82, 82) else main

        // Cuerpo: deja sitio a la derecha para el terminal.
        val capWidth = 2.4f * density
        val body = RectF(
            1.6f * density,
            3.4f * density,
            width - capWidth - 1.2f * density,
            height - 3.4f * density
        )
        val radius = 3.2f * density

        // Halo del contorno (legible sobre barra clara u oscura).
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3.4f * density
        paint.color = halo
        canvas.drawRoundRect(body, radius, radius, paint)

        // Contorno principal.
        paint.strokeWidth = 1.6f * density
        paint.color = main
        canvas.drawRoundRect(body, radius, radius, paint)

        // Terminal (la puntita de la derecha).
        paint.style = Paint.Style.FILL
        paint.color = main
        val capHeight = body.height() * 0.42f
        val cap = RectF(
            body.right + 0.8f * density,
            body.centerY() - capHeight / 2f,
            body.right + 0.8f * density + capWidth,
            body.centerY() + capHeight / 2f
        )
        canvas.drawRoundRect(cap, 1.2f * density, 1.2f * density, paint)

        // Relleno según nivel real, dentro del contorno.
        val inset = 2.2f * density
        val inner = RectF(
            body.left + inset,
            body.top + inset,
            body.right - inset,
            body.bottom - inset
        )
        if (fraction > 0f && inner.width() > 0f) {
            val filled = RectF(
                inner.left,
                inner.top,
                inner.left + inner.width() * fraction,
                inner.bottom
            )
            paint.color = fillColor
            canvas.drawRoundRect(
                filled, 1.6f * density, 1.6f * density, paint
            )
        }

        // Rayo de carga, centrado, ámbar con borde oscuro fino.
        if (charging) {
            val cx = body.centerX()
            val cy = body.centerY()
            val boltH = body.height() * 0.78f
            val boltW = boltH * 0.52f
            val bolt = Path().apply {
                moveTo(cx + boltW * 0.18f, cy - boltH / 2f)
                lineTo(cx - boltW / 2f, cy + boltH * 0.10f)
                lineTo(cx - boltW * 0.04f, cy + boltH * 0.10f)
                lineTo(cx - boltW * 0.18f, cy + boltH / 2f)
                lineTo(cx + boltW / 2f, cy - boltH * 0.10f)
                lineTo(cx + boltW * 0.04f, cy - boltH * 0.10f)
                close()
            }
            paint.style = Paint.Style.FILL
            paint.color = Color.rgb(255, 179, 0)
            canvas.drawPath(bolt, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 0.8f * density
            paint.color = Color.argb(170, 0, 0, 0)
            canvas.drawPath(bolt, paint)
        }
    }
}
