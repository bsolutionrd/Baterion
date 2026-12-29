package com.baterion.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baterion.app.data.AppActions
import com.baterion.app.domain.Calc
import com.baterion.app.domain.AppWatcher275
import com.baterion.app.domain.DrainVerdict
import com.baterion.app.ui.components.BCard
import com.baterion.app.ui.components.DividerLine
import com.baterion.app.ui.components.InfoRow
import com.baterion.app.ui.components.NoteText
import com.baterion.app.ui.components.PrimaryButton
import com.baterion.app.ui.components.ProgressBar
import com.baterion.app.ui.components.ScreenTitle
import com.baterion.app.ui.components.SecondaryButton
import com.baterion.app.ui.components.SectionTitle
import com.baterion.app.ui.components.WeekBars
import com.baterion.app.ui.components.QuestionHeader
import com.baterion.app.ui.components.VerMasSection
import com.baterion.app.ui.components.BigMetricCard
import com.baterion.app.ui.components.ToggleRow
import com.baterion.app.ui.components.SegmentBar
import com.baterion.app.ui.components.SliderRow
import com.baterion.app.ui.components.StatusPill
import com.baterion.app.ui.components.MeaningText
import com.baterion.app.ui.components.InnerTabs
import com.baterion.app.ui.theme.LocalPalette
import com.baterion.app.viewmodel.MainViewModel
import com.baterion.app.viewmodel.UiState

@Composable
private fun verdictColor(verdict: DrainVerdict): Color {
    val p = LocalPalette.current
    return when (verdict) {
        DrainVerdict.EXCELENTE, DrainVerdict.NORMAL -> p.ok
        DrainVerdict.ALTO -> p.warning
        DrainVerdict.SEVERO -> p.danger
        DrainVerdict.SIN_DATOS -> p.textSecondary
    }
}

private data class ChecklistStep(
    val id: String,
    val title: String,
    val detail: String
)

@Composable
fun DrenajeScreen(state: UiState, vm: MainViewModel) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val session = state.session
    val drainOff = session?.drainOffPerHour
    val verdict = Calc.drainVerdict(drainOff)
    val prefs = state.prefs
    var drenTab271 by remember { mutableStateOf("Resumen") }
    // Acceso directo al vigilante (2.8.1): tarjeta visible arriba y
    // scroll a su tarjeta completa, sin buscarla entre el resto.
    val drenScroll = rememberScrollState()
    val drenScope = rememberCoroutineScope()
    var watcherY by remember { mutableStateOf<Int?>(null) }

    val steps = listOf(
        ChecklistStep(
            id = "suspension",
            title = "Apps en suspensión profunda",
            detail = "En Límites de uso en segundo plano, añade a «Suspensión profunda» " +
                "las apps que casi no usas y revisa las que ya están en suspensión. " +
                "Ninguna app puede ponerlas ahí por ti de un toque: Samsung exige que " +
                "lo hagas tú en sus ajustes, y Baterion solo te lleva a la pantalla exacta."
        ),
        ChecklistStep(
            id = "aod",
            title = "Always On Display en «tocar para mostrar»",
            detail = "Si el Always On Display está siempre encendido, gasta batería toda " +
                "la noche. Déjalo en «Tocar para mostrar» o prográmalo para que se " +
                "apague mientras duermes."
        ),
        ChecklistStep(
            id = "escaneo",
            title = "Apagar la búsqueda Wi-Fi y Bluetooth por ubicación",
            detail = "En Ubicación → Servicios de ubicación, apaga «Búsqueda de Wi-Fi» y " +
                "«Búsqueda de Bluetooth». Esos escaneos despiertan el teléfono aunque " +
                "el Wi-Fi y el Bluetooth estén apagados."
        ),
        ChecklistStep(
            id = "fondo",
            title = "Limitar el uso en segundo plano de las que más gastan",
            detail = "En los ajustes de batería de Samsung, revisa qué apps consumen en " +
                "segundo plano y limita las que no necesiten estar siempre activas. " +
                "Ten en cuenta que limitar una app de mensajes puede retrasar sus avisos."
        ),
        ChecklistStep(
            id = "cache",
            title = "Borrar solo la caché de One UI Home",
            detail = "En la información de One UI Home → Almacenamiento, pulsa «Borrar " +
                "caché». Nunca pulses «Borrar datos»: perderías la organización de tu " +
                "pantalla de inicio. Borrar la caché es seguro y a veces ayuda tras " +
                "una actualización grande del sistema."
        ),
        ChecklistStep(
            id = "reinicio",
            title = "Reinicio automático programado",
            detail = "Programa un reinicio automático una o dos veces por semana, de " +
                "madrugada. Un reinicio limpia procesos atascados que pueden mantener " +
                "el teléfono despierto sin que lo notes."
        )
    )
    val doneCount = steps.count { it.id in prefs.checklistDone }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(drenScroll)
            .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 104.dp)
    ) {
        QuestionHeader("Drenaje", "¿Qué bajó la batería?", "Sobre todo mientras no usabas el teléfono.")
        InnerTabs(listOf("Resumen", "Apps", "Sueño profundo"), drenTab271) { drenTab271 = it }

        if (drenTab271 == "Resumen") {
        // ===== Apps gastonas: acceso directo visible (2.8.1) =====
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    "Apps gastonas en segundo plano",
                    color = p.text, fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(
                    if (prefs.appWatcherOn) "Activado" else "Apagado",
                    if (prefs.appWatcherOn) true else null
                )
            }
            Spacer(Modifier.height(6.dp))
            NoteText(
                "Si una app consume mucho en segundo plano, Baterion " +
                    "la desactiva en segundo plano hasta que se calme " +
                    "y la reactiva sola cuando ya no consume (o al " +
                    "abrirla). Aquí abajo está su tarjeta completa " +
                    "con umbrales, registro y lista blanca."
            )
            Spacer(Modifier.height(8.dp))
            PrimaryButton("Ver y ajustar") {
                watcherY?.let { y ->
                    drenScope.launch {
                        drenScroll.animateScrollTo((y - 12).coerceAtLeast(0))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // ===== Vista previa: héroe de la noche / reposo =====
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    state.nightReports.firstOrNull()?.let { "Anoche, con la pantalla apagada" }
                        ?: "Con la pantalla apagada",
                    color = p.textSecondary, fontSize = 13.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
                )
                StatusPill(
                    when {
                        drainOff == null -> "Sin medición"
                        drainOff < 1.0 -> "Bien"
                        drainOff < 1.5 -> "Regular"
                        else -> "Mal"
                    },
                    when {
                        drainOff == null -> null
                        drainOff < 1.0 -> true
                        drainOff < 1.5 -> null
                        else -> false
                    }
                )
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    drainOff?.let { Calc.fmt1(it) } ?: "—",
                    color = if (drainOff == null) p.textSecondary else verdictColor(verdict),
                    fontSize = 52.sp, lineHeight = 56.sp,
                    fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.5).sp
                )
                Text(" % por hora", color = p.textSecondary, fontSize = 22.sp,
                    fontWeight = FontWeight.Bold, lineHeight = 56.sp)
            }
            Spacer(Modifier.height(4.dp))
            MeaningText(
                when {
                    drainOff == null ->
                        "Todavía no hay medición: deja el teléfono quieto con " +
                            "la pantalla apagada y sin cargar un rato, o haz la " +
                            "prueba manual en «Ver más». No se inventa el número."
                    drainOff < 1.0 ->
                        "Menos de 1% por hora es lo normal: no hay ninguna app " +
                            "robando batería con la pantalla apagada."
                    drainOff < 1.5 ->
                        "Un poco alto. Lo normal es 0,3–0,5 %/h; revisa la " +
                            "pestaña Apps por si algo despierta el teléfono."
                    else ->
                        "Alto: 1,5 %/h o más es un problema. Algo mantiene el " +
                            "teléfono despierto; mira Apps y Sueño profundo."
                }
            )
            Spacer(Modifier.height(6.dp))
            DividerLine()
            state.nightReports.firstOrNull()?.let { night ->
                InfoRow("Horario", "${Calc.fmtTime(night.start)} → ${Calc.fmtTime(night.end)}")
                InfoRow("Bajó", "${night.fromLevel}% → ${night.toLevel}%")
            } ?: session?.let {
                InfoRow("Desde que desconectaste", "${Calc.fmtTime(it.unplugTime)} · ${it.unplugLevel}%")
            }
            InfoRow("Temperatura ahora", "${Calc.fmt1(state.battery.tempC)} °C")
            InfoRow(
                "Durmió profundo",
                session?.deepSleepPercent?.let { "$it% del reposo (estimado)" } ?: "Sin datos aún",
                valueColor = session?.deepSleepPercent?.let { if (it >= 85) p.ok else p.warning }
            )
        }
        Spacer(Modifier.height(12.dp))

        // ===== Vista previa: cómo pasó el reposo (segmentos) =====
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Text("Cómo pasó el reposo el teléfono", color = p.textSecondary,
                fontSize = 13.sp, fontWeight = FontWeight.Bold)
            val off = session?.screenOffMin ?: 0L
            val on = session?.screenOnMin ?: 0L
            val deepPct = session?.deepSleepPercent
            if (session == null || (off == 0L && on == 0L)) {
                Spacer(Modifier.height(8.dp))
                MeaningText(
                    "Sin sesión registrada todavía. Desconecta el cargador, " +
                        "usa el teléfono y déjalo reposar: aquí verás cuánto " +
                        "durmió profundo, ligero y despierto (estimado)."
                )
            } else {
                val deepMin = if (deepPct != null) off * deepPct / 100 else 0L
                val lightMin = (off - deepMin).coerceAtLeast(0)
                Spacer(Modifier.height(12.dp))
                SegmentBar(listOf(
                    deepMin.toFloat() to p.ok,
                    lightMin.toFloat() to p.primary,
                    on.toFloat() to p.danger
                ))
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple("SUEÑO PROFUNDO", Calc.fmtDuration(deepMin), p.ok),
                        Triple("SUEÑO LIGERO", Calc.fmtDuration(lightMin), p.primary),
                        Triple("DESPIERTO", Calc.fmtDuration(on), p.danger)
                    ).forEach { (label, value, color) ->
                        Column(
                            Modifier.weight(1f)
                                .background(p.surfaceAlt, RoundedCornerShape(8.dp))
                                .padding(10.dp)
                        ) {
                            Text(label, color = color, fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold)
                            Text(value, color = p.text, fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold)
                            Text(
                                when (label) {
                                    "SUEÑO PROFUNDO" -> "Casi no gasta. Esto es lo bueno."
                                    "SUEÑO LIGERO" -> "Revisa mensajes de vez en cuando."
                                    else -> "Pantalla encendida o apps trabajando."
                                },
                                color = p.textSecondary, fontSize = 11.5.sp, lineHeight = 15.sp
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                NoteText("Estimado desde el drenaje en reposo, no lectura directa de Android.")
            }
        }
        Spacer(Modifier.height(12.dp))

        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Text(
                "Desde que desconectaste" + (session?.let { " (${Calc.fmtDuration(it.totalMin)})" } ?: ""),
                color = p.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold
            )
            if (session == null) {
                Spacer(Modifier.height(8.dp))
                MeaningText("Sin sesión todavía: carga, desconecta y vuelve aquí.")
            } else {
                InfoRow("Pantalla encendida", Calc.fmtDuration(session.screenOnMin))
                InfoRow("Pantalla apagada", Calc.fmtDuration(session.screenOffMin))
                InfoRow("Batería usada", "${session.usedPercent}%")
            }
        }
        Spacer(Modifier.height(12.dp))

        // ===== Apps gastonas en segundo plano (2.7.5, nombre
        // claro y acceso directo en 2.8.1) =====
        BCard(
            modifier = Modifier.onGloballyPositioned {
                watcherY = it.positionInParent().y.toInt()
            },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    "Apps gastonas en segundo plano",
                    color = p.text, fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(
                    if (prefs.appWatcherOn) "Activado" else "Apagado",
                    if (prefs.appWatcherOn) true else null
                )
            }
            Spacer(Modifier.height(6.dp))
            NoteText(
                "Revisa cada 30 min. Si una app gasta mucho en " +
                    "segundo plano, la desactiva ahí hasta que se " +
                    "calme y la reactiva sola. Estimación por " +
                    "tiempo de uso; con Shizuku lo hace de verdad, " +
                    "sin Shizuku solo avisa. Nunca toca sistema, " +
                    "mensajería/llamadas/alarma, tu lista blanca ni " +
                    "la app en uso."
            )
            val watcherLogNow =
                AppWatcher275.decodeLog(prefs.appWatcherLog)
            val restrictedNow = watcherLogNow.filter {
                it.state == AppWatcher275.EntryState.RESTRINGIDA
            }
            InfoRow(
                "Última revisión",
                if (prefs.appWatcherLastCheckAt > 0L) {
                    Calc.fmtDateTime(prefs.appWatcherLastCheckAt)
                } else {
                    "Todavía ninguna"
                }
            )
            InfoRow(
                "Próxima revisión",
                when {
                    !prefs.appWatcherOn -> "Al activarlo"
                    prefs.appWatcherLastCheckAt <= 0L -> "En breve"
                    else -> Calc.fmtDateTime(
                        prefs.appWatcherLastCheckAt + 30L * 60_000L
                    )
                }
            )
            InfoRow(
                "Restringidas ahora",
                if (restrictedNow.isEmpty()) {
                    "Ninguna"
                } else {
                    restrictedNow.size.toString() + ": " +
                        restrictedNow.joinToString(", ") { it.label }
                }
            )
            Spacer(Modifier.height(8.dp))
            PrimaryButton("Revisar ahora") { vm.checkAppWatcherNow() }
            ToggleRow(
                title = "Desactivar apps gastonas automáticamente",
                detail = "Restringe su segundo plano (reposo " +
                    "profundo). Sus notificaciones pueden tardar " +
                    "hasta que las abras.",
                checked = prefs.appWatcherOn,
                onChange = { on ->
                    vm.setAppWatcher(
                        on, prefs.appWatcherBgMinutes,
                        prefs.appWatcherScreenMinutes,
                        prefs.appWatcherCalmHours
                    )
                }
            )
            SliderRow(
                title = "Umbral en segundo plano",
                detail = "Tiempo en fondo en 24 h para actuar.",
                value = prefs.appWatcherBgMinutes.toFloat(),
                range = 15f..480f,
                valueLabel = Calc.fmtDuration(prefs.appWatcherBgMinutes.toLong()),
                onChange = {
                    vm.setAppWatcher(
                        prefs.appWatcherOn, it.toInt(),
                        prefs.appWatcherScreenMinutes,
                        prefs.appWatcherCalmHours
                    )
                }
            )
            SliderRow(
                title = "Umbral en pantalla",
                detail = "Tiempo en pantalla en 24 h (y algo en " +
                    "fondo) para actuar.",
                value = prefs.appWatcherScreenMinutes.toFloat(),
                range = 30f..720f,
                valueLabel = Calc.fmtDuration(
                    prefs.appWatcherScreenMinutes.toLong()
                ),
                onChange = {
                    vm.setAppWatcher(
                        prefs.appWatcherOn, prefs.appWatcherBgMinutes,
                        it.toInt(), prefs.appWatcherCalmHours
                    )
                }
            )
            SliderRow(
                title = "Tiempo de calma para reactivar",
                detail = "Si la app restringida ya no consume, se " +
                    "reactiva sola tras este tiempo. Si la abres, se " +
                    "reactiva al momento. Nunca queda dormida para " +
                    "siempre.",
                value = prefs.appWatcherCalmHours.toFloat(),
                range = 1f..72f,
                valueLabel = "${prefs.appWatcherCalmHours} h",
                onChange = {
                    vm.setAppWatcher(
                        prefs.appWatcherOn, prefs.appWatcherBgMinutes,
                        prefs.appWatcherScreenMinutes, it.toInt()
                    )
                }
            )
            state.appWatcherMessage?.let {
                Spacer(Modifier.height(8.dp)); NoteText(it)
            }
            val watcherLog = AppWatcher275.decodeLog(prefs.appWatcherLog)
            val whitelist = AppWatcher275.decodeWhitelist(
                prefs.appWatcherWhitelist
            )
            if (watcherLog.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                NoteText(
                    "Registro vacío: todavía no se ha restringido " +
                        "ni avisado ninguna app."
                )
            } else {
                DividerLine()
                Text(
                    "Apps restringidas y registro",
                    color = p.text, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                watcherLog.sortedByDescending {
                    it.state == AppWatcher275.EntryState.RESTRINGIDA
                }.take(10).forEach { entry ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        entry.label + " · " + when (entry.state) {
                            AppWatcher275.EntryState.RESTRINGIDA ->
                                "restringida"
                            AppWatcher275.EntryState.AVISADA -> "avisada"
                            AppWatcher275.EntryState.REACTIVADA ->
                                "reactivada"
                            AppWatcher275.EntryState.FALLO ->
                                "sin restringir (falló)"
                        },
                        color = p.text, fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    NoteText(
                        "${Calc.fmtDuration(entry.bgMinutes)} en fondo · " +
                            "${Calc.fmtDuration(entry.fgMinutes)} en " +
                            "pantalla en 24 h (estimación). " +
                            entry.detail
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (entry.state ==
                            AppWatcher275.EntryState.RESTRINGIDA
                        ) {
                            SecondaryButton("Reactivar") {
                                vm.reactivateWatchedApp(entry.packageName)
                            }
                        }
                        SecondaryButton(
                            if (entry.packageName in whitelist) {
                                "Quitar de lista blanca"
                            } else {
                                "Permitir siempre"
                            }
                        ) {
                            vm.setWatchedAppWhitelisted(
                                entry.packageName,
                                entry.packageName !in whitelist
                            )
                        }
                    }
                }
            }
            if (whitelist.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                NoteText(
                    "Lista blanca (nunca se tocan): " +
                        whitelist.joinToString(", ")
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        VerMasSection(
            "Ver más de Drenaje",
            "Explicación honesta, medir en reposo, antes/después, guía paso a paso y consumo nocturno. Nada se quitó."
        ) {


        // 1. Explicación honesta del problema.
        BCard {
            NoteText(
                "El drenaje en reposo de tu teléfono es lo que gasta con la pantalla " +
                    "apagada, incluso sin usarlo. Cuando es alto, el teléfono no entra " +
                    "bien en suspensión profunda y se queda «despierto» por dentro."
            )
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Seamos claros: ninguna app puede arreglar un bug del firmware de tu " +
                    "teléfono, y Baterion tampoco. Lo que sí hace es medir tu drenaje " +
                    "real en %/h, guiarte paso a paso a los ajustes que suelen ayudar y " +
                    "comparar el antes y el después para que sepas si algo funcionó."
            )
        }

        Spacer(Modifier.height(14.dp))

        // 2. Estado actual.
        SectionTitle("Tu drenaje ahora")
        BCard {
            if (drainOff != null) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = Calc.fmt1(drainOff),
                        color = verdictColor(verdict),
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = " %/h",
                        color = p.textSecondary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                Text(
                    text = verdict.label,
                    color = verdictColor(verdict),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                NoteText("Con la pantalla apagada, desde la última desconexión.")
                DividerLine()
                val deepSleep = session?.deepSleepPercent
                if (deepSleep != null) {
                    InfoRow(
                        label = "Suspensión profunda estimada",
                        value = "$deepSleep%",
                        valueColor = if (deepSleep < 85) p.warning else p.ok
                    )
                    NoteText(
                        "Es una estimación a partir del drenaje en reposo, no una " +
                            "lectura directa de Android. Lo normal es 85% o más; por " +
                            "debajo, algo mantiene el teléfono despierto."
                    )
                } else {
                    InfoRow(label = "Suspensión profunda estimada", value = "Sin datos")
                    NoteText("Todavía no hay suficiente tiempo con la pantalla apagada para estimarla.")
                }
            } else {
                Text(
                    text = "Sin medición todavía",
                    color = p.text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                NoteText(
                    "Baterion necesita un rato con la pantalla apagada y sin cargar " +
                        "para calcular tu drenaje en reposo. Déjalo quieto un tiempo o " +
                        "haz la prueba manual de abajo; no te mostramos ningún número " +
                        "inventado mientras tanto."
                )
            }
            DividerLine()
            InfoRow(label = "Reposo normal", value = "0,3–0,5 %/h")
            InfoRow(
                label = "Se considera problema",
                value = "1,5 %/h o más",
                valueColor = p.danger
            )
            NoteText(
                "Ejemplo: a 2,0 %/h pierdes unos 16 puntos en una noche de 8 horas " +
                    "sin tocar el teléfono."
            )
        }

        Spacer(Modifier.height(14.dp))

        // 3. Prueba manual.
        SectionTitle("Medir drenaje en reposo")
        BCard {
            NoteText(
                "Prueba manual: deja el teléfono quieto, con la pantalla apagada y sin " +
                    "cargar, durante 30 a 60 minutos. No lo uses en ese rato. Al " +
                    "terminar, Baterion calcula el gasto en %/h de ese periodo."
            )
            Spacer(Modifier.height(12.dp))
            val test = state.drainTest
            if (test.running) {
                InfoRow(label = "Prueba en curso desde", value = Calc.fmtTime(test.startTime))
                InfoRow(label = "Nivel al iniciar", value = "${test.startLevel}%")
                InfoRow(label = "Nivel ahora", value = "${state.battery.level}%")
                Spacer(Modifier.height(8.dp))
                NoteText(
                    "Apaga la pantalla y deja el teléfono quieto. Vuelve en 30–60 " +
                        "minutos y pulsa Terminar."
                )
                Spacer(Modifier.height(12.dp))
                PrimaryButton(text = "Terminar prueba") { vm.finishDrainTest() }
            } else {
                PrimaryButton(text = "Iniciar prueba") { vm.startDrainTest() }
            }
            val result = test.resultPerHour
            if (!test.running && result != null) {
                DividerLine()
                val resultVerdict = Calc.drainVerdict(result)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = Calc.fmt1(result),
                        color = verdictColor(resultVerdict),
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = " %/h",
                        color = p.textSecondary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }
                Text(
                    text = resultVerdict.label,
                    color = verdictColor(resultVerdict),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                InfoRow(
                    label = "Duración de la prueba",
                    value = Calc.fmtDuration(test.resultMinutes)
                )
                NoteText(
                    "Cuanto más larga la prueba, más fiable el resultado: el nivel de " +
                        "batería se mueve de punto en punto."
                )
            } else if (!test.running && test.resultMinutes > 0L) {
                DividerLine()
                NoteText(
                    "La última prueba duró ${Calc.fmtDuration(test.resultMinutes)}, " +
                        "demasiado poco para calcular un %/h fiable. Repítela dejando " +
                        "el teléfono quieto al menos 30 minutos."
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // 4. Antes / después.
        SectionTitle("Antes y después")
        BCard {
            NoteText(
                "Guarda tu drenaje antes de aplicar los pasos de abajo y otra vez " +
                    "después, para comprobar con números si mejoró."
            )
            Spacer(Modifier.height(8.dp))
            InfoRow(
                label = "Antes",
                value = prefs.drainBeforePerHour?.let { "${Calc.fmt1(it)} %/h" }
                    ?: "Sin guardar"
            )
            InfoRow(
                label = "Después",
                value = prefs.drainAfterPerHour?.let { "${Calc.fmt1(it)} %/h" }
                    ?: "Sin guardar"
            )
            val before = prefs.drainBeforePerHour
            val after = prefs.drainAfterPerHour
            if (before != null && after != null) {
                val diff = before - after
                DividerLine()
                when {
                    diff > 0.05 -> {
                        val pct = if (before > 0) diff / before * 100.0 else 0.0
                        Text(
                            text = "Mejoró ${Calc.fmt1(diff)} %/h (${Calc.fmt1(pct)}% menos)",
                            color = p.ok,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    diff < -0.05 -> Text(
                        text = "Empeoró ${Calc.fmt1(-diff)} %/h. Revisa qué cambió o " +
                            "repite la medición: una sola noche puede engañar.",
                        color = p.danger,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    else -> Text(
                        text = "Sin cambio apreciable entre el antes y el después.",
                        color = p.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            val canSave = state.drainTest.resultPerHour != null || drainOff != null
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(text = "Guardar como antes", enabled = canSave) {
                    vm.saveDrainBefore()
                }
                SecondaryButton(text = "Guardar como después", enabled = canSave) {
                    vm.saveDrainAfter()
                }
            }
            if (!canSave) {
                Spacer(Modifier.height(8.dp))
                NoteText("Primero mide tu drenaje (prueba manual o un rato en reposo) para poder guardarlo.")
            }
            Spacer(Modifier.height(12.dp))
            PrimaryButton(text = "Compartir reporte como imagen") { vm.shareReport() }
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Imagen con tu drenaje, salud real y veredicto, lista para " +
                    "compartir por donde elijas."
            )
        }

        Spacer(Modifier.height(14.dp))

        // 5. Checklist guiado Samsung.
        SectionTitle("Guía para corregirlo")
        BCard {
            InfoRow(
                label = "Progreso",
                value = "$doneCount de ${steps.size} pasos"
            )
            ProgressBar(fraction = doneCount.toFloat() / steps.size.toFloat())
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Cada botón abre el ajuste exacto de tu teléfono; el cambio lo haces " +
                    "tú. Los nombres de los menús pueden variar un poco según la " +
                    "versión de One UI y el idioma. Marca cada paso cuando lo termines."
            )
        }
        Spacer(Modifier.height(12.dp))
        steps.forEachIndexed { index, step ->
            val done = step.id in prefs.checklistDone
            BCard {
                Text(
                    text = "${index + 1}. ${step.title}",
                    color = p.text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                NoteText(step.detail)
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SecondaryButton(text = "Abrir ajuste") {
                        when (step.id) {
                            "suspension" -> AppActions.openBackgroundLimits(context)
                            "aod" -> AppActions.openAlwaysOnDisplay(context)
                            "escaneo" -> AppActions.openLocationSettings(context)
                            "fondo" -> AppActions.openBatterySettings(context)
                            "cache" -> AppActions.openOneUiHomeInfo(context)
                            "reinicio" -> AppActions.openAutoRestart(context)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = done,
                            onCheckedChange = { vm.toggleChecklist(step.id) },
                            colors = CheckboxDefaults.colors(
                                checkedColor = p.primary,
                                uncheckedColor = p.textSecondary,
                                checkmarkColor = p.onPrimary
                            )
                        )
                        Text(
                            text = if (done) "Hecho" else "Marcar hecho",
                            color = if (done) p.ok else p.textSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        Spacer(Modifier.height(4.dp))

        // 6. Consumo nocturno.
        SectionTitle("Consumo nocturno")
        BCard {
            NoteText(
                "Baterion detecta solo las noches en que dejas el teléfono con la " +
                    "pantalla apagada 3 horas o más sin cargar, y te deja el resumen " +
                    "por la mañana: cuánto bajó y a qué ritmo. Es la mejor forma de " +
                    "ver si el drenaje en reposo mejora noche a noche."
            )
            if (!prefs.nightDetectOn) {
                Spacer(Modifier.height(8.dp))
                NoteText(
                    "La detección nocturna está desactivada en los ajustes de " +
                        "Baterion, así que no se registrarán noches nuevas."
                )
            }
            if (state.nightReports.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                NoteText(
                    "Todavía no hay noches registradas. Deja el teléfono sin cargar " +
                        "esta noche y mañana verás aquí el primer resumen."
                )
            } else {
                Spacer(Modifier.height(12.dp))
                Text(
                    "Historial de drenaje por noche (%/h)",
                    color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                WeekBars(
                    state.nightReports.take(14).reversed().map { report ->
                        Calc.fmtDay(report.start).takeLast(2) to report.perHour.toFloat()
                    }
                )
                NoteText(
                    "Cada barra es una noche registrada: si tus ajustes " +
                        "funcionan, las barras bajan noche a noche. Lo " +
                        "normal en reposo es 0,3–0,5 %/h."
                )
                state.nightReports.firstOrNull()?.let { last ->
                    DividerLine()
                    Text(
                        "¿Por qué bajó tanto anoche?",
                        color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    val suspect = state.nightSuspect
                    if (suspect != null) {
                        InfoRow(
                            "Sospechosa: ${suspect.label}",
                            "${Calc.fmtDuration(suspect.bgMinutes)} en segundo plano"
                        )
                        NoteText(
                            "Es la app con más tiempo en segundo plano desde " +
                                "que empezó la noche (${last.fromLevel}% → " +
                                "${last.toLevel}%, ${Calc.fmt1(last.perHour)} %/h). " +
                                "Estimación basada en tiempo de uso, no " +
                                "consumo exacto: Android no expone el gasto " +
                                "real por app."
                        )
                    } else {
                        NoteText(
                            "Sin Acceso de uso no se puede señalar una app " +
                                "sospechosa de anoche (${last.fromLevel}% → " +
                                "${last.toLevel}%, ${Calc.fmt1(last.perHour)} %/h)."
                        )
                    }
                }
                state.nightReports.forEach { report ->
                    DividerLine()
                    val nightVerdict = Calc.drainVerdict(report.perHour)
                    InfoRow(
                        label = Calc.fmtDateTime(report.start),
                        value = "${report.fromLevel}% → ${report.toLevel}%"
                    )
                    InfoRow(
                        label = "Duración",
                        value = Calc.fmtDuration((report.end - report.start) / 60000L)
                    )
                    InfoRow(
                        label = "Drenaje en reposo",
                        value = "${Calc.fmt1(report.perHour)} %/h",
                        valueColor = verdictColor(nightVerdict)
                    )
                    Text(
                        text = nightVerdict.label,
                        color = verdictColor(nightVerdict),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Drenaje240(state, vm)
        }
        } else if (drenTab271 == "Apps") {
        // ===== Vista previa: apps que más gastaron =====
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Text("Apps que más gastaron", color = p.text, fontSize = 15.sp,
                fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            NoteText("Desde la última carga, estimación por tiempo de uso. Toca una app en Uso para limitarla.")
            when {
                !state.usageAccess -> {
                    Spacer(Modifier.height(10.dp))
                    MeaningText("Falta el Acceso de uso: sin ese permiso Android no deja ver qué apps gastan, y no se inventa la lista.")
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton("Dar Acceso de uso") { AppActions.openUsageAccess(context) }
                }
                state.apps.isEmpty() -> {
                    Spacer(Modifier.height(10.dp))
                    MeaningText("Todavía no hay uso registrado en esta sesión. Usa el teléfono un rato y vuelve.")
                }
                else -> state.apps.take(8).forEach { app ->
                    DividerLine()
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(40.dp)
                                .background(p.primarySoft, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                app.label.trim().firstOrNull()?.uppercase() ?: "?",
                                color = p.primary, fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.label, color = p.text, fontSize = 15.sp,
                                fontWeight = FontWeight.Bold)
                            Text(
                                "Pantalla ${Calc.fmtDuration(app.fgMinutes)}" +
                                    if (app.bgMinutes > 0) " · Fondo ${Calc.fmtDuration(app.bgMinutes)}" else "",
                                color = p.textSecondary, fontSize = 12.5.sp
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${Calc.fmt1(app.estPercent)}%", color = p.primary,
                                fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                            Text("${Calc.fmtInt(app.estMah)} mAh est.",
                                color = p.textSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Text("Aviso automático", color = p.textSecondary, fontSize = 13.sp,
                fontWeight = FontWeight.Bold)
            ToggleRow(
                title = "Avísame si el drenaje es anormal",
                detail = "Si con la pantalla apagada supera 1,5 %/h sostenido, " +
                    "te avisa con la app sospechosa (estimación).",
                checked = prefs.abnormalDrainAlertOn,
                onChange = { vm.setAbnormalDrainAlert(it) }
            )
        }
        Spacer(Modifier.height(12.dp))

        } else {
        // ===== Vista previa: sueño profundo =====
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text("Estado ahora", color = p.textSecondary, fontSize = 13.sp,
                    fontWeight = FontWeight.Bold)
                StatusPill(
                    session?.deepSleepPercent?.let {
                        if (it >= 85) "Duerme profundo" else "Sueño ligero"
                    } ?: "Sin medición",
                    session?.deepSleepPercent?.let { it >= 85 }
                )
            }
            Spacer(Modifier.height(8.dp))
            MeaningText(
                "El sueño profundo (en Android se llama Doze) es cuando el " +
                    "teléfono casi se apaga por dentro para no gastar. " +
                    "Baterion puede forzarlo en cuanto apagas la pantalla, " +
                    "vía Shizuku y sin root."
            )
            session?.deepSleepPercent?.let {
                Spacer(Modifier.height(10.dp))
                SegmentBar(listOf(it.toFloat() to p.ok, (100 - it).toFloat() to p.primary))
                Spacer(Modifier.height(6.dp))
                NoteText("Durmió profundo el $it% del reposo (estimado). Lo normal es 85% o más.")
            }
        }
        Spacer(Modifier.height(12.dp))
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            ToggleRow(
                title = "Forzar sueño profundo al apagar la pantalla",
                detail = "Ahorra más de noche. Algunas notificaciones pueden " +
                    "tardar unos minutos. Necesita Shizuku activo y autorizado.",
                checked = prefs.quickDozeOn,
                onChange = { on -> vm.editMods { it.copy(quickDozeOn = on) } }
            )
            DividerLine()
            ToggleRow(
                title = "También mientras carga",
                detail = "Duerme profundo aunque esté enchufado.",
                checked = !prefs.dozeIgnoreCharging,
                onChange = { on -> vm.editMods { it.copy(dozeIgnoreCharging = !on) } }
            )
            DividerLine()
            Text("Ventanas de mantenimiento", color = p.text, fontSize = 15.sp,
                fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            NoteText("Cada cuánto puede despertar un momento a sincronizar.")
            Spacer(Modifier.height(10.dp))
            com.baterion.app.ui.components.FilterChips(
                options = listOf("Cada intervalo", "Sin mantenimiento"),
                selected = if (prefs.dozeMaintenanceMode == "SIN_MANTENIMIENTO")
                    "Sin mantenimiento" else "Cada intervalo",
                onSelect = { choice ->
                    vm.editMods {
                        it.copy(dozeMaintenanceMode =
                            if (choice == "Sin mantenimiento") "SIN_MANTENIMIENTO" else "INTERVALO")
                    }
                }
            )
            Spacer(Modifier.height(14.dp))
            PrimaryButton("Dormir profundo ahora") {
                vm.modsAction {
                    com.baterion.app.data.DozeControl.forceIdleNow(
                        it, com.baterion.app.data.Mods250.dozeConfig(prefs)
                    ).message
                }
            }
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Si Shizuku no está activo o no autorizaste a Baterion, el " +
                    "sistema puede rechazarlo y Baterion lo dirá, sin fingir. " +
                    "Todo el detalle sigue en Ajustes → Mods."
            )
        }
        Spacer(Modifier.height(12.dp))
        }
    }
}
