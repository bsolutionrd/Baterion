package com.baterion.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.baterion.app.data.Autonomy260
import com.baterion.app.data.Features260Data
import com.baterion.app.data.LockAod260
import com.baterion.app.domain.Calc
import com.baterion.app.domain.Features260
import com.baterion.app.domain.Features260Extra
import com.baterion.app.ui.components.BCard
import com.baterion.app.ui.components.DividerLine
import com.baterion.app.ui.components.InfoRow
import com.baterion.app.ui.components.NoteText
import com.baterion.app.ui.components.PrimaryButton
import com.baterion.app.ui.components.SecondaryButton
import com.baterion.app.ui.components.SectionTitle
import com.baterion.app.ui.components.MeaningText
import com.baterion.app.ui.components.LogoMark
import com.baterion.app.ui.components.SimpleLineChart
import com.baterion.app.ui.components.SliderRow
import com.baterion.app.ui.components.ToggleRow
import com.baterion.app.viewmodel.MainViewModel
import com.baterion.app.ui.theme.LocalPalette
import com.baterion.app.viewmodel.UiState
import kotlin.math.roundToInt

/** Tarjetas 2.6.0: presets, alarma, avisos, Qi, estadísticas y más. */
@Composable
fun Features260Cards(state: UiState, vm: MainViewModel) {
    val prefs = state.prefs
    val context = LocalContext.current

    Spacer(Modifier.height(14.dp))
    SectionTitle("Presets de un toque")
    BCard {
        NoteText(
            "Un toque deja toda la carga coherente. Ojo: apaga viaje, " +
                "Wi-Fi, cine, carga lenta y horarios múltiples que " +
                "pudieran pisar el preset."
        )
        Features260.ChargePreset.values().forEach { preset ->
            Spacer(Modifier.height(10.dp))
            NoteText("${preset.title}: ${preset.description}")
            Spacer(Modifier.height(6.dp))
            PrimaryButton("Aplicar: ${preset.title}") { vm.applyPreset260(preset) }
        }
    }

    Spacer(Modifier.height(14.dp))
    SectionTitle("Despertador y avisos de noche")
    BCard {
        val alarm = remember(prefs.smartAlarmOn) {
            Features260Data.smartAlarmDecision(
                context, prefs.smartAlarmOn, System.currentTimeMillis()
            )
        }
        ToggleRow(
            "Despertador inteligente",
            "Pone «carga completa» a la hora de tu próxima alarma del sistema.",
            prefs.smartAlarmOn
        ) { vm.setSmartAlarm(it) }
        if (prefs.smartAlarmOn) {
            InfoRow(
                "Próxima alarma",
                alarm.target?.let {
                    "%02d:%02d".format(it.hour, it.minute)
                } ?: "Sin alarma válida (honesto: no se inventa)"
            )
        }
        DividerLine()
        ToggleRow(
            "Aviso si olvidas enchufarlo",
            "A la hora elegida, si no está enchufado y va bajo de batería.",
            prefs.forgetPlugOn
        ) { vm.setForgetPlug(it, prefs.forgetPlugHour, prefs.forgetPlugPct) }
        if (prefs.forgetPlugOn) {
            SliderRow(
                "Hora del aviso", "Antes de dormir.",
                prefs.forgetPlugHour.toFloat(), 18f..23f,
                "${prefs.forgetPlugHour}:00"
            ) { vm.setForgetPlug(true, it.roundToInt(), prefs.forgetPlugPct) }
            SliderRow(
                "Avisar si va por debajo de", "Nivel de batería.",
                prefs.forgetPlugPct.toFloat(), 10f..80f,
                "${prefs.forgetPlugPct}%"
            ) { vm.setForgetPlug(true, prefs.forgetPlugHour, it.roundToInt()) }
        }
        DividerLine()
        ToggleRow(
            "Modo avión de noche",
            "Vía Shizuku si el sistema lo acepta; se restaura solo al " +
                "terminar. Si falla, no se queda puesto.",
            prefs.airplaneNightOn
        ) {
            vm.setAirplaneNight(it, prefs.airplaneStartHour, prefs.airplaneEndHour)
        }
        if (prefs.airplaneNightOn) {
            SliderRow(
                "Empieza a las", "Modo avión nocturno.",
                prefs.airplaneStartHour.toFloat(), 20f..23f,
                "${prefs.airplaneStartHour}:00"
            ) { vm.setAirplaneNight(true, it.roundToInt(), prefs.airplaneEndHour) }
            SliderRow(
                "Termina a las", "Se restaura el estado anterior.",
                prefs.airplaneEndHour.toFloat(), 4f..9f,
                "${prefs.airplaneEndHour}:00"
            ) { vm.setAirplaneNight(true, prefs.airplaneStartHour, it.roundToInt()) }
        }
        DividerLine()
        ToggleRow(
            "No molestar por batería baja",
            "Silencia avisos no urgentes al bajar del nivel. Necesita " +
                "que concedas acceso a No molestar.",
            prefs.dndLowOn
        ) { vm.setDndLow(it, prefs.dndLowPct) }
        if (prefs.dndLowOn) {
            SliderRow(
                "Activar por debajo de", "Se quita solo al recuperar carga.",
                prefs.dndLowPct.toFloat(), 5f..50f, "${prefs.dndLowPct}%"
            ) { vm.setDndLow(true, it.roundToInt()) }
            if (!Features260Data.dndAccessGranted(context)) {
                Spacer(Modifier.height(8.dp))
                SecondaryButton("Conceder acceso a No molestar") {
                    runCatching {
                        context.startActivity(
                            Features260Data.dndAccessSettingsIntent()
                        )
                    }
                }
            }
        }
    }

    Spacer(Modifier.height(14.dp))
    SectionTitle("Carga inalámbrica y cargador")
    BCard {
        ToggleRow(
            "Límite propio para carga inalámbrica (Qi)",
            "Distinto del cable, con aviso de calor más temprano. " +
                "Baterion no puede apagar la base: te avisa.",
            prefs.wirelessLimitOn
        ) {
            vm.setWirelessLimit(it, prefs.wirelessLimitPct, prefs.wirelessHeatAlertC)
        }
        if (prefs.wirelessLimitOn) {
            SliderRow(
                "Límite inalámbrico", "Para la base Qi.",
                prefs.wirelessLimitPct.toFloat(), 40f..100f,
                "${prefs.wirelessLimitPct}%"
            ) { vm.setWirelessLimit(true, it.roundToInt(), prefs.wirelessHeatAlertC) }
            SliderRow(
                "Aviso de calor Qi", "Temperatura al cargar sin cable.",
                prefs.wirelessHeatAlertC.toFloat(), 35f..50f,
                "${prefs.wirelessHeatAlertC} °C"
            ) { vm.setWirelessLimit(true, prefs.wirelessLimitPct, it.roundToInt()) }
        }
        DividerLine()
        ToggleRow(
            "Detector de cargador inestable",
            "Estimación por voltaje y vatios de la sesión; puede ser " +
                "cable, cargador, calor o el propio teléfono.",
            prefs.unstableChargerOn
        ) { vm.setUnstableCharger(it) }
        DividerLine()
        SectionTitle("Estadísticas por cargador")
        val stats = remember(state.chargeHistory) {
            Features260Extra.chargerStats(state.chargeHistory)
        }
        if (stats.isEmpty()) {
            NoteText("Sin sesiones suficientes todavía para agrupar cargadores.")
        } else {
            stats.forEach { s ->
                InfoRow(s.label, "${s.sessions} sesiones")
                InfoRow(
                    "Velocidad media",
                    "${s.avgRatePerHour?.let { Calc.fmt1(it) } ?: "—"} %/h · calor medio " +
                        "${s.avgMaxTempC?.let { Calc.fmt1(it) } ?: "—"} °C"
                )
            }
            NoteText(
                "Android no identifica el cargador: se agrupa por tipo y " +
                    "vatios máximos, así que dos parecidos pueden mezclarse."
            )
        }
    }

    Spacer(Modifier.height(14.dp))
    SectionTitle("Salud y señales")
    BCard {
        val trend = remember(state.monthHealth) {
            Features260Extra.healthTrend(
                state.monthHealth, System.currentTimeMillis()
            )
        }
        SectionTitle("Salud por mes y fecha al 80%")
        NoteText(Features260Extra.healthTrendText(trend))
        DividerLine()
        ToggleRow(
            "Aviso de posible batería dañada",
            "Por señales del sistema (salud, temperatura, voltaje). " +
                "Nunca es un diagnóstico seguro.",
            prefs.swollenAlertOn
        ) { vm.setSwollenAlert(it) }
        val signals = Features260Extra.batterySignals(
            healthCode = Features260Extra.healthCodeFromLabel(state.battery.health),
            tempC = state.battery.tempC,
            voltageV = state.battery.voltageV,
            present = state.battery.present,
            levelPct = state.battery.level,
            healthPercent = state.health.realPercent
        )
        NoteText(signals.advice)
        signals.signals.forEach { NoteText("• $it") }
    }

    Spacer(Modifier.height(14.dp))
    SectionTitle("Noche, autonomía y accesos")
    BCard {
        val nights = state.nightReports
        val cmp = Features260.compareNightReports(
            nights.getOrNull(0), nights.getOrNull(1)
        )
        SectionTitle("Comparar con ayer")
        NoteText(
            cmp?.text ?: "Aún no hay dos noches medidas para comparar."
        )
        DividerLine()
        SectionTitle("Temperatura al cargar")
        val tempPoints = state.chargeHistory.take(12).reversed()
            .map { it.maxTempC.toFloat() }
        if (tempPoints.size >= 2) {
            SimpleLineChart(tempPoints)
            NoteText(
                "Temperatura máxima de tus últimas ${tempPoints.size} " +
                    "cargas registradas."
            )
        } else {
            NoteText("Sin cargas suficientes para la gráfica de temperatura.")
        }
        DividerLine()
        ToggleRow(
            "Modo bolsillo mejorado",
            "Con el sensor de proximidad: avisa si la pantalla sigue " +
                "encendida tapada en el bolsillo.",
            prefs.pocketProOn
        ) { vm.setPocketPro(it) }
        DividerLine()
        SectionTitle("Historial de límites aplicados")
        val limitNights = remember(state.limitAppliedHistory) {
            Features260Extra.limitHistoryByNight(
                Features260Extra.decodeLimitHistory(state.limitAppliedHistory)
            )
        }
        if (limitNights.isEmpty()) {
            NoteText("Todavía no hay límites registrados por noche.")
        } else {
            limitNights.take(7).forEach { night ->
                NoteText(Features260Extra.limitNightSummaryText(night))
            }
        }
        DividerLine()
        SectionTitle("Prueba de autonomía antes/después")
        val autonomy = remember(prefs.drainBeforePerHour, prefs.drainAfterPerHour) {
            Autonomy260.compareFromPrefs(prefs)
        }
        NoteText(
            autonomy?.reportText
                ?: "Haz la prueba antes y después en Drenaje para comparar."
        )
        if (autonomy != null) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Compartir informe") {
                runCatching {
                    context.startActivity(
                        Autonomy260.shareIntent(autonomy.reportText)
                    )
                }
            }
        }
        DividerLine()
        SectionTitle("Accesos en bloqueo / Always On")
        val access = remember { LockAod260.probe(context) }
        NoteText(access.honestNote)
        access.options.filter { it.available }.forEach { opt ->
            Spacer(Modifier.height(6.dp))
            NoteText("${opt.title}: ${opt.detail}")
        }
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Añadir tile de límite") {
            LockAod260.requestAddTile(context, Features260Extra.AccessRoute.TILE_LIMITE)
        }
        Spacer(Modifier.height(6.dp))
        SecondaryButton("Abrir ajustes Always On") {
            LockAod260.openAodSettings(context)
        }
    }
    Spacer(Modifier.height(14.dp))
    SectionTitle("Ahorro por app")
    BCard {
        NoteText(
            "Pon apps pesadas en reposo profundo guiado con un toque, " +
                "vía Shizuku si el sistema lo acepta. Se verifica " +
                "leyendo de vuelta; si no se aplicó, se dice."
        )
        val heavy = state.apps.filter { !it.systemApp }.take(5)
        if (heavy.isEmpty()) {
            NoteText("Sin datos de uso todavía para señalar apps pesadas.")
        } else {
            heavy.forEach { app ->
                Spacer(Modifier.height(8.dp))
                InfoRow(app.label, "estimación por tiempo de uso")
                SecondaryButton("Reposo profundo: ${app.label}") {
                    vm.applyAppSaving(app.packageName, app.label)
                }
            }
        }
        state.modsMessage?.let {
            Spacer(Modifier.height(8.dp)); NoteText(it)
        }
    }
    Column { Spacer(Modifier.height(4.dp)) }
}

/** Vista previa: aviso fijo arriba (en vivo), configurable con vista previa
 *  en vivo de cómo se verá. Solo se muestra lo encendido con dato real. */
@Composable
fun LiveNotificationCard(state: UiState, vm: MainViewModel) {
    val p = LocalPalette.current
    val prefs = state.prefs
    val battery = state.battery
    SectionTitle("Aviso fijo arriba (en vivo)")
    BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        MeaningText(
            "Elige qué datos se ven arriba, siempre a la vista. " +
                "La vista previa se actualiza mientras lo configuras."
        )
        Spacer(Modifier.height(12.dp))
        // Vista previa de la notificación, como en el diseño aprobado.
        val parts = buildList {
            if (prefs.notifShowLevel) add("${battery.level}%")
            if (prefs.notifShowLimit) add(
                state.effectiveLimitPct?.let { "límite $it%" } ?: "sin límite"
            )
            if (prefs.notifShowTemp) add("${Calc.fmt1(battery.tempC)} °C")
            if (prefs.notifShowDrain) state.session?.drainOffPerHour?.let {
                add("−${Calc.fmt1(it)}%/h")
            }
            if (prefs.notifShowCurrent) battery.currentMa?.let {
                add("${Calc.fmtInt(it)} mA")
            }
            if (prefs.notifShowVoltage) add("${Calc.fmt2(battery.voltageV)} V")
            if (prefs.notifShowEta) state.prediction?.let {
                add("quedan ${Calc.fmtDuration((it.hoursLeft * 60).toLong())}")
            }
            if (prefs.notifShowHz) add("Hz según pantalla")
        }
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(p.surfaceAlt)
                .border(1.dp, p.border, RoundedCornerShape(8.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LogoMark(18.dp)
                Spacer(Modifier.width(8.dp))
                Text("Baterion · ahora", color = p.textSecondary,
                    fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(5.dp))
            Text(
                if (parts.isEmpty()) "Sin datos elegidos"
                else parts.joinToString("  ·  "),
                color = p.text, fontSize = 14.sp, fontWeight = FontWeight.Medium
            )
            if (!prefs.monitorOn || prefs.hideNotification) {
                Spacer(Modifier.height(4.dp))
                NoteText(
                    "Ahora mismo no se ve arriba: " +
                        if (!prefs.monitorOn) "el monitor está apagado."
                        else "la notificación está oculta (arriba puedes mostrarla)."
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Qué datos se ven", color = p.textSecondary, fontSize = 13.sp,
            fontWeight = FontWeight.Bold)
        ToggleRow("Porcentaje de batería", null, prefs.notifShowLevel) {
            vm.setNotifFields(it, prefs.notifShowLimit, prefs.notifShowHz, prefs.notifShowTemp)
        }
        DividerLine()
        ToggleRow("Límite de carga vigente", null, prefs.notifShowLimit) {
            vm.setNotifFields(prefs.notifShowLevel, it, prefs.notifShowHz, prefs.notifShowTemp)
        }
        DividerLine()
        ToggleRow("Ritmo de bajada (%/h)", null, prefs.notifShowDrain) {
            vm.setNotifExtra(it, prefs.notifShowCurrent, prefs.notifShowVoltage, prefs.notifShowEta)
        }
        DividerLine()
        ToggleRow("Corriente (mA)", null, prefs.notifShowCurrent) {
            vm.setNotifExtra(prefs.notifShowDrain, it, prefs.notifShowVoltage, prefs.notifShowEta)
        }
        DividerLine()
        ToggleRow("Temperatura", null, prefs.notifShowTemp) {
            vm.setNotifFields(prefs.notifShowLevel, prefs.notifShowLimit, prefs.notifShowHz, it)
        }
        DividerLine()
        ToggleRow("Tiempo que queda", null, prefs.notifShowEta) {
            vm.setNotifExtra(prefs.notifShowDrain, prefs.notifShowCurrent, prefs.notifShowVoltage, it)
        }
        DividerLine()
        ToggleRow("Voltaje (V)", null, prefs.notifShowVoltage) {
            vm.setNotifExtra(prefs.notifShowDrain, prefs.notifShowCurrent, it, prefs.notifShowEta)
        }
        DividerLine()
        ToggleRow("Hz de la pantalla", null, prefs.notifShowHz) {
            vm.setNotifFields(prefs.notifShowLevel, prefs.notifShowLimit, it, prefs.notifShowTemp)
        }
        NoteText(
            "Solo se muestra lo que enciendas y haya dato real en ese " +
                "momento; si un dato no existe, no se inventa en el aviso."
        )
    }
}
