package com.baterion.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import com.baterion.app.domain.TipCategory
import com.baterion.app.domain.Tips
import com.baterion.app.ui.components.BCard
import com.baterion.app.ui.components.BatteryRing
import com.baterion.app.ui.components.DividerLine
import com.baterion.app.ui.components.FilterChips
import com.baterion.app.ui.components.InfoRow
import com.baterion.app.ui.components.LogoMark
import com.baterion.app.ui.components.NoteText
import com.baterion.app.ui.components.PrimaryButton
import com.baterion.app.ui.components.ProgressBar
import com.baterion.app.ui.components.SecondaryButton
import com.baterion.app.ui.components.SectionTitle
import com.baterion.app.ui.components.SimpleLineChart
import com.baterion.app.ui.components.WeekBars
import com.baterion.app.ui.theme.LocalPalette
import com.baterion.app.viewmodel.MainViewModel
import com.baterion.app.viewmodel.UiState
import kotlin.math.abs
import kotlin.math.roundToLong

@Composable
fun SaludScreen(state: UiState, vm: MainViewModel, onGoDrenaje: () -> Unit = {}) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val battery = state.battery
    val health = state.health
    val prefs = state.prefs

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 112.dp)
    ) {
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
                    stateLabel = if (battery.charging) "Cargando" else "Descargando"
                )
                Spacer(Modifier.height(14.dp))
                val rate = state.session?.drainOnPerHour
                if (rate != null && rate > 0.0 && !battery.charging) {
                    val hours = battery.level / rate
                    val until = System.currentTimeMillis() +
                        (hours * 3600_000.0).roundToLong()
                    Row {
                        Text(
                            "Te dura hasta las ", color = p.text, fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "~${Calc.fmtTime(until)}", color = p.primary,
                            fontSize = 17.sp, fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Al ritmo de hoy (${Calc.fmt1(rate)} %/h con pantalla " +
                            "encendida). Es una estimación: cambia según lo que hagas.",
                        color = p.textSecondary, fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                } else if (battery.charging) {
                    Text(
                        "Cargando ahora", color = p.text, fontSize = 17.sp,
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
                        "Usa el teléfono un rato sin conectar y Baterion " +
                            "estimará hasta qué hora te dura la carga.",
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
                        androidx.compose.material.icons.Icons.Filled.DarkMode,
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
                    health.confidence + ". Todavía no hay una lectura firme: " +
                        "carga al 100% una vez y Baterion guardará la primera " +
                        "medición de capacidad real, sin inventar el número.",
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

        // 4. Datos de sesión / mayor consumo estimado
        SectionTitle("Mayor consumo")
        if (!state.usageAccess) {
            BCard {
                Text(
                    "Falta el Acceso de uso",
                    color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                NoteText(
                    "Para estimar qué apps consumen más, Android pide conceder " +
                        "«Acceso de uso» a Baterion. Sin ese permiso no se puede " +
                        "ver el tiempo de uso por app."
                )
                Spacer(Modifier.height(12.dp))
                PrimaryButton("Conceder Acceso de uso") {
                    AppActions.openUsageAccess(context)
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        val session = state.session
        if (session != null) {
            BCard {
                InfoRow(
                    "Desconectaste a las",
                    "${Calc.fmtTime(session.unplugTime)} · ${session.unplugLevel}%"
                )
                InfoRow("Usado desde la desconexión", "${session.usedPercent}%")
                InfoRow("Pantalla encendida", Calc.fmtDuration(session.screenOnMin))
                InfoRow("Pantalla apagada", Calc.fmtDuration(session.screenOffMin))
                session.drainOnPerHour?.let {
                    InfoRow("Consumo con pantalla encendida", "${Calc.fmt1(it)} %/h")
                }
                session.drainOffPerHour?.let {
                    InfoRow(
                        "Drenaje en reposo",
                        "${Calc.fmt1(it)} %/h · ${Calc.drainVerdict(it).label}"
                    )
                }
                InfoRow("Temperatura", "${Calc.fmt1(battery.tempC)} °C")
                InfoRow(
                    "Carga actual",
                    battery.chargeCounterMah?.let { "${Calc.fmtInt(it)} mAh" } ?: "—"
                )

                if (state.apps.isNotEmpty()) {
                    DividerLine()
                    Text(
                        "Mayor consumo",
                        color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(2.dp))
                    NoteText("Estimación basada en tiempo de uso")
                    Spacer(Modifier.height(8.dp))
                    state.apps.take(3).forEach { app ->
                        InfoRow(
                            app.label,
                            "≈ ${Calc.fmt1(app.estPercent)}% · ${Calc.fmtInt(app.estMah)} mAh est."
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    NoteText(
                        "Android no expone el consumo exacto por app, así que " +
                            "estos valores son estimados a partir del tiempo de " +
                            "uso en pantalla y en segundo plano."
                    )
                }
            }
        } else {
            BCard {
                NoteText(
                    if (battery.charging)
                        "Estás cargando. Los datos de sesión aparecen cuando " +
                            "desconectes el cargador."
                    else
                        "Aún no hay sesión registrada desde la última desconexión. " +
                            "Carga, desconecta y usa el teléfono para verla aquí."
                )
                Spacer(Modifier.height(8.dp))
                InfoRow("Temperatura", "${Calc.fmt1(battery.tempC)} °C")
                InfoRow(
                    "Carga actual",
                    battery.chargeCounterMah?.let { "${Calc.fmtInt(it)} mAh" } ?: "—"
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        // 4. Cómo se mide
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
                "Cuantos más métodos coincidan, más fiable es el resultado. " +
                    "La lectura más firme es la de carga completa al 100%."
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
                        drawArc(
                            color = p.track, startAngle = -90f, sweepAngle = 360f,
                            useCenter = false,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(
                                stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round
                            )
                        )
                        drawArc(
                            color = p.amber, startAngle = -90f,
                            sweepAngle = 360f * state.care.score / 100f,
                            useCenter = false,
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

        // 9. Historial de salud
        BCard {
            Text("Historial de salud", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            if (state.readings.size >= 2) {
                SimpleLineChart(
                    values = state.readings.reversed().map { it.percent.toFloat() }
                )
                Spacer(Modifier.height(8.dp))
                val oldest = state.readings.last()
                val newest = state.readings.first()
                InfoRow(
                    "Primera lectura",
                    "${Calc.fmt1(oldest.percent)}% · ${Calc.fmtDateTime(oldest.time)}"
                )
                InfoRow(
                    "Última lectura",
                    "${Calc.fmt1(newest.percent)}% · ${Calc.fmtDateTime(newest.time)}"
                )
            } else {
                NoteText(
                    "Con dos o más lecturas de carga completa verás aquí la " +
                        "evolución de tu salud real en el tiempo."
                )
            }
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

        // 12. Consejos
        SectionTitle("Consejos para gastar menos")
        val appliedCount = prefs.appliedTips.size
        var tipFilter by remember { mutableStateOf("Todos") }
        BCard {
            Text(
                "$appliedCount de ${Tips.all.size} consejos aplicados",
                color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))
            ProgressBar(
                if (Tips.all.isEmpty()) 0f else appliedCount.toFloat() / Tips.all.size,
                color = p.primary
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                FilterChips(
                    options = listOf("Todos") + TipCategory.entries.map { it.label },
                    selected = tipFilter,
                    onSelect = { tipFilter = it }
                )
            }
            Spacer(Modifier.height(8.dp))
            val visibleTips = if (tipFilter == "Todos") Tips.all
                else Tips.all.filter { it.category.label == tipFilter }
            visibleTips.forEach { tip ->
                val applied = tip.id in prefs.appliedTips
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Checkbox(
                        checked = applied,
                        onCheckedChange = { vm.toggleTip(tip.id) },
                        colors = CheckboxDefaults.colors(
                            checkedColor = p.primary,
                            uncheckedColor = p.textSecondary,
                            checkmarkColor = p.onPrimary
                        )
                    )
                    Column(Modifier.weight(1f).padding(top = 10.dp)) {
                        Text(
                            tip.title, color = p.text, fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(tip.detail, color = p.textSecondary, fontSize = 13.sp)
                        Text(
                            tip.category.label, color = p.primary, fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        // 13. Cómo funciona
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

        Spacer(Modifier.height(96.dp))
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
