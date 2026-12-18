package com.baterion.app.domain

enum class TipCategory(val label: String) {
    AHORRAR("Ahorrar"), CUIDAR("Cuidar"), PANTALLA("Pantalla"), CARGA("Carga")
}

data class Tip(val id: Int, val category: TipCategory, val title: String, val detail: String)

/** 50 consejos: Ahorrar 19, Cuidar 14, Pantalla 9, Carga 8. */
object Tips {
    val all: List<Tip> = listOf(
        // Ahorrar (19)
        Tip(1, TipCategory.AHORRAR, "Pon en suspensión profunda lo que no usas", "En Ajustes → Batería → Límites de uso en segundo plano, manda a suspensión profunda las apps que abres rara vez."),
        Tip(2, TipCategory.AHORRAR, "Revisa qué gasta en segundo plano", "Si una app gasta mucho sin abrirla, limita su uso en segundo plano desde su información."),
        Tip(3, TipCategory.AHORRAR, "Apaga la búsqueda de Wi-Fi por ubicación", "El teléfono escanea redes aunque el Wi-Fi esté apagado. Apágalo en Ubicación → Servicios de ubicación."),
        Tip(4, TipCategory.AHORRAR, "Apaga la búsqueda de Bluetooth por ubicación", "Mismo escaneo silencioso que el Wi-Fi. Apágalo si no usas rastreadores."),
        Tip(5, TipCategory.AHORRAR, "Desactiva el 5G si tu zona tiene mala señal", "Con señal débil el módem trabaja el doble. En zonas malas, 4G gasta menos."),
        Tip(6, TipCategory.AHORRAR, "Usa Wi-Fi en casa en vez de datos", "El Wi-Fi gasta menos que la red móvil, sobre todo con poca cobertura."),
        Tip(7, TipCategory.AHORRAR, "Quita la sincronización de cuentas que no usas", "Cada cuenta sincronizando despierta el teléfono. Deja solo las importantes."),
        Tip(8, TipCategory.AHORRAR, "Reduce las notificaciones que despiertan la pantalla", "Cada aviso enciende la pantalla. Silencia las apps ruidosas."),
        Tip(9, TipCategory.AHORRAR, "Desinstala o desactiva apps que no abres", "Lo que no está instalado no gasta. Revisa la lista de apps sin uso."),
        Tip(10, TipCategory.AHORRAR, "Apaga el Bluetooth si no llevas accesorios", "Sin reloj ni audífonos conectados, el Bluetooth solo escanea."),
        Tip(11, TipCategory.AHORRAR, "Apaga el NFC si no pagas con el teléfono", "El NFC encendido consume poco, pero todo suma en reposo."),
        Tip(12, TipCategory.AHORRAR, "Limita la ubicación en segundo plano", "Deja la ubicación «solo al usar la app» en casi todas."),
        Tip(13, TipCategory.AHORRAR, "Descarga música y videos con Wi-Fi", "El streaming con datos móviles es de lo que más gasta."),
        Tip(14, TipCategory.AHORRAR, "Cierra la cámara y el GPS al terminar", "Algunas apps dejan el GPS activo. Revisa el indicador de ubicación."),
        Tip(15, TipCategory.AHORRAR, "Activa el ahorro de energía en días largos", "Limita fondo, brillo y procesador. Úsalo cuando sepas que no podrás cargar."),
        Tip(16, TipCategory.AHORRAR, "Reinicia el teléfono una vez por semana", "Limpia procesos colgados que drenan en reposo sin que se note."),
        Tip(17, TipCategory.AHORRAR, "Borra la caché de One UI Home si el reposo empeoró", "Tras una actualización grande, la caché vieja puede drenar. Solo caché, nunca datos."),
        Tip(18, TipCategory.AHORRAR, "Programa el reinicio automático semanal", "En Cuidado del dispositivo puedes programarlo de madrugada."),
        Tip(19, TipCategory.AHORRAR, "Mide tu drenaje en reposo antes y después", "Sin medir no sabes si un cambio ayudó. Usa la pestaña Drenaje."),
        // Cuidar (14)
        Tip(20, TipCategory.CUIDAR, "Evita el calor: es el enemigo número uno", "El calor envejece la batería más que cualquier hábito de carga."),
        Tip(21, TipCategory.CUIDAR, "No cargues con el teléfono al sol ni en el carro caliente", "Si está caliente, espera a que enfríe antes de conectar."),
        Tip(22, TipCategory.CUIDAR, "Quita la funda gruesa al cargar rápido", "La carga rápida genera calor y la funda lo atrapa."),
        Tip(23, TipCategory.CUIDAR, "No juegues mientras carga", "Juego + carga = calor doble y desgaste acelerado."),
        Tip(24, TipCategory.CUIDAR, "Mantén la batería entre 20% y 80% en el día a día", "Los extremos desgastan más. No es obligatorio, es lo ideal."),
        Tip(25, TipCategory.CUIDAR, "Evita que se apague por batería vacía", "Llegar a 0% seguido estresa la celda."),
        Tip(26, TipCategory.CUIDAR, "Usa cargadores y cables de buena calidad", "Un cable malo calienta y carga lento. Prueba el tuyo en Cargando."),
        Tip(27, TipCategory.CUIDAR, "Si se hincha o huele raro, deja de usarlo", "Una batería hinchada es un riesgo. Llévalo a servicio técnico."),
        Tip(28, TipCategory.CUIDAR, "No lo dejes semanas descargado guardado", "Si lo guardas, déjalo cerca del 50%."),
        Tip(29, TipCategory.CUIDAR, "Actualiza el sistema cuando salga un parche", "Muchos drenajes en reposo se corrigen con actualizaciones."),
        Tip(30, TipCategory.CUIDAR, "Vigila la temperatura al cargar", "Si pasa de 42 °C seguido, cambia de cargador o de lugar."),
        Tip(31, TipCategory.CUIDAR, "Una carga completa ocasional calibra el %", "Cada cierto tiempo, cargar al 100% ayuda a que el porcentaje sea preciso."),
        Tip(32, TipCategory.CUIDAR, "Revisa la salud real cada mes", "Si baja rápido, algo está mal: calor, cargador o la celda."),
        Tip(33, TipCategory.CUIDAR, "El 80% de salud es el punto de cambio", "Por debajo de 80% suele merecer la pena cambiar la batería."),
        // Pantalla (9)
        Tip(34, TipCategory.PANTALLA, "Baja el brillo o usa brillo automático", "La pantalla es el mayor gasto con el teléfono en uso."),
        Tip(35, TipCategory.PANTALLA, "Usa tema oscuro en pantalla AMOLED", "El negro puro apaga píxeles y ahorra de verdad."),
        Tip(36, TipCategory.PANTALLA, "Always On Display: «tocar para mostrar»", "El AOD siempre encendido drena en reposo toda la noche."),
        Tip(37, TipCategory.PANTALLA, "Reduce el tiempo de apagado de pantalla", "30 segundos en vez de 2 minutos suma mucho al día."),
        Tip(38, TipCategory.PANTALLA, "Baja la tasa de refresco si no la notas", "120 Hz se ve fluido pero gasta más que 60 Hz."),
        Tip(39, TipCategory.PANTALLA, "Fondo de pantalla oscuro y quieto", "Los fondos animados y claros gastan más en AMOLED."),
        Tip(40, TipCategory.PANTALLA, "Evita brillo máximo sostenido", "Al sol sube solo; al entrar, bájalo."),
        Tip(41, TipCategory.PANTALLA, "Desactiva «levantar para activar» si se enciende solo", "En el bolsillo puede encenderse decenas de veces."),
        Tip(42, TipCategory.PANTALLA, "Revisa tu tiempo de pantalla por carga", "Si baja de golpe, algo cambió: míralo en Uso."),
        // Carga (8)
        Tip(43, TipCategory.CARGA, "Activa la protección de batería al 80%", "Si cargas de noche, limitar al 80% cuida la celda."),
        Tip(44, TipCategory.CARGA, "No lo dejes horas al 100% conectado", "El tiempo al 100% es de lo que más envejece la batería."),
        Tip(45, TipCategory.CARGA, "Carga lenta de noche, rápida solo cuando urge", "Menos calor, menos desgaste."),
        Tip(46, TipCategory.CARGA, "Desconecta al llegar a tu límite", "La alerta de carga de Baterion te avisa al % que elijas."),
        Tip(47, TipCategory.CARGA, "La carga rápida baja después del 50%", "Es normal: protege la celda. No es falla del cargador."),
        Tip(48, TipCategory.CARGA, "Carga en un lugar fresco y ventilado", "Sobre la cama o bajo la almohada se calienta."),
        Tip(49, TipCategory.CARGA, "Si carga muy lento, prueba otro cable", "El cable suele ser la parte lenta. Compáralos en Cargando."),
        Tip(50, TipCategory.CARGA, "Cargas cortas no dañan", "Cargar un 50% dos veces cuenta como un ciclo, igual que una carga completa.")
    )
}
