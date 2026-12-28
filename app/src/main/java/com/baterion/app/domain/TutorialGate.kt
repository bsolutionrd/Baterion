package com.baterion.app.domain

/**
 * Tutorial solo en la primera instalación (2.6.3).
 *
 * Antes se mostraba si `tutorialSeenVersion < 800` mirando el estado
 * inicial, antes de que DataStore cargara las preferencias guardadas:
 * ese estado inicial vale 0, así que salía en cada apertura tras
 * actualizar. Ahora la decisión exige preferencias ya cargadas y una
 * instalación nueva de verdad (primera instalación = última
 * actualización). Quien ya tenía la app se marca como visto sin
 * mostrar nada; el tutorial sigue en Ajustes.
 */
object TutorialGate {

    /** Valor que se guarda al marcar el tutorial como visto. */
    const val SEEN_VERSION = 803

    /**
     * ¿Es una instalación nueva? Android pone la misma hora en
     * primera instalación y última actualización; al actualizar, la
     * segunda avanza. Tolerancia pequeña por redondeos del sistema.
     */
    fun isFreshInstall(firstInstallMs: Long, lastUpdateMs: Long): Boolean =
        firstInstallMs > 0L && lastUpdateMs > 0L &&
            kotlin.math.abs(lastUpdateMs - firstInstallMs) <= 2_000L

    /**
     * ¿Mostrar el tutorial automáticamente? Solo con preferencias
     * cargadas, sin haberlo visto y en instalación nueva. Nunca al
     * actualizar, aunque el flag venga a 0 de una versión anterior.
     */
    fun shouldAutoShow(
        prefsLoaded: Boolean,
        tutorialSeenVersion: Int,
        freshInstall: Boolean
    ): Boolean =
        prefsLoaded && tutorialSeenVersion <= 0 && freshInstall

    /**
     * ¿Marcar visto sin mostrar? Si ya se vio en una versión anterior
     * (flag > 0 no hace falta tocarlo) o si la app ya existía antes
     * de esta versión, se migra el flag para que nunca salga solo.
     */
    fun shouldMigrateSeen(
        prefsLoaded: Boolean,
        tutorialSeenVersion: Int,
        freshInstall: Boolean
    ): Boolean =
        prefsLoaded && tutorialSeenVersion < SEEN_VERSION && !freshInstall
}
