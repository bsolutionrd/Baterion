package com.baterion.app.domain

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Lógica pura del control de Hz (2.5.0, bloque A). Sin Android: solo
 * números y texto, para poder probarla en tests JVM igual que [Calc] y
 * [Features240].
 *
 * Mecanismo (claves públicas de Samsung/AOSP, documentadas por la
 * comunidad; implementación propia, sin código ni diseño de terceros):
 *  - `secure refresh_rate_mode`: 0 = Estándar, 1 = Adaptable, 2 = Alto.
 *  - `system peak_refresh_rate` / `system min_refresh_rate`: flotantes
 *    con decimal ("120.0") que acotan el rango que el panel puede usar.
 *
 * Regla de la casa: nada se inventa. Los Hz soportados reales los lee
 * `HzControl.monitor()` del Display; aquí solo se ajusta lo pedido a
 * esa lista cuando el llamador la aporta. Sin lista, se devuelve lo
 * pedido saneado y es el sistema quien acepta o rechaza (la verificación
 * por lectura vive en `HzControl`).
 */
object Hz250 {

    /** Hz mínimo/máximo que tiene sentido pedir a un panel de teléfono. */
    const val MIN_HZ = 1
    const val MAX_HZ = 240

    /** AOD: Hz bajo por defecto (configurable). */
    const val DEFAULT_AOD_HZ = 10

    /** Protección térmica: tope por defecto al pasar el umbral. */
    const val DEFAULT_THERMAL_LIMIT_HZ = 60

    /** Umbral térmico por defecto (°C de batería) e histéresis. */
    const val DEFAULT_THERMAL_THRESHOLD_C = 42.0
    const val DEFAULT_THERMAL_HYSTERESIS_C = 3.0

    /** Nivel (%) desde el que se considera batería baja. */
    const val DEFAULT_LOW_BATTERY_PCT = 20

    /** Tope total de una aplicación manual de Hz (2.7.6). */
    const val APPLY_TIMEOUT_MS = 8_000L

    /** Pausa del monitor tras tocar un modo a mano (2.7.6). */
    const val MANUAL_COOLDOWN_MS = 20_000L

    /** Freno antes de reintentar un objetivo rechazado (2.7.6). */
    const val REJECTED_RETRY_MS = 15 * 60_000L

    // ---- Modo de refresco ----

    enum class HzMode(val code: Int, val label: String) {
        ESTANDAR(0, "Estándar"),
        ADAPTABLE(1, "Adaptable"),
        ALTO(2, "Alto");

        companion object {
            fun fromCode(code: Int?): HzMode? = entries.firstOrNull { it.code == code }
        }
    }

    // ---- Rango mín–máx ----

    data class HzRange(val minHz: Int, val maxHz: Int) {
        /** Rango saneado: dentro de [MIN_HZ]..[MAX_HZ] y min <= max. */
        fun sanitized(): HzRange {
            val lo = minHz.coerceIn(MIN_HZ, MAX_HZ)
            val hi = maxHz.coerceIn(MIN_HZ, MAX_HZ)
            return if (lo <= hi) HzRange(lo, hi) else HzRange(hi, lo)
        }

        /** Mismo rango con el máximo acotado a [capHz] (térmica/AOD). */
        fun cappedAt(capHz: Int): HzRange {
            val s = sanitized()
            val hi = minOf(s.maxHz, capHz.coerceIn(MIN_HZ, MAX_HZ))
            return HzRange(minOf(s.minHz, hi), hi)
        }

        val isFixed: Boolean get() = sanitized().let { it.minHz == it.maxHz }

        override fun toString(): String =
            sanitized().let { if (it.minHz == it.maxHz) "${it.maxHz} Hz" else "${it.minHz}–${it.maxHz} Hz" }
    }

    /**
     * Ajusta un rango a los Hz que el panel soporta de verdad
     * ([supportedHz], leídos del Display). El máximo baja al soportado
     * más cercano que no pase de lo pedido (o al menor soportado si
     * todos pasan); el mínimo sube al soportado más cercano que no
     * quede por debajo de lo pedido (o al mayor si todos quedan por
     * debajo), sin pasar nunca del máximo ya ajustado. Sin lista
     * soportada devuelve el rango saneado tal cual.
     */
    fun snapToSupported(range: HzRange, supportedHz: List<Int>): HzRange {
        val s = range.sanitized()
        val supported = supportedHz.filter { it in MIN_HZ..MAX_HZ }.distinct().sorted()
        if (supported.isEmpty()) return s
        val hi = supported.lastOrNull { it <= s.maxHz } ?: supported.first()
        val lo = (supported.firstOrNull { it >= s.minHz } ?: supported.last())
            .coerceAtMost(hi)
        return HzRange(lo, hi)
    }

    /** Hz soportado más cercano a [hz] (empate: el menor). Null sin lista. */
    fun nearestSupported(hz: Int, supportedHz: List<Int>): Int? =
        supportedHz.filter { it in MIN_HZ..MAX_HZ }
            .minWithOrNull(compareBy({ abs(it - hz) }, { it }))

    // ---- Objetivo completo (modo + rango) ----

    enum class HzSource { BASE, CONTEXTO, APP, AOD, TERMICA }

    data class HzTarget(
        val mode: HzMode,
        val range: HzRange,
        val source: HzSource = HzSource.BASE
    ) {
        fun sanitized(): HzTarget = copy(range = range.sanitized())
        override fun toString(): String = "${mode.label} · ${range.sanitized()}"
    }

    // ---- Máximo real del panel, recordado (2.7.6) ----

    /**
     * En Estándar, Samsung recorta `Display.supportedModes` a 60 Hz
     * (p. ej. 10, 24, 30, 48, 60 en un panel de 120): esa lista es
     * «lo que el modo actual permite», no lo que el panel puede.
     * Ajustar Alto/Adaptable a esa lista los dejaba en 60 y la
     * lectura de vuelta nunca confirmaba el modo pedido. Por eso el
     * máximo visto alguna vez se guarda y nunca baja: si alguna vez
     * se vieron 120 Hz, Alto es 120 y Adaptable 60–120 aunque la
     * lista actual tope en 60.
     */
    fun mergedPanelMaxHz(cachedMaxHz: Int?, observedHz: Collection<Int>): Int? {
        val valid = (listOfNotNull(cachedMaxHz) + observedHz)
            .filter { it in MIN_HZ..MAX_HZ }
        return valid.maxOrNull()
    }

    /**
     * Lista soportada efectiva: la actual más el máximo recordado
     * del panel, para que el ajuste a soportados no recorte un
     * preset por el recorte temporal del modo Estándar.
     */
    fun effectiveSupportedHz(
        supportedHz: List<Int>,
        cachedMaxHz: Int? = null
    ): List<Int> {
        val base = supportedHz.filter { it in MIN_HZ..MAX_HZ }
        val cached = cachedMaxHz?.takeIf { it in MIN_HZ..MAX_HZ }
        return (base + listOfNotNull(cached)).distinct().sorted()
    }

    /** Tope de los sliders de Hz: el máximo del panel (120 si aún
     *  no se conoce, que es el preset de Samsung), nunca 240. */
    fun sliderMaxHz(panelMaxHz: Int?): Int =
        (panelMaxHz ?: 120).coerceIn(60, MAX_HZ)

    /**
     * ¿Debe el monitor saltarse los Hz ahora? Tras un toque manual
     * manda el toque durante [MANUAL_COOLDOWN_MS] (el monitor no
     * pelea ni revierte), y un objetivo que el sistema ya rechazó
     * no se reintenta en bucle hasta pasar [REJECTED_RETRY_MS].
     */
    fun monitorShouldSkipHz(
        nowMs: Long,
        manualCooldownUntilMs: Long,
        rejectedTargetKey: String?,
        rejectedAtMs: Long,
        targetKey: String
    ): Boolean {
        if (nowMs < manualCooldownUntilMs) return true
        return rejectedTargetKey == targetKey && rejectedAtMs > 0L &&
            nowMs - rejectedAtMs < REJECTED_RETRY_MS
    }

    // ---- Preset al tocar un modo (2.7.5) ----

    /**
     * Rangos que pone cada modo al tocarlo, como en Samsung:
     * Estándar = 60 Hz fijo, Adaptable = 60–120 Hz y Alto = 120 Hz
     * fijo. Antes tocar el modo solo guardaba el código y dejaba el
     * rango anterior (p. ej. Adaptable 60–120 seguía igual en
     * Estándar y en Alto), así que la pantalla no cambiaba. El rango
     * se ajusta a los Hz reales del panel ([supportedHz] más el
     * máximo recordado [cachedMaxHz], ver [effectiveSupportedHz]):
     * en un panel de 90 Hz, Alto es 90 fijo y Adaptable 60–90; en
     * uno de 120 estando en Estándar (lista recortada a 60), Alto
     * sigue siendo 120 y Adaptable 60–120.
     */
    fun presetRange(
        mode: HzMode,
        supportedHz: List<Int> = emptyList(),
        cachedMaxHz: Int? = null
    ): HzRange {
        val wanted = when (mode) {
            HzMode.ESTANDAR -> HzRange(60, 60)
            HzMode.ADAPTABLE -> HzRange(60, 120)
            HzMode.ALTO -> HzRange(120, 120)
        }
        return snapToSupported(
            wanted, effectiveSupportedHz(supportedHz, cachedMaxHz)
        )
    }

    /** Objetivo completo del preset de [mode]. */
    fun presetTarget(
        mode: HzMode,
        supportedHz: List<Int> = emptyList(),
        cachedMaxHz: Int? = null
    ): HzTarget =
        HzTarget(mode, presetRange(mode, supportedHz, cachedMaxHz))

    /**
     * Rangos por contexto tras tocar un modo: normal, ahorro y
     * batería baja quedan en el preset, para que el monitor no
     * revierta el modo al instante por el contexto (ahorro/baja
     * también 60 en Estándar). Después el usuario puede bajar
     * ahorro/baja con los sliders si quiere.
     */
    fun presetRanges(
        mode: HzMode,
        supportedHz: List<Int> = emptyList(),
        cachedMaxHz: Int? = null
    ): HzRanges {
        val r = presetRange(mode, supportedHz, cachedMaxHz)
        return HzRanges(normal = r, ahorro = r, bateriaBaja = r)
    }

    // ---- Foto única de pantalla Hz (2.7.9) ----
    // Chip + 6 sliders derivan SOLO de esta foto (modo + rangos +
    // control). Antes había tres capas que se pisaban: prefs
    // guardadas, un estado optimista y estado local en cada slider;
    // con prefs incoherentes heredadas (Estándar guardado, sistema
    // Adaptable 0-120, control apagado, Normal mínimo 120) la
    // pantalla mostraba Estándar naranja con sliders a 120, dos
    // chips naranjas por el ripple y etiquetas mezcladas.
    data class HzPhoto(
        val mode: HzMode,
        val ranges: HzRanges,
        val controlOn: Boolean = true
    )

    fun photoFor(mode: HzMode, ranges: HzRanges) =
        HzPhoto(mode, ranges, controlOn = true)

    fun photoFromPrefs(prefs: Prefs) = HzPhoto(
        mode = HzMode.fromCode(prefs.hzModeCode) ?: HzMode.ADAPTABLE,
        ranges = HzRanges(
            normal = HzRange(prefs.hzNormalMin, prefs.hzNormalMax),
            ahorro = HzRange(prefs.hzSaverMin, prefs.hzSaverMax),
            bateriaBaja = HzRange(prefs.hzLowMin, prefs.hzLowMax)
        ),
        controlOn = prefs.hzControlOn
    )

    /** Prefs con los campos Hz de la foto; el resto intacto. */
    fun withPhoto(prefs: Prefs, photo: HzPhoto): Prefs = prefs.copy(
        hzControlOn = photo.controlOn, hzModeCode = photo.mode.code,
        hzNormalMin = photo.ranges.normal.minHz,
        hzNormalMax = photo.ranges.normal.maxHz,
        hzSaverMin = photo.ranges.ahorro.minHz,
        hzSaverMax = photo.ranges.ahorro.maxHz,
        hzLowMin = photo.ranges.bateriaBaja.minHz,
        hzLowMax = photo.ranges.bateriaBaja.maxHz
    )

    /** ¿Las prefs guardadas ya son exactamente esta foto? */
    fun matchesPhoto(prefs: Prefs, photo: HzPhoto): Boolean =
        prefs.hzControlOn == photo.controlOn &&
            prefs.hzModeCode == photo.mode.code &&
            prefs.hzNormalMin == photo.ranges.normal.minHz &&
            prefs.hzNormalMax == photo.ranges.normal.maxHz &&
            prefs.hzSaverMin == photo.ranges.ahorro.minHz &&
            prefs.hzSaverMax == photo.ranges.ahorro.maxHz &&
            prefs.hzLowMin == photo.ranges.bateriaBaja.minHz &&
            prefs.hzLowMax == photo.ranges.bateriaBaja.maxHz

    /**
     * Foto coherente al abrir Mods (2.7.9), normalizando lo
     * heredado sin aplicar nada al sistema:
     *  - Control apagado: manda el modo real del sistema
     *    ([systemMode]) con su preset (Estándar 60/60, Adaptable
     *    60-panel, Alto panel/panel). Lo guardado no se muestra si
     *    contradice al sistema.
     *  - Control encendido: manda lo guardado, pero si es
     *    incoherente con el modo (Estándar con algún slider sobre
     *    60, p. ej. 120) los rangos vuelven al preset del modo.
     *    Rangos personalizados coherentes se respetan (ahorro o
     *    batería baja más bajos que el preset siguen igual).
     * Nunca devuelve Estándar con sliders sobre 60.
     */
    fun normalizedPhoto(
        prefs: Prefs,
        systemMode: HzMode?,
        supportedHz: List<Int> = emptyList(),
        panelMaxHz: Int? = null
    ): HzPhoto {
        if (!prefs.hzControlOn) {
            val mode = systemMode
                ?: HzMode.fromCode(prefs.hzModeCode)
                ?: HzMode.ADAPTABLE
            return HzPhoto(
                mode,
                presetRanges(mode, supportedHz, panelMaxHz),
                controlOn = false
            )
        }
        val stored = photoFromPrefs(prefs)
        val cap = sliderMaxHz(panelMaxHz)
        val ranges = HzRanges(
            normal = clampRange(stored.ranges.normal, cap),
            ahorro = clampRange(stored.ranges.ahorro, cap),
            bateriaBaja = clampRange(stored.ranges.bateriaBaja, cap)
        )
        val incoherent = stored.mode == HzMode.ESTANDAR &&
            listOf(ranges.normal, ranges.ahorro, ranges.bateriaBaja)
                .any { it.minHz > 60 || it.maxHz > 60 }
        return if (incoherent) {
            HzPhoto(
                stored.mode,
                presetRanges(stored.mode, supportedHz, panelMaxHz),
                controlOn = true
            )
        } else {
            stored.copy(ranges = ranges)
        }
    }

    private fun clampRange(range: HzRange, capHz: Int): HzRange {
        val s = range.sanitized()
        val hi = s.maxHz.coerceAtMost(capHz)
        return HzRange(s.minHz.coerceAtMost(hi), hi)
    }

    /**
     * Foto tras mover un slider (al soltar): un solo valor cambia,
     * sin pasar del tope del modo (Estándar nunca sobre 60) ni
     * cruzar el otro extremo del mismo rango.
     */
    fun photoWithSlider(
        photo: HzPhoto,
        context: HzContext,
        isMin: Boolean,
        valueHz: Int,
        panelMaxHz: Int? = null
    ): HzPhoto {
        val cap = if (photo.mode == HzMode.ESTANDAR) 60
            else sliderMaxHz(panelMaxHz)
        val current = photo.ranges.forContext(context)
        val next = if (isMin) {
            HzRange(
                valueHz.coerceIn(MIN_HZ, cap).coerceAtMost(current.maxHz),
                current.maxHz
            )
        } else {
            HzRange(
                current.minHz,
                valueHz.coerceIn(MIN_HZ, cap).coerceAtLeast(current.minHz)
            )
        }
        val ranges = when (context) {
            HzContext.NORMAL -> photo.ranges.copy(normal = next)
            HzContext.AHORRO -> photo.ranges.copy(ahorro = next)
            HzContext.BATERIA_BAJA -> photo.ranges.copy(bateriaBaja = next)
        }
        return photo.copy(ranges = ranges)
    }

    // ---- UI simple 2.8.0: resumen + rango doble por contexto ----
    // La pantalla ya no muestra 6 sliders sueltos mezclados: un
    // segmented de modo (un solo activo), un resumen de 3 líneas
    // (Normal/Ahorro/Batería baja) y, en tarjeta separada, un
    // RangeSlider doble por contexto. Estas funciones puras son
    // lo que esa UI pinta, para probarlas sin Android.

    /** Etiqueta corta de cada contexto, una sola vez por fila. */
    fun contextLabel(context: HzContext): String = when (context) {
        HzContext.NORMAL -> "Normal"
        HzContext.AHORRO -> "Ahorro"
        HzContext.BATERIA_BAJA -> "Batería baja"
    }

    /** Resumen de la foto: 3 líneas, sin etiquetas duplicadas. */
    fun summaryLines(photo: HzPhoto): List<Pair<String, String>> =
        HzContext.entries.map { context ->
            contextLabel(context) to
                photo.ranges.forContext(context).toString()
        }

    /**
     * Tope de la pista de los RangeSlider: SIEMPRE el máximo del
     * panel, también en Estándar. Antes la pista se encogía a 60
     * al tocar Estándar y volvía a 120 en Adaptable/Alto: los 6
     * sliders se reescalaban de golpe y eso se veía como
     * parpadeo/mezcla en el video. El tope del MODO se aplica al
     * valor guardado (photoWithRange), no a la pista.
     */
    fun rangeTrackMaxHz(panelMaxHz: Int?): Int = sliderMaxHz(panelMaxHz)

    /** Tope de valor que el modo permite guardar (Estándar: 60). */
    fun modeValueCapHz(mode: HzMode, panelMaxHz: Int?): Int =
        if (mode == HzMode.ESTANDAR) 60 else sliderMaxHz(panelMaxHz)

    /**
     * Foto tras soltar el RangeSlider de un contexto: cambian los
     * dos extremos a la vez, solo de ese contexto, sin pasar del
     * tope del modo ni cruzar mín>máx. Con el control apagado no
     * cambia nada: la pantalla refleja el sistema y no se aplica
     * ni se guarda un rango desde ahí.
     */
    fun photoWithRange(
        photo: HzPhoto,
        context: HzContext,
        minHz: Int,
        maxHz: Int,
        panelMaxHz: Int? = null
    ): HzPhoto {
        if (!photo.controlOn) return photo
        val cap = modeValueCapHz(photo.mode, panelMaxHz)
        val hi = maxHz.coerceIn(MIN_HZ, cap)
        val lo = minHz.coerceIn(MIN_HZ, cap).coerceAtMost(hi)
        val next = HzRange(lo, hi)
        val ranges = when (context) {
            HzContext.NORMAL -> photo.ranges.copy(normal = next)
            HzContext.AHORRO -> photo.ranges.copy(ahorro = next)
            HzContext.BATERIA_BAJA ->
                photo.ranges.copy(bateriaBaja = next)
        }
        return photo.copy(ranges = ranges)
    }

    /**
     * ¿Tocar [tapped] debe aplicar algo? Tocar el modo ya activo
     * con el control encendido y el sistema en ese modo no hace
     * nada (sin reescritura ni parpadeo); si el control está
     * apagado o el sistema está en otro modo, el toque sí aplica
     * y manda el último toque.
     */
    fun shouldApplyModeTap(
        photo: HzPhoto,
        systemMode: HzMode?,
        tapped: HzMode
    ): Boolean =
        tapped != photo.mode || !photo.controlOn ||
            (systemMode != null && systemMode != tapped)

    // ---- Rangos por contexto: normal / ahorro / batería baja ----

    enum class HzContext { NORMAL, AHORRO, BATERIA_BAJA }

    data class HzRanges(
        val normal: HzRange = HzRange(10, 120),
        val ahorro: HzRange = HzRange(10, 60),
        val bateriaBaja: HzRange = HzRange(10, 60)
    ) {
        fun forContext(context: HzContext): HzRange = when (context) {
            HzContext.NORMAL -> normal
            HzContext.AHORRO -> ahorro
            HzContext.BATERIA_BAJA -> bateriaBaja
        }.sanitized()
    }

    /**
     * Contexto vigente. Prioridad: batería baja (nivel <= umbral y sin
     * cargar) > ahorro de energía del sistema > normal. Cargando no se
     * aplica el rango de batería baja: el cargador ya está reponiendo.
     * Sin nivel conocido (null) no se finge batería baja.
     */
    fun contextFor(
        powerSaveOn: Boolean,
        batteryLevelPct: Int?,
        charging: Boolean,
        lowBatteryPct: Int = DEFAULT_LOW_BATTERY_PCT
    ): HzContext = when {
        !charging && batteryLevelPct != null &&
            batteryLevelPct in 0..lowBatteryPct.coerceIn(1, 100) -> HzContext.BATERIA_BAJA
        powerSaveOn -> HzContext.AHORRO
        else -> HzContext.NORMAL
    }

    // ---- Hz por app ----

    /**
     * Perfil por paquete: modo y/o rango propios. Null en un campo =
     * hereda el objetivo base en ese campo.
     */
    data class AppHzProfile(
        val packageName: String,
        val mode: HzMode? = null,
        val range: HzRange? = null
    ) {
        val isValid: Boolean
            get() = packageName.isNotBlank() &&
                packageName.none { it.isWhitespace() || it == '|' || it == '\n' } &&
                (mode != null || range != null)
    }

    /**
     * Objetivo para la app en primer plano: su perfil si existe y es
     * válido; si no, el objetivo base (así, al salir de una app con
     * perfil, aplicar el resultado restaura el base).
     */
    fun resolveForApp(
        foregroundPackage: String?,
        profiles: List<AppHzProfile>,
        base: HzTarget
    ): HzTarget {
        val profile = foregroundPackage?.let { pkg ->
            profiles.firstOrNull { it.packageName == pkg && it.isValid }
        } ?: return base.sanitized()
        return HzTarget(
            mode = profile.mode ?: base.mode,
            range = (profile.range ?: base.range).sanitized(),
            source = HzSource.APP
        )
    }

    /** Codifica perfiles a texto guardable en preferencias (una línea por app). */
    fun encodeProfiles(profiles: List<AppHzProfile>): String =
        profiles.filter { it.isValid }.joinToString("\n") { p ->
            val r = p.range?.sanitized()
            "${p.packageName}|${p.mode?.code ?: ""}|${r?.minHz ?: ""}|${r?.maxHz ?: ""}"
        }

    /** Lee lo codificado por [encodeProfiles]; líneas rotas se descartan. */
    fun decodeProfiles(text: String?): List<AppHzProfile> {
        if (text.isNullOrBlank()) return emptyList()
        return text.lineSequence().mapNotNull { line ->
            val parts = line.trim().split("|")
            if (parts.size != 4) return@mapNotNull null
            val min = parts[2].toIntOrNull()
            val max = parts[3].toIntOrNull()
            val profile = AppHzProfile(
                packageName = parts[0],
                mode = HzMode.fromCode(parts[1].toIntOrNull()),
                range = if (min != null && max != null) HzRange(min, max) else null
            )
            profile.takeIf { it.isValid }
        }.distinctBy { it.packageName }.toList()
    }

    // ---- AOD Hz bajo ----

    data class AodHzConfig(
        val enabled: Boolean = false,
        val hz: Int = DEFAULT_AOD_HZ,
        /** true = no bajar los Hz del AOD mientras carga. */
        val ignoreWhileCharging: Boolean = true
    ) {
        val sanitizedHz: Int get() = hz.coerceIn(MIN_HZ, MAX_HZ)
    }

    /**
     * Objetivo AOD si toca aplicarlo: AOD activo, función encendida y
     * no (cargando con [AodHzConfig.ignoreWhileCharging]). Fija
     * mín = máx = Hz elegido en modo Alto, que es como el sistema
     * mantiene un valor fijo; el panel puede no bajar tanto y entonces
     * la lectura de vuelta/monitor lo dirá, no se promete el número.
     * Null = no tocar nada (se mantiene/restaura el objetivo base).
     */
    fun aodTarget(config: AodHzConfig, aodActive: Boolean, charging: Boolean): HzTarget? {
        if (!config.enabled || !aodActive) return null
        if (charging && config.ignoreWhileCharging) return null
        val hz = config.sanitizedHz
        return HzTarget(HzMode.ALTO, HzRange(hz, hz), HzSource.AOD)
    }

    // ---- Protección térmica ----

    data class ThermalHzConfig(
        val enabled: Boolean = false,
        val thresholdC: Double = DEFAULT_THERMAL_THRESHOLD_C,
        val limitHz: Int = DEFAULT_THERMAL_LIMIT_HZ,
        val hysteresisC: Double = DEFAULT_THERMAL_HYSTERESIS_C
    )

    data class ThermalDecision(
        /** true si tras esta evaluación el límite térmico queda puesto. */
        val limited: Boolean,
        /** Objetivo resultante (base acotado si [limited], base si no). */
        val target: HzTarget,
        /** true si el estado cambió y hay que escribir en el sistema. */
        val changed: Boolean
    )

    /**
     * Umbral -> limitar; enfriar -> restaurar, con histéresis para no
     * oscilar: limita al llegar a [ThermalHzConfig.thresholdC] y solo
     * restaura al bajar de umbral - histéresis. Sin temperatura
     * conocida (null/NaN) o función apagada no se inventa nada: se
     * mantiene el estado anterior si falta el dato, y se restaura si
     * la función se apagó estando limitada.
     */
    fun evaluateThermal(
        tempC: Double?,
        currentlyLimited: Boolean,
        config: ThermalHzConfig,
        base: HzTarget
    ): ThermalDecision {
        val cleanBase = base.sanitized()
        if (!config.enabled) {
            return ThermalDecision(false, cleanBase, changed = currentlyLimited)
        }
        if (tempC == null || tempC.isNaN()) {
            val target = if (currentlyLimited) thermalCapped(cleanBase, config) else cleanBase
            return ThermalDecision(currentlyLimited, target, changed = false)
        }
        val limited = if (currentlyLimited) {
            tempC > config.thresholdC - config.hysteresisC.coerceAtLeast(0.0)
        } else {
            tempC >= config.thresholdC
        }
        val target = if (limited) thermalCapped(cleanBase, config) else cleanBase
        return ThermalDecision(limited, target, changed = limited != currentlyLimited)
    }

    private fun thermalCapped(base: HzTarget, config: ThermalHzConfig): HzTarget =
        base.copy(
            range = base.range.cappedAt(config.limitHz),
            source = HzSource.TERMICA
        )

    // ---- Resolución completa (prioridades) ----

    /**
     * Objetivo efectivo con todas las capas. Prioridad, de mayor a
     * menor: AOD (pantalla en reposo manda) > protección térmica
     * (acota el máximo de lo que salga de abajo) > perfil de la app en
     * primer plano > rango por contexto (normal/ahorro/batería baja)
     * sobre el modo base. [thermalLimited] es el estado que el
     * llamador mantiene entre lecturas (ver [evaluateThermal]).
     */
    fun resolveEffective(
        baseMode: HzMode,
        ranges: HzRanges,
        context: HzContext,
        foregroundPackage: String? = null,
        profiles: List<AppHzProfile> = emptyList(),
        aod: AodHzConfig = AodHzConfig(),
        aodActive: Boolean = false,
        charging: Boolean = false,
        thermal: ThermalHzConfig = ThermalHzConfig(),
        thermalLimited: Boolean = false,
        supportedHz: List<Int> = emptyList()
    ): HzTarget {
        aodTarget(aod, aodActive, charging)?.let {
            return it.copy(range = snapToSupported(it.range, supportedHz))
        }
        val contextTarget = HzTarget(
            baseMode, ranges.forContext(context), HzSource.CONTEXTO
        )
        var target = resolveForApp(foregroundPackage, profiles, contextTarget)
        if (thermal.enabled && thermalLimited) {
            target = thermalCapped(target, thermal)
        }
        return target.copy(range = snapToSupported(target.range, supportedHz))
    }

    // ---- Foto de los valores del sistema (originales / lectura) ----

    /**
     * Valores tal como están en el sistema. Null = la clave no existe
     * (nunca se escribió o el modelo no la expone); restaurar un null
     * significa borrar la clave, no escribir un número inventado.
     */
    data class HzSnapshot(
        val modeCode: Int? = null,
        val peakHz: Float? = null,
        val minHz: Float? = null
    ) {
        val mode: HzMode? get() = HzMode.fromCode(modeCode)
        val isEmpty: Boolean get() = modeCode == null && peakHz == null && minHz == null

        /** ¿Coincide con [target]? Comparación de Hz redondeada a entero. */
        fun matches(target: HzTarget): Boolean {
            val r = target.range.sanitized()
            return modeCode == target.mode.code &&
                peakHz?.roundToInt() == r.maxHz &&
                minHz?.roundToInt() == r.minHz
        }
    }

    /** Codifica una foto para guardarla (originales) en preferencias. */
    fun encodeSnapshot(snapshot: HzSnapshot): String =
        "${snapshot.modeCode ?: ""}|${snapshot.peakHz ?: ""}|${snapshot.minHz ?: ""}"

    fun decodeSnapshot(text: String?): HzSnapshot? {
        if (text.isNullOrBlank()) return null
        val parts = text.trim().split("|")
        if (parts.size != 3) return null
        return HzSnapshot(
            modeCode = parts[0].toIntOrNull(),
            peakHz = parts[1].toFloatOrNull(),
            minHz = parts[2].toFloatOrNull()
        )
    }

    // ---- Plan de escrituras ----

    enum class HzTable { SECURE, SYSTEM }

    /** Una escritura concreta; [value] null = borrar la clave. */
    data class HzWrite(val table: HzTable, val key: String, val value: String?)

    const val KEY_MODE = "refresh_rate_mode"
    const val KEY_PEAK = "peak_refresh_rate"
    const val KEY_MIN = "min_refresh_rate"

    /**
     * Escrituras para llegar de [current] a [target] (2.7.7): el
     * MODO va primero y el rango después. Samsung reescribe
     * peak/min a sus valores por defecto al cambiar
     * `refresh_rate_mode`; escribir el rango antes y el modo al
     * final (como hasta 2.7.6) hacía que el sistema pisara el
     * rango recién escrito, la lectura de vuelta no confirmaba,
     * la vuelta atrás peleaba con el sistema y los sliders
     * revertían (video del usuario: Adaptable con todo a 120,
     * Estándar sin bajar). Dentro del rango se mantiene el orden
     * seguro mín/máx. Solo incluye lo que de verdad cambia.
     */
    fun planWrites(current: HzSnapshot, target: HzTarget): List<HzWrite> {
        val r = target.range.sanitized()
        val peakWrite = HzWrite(HzTable.SYSTEM, KEY_PEAK, "${r.maxHz}.0")
        val minWrite = HzWrite(HzTable.SYSTEM, KEY_MIN, "${r.minHz}.0")
        val writes = mutableListOf<HzWrite>()
        val currentMin = current.minHz?.roundToInt()
        val currentPeak = current.peakHz?.roundToInt()
        val rangeWrites = when {
            currentMin != null && r.maxHz < currentMin -> listOf(minWrite, peakWrite)
            currentPeak != null && r.minHz > currentPeak -> listOf(peakWrite, minWrite)
            else -> listOf(peakWrite, minWrite)
        }
        if (current.modeCode != target.mode.code) {
            writes += HzWrite(HzTable.SECURE, KEY_MODE, target.mode.code.toString())
        }
        for (w in rangeWrites) {
            val already = when (w.key) {
                KEY_PEAK -> currentPeak == r.maxHz
                else -> currentMin == r.minHz
            }
            if (!already) writes += w
        }
        return writes
    }

    /** Escrituras para volver a una foto guardada (restaurar originales). */
    fun planRestore(current: HzSnapshot, original: HzSnapshot): List<HzWrite> {
        val writes = mutableListOf<HzWrite>()
        // Mismo cuidado de orden que en planWrites, con los valores destino.
        val targetPeak = original.peakHz?.roundToInt()
        val targetMin = original.minHz?.roundToInt()
        val currentMin = current.minHz?.roundToInt()
        val currentPeak = current.peakHz?.roundToInt()
        val peakWrite = HzWrite(
            HzTable.SYSTEM, KEY_PEAK,
            original.peakHz?.let { formatHzValue(it) }
        )
        val minWrite = HzWrite(
            HzTable.SYSTEM, KEY_MIN,
            original.minHz?.let { formatHzValue(it) }
        )
        val rangeWrites = when {
            targetPeak != null && currentMin != null && targetPeak < currentMin ->
                listOf(minWrite, peakWrite)
            targetMin != null && currentPeak != null && targetMin > currentPeak ->
                listOf(peakWrite, minWrite)
            else -> listOf(peakWrite, minWrite)
        }
        if (current.modeCode != original.modeCode) {
            writes += HzWrite(
                HzTable.SECURE, KEY_MODE, original.modeCode?.toString()
            )
        }
        for (w in rangeWrites) {
            val already = when (w.key) {
                KEY_PEAK -> sameHz(current.peakHz, original.peakHz)
                else -> sameHz(current.minHz, original.minHz)
            }
            if (!already) writes += w
        }
        return writes
    }

    /** Valor tal como lo espera el sistema: "120.0", "59.94" si venía así. */
    fun formatHzValue(hz: Float): String =
        if (hz == hz.roundToInt().toFloat()) "${hz.roundToInt()}.0" else hz.toString()

    private fun sameHz(a: Float?, b: Float?): Boolean = when {
        a == null && b == null -> true
        a == null || b == null -> false
        else -> abs(a - b) < 0.01f
    }

    /**
     * Verificación honesta: claves pedidas que la lectura de vuelta no
     * confirma. Vacío = todo confirmado por el sistema.
     */
    fun unverifiedWrites(writes: List<HzWrite>, readBack: HzSnapshot): List<HzWrite> =
        writes.filter { w ->
            when (w.key) {
                KEY_MODE -> readBack.modeCode != w.value?.toIntOrNull()
                KEY_PEAK -> !sameHz(readBack.peakHz, w.value?.toFloatOrNull())
                KEY_MIN -> !sameHz(readBack.minHz, w.value?.toFloatOrNull())
                else -> true
            }
        }

    /**
     * Confirmación real de un objetivo (2.7.7): el modo y el tope
     * (peak) mandan. El mínimo lo normaliza Samsung según el modo
     * (en Adaptable el panel baja a 10/24 Hz aunque se pida 60),
     * así que exigir el mínimo exacto declaraba «rechazado» un
     * cambio que sí se aplicó y disparaba la vuelta atrás que
     * peleaba con el sistema. El rango real se lee de la foto y
     * se muestra tal cual, sin fingir el mínimo pedido.
     */
    fun targetConfirmed(target: HzTarget, readBack: HzSnapshot): Boolean =
        readBack.modeCode == target.mode.code &&
            readBack.peakHz?.roundToInt() == target.range.sanitized().maxHz

    /** Rango real según la foto del sistema, para mostrarlo honesto. */
    fun actualRangeText(snapshot: HzSnapshot): String {
        val peak = snapshot.peakHz?.roundToInt()
        val min = snapshot.minHz?.roundToInt()
        return when {
            peak == null && min == null -> "sin claves de rango"
            min == null -> "hasta $peak Hz"
            peak == null -> "desde $min Hz"
            min == peak -> "$peak Hz"
            else -> "$min–$peak Hz"
        }
    }
}
