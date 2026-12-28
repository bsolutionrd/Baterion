package com.baterion.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baterion.app.data.AppActions
import com.baterion.app.domain.Calc
import com.baterion.app.domain.MonthHealth
import com.baterion.app.ui.components.BCard
import com.baterion.app.ui.components.BatteryRing
import com.baterion.app.ui.components.FilterChips
import com.baterion.app.ui.components.DividerLine
import com.baterion.app.ui.components.InfoRow
import com.baterion.app.ui.components.NoteText
import com.baterion.app.ui.components.PrimaryButton
import com.baterion.app.ui.components.ProgressBar
import com.baterion.app.ui.components.QuestionHeader
import com.baterion.app.ui.components.MeaningText
import com.baterion.app.ui.components.MiniMetricCard
import com.baterion.app.ui.components.StatusPill
import com.baterion.app.ui.components.VerMasSection
import com.baterion.app.ui.components.SecondaryButton
import com.baterion.app.ui.components.SimpleLineChart
import com.baterion.app.ui.components.WeekBars
import com.baterion.app.ui.theme.LocalPalette
import com.baterion.app.viewmodel.MainViewModel
import com.baterion.app.viewmodel.UiState
import kotlin.math.abs

@Composable
fun SaludScreen(state: UiState, vm: MainViewModel, onGoDrenaje: () -> Unit = {}, onGoUso: () -> Unit = {}) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val battery = state.battery
    val health = state.health
    val prefs = state.prefs

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 104.dp)
    ) {
        QuestionHeader("Salud", "¿Cómo está tu batería?", "Resumen de hoy, en palabras simples.")

        // 1. Anillo de nivel como la vista previa: anillo grande centrado,
        // «te dura hasta» y fila de tres datos con separadores.
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 18.dp, end = 18.dp, top = 22.dp, bottom = 6.dp
        )) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                BatteryRing(
                    level = battery.level, size = 196.dp,
                    stateLabel = when {
                        battery.charging -> "Cargando"
                        battery.pluggedIn -> "Conectado"
                        else -> "Descargando"
                    }
                )
                Spacer(Modifier.height(14.dp))
                val prediction = state.prediction
                if (prediction != null && !battery.pluggedIn) {
                    Row {
                        Text(
                            "¿A qué hora se me acaba? ", color = p.text, fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "~${Calc.fmtTime(prediction.emptyAt)}", color = p.primary,
                            fontSize = 17.sp, fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Al ritmo real desde que desconectaste " +
                            "(${Calc.fmt1(prediction.ratePerHour)} %/h: usaste " +
                            "${prediction.usedPercent}% en " +
                            "${Calc.fmtDuration(prediction.elapsedMin)}). " +
                            "Es una estimación: cambia según lo que hagas.",
                        color = p.textSecondary, fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                } else if (battery.pluggedIn) {
                    Text(
                        if (battery.charging) "Cargando ahora" else "Conectado ahora",
                        color = p.text, fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "La estimación de duración se calcula cuando desconectes " +
                            "y uses el teléfono un rato.",
                        color = p.textSecondary, fontSize = 13.5.sp, lineHeight = 19.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                } else {
                    Text(
                        "Aún aprendiendo tu ritmo de uso", color = p.text,
                        fontSize = 17.sp, fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Sin datos suficientes todavía: hacen falta al menos " +
                            "30 minutos y 2% usados desde la desconexión para " +
                            "estimar a qué hora se acaba, sin inventar la hora.",
                        color = p.textSecondary, fontSize = 13.5.sp, lineHeight = 19.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
                Spacer(Modifier.height(18.dp))
            }
            DividerLine()
            Row(Modifier.fillMaxWidth()) {
                StatCell(
                    health.realPercent?.let { "${Calc.fmt1(it)} %" } ?: "—",
                    "Salud real", Modifier.weight(1f)
                )
                StatCell(
                    "${Calc.fmt1(battery.tempC)} °C", "Temperatura",
                    Modifier.weight(1f), divider = true
                )
                StatCell(
                    "${Calc.fmt2(battery.voltageV)} V", "Voltaje",
                    Modifier.weight(1f), divider = true
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        // 2. Tarjeta de drenaje en reposo como la vista previa.
        BCard {
            Row {
                Box(
                    Modifier
                        .width(42.dp).height(42.dp)
                        .background(p.primarySoft, androidx.compose.foundation.shape.RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.material3.Icon(
                        Icons.Filled.DarkMode,
                        contentDescription = null, tint = p.primary,
                        modifier = Modifier.width(22.dp).height(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Drenaje en reposo", color = p.text, fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(3.dp))
                    val drainOff = state.session?.drainOffPerHour
                    val deep = state.session?.deepSleepPercent
                    NoteText(
                        if (drainOff != null) {
                            "Con la pantalla apagada gastas ${Calc.fmt1(drainOff)} %/h" +
                                (deep?.let { " y la suspensión profunda estimada es del $it%" } ?: "") +
                                ". Lo normal es 0,3–0,5 %/h: ${Calc.drainVerdict(drainOff).label.lowercase()}."
                        } else {
                            "Todavía no hay medición en reposo de esta sesión. " +
                                "Lo normal es perder 0,3–0,5 %/h con la pantalla " +
                                "apagada; 1,5 %/h o más es un problema."
                        }
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            PrimaryButton("Medir drenaje en reposo") { onGoDrenaje() }
        }
        Spacer(Modifier.height(14.dp))

        // ===== Vista previa aprobada: héroe + rejilla 2×2 + consejo =====
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text("Salud de la batería", color = p.textSecondary,
                    fontSize = 13.sp, fontWeight = FontWeight.Bold)
                val hp = health.realPercent
                StatusPill(
                    when {
                        hp == null -> "Sin medición"
                        hp >= 90 -> "Muy bien"
                        hp >= 80 -> "Bien"
                        else -> "Desgastada"
                    },
                    when { hp == null -> null; hp >= 80 -> true; else -> false }
                )
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    health.realPercent?.let { Calc.fmt1(it) } ?: "—",
                    color = when {
                        health.realPercent == null -> p.textSecondary
                        (health.realPercent ?: 0.0) >= 80 -> p.ok
                        else -> p.danger
                    },
                    fontSize = 52.sp, lineHeight = 56.sp,
                    fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.5).sp
                )
                Text("%", color = p.textSecondary, fontSize = 22.sp,
                    fontWeight = FontWeight.Bold, lineHeight = 56.sp)
            }
            Spacer(Modifier.height(4.dp))
            MeaningText(
                health.realPercent?.let {
                    "De cada 100 partes que tenía nueva, conserva " +
                        "${Calc.fmt1(it)}. " + when {
                            it >= 90 -> "Todavía no hay que pensar en cambiarla."
                            it >= 80 -> "Desgaste normal; sigue cuidándola."
                            else -> "Ya se nota el desgaste: piensa en cambiarla."
                        }
                } ?: "Todavía no hay una medición firme. Carga al 100% una " +
                    "vez y Baterion guardará la primera, sin inventar el número."
            )
            Spacer(Modifier.height(14.dp))
            ProgressBar(
                fraction = ((health.realPercent ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f),
                color = if ((health.realPercent ?: 0.0) >= 80) p.ok else p.danger
            )
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("0%", color = p.textSecondary, fontSize = 12.sp)
                Text("80% = ya se nota el desgaste", color = p.textSecondary, fontSize = 12.sp)
                Text("100%", color = p.textSecondary, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(12.dp))

        Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MiniMetricCard(
                label = "Capacidad real hoy",
                value = health.realMah?.let { Calc.fmtInt(it) } ?: "—",
                unit = " mAh",
                phrase = health.realMah?.let {
                    "Nueva traía ${Calc.fmtInt(prefs.capacityMah)}. " +
                        "Ha perdido ${Calc.fmtInt((prefs.capacityMah - it).coerceAtLeast(0))}."
                } ?: "Se mide al cargar al 100% una vez.",
                why = "¿Qué es mAh?",
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            MiniMetricCard(
                label = "Ciclos de carga",
                value = Calc.fmt1(prefs.cyclesCounted),
                unit = "",
                phrase = "Dos cargas de 50% cuentan como 1 ciclo. " +
                    "Contados desde que Baterion registra en este teléfono.",
                why = "¿Qué es un ciclo?",
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MiniMetricCard(
                label = "Temperatura",
                value = Calc.fmt1(battery.tempC),
                unit = " °C",
                phrase = when {
                    battery.tempC >= 42 -> "Caliente. Preocúpate si pasa de 42 °C cargando: quita el cover."
                    battery.tempC >= 38 -> "Tibia. Normal cargando; vigila si sigue subiendo."
                    else -> "Normal. Preocúpate si pasa de 42 °C cargando."
                },
                modifier = Modifier.weight(1f).fillMaxHeight(),
                valueColor = if (battery.tempC >= 42) p.danger else null
            )
            MiniMetricCard(
                label = "Ahora mismo",
                value = "${battery.level}",
                unit = "%",
                phrase = when {
                    battery.charging -> "Cargando ahora (${battery.plugged})."
                    battery.pluggedIn -> "Conectado, sin cargar ahora."
                    state.prediction != null ->
                        "Sin cargar. A este ritmo se acaba ~${Calc.fmtTime(state.prediction!!.emptyAt)}."
                    else -> "Sin cargar. Aún aprendiendo tu ritmo de uso."
                },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }
        Spacer(Modifier.height(12.dp))

        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Text("Consejo para cuidarla", color = p.textSecondary,
                fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            MeaningText(
                "De noche, carga solo hasta 85%. La batería sufre más " +
                    "cuando pasa horas al 100% enchufada."
            )
            Spacer(Modifier.height(12.dp))
            if (prefs.chargeLimitOn && prefs.chargeLimitPct == 85) {
                StatusPill("Límite de 85% activo", true)
            } else {
                PrimaryButton("Usar límite de 85% de noche") {
                    vm.setChargeLimitPrefs(
                        true, 85, prefs.rechargeLevelPct,
                        prefs.rechargeApplyAfterMax, prefs.passThroughOn,
                        prefs.passThroughPct
                    )
                    vm.applyChargeLimit()
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        VerMasSection(
            "Detalles técnicos y todo lo demás",
            "Modo viaje, curva, mayor consumo, cómo se mide, cuidado e historial. Nada se quitó."
        ) {
        // Modo viaje: elige hora objetivo y Baterion estima con tu uso
        // típico si llegas; sugiere qué apagar, sin prometer apagarlo por ti.
        BCard {
            Text(
                "Modo viaje", color = p.text, fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            NoteText(
                "Elige hasta qué hora necesitas que dure la carga. Baterion " +
                    "estima con tu ritmo típico de uso y te sugiere qué apagar; " +
                    "Android no deja que una app apague ajustes por ti, así que " +
                    "cada botón te lleva al ajuste exacto."
            )
            Spacer(Modifier.height(12.dp))
            var hoursAhead by remember { mutableStateOf(4) }
            val nowMs = System.currentTimeMillis()
            val options = listOf(2, 4, 6, 8, 12)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
            FilterChips(
                options = options.map { h ->
                    "Hasta las ${Calc.fmtTime(nowMs + h * 3600_000L)}"
                },
                selected = "Hasta las ${Calc.fmtTime(nowMs + hoursAhead * 3600_000L)}",
                onSelect = { label ->
                    hoursAhead = options.firstOrNull { h ->
                        label == "Hasta las ${Calc.fmtTime(nowMs + h * 3600_000L)}"
                    } ?: 4
                }
            )
            }
            Spacer(Modifier.height(12.dp))
            val estimate = Calc.travelEstimate(
                level = battery.level,
                hoursAhead = hoursAhead.toDouble(),
                typicalRatePerHour = state.typicalRatePerHour
            )
            when {
                battery.pluggedIn -> NoteText(
                    "Estás cargando: la estimación supone que desconectas " +
                        "ahora con ${battery.level}%. Desconecta para verla " +
                        "con tu ritmo real."
                )
                estimate == null -> NoteText(
                    "Todavía no hay ritmo típico de uso registrado (sesiones " +
                        "de uso pasadas o la actual), así que no se inventa " +
                        "si llegas o no. Usa el teléfono una sesión completa " +
                        "y vuelve."
                )
                estimate.reaches && !estimate.tight -> Text(
                    "Llegas: con tu ritmo típico " +
                        "(${Calc.fmt1(estimate.typicalRatePerHour)} %/h) " +
                        "quedarías en ~${Calc.fmt1(estimate.projectedLevel)}% " +
                        "a esa hora.",
                    color = p.ok, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                )
                estimate.reaches -> Text(
                    "Llegas justo: quedarías en " +
                        "~${Calc.fmt1(estimate.projectedLevel)}%. Para ir " +
                        "seguro, gasta como mucho " +
                        "${Calc.fmt1(estimate.maxRatePerHour)} %/h.",
                    color = p.warning, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                )
                else -> Text(
                    "No llegas con tu ritmo típico " +
                        "(${Calc.fmt1(estimate.typicalRatePerHour)} %/h): se " +
                        "acabaría antes. Necesitas gastar como mucho " +
                        "${Calc.fmt1(estimate.maxRatePerHour)} %/h.",
                    color = p.danger, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(12.dp))
            DividerLine()
            Spacer(Modifier.height(8.dp))
            Text(
                "Qué apagar para llegar", color = p.text, fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Ahorro de batería") {
                AppActions.openBatterySaverSettings(context)
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Brillo y pantalla (Always On Display)") {
                AppActions.openAlwaysOnDisplay(context)
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Ubicación") {
                AppActions.openLocationSettings(context)
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Apps en segundo plano") {
                AppActions.openBackgroundLimits(context)
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Wi-Fi y Bluetooth") {
                AppActions.openWirelessSettings(context)
            }
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Baterion no puede apagar nada de esto por ti: Android lo " +
                    "reserva para ti en Ajustes. Cada botón abre la pantalla " +
                    "exacta y tú tocas."
            )
        }
        Spacer(Modifier.height(14.dp))

        // 3. Tarjeta de salud real como la vista previa: etiqueta naranja,
        // número grande en su sitio («— %» sin lectura firme, nunca una raya
        // suelta ni un porcentaje inventado), barra y rejilla de datos.
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp
        )) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    "Salud real de la batería", color = p.primary, fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Actualizado ${Calc.fmtTime(System.currentTimeMillis())}",
                    color = p.faint, fontSize = 12.5.sp
                )
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    health.realPercent?.let { Calc.fmt1(it) } ?: "—",
                    color = p.text, fontSize = 64.sp, fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-1.9).sp, lineHeight = 67.sp
                )
                Text(
                    " %", color = p.textSecondary, fontSize = 30.sp,
                    fontWeight = FontWeight.Bold, lineHeight = 67.sp
                )
            }
            Spacer(Modifier.height(2.dp))
            if (health.realPercent != null && health.realMah != null) {
                Text(
                    "Lo que guarda tu batería al 100% según su contador de carga: " +
                        "${Calc.fmtInt(health.realMah)} de ${Calc.fmtInt(prefs.capacityMah)} mAh " +
                        "de capacidad original. ${health.confidence}",
                    color = p.textSecondary, fontSize = 14.sp, lineHeight = 21.sp
                )
            } else {
                Text(
                    health.confidence + ". En cuanto cargues al 100% una vez, " +
                        "Baterion guardará la primera medición firme de " +
                        "capacidad real.",
                    color = p.textSecondary, fontSize = 14.sp, lineHeight = 21.sp
                )
            }
            Spacer(Modifier.height(14.dp))
            ProgressBar(
                fraction = ((health.realPercent ?: 0.0) / 100.0).toFloat()
                    .coerceIn(0f, 1f),
                color = p.primary
            )
            if (health.overCap) {
                Spacer(Modifier.height(10.dp))
                NoteText(
                    "El cálculo superó el 100% y se muestra con tope: tu batería está " +
                        "como nueva o la capacidad original configurada es menor que la real."
                )
            }
            if (prefs.settingsPercent != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Ajustes muestra ${prefs.settingsPercent}%" +
                        (health.realPercent?.let {
                            if (abs(it - prefs.settingsPercent) <= 3.0)
                                " · coincide con el valor real"
                            else " · no coincide con el valor real"
                        } ?: ""),
                    color = p.textSecondary, fontSize = 13.5.sp
                )
            }
            Spacer(Modifier.height(8.dp))
            DividerLine()
            val sess = state.session
            KvRow(
                "Nivel actual", "${battery.level}% · ${battery.status}",
                "Fuente", battery.plugged
            )
            KvRow(
                "Carga actual",
                battery.chargeCounterMah?.let { "${Calc.fmtInt(it)} mAh" } ?: "—",
                "Temperatura", "${Calc.fmt1(battery.tempC)} °C"
            )
            if (sess != null) {
                KvRow(
                    "Pantalla encendida", Calc.fmtDuration(sess.screenOnMin),
                    "Usado desde que se desconectó", "${sess.usedPercent}%"
                )
                KvRow(
                    "Pantalla apagada", Calc.fmtDuration(sess.screenOffMin),
                    "Desconectado a las",
                    "${Calc.fmtTime(sess.unplugTime)} · ${sess.unplugLevel}%"
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        // 4. Curva desde la desconexión, como la vista previa, con las
        // muestras reales guardadas desde que se desconectó el cargador.
        BCard {
            Text(
                "Curva desde la desconexión", color = p.text, fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            val curve = state.sessionSeries
            if (curve.size >= 2) {
                NoteText(
                    "Desde las ${Calc.fmtTime(curve.first().time)} " +
                        "(${curve.first().level}%) hasta ahora (${battery.level}%)."
                )
                Spacer(Modifier.height(10.dp))
                SimpleLineChart(values = curve.map { it.level.toFloat() })
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "${Calc.fmtTime(curve.first().time)} · ${curve.first().level}%",
                        color = p.textSecondary, fontSize = 12.5.sp
                    )
                    Text(
                        "Ahora · ${battery.level}%",
                        color = p.textSecondary, fontSize = 12.5.sp
                    )
                }
            } else {
                NoteText(
                    "Aún no hay curva: desconecta el cargador y usa el teléfono; " +
                        "Baterion guardará el nivel y dibujará aquí la caída desde " +
                        "la desconexión, sin inventar puntos."
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        // 5. Mayor consumo, como la vista previa (tras la curva).
        BCard {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Mayor consumo" + (state.session?.let {
                        " · desde las ${Calc.fmtTime(it.unplugTime)}"
                    } ?: ""),
                    color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "Ver todas", color = p.primary, fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clickable { onGoUso() }
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                )
            }
            Spacer(Modifier.height(4.dp))
            NoteText("Consumo estimado a partir del tiempo de uso de cada app.")
            Spacer(Modifier.height(8.dp))
            when {
                !state.usageAccess -> {
                    NoteText(
                        "Falta el Acceso de uso: Android pide concederlo a Baterion " +
                            "para ver el tiempo de uso por app. Sin ese permiso no " +
                            "se inventa ningún consumo."
                    )
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton("Conceder Acceso de uso") {
                        AppActions.openUsageAccess(context)
                    }
                }
                state.apps.isEmpty() -> NoteText(
                    "Todavía no hay uso registrado en esta sesión. Usa el teléfono " +
                        "un rato y aquí verás qué apps gastan más."
                )
                else -> {
                    state.apps.take(5).forEach { app ->
                        InfoRow(
                            app.label,
                            "≈ ${Calc.fmt1(app.estPercent)}% · ${Calc.fmtInt(app.estMah)} mAh est."
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    NoteText(
                        "Estimación basada en tiempo de uso: Android no expone el " +
                            "consumo exacto por app a terceros."
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        // 6. Cómo se mide
        BCard {
            Text("Cómo se mide la salud", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            if (health.realPercent != null && health.realMah != null) {
                Text(
                    "${Calc.fmt1(health.realPercent)}% · ${Calc.fmtInt(health.realMah)} mAh " +
                        "de ${Calc.fmtInt(prefs.capacityMah)} mAh originales",
                    color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold
                )
            } else {
                Text(
                    "Sin medición firme todavía",
                    color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(4.dp))
            NoteText(health.confidence)
            if (health.methods.isNotEmpty()) {
                DividerLine()
                health.methods.forEach { method ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                method.name, color = p.text, fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(method.detail, color = p.textSecondary, fontSize = 13.sp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            buildString {
                                method.percent?.let { append("${Calc.fmt1(it)}%") }
                                if (method.percent != null && method.mah != null) append(" · ")
                                method.mah?.let { append("${Calc.fmtInt(it)} mAh") }
                                if (isEmpty()) append("—")
                            },
                            color = p.primary, fontSize = 15.sp, fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Desde la primera apertura, Baterion estima la salud con el " +
                    "contador de carga de tu teléfono, corrigiendo que el " +
                    "porcentaje mostrado no es lineal frente a ese contador. " +
                    "Cuantos más métodos coincidan, más fiable es el resultado; " +
                    "la lectura más firme es la de carga completa al 100%."
            )
        }
        Spacer(Modifier.height(14.dp))

        // 5. Última carga completa
        val lastFull = health.lastFull
        if (lastFull != null) {
            BCard {
                Text("Última carga completa", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${Calc.fmt1(lastFull.percent)}%",
                    color = p.primary, fontSize = 58.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.7).sp, lineHeight = 61.sp
                )
                InfoRow(
                    "Capacidad medida",
                    "${Calc.fmtInt(lastFull.mah)} mAh de ${Calc.fmtInt(prefs.capacityMah)} mAh"
                )
                InfoRow("Fecha", Calc.fmtDateTime(lastFull.time))
                health.averageLast5?.let {
                    InfoRow("Media de las últimas 5", "${Calc.fmt1(it)}%")
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        // 6. Comparar con Ajustes
        BCard {
            Text("Comparar con Ajustes", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            var settingsText by remember(prefs.settingsPercent) {
                mutableStateOf(prefs.settingsPercent?.toString() ?: "")
            }
            NoteText(
                "Si tu teléfono muestra la salud en Ajustes → Batería, escribe " +
                    "ese porcentaje para compararlo con la medición de Baterion."
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = settingsText,
                    onValueChange = { v ->
                        settingsText = v.filter { it.isDigit() }.take(3)
                    },
                    label = { Text("% que muestra Ajustes") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = p.primary,
                        unfocusedBorderColor = p.border,
                        focusedLabelColor = p.primary,
                        unfocusedLabelColor = p.textSecondary,
                        focusedTextColor = p.text,
                        unfocusedTextColor = p.text,
                        cursorColor = p.primary
                    )
                )
                Spacer(Modifier.width(12.dp))
                PrimaryButton("Guardar", fillWidth = false) {
                    val value = settingsText.toIntOrNull()?.coerceIn(0, 100)
                    vm.setSettingsPercent(value)
                }
            }
            val settingsPct = prefs.settingsPercent
            val realPct = health.realPercent
            if (settingsPct != null) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Ajustes", color = p.textSecondary, fontSize = 14.sp,
                        modifier = Modifier.width(64.dp)
                    )
                    Box(Modifier.weight(1f)) {
                        ProgressBar(settingsPct / 100f, color = p.textSecondary)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "$settingsPct%", color = p.text, fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Real", color = p.textSecondary, fontSize = 14.sp,
                        modifier = Modifier.width(64.dp)
                    )
                    Box(Modifier.weight(1f)) {
                        ProgressBar(
                            ((realPct ?: 0.0) / 100.0).toFloat(), color = p.primary
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        realPct?.let { "${Calc.fmt1(it)}%" } ?: "—",
                        color = p.primary, fontSize = 14.sp, fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.height(12.dp))
                if (realPct != null) {
                    val diff = abs(realPct - settingsPct)
                    NoteText(
                        if (diff <= 3.0)
                            "Coinciden: la diferencia es de ${Calc.fmt1(diff)} puntos, " +
                                "dentro del margen normal de medición."
                        else
                            "No coinciden: hay ${Calc.fmt1(diff)} puntos de diferencia. " +
                                "Ajustes suele redondear o actualizarse poco; la " +
                                "medición de carga completa es la referencia más firme."
                    )
                } else {
                    NoteText(
                        "Cuando Baterion tenga su primera medición firme podrás " +
                            "compararla con el ${settingsPct}% de Ajustes."
                    )
                }
                Spacer(Modifier.height(8.dp))
                SecondaryButton("Borrar comparación") {
                    settingsText = ""
                    vm.setSettingsPercent(null)
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        // 7. Puntuación de cuidado
        BCard {
            Text("Cómo cuidas tu batería", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.width(104.dp).height(104.dp),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.foundation.Canvas(
                        Modifier.width(104.dp).height(104.dp)
                    ) {
                        val stroke = 11.dp.toPx()
                        // El trazo se centra en el arco: sin inset sobresale
                        // stroke/2 y el separador de abajo cruzaba el anillo.
                        val inset = stroke / 2f
                        val arcSize = androidx.compose.ui.geometry.Size(
                            size.width - stroke, size.height - stroke
                        )
                        val arcTopLeft = androidx.compose.ui.geometry.Offset(inset, inset)
                        drawArc(
                            color = p.track, startAngle = -90f, sweepAngle = 360f,
                            useCenter = false, topLeft = arcTopLeft, size = arcSize,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(
                                stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round
                            )
                        )
                        drawArc(
                            color = p.amber, startAngle = -90f,
                            sweepAngle = 360f * state.care.score / 100f,
                            useCenter = false, topLeft = arcTopLeft, size = arcSize,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(
                                stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round
                            )
                        )
                    }
                    Text(
                        "${state.care.score}", color = p.text, fontSize = 34.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        state.care.label, color = p.text, fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(3.dp))
                    NoteText(
                        if (state.care.charges > 0)
                            "De tus últimas ${state.care.charges} cargas"
                        else
                            "Aún no hay cargas registradas para puntuar tus hábitos."
                    )
                }
            }
            if (state.care.charges == 0) {
                Spacer(Modifier.height(12.dp))
                NoteText(
                    "La puntuación se calcula con tus cargas reales: cuánto " +
                        "cargas al 100%, cuánto tiempo pasa conectado al 100%, " +
                        "calor al cargar y cargas desde muy bajo. Sin cargas " +
                        "registradas no se inventa ninguna nota."
                )
            } else if (state.care.penalties.isEmpty()) {
                Spacer(Modifier.height(12.dp))
                NoteText("Sin penalizaciones en tus últimas cargas. Sigue así.")
            } else {
                Spacer(Modifier.height(14.dp))
                DividerLine()
                state.care.penalties.forEach { penalty ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                penalty.title, color = p.text, fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(penalty.detail, color = p.textSecondary, fontSize = 13.sp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "${penalty.points}",
                            color = if (penalty.points <= -10) p.danger else p.warning,
                            fontSize = 16.sp, fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        // 8. Tiempo al 100%
        BCard {
            Text("Tiempo al 100% conectado", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            if (state.timeAt100Week.isNotEmpty()) {
                WeekBars(state.timeAt100Week)
                Spacer(Modifier.height(12.dp))
                val avgHours = state.timeAt100Week.map { it.second }.average()
                InfoRow("Media diaria (7 días)", "${Calc.fmt1(avgHours)} h al día")
            } else {
                NoteText("Aún no hay datos de tiempo al 100% esta semana.")
                Spacer(Modifier.height(8.dp))
            }
            NoteText(
                "Pasar muchas horas conectado al 100% envejece la batería. " +
                    "Si cargas de noche, activa el límite de carga al 80% en " +
                    "Ajustes → Batería → Protección de batería."
            )
        }
        Spacer(Modifier.height(14.dp))

        // 9. Historial de salud mes a mes: firmes vs estimadas.
        BCard {
            Text("Historial de salud mes a mes", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            if (state.monthHealth.isEmpty()) {
                NoteText(
                    "Todavía no hay lecturas de salud. Con la primera carga " +
                        "completa verás aquí la evolución mes a mes."
                )
            } else {
                MonthlyHealthChart(state.monthHealth.takeLast(12))
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.width(14.dp).height(14.dp)
                            .background(p.primary, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Firme (carga completa)", color = p.textSecondary, fontSize = 12.5.sp
                    )
                    Spacer(Modifier.width(16.dp))
                    Box(
                        Modifier.width(14.dp).height(14.dp)
                            .background(p.amber.copy(alpha = 0.45f), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Estimada / inmediata", color = p.textSecondary, fontSize = 12.5.sp
                    )
                }
                Spacer(Modifier.height(8.dp))
                NoteText(
                    "Las firmes salen del contador al 100%; las estimadas, de " +
                        "cargas grandes y de la lectura inmediata. Se muestran " +
                        "separadas porque no tienen la misma precisión."
                )
                state.monthHealth.takeLast(6).reversed().forEach { month ->
                    DividerLine()
                    InfoRow(
                        monthLabel(month),
                        buildString {
                            month.firmPercent?.let {
                                append("Firme ${Calc.fmt1(it)}% (${month.firmCount})")
                            }
                            if (month.firmPercent != null &&
                                month.estimatedPercent != null) append(" · ")
                            month.estimatedPercent?.let {
                                append("Est. ${Calc.fmt1(it)}% (${month.estimatedCount})")
                            }
                            if (isEmpty()) append("—")
                        }
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        // Ciclos reales, comparación, reloj y reporte mensual (2.2.0).
        BCard {
            Text("Ciclos y vida útil", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            val outlook = state.cyclesOutlook
            if (outlook == null) {
                NoteText(
                    "Todavía no hay ciclos contados ni salud suficiente " +
                        "para estimar. Cada 100% cargado en total cuenta " +
                        "como 1 ciclo."
                )
            } else {
                InfoRow("Ciclos contados por Baterion", Calc.fmt1(outlook.cyclesCounted))
                outlook.cyclesPerDay?.let {
                    InfoRow("Ritmo observado", "${Calc.fmt2(it)} ciclos/día")
                }
                InfoRow(
                    "Bajaría del 80% de salud",
                    outlook.below80At?.let { Calc.fmtDay(it) }
                        ?: "sin ritmo suficiente aún"
                )
                NoteText(
                    "Estimación según tu desgaste observado por ciclo y " +
                        "tu ritmo de carga. Cambia si cambian tus hábitos; " +
                        "no es una fecha garantizada."
                )
            }
            DividerLine()
            Text("Comparar con teléfonos iguales", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            val nightRate = state.nightReports.firstOrNull()?.perHour
                ?: state.session?.drainOffPerHour
            InfoRow(
                "Tu drenaje en reposo",
                nightRate?.let { "${Calc.fmt1(it)} %/h" } ?: "sin medición"
            )
            InfoRow("Rango normal conocido", "0,3–0,5 %/h")
            InfoRow("Drenaje alto", "1,5 %/h o más")
            NoteText(
                "Comparación contra rangos normales conocidos. La " +
                    "comparación real con otros teléfonos iguales " +
                    "requiere una comunidad/servidor que aún no está " +
                    "activo: no se muestran promedios inventados."
            )
            DividerLine()
            Text("Reloj", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            NoteText(
                "Android no deja leer la batería de tu reloj desde el " +
                    "teléfono sin una app compañera instalada en el reloj. " +
                    "Las alertas de Baterion sí llegan al reloj; el nivel " +
                    "del reloj no se muestra porque sería inventado."
            )
            Spacer(Modifier.height(10.dp))
            PrimaryButton("Compartir reporte mensual") { vm.shareMonthlyReport() }
        }
        Spacer(Modifier.height(14.dp))

        // 10. Capacidad original
        BCard {
            Text("Capacidad original", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            var capacityText by remember(prefs.capacityMah) {
                mutableStateOf(prefs.capacityMah.toString())
            }
            NoteText(
                "La salud real se calcula contra la capacidad original de " +
                    "fábrica. Si tu modelo indica otra cifra, corrígela aquí."
            )
            state.designCapacityMah?.let { design ->
                Spacer(Modifier.height(8.dp))
                NoteText("Tu teléfono indica ${Calc.fmtInt(design)} mAh nominales.")
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = capacityText,
                    onValueChange = { v ->
                        capacityText = v.filter { it.isDigit() }.take(6)
                    },
                    label = { Text("Capacidad original (mAh)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = p.primary,
                        unfocusedBorderColor = p.border,
                        focusedLabelColor = p.primary,
                        unfocusedLabelColor = p.textSecondary,
                        focusedTextColor = p.text,
                        unfocusedTextColor = p.text,
                        cursorColor = p.primary
                    )
                )
                Spacer(Modifier.width(12.dp))
                PrimaryButton("Guardar", fillWidth = false) {
                    capacityText.toIntOrNull()?.let { vm.setCapacity(it) }
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        // 11. Lecturas de carga completa guardadas
        BCard {
            Text("Lecturas de carga completa guardadas", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            if (state.readings.isEmpty()) {
                NoteText(
                    "Todavía no hay lecturas guardadas. Cada vez que cargues " +
                        "al 100%, Baterion guardará la capacidad medida."
                )
            } else {
                state.readings.forEach { reading ->
                    InfoRow(
                        Calc.fmtDateTime(reading.time),
                        "${Calc.fmtInt(reading.mah)} mAh · ${Calc.fmt1(reading.percent)}%"
                    )
                }
                Spacer(Modifier.height(12.dp))
                SecondaryButton("Borrar lecturas") { vm.clearReadings() }
            }
        }
        Spacer(Modifier.height(14.dp))

        // 12. Cómo funciona
        BCard {
            Text("Cómo funciona", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Baterion mide la capacidad real cuando cargas al 100% y la " +
                    "compara con la capacidad original de fábrica. Como toda " +
                    "medición sin laboratorio, tiene un margen de ±2-3%: lo " +
                    "que importa es la tendencia entre lecturas, no un solo " +
                    "número. Baterion no puede reparar la batería ni cambiar " +
                    "el firmware; sí puede ayudarte a cuidarla y a detectar " +
                    "drenajes anormales."
            )
        }

        Salud240(state, vm)
        }
    }
}


@Composable
private fun StatCell(value: String, label: String, modifier: Modifier, divider: Boolean = false) {
    val p = LocalPalette.current
    Row(modifier) {
        if (divider) {
            Box(
                Modifier.width(1.dp).height(52.dp)
                    .background(p.border)
            )
        }
        Column(
            Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(3.dp))
            Text(label, color = p.textSecondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun KvRow(label1: String, value1: String, label2: String, value2: String) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f).padding(top = 13.dp, bottom = 12.dp, end = 4.dp)) {
            Text(label1, color = p.textSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
            Spacer(Modifier.height(4.dp))
            Text(value1, color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.width(1.dp).height(64.dp).background(p.border))
        Column(
            Modifier.weight(1f)
                .padding(top = 13.dp, bottom = 12.dp, start = 16.dp, end = 4.dp)
        ) {
            Text(label2, color = p.textSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
            Spacer(Modifier.height(4.dp))
            Text(value2, color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}


private fun monthLabel(month: MonthHealth): String {
    val names = listOf(
        "Ene", "Feb", "Mar", "Abr", "May", "Jun",
        "Jul", "Ago", "Sep", "Oct", "Nov", "Dic"
    )
    return "${names.getOrElse(month.month - 1) { "?" }} ${month.year}"
}

/** Barras por mes: firme sólida naranja, estimada ámbar translúcida. */
@Composable
private fun MonthlyHealthChart(months: List<MonthHealth>) {
    val p = LocalPalette.current
    val values = months.flatMap {
        listOfNotNull(it.firmPercent, it.estimatedPercent)
    }
    if (values.isEmpty()) return
    val lo = (values.min() - 5.0).coerceIn(0.0, 95.0)
    val hi = 100.0
    Column {
        androidx.compose.foundation.Canvas(
            Modifier.fillMaxWidth().height(140.dp)
        ) {
            val groupW = size.width / months.size
            val barW = (groupW * 0.32f).coerceAtMost(28.dp.toPx())
            months.forEachIndexed { i, month ->
                val centerX = groupW * i + groupW / 2f
                fun bar(percent: Double?, x: Float, color: androidx.compose.ui.graphics.Color) {
                    if (percent == null) return
                    val frac = ((percent - lo) / (hi - lo)).toFloat().coerceIn(0.02f, 1f)
                    val h = size.height * frac
                    drawRoundRect(
                        color = color,
                        topLeft = androidx.compose.ui.geometry.Offset(x, size.height - h),
                        size = androidx.compose.ui.geometry.Size(barW, h),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx())
                    )
                }
                bar(month.firmPercent, centerX - barW - 2.dp.toPx(), p.primary)
                bar(
                    month.estimatedPercent, centerX + 2.dp.toPx(),
                    p.amber.copy(alpha = 0.45f)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            months.forEach { month ->
                Text(
                    monthLabel(month).substringBefore(" "),
                    color = p.textSecondary, fontSize = 11.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
