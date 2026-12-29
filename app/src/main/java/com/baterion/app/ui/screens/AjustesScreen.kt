package com.baterion.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baterion.app.data.AppActions
import com.baterion.app.domain.Calc
import com.baterion.app.domain.Features266B
import com.baterion.app.domain.SettingsSearch
import com.baterion.app.domain.StatusBarIcons266
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import com.baterion.app.ui.components.BCard
import com.baterion.app.ui.components.DividerLine
import com.baterion.app.ui.components.InfoRow
import com.baterion.app.ui.components.LogoMark
import com.baterion.app.ui.components.NoteText
import com.baterion.app.ui.components.PrimaryButton
import com.baterion.app.ui.components.ProgressBar
import com.baterion.app.ui.components.ScreenTitle
import com.baterion.app.ui.components.SecondaryButton
import com.baterion.app.ui.components.SectionTitle
import com.baterion.app.ui.components.UpdateChanges
import com.baterion.app.ui.components.SliderRow
import com.baterion.app.ui.components.ToggleRow
import com.baterion.app.ui.components.QuestionHeader
import com.baterion.app.ui.components.MeaningText
import com.baterion.app.ui.components.VerMasSection
import com.baterion.app.ui.components.GroupTitle
import com.baterion.app.ui.theme.LocalPalette
import com.baterion.app.ui.theme.ThemeMode
import com.baterion.app.viewmodel.MainViewModel
import com.baterion.app.viewmodel.UiState
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Fila seleccionable con check (tema e idioma). */
@Composable
private fun SelectableRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) p.primarySoft else p.surfaceAlt)
            .border(1.dp, if (selected) p.primary else p.border, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            color = p.text,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = "Seleccionado",
                tint = p.primary,
                modifier = Modifier.size(20.dp)
            )
        } else {
            Spacer(Modifier.width(20.dp))
        }
    }
}

@Composable
fun AjustesScreen(
    state: UiState, vm: MainViewModel,
    onOpenMods: () -> Unit = {}, onOpenTutorial: () -> Unit = {},
    onOpenTab: (Int) -> Unit = {}
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val prefs = state.prefs
    val battery = state.battery
    val phone = state.phone

    // Buscador (2.6.4): filtra funciones reales sin acentos y cada
    // resultado lleva a su tarjeta (scroll) o a Mods/Tutorial/pestaña.
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var infoExpanded271 by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    // Posición Y de cada tarjeta dentro de la columna con scroll.
    val sectionPositions = remember { mutableMapOf<String, Int>() }
    fun sectionModifier(section: String) = Modifier.onGloballyPositioned {
        sectionPositions[section] = it.positionInParent().y.toInt()
    }
    fun openEntry(entry: SettingsSearch.Entry) {
        when (entry.destination) {
            SettingsSearch.Destination.AJUSTES -> {
                if (entry.section in listOf("info_bateria", "temperatura_telefono", "telefono")) {
                    infoExpanded271 = true
                }
                entry.section?.let { sectionPositions[it] }?.let { y ->
                    scope.launch {
                        scrollState.animateScrollTo((y - 12).coerceAtLeast(0))
                    }
                }
            }
            SettingsSearch.Destination.MODS -> onOpenMods()
            SettingsSearch.Destination.TUTORIAL -> onOpenTutorial()
            SettingsSearch.Destination.SALUD -> onOpenTab(0)
            SettingsSearch.Destination.CARGANDO -> onOpenTab(1)
            SettingsSearch.Destination.DRENAJE -> onOpenTab(2)
            SettingsSearch.Destination.USO -> onOpenTab(3)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 104.dp)
    ) {
        QuestionHeader("Ajustes", "Ajustes", "Busca lo que necesitas, sin recorrer toda la lista.")
        // ---------- Buscador de funciones (2.6.4) ----------
        BCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                shape = RoundedCornerShape(999.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = p.surfaceAlt,
                    unfocusedContainerColor = p.surfaceAlt,
                    focusedBorderColor = p.primary,
                    unfocusedBorderColor = p.border,
                    focusedTextColor = p.text,
                    unfocusedTextColor = p.text,
                    cursorColor = p.primary
                ),
                placeholder = {
                    Text(
                        "Busca: límite, noche, aviso, tema…",
                        maxLines = 1, softWrap = false
                    )
                },
                leadingIcon = {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = "Buscar",
                        tint = p.textSecondary
                    )
                },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Limpiar búsqueda",
                                tint = p.textSecondary
                            )
                        }
                    }
                } else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().height(56.dp)
            )
            if (searchQuery.isBlank()) {
                // Vista previa: solo el buscador, sin texto extra.
            } else {
                val results = SettingsSearch.search(searchQuery)
                Spacer(Modifier.height(10.dp))
                if (results.isEmpty()) {
                    MeaningText("No encontré eso.")
                    NoteText("Prueba con «carga», «noche» o «aviso».")
                } else {
                    results.forEach { entry ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(p.surfaceAlt)
                                .border(1.dp, p.border, RoundedCornerShape(16.dp))
                                .clickable { openEntry(entry) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    entry.title, color = p.text,
                                    fontSize = 15.sp, fontWeight = FontWeight.Bold
                                )
                                Text(
                                    entry.detail, color = p.textSecondary,
                                    fontSize = 13.sp, lineHeight = 18.sp
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                entry.destination.label, color = p.primary,
                                fontSize = 12.5.sp, fontWeight = FontWeight.Bold
                            )
                            Icon(
                                Icons.Filled.ChevronRight,
                                contentDescription = "Ir a ${entry.title}",
                                tint = p.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        GroupTitle("Avisos")
        // ---------- Monitor de batería ----------
        BCard(sectionModifier("monitor")) {
            SectionTitle("Monitor de batería")
            ToggleRow(
                title = "Monitor activado",
                detail = "Registra el nivel, el tiempo de pantalla encendida y apagada, " +
                    "las cargas y la temperatura para medir el drenaje, las sesiones y la " +
                    "salud real. Todo queda guardado solo en este teléfono; la única " +
                    "conexión de la app es comprobar si hay una actualización.",
                checked = prefs.monitorOn,
                onChange = { vm.setMonitor(it) }
            )
            Spacer(Modifier.height(8.dp))
            NoteText("Así se ve la notificación permanente del monitor:")
            Spacer(Modifier.height(8.dp))
            // Representación de la notificación permanente.
            val session = state.session
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.surfaceAlt)
                    .border(1.dp, p.border, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LogoMark(40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    if (session != null) {
                        Text(
                            "${battery.plugged} · ${Calc.fmtDuration(session.totalMin)} " +
                                "desde las ${Calc.fmtTime(session.unplugTime)}",
                            color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Pantalla encendida ${Calc.fmtDuration(session.screenOnMin)} · " +
                                "${session.usedPercent}% usado desde que se desconectó",
                            color = p.textSecondary, fontSize = 13.sp
                        )
                    } else {
                        Text(
                            "${battery.plugged} · ${battery.level}% · ${battery.status}",
                            color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Al desconectar el cargador mostrará el tiempo de pantalla " +
                                "encendida y el % usado desde la desconexión.",
                            color = p.textSecondary, fontSize = 13.sp
                        )
                    }
                }
            }
            ToggleRow(
                title = "Ocultar notificación",
                detail = "La notificación permanente deja de verse. El registro continúa " +
                    "si el monitor sigue activado.",
                checked = prefs.hideNotification,
                onChange = { vm.setHideNotification(it) }
            )
            DividerLine()
            NoteText(
                "En Samsung, para que el sistema no detenga el monitor, pon Baterion " +
                    "«Sin restricciones»: Ajustes del teléfono → Aplicaciones → Baterion → " +
                    "Batería → Sin restricciones."
            )
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Abrir info de la app") {
                AppActions.openAppInfo(context, context.packageName)
            }
        }

        Spacer(Modifier.height(12.dp))

        LiveNotificationCard(state, vm)
        Spacer(Modifier.height(12.dp))

        // ---------- Alertas ----------
        BCard(sectionModifier("alertas")) {
            SectionTitle("Alertas")
            ToggleRow(
                title = "Alerta de carga",
                detail = "Te avisa en el teléfono y en el reloj al llegar al " +
                    "porcentaje elegido mientras carga. Baterion avisa, no corta " +
                    "la carga: el corte lo hace la protección de batería de Samsung.",
                checked = prefs.chargeAlertOn,
                onChange = { vm.setChargeAlert(it, prefs.chargeAlertPct) }
            )
            SliderRow(
                title = "Avisar al llegar a",
                detail = "Porcentaje de carga en el que suena la alerta.",
                value = prefs.chargeAlertPct.toFloat(),
                range = 50f..100f,
                valueLabel = "${prefs.chargeAlertPct}%",
                onChange = { vm.setChargeAlert(prefs.chargeAlertOn, it.roundToInt()) }
            )
            DividerLine()
            ToggleRow(
                title = "Alerta de temperatura",
                detail = "Te avisa si la batería se calienta más de lo elegido.",
                checked = prefs.tempAlertOn,
                onChange = { vm.setTempAlert(it, prefs.tempAlertC) }
            )
            SliderRow(
                title = "Avisar a partir de",
                detail = "Temperatura de la batería en la que suena la alerta.",
                value = prefs.tempAlertC.toFloat(),
                range = 35f..50f,
                valueLabel = "${prefs.tempAlertC} °C",
                onChange = { vm.setTempAlert(prefs.tempAlertOn, it.roundToInt()) }
            )
            DividerLine()
            ToggleRow(
                title = "Aviso de calor al cargar",
                detail = "Si cargando pasa de 40 °C, te avisa una vez por " +
                    "carga: quita el cover o prueba otro cargador/cable.",
                checked = prefs.heatChargeAlertOn,
                onChange = { vm.setHeatChargeAlert(it) }
            )
            DividerLine()
            ToggleRow(
                title = "Detector de cable malo",
                detail = "Si la carga se corta y vuelve varias veces en " +
                    "pocos minutos, te avisa: cable o puerto. Una vez " +
                    "por episodio.",
                checked = prefs.cableAlertOn,
                onChange = { vm.setCableAlert(it) }
            )
            ToggleRow(
                title = "Resumen semanal",
                detail = "Drenaje nocturno promedio, salud real y ciclos " +
                    "de la semana, en una notificación.",
                checked = prefs.weeklySummaryOn,
                onChange = {
                    vm.setWeeklySummary(it, prefs.weeklySummaryDay, prefs.weeklySummaryHour)
                }
            )
            SliderRow(
                title = "Día del resumen",
                detail = "1 = domingo, 2 = lunes, 3 = martes, 4 = miércoles, " +
                    "5 = jueves, 6 = viernes, 7 = sábado.",
                value = prefs.weeklySummaryDay.toFloat(),
                range = 1f..7f,
                valueLabel = listOf(
                    "", "Domingo", "Lunes", "Martes", "Miércoles",
                    "Jueves", "Viernes", "Sábado"
                )[prefs.weeklySummaryDay.coerceIn(1, 7)],
                onChange = {
                    vm.setWeeklySummary(
                        prefs.weeklySummaryOn, it.roundToInt(), prefs.weeklySummaryHour
                    )
                }
            )
            SliderRow(
                title = "Hora del resumen semanal",
                detail = "A partir de esta hora ese día.",
                value = prefs.weeklySummaryHour.toFloat(),
                range = 0f..23f,
                valueLabel = "${prefs.weeklySummaryHour}:00",
                onChange = {
                    vm.setWeeklySummary(
                        prefs.weeklySummaryOn, prefs.weeklySummaryDay, it.roundToInt()
                    )
                }
            )
            ToggleRow(
                title = "Modo bolsillo",
                detail = "Si la pantalla sigue encendida y tapada más de " +
                    "un minuto (bolsillo o bolso), te avisa. Usa el sensor " +
                    "de proximidad, de bajo consumo, solo con el monitor activo.",
                checked = prefs.pocketModeOn,
                onChange = { vm.setPocketMode(it) }
            )
        }

        Spacer(Modifier.height(12.dp))

        // ---------- Consumo nocturno ----------
        BCard(sectionModifier("consumo_nocturno")) {
            SectionTitle("Consumo nocturno")
            ToggleRow(
                title = "Detectar consumo nocturno",
                detail = "Mide cuánto baja la batería mientras duermes, sin cargar, " +
                    "para detectar drenaje en reposo.",
                checked = prefs.nightDetectOn,
                onChange = { vm.setNightDetect(it) }
            )
            ToggleRow(
                title = "Resumen de la mañana",
                detail = "Una vez por noche: cuánto bajó, a qué ritmo por hora " +
                    "y el veredicto. Llega al primer desbloqueo tras la noche " +
                    "o a la hora elegida, lo que pase primero.",
                checked = prefs.morningSummaryOn,
                onChange = { vm.setMorningSummary(it) }
            )
            SliderRow(
                title = "Hora del resumen",
                detail = "Si aún no desbloqueaste a esta hora, el resumen " +
                    "llega como notificación.",
                value = prefs.morningSummaryHour.toFloat(),
                range = 5f..11f,
                valueLabel = "${prefs.morningSummaryHour}:00",
                onChange = { vm.setMorningSummaryHour(it.roundToInt()) }
            )
            DividerLine()
            ToggleRow(
                title = "Alerta de drenaje anormal",
                detail = "Si con la pantalla apagada el drenaje supera " +
                    "1,5 %/h sostenido, te avisa con la app sospechosa según " +
                    "su tiempo en segundo plano (estimación basada en " +
                    "tiempo de uso). Una vez por episodio, sin bucle.",
                checked = prefs.abnormalDrainAlertOn,
                onChange = { vm.setAbnormalDrainAlert(it) }
            )
        }

        Spacer(Modifier.height(12.dp))

        GroupTitle("Sueño profundo")
        // ---------- Mods 2.5.0 ----------
        BCard(sectionModifier("mods")) {
            SectionTitle("Mods")
            NoteText(
                "Hz por app y AOD, doze rápido, horarios múltiples de " +
                    "límite, perfiles Casa/Trabajo/Juego/Viaje, radios " +
                    "al dormir, ultra ahorro, respaldo automático y más. " +
                    "Todo apagado por defecto salvo el interruptor maestro."
            )
            Spacer(Modifier.height(10.dp))
            PrimaryButton("Abrir Mods") { onOpenMods() }
        }

        Spacer(Modifier.height(12.dp))

        // ---------- Apps gastonas (2.8.1: visible en Ajustes) ----------
        BCard(sectionModifier("apps_gastonas")) {
            SectionTitle("Apps gastonas en segundo plano")
            InfoRow(
                "Estado",
                if (prefs.appWatcherOn) "Activado" else "Apagado"
            )
            NoteText(
                "Si una app consume mucho en segundo plano, Baterion " +
                    "la desactiva en segundo plano hasta que se calme " +
                    "y la reactiva sola cuando ya no consume (o al " +
                    "abrirla). La tarjeta completa, con umbrales, " +
                    "registro y lista blanca, está en Drenaje → " +
                    "Resumen, arriba del todo."
            )
            Spacer(Modifier.height(10.dp))
            PrimaryButton("Abrir en Drenaje") { onOpenTab(2) }
        }

        Spacer(Modifier.height(12.dp))

        // ---------- Modo avanzado ----------
        BCard(sectionModifier("modo_avanzado")) {
            SectionTitle("Modo avanzado (opcional)")
            NoteText(
                "Android no deja que una app normal vea las estadísticas reales de " +
                    "consumo por app ni los wakelocks (qué mantiene el teléfono " +
                    "despierto con la pantalla apagada). Esos datos requieren un " +
                    "permiso único que se concede una sola vez, vía Wireless " +
                    "Debugging (depuración inalámbrica) o con la app Shizuku. " +
                    "También sirve para limitar la carga a tu gusto y el " +
                    "modo de paso en la pestaña Cargando."
            )
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Sin ese permiso no hay datos avanzados, y Baterion no los inventa ni " +
                    "los finge: esa parte simplemente queda sin datos. Activar esta " +
                    "opción no concede el permiso por sí sola. Como todo en Baterion, " +
                    "se trabaja solo en este teléfono y nunca se envía nada."
            )
            Spacer(Modifier.height(8.dp))
            InfoRow(
                "Shizuku en este teléfono",
                if (state.shizukuInstalled) "Instalado" else "No instalado",
                valueColor = if (state.shizukuInstalled) p.ok else p.textSecondary
            )
            if (!state.shizukuInstalled) {
                NoteText(
                    "Shizuku no está instalado. Sin Shizuku (o sin el permiso vía " +
                        "Wireless Debugging) el modo avanzado no puede leer esas " +
                        "estadísticas."
                )
            } else {
                NoteText(
                    "Shizuku está instalado; aun así hace falta autorizar el permiso " +
                        "para que haya datos avanzados."
                )
            }
            ToggleRow(
                title = "Activar modo avanzado",
                detail = "Solo tendrá datos si el permiso único está concedido vía " +
                    "Wireless Debugging o Shizuku.",
                checked = prefs.advancedOn,
                onChange = { vm.setAdvanced(it) }
            )
        }

        Spacer(Modifier.height(12.dp))

        // ---------- Acceso al uso ----------
        BCard(sectionModifier("acceso_uso")) {
            SectionTitle("Acceso al uso")
            InfoRow(
                "Estado",
                if (state.usageAccess) "Concedido" else "No concedido",
                valueColor = if (state.usageAccess) p.ok else p.danger
            )
            NoteText(
                "Con este permiso Android deja ver cuánto tiempo usas cada app, y con " +
                    "eso Baterion estima qué apps consumen más. Es una estimación por " +
                    "tiempo de uso: Android no expone el consumo exacto por app. Los " +
                    "datos se leen y se quedan en este teléfono y nunca se envían."
            )
            Spacer(Modifier.height(10.dp))
            if (state.usageAccess) {
                SecondaryButton("Revisar acceso al uso") {
                    AppActions.openUsageAccess(context)
                }
            } else {
                PrimaryButton("Conceder acceso al uso") {
                    AppActions.openUsageAccess(context)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        GroupTitle("Pantalla y apariencia")
        // ---------- Tema ----------
        BCard(sectionModifier("tema")) {
            SectionTitle("Tema")
            ThemeMode.entries.forEach { mode ->
                SelectableRow(
                    label = mode.label,
                    selected = prefs.themeMode == mode,
                    onClick = { vm.setTheme(mode) }
                )
                Spacer(Modifier.height(8.dp))
            }
            NoteText(
                "El negro AMOLED usa negro puro: en pantallas OLED/AMOLED esos píxeles " +
                    "se apagan y ahorra batería. En pantallas LCD el ahorro es mínimo."
            )
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Liquid Glass usa tarjetas de cristal y menú esmerilado, con desenfoque " +
                    "real del fondo en tarjetas y menú. El desenfoque necesita " +
                    "Android 12 o más nuevo; en versiones anteriores se ve " +
                    "translúcido sin desenfoque."
            )
        }

        Spacer(Modifier.height(12.dp))

        // ---------- Idioma ----------
        BCard(sectionModifier("idioma")) {
            SectionTitle("Idioma")
            InfoRow("Idioma actual", prefs.language)
            Spacer(Modifier.height(4.dp))
            listOf("Idioma del teléfono", "Español").forEach { lang ->
                SelectableRow(
                    label = lang,
                    selected = prefs.language == lang,
                    onClick = { vm.setLanguage(lang) }
                )
                Spacer(Modifier.height(8.dp))
            }
            DividerLine()
            NoteText(
                "Repetir la configuración vuelve a mostrar el asistente inicial. " +
                    "No borra tus registros ni tu historial."
            )
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Repetir configuración") { vm.repeatSetup() }
        }

        Spacer(Modifier.height(12.dp))

        // ---------- Widget ----------
        BCard(sectionModifier("widget")) {
            SectionTitle("Widget")
            NoteText(
                "1. Mantén pulsada la pantalla de inicio.\n" +
                    "2. Toca «Widgets».\n" +
                    "3. Busca Baterion y arrastra el widget a la pantalla de inicio."
            )
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Hay dos widgets en cristal: el completo (nivel, drenaje " +
                    "de anoche y salud real) y «Baterion Carga» (nivel, " +
                    "límite vigente, modo de paso y tiempo hasta el " +
                    "límite). Al tocarlos se abre Baterion. También " +
                    "puedes añadir los tiles «Límite de carga» y «Modo " +
                    "de paso» a tus ajustes rápidos."
            )
        }

        Spacer(Modifier.height(12.dp))

        GroupTitle("Datos")
        // ---------- Actualizaciones ----------
        BCard(sectionModifier("actualizaciones")) {
            SectionTitle("Actualizaciones")
            InfoRow(
                "Versión instalada",
                if (state.installedVersionName.isNotBlank())
                    "Baterion ${state.installedVersionName}" else "Baterion"
            )
            val update = state.update
            if (update != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Hay una versión nueva: Baterion ${update.versionName}",
                    color = p.primary, fontSize = 15.sp, fontWeight = FontWeight.Bold
                )
                if (update.changes.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    NoteText("Novedades de esta versión:")
                    Spacer(Modifier.height(4.dp))
                    UpdateChanges(update.changes, maxHeight = 260.dp)
                } else if (update.notes.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    NoteText(update.notes)
                }
                Spacer(Modifier.height(10.dp))
                if (state.downloadingUpdate) {
                    ProgressBar(
                        if (state.updateProgress >= 0)
                            state.updateProgress / 100f else 0f
                    )
                    Spacer(Modifier.height(6.dp))
                    NoteText(
                        if (state.updateProgress >= 0)
                            "Descargando dentro de la app… ${state.updateProgress}%"
                        else "Descargando dentro de la app…"
                    )
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton("Cancelar descarga") {
                        vm.cancelUpdateDownload()
                    }
                } else if (state.needsInstallPermission) {
                    NoteText(
                        "La actualización ya está descargada. Android pide " +
                            "permitir que Baterion instale apps: actívalo y " +
                            "vuelve aquí para instalarla."
                    )
                    Spacer(Modifier.height(8.dp))
                    PrimaryButton("Permitir en Ajustes") {
                        AppActions.openUnknownSourcesSettings(context)
                    }
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton("Ya lo permití, instalar") {
                        vm.installDownloadedUpdate()
                    }
                } else {
                    PrimaryButton(
                        when {
                            state.downloadedApkPath != null ->
                                "Instalar actualización"
                            state.updateDownloadError != null ->
                                "Reintentar actualización"
                            else -> "Actualizar ahora"
                        }
                    ) {
                        if (state.downloadedApkPath != null)
                            vm.installDownloadedUpdate()
                        else vm.startUpdateDownload()
                    }
                }
                state.updateDownloadError?.let { err ->
                    Spacer(Modifier.height(8.dp))
                    NoteText(err)
                }
                Spacer(Modifier.height(8.dp))
            }
            ToggleRow(
                title = "Avisarme de actualizaciones",
                detail = "Notificación cuando haya una versión nueva y no " +
                    "estés en la app. Dentro de la app el aviso sale solo.",
                checked = prefs.updateNotifyOn,
                onChange = { vm.setUpdateNotify(it) }
            )
            Spacer(Modifier.height(8.dp))
            SecondaryButton(
                if (state.checkingUpdate) "Buscando…" else "Buscar actualización",
                enabled = !state.checkingUpdate
            ) { vm.checkUpdate(manual = true) }
            state.updateMessage?.let { msg ->
                Spacer(Modifier.height(8.dp))
                NoteText(msg)
            }
            // Diagnóstico honesto (2.1.4): él mismo puede verificar que
            // Baterion comprueba y cuándo fue la última vez.
            Spacer(Modifier.height(8.dp))
            NoteText(
                if (state.lastUpdateCheckAt > 0L)
                    "Última comprobación: " +
                        java.text.SimpleDateFormat(
                            "d MMM, h:mm a", java.util.Locale("es")
                        ).format(java.util.Date(state.lastUpdateCheckAt)) +
                        " · " + state.lastUpdateCheckResult + "."
                else "Última comprobación: todavía ninguna en esta versión."
            )
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Baterion comprueba si hay una versión nueva al abrir la app, " +
                    "cada minuto mientras la usas y desde el " +
                    "monitor cada minuto para avisarte fuera de " +
                    "la app (con una comprobación de respaldo cada unos " +
                    "15 minutos) y al salir " +
                    "si viste el aviso y no actualizaste, leyendo un archivo " +
                    "pequeño en la web " +
                    "oficial (baterion.perezsystems.com) y, si aceptas " +
                    "actualizar, descarga el APK nuevo dentro de la propia app. " +
                    "Internet solo para eso y, si activas la comunidad/" +
                    "estadísticas anónimas (apagadas por defecto), enviar " +
                    "modelo + drenaje nocturno + salud + banda de Hz + " +
                    "límite sin identificadores. El respaldo automático " +
                    "es un archivo local tuyo. Sin cuentas ni rastreo. " +
                    "Todo lo demás se " +
                    "mide y se guarda solo en tu teléfono."
            )
        }

        // ---------- Enviar comentarios / diagnóstico ----------
        BCard(sectionModifier("diagnostico")) {
            SectionTitle("Enviar comentarios / diagnóstico")
            NoteText(
                "La app no envía nada por su cuenta (internet solo para " +
                    "actualizaciones y, si lo activas, la comunidad/" +
                    "estadísticas anónimas). El diagnóstico se prepara en este " +
                    "teléfono y se comparte " +
                    "con el selector del sistema: tú eliges por dónde enviarlo. " +
                    "Incluye solo datos de batería y del teléfono (modelo, Android, " +
                    "nivel, salud, temperatura y drenaje en reposo), nada personal."
            )
            Spacer(Modifier.height(10.dp))
            PrimaryButton("Compartir diagnóstico") { vm.shareDiagnostic() }
        }

        Spacer(Modifier.height(12.dp))

        // ---------- Tutorial 2.6.0 ----------
        BCard(sectionModifier("tutorial")) {
            SectionTitle("Tutorial")
            NoteText(
                "Cómo usar Baterion, tema por tema: salud, carga, " +
                    "drenaje, uso, Mods, Shizuku, respaldo y más. " +
                    "Queda guardado aquí para repetirlo cuando quieras."
            )
            Spacer(Modifier.height(10.dp))
            PrimaryButton("Abrir tutorial") { onOpenTutorial() }
        }

        Spacer(Modifier.height(12.dp))

        VerMasSection(
            "Información de la batería y el teléfono",
            "Nivel, contador, ciclos, voltaje, temperatura y modelo. Nada se quitó.",
            expandedState = infoExpanded271,
            onExpandedChange = { infoExpanded271 = it }
        ) {
        // ---------- Info de la batería ----------
        BCard(sectionModifier("info_bateria")) {
            SectionTitle("Info de la batería")
            InfoRow("Nivel", "${battery.level}%")
            InfoRow("Estado", battery.status)
            InfoRow("Indicador de salud", battery.health)
            InfoRow("Tecnología", battery.technology)
            InfoRow(
                "Contador de carga",
                battery.chargeCounterMah?.let { "${Calc.fmtInt(it)} mAh" }
                    ?: "No disponible en este teléfono"
            )
            InfoRow("Capacidad original", "${Calc.fmtInt(prefs.capacityMah)} mAh")
            InfoRow(
                "Ciclos contados por la app",
                buildString {
                    append("${Calc.fmt1(prefs.cyclesCounted)} ciclos")
                    if (prefs.cyclesSince > 0) {
                        append(" · desde ${Calc.fmtDateTime(prefs.cyclesSince)}")
                    }
                }
            )
            NoteText(
                "Un ciclo es usar el 100% de la batería acumulado: por ejemplo, bajar " +
                    "del 100% al 50% dos veces suma 1 ciclo. Baterion los cuenta desde " +
                    "que empezó a registrar en este teléfono, no desde que el teléfono " +
                    "era nuevo."
            )
            Spacer(Modifier.height(4.dp))
            InfoRow("Voltaje", "${Calc.fmt2(battery.voltageV)} V")
            InfoRow("Temperatura", "${Calc.fmt1(battery.tempC)} °C")
            InfoRow(
                "Corriente",
                battery.currentMa?.let { "${Calc.fmtInt(it)} mA" }
                    ?: "No disponible en este teléfono"
            )
            InfoRow("Tipo de batería", "Una celda (detectada)")
            InfoRow("Fuente", battery.plugged)
        }

        Spacer(Modifier.height(12.dp))

        // ---------- Temperatura del teléfono ----------
        BCard(sectionModifier("temperatura_telefono")) {
            SectionTitle("Temperatura del teléfono")
            InfoRow("Batería", "${Calc.fmt1(battery.tempC)} °C")
            InfoRow(
                "Procesador (CPU)",
                phone?.cpuTempC?.let { "${Calc.fmt1(it)} °C" }
                    ?: "No disponible en este teléfono"
            )
            InfoRow(
                "Nivel de calor",
                phone?.thermalStatus ?: "No disponible en este teléfono"
            )
            InfoRow(
                "Margen antes de ralentizarse",
                phone?.thermalHeadroomPercent?.let { "$it%" } ?: "No disponible"
            )
            NoteText(
                "No todos los teléfonos exponen la temperatura del procesador a las " +
                    "apps. Cuando no está disponible, Baterion lo dice así y no inventa " +
                    "un número; el nivel de calor es el que reporta Android."
            )
        }

        Spacer(Modifier.height(12.dp))

        // ---------- Teléfono ----------
        BCard(sectionModifier("telefono")) {
            SectionTitle("Teléfono")
            if (phone == null) {
                NoteText("No se pudo leer la información del teléfono todavía.")
            } else {
                InfoRow("Nombre", phone.name)
                InfoRow("Modelo", phone.model)
                InfoRow("Android", phone.androidVersion)
                InfoRow("SDK", phone.sdk.toString())
                InfoRow("Compilación", phone.build)
            }
        }

        Spacer(Modifier.height(12.dp))

        }
        // ---------- Apoya el proyecto ----------
        BCard(sectionModifier("apoya")) {
            SectionTitle("Apoya el proyecto")
            NoteText(
                "Si Baterion te sirve, puedes apoyar su desarrollo con una donación. " +
                    "El botón abre GitHub Sponsors en tu navegador."
            )
            Spacer(Modifier.height(10.dp))
            PrimaryButton("Donar proyecto") { AppActions.openDonate(context) }
            Spacer(Modifier.height(8.dp))
            NoteText(AppActions.SPONSORS_URL)
        }

        Spacer(Modifier.height(12.dp))

        Spacer(Modifier.height(20.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                if (state.installedVersionName.isNotBlank())
                    "Baterion ${state.installedVersionName} · Hecho por Perez Systems"
                else "Baterion · Hecho por Perez Systems",
                color = p.textSecondary, fontSize = 13.sp
            )
        }

        // ---------- Novedades 2.6.6 (10 funciones) ----------
        LaunchedEffect(Unit) { vm.load266() }
        val backup266Launcher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                }
                vm.edit266 {
                    it.copy(backupUri = uri.toString(), backupOn = true)
                }
            }
        }
        val guided266 = Features266B.decodeGuidedState(prefs.guidedDrainState)
        val before266 = Features266B.decodeMeasurement(
            prefs.drainBeforeMeasurement
        )
        val after266 = Features266B.decodeMeasurement(
            prefs.drainAfterMeasurement
        )
        Features266Cards(
            state = Features266State(
                statusBarIcons = Features266StatusBarIconsState(
                    icons = StatusBarIcons266.Icon.entries.map { icon ->
                        Features266StatusIcon(
                            id = icon.name, label = icon.label,
                            visible = state.icons266?.hidden
                                ?.contains(icon) != true,
                            detail = icon.caution
                        )
                    },
                    message = state.icons266Message
                        ?: state.icons266?.let {
                            if (it.shizukuReady) {
                                "Shizuku listo. Mira tu barra tras cambiar."
                            } else {
                                "Hace falta Shizuku activo y autorizado."
                            }
                        }
                ),
                dndNight = Features266DndNightState(
                    on = prefs.dndNightOn,
                    startHour = prefs.dndNightStartMinute / 60,
                    startMinute = prefs.dndNightStartMinute % 60,
                    endHour = prefs.dndNightEndMinute / 60,
                    endMinute = prefs.dndNightEndMinute % 60,
                    accessGranted = com.baterion.app.data
                        .Features266AData.dndAccessGranted(context),
                    activeNow = com.baterion.app.data.Features260Data
                        .isDndOn(context)
                ),
                wakeups = Features266WakeupsState(
                    periodLabel = "Desde la última carga / 24 h",
                    totalWakeups = state.wake266?.suspects?.size,
                    topApps = state.wake266?.suspects?.map {
                        Features266WakeupApp(
                            it.label, it.awakeMinutes.toInt(), it.text
                        )
                    } ?: emptyList(),
                    hasUsageAccess = state.usageAccess,
                    message = state.wake266?.detail
                        ?: "Toca actualizar para mirar quién despierta."
                ),
                chargeHistory = state.dayHistory266
                    .filter { it.hasData && it.chargeSessions > 0 }
                    .map {
                        Features266ChargePoint(
                            it.dayStartMs, it.firstLevel ?: 0,
                            it.maxChargeToLevel ?: it.lastLevel ?: 0,
                            it.maxTempC, it.avgSessionMaxWatts
                        )
                    },
                slowCharger = Features266SlowChargerState(
                    on = prefs.slowChargeAlertOn,
                    thresholdWatts = prefs.slowChargeThresholdW,
                    currentWatts = battery.currentMa?.let { kotlin.math.abs(it) * battery.voltageV / 1000.0 },
                    pluggedIn = battery.pluggedIn,
                    levelPct = battery.level,
                    message = "Compara con tu mejor carga comparable."
                ),
                healthLimitWidget = Features266HealthLimitWidgetState(
                    healthPercent = state.health.realPercent,
                    limitPct = state.effectiveLimitPct,
                    levelPct = battery.level
                ),
                backupSaf = Features266BackupSafState(
                    on = prefs.backupOn,
                    fileLabel = if (prefs.backupUri.isBlank()) null
                        else "Archivo elegido (SAF)",
                    intervalHours = prefs.backupIntervalHours,
                    lastBackupLabel = com.baterion.app.data.Mods250
                        .backupLastResult(context),
                    message = state.features266Message
                ),
                drainTest = Features266DrainTestState(
                    running = guided266?.running == true,
                    elapsedMinutes = guided266?.let {
                        (System.currentTimeMillis() - it.startedAtMs) / 60000L
                    } ?: 0L,
                    startLevel = guided266?.startLevel,
                    currentLevel = battery.level,
                    resultPerHour = after266?.perHour ?: before266?.perHour,
                    message = when {
                        before266 != null && after266 != null ->
                            Features266B.compareGuided(
                                before266, after266
                            ).message
                        before266 != null ->
                            "Antes guardado. Haz la prueba «después»."
                        else -> state.features266Message
                    }
                ),
                quickHealth = Features266QuickHealthState(
                    healthPercent = state.health.realPercent,
                    realMah = state.health.realMah,
                    capacityMah = prefs.capacityMah,
                    confidenceLabel = state.health.confidence,
                    levelPct = battery.level,
                    tempC = battery.tempC,
                    voltageV = battery.voltageV,
                    message = if (prefs.healthDropAlertOn) {
                        "Aviso si baja rápido en un mes: activado."
                    } else {
                        "Aviso si baja rápido en un mes: apagado."
                    }
                ),
                travelMode = Features266TravelModeState(
                    on = prefs.travel266State.isNotBlank(),
                    limitPct = 100,
                    activeNow = prefs.travel266State.isNotBlank(),
                    restoreLimitPct = if (prefs.chargeLimitOn) {
                        prefs.chargeLimitPct
                    } else null,
                    message = state.features266Message
                )
            ),
            callbacks = Features266Callbacks(
                onToggleStatusIcon = { id, visible ->
                    vm.toggleIcon266(id, visible)
                },
                onRefreshStatusIcons = { vm.load266() },
                onRestoreStatusIcons = { vm.restoreIcons266() },
                onDndNightChange = { on, sh, sm, eh, em ->
                    vm.edit266 {
                        it.copy(
                            dndNightOn = on,
                            dndNightStartMinute = sh * 60 + sm,
                            dndNightEndMinute = eh * 60 + em
                        )
                    }
                },
                onOpenDndAccess = {
                    runCatching {
                        context.startActivity(
                            com.baterion.app.data.Features266AData
                                .dndAccessSettingsIntent()
                        )
                    }
                },
                onRefreshWakeups = { vm.refreshWake266() },
                onOpenUsageAccess = { AppActions.openUsageAccess(context) },
                onSlowChargerChange = { on, w ->
                    vm.edit266 {
                        it.copy(
                            slowChargeAlertOn = on,
                            slowChargeThresholdW = w
                        )
                    }
                },
                onRequestPinHealthLimitWidget = {
                    val mgr = android.appwidget.AppWidgetManager
                        .getInstance(context)
                    val provider = android.content.ComponentName(
                        context,
                        com.baterion.app.widget
                            .BaterionHealthLimitWidget::class.java
                    )
                    if (mgr.isRequestPinAppWidgetSupported) {
                        mgr.requestPinAppWidget(provider, null, null)
                    }
                },
                onBackupSafChange = { on, hours ->
                    vm.edit266 {
                        it.copy(backupOn = on, backupIntervalHours = hours)
                    }
                },
                onPickBackupFile = {
                    backup266Launcher.launch("baterion-respaldo.json")
                },
                onBackupNow = { vm.runBackupNow() },
                onStartDrainTest = { vm.startDrain266() },
                onFinishDrainTest = { vm.finishDrain266() },
                onCancelDrainTest = { vm.cancelDrain266() },
                onQuickHealthCheck = { vm.load266() },
                onTravelModeChange = { on, limit ->
                    vm.travel266(on, limit)
                }
            ),
            cardModifier = { sectionModifier(it) }
        )
        Spacer(Modifier.height(12.dp))

        Ajustes240(state, vm, cardModifier = { sectionModifier(it) })
    }
}
