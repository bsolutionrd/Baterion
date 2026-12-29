package com.baterion.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baterion.app.domain.Calc
import com.baterion.app.domain.ChargerVerdict
import com.baterion.app.domain.Protection275
import com.baterion.app.ui.components.BCard
import com.baterion.app.ui.components.DividerLine
import com.baterion.app.ui.components.InfoRow
import com.baterion.app.ui.components.NoteText
import com.baterion.app.ui.components.PrimaryButton
import com.baterion.app.ui.components.ProgressBar
import com.baterion.app.ui.components.SecondaryButton
import com.baterion.app.ui.components.SliderRow
import com.baterion.app.ui.components.ToggleRow
import com.baterion.app.ui.components.ScreenTitle
import com.baterion.app.ui.components.SectionTitle
import com.baterion.app.ui.components.SimpleLineChart
import com.baterion.app.ui.components.QuestionHeader
import com.baterion.app.ui.components.VerMasSection
import com.baterion.app.ui.components.StatusPill
import com.baterion.app.ui.components.MeaningText
import com.baterion.app.ui.components.InnerTabs
import com.baterion.app.domain.Redesign270
import com.baterion.app.ui.theme.LocalPalette
import com.baterion.app.viewmodel.MainViewModel
import com.baterion.app.viewmodel.UiState
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Composable
fun CargandoScreen(state: UiState, vm: MainViewModel) {
    val p = LocalPalette.current
    val battery = state.battery
    // vm no se usa directamente en esta pantalla: todo es lectura en vivo.
    @Suppress("UNUSED_EXPRESSION") vm
    val context270 = LocalContext.current
    var selectedCharge270 by remember { mutableStateOf<Int?>(null) }
    var cargaTab271 by remember { mutableStateOf("Ahora") }
    val csvLauncher270 = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context270.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(Redesign270.chargeHistoryCsv(state.chargeHistory).toByteArray())
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 104.dp)
    ) {
        // 1. Título + tarjeta principal de potencia
        QuestionHeader("Cargando", "Carga", "Qué está pasando ahora y cómo han sido tus cargas.")
        InnerTabs(listOf("Ahora", "Historial"), cargaTab271) { cargaTab271 = it }

        if (cargaTab271 == "Ahora") {
        // ===== Vista previa: tarjeta principal de energía =====
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill(
                    "${battery.level}% · " + when {
                        battery.charging -> "Cargando"
                        battery.pluggedIn -> "Conectado"
                        else -> "Sin cargar"
                    },
                    if (battery.charging) true else null
                )
                val w = battery.watts
                if (battery.charging && w != null) {
                    StatusPill(
                        when { w >= 15 -> "Carga rápida"; w >= 7 -> "Carga normal"; else -> "Carga lenta" },
                        w >= 7
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (battery.charging) "Energía que está entrando" else "Energía que está saliendo",
                color = p.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    battery.watts?.let { Calc.fmt1(kotlin.math.abs(it)) } ?: "—",
                    color = p.primary, fontSize = 52.sp, lineHeight = 56.sp,
                    fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.5).sp
                )
                Text(" W", color = p.textSecondary, fontSize = 22.sp,
                    fontWeight = FontWeight.Bold, lineHeight = 56.sp)
            }
            Spacer(Modifier.height(4.dp))
            MeaningText(
                when {
                    battery.watts == null ->
                        "Este teléfono no reporta la potencia ahora mismo; " +
                            "no se inventa. Mira la corriente abajo."
                    battery.charging && (battery.watts ?: 0.0) >= 15 ->
                        "Carga rápida y sana. Al pasar de 80% baja sola para cuidar la batería."
                    battery.charging ->
                        "Está cargando. Cerca del límite o del 100% la potencia baja sola, es normal."
                    kotlin.math.abs(battery.watts ?: 0.0) < 1.5 ->
                        "Es poco: el teléfono está tranquilo. Usándolo fuerte puede pasar de 3 W."
                    else ->
                        "Gasto normal usando el teléfono. Si baja mucho más rápido, mira Drenaje."
                }
            )
            Spacer(Modifier.height(6.dp))
            DividerLine()
            val etaMin271 = if (battery.pluggedIn) Calc.chargeEtaMinutes(
                level = battery.level,
                targetPct = state.effectiveLimitPct ?: 100,
                currentRatePerHour = state.charger?.currentRatePerHour,
                watts = battery.watts, voltageV = battery.voltageV,
                capacityMah = state.prefs.capacityMah,
                typicalRatePerHour = state.charger?.medianRatePerHour
            ) else state.prediction?.let {
                ((it.emptyAt - System.currentTimeMillis()) / 60000L).coerceAtLeast(0)
            }
            InfoRow(
                if (battery.pluggedIn) "Listo en" else "Tiempo que te queda",
                etaMin271?.let { Calc.fmtDuration(it) } ?: "Sin datos aún"
            )
            val ritmo271 = state.session?.drainOnPerHour
                ?: battery.currentMa?.let {
                    if (state.prefs.capacityMah > 0)
                        kotlin.math.abs(it).toDouble() / state.prefs.capacityMah * 100.0
                    else null
                }
            InfoRow(
                if (battery.charging) "Ritmo de subida" else "Ritmo de bajada",
                ritmo271?.let { "${Calc.fmt1(it)}% por hora" } ?: "Sin datos aún"
            )
            InfoRow(
                "Corriente",
                battery.currentMa?.let { "${Calc.fmtInt(it)} mA" } ?: "—"
            )
            if (state.currentSeries.size >= 2) {
                Spacer(Modifier.height(6.dp))
                SimpleLineChart(values = state.currentSeries)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("hace unos minutos", color = p.textSecondary, fontSize = 12.sp)
                    Text("ahora", color = p.textSecondary, fontSize = 12.sp)
                }
            } else {
                NoteText("La gráfica de corriente aparecerá con unas lecturas más del monitor.")
            }
        }
        Spacer(Modifier.height(12.dp))

        // ===== Vista previa: límite de carga simple =====
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text("Límite de carga", color = p.textSecondary,
                    fontSize = 13.sp, fontWeight = FontWeight.Bold)
                StatusPill(
                    if (state.prefs.chargeLimitOn) "Activo · ${state.prefs.chargeLimitPct}%"
                    else "Sin límite",
                    if (state.prefs.chargeLimitOn) true else null
                )
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${state.prefs.chargeLimitPct}", color = p.text,
                    fontSize = 29.sp, lineHeight = 34.sp,
                    fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp)
                Text("% y se detiene", color = p.textSecondary, fontSize = 14.sp,
                    fontWeight = FontWeight.Bold, lineHeight = 34.sp)
            }
            SliderRow(
                title = "Detener la carga en",
                detail = "Al llegar ahí, deja de cargar aunque siga enchufado.",
                value = state.prefs.chargeLimitPct.toFloat(),
                range = 40f..100f,
                valueLabel = "${state.prefs.chargeLimitPct}%",
                onChange = {
                    vm.setChargeLimitPrefs(
                        state.prefs.chargeLimitOn, it.roundToInt(),
                        state.prefs.rechargeLevelPct,
                        state.prefs.rechargeApplyAfterMax,
                        state.prefs.passThroughOn, state.prefs.passThroughPct
                    )
                }
            )
            ToggleRow(
                title = "Limitar carga",
                detail = "Usa el limitador de Samsung. Horario de noche y " +
                    "modo de paso están en «Ver más».",
                checked = state.prefs.chargeLimitOn,
                onChange = { on ->
                    vm.setChargeLimitPrefs(
                        on, state.prefs.chargeLimitPct,
                        state.prefs.rechargeLevelPct,
                        state.prefs.rechargeApplyAfterMax,
                        state.prefs.passThroughOn, state.prefs.passThroughPct
                    )
                }
            )
            Spacer(Modifier.height(8.dp))
            PrimaryButton(
                if (state.chargeLimitBusy) "Aplicando…" else "Aplicar límite",
                enabled = !state.chargeLimitBusy
            ) { vm.applyChargeLimit() }
            state.chargeLimitMessage?.let {
                Spacer(Modifier.height(8.dp)); NoteText(it)
            }
        }
        Spacer(Modifier.height(12.dp))

        VerMasSection(
            "Ver más de Cargando",
            "Tiempo restante detallado, recarga y modo de paso, horario, calor, carga completa a tu hora, corriente y pruebas de cargador. Nada se quitó."
        ) {
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${battery.level} %", color = p.text, fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    battery.status, color = p.textSecondary, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                if (battery.charging) "Potencia que entra a la batería"
                else "Potencia que sale de la batería",
                color = p.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    battery.watts?.let { Calc.fmt1(it) } ?: "—",
                    color = p.primary, fontSize = 72.sp, fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-2.2).sp, lineHeight = 76.sp
                )
                Text(
                    " W", color = p.primary, fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold, lineHeight = 76.sp
                )
            }
            Spacer(Modifier.height(14.dp))
            ProgressBar(battery.level / 100f, color = p.primary)
            InfoRow("Fuente", battery.plugged)
            InfoRow(
                "Corriente",
                battery.currentMa?.let { "${Calc.fmtInt(it)} mA" } ?: "—"
            )
        }
        Spacer(Modifier.height(14.dp))

        // 2. Tiempo restante a este ritmo
        SectionTitle("Tiempo restante a este ritmo")
        BCard {
            val current = battery.currentMa
            val counter = battery.chargeCounterMah
            val fullMah = state.health.realMah ?: state.prefs.capacityMah

            val remainingHours: Double? = if (current != null && current != 0 && counter != null) {
                if (battery.charging) {
                    val remainingMah = (fullMah - counter).coerceAtLeast(0)
                    remainingMah.toDouble() / abs(current)
                } else {
                    counter.toDouble() / abs(current)
                }
            } else null

            if (remainingHours != null && remainingHours > 0.0) {
                Text(
                    Calc.fmtDuration((remainingHours * 60).roundToLong()),
                    color = p.text, fontSize = 32.sp, fontWeight = FontWeight.Bold
                )
                NoteText(
                    if (battery.charging)
                        "Para llegar al 100% si la corriente se mantiene como ahora."
                    else
                        "Hasta agotar la carga si el consumo se mantiene como ahora."
                )
                Spacer(Modifier.height(8.dp))
            } else {
                NoteText(
                    "Sin corriente o contador de carga disponibles en este " +
                        "momento, no se puede estimar el tiempo restante."
                )
                Spacer(Modifier.height(8.dp))
            }

            // Consumo %/hora estimado: sesión si existe, si no corriente/capacidad.
            val perHourFromSession = state.session?.drainOnPerHour
            val perHourFromCurrent = if (current != null && state.prefs.capacityMah > 0)
                abs(current).toDouble() / state.prefs.capacityMah * 100.0 else null
            when {
                !battery.charging && perHourFromSession != null -> InfoRow(
                    "Consumo estimado (sesión)",
                    "${Calc.fmt1(perHourFromSession)} %/h"
                )
                perHourFromCurrent != null -> InfoRow(
                    if (battery.charging) "Carga estimada" else "Consumo estimado",
                    "${Calc.fmt1(perHourFromCurrent)} %/h"
                )
            }

            if (state.currentSeries.isNotEmpty()) {
                val avgMa = state.currentSeries.average()
                InfoRow(
                    "Corriente media reciente",
                    "${Calc.fmtInt(avgMa.roundToInt())} mA"
                )
            }

            if (battery.pluggedIn) {
                val target = state.effectiveLimitPct ?: 100
                val eta = Calc.chargeEtaMinutes(
                    level = battery.level, targetPct = target,
                    currentRatePerHour = state.charger?.currentRatePerHour,
                    watts = battery.watts, voltageV = battery.voltageV,
                    capacityMah = state.prefs.capacityMah,
                    typicalRatePerHour = state.charger?.medianRatePerHour
                )
                DividerLine()
                InfoRow(
                    "Tiempo estimado hasta el $target%",
                    eta?.let { Calc.fmtDuration(it) } ?: "sin datos aún"
                )
                NoteText(
                    "Según la potencia de este cargador ahora y tu " +
                        "historial de cargas en este teléfono. Estimación: " +
                        "la potencia baja cerca del objetivo."
                )
            }
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Es una estimación a ritmo constante: en la práctica cambia " +
                    "según el uso, el brillo, la señal y la temperatura. Al " +
                    "cargar, la potencia baja después del 50% y cerca del 100%."
            )
        }
        Spacer(Modifier.height(14.dp))


        // Limitar carga a tu gusto + modo de paso (2.2.0).
        SectionTitle("Limitar carga a tu gusto")
        BCard {
            val prefs = state.prefs
            val sys = state.chargeLimitState
            NoteText(
                "Usa el limitador integrado de Samsung: tú eliges dónde " +
                    "para de cargar, no solo 80/85/90/95%. Necesita el modo " +
                    "avanzado Shizuku una vez para conceder el permiso; " +
                    "sin eso, Baterion solo puede avisarte al llegar."
            )
            Spacer(Modifier.height(8.dp))
            InfoRow(
                "Protección de Samsung ahora",
                Protection275.label(sys.protectBattery, sys.threshold)
            )
            if (Protection275.classify(sys.protectBattery) ==
                Protection275.SamsungMode.BASICA_O_OTRO
            ) {
                NoteText(
                    "Pusiste Básica en Samsung y Baterion la respeta: " +
                        "el monitor no volverá a poner Máxima solo, " +
                        "aunque quede alguna función con límite " +
                        "activa. Solo cambia si tocas «Aplicar " +
                        "límite» aquí."
                )
            } else if (!prefs.chargeLimitOn &&
                sys.protectBattery == 1
            ) {
                NoteText(
                    "«Limitar carga» está apagado y Samsung muestra " +
                        "Máxima. Si la puso Baterion, se retira sola; " +
                        "si la pusiste tú en Samsung, no se toca. " +
                        "Con el botón de abajo la desactivas tú."
                )
            }
            InfoRow(
                "Permiso para escribir el límite",
                if (sys.hasPermission) "Concedido" else "Sin conceder (vía Shizuku)"
            )
            DividerLine()
            ToggleRow(
                title = "Limitar carga",
                detail = "Activa el limitador de Samsung con tu porcentaje.",
                checked = prefs.chargeLimitOn,
                onChange = { on ->
                    vm.setChargeLimitPrefs(
                        on, prefs.chargeLimitPct, prefs.rechargeLevelPct,
                        prefs.rechargeApplyAfterMax, prefs.passThroughOn,
                        prefs.passThroughPct
                    )
                }
            )
            SliderRow(
                title = "Carga máxima",
                detail = "Activa el limitador integrado al alcanzar este umbral.",
                value = prefs.chargeLimitPct.toFloat(),
                range = 40f..100f,
                valueLabel = "${prefs.chargeLimitPct}%",
                onChange = {
                    vm.setChargeLimitPrefs(
                        prefs.chargeLimitOn, it.roundToInt(), prefs.rechargeLevelPct,
                        prefs.rechargeApplyAfterMax, prefs.passThroughOn,
                        prefs.passThroughPct
                    )
                }
            )
            SliderRow(
                title = "Nivel de recarga",
                detail = "Esperar a que baje de este nivel para reanudar la carga.",
                value = prefs.rechargeLevelPct.toFloat(),
                range = 40f..100f,
                valueLabel = "${prefs.rechargeLevelPct}%",
                onChange = {
                    vm.setChargeLimitPrefs(
                        prefs.chargeLimitOn, prefs.chargeLimitPct, it.roundToInt(),
                        prefs.rechargeApplyAfterMax, prefs.passThroughOn,
                        prefs.passThroughPct
                    )
                }
            )
            ToggleRow(
                title = "Aplicar umbral de recarga tras alcanzar el máximo",
                detail = null,
                checked = prefs.rechargeApplyAfterMax,
                onChange = { on ->
                    vm.setChargeLimitPrefs(
                        prefs.chargeLimitOn, prefs.chargeLimitPct,
                        prefs.rechargeLevelPct, on, prefs.passThroughOn,
                        prefs.passThroughPct
                    )
                }
            )
            DividerLine()
            ToggleRow(
                title = "Modo de paso (omitir batería)",
                detail = "Omitir la batería significa que la energía " +
                    "del cargador va al teléfono y NO entra a la " +
                    "batería: por eso no puede cargar a la vez. El " +
                    "umbral es el punto donde empieza a omitir: si lo " +
                    "pones en 50%, al llegar a 50% se queda ahí " +
                    "alimentándose del cargador y no sube más, para " +
                    "cuidar la batería. Si quieres cargar hasta " +
                    "85% y ahí omitir, pon el umbral en 85% tú " +
                    "mismo: Baterion no lo cambia solo. Necesita " +
                    "cargador USB-PD PPS de 25 W o más y un modelo que " +
                    "lo soporte (es el «Pause USB PD» de Samsung).",
                checked = prefs.passThroughOn,
                onChange = { on ->
                    vm.setChargeLimitPrefs(
                        prefs.chargeLimitOn, prefs.chargeLimitPct,
                        prefs.rechargeLevelPct, prefs.rechargeApplyAfterMax,
                        on, prefs.passThroughPct
                    )
                }
            )
            // Umbral MANUAL (2.7.4): Baterion no lo iguala al límite
            // ni lo cambia solo. Donde lo pongas, ahí empieza a
            // omitir y el % se queda ahí. Solo se avisa si no
            // coincide con el límite activo.
            SliderRow(
                title = "Umbral del modo de paso",
                detail = "Tú lo pones: al llegar a este nivel " +
                    "enchufado empieza a omitir la batería, se " +
                    "alimenta del cargador y el % se queda ahí, " +
                    "sin cargar más, para cuidar la batería. " +
                    "Ejemplo: en 50% se queda en 50%. Si quieres " +
                    "cargar hasta 85% y ahí omitir, ponlo en 85%.",
                value = prefs.passThroughPct.coerceIn(20, 100).toFloat(),
                range = 20f..100f,
                valueLabel = "${prefs.passThroughPct}%",
                onChange = {
                    vm.setChargeLimitPrefs(
                        prefs.chargeLimitOn, prefs.chargeLimitPct,
                        prefs.rechargeLevelPct,
                        prefs.rechargeApplyAfterMax,
                        prefs.passThroughOn, it.roundToInt()
                    )
                }
            )
            Calc.passThroughThresholdWarning(
                prefs.passThroughPct, prefs.chargeLimitOn,
                prefs.chargeLimitPct
            )?.let { warning ->
                NoteText(warning)
                Spacer(Modifier.height(6.dp))
            }
            val passStatus = Calc.passThroughStatus(
                prefs.passThroughOn, battery.pluggedIn, battery.level,
                prefs.passThroughPct, sys.passThrough, sys.hasPermission
            )
            InfoRow(
                "Modo de paso ahora",
                when (passStatus) {
                    Calc.PassThroughStatus.ACTIVE ->
                        "Activo: usando el cargador, batería en pausa"
                    Calc.PassThroughStatus.DISABLED -> "Desactivado"
                    Calc.PassThroughStatus.WAITING_LEVEL ->
                        "Cargando normal hasta ${prefs.passThroughPct}%"
                    Calc.PassThroughStatus.WAITING_PLUG -> "En espera"
                    Calc.PassThroughStatus.BLOCKED,
                    Calc.PassThroughStatus.NO_PERMISSION -> "No se activó"
                }
            )
            NoteText(
                when (passStatus) {
                    Calc.PassThroughStatus.ACTIVE ->
                        "Se alimenta del cargador: el % se quedará " +
                            "quieto a propósito, no entra carga a la " +
                            "batería y el teléfono usa la energía del " +
                            "cargador. Eso es lo correcto, no un fallo." +
                            (Calc.passThroughCurrentText(battery.currentMa)
                                ?.let { " $it" } ?: "")
                    Calc.PassThroughStatus.DISABLED ->
                        "Actívalo si quieres que, enchufado, el " +
                            "teléfono se alimente del cargador y la " +
                            "batería descanse. Necesita cargador " +
                            "USB-PD PPS de 25 W o más."
                    Calc.PassThroughStatus.WAITING_LEVEL ->
                        Calc.passThroughWaitingText(
                            battery.level, prefs.passThroughPct
                        ) + " Al llegar ahí enchufado, la energía " +
                            "del cargador va al teléfono y no entra " +
                            "a la batería: el % se quedará quieto a " +
                            "propósito. Eso es lo correcto, no un fallo."
                    Calc.PassThroughStatus.WAITING_PLUG ->
                        "En espera: ya pasaste el umbral de " +
                            "${prefs.passThroughPct}%. Al enchufarlo a " +
                            "un cargador USB-PD PPS de 25 W o más se " +
                            "alimenta del cargador y el % se queda " +
                            "quieto a propósito."
                    Calc.PassThroughStatus.BLOCKED ->
                        "Estás enchufado sobre el umbral de " +
                            "${prefs.passThroughPct}% y Samsung no " +
                            "activó el modo de paso, así que NO está " +
                            "omitiendo la batería. Revisa: cargador " +
                            "USB-PD PPS de 25 W o más, un cable que lo " +
                            "soporte y que tu modelo tenga «Pause USB " +
                            "PD»; si todo eso está bien, este modelo " +
                            "puede no soportarlo."
                    Calc.PassThroughStatus.NO_PERMISSION ->
                        "Estás enchufado sobre el umbral de " +
                            "${prefs.passThroughPct}%, pero falta el " +
                            "permiso: activa Shizuku y autoriza a " +
                            "Baterion en Ajustes → Modo avanzado. Sin " +
                            "permiso no se puede activar, aunque el " +
                            "cargador sea USB-PD PPS de 25 W o más."
                }
            )
            if (state.effectiveLimitPct != null &&
                Protection275.classify(sys.protectBattery) !=
                Protection275.SamsungMode.BASICA_O_OTRO &&
                Calc.chargeLimitNeedsReapply(
                    true, sys.protectBattery, sys.threshold,
                    sys.rechargeLevel, state.effectiveLimitPct ?: prefs.chargeLimitPct,
                    prefs.rechargeLevelPct, prefs.rechargeApplyAfterMax
                )
            ) {
                Spacer(Modifier.height(8.dp))
                NoteText(
                    if (sys.hasPermission)
                        "Límite guardado (${state.effectiveLimitPct}%): " +
                            "Baterion lo reaplica solo si Samsung lo " +
                            "reinicia, sin tocar «Aplicar límite»."
                    else
                        "Límite guardado (${state.effectiveLimitPct}%), " +
                            "pendiente de reaplicar: activa Shizuku y " +
                            "autoriza a Baterion; se reaplicará solo."
                )
            }
            Spacer(Modifier.height(10.dp))
            PrimaryButton(
                if (state.chargeLimitBusy) "Aplicando…" else "Aplicar límite",
                enabled = !state.chargeLimitBusy
            ) { vm.applyChargeLimit() }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Desactivar límite y volver a Samsung normal") {
                vm.disableChargeLimit()
            }
            state.chargeLimitMessage?.let {
                Spacer(Modifier.height(10.dp))
                NoteText(it)
            }
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Si Shizuku no está activo o no autorizaste a Baterion, " +
                    "actívalo en Ajustes → Modo avanzado y vuelve aquí. " +
                    "La alerta de límite te avisará al llegar al " +
                    "porcentaje elegido."
            )
        }
        Spacer(Modifier.height(14.dp))

        SectionTitle("Horario y cargador")
        BCard {
            val prefs = state.prefs
            InfoRow(
                "Límite vigente ahora",
                state.effectiveLimitPct?.let { "$it%" } ?: "Sin límite"
            )
            NoteText(
                "Precedencia: «carga completa a la hora» en su ventana de " +
                    "subida manda sobre todo; si no, el límite según " +
                    "cargador manda sobre el horario; si no, el horario; " +
                    "si no, tu carga máxima de arriba. El cambio se aplica " +
                    "solo, sin tocar «Aplicar límite»."
            )
            DividerLine()
            ToggleRow(
                title = "Horario del límite",
                detail = "De noche un límite, de día otro, automático.",
                checked = prefs.limitScheduleOn,
                onChange = {
                    vm.setLimitSchedule(
                        it, prefs.nightLimitPct, prefs.dayLimitPct,
                        prefs.nightStartHour, prefs.nightEndHour
                    )
                }
            )
            SliderRow(
                title = "Límite de noche", detail = "Carga máxima en horario nocturno.",
                value = prefs.nightLimitPct.toFloat(), range = 40f..100f,
                valueLabel = "${prefs.nightLimitPct}%",
                onChange = {
                    vm.setLimitSchedule(
                        prefs.limitScheduleOn, it.roundToInt(), prefs.dayLimitPct,
                        prefs.nightStartHour, prefs.nightEndHour
                    )
                }
            )
            SliderRow(
                title = "Límite de día", detail = "Carga máxima fuera del horario nocturno.",
                value = prefs.dayLimitPct.toFloat(), range = 40f..100f,
                valueLabel = "${prefs.dayLimitPct}%",
                onChange = {
                    vm.setLimitSchedule(
                        prefs.limitScheduleOn, prefs.nightLimitPct, it.roundToInt(),
                        prefs.nightStartHour, prefs.nightEndHour
                    )
                }
            )
            SliderRow(
                title = "La noche empieza a las", detail = "Hora en que entra el límite de noche.",
                value = prefs.nightStartHour.toFloat(), range = 0f..23f,
                valueLabel = "${prefs.nightStartHour}:00",
                onChange = {
                    vm.setLimitSchedule(
                        prefs.limitScheduleOn, prefs.nightLimitPct, prefs.dayLimitPct,
                        it.roundToInt(), prefs.nightEndHour
                    )
                }
            )
            SliderRow(
                title = "La noche termina a las", detail = "Hora en que vuelve el límite de día.",
                value = prefs.nightEndHour.toFloat(), range = 0f..23f,
                valueLabel = "${prefs.nightEndHour}:00",
                onChange = {
                    vm.setLimitSchedule(
                        prefs.limitScheduleOn, prefs.nightLimitPct, prefs.dayLimitPct,
                        prefs.nightStartHour, it.roundToInt()
                    )
                }
            )
            DividerLine()
            ToggleRow(
                title = "Límite según cargador",
                detail = "Rápida un límite, lenta otro. Se clasifica por la " +
                    "potencia máxima de esta carga, no por la de ahora.",
                checked = prefs.chargerLimitOn,
                onChange = {
                    vm.setChargerLimit(
                        it, prefs.fastLimitPct, prefs.slowLimitPct, prefs.fastThresholdW
                    )
                }
            )
            SliderRow(
                title = "Con carga rápida", detail = "Límite si el cargador es rápido.",
                value = prefs.fastLimitPct.toFloat(), range = 40f..100f,
                valueLabel = "${prefs.fastLimitPct}%",
                onChange = {
                    vm.setChargerLimit(
                        prefs.chargerLimitOn, it.roundToInt(),
                        prefs.slowLimitPct, prefs.fastThresholdW
                    )
                }
            )
            SliderRow(
                title = "Con carga lenta", detail = "Límite si el cargador es lento.",
                value = prefs.slowLimitPct.toFloat(), range = 40f..100f,
                valueLabel = "${prefs.slowLimitPct}%",
                onChange = {
                    vm.setChargerLimit(
                        prefs.chargerLimitOn, prefs.fastLimitPct,
                        it.roundToInt(), prefs.fastThresholdW
                    )
                }
            )
            SliderRow(
                title = "Rápida desde", detail = "Potencia máxima que cuenta como carga rápida.",
                value = prefs.fastThresholdW.toFloat(), range = 5f..60f,
                valueLabel = "${prefs.fastThresholdW} W",
                onChange = {
                    vm.setChargerLimit(
                        prefs.chargerLimitOn, prefs.fastLimitPct,
                        prefs.slowLimitPct, it.roundToInt()
                    )
                }
            )
        }
        Spacer(Modifier.height(14.dp))

        SectionTitle("Calor y aviso fuerte")
        BCard {
            val prefs = state.prefs
            ToggleRow(
                title = "Suspender carga por calor",
                detail = "Si cargando pasa del umbral, pausa omitiendo la " +
                    "batería o parando en el nivel actual, y reanuda sola " +
                    "al enfriar. Necesita el permiso vía Shizuku.",
                checked = prefs.heatPauseOn,
                onChange = { vm.setHeatPause(it, prefs.heatPauseTempC) }
            )
            SliderRow(
                title = "Pausar a partir de", detail = "Temperatura de la batería.",
                value = prefs.heatPauseTempC.toFloat(), range = 38f..50f,
                valueLabel = "${prefs.heatPauseTempC} °C",
                onChange = { vm.setHeatPause(prefs.heatPauseOn, it.roundToInt()) }
            )
            if (state.heatPaused) {
                InfoRow("Carga ahora", "Pausada por calor · se reanuda al enfriar")
            }
            DividerLine()
            ToggleRow(
                title = "«Desconecta ya» con sonido fuerte",
                detail = "Al llegar a tu límite, alarma en vez de aviso " +
                    "normal. Respeta No molestar: Android solo lo salta " +
                    "si tú das ese acceso en los ajustes del sistema.",
                checked = prefs.loudLimitAlertOn,
                onChange = { vm.setLoudLimitAlert(it) }
            )
        }
        Spacer(Modifier.height(14.dp))

        SectionTitle("Carga completa a tu hora")
        BCard {
            val prefs = state.prefs
            ToggleRow(
                title = "Carga completa a las " +
                    "${prefs.fullByHour}:${prefs.fullByMinute.toString().padStart(2, '0')}",
                detail = "Protege en tu límite y sube al objetivo justo " +
                    "antes de esa hora, según tu ritmo real de carga.",
                checked = prefs.fullByOn,
                onChange = {
                    vm.setFullBy(
                        it, prefs.fullByHour, prefs.fullByMinute, prefs.fullByTargetPct
                    )
                }
            )
            SliderRow(
                title = "Hora objetivo", detail = "A qué hora quieres la carga lista.",
                value = prefs.fullByHour.toFloat(), range = 0f..23f,
                valueLabel = "${prefs.fullByHour}:${prefs.fullByMinute.toString().padStart(2, '0')}",
                onChange = {
                    vm.setFullBy(
                        prefs.fullByOn, it.roundToInt(),
                        prefs.fullByMinute, prefs.fullByTargetPct
                    )
                }
            )
            SliderRow(
                title = "Minuto objetivo", detail = "Minuto de la hora objetivo.",
                value = prefs.fullByMinute.toFloat(), range = 0f..55f,
                valueLabel = ":${prefs.fullByMinute.toString().padStart(2, '0')}",
                onChange = {
                    vm.setFullBy(
                        prefs.fullByOn, prefs.fullByHour,
                        (it.roundToInt() / 5) * 5, prefs.fullByTargetPct
                    )
                }
            )
            SliderRow(
                title = "Objetivo", detail = "Hasta dónde subir a esa hora.",
                value = prefs.fullByTargetPct.toFloat(), range = 40f..100f,
                valueLabel = "${prefs.fullByTargetPct}%",
                onChange = {
                    vm.setFullBy(
                        prefs.fullByOn, prefs.fullByHour,
                        prefs.fullByMinute, it.roundToInt()
                    )
                }
            )
            state.fullByDecision?.let { d ->
                DividerLine()
                InfoRow(
                    "Plan de esta noche",
                    when (d.state) {
                        Calc.FullByState.PROTECT ->
                            "Protege y sube a las ${Calc.fmtTime(d.boostAt)}"
                        Calc.FullByState.BOOST -> "Subiendo al objetivo ahora"
                        Calc.FullByState.TOO_LATE ->
                            "No da tiempo: sube ya, llegará tarde"
                    }
                )
                NoteText(
                    "Necesita unos ${Calc.fmtDuration(d.neededMinutes)} " +
                        "desde el nivel actual según tu ritmo de carga " +
                        "(estimación). Si no da tiempo, carga normal y te " +
                        "lo dice aquí, sin fingir que llegará."
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        SectionTitle("Historial de límites")
        BCard {
            if (state.limitHistory.isEmpty()) {
                NoteText(
                    "Todavía sin tiempo registrado en un límite. Cuando " +
                        "cargues con el límite activo, aquí verás cuánto " +
                        "tiempo pasaste en cada porcentaje."
                )
            } else {
                state.limitHistory.forEach { (pct, secs) ->
                    InfoRow("En el $pct%", Calc.fmtDuration(secs / 60))
                }
                DividerLine()
                InfoRow(
                    "Ciclos no cargados (estimación)",
                    Calc.fmt1(state.limitSavedCyclesEst)
                )
                NoteText(
                    "Estimación: cada carga que paró en tu límite dejó de " +
                        "cargar la parte de arriba; eso suma ciclos que tu " +
                        "batería no gastó. No es una lectura exacta."
                )
            }
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Atajos: añade los tiles «Límite de carga» y «Modo de " +
                    "paso» a tus ajustes rápidos, y el widget «Baterion " +
                    "Carga» a la pantalla de inicio."
            )
        }
        Spacer(Modifier.height(14.dp))

        // 3. Gráfica de corriente
        SectionTitle("Corriente")
        BCard {
            SimpleLineChart(values = state.currentSeries, color = p.primary)
            Spacer(Modifier.height(8.dp))
            InfoRow(
                "Corriente actual",
                battery.currentMa?.let { "${Calc.fmtInt(it)} mA" } ?: "—"
            )
            NoteText(
                "Últimos 2 minutos con la app abierta. La gráfica se va " +
                    "llenando mientras miras esta pantalla; si sales, se pausa."
            )
        }
        Spacer(Modifier.height(14.dp))

        // 4. Datos eléctricos
        SectionTitle("Datos de la batería")
        BCard {
            InfoRow("Fuente", battery.plugged)
            InfoRow("Estado", battery.status)
            InfoRow("Nivel", "${battery.level}%")
            InfoRow(
                "Corriente",
                battery.currentMa?.let { "${Calc.fmtInt(it)} mA" } ?: "—"
            )
            InfoRow("Voltaje", "${Calc.fmt2(battery.voltageV)} V")
            InfoRow("Tipo de batería", "Una celda · ${battery.technology}")
            InfoRow("Temperatura", "${Calc.fmt1(battery.tempC)} °C")
            InfoRow("Salud reportada", battery.health)
            battery.chargeCounterMah?.let {
                InfoRow("Carga actual", "${Calc.fmtInt(it)} mAh")
            }
            DividerLine()
            NoteText(
                "La potencia que ves es la que recibe (o entrega) la batería, " +
                    "no la del cargador: el cargador puede anunciar 45 W y la " +
                    "batería recibir menos según el nivel, el cable y el calor."
            )
        }
        Spacer(Modifier.height(14.dp))

        // 5. Prueba de cargador y cable
        SectionTitle("Prueba de cargador y cable")
        BCard {
            NoteText(
                "Para comparar cargadores y cables, conecta con la batería " +
                    "entre 20% y 70% y el teléfono frío: es cuando la carga " +
                    "rápida da su máximo. Anota la potencia de arriba, cambia " +
                    "solo el cable o solo el cargador y vuelve a medir en las " +
                    "mismas condiciones. Así sabes qué pieza es la lenta."
            )
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Android no dice qué cargador ni qué cable tienes conectado, " +
                    "solo la potencia que entra. Por eso la prueba es medir y " +
                    "comparar, no leer una etiqueta."
            )
            DividerLine()
            InfoRow("Conexión actual", battery.plugged)
            if (battery.charging) {
                InfoRow(
                    "Potencia actual",
                    battery.watts?.let { "${Calc.fmt1(it)} W" } ?: "—"
                )
                InfoRow("Nivel actual", "${battery.level}%")
                InfoRow("Temperatura", "${Calc.fmt1(battery.tempC)} °C")
                Spacer(Modifier.height(8.dp))
                NoteText(
                    when {
                        battery.level > 70 ->
                            "Ahora estás por encima del 70%: la potencia ya baja " +
                                "por protección. Para una prueba justa, mide " +
                                "entre 20% y 70%."
                        battery.tempC >= 40.0 ->
                            "El teléfono está caliente (${Calc.fmt1(battery.tempC)} °C): " +
                                "la carga se limita por calor. Deja que enfríe " +
                                "antes de comparar."
                        else ->
                            "Estás en la zona buena para medir (20–70% y sin " +
                                "calor excesivo). Anota estos vatios y cambia " +
                                "una sola pieza para comparar."
                    }
                )
            } else {
                NoteText(
                    "Ahora no estás cargando. Conecta el cargador que quieras " +
                        "probar y vuelve a esta pantalla para ver la potencia."
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        // Detector de cargador malo contra tus cargas anteriores.
        SectionTitle("¿Cargador malo?")
        BCard {
            val charger = state.charger
            when (charger?.verdict) {
                null, ChargerVerdict.SIN_HISTORIAL -> NoteText(
                    "Sin historial suficiente todavía: hacen falta al menos " +
                        "2 cargas registradas de este teléfono para comparar " +
                        "si este cargador carga más lento o calienta más que " +
                        "los de siempre. Sin esa comparación no se acusa a " +
                        "ningún cargador."
                )
                ChargerVerdict.NO_CARGANDO -> NoteText(
                    "Conecta el cargador que quieras comprobar y Baterion lo " +
                        "comparará con tus ${charger.comparableCharges} cargas " +
                        "anteriores de este teléfono."
                )
                ChargerVerdict.NORMAL -> Text(
                    "Carga como siempre: ni más lenta ni más caliente que " +
                        "tus cargas anteriores.",
                    color = p.ok, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                )
                ChargerVerdict.LENTO -> Text(
                    "Carga más lenta que tus cargas de siempre. Prueba otro " +
                        "cable u otro cargador en las mismas condiciones " +
                        "(20–70% y teléfono frío) para saber qué pieza es.",
                    color = p.warning, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                )
                ChargerVerdict.CALIENTE -> Text(
                    "Calienta más que tus cargas de siempre " +
                        "(${Calc.fmt1(battery.tempC)} °C ahora). El calor " +
                        "envejece la batería: prueba otro cargador/cable y " +
                        "carga en un lugar fresco.",
                    color = p.danger, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                )
                ChargerVerdict.LENTO_Y_CALIENTE -> Text(
                    "Carga más lenta y calienta más que tus cargas de " +
                        "siempre: este cargador o cable no le sienta bien a " +
                        "tu teléfono. Prueba otra combinación.",
                    color = p.danger, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                )
                ChargerVerdict.FUERA_DE_ZONA -> NoteText(
                    "Estás por encima del 70%: la potencia baja por " +
                        "protección y no se puede juzgar el cargador aquí. " +
                        "Mide entre 20% y 70% para comparar de verdad."
                )
            }
            if (charger != null && charger.comparableCharges >= 2) {
                DividerLine()
                charger.medianWatts?.let {
                    InfoRow("Potencia máxima típica tuya", "${Calc.fmt1(it)} W")
                }
                if (battery.charging) {
                    InfoRow(
                        "Potencia ahora",
                        battery.watts?.let { "${Calc.fmt1(it)} W" } ?: "—"
                    )
                }
                charger.medianRatePerHour?.let {
                    InfoRow("Ritmo típico tuyo", "${Calc.fmt1(it)} %/h")
                }
                charger.currentRatePerHour?.let {
                    InfoRow("Ritmo de esta carga", "${Calc.fmt1(it)} %/h")
                }
                charger.medianMaxTempC?.let {
                    InfoRow("Temperatura máxima típica", "${Calc.fmt1(it)} °C")
                }
                InfoRow("Temperatura ahora", "${Calc.fmt1(battery.tempC)} °C")
            }
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Android no dice qué cargador ni qué cable tienes conectado: " +
                    "la comparación es contra tus propias cargas anteriores " +
                    "en este teléfono, no contra una etiqueta."
            )
        }
        Spacer(Modifier.height(14.dp))

        Features260Cards(state, vm)
        Cargando240(state, vm)
        }
        } else {
        // ===== Vista previa: historial tocable con gráfica y CSV =====
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Tus últimas cargas", color = p.text, fontSize = 15.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                SecondaryButton("Exportar CSV", enabled = state.chargeHistory.isNotEmpty()) {
                    csvLauncher270.launch("baterion-historial-carga.csv")
                }
            }
            Spacer(Modifier.height(4.dp))
            NoteText("Toca una carga para ver su gráfica.")
            if (state.chargeHistory.isEmpty()) {
                Spacer(Modifier.height(10.dp))
                MeaningText(
                    "Todavía no hay cargas registradas. Cuando cargues con " +
                        "Baterion vigilando, cada carga quedará aquí con su " +
                        "duración, potencia y temperatura."
                )
            } else {
                state.chargeHistory.forEachIndexed { index, charge ->
                    DividerLine()
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            selectedCharge270 = if (selectedCharge270 == index) null else index
                        }.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${charge.fromLevel}% → ${charge.toLevel}%",
                                color = if (selectedCharge270 == index) p.primary else p.text,
                                fontSize = 15.sp, fontWeight = FontWeight.Bold
                            )
                            Text(
                                Calc.fmtDateTime(charge.start),
                                color = p.textSecondary, fontSize = 12.5.sp
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                "${Calc.fmt1(charge.maxWatts)} W",
                                color = p.primary, fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                Calc.fmtDuration(charge.durationMin),
                                color = p.textSecondary, fontSize = 12.sp
                            )
                        }
                    }
                    if (selectedCharge270 == index) {
                        // Gráfica honesta de máximos registrados (no hay
                        // serie por minuto guardada de esa sesión).
                        Text("Potencia máxima", color = p.textSecondary,
                            fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        ProgressBar((charge.maxWatts / 45.0).toFloat().coerceIn(0f, 1f), color = p.primary)
                        Spacer(Modifier.height(8.dp))
                        Text("Temperatura máxima", color = p.textSecondary,
                            fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        ProgressBar(
                            (charge.maxTempC / 50.0).toFloat().coerceIn(0f, 1f),
                            color = if (charge.maxTempC >= 42) p.danger else p.amber
                        )
                        Spacer(Modifier.height(6.dp))
                        InfoRow("Duración", Calc.fmtDuration(charge.durationMin))
                        InfoRow("Potencia máxima", "${Calc.fmt1(charge.maxWatts)} W")
                        InfoRow("Temperatura máxima", "${Calc.fmt1(charge.maxTempC)} °C")
                        charge.estCapacityMah?.let { est ->
                            InfoRow("Capacidad estimada", "${Calc.fmtInt(est)} mAh",
                                valueColor = p.primary)
                        }
                        NoteText(
                            "Gráfica de los máximos de esta sesión registrada " +
                                "por Baterion; no se inventa la curva minuto a minuto."
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        }
    }
}
