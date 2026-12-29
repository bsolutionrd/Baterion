package com.baterion.app.domain

import java.text.Normalizer

/**
 * Buscador de Ajustes (2.6.4): lógica pura, sin Android, para poder
 * probarla en tests. Filtra el catálogo de funciones reales de la app
 * por texto sin acentos y por palabras clave (sinónimos), y cada
 * resultado lleva a un destino real: una tarjeta de Ajustes (scroll),
 * Mods, el tutorial o la pestaña donde vive la función.
 */
object SettingsSearch {

    enum class Destination(val label: String) {
        AJUSTES("Ajustes"),
        MODS("Mods"),
        TUTORIAL("Tutorial"),
        SALUD("Salud"),
        CARGANDO("Cargando"),
        DRENAJE("Drenaje"),
        USO("Uso")
    }

    /**
     * @param section id de la tarjeta de Ajustes a la que hacer scroll;
     * solo se usa cuando [destination] es [Destination.AJUSTES].
     * @param keywords sinónimos y palabras con las que la gente busca
     * la función aunque no salgan en el título (sin acentos da igual:
     * todo se normaliza antes de comparar).
     */
    data class Entry(
        val id: String,
        val title: String,
        val detail: String,
        val destination: Destination,
        val section: String? = null,
        val keywords: String = "",
        /** Empujón de relevancia para la función principal de un tema:
         * buscar «limite» debe poner «Limitar carga» antes que los
         * horarios de límite, aunque su título no lleve la palabra. */
        val priority: Int = 0
    )

    /** Minúsculas, sin acentos ni signos: «Límite» y «limite» coinciden. */
    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        val withoutMarks = decomposed.replace(Regex("\\p{Mn}+"), "")
        return withoutMarks
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex(" +"), " ")
    }

    /**
     * Resultados para [query]: cada palabra escrita tiene que aparecer
     * (como parte de una palabra vale) en el título, el detalle o las
     * palabras clave. Ordena por relevancia: título primero, luego
     * palabras clave, luego detalle; a igualdad, orden del catálogo.
     * Consulta vacía = sin resultados (la pantalla no muestra nada).
     */
    fun search(
        query: String,
        catalog: List<Entry> = CATALOG,
        limit: Int = 12
    ): List<Entry> {
        val tokens = normalize(query).split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        return catalog.withIndex()
            .mapNotNull { (index, entry) ->
                val title = normalize(entry.title)
                val detail = normalize(entry.detail)
                val keywords = normalize(entry.keywords)
                val destination = normalize(entry.destination.label)
                var score = entry.priority
                for (token in tokens) {
                    score += when {
                        title == token -> 100
                        title.startsWith(token) -> 60
                        title.split(' ').any { it.startsWith(token) } -> 50
                        title.contains(token) -> 40
                        keywords.split(' ').any { it.startsWith(token) } -> 30
                        keywords.contains(token) -> 20
                        detail.contains(token) -> 10
                        destination.contains(token) -> 5
                        else -> return@mapNotNull null
                    }
                }
                Triple(score, index, entry)
            }
            .sortedWith(compareByDescending<Triple<Int, Int, Entry>> { it.first }
                .thenBy { it.second })
            .take(limit)
            .map { it.third }
    }

    private fun ajustes(
        id: String, title: String, detail: String, section: String,
        keywords: String = ""
    ) = Entry(id, title, detail, Destination.AJUSTES, section, keywords)

    private fun mods(
        id: String, title: String, detail: String, keywords: String = ""
    ) = Entry(id, title, detail, Destination.MODS, keywords = keywords)

    private fun tab(
        id: String, title: String, detail: String,
        destination: Destination, keywords: String = "",
        priority: Int = 0
    ) = Entry(id, title, detail, destination, keywords = keywords, priority = priority)

    /**
     * Catálogo amplio de funciones reales. El detalle dice dónde vive
     * cada una; el destino es la tarjeta/pestaña real, no una promesa.
     */
    val CATALOG: List<Entry> = listOf(
        // ---------- Ajustes (scroll a la tarjeta) ----------
        ajustes(
            "info_bateria", "Info de la batería",
            "Nivel, voltaje, temperatura, ciclos y capacidad original",
            "info_bateria",
            "voltaje mah ciclos capacidad contador tecnologia fuente datos crudos"
        ),
        ajustes(
            "temperatura_telefono", "Temperatura del teléfono",
            "Batería, procesador y nivel de calor",
            "temperatura_telefono",
            "cpu calor termico procesador grados caliente"
        ),
        ajustes(
            "telefono", "Teléfono",
            "Modelo, Android y compilación de tu equipo",
            "telefono",
            "modelo android sdk compilacion equipo dispositivo"
        ),
        ajustes(
            "idioma", "Idioma y repetir configuración",
            "Idioma de la app y asistente inicial otra vez",
            "idioma",
            "espanol lenguaje asistente inicial configuracion setup empezar"
        ),
        ajustes(
            "tema", "Tema",
            "Blanco, gris oscuro, negro AMOLED o Liquid Glass",
            "tema",
            "apariencia color oscuro claro amoled cristal glass modo noche"
        ),
        ajustes(
            "diagnostico", "Enviar comentarios / diagnóstico",
            "Comparte un diagnóstico de batería y teléfono",
            "diagnostico",
            "soporte reporte compartir comentarios ayuda problema"
        ),
        ajustes(
            "modo_avanzado", "Modo avanzado y Shizuku",
            "Permiso único para wakelocks, límite y modo de paso",
            "modo_avanzado",
            "shizuku wakelocks permiso depuracion inalambrica wireless debugging avanzado"
        ),
        ajustes(
            "monitor", "Monitor de batería",
            "Registro de nivel y notificación permanente",
            "monitor",
            "notificacion permanente ocultar registro sin restricciones segundo plano"
        ),
        ajustes(
            "alertas", "Alertas de carga y temperatura",
            "Avisos al llegar a un % o a una temperatura",
            "alertas",
            "aviso alarma porcentaje calor grados reloj notificacion"
        ),
        ajustes(
            "cable_malo", "Detector de cable malo",
            "Avisa si la carga se corta y vuelve varias veces",
            "alertas",
            "cable puerto cortes conexion falso contacto"
        ),
        ajustes(
            "resumen_semanal", "Resumen semanal",
            "Drenaje, salud y ciclos de la semana en una notificación",
            "alertas",
            "semana resumen notificacion dia hora"
        ),
        ajustes(
            "modo_bolsillo", "Modo bolsillo",
            "Avisa si la pantalla sigue encendida y tapada",
            "alertas",
            "bolsillo bolso proximidad pantalla tapada"
        ),
        ajustes(
            "acceso_uso", "Acceso al uso",
            "Permiso para estimar qué apps consumen más",
            "acceso_uso",
            "permiso uso apps usage access estadisticas"
        ),
        ajustes(
            "consumo_nocturno", "Consumo nocturno y resumen de la mañana",
            "Cuánto baja mientras duermes y aviso al despertar",
            "consumo_nocturno",
            "noche dormir manana resumen despertar drenaje nocturno"
        ),
        ajustes(
            "alerta_drenaje", "Alerta de drenaje anormal",
            "Aviso si con pantalla apagada drena más de 1,5 %/h",
            "consumo_nocturno",
            "drenaje anormal sospechosa pantalla apagada aviso noche"
        ),
        ajustes(
            "widget", "Widgets y tiles",
            "Widget completo, de carga y tiles de ajustes rápidos",
            "widget",
            "widget pantalla inicio tiles ajustes rapidos acceso directo"
        ),
        ajustes(
            "actualizaciones", "Actualizaciones",
            "Buscar e instalar la versión nueva dentro de la app",
            "actualizaciones",
            "version nueva actualizar descargar apk novedades update"
        ),
        ajustes(
            "apoya", "Apoya el proyecto",
            "Donación vía GitHub Sponsors",
            "apoya",
            "donar donacion sponsors apoyar"
        ),
        ajustes(
            "historial", "Tu historial: exportar e importar",
            "Respaldo de tu historial en un archivo tuyo",
            "historial",
            "respaldo backup copia exportar importar recuperar archivo cambiar telefono"
        ),
        ajustes(
            "versiones_atajos", "Versiones y atajos",
            "Historial de versiones, atajos y Rutinas de Samsung",
            "versiones",
            "versiones atajos rutinas bixby icono privacidad"
        ),

        ajustes(
            "iconos_barra_266", "Iconos de la barra",
            "Ocultar alarma, NFC, Bluetooth y más iconos del sistema",
            "iconos_barra_266",
            "iconos barra estado alarma nfc bluetooth wifi ocultar"
        ),
        ajustes(
            "dnd_noche_266", "No molestar al cargar de noche",
            "Horario configurable, restaura al desconectar",
            "dnd_noche_266",
            "no molestar noche cargar silencio horario dnd"
        ),
        ajustes(
            "despertares_266", "Apps que despiertan el teléfono",
            "Wakelocks reales o estimación etiquetada",
            "despertares_266",
            "despierta wakelock reposo app noche"
        ),
        ajustes(
            "historial_carga_266", "Historial de carga por día",
            "Gráfica de cargas, temperatura y vatios por día",
            "historial_carga_266",
            "historial carga dia grafica sesiones"
        ),
        ajustes(
            "cargador_lento_266", "Cargador lento",
            "Compara esta carga con tu mejor carga",
            "cargador_lento_266",
            "cargador lento vatios mejor carga aviso"
        ),
        ajustes(
            "widget_salud_limite_266", "Widget salud y límite",
            "Salud real y límite vigente en pantalla de inicio",
            "widget_salud_limite_266",
            "widget salud limite inicio bloqueo"
        ),
        ajustes(
            "copia_saf_266", "Copia automática verificada",
            "Archivo tuyo vía SAF, leído de vuelta al escribir",
            "copia_saf_266",
            "copia respaldo saf archivo drive automatica verificada"
        ),
        ajustes(
            "prueba_drenaje_266", "Prueba guiada de drenaje",
            "Antes y después con condiciones y margen",
            "prueba_drenaje_266",
            "prueba drenaje antes despues reposo guiada"
        ),
        ajustes(
            "salud_rapida_266", "Salud que baja rápido",
            "Aviso si la salud cae en un mes",
            "salud_rapida_266",
            "salud baja rapido mes aviso caida"
        ),
        ajustes(
            "modo_viaje_266", "Modo viaje de un toque",
            "Límite 100 y radios, reversible",
            "modo_viaje_266",
            "viaje un toque limite radios datos reversible"
        ),

        // ---------- Mods (navegación existente) ----------
        mods(
            "mods", "Mods",
            "Hz, doze, perfiles, radios, ultra ahorro y más",
            "mods modificaciones extras avanzado"
        ),
        mods(
            "interruptor_maestro", "Interruptor maestro de Mods",
            "Apaga todo y restaura los valores originales",
            "maestro restaurar original apagar todo deshacer revertir"
        ),
        mods(
            "hz_pantalla", "Hz de la pantalla",
            "Modo y rangos de refresco normal, ahorro y batería baja",
            "hz hercios refresco pantalla 60 90 120 fluidez tasa estandar adaptable alto modo"
        ),
        mods(
            "hz_por_app", "Hz por app",
            "Refresco distinto según la app que uses",
            "hz hercios refresco app juego pantalla"
        ),
        mods(
            "aod_termica", "AOD y protección térmica",
            "Always On Display con Hz bajos y límite por calor",
            "aod always on display pantalla siempre encendida calor termica hz"
        ),
        mods(
            "doze", "Pantalla apagada y doze",
            "Doze rápido, lista blanca y registros",
            "doze suspension profunda reposo pantalla apagada lista blanca ahorro sincronizacion"
        ),
        mods(
            "horarios_limite", "Horarios múltiples de límite",
            "Varios horarios de límite de carga con precedencia",
            "horarios limite carga noche dia programar"
        ),
        mods(
            "info_sistema", "Información de batería del sistema",
            "Lo que Android declara de tu batería",
            "info sistema bateria datos android"
        ),
        mods(
            "extras", "Extras de Mods",
            "Animaciones, brillo extra, resolución y velocidad de red",
            "animaciones brillo extra resolucion qhd fhd velocidad red actividades redimensionables pantalla dividida"
        ),
        mods(
            "perfiles", "Perfiles Casa, Trabajo, Juego y Viaje",
            "Perfiles completos por hora y por app",
            "perfiles casa trabajo juego viaje horario app"
        ),
        mods(
            "radios", "Radios al dormir",
            "Datos, 5G, Wi-Fi, Bluetooth y NFC con pantalla apagada",
            "radios datos 5g wifi bluetooth nfc dormir pantalla apagada"
        ),
        mods(
            "ultra_ahorro", "Ultra ahorro propio",
            "Ahorro fuerte y reversible de Baterion",
            "ultra ahorro extremo bateria emergencia"
        ),
        mods(
            "brillo_temperatura", "Brillo por temperatura",
            "Baja el brillo cuando el teléfono se calienta",
            "brillo temperatura calor pantalla"
        ),
        mods(
            "datos_noche", "Aviso de datos de noche",
            "Avisa si una app gasta datos mientras duermes",
            "datos noche aviso app consumo nocturno"
        ),
        mods(
            "respaldo_automatico", "Respaldo automático local",
            "Copia automática en una carpeta tuya y restaurar",
            "respaldo automatico backup copia carpeta saf restaurar recuperar"
        ),
        mods(
            "estadisticas_mods", "Estadísticas anónimas en Mods",
            "Mismo interruptor de comunidad, desde Mods",
            "estadisticas anonimas comunidad opt in comparar"
        ),

        // ---------- Tutorial (navegación existente) ----------
        tab(
            "tutorial", "Tutorial",
            "Cómo usar Baterion, tema por tema",
            Destination.TUTORIAL,
            "tutorial guia ayuda aprender como usar temas"
        ),
        tab(
            "tutorial_shizuku", "Tutorial: Shizuku paso a paso",
            "El tema del tutorial que explica Shizuku",
            Destination.TUTORIAL,
            "shizuku tutorial paso a paso permiso guia"
        ),

        // ---------- Cargando ----------
        tab(
            "limitar_carga", "Limitar carga a tu gusto",
            "Tope de carga de 40 a 100% en la pestaña Cargando",
            Destination.CARGANDO,
            "limite limitar tope carga maxima basica 80 85 proteger proteccion bateria samsung",
            priority = 25
        ),
        tab(
            "modo_paso", "Modo de paso (omitir batería)",
            "Al llegar a tu umbral se alimenta del cargador y el % " +
                "se queda ahí; omitir no carga a la vez (PPS 25 W+)",
            Destination.CARGANDO,
            "modo paso omitir bypass jugar conectado bateria alimenta " +
                "cargador quieto pps pause usb pd umbral limite 50 70 85 " +
                "cargando normal no sube se queda"
        ),
        tab(
            "horario_cargador", "Horario y cargador del límite",
            "Límite de noche/día y según carga rápida o lenta",
            Destination.CARGANDO,
            "horario limite noche dia cargador rapida lenta wifi"
        ),
        tab(
            "carga_a_tu_hora", "Carga completa a tu hora",
            "Protege en el límite y sube justo antes de despertar",
            Destination.CARGANDO,
            "carga completa hora despertar objetivo alarma limite"
        ),
        tab(
            "calor_carga", "Suspender carga por calor",
            "Pausa por temperatura y aviso «desconecta ya»",
            Destination.CARGANDO,
            "calor suspender pausa temperatura desconecta aviso fuerte sonido"
        ),
        tab(
            "prueba_cargador", "Prueba de cargador y cable",
            "Descubre qué pieza carga lento o calienta",
            Destination.CARGANDO,
            "prueba cargador cable lento vatios potencia corriente cargador malo"
        ),
        tab(
            "historial_carga", "Historial de carga y de límites",
            "Tus cargas y los límites aplicados por noche",
            Destination.CARGANDO,
            "historial cargas limites sesiones capacidad csv exportar tocar detalle"
        ),
        tab(
            "presets", "Presets de un toque",
            "Deja toda la carga coherente de un toque",
            Destination.CARGANDO,
            "presets un toque perfil carga configuracion rapida"
        ),
        tab(
            "despertador", "Despertador y avisos de noche",
            "Alarma inteligente, olvido, avión nocturno y no molestar",
            Destination.CARGANDO,
            "despertador alarma olvido enchufar avion noche no molestar"
        ),
        tab(
            "carga_inalambrica", "Carga inalámbrica (Qi)",
            "Límite propio para la base Qi y aviso de calor",
            Destination.CARGANDO,
            "inalambrica qi wireless base limite calor cargador inestable"
        ),
        tab(
            "notificacion_persistente", "Notificación persistente configurable",
            "Qué muestra: nivel, límite, Hz y temperatura",
            Destination.CARGANDO,
            "notificacion en vivo persistente permanente nivel limite hz temperatura drenaje corriente voltaje tiempo restante configurar"
        ),
        tab(
            "ahorro_por_app", "Ahorro por app",
            "Apps pesadas a reposo profundo guiado",
            Destination.CARGANDO,
            "ahorro app reposo profundo suspension pesadas"
        ),
        tab(
            "accesos_bloqueo", "Accesos en bloqueo y Always On",
            "Tile de límite y ajustes de Always On Display",
            Destination.CARGANDO,
            "bloqueo always on aod tile acceso limite"
        ),

        // ---------- Salud ----------
        tab(
            "salud_real", "Salud real de la batería",
            "Salud en % y mAh contra la capacidad original",
            Destination.SALUD,
            "salud real degradacion capacidad mah porcentaje desgaste"
        ),
        tab(
            "me_alcanza", "¿Me alcanza para el día?",
            "Estimación con tu uso típico y modo viaje",
            Destination.SALUD,
            "alcanza dia viaje hora objetivo llegar autonomia"
        ),
        tab(
            "meta_salud", "Meta de salud e historial por mes",
            "Salud mes a mes y fecha estimada al 80%",
            Destination.SALUD,
            "meta salud historial mes 80 fecha ciclos vida util"
        ),
        tab(
            "comunidad", "Comunidad y estadísticas anónimas",
            "Compara tu drenaje con teléfonos parecidos (opt-in)",
            Destination.SALUD,
            "comunidad estadisticas anonimas comparar opt in modelo"
        ),
        tab(
            "informe_voz", "Informe para garantía y voz",
            "PDF de garantía y preguntar por voz cuánto drenaste",
            Destination.SALUD,
            "informe garantia pdf voz preguntar escuchar reporte"
        ),
        tab(
            "temperatura_dia", "Temperatura por día",
            "Cómo se ha calentado tu batería cada día",
            Destination.SALUD,
            "temperatura dia calor historial grados"
        ),

        // ---------- Drenaje ----------
        tab(
            "drenaje_reposo", "Drenaje en reposo",
            "Cuánto pierdes por hora con la pantalla apagada",
            Destination.DRENAJE,
            "drenaje reposo pantalla apagada noche porcentaje hora standby"
        ),
        tab(
            "vigilante_apps", "Apps gastonas en segundo plano",
            "Desactiva en segundo plano la app que consume mucho " +
                "hasta que se calme y la reactiva sola",
            Destination.DRENAJE,
            "vigilante apps gastonas fondo segundo plano desactivar " +
                "restringir suspension profunda consumo pantalla umbral " +
                "lista blanca reactivar calma calme sola automatico"
        ),
        tab(
            "guia_drenaje", "Guía para corregirlo",
            "Checklist Samsung que abre el ajuste exacto",
            Destination.DRENAJE,
            "guia checklist samsung suspension profunda aod escaneo wifi bluetooth cache reinicio corregir"
        ),
        tab(
            "antes_despues", "Antes y después",
            "Comprueba si la corrección bajó el drenaje",
            Destination.DRENAJE,
            "antes despues medir correccion comprobar reporte compartir"
        ),

        // ---------- Uso ----------
        tab(
            "que_gasto", "Qué gastó tu batería",
            "Consumo estimado por app y tiempo de pantalla",
            Destination.USO,
            "consumo apps gasto pantalla tiempo uso estimacion"
        ),
        tab(
            "apps_olvidadas", "Apps olvidadas y desinstalar",
            "30+ días sin uso, tamaño y desinstalar directo",
            Destination.USO,
            "olvidadas sin uso desinstalar borrar tamano espacio"
        ),
        tab(
            "wakelocks", "Mantuvo el teléfono despierto",
            "Wakelocks reales con Shizuku, sin inventar nombres",
            Destination.USO,
            "wakelocks despierto shizuku segundo plano motivos activacion"
        ),
        tab(
            "prueba_capacidad", "Prueba de capacidad y autonomía",
            "Descarga completa y autonomía antes/después",
            Destination.USO,
            "prueba capacidad descarga completa autonomia duracion"
        ),
        tab(
            "ranking_semanal", "Ranking semanal y consumo por hora",
            "Apps de la semana y consumo por hora del día",
            Destination.USO,
            "ranking semanal consumo hora datos moviles wifi"
        )
    )
}
