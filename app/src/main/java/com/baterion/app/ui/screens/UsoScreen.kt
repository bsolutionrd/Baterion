package com.baterion.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baterion.app.data.AppActions
import com.baterion.app.domain.Calc
import com.baterion.app.domain.TipCategory
import com.baterion.app.domain.Tips
import com.baterion.app.ui.components.BCard
import com.baterion.app.ui.components.DividerLine
import com.baterion.app.ui.components.FilterChips
import com.baterion.app.ui.components.InfoRow
import com.baterion.app.ui.components.NoteText
import com.baterion.app.ui.components.ProgressBar
import com.baterion.app.ui.components.PrimaryButton
import com.baterion.app.ui.components.ScreenTitle
import com.baterion.app.ui.components.SecondaryButton
import com.baterion.app.ui.components.SectionTitle
import com.baterion.app.ui.components.SimpleLineChart
import com.baterion.app.ui.theme.LocalPalette
import com.baterion.app.viewmodel.MainViewModel
import com.baterion.app.viewmodel.UiState
import kotlin.math.roundToInt

@Composable
fun UsoScreen(state: UiState, vm: MainViewModel) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val prefs = state.prefs
    val capacity = prefs.capacityMah
    val session = state.session

    var appFilter by remember { mutableStateOf("Hoy") }

    // Al entrar en «Sin uso» por primera vez, carga la lista con el rango actual.
    LaunchedEffect(appFilter) {
        if (appFilter == "Sin uso" && state.unusedApps.isEmpty()) {
            vm.loadUnused(state.unusedDays)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 112.dp)
    ) {
        ScreenTitle(
            title = "Uso",
            subtitle = "Tiempo de pantalla y consumo desde la última vez que desconectaste el cargador."
        )

        // 2. Permiso de acceso de uso.
        if (!state.usageAccess) {
            BCard {
                Text(
                    text = "Falta el Acceso de uso",
                    color = p.text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                NoteText(
                    "Para saber cuánto tiempo usa cada app la pantalla, Android exige " +
                        "que actives «Acceso de uso» para Baterion. Sin ese permiso no " +
                        "podemos estimar qué apps gastan tu batería, y preferimos no " +
                        "mostrarte números inventados. Baterion solo lee tiempos de " +
                        "uso; no ve el contenido de tus apps."
                )
                Spacer(Modifier.height(12.dp))
                PrimaryButton(text = "Dar Acceso de uso") {
                    AppActions.openUsageAccess(context)
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        // 3. Sesión actual desde la desconexión.
        SectionTitle("Desde que se desconectó")
        if (session != null) {
            BCard {
                Text(
                    text = Calc.fmtDuration(session.screenOnMin),
                    color = p.text,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold
                )
                NoteText("de pantalla encendida")
                Spacer(Modifier.height(8.dp))
                InfoRow(
                    label = "Desconectado a las",
                    value = "${Calc.fmtTime(session.unplugTime)} · ${session.unplugLevel}%"
                )
                InfoRow(label = "Nivel ahora", value = "${state.battery.level}%")
                Spacer(Modifier.height(8.dp))
                if (state.levelSeries.size >= 2) {
                    SimpleLineChart(
                        values = state.levelSeries.map { it.level.toFloat() }
                    )
                    NoteText("Descarga de hoy, en porcentaje.")
                    Spacer(Modifier.height(8.dp))
                } else {
                    NoteText("La gráfica de descarga aparecerá cuando haya suficientes lecturas de hoy.")
                    Spacer(Modifier.height(8.dp))
                }
                InfoRow(
                    label = "Pantalla apagada",
                    value = Calc.fmtDuration(session.screenOffMin)
                )
                InfoRow(
                    label = "Tiempo total con batería",
                    value = Calc.fmtDuration(session.totalMin)
                )
                val deepSleep = session.deepSleepPercent
                if (deepSleep != null) {
                    InfoRow(
                        label = "Suspensión profunda estimada",
                        value = "$deepSleep%",
                        valueColor = if (deepSleep < 85) p.warning else p.ok
                    )
                    if (deepSleep < 85) {
                        NoteText(
                            "Por debajo del 85% normal: algo mantiene el teléfono " +
                                "despierto con la pantalla apagada. Revisa la pestaña " +
                                "de Drenaje. Es una estimación, no una lectura directa."
                        )
                    }
                } else {
                    InfoRow(label = "Suspensión profunda estimada", value = "Sin datos")
                }
                DividerLine()
                val drainOn = session.drainOnPerHour
                if (drainOn != null) {
                    InfoRow(
                        label = "Consumo con pantalla encendida",
                        value = "${Calc.fmt1(drainOn)} %/h"
                    )
                    InfoRow(
                        label = "En corriente (estimado)",
                        value = "${Calc.fmtInt((drainOn * capacity / 100.0).roundToInt())} mAh/h"
                    )
                } else {
                    InfoRow(label = "Consumo con pantalla encendida", value = "Sin datos")
                    NoteText("Hace falta algo más de uso para calcularlo.")
                }
                val drainOff = session.drainOffPerHour
                if (drainOff != null) {
                    InfoRow(
                        label = "Consumo con pantalla apagada",
                        value = "${Calc.fmt1(drainOff)} %/h"
                    )
                    InfoRow(
                        label = "En corriente (estimado)",
                        value = "${Calc.fmtInt((drainOff * capacity / 100.0).roundToInt())} mAh/h"
                    )
                } else {
                    InfoRow(label = "Consumo con pantalla apagada", value = "Sin datos")
                }
                DividerLine()
                InfoRow(
                    label = "Batería usada",
                    value = "${session.usedPercent}% · " +
                        "${Calc.fmtInt((session.usedPercent * capacity / 100.0).roundToInt())} mAh"
                )
                val perFull = session.screenPerFullChargeMin
                if (perFull != null) {
                    InfoRow(
                        label = "Pantalla por carga completa (estimado)",
                        value = Calc.fmtDuration(perFull)
                    )
                } else {
                    InfoRow(
                        label = "Pantalla por carga completa (estimado)",
                        value = "Sin datos"
                    )
                    NoteText("Se calcula cuando hayas usado más de un 5% desde la desconexión.")
                }
            }
        } else {
            BCard {
                NoteText(
                    if (state.battery.charging) {
                        "El teléfono está cargando. Cuando lo desconectes, aquí verás " +
                            "el tiempo de pantalla, la gráfica de descarga y el consumo " +
                            "por hora de esa sesión."
                    } else {
                        "Todavía no hay una sesión registrada desde una desconexión. " +
                            "Carga el teléfono, desconéctalo y usa el monitor para que " +
                            "Baterion empiece a contar."
                    }
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // 4. Tiempo de pantalla desde el 100%.
        SectionTitle("Tiempo de pantalla desde el 100%")
        BCard {
            val perFullValues = state.useHistory.mapNotNull { it.screenPerFullChargeMin }
            if (perFullValues.isNotEmpty()) {
                val average = perFullValues.average().roundToInt().toLong()
                Text(
                    text = Calc.fmtDuration(average),
                    color = p.text,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold
                )
                NoteText(
                    "de pantalla por carga completa, en promedio de " +
                        "${perFullValues.size} sesiones registradas."
                )
            } else {
                NoteText(
                    "Todavía no hay sesiones completas para promediar. Usa el " +
                        "teléfono desde una carga alta y Baterion irá registrando " +
                        "cada sesión."
                )
            }
            if (state.useHistory.isNotEmpty()) {
                state.useHistory.forEach { use ->
                    DividerLine()
                    InfoRow(
                        label = Calc.fmtDateTime(use.start),
                        value = "${use.fromLevel}% → ${use.toLevel}%"
                    )
                    InfoRow(
                        label = "Pantalla encendida",
                        value = Calc.fmtDuration(use.screenOnMin)
                    )
                    InfoRow(
                        label = "Tiempo con batería",
                        value = Calc.fmtDuration(((use.end - use.start) / 60000L).coerceAtLeast(0))
                    )
                    InfoRow(
                        label = "Por carga completa",
                        value = use.screenPerFullChargeMin?.let { Calc.fmtDuration(it) }
                            ?: "Sin datos"
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Cómo se cuenta: en cada sesión se mide el tiempo real de pantalla " +
                    "encendida y el porcentaje usado; luego se extrapola a una carga " +
                    "completa (del 100% al 0%). Es una estimación: tu uso real varía " +
                    "de un día a otro."
            )
        }

        Spacer(Modifier.height(14.dp))

        // 5. Historial de uso de batería.
        SectionTitle("Historial de uso por sesión")
        BCard {
            if (state.useHistory.isEmpty()) {
                NoteText(
                    "Sin sesiones registradas todavía. Cada vez que desconectes el " +
                        "teléfono y lo uses, la sesión quedará guardada aquí."
                )
            } else {
                state.useHistory.forEachIndexed { index, use ->
                    if (index > 0) DividerLine()
                    InfoRow(
                        label = "${Calc.fmtDateTime(use.start)} → ${Calc.fmtDateTime(use.end)}",
                        value = "${use.fromLevel}% → ${use.toLevel}%"
                    )
                    InfoRow(
                        label = "Pantalla encendida",
                        value = Calc.fmtDuration(use.screenOnMin)
                    )
                    InfoRow(
                        label = "Consumo medio",
                        value = "${Calc.fmt1(use.perHour)} %/h"
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // 6. Qué gastó tu batería (estimado) / apps sin uso.
        SectionTitle("Qué gastó tu batería")
        FilterChips(
            options = listOf("Hoy", "Sin uso"),
            selected = appFilter,
            onSelect = { appFilter = it }
        )
        Spacer(Modifier.height(12.dp))
        BCard {
            Text(
                text = "Estimación basada en tiempo de uso",
                color = p.primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            NoteText(
                "Android no expone el consumo exacto por app a aplicaciones normales. " +
                    "Baterion reparte el porcentaje usado según el tiempo de pantalla " +
                    "de cada app (y algo del tiempo en segundo plano). Sirve para " +
                    "detectar culpables, no es una lectura exacta."
            )

            if (appFilter == "Hoy") {
                if (!state.usageAccess) {
                    Spacer(Modifier.height(8.dp))
                    NoteText("Activa el Acceso de uso (arriba) para ver esta lista.")
                } else if (state.apps.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    NoteText("Todavía no hay tiempos de uso registrados para hoy.")
                } else {
                    state.apps.forEach { app ->
                        DividerLine()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(p.primarySoft),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = app.label.trim().firstOrNull()
                                        ?.uppercase() ?: "?",
                                    color = p.primary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.label,
                                    color = p.text,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Pantalla: ${Calc.fmtDuration(app.fgMinutes)}" +
                                        if (app.bgMinutes > 0) {
                                            " · Fondo: ${Calc.fmtDuration(app.bgMinutes)}"
                                        } else {
                                            ""
                                        },
                                    color = p.textSecondary,
                                    fontSize = 13.sp
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${Calc.fmt1(app.estPercent)}%",
                                    color = p.text,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${Calc.fmtInt(app.estMah)} mAh est.",
                                    color = p.textSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SecondaryButton(text = "Suspender") {
                                AppActions.suspendApp(context, app.packageName)
                            }
                            if (!app.systemApp) {
                                SecondaryButton(text = "Desinstalar") {
                                    AppActions.uninstallApp(
                                        context, app.packageName, app.systemApp
                                    )
                                }
                            }
                        }
                        NoteText(
                            if (app.systemApp) {
                                "App del sistema: no se puede desinstalar, pero puedes " +
                                    "limitarla desde su información."
                            } else {
                                "«Suspender» abre la información de la app, donde Samsung " +
                                    "deja limitarla o ponerla en suspensión. Ninguna app " +
                                    "puede hacerlo por ti de un toque."
                            }
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Sin uso desde hace",
                    color = p.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                FilterChips(
                    options = listOf("7 días", "14 días", "30 días"),
                    selected = "${state.unusedDays} días",
                    onSelect = { option ->
                        val days = option.substringBefore(" ").toIntOrNull() ?: 7
                        vm.loadUnused(days)
                    }
                )
                Spacer(Modifier.height(8.dp))
                NoteText(
                    "Apps que no abres desde hace ese tiempo. Si no las necesitas, " +
                        "desinstalarlas reduce lo que puede despertarse en segundo plano."
                )
                if (state.unusedApps.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    NoteText(
                        "No aparecen apps sin uso en este rango, o la lista aún se " +
                            "está cargando. Prueba con un rango mayor."
                    )
                } else {
                    state.unusedApps.forEach { app ->
                        DividerLine()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(p.surfaceAlt),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = app.label.trim().firstOrNull()
                                        ?.uppercase() ?: "?",
                                    color = p.textSecondary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.label,
                                    color = p.text,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (app.lastUsed > 0L) {
                                        "Último uso: ${Calc.fmtDateTime(app.lastUsed)}"
                                    } else {
                                        "Sin uso registrado"
                                    },
                                    color = p.textSecondary,
                                    fontSize = 13.sp
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (!app.systemApp) {
                            SecondaryButton(text = "Desinstalar") {
                                AppActions.uninstallApp(
                                    context, app.packageName, app.systemApp
                                )
                            }
                        } else {
                            NoteText("App del sistema: no se puede desinstalar.")
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // 7. Wakelocks / motivos de activación: solo modo avanzado, sin inventar.
        if (prefs.advancedOn) {
            SectionTitle("Mantuvo el teléfono despierto")
            BCard {
                NoteText(
                    "Esta sección muestra qué apps y servicios impiden que el teléfono " +
                        "duerma (wakelocks). Android no da ese dato a apps normales: " +
                        "hace falta el modo avanzado con una conexión Shizuku / " +
                        "Wireless Debugging activa."
                )
                Spacer(Modifier.height(8.dp))
                if (state.shizukuInstalled) {
                    InfoRow(label = "Shizuku en el teléfono", value = "Detectado")
                    NoteText(
                        "Shizuku está instalado, pero hasta que la conexión avanzada " +
                            "esté activa y entregue datos reales, aquí no se muestra " +
                            "nada: preferimos una sección vacía a una lista inventada."
                    )
                } else {
                    InfoRow(label = "Shizuku en el teléfono", value = "No detectado")
                    NoteText(
                        "Instala Shizuku y activa la conexión por Wireless Debugging " +
                            "para ver datos reales de wakelocks. Sin eso, no hay nada " +
                            "honesto que mostrar aquí."
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            SectionTitle("Motivos de activación del sistema")
            BCard {
                NoteText(
                    "Los motivos por los que el sistema despierta el teléfono " +
                        "(alarmas, trabajos programados, sensores) también requieren " +
                        "la conexión avanzada activa. Sin datos reales del sistema, " +
                        "esta sección se queda vacía a propósito."
                )
            }
        } else {
            SectionTitle("Mantuvo el teléfono despierto")
            BCard {
                NoteText(
                    "Qué apps mantienen despierto el teléfono (wakelocks) y los " +
                        "motivos de activación del sistema no son datos que Android " +
                        "entregue a apps normales. Por eso aquí no ves una lista: " +
                        "cualquier nombre sería inventado."
                )
                Spacer(Modifier.height(8.dp))
                NoteText(
                    "Si quieres verlos de verdad, activa el modo avanzado opcional " +
                        "de Baterion: usa Shizuku / Wireless Debugging, sin root. Es " +
                        "opcional y el resto de la app funciona sin él."
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // 8. Prueba de capacidad por descarga completa.
        SectionTitle("Prueba de capacidad por descarga completa")
        BCard {
            NoteText(
                "Carga el teléfono al 100%, desconéctalo y úsalo con normalidad hasta " +
                    "bajar a cerca del 10%. Durante ese recorrido Baterion suma la " +
                    "corriente que sale de la batería y estima su capacidad real en " +
                    "mAh. Mantén el monitor de Baterion activo todo el tiempo; si lo " +
                    "apagas, la suma se corta y la prueba no vale."
            )
            Spacer(Modifier.height(8.dp))
            InfoRow(label = "Nivel actual", value = "${state.battery.level}%")
            InfoRow(label = "Estado", value = state.battery.status)
            InfoRow(
                label = "Monitor de Baterion",
                value = if (prefs.monitorOn) "Activo" else "Apagado",
                valueColor = if (prefs.monitorOn) p.ok else p.warning
            )
            Spacer(Modifier.height(4.dp))
            NoteText(
                when {
                    !prefs.monitorOn ->
                        "Activa el monitor antes de empezar: sin él no hay suma de corriente."
                    state.battery.charging && state.battery.level >= 100 ->
                        "Estás al 100%: desconecta el cargador y empieza a usar el " +
                            "teléfono con normalidad."
                    state.battery.charging ->
                        "Estás cargando. Espera a llegar al 100% y desconecta para empezar."
                    state.battery.level <= 15 ->
                        "Estás cerca del 10%: si venías desde el 100% con el monitor " +
                            "activo, la estimación de capacidad se completa en este tramo."
                    else ->
                        "Para una prueba limpia, empieza desde el 100% recién " +
                            "desconectado. Si ya bajaste parte del recorrido sin contar " +
                            "desde arriba, el resultado será parcial."
                }
            )
        }

        Spacer(Modifier.height(14.dp))

        // 9. Prueba de autonomía.
        SectionTitle("Prueba de autonomía")
        BCard {
            NoteText(
                "Prueba controlada: brillo fijo al 50%, sin cargador, usando el " +
                    "teléfono 30 a 60 minutos seguidos. Así el consumo por hora es " +
                    "comparable entre días y tras cada actualización."
            )
            Spacer(Modifier.height(12.dp))
            if (!AppActions.canWriteSettings(context)) {
                NoteText(
                    "Para fijar el brillo al 50% durante la prueba, Baterion necesita " +
                        "el permiso de modificar ajustes del sistema. Sin ese permiso " +
                        "tendrías que ajustar el brillo a mano."
                )
                Spacer(Modifier.height(12.dp))
                SecondaryButton(text = "Permitir control del brillo") {
                    AppActions.openWriteSettings(context)
                }
                Spacer(Modifier.height(12.dp))
            }
            PrimaryButton(text = "Iniciar prueba de autonomía", enabled = false) { }
            Spacer(Modifier.height(8.dp))
            NoteText(
                "La prueba guiada todavía no está activa: llega con el monitor en " +
                    "segundo plano registrando la sesión completa. No fingimos que " +
                    "corre; mientras tanto, el consumo con pantalla encendida de " +
                    "arriba ya te da una medida real de tu uso diario."
            )
        }

        // Consejos para gastar menos, al final de Uso como en la vista previa.
        SectionTitle("Consejos para gastar menos")
        NoteText("50 ajustes y hábitos que alargan la batería de tu teléfono, sin quitarte lo que usas.")
        Spacer(Modifier.height(10.dp))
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

        Spacer(Modifier.height(96.dp))
    }
}
