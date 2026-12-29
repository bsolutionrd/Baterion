package com.baterion.app.domain

/**
 * Vigilante de apps gastonas (2.7.5). Lógica pura, sin Android.
 *
 * Android no expone el consumo exacto por app a apps normales, así
 * que la detección es una **estimación por tiempo de uso** (fondo
 * visible + pantalla en las últimas 24 h), nunca mAh exactos. Con
 * Shizuku, la desactivación es reposo profundo de Android (cubo
 * restringido) + `appops RUN_IN_BACKGROUND ignore`, verificado por
 * lectura de vuelta; sin Shizuku solo hay aviso y guía a los
 * ajustes de Samsung. Nunca se toca una app del sistema, una
 * crítica (mensajería, llamadas, alarma, teclado, inicio), una de
 * la lista blanca del usuario ni la que está en uso ahora.
 */
object AppWatcher275 {

    const val DEFAULT_BG_MINUTES = 120
    const val DEFAULT_SCREEN_MINUTES = 240

    /** Fondo mínimo para que una app de mucha pantalla cuente. */
    const val SCREEN_MIN_BG_MINUTES = 30L

    /** No tocar una app usada hace menos de esto (está «en uso»). */
    const val RECENT_USE_MS = 15L * 60_000L

    /** Máximo de apps restringidas por revisión. */
    const val MAX_PER_CHECK = 3

    enum class Reason(val label: String) {
        FONDO("mucho tiempo en segundo plano"),
        PANTALLA("mucho tiempo en pantalla y sigue en fondo")
    }

    data class Candidate(
        val packageName: String,
        val label: String,
        val fgMinutes: Long,
        val bgMinutes: Long,
        val reason: Reason
    ) {
        /** Texto honesto, con la estimación etiquetada. */
        fun describe(): String =
            "$label: ${Calc.fmtDuration(bgMinutes)} en segundo plano y " +
                "${Calc.fmtDuration(fgMinutes)} en pantalla en 24 h " +
                "(estimación por tiempo de uso, no mAh exactos)."
    }

    /**
     * Apps candidatas a restringir. [foregroundPackage] y el uso
     * reciente protegen la app en uso; [whitelist] y [critical]
     * son paquetes que nunca se tocan; las del sistema tampoco.
     * Orden: más fondo primero.
     */
    fun candidates(
        apps: List<AppUsage>,
        bgThresholdMinutes: Int,
        screenThresholdMinutes: Int,
        whitelist: Set<String>,
        critical: Set<String>,
        foregroundPackage: String?,
        now: Long
    ): List<Candidate> {
        val bgThr = bgThresholdMinutes.coerceIn(15, 24 * 60).toLong()
        val screenThr = screenThresholdMinutes.coerceIn(30, 24 * 60).toLong()
        return apps.asSequence()
            .filter { app ->
                !app.systemApp &&
                    app.packageName !in whitelist &&
                    app.packageName !in critical &&
                    app.packageName != foregroundPackage &&
                    (app.lastUsed <= 0L || now - app.lastUsed >= RECENT_USE_MS)
            }
            .mapNotNull { app ->
                val reason = when {
                    app.bgMinutes >= bgThr -> Reason.FONDO
                    app.fgMinutes >= screenThr &&
                        app.bgMinutes >= SCREEN_MIN_BG_MINUTES -> Reason.PANTALLA
                    else -> null
                } ?: return@mapNotNull null
                Candidate(
                    app.packageName, app.label,
                    app.fgMinutes, app.bgMinutes, reason
                )
            }
            .sortedWith(
                compareByDescending<Candidate> { it.bgMinutes }
                    .thenByDescending { it.fgMinutes }
            )
            .take(MAX_PER_CHECK)
            .toList()
    }

    /**
     * Paquetes críticos conocidos que nunca se restringen solos:
     * mensajería y llamadas frecuentes. La capa de datos añade los
     * predeterminados del teléfono (inicio, teclado, SMS, teléfono)
     * y todo lo del sistema queda fuera por [AppUsage.systemApp].
     */
    val KNOWN_CRITICAL: Set<String> = setOf(
        "com.whatsapp", "com.whatsapp.w4b",
        "org.telegram.messenger", "org.thoughtcrime.securesms",
        "com.facebook.orca", "com.instagram.android",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.google.android.dialer", "com.samsung.android.dialer",
        "com.android.dialer", "com.android.systemui",
        "com.google.android.deskclock", "com.samsung.android.app.clockpackage",
        "com.android.chrome", "com.sec.android.app.sbrowser"
    )

    // ---- Registro de lo desactivado (para reactivar) ----

    enum class EntryState { RESTRINGIDA, AVISADA, REACTIVADA, FALLO }

    data class Entry(
        val packageName: String,
        val label: String,
        val atMs: Long,
        val reason: Reason,
        val fgMinutes: Long,
        val bgMinutes: Long,
        /** Cubo de reposo que tenía antes (shellName), si se leyó. */
        val bucketBefore: String?,
        val state: EntryState,
        val detail: String = ""
    )

    /** Una línea por entrada; `|` y saltos se sanean al codificar. */
    fun encodeLog(entries: List<Entry>): String =
        entries.take(50).joinToString("\n") { e ->
            listOf(
                e.packageName, clean(e.label), e.atMs.toString(),
                e.reason.name, e.fgMinutes.toString(),
                e.bgMinutes.toString(), e.bucketBefore ?: "",
                e.state.name, clean(e.detail)
            ).joinToString("|")
        }

    fun decodeLog(text: String?): List<Entry> {
        if (text.isNullOrBlank()) return emptyList()
        return text.lineSequence().mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 8) return@mapNotNull null
            val reason = Reason.entries.firstOrNull { it.name == p[3] }
                ?: return@mapNotNull null
            val state = EntryState.entries.firstOrNull { it.name == p[7] }
                ?: return@mapNotNull null
            Entry(
                packageName = p[0],
                label = p[1].ifBlank { p[0] },
                atMs = p[2].toLongOrNull() ?: return@mapNotNull null,
                reason = reason,
                fgMinutes = p[4].toLongOrNull() ?: 0L,
                bgMinutes = p[5].toLongOrNull() ?: 0L,
                bucketBefore = p[6].takeIf { it.isNotBlank() },
                state = state,
                detail = p.getOrNull(8) ?: ""
            )
        }.toList()
    }

    private fun clean(text: String): String =
        text.replace("|", " ").replace("\n", " ").trim()

    /**
     * ¿Ya se trató esta app en las últimas 24 h? Incluye las
     * reactivadas: tras reactivarla (a mano o sola) hay un día de
     * gracia para no volver a restringirla al instante por el
     * consumo viejo de la ventana de 24 h.
     */
    fun recentlyHandled(entries: List<Entry>, packageName: String, now: Long): Boolean =
        entries.any {
            it.packageName == packageName &&
                now - it.atMs in 0 until 24L * 3600_000L
        }

    enum class ReactivateDecision {
        /** El usuario la abrió: reactivar ya. */
        REACTIVAR_ABIERTA,

        /** Pasó el tiempo de calma y ya no consume: reactivar. */
        REACTIVAR_CALMA,

        /** Sigue restringida por ahora. */
        MANTENER
    }

    /**
     * Cuándo despertar una app restringida (2.7.5): si el usuario
     * la abre, se reactiva al momento; si pasa el tiempo de calma
     * configurable y su consumo reciente ya bajó, también. Nunca
     * queda dormida para siempre: cada revisión lo vuelve a mirar
     * y en cuanto deje de consumir se reactiva sola.
     * [recentBgMinutes]/[recentFgMinutes] son el uso desde que se
     * restringió (estimación por tiempo de uso).
     */
    fun reactivateDecision(
        entry: Entry,
        now: Long,
        calmHours: Int,
        foregroundPackage: String?,
        lastUsedMs: Long,
        recentBgMinutes: Long,
        recentFgMinutes: Long
    ): ReactivateDecision {
        if (entry.state != EntryState.RESTRINGIDA) {
            return ReactivateDecision.MANTENER
        }
        if (foregroundPackage == entry.packageName ||
            lastUsedMs > entry.atMs
        ) {
            return ReactivateDecision.REACTIVAR_ABIERTA
        }
        val calmMs = calmHours.coerceIn(1, 72) * 3600_000L
        val calmElapsed = now - entry.atMs >= calmMs
        val quiet = recentBgMinutes < 30L && recentFgMinutes < 30L
        return if (calmElapsed && quiet) {
            ReactivateDecision.REACTIVAR_CALMA
        } else {
            ReactivateDecision.MANTENER
        }
    }

    /** Lista blanca guardada como paquetes separados por comas. */
    fun decodeWhitelist(text: String?): Set<String> =
        text.orEmpty().split(",").map { it.trim() }
            .filter { it.isNotEmpty() }.toSet()

    fun encodeWhitelist(packages: Set<String>): String =
        packages.sorted().joinToString(",")
}
