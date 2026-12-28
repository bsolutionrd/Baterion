package com.baterion.app.ui.screens

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.baterion.app.domain.Calc
import com.baterion.app.ui.components.BCard
import com.baterion.app.ui.components.DividerLine
import com.baterion.app.ui.components.FilterChips
import com.baterion.app.ui.components.InfoRow
import com.baterion.app.ui.components.NoteText
import com.baterion.app.ui.components.PrimaryButton
import com.baterion.app.ui.components.ProgressBar
import com.baterion.app.ui.components.SecondaryButton
import com.baterion.app.ui.components.SectionTitle
import com.baterion.app.ui.components.SimpleLineChart
import com.baterion.app.ui.components.SliderRow
import com.baterion.app.ui.components.ToggleRow
import kotlin.math.roundToInt

/**
 * Tarjetas 2.6.6 en el diseño aprobado (plano, radio 8 vía [BCard],
 * naranja de marca, componentes de ui/components). Sin buscador: eso ya
 * existe en Ajustes (2.6.4) y no se duplica aquí.
 *
 * Contrato honesto: estas tarjetas NO leen prefs ni sistema ni aplican
 * nada. Todo estado llega por parámetros ([Features266State] o el
 * estado de cada tarjeta) y toda acción sale por callbacks
 * ([Features266Callbacks] o el callback de cada tarjeta). Quien integra
 * conecta prefs/ViewModel/sistema y devuelve el estado CONFIRMADO (p.
 * ej. un icono solo se muestra oculto si la lectura de vuelta lo dice);
 * si un dato no se pudo leer, se pasa null y la tarjeta lo dice tal
 * cual, sin inventar. Los callbacks de [Features266Callbacks] tienen
 * valor por defecto vacío solo para poder conectar por partes: un botón
 * sin conectar no hace nada, así que hay que conectarlos todos antes de
 * publicar la tarjeta correspondiente.
 *
 * Las 10 funciones: 1 iconos de la barra (sin batería), 2 No molestar
 * de noche, 3 despertares, 4 historial de carga con gráfica simple,
 * 5 cargador lento, 6 widget salud+límite, 7 copia SAF, 8 prueba de
 * drenaje, 9 salud rápida, 10 modo viaje. Cada una es un composable
 * público para poder colocarla en su pantalla; [Features266Cards] las
 * apila todas (p. ej. en Ajustes) con ids de sección para el buscador.
 */

// ---------------------------------------------------------------------
// Estados (solo datos ya leídos/confirmados por quien integra)
// ---------------------------------------------------------------------

/** Un icono de la barra de estado que NO es la batería. [visible] debe
 *  ser el estado confirmado por lectura, no el deseado. */
data class Features266StatusIcon(
    val id: String,
    val label: String,
    val visible: Boolean,
    val supported: Boolean = true,
    val detail: String? = null
)

data class Features266StatusBarIconsState(
    val icons: List<Features266StatusIcon> = emptyList(),
    val busy: Boolean = false,
    val message: String? = null
)

data class Features266DndNightState(
    val on: Boolean = false,
    val startHour: Int = 22,
    val startMinute: Int = 0,
    val endHour: Int = 7,
    val endMinute: Int = 0,
    /** null = permiso sin comprobar todavía. */
    val accessGranted: Boolean? = null,
    /** null = no se sabe si está activo ahora. */
    val activeNow: Boolean? = null,
    val message: String? = null
)

data class Features266WakeupApp(
    val label: String,
    val count: Int,
    val detail: String? = null
)

data class Features266WakeupsState(
    val periodLabel: String = "Anoche",
    /** null = sin medición (o sin acceso para leerla). */
    val totalWakeups: Int? = null,
    val screenWakeups: Int? = null,
    val topApps: List<Features266WakeupApp> = emptyList(),
    /** null = acceso de uso sin comprobar todavía. */
    val hasUsageAccess: Boolean? = null,
    val message: String? = null
)

/** Una carga registrada, tal como la guarda el historial real. */
data class Features266ChargePoint(
    val timeMillis: Long,
    val fromLevel: Int,
    val toLevel: Int,
    val maxTempC: Double? = null,
    val maxWatts: Double? = null
)

data class Features266SlowChargerState(
    val on: Boolean = false,
    val thresholdWatts: Int = 10,
    /** Vatios actuales leídos; null = sin dato. */
    val currentWatts: Double? = null,
    /** null = no se sabe si está enchufado. */
    val pluggedIn: Boolean? = null,
    val levelPct: Int? = null,
    val message: String? = null
)

data class Features266HealthLimitWidgetState(
    val healthPercent: Double? = null,
    val limitPct: Int? = null,
    val levelPct: Int? = null,
    val message: String? = null
)

data class Features266BackupSafState(
    val on: Boolean = false,
    /** Nombre/etiqueta del archivo SAF elegido; null = sin elegir. */
    val fileLabel: String? = null,
    val intervalHours: Int = 24,
    /** Texto ya formateado por quien integra; null = nunca/sin dato. */
    val lastBackupLabel: String? = null,
    val busy: Boolean = false,
    val message: String? = null
)

data class Features266DrainTestState(
    val running: Boolean = false,
    val elapsedMinutes: Long = 0L,
    val targetMinutes: Long = 60L,
    val startLevel: Int? = null,
    val currentLevel: Int? = null,
    val resultPerHour: Double? = null,
    val resultMinutes: Long = 0L,
    val message: String? = null
)

data class Features266QuickHealthState(
    val healthPercent: Double? = null,
    val realMah: Int? = null,
    val capacityMah: Int? = null,
    /** Confianza/fuente ya redactada por quien integra. */
    val confidenceLabel: String? = null,
    val levelPct: Int? = null,
    val tempC: Double? = null,
    val voltageV: Double? = null,
    val busy: Boolean = false,
    val message: String? = null
)

data class Features266TravelModeState(
    val on: Boolean = false,
    val limitPct: Int = 100,
    /** null = roaming sin poder leer. */
    val roaming: Boolean? = null,
    val activeNow: Boolean? = null,
    /** Límite que se restaurará al volver; null = sin dato. */
    val restoreLimitPct: Int? = null,
    val message: String? = null
)

/** Estado completo de las 10 tarjetas; cada campo tiene defecto para
 *  poder construirlo por partes al integrar. */
data class Features266State(
    val statusBarIcons: Features266StatusBarIconsState =
        Features266StatusBarIconsState(),
    val dndNight: Features266DndNightState = Features266DndNightState(),
    val wakeups: Features266WakeupsState = Features266WakeupsState(),
    val chargeHistory: List<Features266ChargePoint> = emptyList(),
    val slowCharger: Features266SlowChargerState =
        Features266SlowChargerState(),
    val healthLimitWidget: Features266HealthLimitWidgetState =
        Features266HealthLimitWidgetState(),
    val backupSaf: Features266BackupSafState = Features266BackupSafState(),
    val drainTest: Features266DrainTestState = Features266DrainTestState(),
    val quickHealth: Features266QuickHealthState =
        Features266QuickHealthState(),
    val travelMode: Features266TravelModeState =
        Features266TravelModeState()
)

/**
 * Callbacks genéricos de las 10 tarjetas. Quien integra los conecta a
 * prefs/ViewModel/sistema. Los valores por defecto vacíos son solo para
 * conectar por partes durante la integración: antes de publicar hay
 * que conectarlos, o el control correspondiente no hará nada.
 * [onOpenChargeHistory] es el único opcional de verdad: si es null, el
 * botón de historial completo no se muestra.
 */
data class Features266Callbacks(
    val onToggleStatusIcon: (id: String, visible: Boolean) -> Unit = { _, _ -> },
    val onRefreshStatusIcons: () -> Unit = {},
    val onRestoreStatusIcons: () -> Unit = {},
    val onDndNightChange: (
        on: Boolean, startHour: Int, startMinute: Int,
        endHour: Int, endMinute: Int
    ) -> Unit = { _, _, _, _, _ -> },
    val onOpenDndAccess: () -> Unit = {},
    val onRefreshWakeups: () -> Unit = {},
    val onOpenUsageAccess: () -> Unit = {},
    val onOpenChargeHistory: (() -> Unit)? = null,
    val onSlowChargerChange: (on: Boolean, thresholdWatts: Int) -> Unit =
        { _, _ -> },
    val onRequestPinHealthLimitWidget: () -> Unit = {},
    val onBackupSafChange: (on: Boolean, intervalHours: Int) -> Unit =
        { _, _ -> },
    val onPickBackupFile: () -> Unit = {},
    val onBackupNow: () -> Unit = {},
    val onStartDrainTest: () -> Unit = {},
    val onFinishDrainTest: () -> Unit = {},
    val onCancelDrainTest: () -> Unit = {},
    val onQuickHealthCheck: () -> Unit = {},
    val onTravelModeChange: (on: Boolean, limitPct: Int) -> Unit = { _, _ -> }
)

// ---------------------------------------------------------------------
// Lógica pura de presentación (probada en Features266CardsTest)
// ---------------------------------------------------------------------

object Features266CardLogic {

    /** Ids de sección para el buscador de Ajustes, en orden de tarjeta. */
    val CARD_IDS: List<String> = listOf(
        "iconos_barra_266", "dnd_noche_266", "despertares_266",
        "historial_carga_266", "cargador_lento_266",
        "widget_salud_limite_266", "copia_saf_266", "prueba_drenaje_266",
        "salud_rapida_266", "modo_viaje_266"
    )

    fun hourLabel(hour: Int, minute: Int = 0): String =
        "%02d:%02d".format(hour.coerceIn(0, 23), minute.coerceIn(0, 59))

    fun dndWindowLabel(
        startHour: Int, startMinute: Int, endHour: Int, endMinute: Int
    ): String =
        "${hourLabel(startHour, startMinute)} → ${hourLabel(endHour, endMinute)}"

    fun percentLabel(value: Double?): String =
        value?.let { "${Calc.fmt1(it)}%" } ?: "—"

    fun wattsLabel(value: Double?): String =
        value?.let { "${Calc.fmt1(it)} W" } ?: "—"

    fun healthFraction(healthPercent: Double?): Float =
        ((healthPercent ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)

    /** Resumen de iconos soportados: «3 visibles · 2 ocultos». */
    fun statusIconSummary(icons: List<Features266StatusIcon>): String {
        val supported = icons.filter { it.supported }
        if (supported.isEmpty()) return "Sin iconos leídos todavía"
        val visible = supported.count { it.visible }
        val hidden = supported.size - visible
        return "$visible visibles · $hidden ocultos"
    }

    /** Valores de la gráfica: nivel final de las últimas cargas
     *  registradas, en orden cronológico. No interpola ni inventa. */
    fun chargeChartValues(
        points: List<Features266ChargePoint>, maxPoints: Int = 14
    ): List<Float> =
        points.sortedBy { it.timeMillis }
            .takeLast(maxPoints.coerceAtLeast(0))
            .map { it.toLevel.coerceIn(0, 100).toFloat() }

    data class ChargeHistorySummary(
        val sessions: Int,
        val averageGainPoints: Double?,
        val averageMaxTempC: Double?,
        val averageMaxWatts: Double?
    )

    /** Medias solo sobre datos presentes y plausibles (>0); la ganancia
     *  solo cuenta cargas que subieron. Sin datos, null. */
    fun chargeHistorySummary(
        points: List<Features266ChargePoint>
    ): ChargeHistorySummary {
        val gains = points.filter { it.toLevel > it.fromLevel }
            .map { (it.toLevel - it.fromLevel).toDouble() }
        val temps = points.mapNotNull { it.maxTempC }.filter { it > 0.0 }
        val watts = points.mapNotNull { it.maxWatts }.filter { it > 0.0 }
        return ChargeHistorySummary(
            sessions = points.size,
            averageGainPoints = gains.takeIf { it.isNotEmpty() }?.average(),
            averageMaxTempC = temps.takeIf { it.isNotEmpty() }?.average(),
            averageMaxWatts = watts.takeIf { it.isNotEmpty() }?.average()
        )
    }

    /**
     * Veredicto de cargador lento desde los vatios leídos. Cerca del
     * 100% la potencia baja sola (final de carga), así que ahí no se
     * acusa al cargador. Sin enchufar o sin vatios no hay veredicto.
     */
    fun slowChargerVerdict(
        currentWatts: Double?, thresholdWatts: Int,
        pluggedIn: Boolean?, levelPct: Int?
    ): String = when {
        pluggedIn == false -> "Sin cargar: enchufa para medir el cargador"
        currentWatts == null || currentWatts <= 0.0 ->
            "Sin dato de vatios todavía"
        levelPct != null && levelPct >= 90 ->
            "Potencia baja al final de la carga: es normal cerca del 100%"
        thresholdWatts > 0 && currentWatts < thresholdWatts ->
            "Cargador lento para tu umbral de $thresholdWatts W"
        else -> "Cargador normal para tu umbral de $thresholdWatts W"
    }

    fun drainProgress(elapsedMinutes: Long, targetMinutes: Long): Float =
        if (targetMinutes <= 0L) 0f
        else (elapsedMinutes.toFloat() / targetMinutes.toFloat())
            .coerceIn(0f, 1f)

    fun backupIntervalLabel(intervalHours: Int): String =
        "$intervalHours h"

    fun backupIntervalHours(label: String): Int? =
        label.removeSuffix(" h").trim().toIntOrNull()
            ?.takeIf { it in listOf(12, 24, 72) }
}

// ---------------------------------------------------------------------
// Tarjetas
// ---------------------------------------------------------------------

@Composable
private fun Card266(
    title: String, modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Spacer(Modifier.height(14.dp))
    BCard(modifier) {
        SectionTitle(title)
        content()
    }
}

/** 1. Iconos de la barra (sin batería). */
@Composable
fun Features266StatusBarIconsCard(
    state: Features266StatusBarIconsState,
    onToggleStatusIcon: (id: String, visible: Boolean) -> Unit,
    onRefreshStatusIcons: () -> Unit,
    onRestoreStatusIcons: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card266("Iconos de la barra", modifier) {
        NoteText(
            "Muestra u oculta iconos del sistema (Wi-Fi, Bluetooth, " +
                "alarma…). No toca la batería: eso está en «Batería en " +
                "la barra». Android y Samsung pueden ignorar algunos " +
                "iconos; aquí solo se marca lo confirmado por lectura."
        )
        Spacer(Modifier.height(8.dp))
        if (state.icons.isEmpty()) {
            NoteText("Sin iconos leídos todavía.")
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Leer iconos de la barra", enabled = !state.busy) {
                onRefreshStatusIcons()
            }
        } else {
            InfoRow(
                "Estado leído",
                Features266CardLogic.statusIconSummary(state.icons)
            )
            state.icons.forEach { icon ->
                DividerLine()
                if (icon.supported && !state.busy) {
                    ToggleRow(icon.label, icon.detail, icon.visible) { visible ->
                        onToggleStatusIcon(icon.id, visible)
                    }
                } else {
                    InfoRow(
                        icon.label,
                        when {
                            !icon.supported -> "No disponible en este teléfono"
                            icon.visible -> "Visible"
                            else -> "Oculto"
                        }
                    )
                    icon.detail?.let { NoteText(it) }
                }
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton(
                "Restaurar iconos originales", enabled = !state.busy
            ) { onRestoreStatusIcons() }
        }
        state.message?.let {
            Spacer(Modifier.height(8.dp)); NoteText(it)
        }
    }
}

/** 2. No molestar de noche. */
@Composable
fun Features266DndNightCard(
    state: Features266DndNightState,
    onDndNightChange: (
        on: Boolean, startHour: Int, startMinute: Int,
        endHour: Int, endMinute: Int
    ) -> Unit,
    onOpenDndAccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card266("No molestar de noche", modifier) {
        ToggleRow(
            "No molestar programado",
            "En la ventana elegida se activa No molestar y al terminar " +
                "se restaura el estado que había. Tus alarmas y " +
                "excepciones son las que tengas en Android.",
            state.on
        ) { on ->
            onDndNightChange(
                on, state.startHour, state.startMinute,
                state.endHour, state.endMinute
            )
        }
        if (state.on) {
            InfoRow(
                "Ventana",
                Features266CardLogic.dndWindowLabel(
                    state.startHour, state.startMinute,
                    state.endHour, state.endMinute
                )
            )
            state.activeNow?.let {
                InfoRow("Ahora", if (it) "Activo" else "En espera")
            }
            SliderRow(
                "Empieza a las", "Hora de inicio.",
                state.startHour.coerceIn(18, 23).toFloat(), 18f..23f,
                Features266CardLogic.hourLabel(
                    state.startHour, state.startMinute
                )
            ) { value ->
                onDndNightChange(
                    true, value.roundToInt(), state.startMinute,
                    state.endHour, state.endMinute
                )
            }
            SliderRow(
                "Termina a las", "Se restaura el estado anterior.",
                state.endHour.coerceIn(4, 10).toFloat(), 4f..10f,
                Features266CardLogic.hourLabel(state.endHour, state.endMinute)
            ) { value ->
                onDndNightChange(
                    true, state.startHour, state.startMinute,
                    value.roundToInt(), state.endMinute
                )
            }
            when (state.accessGranted) {
                false -> {
                    Spacer(Modifier.height(8.dp))
                    NoteText(
                        "Falta el acceso a No molestar: sin él, Android " +
                            "no deja a Baterion activarlo ni quitarlo."
                    )
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton("Conceder acceso a No molestar") {
                        onOpenDndAccess()
                    }
                }
                null -> NoteText("Permiso de No molestar: sin comprobar todavía.")
                true -> Unit
            }
        }
        state.message?.let {
            Spacer(Modifier.height(8.dp)); NoteText(it)
        }
    }
}

/** 3. Despertares. */
@Composable
fun Features266WakeupsCard(
    state: Features266WakeupsState,
    onRefreshWakeups: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card266("Despertares", modifier) {
        NoteText(
            "Cuántas veces se despertó el teléfono en reposo y, cuando " +
                "Android lo atribuye, qué app estaba detrás. Un " +
                "despertar no siempre tiene culpable claro: si no se " +
                "puede atribuir, no se inventa."
        )
        Spacer(Modifier.height(8.dp))
        if (state.totalWakeups == null && state.topApps.isEmpty()) {
            NoteText(
                "Sin medición de despertares todavía (${state.periodLabel.lowercase()})."
            )
        } else {
            state.totalWakeups?.let {
                InfoRow("Despertares (${state.periodLabel.lowercase()})", "$it")
            }
            state.screenWakeups?.let {
                InfoRow("Con pantalla encendida", "$it")
            }
            state.topApps.take(6).forEach { app ->
                DividerLine()
                InfoRow(app.label, "${app.count} despertares")
                app.detail?.let { NoteText(it) }
            }
        }
        if (state.hasUsageAccess == false) {
            Spacer(Modifier.height(8.dp))
            NoteText(
                "Sin Acceso de uso, Baterion no puede leer los " +
                    "despertares ni atribuirlos."
            )
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Conceder Acceso de uso") { onOpenUsageAccess() }
        }
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Actualizar despertares") { onRefreshWakeups() }
        state.message?.let {
            Spacer(Modifier.height(8.dp)); NoteText(it)
        }
    }
}

/** 4. Historial de carga con gráfica simple. */
@Composable
fun Features266ChargeHistoryCard(
    points: List<Features266ChargePoint>,
    onOpenChargeHistory: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Card266("Historial de carga", modifier) {
        val values = Features266CardLogic.chargeChartValues(points)
        val summary = Features266CardLogic.chargeHistorySummary(points)
        if (values.size < 2) {
            NoteText(
                "Sin cargas suficientes para la gráfica todavía. " +
                    "Cuando registres dos cargas verás aquí el nivel " +
                    "final de cada una."
            )
            if (summary.sessions == 1) {
                val only = points.first()
                InfoRow(
                    "Última carga",
                    "${only.fromLevel}% → ${only.toLevel}%"
                )
            }
        } else {
            SimpleLineChart(values)
            NoteText(
                "Nivel final de tus últimas ${values.size} cargas " +
                    "registradas. Es el historial real, no una curva " +
                    "minuto a minuto."
            )
            InfoRow("Cargas registradas", "${summary.sessions}")
            summary.averageGainPoints?.let {
                InfoRow("Ganancia media por carga", "${Calc.fmt1(it)} puntos")
            }
            summary.averageMaxTempC?.let {
                InfoRow("Temperatura máxima media", "${Calc.fmt1(it)} °C")
            }
            summary.averageMaxWatts?.let {
                InfoRow("Potencia máxima media", Features266CardLogic.wattsLabel(it))
            }
        }
        onOpenChargeHistory?.let { open ->
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Ver historial completo") { open() }
        }
    }
}

/** 5. Cargador lento. */
@Composable
fun Features266SlowChargerCard(
    state: Features266SlowChargerState,
    onSlowChargerChange: (on: Boolean, thresholdWatts: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Card266("Cargador lento", modifier) {
        ToggleRow(
            "Avisar si el cargador es lento",
            "Compara los vatios reales con tu umbral. Samsung no deja " +
                "bajar ni subir los vatios desde una app: esto detecta " +
                "y avisa, no convierte un cargador en otro.",
            state.on
        ) { on -> onSlowChargerChange(on, state.thresholdWatts) }
        if (state.on) {
            SliderRow(
                "Lento por debajo de", "Umbral de potencia.",
                state.thresholdWatts.coerceIn(5, 25).toFloat(), 5f..25f,
                "${state.thresholdWatts} W"
            ) { value ->
                onSlowChargerChange(true, value.roundToInt())
            }
            InfoRow(
                "Potencia ahora",
                Features266CardLogic.wattsLabel(state.currentWatts)
            )
            NoteText(
                Features266CardLogic.slowChargerVerdict(
                    state.currentWatts, state.thresholdWatts,
                    state.pluggedIn, state.levelPct
                ) + ". Cerca del 100% o con calor la potencia baja " +
                    "sola: no siempre es el cargador."
            )
        }
        state.message?.let {
            Spacer(Modifier.height(8.dp)); NoteText(it)
        }
    }
}

/** 6. Widget salud + límite (solo pantalla de inicio, honesto). */
@Composable
fun Features266HealthLimitWidgetCard(
    state: Features266HealthLimitWidgetState,
    onRequestPinHealthLimitWidget: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card266("Widget de salud y límite", modifier) {
        NoteText(
            "Salud real (o estimada, rotulada), nivel y límite vigente " +
                "en tu pantalla de inicio. Android no permite widgets " +
                "en la pantalla de bloqueo en la mayoría de teléfonos, " +
                "así que Baterion no lo finge: en bloqueo quedan el " +
                "tile de ajustes rápidos y la notificación del monitor."
        )
        Spacer(Modifier.height(8.dp))
        InfoRow(
            "Salud",
            Features266CardLogic.percentLabel(state.healthPercent)
        )
        InfoRow(
            "Nivel ahora",
            state.levelPct?.let { "$it%" } ?: "—"
        )
        InfoRow(
            "Límite",
            state.limitPct?.let { "$it%" } ?: "Sin activar"
        )
        Spacer(Modifier.height(8.dp))
        PrimaryButton("Añadir a pantalla de inicio") {
            onRequestPinHealthLimitWidget()
        }
        Spacer(Modifier.height(8.dp))
        NoteText(
            "Si tu launcher no acepta añadirlo desde la app, mantén " +
                "pulsada la pantalla de inicio → Widgets → Baterion " +
                "salud y límite."
        )
        state.message?.let {
            Spacer(Modifier.height(8.dp)); NoteText(it)
        }
    }
}

/** 7. Copia de seguridad SAF. */
@Composable
fun Features266BackupSafCard(
    state: Features266BackupSafState,
    onBackupSafChange: (on: Boolean, intervalHours: Int) -> Unit,
    onPickBackupFile: () -> Unit,
    onBackupNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card266("Copia de seguridad", modifier) {
        NoteText(
            "Un archivo tuyo, elegido con el selector del sistema " +
                "(SAF). Sin nube y sin cuentas: Baterion solo escribe " +
                "en el archivo que autorices; si Android revoca el " +
                "permiso, habrá que elegirlo de nuevo y se dirá."
        )
        Spacer(Modifier.height(8.dp))
        ToggleRow(
            "Copia automática",
            "En el intervalo elegido, sobre el mismo archivo.",
            state.on
        ) { on -> onBackupSafChange(on, state.intervalHours) }
        InfoRow("Archivo", state.fileLabel ?: "Sin elegir")
        InfoRow("Última copia", state.lastBackupLabel ?: "Sin copia todavía")
        if (state.on) {
            Spacer(Modifier.height(8.dp))
            NoteText("Cada cuánto")
            Spacer(Modifier.height(6.dp))
            FilterChips(
                options = listOf(12, 24, 72)
                    .map { Features266CardLogic.backupIntervalLabel(it) },
                selected = Features266CardLogic
                    .backupIntervalLabel(state.intervalHours)
            ) { label ->
                Features266CardLogic.backupIntervalHours(label)?.let { hours ->
                    onBackupSafChange(true, hours)
                }
            }
            if (state.fileLabel == null) {
                Spacer(Modifier.height(8.dp))
                NoteText(
                    "La copia automática está encendida pero falta el " +
                        "archivo: elige uno para que pueda copiar."
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        SecondaryButton(
            if (state.fileLabel == null) "Elegir archivo de copia"
            else "Cambiar archivo de copia",
            enabled = !state.busy
        ) { onPickBackupFile() }
        if (state.fileLabel != null) {
            Spacer(Modifier.height(8.dp))
            PrimaryButton(
                if (state.busy) "Copiando…" else "Hacer copia ahora",
                enabled = !state.busy
            ) { onBackupNow() }
        }
        state.message?.let {
            Spacer(Modifier.height(8.dp)); NoteText(it)
        }
    }
}

/** 8. Prueba de drenaje. */
@Composable
fun Features266DrainTestCard(
    state: Features266DrainTestState,
    onStartDrainTest: () -> Unit,
    onFinishDrainTest: () -> Unit,
    onCancelDrainTest: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card266("Prueba de drenaje", modifier) {
        NoteText(
            "Deja el teléfono sin usar, sin cargar y con la pantalla " +
                "apagada. Baterion mide cuánto baja en reposo. Si lo " +
                "usas o lo enchufas durante la prueba, la medición se " +
                "contamina y no vale como reposo."
        )
        Spacer(Modifier.height(8.dp))
        if (state.running) {
            ProgressBar(
                Features266CardLogic.drainProgress(
                    state.elapsedMinutes, state.targetMinutes
                )
            )
            Spacer(Modifier.height(8.dp))
            InfoRow(
                "Transcurrido",
                "${Calc.fmtDuration(state.elapsedMinutes)} de " +
                    Calc.fmtDuration(state.targetMinutes)
            )
            state.startLevel?.let { InfoRow("Empezó en", "$it%") }
            state.currentLevel?.let { InfoRow("Ahora va en", "$it%") }
            Spacer(Modifier.height(8.dp))
            PrimaryButton("Terminar y ver resultado") { onFinishDrainTest() }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Cancelar prueba") { onCancelDrainTest() }
        } else {
            if (state.resultPerHour != null) {
                InfoRow(
                    "Último resultado",
                    "${Calc.fmt1(state.resultPerHour)} %/h en reposo"
                )
                InfoRow(
                    "Veredicto",
                    Calc.drainVerdict(state.resultPerHour).label
                )
                if (state.resultMinutes > 0) {
                    InfoRow(
                        "Duró", Calc.fmtDuration(state.resultMinutes)
                    )
                }
                Spacer(Modifier.height(8.dp))
            } else {
                NoteText("Sin resultado de prueba todavía.")
                Spacer(Modifier.height(8.dp))
            }
            PrimaryButton("Empezar prueba de drenaje") { onStartDrainTest() }
        }
        state.message?.let {
            Spacer(Modifier.height(8.dp)); NoteText(it)
        }
    }
}

/** 9. Salud rápida. */
@Composable
fun Features266QuickHealthCard(
    state: Features266QuickHealthState,
    onQuickHealthCheck: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card266("Salud rápida", modifier) {
        NoteText(
            "Lectura al momento desde el contador de carga y tus " +
                "lecturas guardadas. Es una estimación rápida: la " +
                "salud firme sale de las cargas completas. Si tu " +
                "teléfono no expone el contador, no hay número y se dice."
        )
        Spacer(Modifier.height(8.dp))
        if (state.healthPercent != null) {
            ProgressBar(
                Features266CardLogic.healthFraction(state.healthPercent)
            )
            Spacer(Modifier.height(8.dp))
        }
        InfoRow(
            "Salud",
            Features266CardLogic.percentLabel(state.healthPercent)
        )
        if (state.realMah != null && state.capacityMah != null) {
            InfoRow(
                "Capacidad",
                "${Calc.fmtInt(state.realMah)} de " +
                    "${Calc.fmtInt(state.capacityMah)} mAh"
            )
        }
        state.confidenceLabel?.let { NoteText(it) }
        state.levelPct?.let { InfoRow("Nivel ahora", "$it%") }
        state.tempC?.let {
            InfoRow("Temperatura", "${Calc.fmt1(it)} °C")
        }
        state.voltageV?.let {
            InfoRow("Voltaje", "${Calc.fmt1(it)} V")
        }
        Spacer(Modifier.height(8.dp))
        PrimaryButton(
            if (state.busy) "Midiendo…" else "Medir salud ahora",
            enabled = !state.busy
        ) { onQuickHealthCheck() }
        state.message?.let {
            Spacer(Modifier.height(8.dp)); NoteText(it)
        }
    }
}

/** 10. Modo viaje. */
@Composable
fun Features266TravelModeCard(
    state: Features266TravelModeState,
    onTravelModeChange: (on: Boolean, limitPct: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Card266("Modo viaje", modifier) {
        ToggleRow(
            "Modo viaje",
            "De viaje sube el límite de carga para salir con más " +
                "batería y al volver restaura tu límite de siempre.",
            state.on
        ) { on -> onTravelModeChange(on, state.limitPct) }
        if (state.on) {
            SliderRow(
                "Límite de viaje", "Mientras dure el viaje.",
                state.limitPct.coerceIn(80, 100).toFloat(), 80f..100f, "${state.limitPct}%"
            ) { value -> onTravelModeChange(true, value.roundToInt()) }
            InfoRow(
                "Roaming ahora",
                when (state.roaming) {
                    true -> "Sí"
                    false -> "No"
                    null -> "Sin dato (no se pudo leer)"
                }
            )
            state.activeNow?.let {
                InfoRow(
                    "Límite de viaje ahora",
                    if (it) "Aplicado" else "En espera"
                )
            }
            state.restoreLimitPct?.let {
                InfoRow("Al volver se restaura", "$it%")
            }
            NoteText(
                "La detección de roaming depende de tu SIM y de " +
                    "Android; si no se puede leer, se dice y el límite " +
                    "de viaje no se aplica a ciegas."
            )
        }
        state.message?.let {
            Spacer(Modifier.height(8.dp)); NoteText(it)
        }
    }
}

/**
 * Las 10 tarjetas 2.6.6 apiladas, en orden. [cardModifier] marca cada
 * tarjeta con su id de sección ([Features266CardLogic.CARD_IDS]) para
 * el buscador/scroll de Ajustes, igual que Ajustes240; por defecto no
 * marca nada.
 */
@Composable
fun Features266Cards(
    state: Features266State,
    callbacks: Features266Callbacks,
    cardModifier: (String) -> Modifier = { Modifier }
) {
    Features266StatusBarIconsCard(
        state = state.statusBarIcons,
        onToggleStatusIcon = callbacks.onToggleStatusIcon,
        onRefreshStatusIcons = callbacks.onRefreshStatusIcons,
        onRestoreStatusIcons = callbacks.onRestoreStatusIcons,
        modifier = cardModifier("iconos_barra_266")
    )
    Features266DndNightCard(
        state = state.dndNight,
        onDndNightChange = callbacks.onDndNightChange,
        onOpenDndAccess = callbacks.onOpenDndAccess,
        modifier = cardModifier("dnd_noche_266")
    )
    Features266WakeupsCard(
        state = state.wakeups,
        onRefreshWakeups = callbacks.onRefreshWakeups,
        onOpenUsageAccess = callbacks.onOpenUsageAccess,
        modifier = cardModifier("despertares_266")
    )
    Features266ChargeHistoryCard(
        points = state.chargeHistory,
        onOpenChargeHistory = callbacks.onOpenChargeHistory,
        modifier = cardModifier("historial_carga_266")
    )
    Features266SlowChargerCard(
        state = state.slowCharger,
        onSlowChargerChange = callbacks.onSlowChargerChange,
        modifier = cardModifier("cargador_lento_266")
    )
    Features266HealthLimitWidgetCard(
        state = state.healthLimitWidget,
        onRequestPinHealthLimitWidget =
            callbacks.onRequestPinHealthLimitWidget,
        modifier = cardModifier("widget_salud_limite_266")
    )
    Features266BackupSafCard(
        state = state.backupSaf,
        onBackupSafChange = callbacks.onBackupSafChange,
        onPickBackupFile = callbacks.onPickBackupFile,
        onBackupNow = callbacks.onBackupNow,
        modifier = cardModifier("copia_saf_266")
    )
    Features266DrainTestCard(
        state = state.drainTest,
        onStartDrainTest = callbacks.onStartDrainTest,
        onFinishDrainTest = callbacks.onFinishDrainTest,
        onCancelDrainTest = callbacks.onCancelDrainTest,
        modifier = cardModifier("prueba_drenaje_266")
    )
    Features266QuickHealthCard(
        state = state.quickHealth,
        onQuickHealthCheck = callbacks.onQuickHealthCheck,
        modifier = cardModifier("salud_rapida_266")
    )
    Features266TravelModeCard(
        state = state.travelMode,
        onTravelModeChange = callbacks.onTravelModeChange,
        modifier = cardModifier("modo_viaje_266")
    )
}
