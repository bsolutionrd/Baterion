package com.baterion.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.baterion.app.data.Context240
import com.baterion.app.domain.Calc
import com.baterion.app.domain.Features240
import com.baterion.app.ui.components.BCard
import com.baterion.app.ui.components.DividerLine
import com.baterion.app.ui.components.InfoRow
import com.baterion.app.ui.components.NoteText
import com.baterion.app.ui.components.PrimaryButton
import com.baterion.app.ui.components.SecondaryButton
import com.baterion.app.ui.components.SectionTitle
import com.baterion.app.ui.components.SliderRow
import com.baterion.app.ui.components.ToggleRow
import com.baterion.app.ui.components.WeekBars
import com.baterion.app.ui.theme.LocalPalette
import com.baterion.app.viewmodel.MainViewModel
import com.baterion.app.viewmodel.UiState
import java.util.Calendar
import java.util.Locale

/** Tarjetas 2.4.0 en el diseño aprobado. Estimaciones etiquetadas;
 *  lo que Android no deja leer se declara, nunca se inventa. */

@Composable
private fun Card240(
    title: String, modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Spacer(Modifier.height(14.dp))
    BCard(modifier) {
        SectionTitle(title)
        content()
    }
}

private fun speak(context: android.content.Context, text: String) {
    var tts: TextToSpeech? = null
    tts = TextToSpeech(context) { status ->
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("es")
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "baterion240")
        }
    }
}

@Composable
fun Salud240(state: UiState, vm: MainViewModel) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val prefs = state.prefs
    val now = System.currentTimeMillis()

    // 8 ¿Me alcanza para el día?
    Card240("¿Me alcanza para el día?") {
        val cal = Calendar.getInstance()
        val hourNow = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0
        val hoursToNight = if (hourNow < 23) 23 - hourNow else 1.0
        val reach = Features240.reachesUntil(
            state.battery.level, state.typicalRatePerHour ?: state.prediction?.ratePerHour,
            hoursToNight
        )
        if (reach == null) {
            NoteText("Aún sin ritmo real suficiente: usa el teléfono unas horas y Baterion lo calculará con tu consumo, sin inventar.")
        } else {
            InfoRow("Veredicto hasta las 11:00 p. m.", reach.verdict.label, p.primary)
            InfoRow("Nivel proyectado", "${Calc.fmt1(reach.projectedLevel)}%")
            InfoRow("Ritmo usado", "${Calc.fmt1(reach.ratePerHour)} %/h (tu ritmo real)")
        }
    }

    // 27 Meta de salud + 26 caída rápida + 17 calibración
    Card240("Meta de salud") {
        val decline = state.cyclesOutlook?.let { null as Double? }
        val readings = state.readings
        val declinePerMonth = if (readings.size >= 2) {
            val newest = readings.first(); val oldest = readings.last()
            val months = (newest.time - oldest.time) / (30.4375 * 24 * 3600_000.0)
            if (months >= 0.5) ((oldest.percent - newest.percent) / months).coerceAtLeast(0.0)
            else null
        } else null
        @Suppress("UNUSED_EXPRESSION") decline
        val goalDate = if (prefs.healthGoalDate > now) prefs.healthGoalDate
            else now + 180L * 24 * 3600_000L
        val goal = state.health.realPercent?.let {
            Features240.healthGoal(it, prefs.healthGoalPct.toDouble(), now, goalDate, declinePerMonth)
        }
        SliderRow(
            "Quiero estar sobre", "Tu meta de salud real",
            prefs.healthGoalPct.toFloat(), 50f..100f, "${prefs.healthGoalPct}%"
        ) { vm.setHealthGoal(it.toInt(), goalDate) }
        if (goal == null) {
            NoteText("Sin ritmo de desgaste medido todavía no se proyecta: hacen falta lecturas firmes separadas en el tiempo.")
        } else {
            InfoRow(
                "En 6 meses irías en", "${Calc.fmt1(goal.projectedPercent)}%",
                if (goal.onTrack) p.primary else p.danger
            )
            NoteText(if (goal.onTrack) "Vas en camino a tu meta." else "Al ritmo actual no llegarías: el límite de carga ayuda.")
        }
        DividerLine()
        val drop = Features240.rapidHealthDrop(
            readings.map { Features240.HealthReading(it.time, it.percent) }
        )
        if (drop?.alert == true) {
            NoteText("⚠ Tu salud cayó ${Calc.fmt1(drop.maxDropPoints)} puntos en cerca de un mes. No es un diagnóstico: si notas hinchazón, calor raro o apagones, llévalo a revisión.")
        } else {
            NoteText("Sin caída rápida de salud en tus lecturas firmes.")
        }
        DividerLine()
        ToggleRow(
            "Recordatorio de calibración",
            "Una vez al mes: carga completa guiada para medir salud firme",
            prefs.calibrationReminderOn
        ) { vm.setCalibrationReminder(it) }
    }

    // 7 Historial de temperatura
    Card240("Temperatura por día") {
        val days = state.tempByDay.split(";").mapNotNull { part ->
            val kv = part.split("=")
            if (kv.size == 2) kv[0] to (kv[1].toDoubleOrNull() ?: 0.0) else null
        }.takeLast(7)
        if (days.isEmpty()) {
            NoteText("El monitor irá guardando la temperatura máxima de cada día.")
        } else {
            days.forEach { (day, maxT) ->
                InfoRow(day, "máx ${Calc.fmt1(maxT)} °C",
                    if (maxT >= 40) p.danger else null)
            }
            NoteText("Causa probable del calor: si la máxima llega cargando, suele ser la carga; si llega jugando o al sol, uso o ambiente. Es una inferencia etiquetada, no una lectura exacta.")
        }
    }

    // 21 AOD + 23 brillo
    Card240("Pantalla: AOD y brillo (estimación)") {
        val aod = Context240.aodOn(context)
        val aodCost = Features240.aodDailyCost(12.0)
        InfoRow("Always On Display", when (aod) {
            true -> "Encendido"; false -> "Apagado"; null -> "No se puede leer"
        })
        if (aodCost != null) {
            NoteText("Costo estimado del AOD: ~${Calc.fmt1(aodCost.percentPerDay)}% al día " +
                "(${Calc.fmt1(aodCost.percentPerDayLow)}–${Calc.fmt1(aodCost.percentPerDayHigh)}%, estimación con rango típico).")
        }
        val brightness = Context240.brightnessPct(context)
        val screenHours = (state.session?.screenOnMin ?: 0L) / 60.0
        val saving = Features240.brightnessSaving(
            if (screenHours in 0.5..16.0) screenHours else 5.0
        )
        InfoRow("Brillo actual", brightness?.let { "$it%" } ?: "No se puede leer")
        if (saving != null) {
            NoteText("Bajar el brillo 20% ahorraría ~${Calc.fmt1(saving.percentSavedPerDay)}% al día (estimación).")
        }
    }

    // 30 Comunidad + 28 PDF + 29 voz
    Card240("Comunidad y estadísticas anónimas") {
        ToggleRow(
            "Comparar con tu mismo modelo",
            "Apagado por defecto. Si lo activas se envía solo modelo, drenaje " +
                "nocturno, salud, banda de Hz y límite de carga, sin cuentas " +
                "ni identificadores. Panel: baterion.perezsystems.com/estadisticas.php",
            prefs.communityOn
        ) { vm.setCommunity(it) }
        PrimaryButton("Comparar ahora") { vm.fetchCommunity() }
        state.communityText?.let {
            Spacer(Modifier.height(8.dp)); NoteText(it)
        }
    }

    Card240("Informe y voz") {
        PrimaryButton("Informe para garantía (PDF)") { vm.shareWarrantyPdf() }
        Spacer(Modifier.height(10.dp))
        val night = state.nightReports.firstOrNull()
        val answer = if (night == null) "Todavía no hay una noche medida en Baterion."
            else "Anoche bajó de ${night.fromLevel} a ${night.toLevel} por ciento, " +
                "${Calc.fmt1(night.perHour)} por ciento por hora."
        var heard by remember { mutableStateOf<String?>(null) }
        val voiceLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            val text = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            heard = text
            if (text != null) speak(context, answer)
        }
        SecondaryButton("Preguntar por voz: ¿cuánto drené anoche?") {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "¿Cuánto drené anoche?")
            }
            runCatching { voiceLauncher.launch(intent) }
                .onFailure { speak(context, answer) }
        }
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Escuchar respuesta") { speak(context, answer) }
        heard?.let {
            Spacer(Modifier.height(8.dp)); NoteText("Escuché: «$it»")
        }
        NoteText("Sin escucha permanente: solo cuando tocas el botón.")
    }
}

@Composable
fun Cargando240(state: UiState, vm: MainViewModel) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val prefs = state.prefs

    // 25 Modo técnico
    Card240("Modo técnico") {
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("${Calc.fmt1(state.battery.voltageV)} V", color = p.text,
                    fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                Text("Voltaje", color = p.textSecondary, fontSize = 13.sp)
            }
            Column(Modifier.weight(1f)) {
                Text("${state.battery.currentMa ?: "—"} mA", color = p.text,
                    fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                Text("Corriente", color = p.textSecondary, fontSize = 13.sp)
            }
            Column(Modifier.weight(1f)) {
                Text("${Calc.fmt1(state.battery.tempC)} °C",
                    color = if (state.battery.tempC >= 40) p.danger else p.text,
                    fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                Text("Temperatura", color = p.textSecondary, fontSize = 13.sp)
            }
        }
        InfoRow("Potencia", state.battery.watts?.let { "${Calc.fmt1(it)} W" } ?: "Sin dato")
        InfoRow("Contador de carga",
            state.battery.chargeCounterMah?.let { "${Calc.fmtInt(it)} mAh" } ?: "Sin dato")
    }

    // 1 Ahorro del límite
    Card240("Lo que te ahorra el límite") {
        val cyclesPerDay = if (prefs.cyclesSince > 0) {
            val days = (System.currentTimeMillis() - prefs.cyclesSince) / 86400000.0
            if (days >= 1) prefs.cyclesCounted / days else null
        } else null
        val savings = Features240.limitSavings(state.limitSavedCyclesEst, cyclesPerDay)
        InfoRow("Ciclos no cargados (estimación)", Calc.fmt1(state.limitSavedCyclesEst))
        if (savings != null) {
            InfoRow("Vida extra estimada", "~${Calc.fmt1(savings.monthsExtra)} meses", p.primary)
        } else {
            NoteText("Cuando Baterion conozca tu ritmo de ciclos, esto se convierte en meses de vida extra estimados.")
        }
    }

    // 2 Viaje + 3 Wi-Fi + 6 juego + 15 cine + 16 lenta nocturna
    Card240("Perfiles de carga") {
        ToggleRow("Perfil viaje", "En roaming sube el límite a 100% solo y al volver restaura tu límite.",
            prefs.travelProfileOn) { vm.setTravelProfile(it) }
        InfoRow("Roaming ahora", if (Context240.isRoaming(context)) "Sí" else "No")
        DividerLine()
        var home by remember(prefs.homeSsid) { mutableStateOf(prefs.homeSsid) }
        var work by remember(prefs.workSsid) { mutableStateOf(prefs.workSsid) }
        val locationLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { }
        ToggleRow("Límite por Wi-Fi conocido",
            "Casa ${prefs.homeLimitPct}% · Trabajo ${prefs.workLimitPct}%. Sin GPS: " +
                "Android exige permiso de ubicación solo para leer el nombre de la red.",
            prefs.wifiLimitOn) { on ->
            vm.setWifiLimit(on, home, work, prefs.homeLimitPct, prefs.workLimitPct)
            if (on && ContextCompat.checkSelfPermission(
                    context, Manifest.permission.ACCESS_FINE_LOCATION
                ) != PackageManager.PERMISSION_GRANTED
            ) locationLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        OutlinedTextField(home, { home = it }, label = { Text("Wi-Fi de casa") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(work, { work = it }, label = { Text("Wi-Fi del trabajo") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Guardar redes") {
            vm.setWifiLimit(prefs.wifiLimitOn, home, work, prefs.homeLimitPct, prefs.workLimitPct)
        }
        InfoRow("Red actual", Context240.currentSsid(context)
            ?: "No se puede leer (falta permiso de ubicación o no hay Wi-Fi)")
        DividerLine()
        ToggleRow("Modo juego", "Enchufado con un juego en primer plano: al llegar a tu umbral se alimenta del cargador (antes carga normal; omitir no carga a la vez).",
            prefs.gameModeOn) { vm.setGameMode(it) }
        ToggleRow("Modo cine", "Enchufado viendo video: límite bajo (${prefs.cinemaLimitPct}%) y al llegar ahí se alimenta del cargador (antes carga normal).",
            prefs.cinemaModeOn) { vm.setCinemaMode(it, prefs.cinemaLimitPct) }
        SliderRow("Límite de cine", "Al ver video enchufado",
            prefs.cinemaLimitPct.toFloat(), 40f..100f, "${prefs.cinemaLimitPct}%"
        ) { vm.setCinemaMode(prefs.cinemaModeOn, it.toInt()) }
        DividerLine()
        ToggleRow("Carga lenta nocturna",
            "De noche limita a 80% para menos calor. Samsung no deja bajar los " +
                "vatios desde una app: el límite bajo es la alternativa honesta.",
            prefs.slowNightOn) { vm.setSlowNight(it) }
    }

    // 4 Cargador degradado + 18 comparar + 19 puerto sucio
    Card240("Tus cargadores") {
        val history = state.chargeHistory.reversed().map { it.maxWatts }
        val degraded = Features240.chargerDegradation(history)
        if (degraded == null) {
            NoteText("Sin historial suficiente para comparar cargadores todavía.")
        } else {
            InfoRow("Antes llegaba a", "~${Calc.fmt1(degraded.baselineWatts)} W")
            InfoRow("Últimas cargas", "~${Calc.fmt1(degraded.recentWatts)} W")
            NoteText(
                if (degraded.degraded)
                    "⚠ Caída de ${Calc.fmt1(degraded.dropPercent)}%: puede ser cargador, cable o puerto. Android no identifica qué cargador es; si cambiaste de cargador, puede ser simplemente otro más lento."
                else "Sin degradación clara de tu cargador."
            )
        }
        DividerLine()
        val fast = state.chargeHistory.filter { it.maxWatts >= 15 }
        val slow = state.chargeHistory.filter { it.maxWatts in 1.0..15.0 }
        @Composable
        fun summary(label: String, list: List<com.baterion.app.domain.ChargeSessionInfo>) {
            if (list.isEmpty()) InfoRow(label, "Sin cargas")
            else InfoRow(label,
                "${list.size} cargas · máx ${Calc.fmt1(list.maxOf { it.maxWatts })} W · " +
                    "temp máx ${Calc.fmt1(list.maxOf { it.maxTempC })} °C")
        }
        summary("Cargador rápido (≥15 W)", fast)
        summary("Cargador lento (<15 W)", slow)
        NoteText("Comparación con tu historial real de cargas.")
        DividerLine()
        NoteText("Puerto sucio: si la carga se corta y vuelve en segundos varias veces, Baterion te avisará para revisar pelusa en el puerto (sin objetos metálicos).")
    }
}

@Composable
fun Uso240(state: UiState, vm: MainViewModel) {
    val p = LocalPalette.current
    val prefs = state.prefs

    // 12 Consumo por hora del día
    Card240("Consumo por hora del día") {
        val hourly = Features240.consumptionByHourOfDay(
            state.levelSeries.map {
                Features240.LevelSample(it.time, it.level, it.charging)
            }
        ).filter { it.ratePerHour != null }
        if (hourly.isEmpty()) {
            NoteText("Con más muestras del monitor verás a qué hora gastas más (estimación).")
        } else {
            WeekBars(hourly.take(12).map {
                "${it.hour}h" to (it.ratePerHour ?: 0.0).toFloat()
            })
            val top = hourly.maxByOrNull { it.ratePerHour ?: 0.0 }
            if (top != null) {
                InfoRow("Hora que más gasta", "${top.hour}:00 · ${Calc.fmt1(top.ratePerHour ?: 0.0)} %/h", p.primary)
            }
            NoteText("Estimación basada en tus muestras de nivel de hoy.")
        }
    }

    // 13 Ranking semanal
    Card240("Ranking semanal de apps") {
        if (state.weeklyRanking.isEmpty()) {
            NoteText("Necesita Acceso de uso para comparar esta semana con la anterior (estimación por tiempo de uso).")
        } else {
            state.weeklyRanking.take(8).forEach { (label, cur, prev) ->
                val delta = cur - prev
                InfoRow(label, "${Calc.fmtDuration(cur)} · " +
                    (if (delta >= 0) "+" else "") + Calc.fmtDuration(delta) + " vs semana anterior")
            }
            NoteText("Estimación basada en tiempo de uso, no consumo exacto por app.")
        }
    }

    // 22 Datos vs Wi-Fi + 11 batería baja inteligente
    Card240("Datos móviles contra Wi-Fi") {
        val parts = state.netStats.split(",").mapNotNull { it.toDoubleOrNull() }
        val wifiMin = parts.getOrNull(0) ?: 0.0
        val wifiDrop = parts.getOrNull(1) ?: 0.0
        val datosMin = parts.getOrNull(2) ?: 0.0
        val datosDrop = parts.getOrNull(3) ?: 0.0
        val wifiRate = if (wifiMin >= 60) wifiDrop / (wifiMin / 60.0) else null
        val datosRate = if (datosMin >= 60) datosDrop / (datosMin / 60.0) else null
        if (wifiRate == null || datosRate == null) {
            NoteText("El monitor va midiendo tu gasto en Wi-Fi y en datos móviles; con una hora en cada uno verás la comparación real (estimación).")
        } else {
            InfoRow("En Wi-Fi", "${Calc.fmt1(wifiRate)} %/h")
            InfoRow("En datos móviles", "${Calc.fmt1(datosRate)} %/h", p.primary)
            NoteText("Estimación con tus propios minutos y puntos bajados en cada red.")
        }
        DividerLine()
        ToggleRow("Aviso de batería baja inteligente",
            "Según tu ritmo: «te quedan ~2 horas», no solo porcentaje.",
            prefs.smartLowAlertOn) { vm.setSmartLowAlert(it) }
    }
}

@Composable
fun Drenaje240(state: UiState, vm: MainViewModel) {
    val context = LocalContext.current
    // 14 Quién despertó el teléfono + 20 widget
    Card240("¿Quién despertó el teléfono anoche?") {
        val night = state.nightReports.firstOrNull()
        if (night == null) {
            NoteText("Sin noche medida todavía.")
        } else {
            val wakes = Context240.screenWakeTimes(context, night.start, night.end)
            if (wakes.isEmpty()) {
                NoteText("Sin despertares de pantalla registrados anoche, o sin Acceso de uso para leerlos.")
            } else {
                InfoRow("Despertares de pantalla", "${wakes.size}")
                wakes.take(6).forEach { t ->
                    InfoRow("Despertó", Calc.fmtTime(t))
                }
            }
            state.nightSuspect?.let {
                NoteText("Sospechosa por tiempo en segundo plano: ${it.label} (estimación basada en tiempo de uso).")
            }
        }
        DividerLine()
        NoteText("Widget de drenaje: añade «Baterion drenaje» a tu pantalla de inicio para ver la última noche y el veredicto en cristal.")
    }
}

@Composable
fun Ajustes240(
    state: UiState, vm: MainViewModel,
    // Buscador de Ajustes (2.6.4): marca cada tarjeta para el scroll.
    cardModifier: (String) -> Modifier = { Modifier }
) {
    val prefs = state.prefs
    // 9 Exportar/importar
    Card240("Tu historial", cardModifier("historial")) {
        val exportLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri -> if (uri != null) vm.exportHistory(uri) }
        val importLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri -> if (uri != null) vm.importHistory(uri) }
        PrimaryButton("Exportar historial") {
            exportLauncher.launch("baterion-historial.json")
        }
        Spacer(Modifier.height(10.dp))
        SecondaryButton("Importar historial") {
            importLauncher.launch(arrayOf("application/json", "*/*"))
        }
        state.featuresMessage?.let {
            Spacer(Modifier.height(8.dp)); NoteText(it)
        }
        NoteText("Salud, noches, cargas y sesiones en un archivo tuyo, para cambiar de teléfono sin perder tu historial.")
    }

    // 24 Historial de versiones + 10 atajos/rutinas
    Card240("Versiones y atajos", cardModifier("versiones")) {
        val versions = state.versionHistory.split(";").filter { it.isNotBlank() }
        if (versions.isEmpty()) {
            NoteText("Versión actual: ${state.installedVersionName.ifBlank { "—" }}")
        } else {
            versions.reversed().forEach { v -> InfoRow("Baterion $v", "instalada") }
        }
        state.update?.changes?.takeIf { it.isNotEmpty() }?.let { changes ->
            DividerLine()
            NoteText("Novedades de la versión disponible:")
            changes.forEach { NoteText("• $it") }
        }
        DividerLine()
        NoteText(
            "Atajos: mantén pulsado el icono de Baterion para «Activar límite», " +
                "«Modo de paso» y «¿Cuánto drené anoche?». Para Rutinas de Samsung/Bixby, " +
                "abre Baterion con el extra action=limit_on, action=pass_on o action=voice_night."
        )
        DividerLine()
        NoteText(
            "Privacidad: internet solo para comprobar actualizaciones, descargar la que " +
                "aceptes y, si activas la comunidad/estadísticas anónimas, enviar modelo + " +
                "drenaje nocturno + salud + banda de Hz + límite sin identificadores. " +
                "El respaldo automático es un archivo local tuyo. Sin cuentas ni anuncios."
        )
        @Suppress("UNUSED_EXPRESSION") prefs
    }
}
