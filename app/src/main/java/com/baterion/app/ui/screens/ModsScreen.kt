package com.baterion.app.ui.screens

import android.Manifest
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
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
import com.baterion.app.data.DozeControl
import com.baterion.app.data.Extras250
import com.baterion.app.data.Mods250
import com.baterion.app.data.WakelockState
import com.baterion.app.domain.Calc
import com.baterion.app.domain.Hz250
import com.baterion.app.domain.Mods250Logic
import com.baterion.app.domain.Profiles250
import com.baterion.app.domain.ResolutionPreset
import com.baterion.app.ui.components.BCard
import com.baterion.app.ui.components.CardShape
import com.baterion.app.ui.components.DividerLine
import com.baterion.app.ui.components.InfoRow
import com.baterion.app.ui.components.LocalPagerScrollLock
import com.baterion.app.ui.components.NoteText
import com.baterion.app.ui.components.PrimaryButton
import com.baterion.app.ui.components.ProgressBar
import com.baterion.app.ui.components.ScreenTitle
import com.baterion.app.ui.components.SecondaryButton
import com.baterion.app.ui.components.SectionTitle
import com.baterion.app.ui.components.SliderRow
import com.baterion.app.ui.components.ToggleRow
import com.baterion.app.ui.theme.LocalPalette
import com.baterion.app.viewmodel.MainViewModel
import com.baterion.app.viewmodel.UiState
import kotlin.math.roundToInt

/**
 * Pantalla «Mods» 2.5.0 en el diseño aprobado (naranja, radio 8).
 * Todo apagado por defecto salvo el interruptor maestro; cada acción
 * muestra el resultado honesto que confirma el sistema.
 */

@Composable
private fun ModsCard(title: String, content: @Composable () -> Unit) {
    Spacer(Modifier.height(12.dp))
    BCard {
        SectionTitle(title)
        content()
    }
}

@Composable
private fun ChipRow(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit
) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        options.forEach { opt ->
            val active = opt == selected
            Column(
                Modifier.weight(1f).clip(CardShape)
                    .background(if (active) p.primary else p.surfaceAlt)
                    .border(1.dp, if (active) p.primary else p.border, CardShape)
                    // Sin ripple (2.7.9): el chip tocado se veía
                    // naranja junto al activo, como dos activos.
                    // Solo el seleccionado lleva el color.
                    .clickable(
                        interactionSource = remember {
                            MutableInteractionSource()
                        },
                        indication = null
                    ) { onSelect(opt) }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    opt,
                    color = if (active) p.onPrimary else p.textSecondary,
                    fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/** Días de la semana: máscara 0 = todos (convención Profiles250). */
@Composable
private fun DayChips(daysMask: Int, onChange: (Int) -> Unit) {
    val p = LocalPalette.current
    val labels = listOf("L", "M", "X", "J", "V", "S", "D")
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            "Días", color = p.text, fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            labels.forEachIndexed { index, label ->
                val bit = 1 shl index
                val active = daysMask == 0 || daysMask and bit != 0
                Column(
                    Modifier.weight(1f).clip(CardShape)
                        .background(if (active) p.primary else p.surfaceAlt)
                        .border(
                            1.dp, if (active) p.primary else p.border, CardShape
                        )
                        .clickable(
                            interactionSource = remember {
                                MutableInteractionSource()
                            },
                            indication = null
                        ) {
                            val current = if (daysMask == 0) 0x7F else daysMask
                            val next = current xor bit
                            onChange(if (next == 0x7F) 0 else next)
                        }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        label,
                        color = if (active) p.onPrimary else p.textSecondary,
                        fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        if (daysMask == 0) {
            Text(
                "Todos los días", color = p.textSecondary, fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun MinuteSlider(
    title: String,
    minute: Int,
    onChange: (Int) -> Unit
) {
    val p = LocalPalette.current
    // Solo el arrastre en curso es local; en reposo manda el valor
    // de fuera (2.7.9, igual que PctSlider).
    var drag by remember { mutableStateOf<Float?>(null) }
    val shown = drag ?: minute.toFloat()
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                Profiles250.formatMinute(shown.roundToInt()),
                color = p.primary, fontSize = 15.sp, fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = shown,
            onValueChange = { drag = it },
            onValueChangeFinished = {
                val v = (drag ?: shown).roundToInt().coerceIn(0, 1439)
                drag = null
                onChange(v)
            },
            valueRange = 0f..1439f,
            colors = SliderDefaults.colors(
                thumbColor = p.primary, activeTrackColor = p.primary,
                inactiveTrackColor = p.surfaceAlt
            )
        )
    }
}

@Composable
private fun PctSlider(
    title: String,
    detail: String,
    value: Int,
    range: IntRange,
    suffix: String = "%",
    onChange: (Int) -> Unit
) {
    // Controlado por el valor de fuera (2.7.9): sin
    // remember(title, shown) ni LaunchedEffect que mezclaran
    // etiqueta/valor entre sliders. Lo único local es el arrastre
    // en curso; al soltar se guarda una vez y el valor nuevo ya
    // viene de la foto/estado, sin que lecturas viejas reviertan.
    // La identidad estable la da la key fija de cada llamada.
    var drag by remember { mutableStateOf<Float?>(null) }
    val shown = drag ?: value.coerceIn(range.first, range.last).toFloat()
    SliderRow(
        title, detail, shown,
        range.first.toFloat()..range.last.toFloat(),
        "${shown.roundToInt()}$suffix",
        onChange = { drag = it },
        onChangeFinished = {
            val v = (drag ?: shown).roundToInt()
                .coerceIn(range.first, range.last)
            drag = null
            onChange(v)
        }
    )
}

/**
 * Segmented de modo Hz (2.8.0): un solo contenedor, tres
 * segmentos y UN solo activo naranja siempre. Sin ripple: el
 * segmento tocado no se tiñe junto al activo. Tocar el activo
 * no hace nada (lo decide el ViewModel).
 */
@Composable
private fun HzModeSegmented(
    selected: Hz250.HzMode,
    onSelect: (Hz250.HzMode) -> Unit
) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .clip(CardShape)
            .background(p.surfaceAlt)
            .border(1.dp, p.border, CardShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Hz250.HzMode.entries.forEach { mode ->
            val active = mode == selected
            Box(
                Modifier.weight(1f).clip(CardShape)
                    .background(if (active) p.primary else p.surfaceAlt)
                    .clickable(
                        interactionSource = remember {
                            MutableInteractionSource()
                        },
                        indication = null
                    ) { onSelect(mode) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    mode.label,
                    color = if (active) p.onPrimary else p.textSecondary,
                    fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * RangeSlider doble de un contexto (2.8.0): mínimo y máximo en
 * UNA sola pista cuya escala es siempre el máximo del panel
 * (nunca se encoge a 60 en Estándar: eso reescalaba los 6
 * sliders de golpe y se veía como parpadeo/mezcla). Etiqueta y
 * valor una sola vez. Solo el arrastre en curso es local; al
 * soltar se guarda una vez. Con el control apagado va
 * deshabilitado: refleja el sistema sin aplicar nada.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HzRangeSlider(
    context: Hz250.HzContext,
    range: Hz250.HzRange,
    trackMaxHz: Int,
    enabled: Boolean,
    onCommit: (Int, Int) -> Unit
) {
    val p = LocalPalette.current
    var drag by remember(context) {
        mutableStateOf<ClosedFloatingPointRange<Float>?>(null)
    }
    // Valor siempre dentro de la pista, aunque lo guardado
    // heredado pase del máximo del panel conocido.
    val safeMin = range.minHz.coerceIn(1, trackMaxHz)
    val safeMax = range.maxHz.coerceIn(safeMin, trackMaxHz)
    val shown = drag ?: (safeMin.toFloat()..safeMax.toFloat())
    // RangeSlider tiene una fuente por extremo (mínimo/máximo).
    val startSource = remember { MutableInteractionSource() }
    val endSource = remember { MutableInteractionSource() }
    val startDragged by startSource.collectIsDraggedAsState()
    val startPressed by startSource.collectIsPressedAsState()
    val endDragged by endSource.collectIsDraggedAsState()
    val endPressed by endSource.collectIsPressedAsState()
    val pagerLock = LocalPagerScrollLock.current
    LaunchedEffect(startDragged, startPressed, endDragged, endPressed) {
        pagerLock?.invoke(
            startDragged || startPressed || endDragged || endPressed
        )
    }
    DisposableEffect(Unit) { onDispose { pagerLock?.invoke(false) } }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                Hz250.contextLabel(context), color = p.text,
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold
            )
            Text(
                Hz250.HzRange(
                    shown.start.roundToInt(), shown.endInclusive.roundToInt()
                ).toString(),
                color = p.primary, fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
        RangeSlider(
            value = shown,
            onValueChange = { drag = it },
            onValueChangeFinished = {
                val v = drag ?: shown
                drag = null
                onCommit(
                    v.start.roundToInt(), v.endInclusive.roundToInt()
                )
            },
            valueRange = 1f..trackMaxHz.toFloat(),
            enabled = enabled,
            startInteractionSource = startSource,
            endInteractionSource = endSource,
            colors = SliderDefaults.colors(
                thumbColor = p.primary, activeTrackColor = p.primary,
                inactiveTrackColor = p.surfaceAlt,
                disabledThumbColor = p.textSecondary,
                disabledActiveTrackColor = p.textSecondary,
                disabledInactiveTrackColor = p.surfaceAlt
            )
        )
    }
}

@Composable
fun ModsScreen(state: UiState, vm: MainViewModel, onBack: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val prefs = state.prefs
    LaunchedEffect(Unit) { vm.loadModsInfo(refreshHzPhoto = true) }
    // Foto única Hz (2.7.9) calculada una vez para la tarjeta de
    // Hz y la tarjeta separada de rangos (2.8.0): segmented,
    // resumen y RangeSliders salen todos de aquí, sin capas.
    val hzState = state.modsHzState
    val hzMonitor = state.modsHzMonitor
    val hzPhoto = state.hzPhoto ?: Hz250.normalizedPhoto(
        prefs, hzState?.mode,
        hzMonitor?.supportedIntHz ?: emptyList(),
        hzMonitor?.panelMaxHz
    )
    var hzRangesOpen by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 104.dp)
    ) {
        ScreenTitle(
            "Mods",
            "Controles avanzados con Shizuku, sin root. Todo viene " +
                "apagado salvo el interruptor maestro; cada cambio se " +
                "confirma leyendo el sistema y se puede restaurar."
        )
        SecondaryButton("← Volver a Ajustes") { onBack() }
        // Altura fija (2.7.8): «Aplicando…»/mensaje no empujan la
        // pantalla ni hacen saltar chips/sliders al aparecer.
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
            val modsMsg = state.modsMessage
            when {
                modsMsg != null ->
                    BCard { NoteText(modsMsg) }
                state.modsBusy ->
                    NoteText("Aplicando… esperando confirmación del sistema.")
            }
        }

        // ---------- Interruptor maestro ----------
        ModsCard("Interruptor maestro") {
            ToggleRow(
                "Mods activados",
                "Apagarlo restaura todo a como estaba antes de Mods: " +
                    "Hz, doze y pantalla apagada, extras, radios, límite " +
                    "puesto por perfiles/ultra y " +
                    "salir del ultra ahorro. Encenderlo reaplica lo guardado.",
                prefs.modsMasterOn
            ) { vm.setModsMaster(it) }
            val applied = state.modsApplied
            if (applied != null) {
                InfoRow(
                    "Aplicado ahora",
                    listOfNotNull(
                        if (applied.hzOriginalSaved) "Hz" else null,
                        if (applied.dozeApplied) "doze" else null,
                        if (applied.extrasOriginals > 0) {
                            "extras (${applied.extrasOriginals})"
                        } else null,
                        if (applied.radiosOffSaved) "radios" else null,
                        if (applied.limitAppliedByMods) "límite" else null,
                        if (applied.ultraActive) "ultra ahorro" else null
                    ).joinToString(", ").ifBlank { "Nada" }
                )
            }
            InfoRow(
                "Shizuku",
                when (state.wakelockState) {
                    WakelockState.LISTO -> "Activo y autorizado"
                    WakelockState.NO_INSTALADO -> "No instalado"
                    WakelockState.NO_ACTIVO -> "Instalado, no activo"
                    WakelockState.SIN_AUTORIZAR -> "Falta autorizar a Baterion"
                    else -> "Sin comprobar"
                },
                valueColor = if (state.wakelockState == WakelockState.LISTO) {
                    p.ok
                } else p.danger
            )
            NoteText(
                "La mayoría de Mods escriben ajustes del sistema: hace " +
                    "falta Shizuku activo y autorizado una vez (modo " +
                    "avanzado). Sin él, cada función lo dice y no finge."
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Autorizar en Shizuku") {
                    vm.requestShizukuAuthorization()
                }
                SecondaryButton("Recargar perfiles") { vm.reloadModsProfiles() }
            }
        }

        // ---------- Hz ----------
        // UI simple (2.8.0): segmented de modo con un solo activo,
        // resumen Normal/Ahorro/Batería baja en 3 líneas y los
        // rangos en tarjeta separada con un RangeSlider doble por
        // contexto. Fuera los 6 sliders sueltos mezclados, las
        // etiquetas duplicadas (mínimo/máximo por contexto y
        // modo/rango del sistema repetidos) y la pista que se
        // encogía a 60 en Estándar y parpadeaba al cambiar.
        ModsCard("Hz de la pantalla") {
            InfoRow(
                "Hz reales ahora",
                hzMonitor?.currentHz?.let { "${it.roundToInt()} Hz" }
                    ?: "Android no lo expone ahora"
            )
            InfoRow(
                "Sistema ahora",
                // Lectura honesta del sistema, una sola línea.
                (hzState?.mode?.label ?: "Modo no expuesto") +
                    (hzState?.snapshot?.let {
                        " · " + Hz250.actualRangeText(it)
                    } ?: "")
            )
            ToggleRow(
                "Control de Hz",
                "Apagado, esta pantalla refleja el modo del sistema " +
                    "sin aplicar nada. Encendido, Baterion mantiene " +
                    "el modo y los rangos según el contexto (normal, " +
                    "ahorro, batería baja), la app, el AOD y la " +
                    "protección térmica.",
                hzPhoto.controlOn
            ) { on -> vm.setHzControl(on) }
            Text(
                "Modo de refresco", color = p.text, fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            key("hz-modo") {
                HzModeSegmented(hzPhoto.mode) { mode ->
                    vm.applyHzMode(mode)
                }
            }
            NoteText(
                "Estándar 60 Hz fijo · Adaptable 60–" +
                    "${Hz250.rangeTrackMaxHz(hzMonitor?.panelMaxHz)} Hz · " +
                    "Alto ${Hz250.rangeTrackMaxHz(hzMonitor?.panelMaxHz)} " +
                    "Hz fijo, según tu panel. Tocar un modo lo aplica " +
                    "y activa «Control de Hz» para mantenerlo."
            )
            // Resumen: una línea por contexto, sin duplicar.
            Hz250.summaryLines(hzPhoto).forEach { (label, value) ->
                InfoRow(label, value)
            }
            Spacer(Modifier.height(6.dp))
            SecondaryButton(
                if (hzRangesOpen) "Ocultar rangos" else "Mostrar rangos"
            ) { hzRangesOpen = !hzRangesOpen }
            // Rangos justo debajo del botón (2.8.1): antes abrían en
            // una tarjeta separada tras todo el historial de Hz,
            // fuera de pantalla; el botón decía «Ocultar rangos» sin
            // verse ningún rango.
            if (hzRangesOpen) {
                Spacer(Modifier.height(10.dp))
                DividerLine()
                Text(
                    "Rangos de Hz", color = p.text, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            NoteText(
                if (hzPhoto.controlOn) {
                    "Un rango doble por contexto: el extremo " +
                        "izquierdo es el mínimo y el derecho el " +
                        "máximo. Se guarda al soltar."
                } else {
                    "«Control de Hz» está apagado: se muestra lo " +
                        "del sistema y no se aplica nada. " +
                        "Enciéndelo o toca un modo para ajustar."
                }
            )
            val trackMax =
                Hz250.rangeTrackMaxHz(hzMonitor?.panelMaxHz)
            Hz250.HzContext.entries.forEach { hzContext ->
                key("hz-rango-${hzContext.name}") {
                    HzRangeSlider(
                        context = hzContext,
                        range = hzPhoto.ranges.forContext(hzContext),
                        trackMaxHz = trackMax,
                        enabled = hzPhoto.controlOn
                    ) { minHz, maxHz ->
                        vm.editHzRangePair(hzContext, minHz, maxHz)
                    }
                }
            }
            PctSlider(
                "Umbral de batería baja",
                "Desde este nivel manda el rango de batería baja",
                prefs.hzLowBatteryPct, 5..50
            ) { v -> vm.editMods { it.copy(hzLowBatteryPct = v) } }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton("Aplicar Hz ahora", fillWidth = false) {
                    vm.applyHzNow()
                }
                SecondaryButton("Restaurar Hz originales") {
                    vm.restoreHzOriginal()
                }
            }
            DividerLine()
            ToggleRow(
                "Monitor de Hz en la notificación",
                "Muestra los Hz reales del panel junto al monitor de batería.",
                prefs.hzMonitorOn
            ) { on -> vm.editMods { it.copy(hzMonitorOn = on) } }
            ToggleRow(
                "Historial de Hz",
                "Acumula tiempo por banda (120/60/10) muestreando el Hz real.",
                prefs.hzHistoryOn
            ) { on -> vm.editMods { it.copy(hzHistoryOn = on) } }
            val history = remember(state.modsMessage, prefs.hzHistoryOn) {
                Mods250.hzHistory(context)
            }
            if (history.totalMs > 0) {
                val estimate = Profiles250.estimateHzSaving(history)
                InfoRow(
                    "Tiempo muestreado",
                    Calc.fmtDuration(history.totalMs / 60000L)
                )
                listOf(
                    Profiles250.HzBand.BANDA_120,
                    Profiles250.HzBand.BANDA_60,
                    Profiles250.HzBand.BANDA_10
                ).forEach { band ->
                    InfoRow(
                        "Banda ${band.label}",
                        "${Calc.fmt1(history.pctFor(band))}% · " +
                            Calc.fmtDuration(history.msFor(band) / 60000L)
                    )
                    ProgressBar((history.pctFor(band) / 100.0).toFloat())
                    Spacer(Modifier.height(4.dp))
                }
                NoteText(estimate.label + ". " + estimate.assumptions)
                Spacer(Modifier.height(8.dp))
                SecondaryButton("Borrar historial de Hz") {
                    vm.modsAction {
                        Mods250.clearHzHistory(it)
                        "Historial de Hz borrado."
                    }
                }
            } else {
                NoteText(
                    "Historial de Hz aún sin datos: actívalo y deja que " +
                        "el monitor muestree el panel."
                )
            }
        }

        // ---------- Hz por app ----------
        ModsCard("Hz por app") {
            ToggleRow(
                "Hz según la app en primer plano",
                "Cada app puede tener su tope; al salir se vuelve al " +
                    "rango vigente. Necesita Acceso de uso para saber " +
                    "qué app está delante.",
                prefs.hzPerAppOn
            ) { on -> vm.editMods { it.copy(hzPerAppOn = on) } }
            var search by remember { mutableStateOf("") }
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("Buscar app") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            val appProfiles = Hz250.decodeProfiles(prefs.hzAppProfiles)
            val apps = state.apps.filter {
                search.isBlank() ||
                    it.label.contains(search, ignoreCase = true) ||
                    it.packageName.contains(search, ignoreCase = true)
            }.take(25)
            if (apps.isEmpty()) {
                NoteText(
                    "Sin lista de apps todavía: concede Acceso de uso y " +
                        "vuelve aquí."
                )
            }
            apps.forEach { app ->
                val current = appProfiles.firstOrNull { it.packageName == app.packageName }
                Spacer(Modifier.height(8.dp))
                Text(
                    app.label, color = p.text, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    app.packageName +
                        (current?.range?.let { " · tope ${it.maxHz} Hz" }
                            ?: " · sin perfil"),
                    color = p.textSecondary, fontSize = 12.5.sp
                )
                ChipRow(
                    listOf("60 Hz", "90 Hz", "120 Hz", "Quitar"),
                    current?.range?.maxHz?.let { "$it Hz" } ?: "Quitar"
                ) { choice ->
                    val updated = appProfiles.filter {
                        it.packageName != app.packageName
                    } + if (choice == "Quitar") emptyList() else listOf(
                        Hz250.AppHzProfile(
                            packageName = app.packageName,
                            mode = Hz250.HzMode.ADAPTABLE,
                            range = Hz250.HzRange(
                                10, choice.removeSuffix(" Hz").toInt()
                            )
                        )
                    )
                    vm.editMods {
                        it.copy(hzAppProfiles = Hz250.encodeProfiles(updated))
                    }
                }
            }
        }

        // ---------- AOD + térmica ----------
        ModsCard("AOD y protección térmica") {
            ToggleRow(
                "Hz bajos en Always On Display",
                "Con la pantalla en reposo (AOD) baja los Hz al valor " +
                    "elegido; al despertar vuelve el rango vigente. El " +
                    "panel puede no bajar tanto: el monitor lo dice.",
                prefs.hzAodOn
            ) { on -> vm.editMods { it.copy(hzAodOn = on) } }
            PctSlider(
                "Hz del AOD", "Tope fijo en reposo",
                prefs.hzAodHz, 1..60, " Hz"
            ) { v -> vm.editMods { it.copy(hzAodHz = v) } }
            ToggleRow(
                "No bajar el AOD cargando",
                "Enchufado no se aplica el tope del AOD.",
                prefs.hzAodIgnoreCharging
            ) { on -> vm.editMods { it.copy(hzAodIgnoreCharging = on) } }
            DividerLine()
            ToggleRow(
                "Protección térmica de Hz",
                "Si la batería pasa el umbral, acota los Hz; al enfriar " +
                    "con histéresis restaura el rango vigente.",
                prefs.hzThermalOn
            ) { on -> vm.editMods { it.copy(hzThermalOn = on) } }
            PctSlider(
                "Umbral térmico", "Temperatura de batería que limita",
                prefs.hzThermalThresholdC, 35..50, " °C"
            ) { v -> vm.editMods { it.copy(hzThermalThresholdC = v) } }
            PctSlider(
                "Tope térmico", "Hz máximos mientras está caliente",
                prefs.hzThermalLimitHz, 10..120, " Hz"
            ) { v -> vm.editMods { it.copy(hzThermalLimitHz = v) } }
            PctSlider(
                "Histéresis", "Grados que debe enfriar para restaurar",
                prefs.hzThermalHysteresisC, 0..10, " °C"
            ) { v -> vm.editMods { it.copy(hzThermalHysteresisC = v) } }
            InfoRow(
                "Temperatura ahora",
                "${Calc.fmt1(state.battery.tempC)} °C"
            )
        }

        // ---------- Pantalla apagada / doze ----------
        ModsCard("Pantalla apagada y doze") {
            ToggleRow(
                "Ahorro de energía al apagar pantalla",
                "Enciende el ahorro del sistema con la pantalla apagada " +
                    "y lo restaura al desbloquear. En Samsung puede no " +
                    "seguir al ajuste: se confirma por lectura y se dice.",
                prefs.screenOffSaverOn
            ) { on -> vm.editMods { it.copy(screenOffSaverOn = on) } }
            ToggleRow(
                "Sincronización automática fuera al apagar",
                "Apaga la sincronización con la pantalla apagada y la " +
                    "restaura al desbloquear (solo si la apagó Baterion).",
                prefs.screenOffSyncOffOn
            ) { on -> vm.editMods { it.copy(screenOffSyncOffOn = on) } }
            ToggleRow(
                "Doze rápido al apagar pantalla",
                "Fuerza el reposo profundo (doze) al apagar, vía " +
                    "Shizuku, y lo retira al desbloquear, cargar o " +
                    "arrancar. Nunca queda forzado sin salida.",
                prefs.quickDozeOn
            ) { on -> vm.editMods { it.copy(quickDozeOn = on) } }
            ToggleRow(
                "Ignorar mientras carga",
                "Enchufado no se aplica nada de pantalla apagada.",
                prefs.dozeIgnoreCharging
            ) { on -> vm.editMods { it.copy(dozeIgnoreCharging = on) } }
            Text(
                "Ventanas de mantenimiento", color = p.text, fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            ChipRow(
                listOf("Cada intervalo", "Sin mantenimiento"),
                if (prefs.dozeMaintenanceMode == "SIN_MANTENIMIENTO") {
                    "Sin mantenimiento"
                } else "Cada intervalo"
            ) { choice ->
                vm.editMods {
                    it.copy(
                        dozeMaintenanceMode = if (choice == "Sin mantenimiento") {
                            "SIN_MANTENIMIENTO"
                        } else "INTERVALO"
                    )
                }
            }
            if (prefs.dozeMaintenanceMode != "SIN_MANTENIMIENTO") {
                PctSlider(
                    "Intervalo de mantenimiento",
                    "Cada cuánto puede despertar a sincronizar",
                    prefs.dozeMaintenanceMinutes, 5..720, " min"
                ) { v -> vm.editMods { it.copy(dozeMaintenanceMinutes = v) } }
            } else {
                NoteText(
                    "«Sin mantenimiento» empuja la ventana a 24 h y " +
                        "refuerza el doze al salir; alarmas, llamadas y " +
                        "apps exentas pueden despertar igual."
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Forzar doze ahora") {
                    vm.modsAction {
                        DozeControl.forceIdleNow(it, Mods250.dozeConfig(prefs)).message
                    }
                }
                SecondaryButton("Retirar doze forzado") {
                    vm.modsAction { DozeControl.emergencyUnforce(it).message }
                }
            }
            DividerLine()
            Text(
                "Lista blanca de doze (apps exentas)", color = p.text,
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            SecondaryButton("Ver lista blanca del sistema") {
                vm.loadDozeWhitelist()
            }
            state.modsDozeWhitelist?.let { result ->
                Spacer(Modifier.height(6.dp))
                NoteText(result.message)
                result.entries.take(40).forEach { entry ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                entry.packageName, color = p.text,
                                fontSize = 13.5.sp
                            )
                            Text(
                                entry.kind.labelEs,
                                color = p.textSecondary, fontSize = 12.sp
                            )
                        }
                        if (entry.removable) {
                            SecondaryButton("Quitar") {
                                vm.setDozeWhitelisted(entry.packageName, false)
                            }
                        }
                    }
                }
                if (result.entries.size > 40) {
                    NoteText("… y ${result.entries.size - 40} más del sistema.")
                }
            }
            var whitelistPkg by remember { mutableStateOf("") }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = whitelistPkg,
                onValueChange = { whitelistPkg = it },
                label = { Text("Paquete a eximir (com.ejemplo.app)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Añadir a la lista blanca") {
                val pkg = whitelistPkg.trim()
                if (pkg.isNotBlank()) vm.setDozeWhitelisted(pkg, true)
            }
            DividerLine()
            Text(
                "Registros recientes de doze", color = p.text,
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            SecondaryButton("Ver registros del sistema") { vm.loadDozeRecords() }
            state.modsDozeRecords?.let { result ->
                Spacer(Modifier.height(6.dp))
                NoteText(result.message)
                result.info?.let { info ->
                    InfoRow("Estado doze", info.state ?: "Sin dato")
                    InfoRow("Doze ligero", info.lightState ?: "Sin dato")
                    InfoRow(
                        "Forzado",
                        when (info.forceIdle) {
                            true -> "Sí"
                            false -> "No"
                            null -> "Sin dato"
                        }
                    )
                }
                result.records.take(15).forEach { record ->
                    NoteText("• ${record.raw}")
                }
            }
        }

        // ---------- Horarios múltiples de límite ----------
        ModsCard("Horarios múltiples de límite") {
            NoteText(
                "Precedencia del límite vigente: viaje (roaming) > " +
                    "Wi-Fi conocido > cine > carga lenta nocturna > " +
                    "horario múltiple > carga completa a tu hora, " +
                    "cargador, horario noche/día y manual. El vigente " +
                    "se reaplica solo. Si varios horarios coinciden, " +
                    "manda el primero de la lista."
            )
            val schedules = Mods250Logic.decodeSchedules(prefs.limitSchedules)
            fun saveSchedules(list: List<Mods250Logic.LimitSchedule>) {
                vm.editMods {
                    it.copy(limitSchedules = Mods250Logic.encodeSchedules(list))
                }
            }
            schedules.forEachIndexed { index, schedule ->
                DividerLine()
                var name by remember(schedule.id, schedule.name) {
                    mutableStateOf(schedule.name)
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre del horario") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("Guardar nombre") {
                        saveSchedules(schedules.mapIndexed { i, s ->
                            if (i == index) s.copy(name = name) else s
                        })
                    }
                    SecondaryButton("Borrar horario") {
                        saveSchedules(schedules.filterIndexed { i, _ -> i != index })
                    }
                }
                ToggleRow(
                    "Horario activo",
                    "${Profiles250.formatMinute(schedule.startMinute)}–" +
                        "${Profiles250.formatMinute(schedule.endMinute)} · " +
                        "límite ${schedule.limitPct}%",
                    schedule.enabled
                ) { on ->
                    saveSchedules(schedules.mapIndexed { i, s ->
                        if (i == index) s.copy(enabled = on) else s
                    })
                }
                MinuteSlider("Desde", schedule.startMinute) { minute ->
                    saveSchedules(schedules.mapIndexed { i, s ->
                        if (i == index) s.copy(startMinute = minute) else s
                    })
                }
                MinuteSlider("Hasta", schedule.endMinute) { minute ->
                    saveSchedules(schedules.mapIndexed { i, s ->
                        if (i == index) s.copy(endMinute = minute) else s
                    })
                }
                DayChips(schedule.daysMask) { mask ->
                    saveSchedules(schedules.mapIndexed { i, s ->
                        if (i == index) s.copy(daysMask = mask) else s
                    })
                }
                PctSlider(
                    "Límite en este horario", "Carga máxima en la ventana",
                    schedule.limitPct, 40..100
                ) { v ->
                    saveSchedules(schedules.mapIndexed { i, s ->
                        if (i == index) s.copy(limitPct = v) else s
                    })
                }
                PctSlider(
                    "Recarga desde", "Nivel al que vuelve a cargar",
                    schedule.rechargePct ?: prefs.rechargeLevelPct, 40..100
                ) { v ->
                    saveSchedules(schedules.mapIndexed { i, s ->
                        if (i == index) s.copy(rechargePct = v) else s
                    })
                }
            }
            Spacer(Modifier.height(10.dp))
            PrimaryButton("Añadir horario de límite") {
                val newSchedule = Mods250Logic.LimitSchedule(
                    id = System.currentTimeMillis(),
                    name = "Horario ${schedules.size + 1}",
                    startMinute = 22 * 60,
                    endMinute = 7 * 60,
                    limitPct = 80,
                    rechargePct = 75
                )
                saveSchedules(schedules + newSchedule)
            }
            DividerLine()
            ToggleRow(
                "Reactivar límite al desconectar",
                "Si desactivas el límite temporalmente, vuelve solo " +
                    "al desenchufar el cargador.",
                prefs.limitReactivateOnUnplug
            ) { on -> vm.editMods { it.copy(limitReactivateOnUnplug = on) } }
            val tempDisabled = remember(state.modsMessage) {
                Mods250.limitTempDisabled(context)
            }
            InfoRow(
                "Límite temporal",
                if (tempDisabled) "Desactivado temporalmente" else "Normal"
            )
            if (tempDisabled) {
                PrimaryButton("Reactivar límite ahora") {
                    vm.setLimitTempDisabled(false)
                }
            } else {
                SecondaryButton("Desactivar límite temporalmente") {
                    vm.setLimitTempDisabled(true)
                }
            }
            DividerLine()
            ToggleRow(
                "Avisar al empezar a cargar",
                "Notificación al conectar el cargador con el nivel actual.",
                prefs.chargeStartNotifyOn
            ) { on -> vm.editMods { it.copy(chargeStartNotifyOn = on) } }
        }

        // ---------- Info batería del sistema ----------
        ModsCard("Información de batería del sistema") {
            val info = state.modsBatteryInfo
            if (info == null || info.isEmpty) {
                NoteText(
                    "Este teléfono no expone estos datos por las vías " +
                        "probadas (dumpsys/sysfs con Shizuku) o aún se " +
                        "están leyendo. No se inventa ningún valor."
                )
            } else {
                info.technology?.let { InfoRow("Tecnología", it) }
                info.nominalMah?.let {
                    InfoRow("Capacidad nominal", "${Calc.fmtInt(it)} mAh")
                }
                info.typicalMah?.let {
                    InfoRow("Capacidad típica", "${Calc.fmtInt(it)} mAh")
                }
                info.fullMah?.let {
                    InfoRow("Capacidad plena (sistema)", "${Calc.fmtInt(it)} mAh")
                }
                info.healthSettingsPercent?.let {
                    InfoRow("Salud según el sistema", "$it%")
                }
                info.healthLabel?.let { InfoRow("Salud cualitativa", it) }
                info.cycleCount?.let {
                    InfoRow("Ciclos del sistema", Calc.fmtInt(it))
                }
                info.manufactureDateRaw?.let {
                    InfoRow("Fecha de fabricación", it)
                }
                info.calibrationDateRaw?.let {
                    InfoRow("Fecha de calibración", it)
                }
                info.firstUseDateRaw?.let { InfoRow("Primer uso", it) }
                if (info.sources.isNotEmpty()) {
                    NoteText(
                        "Fuentes: " + info.sources.entries
                            .joinToString(", ") { "${it.key}: ${it.value}" }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Volver a leer del sistema") { vm.loadModsInfo() }
        }

        // ---------- Extras ----------
        ModsCard("Extras") {
            ToggleRow(
                "Escalas de animación",
                "Animador, ventana y transición en %. 100% es lo normal; " +
                    "0% las quita. El original queda guardado.",
                prefs.animOn
            ) { on ->
                vm.editMods { it.copy(animOn = on) }
                if (on) {
                    vm.modsAction {
                        Extras250.applyAnimationScales(
                            it, prefs.animAnimatorPct,
                            prefs.animWindowPct, prefs.animTransitionPct
                        ).message
                    }
                } else {
                    vm.modsAction {
                        val report = Extras250.restoreAnimationScales(it)
                        if (report.complete) {
                            "Animaciones restauradas a su valor original."
                        } else {
                            "Animaciones restauradas en parte; reintenta " +
                                "con Shizuku activo."
                        }
                    }
                }
            }
            state.modsAnimState?.let { anim ->
                InfoRow(
                    "Escalas actuales",
                    "Animador ${anim.animatorPercent ?: "—"}% · " +
                        "Ventana ${anim.windowPercent ?: "—"}% · " +
                        "Transición ${anim.transitionPercent ?: "—"}%"
                )
            }
            PctSlider(
                "Animador", "Escala del animador",
                prefs.animAnimatorPct, 0..200
            ) { v -> vm.editMods { it.copy(animAnimatorPct = v) } }
            PctSlider(
                "Ventana", "Escala de ventana",
                prefs.animWindowPct, 0..200
            ) { v -> vm.editMods { it.copy(animWindowPct = v) } }
            PctSlider(
                "Transición", "Escala de transición",
                prefs.animTransitionPct, 0..200
            ) { v -> vm.editMods { it.copy(animTransitionPct = v) } }
            if (prefs.animOn) {
                SecondaryButton("Aplicar animaciones ahora") {
                    vm.modsAction {
                        Extras250.applyAnimationScales(
                            it, prefs.animAnimatorPct,
                            prefs.animWindowPct, prefs.animTransitionPct
                        ).message
                    }
                }
            }
            DividerLine()
            ToggleRow(
                "Forzar actividades redimensionables",
                "Todas las apps en pantalla dividida/redimensionable; " +
                    "algunas solo lo notan al reabrirlas.",
                prefs.forceResizableOn
            ) { on ->
                vm.editMods { it.copy(forceResizableOn = on) }
                vm.modsAction { Extras250.applyForceResizable(it, on).message }
            }
            val extraBrightness = state.modsExtraBrightness
            ToggleRow(
                "Brillo extra",
                if (extraBrightness?.supported == true) {
                    "Este teléfono expone la clave de brillo extra."
                } else {
                    "Este teléfono no expone la clave conocida; si " +
                        "Ajustes tiene «Brillo adicional», actívalo una " +
                        "vez ahí y vuelve."
                },
                prefs.extraBrightnessOn
            ) { on ->
                vm.editMods { it.copy(extraBrightnessOn = on) }
                vm.modsAction { Extras250.applyExtraBrightness(it, on).message }
            }
            ToggleRow(
                "Velocidad de red en la notificación",
                "↓/↑ reales de los contadores del sistema en la " +
                    "notificación del monitor.",
                prefs.netSpeedNotifOn
            ) { on -> vm.editMods { it.copy(netSpeedNotifOn = on) } }
            DividerLine()
            Text(
                "Resolución de pantalla", color = p.text, fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            val resolution = state.modsResolution
            InfoRow(
                "Resolución actual",
                resolution?.effective?.label ?: "Sin leer"
            )
            InfoRow(
                "Nativa",
                resolution?.physical?.label
                    ?: "wm no la declaró (hace falta Shizuku)"
            )
            InfoRow(
                "Densidad",
                resolution?.effectiveDensity?.let { "$it dpi" } ?: "Sin dato"
            )
            NoteText(
                "Cambiar la resolución vía wm puede descuadrar apps y " +
                    "la densidad; pide confirmación y guarda el " +
                    "original para revertir. Si cambias la resolución " +
                    "en Ajustes de Samsung, ese ajuste puede pisar esto."
            )
            var pendingPreset by remember { mutableStateOf<ResolutionPreset?>(null) }
            ChipRow(
                ResolutionPreset.entries.map { it.label } + "Original",
                resolution?.preset?.label ?: "Original"
            ) { choice ->
                if (choice == "Original") {
                    vm.restoreResolution()
                } else {
                    pendingPreset = ResolutionPreset.entries
                        .first { it.label == choice }
                }
            }
            pendingPreset?.let { preset ->
                AlertDialog(
                    onDismissRequest = { pendingPreset = null },
                    title = { Text("Cambiar a ${preset.label}") },
                    text = {
                        Text(
                            "La pantalla pasará a ${preset.label} vía wm " +
                                "(Shizuku). Algunas apps se reinician y " +
                                "la densidad se ajusta en proporción. " +
                                "El original queda guardado: puedes " +
                                "revertir aquí o con el interruptor maestro."
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            pendingPreset = null
                            vm.applyResolution(preset)
                        }) { Text("Cambiar") }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingPreset = null }) {
                            Text("Cancelar")
                        }
                    }
                )
            }
        }

        // ---------- Perfiles completos ----------
        ModsCard("Perfiles completos") {
            NoteText(
                "Un toque aplica Hz, brillo, sincronización, datos, " +
                    "doze y límite del perfil. Precedencia: app en " +
                    "primer plano > horario > manual. Editar un perfil " +
                    "lo guarda; si manda ahora, se reaplica."
            )
            val profiles = Mods250.profiles(prefs)
            fun saveProfiles(list: List<Profiles250.FullProfile>) {
                vm.editMods {
                    it.copy(profiles250 = Profiles250.encodeProfiles(list))
                }
            }
            var editingId by remember { mutableStateOf<Profiles250.ProfileId?>(null) }
            profiles.forEach { profile ->
                DividerLine()
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            profile.name, color = p.text, fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "${profile.hzMode.label} · ${profile.hzRange} · " +
                                when (profile.chargeLimitPct) {
                                    null -> "límite sin tocar"
                                    0 -> "sin límite"
                                    else -> "límite ${profile.chargeLimitPct}%"
                                } +
                                " · ${profile.dataMode.label}",
                            color = p.textSecondary, fontSize = 12.5.sp
                        )
                        if (prefs.manualProfileId == profile.id.name) {
                            Text(
                                "Manual vigente", color = p.primary,
                                fontSize = 12.5.sp, fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton("Aplicar ${profile.name}", fillWidth = false) {
                        vm.applyModsProfile(profile.id)
                    }
                    SecondaryButton(
                        if (editingId == profile.id) "Cerrar edición"
                        else "Editar"
                    ) {
                        editingId = if (editingId == profile.id) null else profile.id
                    }
                }
                if (editingId == profile.id) {
                    var name by remember(profile.id, profile.name) {
                        mutableStateOf(profile.name)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Nombre") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(Modifier.height(6.dp))
                    SecondaryButton("Guardar nombre") {
                        saveProfiles(profiles.map {
                            if (it.id == profile.id) it.copy(name = name) else it
                        })
                    }
                    Text(
                        "Modo Hz", color = p.text, fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    ChipRow(
                        Hz250.HzMode.entries.map { it.label },
                        profile.hzMode.label
                    ) { label ->
                        val mode = Hz250.HzMode.entries.first { it.label == label }
                        saveProfiles(profiles.map {
                            if (it.id == profile.id) it.copy(hzMode = mode) else it
                        })
                    }
                    PctSlider(
                        "Hz máximo", "Tope del perfil",
                        profile.hzRange.maxHz, 10..240, " Hz"
                    ) { v ->
                        saveProfiles(profiles.map {
                            if (it.id == profile.id) {
                                it.copy(
                                    hzRange = Hz250.HzRange(
                                        minOf(it.hzRange.minHz, v), v
                                    )
                                )
                            } else it
                        })
                    }
                    PctSlider(
                        "Límite de carga (0 = sin límite)",
                        "40–100% o 0 para cargar al 100%",
                        profile.chargeLimitPct ?: 0, 0..100
                    ) { v ->
                        saveProfiles(profiles.map {
                            if (it.id == profile.id) {
                                it.copy(
                                    chargeLimitPct = v,
                                    rechargePct = if (v == 0) null
                                    else it.rechargePct ?: (v - 5).coerceAtLeast(40)
                                )
                            } else it
                        })
                    }
                    PctSlider(
                        "Brillo fijo (0 = no tocar)",
                        "Sale del brillo automático al aplicar",
                        profile.brightnessPct ?: 0, 0..100
                    ) { v ->
                        saveProfiles(profiles.map {
                            if (it.id == profile.id) {
                                it.copy(brightnessPct = if (v == 0) null else v)
                            } else it
                        })
                    }
                    Text(
                        "Datos móviles", color = p.text, fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    ChipRow(
                        listOf("No tocar", "Activados", "Desactivados", "Solo 4G"),
                        when (profile.dataMode) {
                            Profiles250.DataMode.NO_TOCAR -> "No tocar"
                            Profiles250.DataMode.ACTIVADOS -> "Activados"
                            Profiles250.DataMode.DESACTIVADOS -> "Desactivados"
                            Profiles250.DataMode.SOLO_4G -> "Solo 4G"
                        }
                    ) { choice ->
                        val mode = when (choice) {
                            "Activados" -> Profiles250.DataMode.ACTIVADOS
                            "Desactivados" -> Profiles250.DataMode.DESACTIVADOS
                            "Solo 4G" -> Profiles250.DataMode.SOLO_4G
                            else -> Profiles250.DataMode.NO_TOCAR
                        }
                        saveProfiles(profiles.map {
                            if (it.id == profile.id) it.copy(dataMode = mode) else it
                        })
                    }
                    ChipRow(
                        listOf("Sync sí", "Sync no", "Sync sin tocar"),
                        when (profile.syncEnabled) {
                            true -> "Sync sí"
                            false -> "Sync no"
                            null -> "Sync sin tocar"
                        }
                    ) { choice ->
                        val value = when (choice) {
                            "Sync sí" -> true
                            "Sync no" -> false
                            else -> null
                        }
                        saveProfiles(profiles.map {
                            if (it.id == profile.id) it.copy(syncEnabled = value)
                            else it
                        })
                    }
                    ChipRow(
                        listOf("Doze sí", "Doze no", "Doze sin tocar"),
                        when (profile.dozeEnabled) {
                            true -> "Doze sí"
                            false -> "Doze no"
                            null -> "Doze sin tocar"
                        }
                    ) { choice ->
                        val value = when (choice) {
                            "Doze sí" -> true
                            "Doze no" -> false
                            else -> null
                        }
                        saveProfiles(profiles.map {
                            if (it.id == profile.id) it.copy(dozeEnabled = value)
                            else it
                        })
                    }
                }
            }
            if (prefs.manualProfileId.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                SecondaryButton("Quitar perfil manual") {
                    vm.editMods { it.copy(manualProfileId = "") }
                }
            }
            DividerLine()
            // Perfil por hora
            ToggleRow(
                "Perfil por hora",
                "Ventanas horarias que activan un perfil (cruzan " +
                    "medianoche si el fin es menor que el inicio).",
                prefs.profileByTimeOn
            ) { on -> vm.editMods { it.copy(profileByTimeOn = on) } }
            val windows = Profiles250.decodeWindows(prefs.profileWindows)
            fun saveWindows(list: List<Profiles250.ProfileWindow>) {
                vm.editMods {
                    it.copy(profileWindows = Profiles250.encodeWindows(list))
                }
            }
            windows.forEachIndexed { index, window ->
                Spacer(Modifier.height(6.dp))
                Text(
                    "${window.profileId.label}: " +
                        "${Profiles250.formatMinute(window.startMinute)}–" +
                        Profiles250.formatMinute(window.endMinute),
                    color = p.text, fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                ChipRow(
                    Profiles250.ProfileId.entries.map { it.label },
                    window.profileId.label
                ) { label ->
                    val id = Profiles250.ProfileId.entries
                        .first { it.label == label }
                    saveWindows(windows.mapIndexed { i, w ->
                        if (i == index) w.copy(profileId = id) else w
                    })
                }
                MinuteSlider("Desde", window.startMinute) { minute ->
                    saveWindows(windows.mapIndexed { i, w ->
                        if (i == index) w.copy(startMinute = minute) else w
                    })
                }
                MinuteSlider("Hasta", window.endMinute) { minute ->
                    saveWindows(windows.mapIndexed { i, w ->
                        if (i == index) w.copy(endMinute = minute) else w
                    })
                }
                DayChips(window.daysMask) { mask ->
                    saveWindows(windows.mapIndexed { i, w ->
                        if (i == index) w.copy(daysMask = mask) else w
                    })
                }
                SecondaryButton("Borrar ventana") {
                    saveWindows(windows.filterIndexed { i, _ -> i != index })
                }
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Añadir ventana horaria") {
                saveWindows(
                    windows + Profiles250.ProfileWindow(
                        Profiles250.ProfileId.CASA, 22 * 60, 7 * 60
                    )
                )
            }
            DividerLine()
            // Perfil por app
            ToggleRow(
                "Perfil por app",
                "Al abrir una app con regla, su perfil manda sobre el " +
                    "horario y el manual. Necesita Acceso de uso.",
                prefs.profileByAppOn
            ) { on -> vm.editMods { it.copy(profileByAppOn = on) } }
            val appRules = Profiles250.decodeAppRules(prefs.profileAppRules)
            var ruleSearch by remember { mutableStateOf("") }
            OutlinedTextField(
                value = ruleSearch,
                onValueChange = { ruleSearch = it },
                label = { Text("Buscar app para asignar perfil") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            state.apps.filter {
                ruleSearch.isBlank() ||
                    it.label.contains(ruleSearch, ignoreCase = true) ||
                    it.packageName.contains(ruleSearch, ignoreCase = true)
            }.take(15).forEach { app ->
                val rule = appRules.firstOrNull { it.packageName == app.packageName }
                Spacer(Modifier.height(8.dp))
                Text(
                    app.label, color = p.text, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    app.packageName +
                        (rule?.let { " · perfil ${it.profileId.label}" }
                            ?: " · sin regla"),
                    color = p.textSecondary, fontSize = 12.5.sp
                )
                ChipRow(
                    Profiles250.ProfileId.entries.map { it.label } + "Quitar",
                    rule?.profileId?.label ?: "Quitar"
                ) { choice ->
                    val updated = appRules.filter {
                        it.packageName != app.packageName
                    } + if (choice == "Quitar") emptyList() else listOf(
                        Profiles250.AppProfileRule(
                            app.packageName,
                            Profiles250.ProfileId.entries
                                .first { it.label == choice }
                        )
                    )
                    vm.editMods {
                        it.copy(
                            profileAppRules =
                                Profiles250.encodeAppRules(updated)
                        )
                    }
                }
            }
        }

        // ---------- Radios ----------
        ModsCard("Radios: datos, Wi-Fi, Bluetooth, NFC") {
            val radio = state.modsRadioState
            fun radioText(value: Boolean?): String = when (value) {
                true -> "Encendido"
                false -> "Apagado"
                null -> "No se pudo leer"
            }
            InfoRow("Datos móviles", radioText(radio?.dataEnabled))
            InfoRow("Wi-Fi", radioText(radio?.wifiEnabled))
            InfoRow("Bluetooth", radioText(radio?.bluetoothEnabled))
            InfoRow("NFC", radioText(radio?.nfcEnabled))
            NoteText(
                "Apagar/encender radios se pide vía Shizuku (svc) y se " +
                    "confirma leyendo el estado. Lo que no se puede " +
                    "leer no se apaga a ciegas. En doble SIM, datos " +
                    "actúa sobre la SIM de datos predeterminada."
            )
            val soCfg = Profiles250.decodeScreenOffConfig(prefs.screenOffDataConfig)
            fun saveSoCfg(cfg: Profiles250.ScreenOffDataConfig) {
                vm.editMods {
                    it.copy(
                        screenOffDataConfig =
                            Profiles250.encodeScreenOffConfig(cfg)
                    )
                }
            }
            ToggleRow(
                "Datos con pantalla apagada",
                "Apaga datos o limita a 4G al apagar la pantalla y " +
                    "restaura al desbloquear, tal como estaba.",
                soCfg.enabled
            ) { on -> saveSoCfg(soCfg.copy(enabled = on)) }
            ChipRow(
                listOf("Apagar datos", "Solo 4G"),
                if (soCfg.mode == Profiles250.ScreenOffDataMode.SOLO_4G) {
                    "Solo 4G"
                } else "Apagar datos"
            ) { choice ->
                saveSoCfg(
                    soCfg.copy(
                        mode = if (choice == "Solo 4G") {
                            Profiles250.ScreenOffDataMode.SOLO_4G
                        } else Profiles250.ScreenOffDataMode.APAGAR_DATOS
                    )
                )
            }
            ToggleRow(
                "Ignorar datos apagados mientras carga",
                "Enchufado no se tocan los datos.",
                soCfg.ignoreWhileCharging
            ) { on -> saveSoCfg(soCfg.copy(ignoreWhileCharging = on)) }
            PctSlider(
                "Espera antes de apagar datos",
                "Por si desbloqueas enseguida",
                soCfg.delaySeconds, 0..600, " s"
            ) { v -> saveSoCfg(soCfg.copy(delaySeconds = v)) }
            DividerLine()
            val sleepCfg = Profiles250.decodeRadioSleepConfig(prefs.radioSleepConfig)
            fun saveSleepCfg(cfg: Profiles250.RadioSleepConfig) {
                vm.editMods {
                    it.copy(
                        radioSleepConfig =
                            Profiles250.encodeRadioSleepConfig(cfg)
                    )
                }
            }
            val bluetoothPermission = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { }
            ToggleRow(
                "Radios al dormir",
                "Apaga las radios elegidas en el horario y las " +
                    "restaura a como estaban al despertar. Si enciendes " +
                    "algo a mano de noche, se respeta.",
                sleepCfg.enabled
            ) { on -> saveSleepCfg(sleepCfg.copy(enabled = on)) }
            ToggleRow(
                "Apagar Wi-Fi al dormir", null, sleepCfg.wifiOff
            ) { on -> saveSleepCfg(sleepCfg.copy(wifiOff = on)) }
            ToggleRow(
                "Apagar Bluetooth al dormir",
                "Leer su estado pide el permiso Bluetooth (solo lectura).",
                sleepCfg.bluetoothOff
            ) { on ->
                saveSleepCfg(sleepCfg.copy(bluetoothOff = on))
                if (on) {
                    bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                }
            }
            ToggleRow(
                "Apagar NFC al dormir",
                "Ojo: sin NFC no hay pagos con el teléfono de noche.",
                sleepCfg.nfcOff
            ) { on -> saveSleepCfg(sleepCfg.copy(nfcOff = on)) }
            ToggleRow(
                "Apagar datos al dormir",
                "Sin datos móviles en el horario; el Wi-Fi manda aparte.",
                sleepCfg.dataOff
            ) { on -> saveSleepCfg(sleepCfg.copy(dataOff = on)) }
            MinuteSlider("Dormir desde", sleepCfg.startMinute) { minute ->
                saveSleepCfg(sleepCfg.copy(startMinute = minute))
            }
            MinuteSlider("Despertar a las", sleepCfg.endMinute) { minute ->
                saveSleepCfg(sleepCfg.copy(endMinute = minute))
            }
            DayChips(sleepCfg.daysMask) { mask ->
                saveSleepCfg(sleepCfg.copy(daysMask = mask))
            }
            PctSlider(
                "Slot SIM para 5G", "0 es la primera SIM",
                prefs.radioSlot, 0..1, ""
            ) { v -> vm.editMods { it.copy(radioSlot = v) } }
        }

        // ---------- Ultra ahorro ----------
        ModsCard("Ultra ahorro propio") {
            val ultraCfg = Profiles250.decodeUltraConfig(prefs.ultraConfig)
            fun saveUltraCfg(cfg: Profiles250.UltraSavingConfig) {
                vm.editMods {
                    it.copy(ultraConfig = Profiles250.encodeUltraConfig(cfg))
                }
            }
            NoteText(
                "Hz acotados, resolución HD+, sincronización fuera, " +
                    "brillo bajo y límite de carga bajo, con foto de " +
                    "antes para volver tal cual. La parte HD+ se " +
                    "confirma en el teléfono o se dice que no se pudo."
            )
            PctSlider(
                "Tope de Hz", "Máximo en ultra ahorro",
                ultraCfg.hzCap, 10..120, " Hz"
            ) { v -> saveUltraCfg(ultraCfg.copy(hzCap = v)) }
            PctSlider(
                "Brillo", "Brillo fijo en ultra ahorro",
                ultraCfg.brightnessPct, 5..80
            ) { v -> saveUltraCfg(ultraCfg.copy(brightnessPct = v)) }
            PctSlider(
                "Límite de carga bajo", "Máximo cargando en ultra ahorro",
                ultraCfg.chargeLimitPct, 40..100
            ) { v ->
                saveUltraCfg(
                    ultraCfg.copy(
                        chargeLimitPct = v,
                        rechargePct = minOf(ultraCfg.rechargePct, v)
                    )
                )
            }
            ToggleRow(
                "Bajar resolución a HD+",
                "Vía wm con Shizuku; se restaura al salir.",
                ultraCfg.hdPlus
            ) { on -> saveUltraCfg(ultraCfg.copy(hdPlus = on)) }
            ToggleRow(
                "Sincronización fuera",
                "Correo y copias pueden llegar tarde.",
                ultraCfg.syncOff
            ) { on -> saveUltraCfg(ultraCfg.copy(syncOff = on)) }
            Spacer(Modifier.height(8.dp))
            if (prefs.ultraOn) {
                PrimaryButton("Salir del ultra ahorro") { vm.setModsUltra(false) }
            } else {
                PrimaryButton("Activar ultra ahorro") { vm.setModsUltra(true) }
            }
        }

        // ---------- Brillo por temperatura ----------
        ModsCard("Brillo por temperatura") {
            val cfg = Profiles250.decodeBrightnessTempConfig(
                prefs.brightnessTempConfig
            )
            fun saveCfg(c: Profiles250.BrightnessTempConfig) {
                vm.editMods {
                    it.copy(
                        brightnessTempConfig =
                            Profiles250.encodeBrightnessTempConfig(c)
                    )
                }
            }
            ToggleRow(
                "Bajar brillo si se calienta",
                "Al pasar el umbral baja el brillo y al enfriar " +
                    "(con histéresis) lo restaura. Nunca sube el brillo " +
                    "por calor. Necesita «Modificar ajustes del sistema».",
                cfg.enabled
            ) { on -> saveCfg(cfg.copy(enabled = on)) }
            if (!AppActions.canWriteSettings(context)) {
                NoteText(
                    "Falta el permiso «Modificar ajustes del sistema» " +
                        "para cambiar el brillo (también lo usan los perfiles)."
                )
                Spacer(Modifier.height(8.dp))
                SecondaryButton("Conceder permiso de brillo") {
                    AppActions.openWriteSettings(context)
                }
            }
            PctSlider(
                "Umbral", "Temperatura que baja el brillo",
                cfg.thresholdC.roundToInt(), 35..50, " °C"
            ) { v -> saveCfg(cfg.copy(thresholdC = v.toDouble())) }
            PctSlider(
                "Brillo reducido", "Tope al pasar el umbral",
                cfg.reducedPct, 5..80
            ) { v -> saveCfg(cfg.copy(reducedPct = v)) }
            PctSlider(
                "Umbral crítico", "Temperatura que baja más",
                cfg.criticalThresholdC.roundToInt(), 38..55, " °C"
            ) { v -> saveCfg(cfg.copy(criticalThresholdC = v.toDouble())) }
            PctSlider(
                "Brillo crítico", "Tope en crítico",
                cfg.criticalPct, 5..60
            ) { v -> saveCfg(cfg.copy(criticalPct = v)) }
            InfoRow(
                "Temperatura ahora",
                "${Calc.fmt1(state.battery.tempC)} °C · brillo " +
                    (Mods250.brightnessPct(context)?.let { "$it%" } ?: "sin leer")
            )
        }

        // ---------- Datos de noche ----------
        ModsCard("Aviso de datos de noche") {
            val cfg = Profiles250.decodeNightDataConfig(prefs.nightDataConfig)
            fun saveCfg(c: Profiles250.NightDataConfig) {
                vm.editMods {
                    it.copy(
                        nightDataConfig = Profiles250.encodeNightDataConfig(c)
                    )
                }
            }
            ToggleRow(
                "Avisar si una app gasta datos de noche",
                "Con el desglose del sistema por app (datos móviles, " +
                    "segundo plano). Necesita Acceso de uso. Una vez al día.",
                cfg.enabled
            ) { on -> saveCfg(cfg.copy(enabled = on)) }
            MinuteSlider("Noche desde", cfg.startMinute) { minute ->
                saveCfg(cfg.copy(startMinute = minute))
            }
            MinuteSlider("Noche hasta", cfg.endMinute) { minute ->
                saveCfg(cfg.copy(endMinute = minute))
            }
            PctSlider(
                "Mínimo para avisar", "Gasto en segundo plano en la ventana",
                (cfg.minBackgroundBytes / 1_000_000L).toInt(), 1..100, " MB"
            ) { v -> saveCfg(cfg.copy(minBackgroundBytes = v * 1_000_000L)) }
        }

        // ---------- Respaldo automático ----------
        ModsCard("Respaldo automático local") {
            NoteText(
                "Un archivo JSON tuyo (selector del sistema, SAF) con " +
                    "historial, perfiles Hz por app y ajustes de Mods. " +
                    "Sin cuenta y sin servidor: queda donde lo pongas. " +
                    "Cada respaldo reemplaza al anterior en ese archivo."
            )
            val backupLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/json")
            ) { uri ->
                if (uri != null) {
                    val persisted = runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                        true
                    }.getOrDefault(false)
                    vm.editMods {
                        it.copy(backupUri = uri.toString(), backupOn = true)
                    }
                    vm.modsAction {
                        if (persisted) {
                            "Archivo de respaldo elegido con permiso " +
                                "permanente. El respaldo automático quedó activado."
                        } else {
                            "Archivo elegido, pero Android no dio permiso " +
                                "permanente: puede dejar de funcionar al " +
                                "reiniciar; elige el archivo otra vez si falla."
                        }
                    }
                }
            }
            val restoreLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri -> if (uri != null) vm.restoreBackup(uri) }
            ToggleRow(
                "Respaldo automático",
                "Escribe el respaldo cuando venza el intervalo " +
                    "(al abrir la app o desde el monitor).",
                prefs.backupOn
            ) { on -> vm.editMods { it.copy(backupOn = on) } }
            ChipRow(
                listOf("Diario", "Semanal"),
                if (prefs.backupIntervalHours >= 24 * 7) "Semanal" else "Diario"
            ) { choice ->
                vm.editMods {
                    it.copy(
                        backupIntervalHours = if (choice == "Semanal") 24 * 7 else 24
                    )
                }
            }
            InfoRow(
                "Archivo",
                if (prefs.backupUri.isBlank()) "Sin elegir"
                else "Elegido (SAF)"
            )
            val lastBackup = remember(state.modsMessage) {
                Mods250.backupLastAt(context)
            }
            InfoRow(
                "Último respaldo",
                if (lastBackup > 0L) {
                    java.text.SimpleDateFormat(
                        "d MMM, h:mm a", java.util.Locale("es")
                    ).format(java.util.Date(lastBackup))
                } else "Nunca"
            )
            Mods250.backupLastResult(context)?.let {
                NoteText("Último resultado: $it")
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Elegir archivo") {
                    backupLauncher.launch("baterion-respaldo.json")
                }
                SecondaryButton("Respaldar ahora") { vm.runBackupNow() }
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Restaurar desde un respaldo") {
                restoreLauncher.launch(arrayOf("application/json", "*/*"))
            }
        }

        // ---------- Estadísticas anónimas ----------
        ModsCard("Estadísticas anónimas") {
            ToggleRow(
                "Compartir estadísticas anónimas",
                "Apagado por defecto y mismo interruptor que la " +
                    "comunidad. Si lo activas se envía solo modelo, " +
                    "drenaje nocturno, salud, banda de Hz y límite de " +
                    "carga, sin identificadores. El servidor guarda " +
                    "solo agregados por modelo: un aporte no se puede " +
                    "borrar después porque ya es parte de una suma.",
                prefs.communityOn
            ) { vm.setCommunity(it) }
            PctSlider(
                "Cada cuántos días", "Intervalo de envío si sigue activo",
                prefs.statsIntervalDays, 1..30, " días"
            ) { v -> vm.editMods { it.copy(statsIntervalDays = v) } }
            val lastStats = remember(state.modsMessage) {
                Mods250.statsLastAt(context)
            }
            InfoRow(
                "Último envío",
                if (lastStats > 0L) {
                    java.text.SimpleDateFormat(
                        "d MMM, h:mm a", java.util.Locale("es")
                    ).format(java.util.Date(lastStats))
                } else "Nunca"
            )
            Spacer(Modifier.height(8.dp))
            PrimaryButton("Enviar y comparar ahora") { vm.submitStatsNow() }
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Panel público de agregados (solo modelos con 5 o más " +
                    "aportes): baterion.perezsystems.com/estadisticas.php"
            )
            DividerLine()
            NoteText(
                "Privacidad: internet solo para comprobar " +
                    "actualizaciones, descargar la que aceptes y, si " +
                    "activas este interruptor, enviar el resumen " +
                    "anónimo de arriba. El respaldo es un archivo " +
                    "local tuyo. Sin cuentas, sin anuncios ni rastreo."
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}
