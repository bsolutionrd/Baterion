package com.baterion.app.service

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.baterion.app.R
import com.baterion.app.data.BatteryReader
import com.baterion.app.data.ChargeLimit
import com.baterion.app.data.Repository
import com.baterion.app.domain.Calc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Tiles en ajustes rápidos (2.3.0): límite de carga y modo de paso
 * sin abrir la app. El estado refleja la intención guardada y, al
 * tocar, se aplica de verdad en el limitador de Samsung (vía Shizuku
 * si falta el permiso). Sin permiso el tile vuelve a su estado real
 * y la app lo explica en Cargando; nunca finge estar activo.
 */
class ChargeLimitTile : TileService() {
    override fun onStartListening() { refresh() }
    override fun onClick() {
        val ctx = applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val repo = Repository(ctx)
            val prefs = repo.prefsStore.prefs.first()
            val turnOn = !prefs.chargeLimitOn
            // Al activar el límite, el umbral de paso se recorta a él.
            repo.prefsStore.update {
                it.copy(
                    chargeLimitOn = turnOn,
                    passThroughPct = Calc.clampPassThroughPct(
                        it.passThroughPct, turnOn, it.chargeLimitPct
                    )
                )
            }
            if (turnOn) {
                val snap = BatteryReader.read(ctx)
                val session = repo.prefsStore.session.first()
                val limit = repo.effectiveLimit(
                    prefs.copy(chargeLimitOn = true), snap, session
                ) ?: prefs.chargeLimitPct
                ChargeLimit.apply(
                    ctx, limit, prefs.rechargeLevelPct, prefs.rechargeApplyAfterMax
                )
            } else {
                ChargeLimit.disable(ctx)
                repo.prefsStore.update { it.copy(passThroughOn = false) }
            }
            // 2.7.4: cambiar el límite reconcilia el bypass ya.
            repo.reconcilePassThrough()
            refresh()
            PassThroughTile.requestUpdate(ctx)
        }
    }

    private fun refresh() {
        val ctx = applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val repo = Repository(ctx)
            val prefs = repo.prefsStore.prefs.first()
            val sys = ChargeLimit.read(ctx)
            val snap = BatteryReader.read(ctx)
            val session = repo.prefsStore.session.first()
            val eff = repo.effectiveLimit(prefs, snap, session)
            qsTile?.apply {
                label = "Límite de carga"
                icon = Icon.createWithResource(ctx, R.drawable.ic_notification)
                state = if (prefs.chargeLimitOn && sys.protectBattery == 1)
                    Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= 29) {
                    subtitle = when {
                        prefs.chargeLimitOn && sys.protectBattery == 1 ->
                            "Activo · ${eff ?: sys.threshold ?: prefs.chargeLimitPct}%"
                        prefs.chargeLimitOn -> "Guardado · pendiente de aplicar"
                        else -> "Apagado"
                    }
                }
                updateTile()
            }
        }
    }

    companion object {
        fun requestUpdate(context: Context) {
            TileService.requestListeningState(
                context, ComponentName(context, ChargeLimitTile::class.java)
            )
        }
    }
}

class PassThroughTile : TileService() {
    override fun onStartListening() { refresh() }
    override fun onClick() {
        val ctx = applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val repo = Repository(ctx)
            val prefs = repo.prefsStore.prefs.first()
            val turnOn = !prefs.passThroughOn
            // Al activar, umbral manual tal cual (2.7.4): no se
            // iguala al límite ni se migra.
            val passThr = Calc.effectivePassThroughPct(
                prefs.passThroughPct, prefs.chargeLimitOn,
                prefs.chargeLimitPct
            )
            repo.prefsStore.update {
                it.copy(passThroughOn = turnOn, passThroughPct = passThr)
            }
            val snap = BatteryReader.read(ctx)
            // Por debajo del umbral manual: apagado, carga normal.
            val want = Calc.passThroughDecision(
                enabled = turnOn, pluggedIn = snap.pluggedIn,
                level = snap.level, passPct = prefs.passThroughPct,
                limitOn = prefs.chargeLimitOn,
                limitPct = prefs.chargeLimitPct
            )
            if (ChargeLimit.hasPermission(ctx) || ChargeLimit.grantViaShizuku(ctx)) {
                ChargeLimit.putPassThrough(ctx, want)
            }
            refresh()
        }
    }

    private fun refresh() {
        val ctx = applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val repo = Repository(ctx)
            val prefs = repo.prefsStore.prefs.first()
            val sys = ChargeLimit.read(ctx)
            val snap = BatteryReader.read(ctx)
            val status = Calc.passThroughStatus(
                prefs.passThroughOn, snap.pluggedIn, snap.level,
                prefs.passThroughPct, sys.passThrough, sys.hasPermission
            )
            qsTile?.apply {
                label = "Modo de paso"
                icon = Icon.createWithResource(ctx, R.drawable.ic_notification)
                state = if (status == Calc.PassThroughStatus.ACTIVE)
                    Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= 29) {
                    subtitle = when (status) {
                        Calc.PassThroughStatus.ACTIVE ->
                            "Activo · usando el cargador"
                        Calc.PassThroughStatus.WAITING_LEVEL ->
                            "Cargando normal hasta " +
                                "${prefs.passThroughPct}%"
                        Calc.PassThroughStatus.WAITING_PLUG -> "En espera · enchufa"
                        Calc.PassThroughStatus.DISABLED -> "Apagado"
                        else -> "No se activó"
                    }
                }
                updateTile()
            }
        }
    }

    companion object {
        fun requestUpdate(context: Context) {
            TileService.requestListeningState(
                context, ComponentName(context, PassThroughTile::class.java)
            )
        }
    }
}
