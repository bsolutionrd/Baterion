package com.baterion.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baterion.app.data.AppActions
import com.baterion.app.domain.Calc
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
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 112.dp)
    ) {
        QuestionHeader("Drenaje", "¿Por qué baja sin usarlo?", "Cuánto pierdes por hora con la pantalla apagada y si eso es normal. Pruebas y guía están en «Ver más».")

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

        VerMasSection("Ver más de Drenaje", "Medir en reposo, antes/después, guía paso a paso y consumo nocturno.") {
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
        Spacer(Modifier.height(96.dp))
    }
}
