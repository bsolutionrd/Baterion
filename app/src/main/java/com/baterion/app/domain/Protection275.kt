package com.baterion.app.domain

/**
 * Guardia de la protección de batería de Samsung (2.7.5). Lógica
 * pura, sin Android, para probarla en tests JVM.
 *
 * `global protect_battery` no es un sí/no: 1 = Máxima, 0 = apagada
 * y otros valores son el modo que el usuario eligió en Samsung
 * (Básica/Estándar: 3 en One UI 8, 4 en One UI 9/Android 17 según
 * lecturas de la comunidad en Galaxy; 2 fue Adaptable en versiones
 * anteriores). Antes Baterion trataba todo lo que no fuera 1 como
 * «Samsung lo reinició, reaplicar Máxima», así que si el usuario
 * ponía Básica en Samsung y «Limitar carga» estaba apagado pero
 * alguna función con límite seguía activa (horario múltiple,
 * Wi-Fi, cine, inalámbrico, carga completa a su hora…), el monitor
 * volvía a poner Máxima y pisaba su elección.
 *
 * Reglas ahora:
 * - Básica (o cualquier modo distinto de 0/1) se respeta siempre
 *   en automático: el monitor no escribe nada. Solo un toque
 *   explícito en Baterion («Aplicar límite», activar un perfil/
 *   ultra, pausa por calor) puede poner Máxima encima.
 * - Con «Limitar carga» apagado y sin función explícita activa, el
 *   monitor no reaplica Máxima.
 * - Las funciones que el usuario activó explícitamente y siguen
 *   activas (horarios múltiples, límite por Wi-Fi, cine,
 *   inalámbrico, carga completa a tu hora, perfiles/ultra) pueden
 *   aplicar su límite mientras estén activas, pero tampoco pisan
 *   Básica.
 * - Un límite de 100% no se escribe como Máxima 100: es «sin
 *   límite». Si la Máxima puesta la puso Baterion (marca propia
 *   con su umbral) y ya no toca, se retira; si no hay marca, no se
 *   toca lo que haya puesto el usuario en Samsung.
 * - Una marca vieja de horario (`schedule_limit_applied`) sin
 *   marca propia se limpia sin escribir: nunca se desactiva
 *   Básica por limpiar una marca.
 */
object Protection275 {

    enum class SamsungMode { MAXIMA, APAGADA, BASICA_O_OTRO, DESCONOCIDA }

    fun classify(protectBattery: Int?): SamsungMode = when (protectBattery) {
        1 -> SamsungMode.MAXIMA
        0 -> SamsungMode.APAGADA
        null -> SamsungMode.DESCONOCIDA
        else -> SamsungMode.BASICA_O_OTRO
    }

    /** Texto simple para la UI, sin inventar el nombre exacto. */
    fun label(protectBattery: Int?, threshold: Int?): String = when (classify(protectBattery)) {
        SamsungMode.MAXIMA -> "Máxima" + (threshold?.let { " · $it%" } ?: "")
        SamsungMode.APAGADA -> "Apagada"
        SamsungMode.BASICA_O_OTRO -> "Básica (la pusiste en Samsung)"
        SamsungMode.DESCONOCIDA -> "No detectada en este teléfono"
    }

    enum class GuardAction {
        /** Escribir Máxima con el límite vigente y verificar. */
        APLICAR_MAXIMA,

        /** Ya está como toca; solo refrescar la marca propia. */
        YA_ESTA,

        /** Samsung muestra Básica/otro modo: no escribir nada. */
        RESPETAR_BASICA,

        /** Sin límite vigente: no escribir nada. */
        NO_TOCAR,

        /** Limpiar marcas viejas sin escribir en Samsung. */
        LIMPIAR_MARCAS_SIN_TOCAR,

        /** Retirar la Máxima que puso Baterion (marca coincide). */
        RETIRAR_MAXIMA_PROPIA
    }

    /**
     * Decisión del monitor antes de escribir `protect_battery`.
     * [appliedByBaterionThreshold] es el umbral de la Máxima que
     * Baterion confirmó haber puesto, o null si no hay marca.
     * [explicitFeatureActive] = una función con límite que el
     * usuario activó sigue activa (ver cabecera).
     */
    fun guard(
        chargeLimitOn: Boolean,
        explicitFeatureActive: Boolean,
        limitPct: Int?,
        sysProtect: Int?,
        sysThreshold: Int?,
        sysRecharge: Int?,
        rechargePct: Int,
        applyRecharge: Boolean,
        appliedByBaterionThreshold: Int?,
        scheduleFlag: Boolean
    ): GuardAction {
        // Básica manda sobre todo lo automático, también sobre las
        // funciones explícitas: el usuario la eligió en Samsung.
        if (classify(sysProtect) == SamsungMode.BASICA_O_OTRO) {
            return GuardAction.RESPETAR_BASICA
        }
        val ownMaximum = sysProtect == 1 &&
            appliedByBaterionThreshold != null &&
            sysThreshold == appliedByBaterionThreshold
        if (limitPct == null || limitPct >= 100) {
            // Sin límite (o 100 = cargar completo): solo se retira
            // la Máxima propia confirmada; lo demás no se toca y
            // las marcas viejas se limpian sin escribir.
            return when {
                ownMaximum -> GuardAction.RETIRAR_MAXIMA_PROPIA
                scheduleFlag || appliedByBaterionThreshold != null ->
                    GuardAction.LIMPIAR_MARCAS_SIN_TOCAR
                else -> GuardAction.NO_TOCAR
            }
        }
        if (!chargeLimitOn && !explicitFeatureActive) {
            // «Limitar carga» apagado y nada explícito activo: el
            // monitor no pone Máxima aunque quede un límite
            // calculado de otra época.
            return if (scheduleFlag || appliedByBaterionThreshold != null) {
                GuardAction.LIMPIAR_MARCAS_SIN_TOCAR
            } else {
                GuardAction.NO_TOCAR
            }
        }
        return if (Calc.chargeLimitNeedsReapply(
                true, sysProtect, sysThreshold, sysRecharge,
                limitPct, rechargePct, applyRecharge
            )
        ) {
            GuardAction.APLICAR_MAXIMA
        } else {
            GuardAction.YA_ESTA
        }
    }
}
