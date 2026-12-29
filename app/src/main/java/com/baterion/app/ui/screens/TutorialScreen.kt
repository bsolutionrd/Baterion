package com.baterion.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baterion.app.ui.components.BCard
import com.baterion.app.ui.components.CardShape
import com.baterion.app.ui.components.DividerLine
import com.baterion.app.ui.components.LogoMark
import com.baterion.app.ui.components.NoteText
import com.baterion.app.ui.components.PrimaryButton
import com.baterion.app.ui.components.ProgressBar
import com.baterion.app.ui.components.ScreenTitle
import com.baterion.app.ui.components.SecondaryButton
import com.baterion.app.ui.components.SectionTitle
import com.baterion.app.ui.theme.LocalPalette

/**
 * Tutorial de Baterion, navegable por temas: primero la lista y luego el
 * detalle de cada tema con pasos numerados. Es saltable en cualquier
 * momento (botón «Cerrar» siempre visible) y no bloquea el uso de la app.
 * Queda guardado en Ajustes para volver cuando quieras.
 */
@Composable
fun TutorialScreen(onClose: () -> Unit) {
    val p = LocalPalette.current
    var selected by remember { mutableStateOf<Int?>(null) }
    val topics = tutorialTopics

    BackHandler(enabled = selected != null) { selected = null }

    Column(
        Modifier
            .fillMaxSize()
            .background(p.background)
    ) {
        // ---------- Encabezado fijo: cerrar siempre a la vista ----------
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LogoMark(36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Tutorial",
                    color = p.text, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold
                )
                Text(
                    if (selected == null) "Elige un tema, en el orden que quieras"
                    else "Tema ${(selected ?: 0) + 1} de ${topics.size}",
                    color = p.textSecondary, fontSize = 13.sp
                )
            }
            SecondaryButton("Cerrar") { onClose() }
        }
        DividerLine()

        val index = selected
        if (index == null) {
            // ---------- Lista de temas ----------
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 18.dp)
            ) {
                ScreenTitle(
                    "Aprende Baterion por temas",
                    "Puedes saltar este tutorial ahora y volver cuando quieras: " +
                        "queda guardado en Ajustes. Nada de lo que leas aquí " +
                        "bloquea la app ni cambia tus ajustes por sí solo."
                )
                topics.forEachIndexed { i, topic ->
                    TutorialTopicRow(
                        number = i + 1,
                        title = topic.title,
                        summary = topic.summary,
                        onClick = { selected = i }
                    )
                    Spacer(Modifier.height(10.dp))
                }
                Spacer(Modifier.height(6.dp))
                NoteText(
                    "Consejo: si es tu primera vez, empieza por «Bienvenida» y " +
                        "«Cargando». Lo demás puedes verlo poco a poco."
                )
            }
            DividerLine()
            Box(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                PrimaryButton("Saltar por ahora") { onClose() }
            }
        } else {
            // ---------- Detalle del tema ----------
            val topic = topics[index]
            key(index) {
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 18.dp)
                ) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "TEMA ${index + 1} DE ${topics.size}",
                        color = p.primary, fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = 1.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    ProgressBar((index + 1).toFloat() / topics.size.toFloat())
                    ScreenTitle(topic.title, topic.intro)
                    topic.sections.forEach { section ->
                        BCard {
                            SectionTitle(section.heading)
                            section.steps.forEachIndexed { stepIndex, step ->
                                Row(Modifier.fillMaxWidth()) {
                                    Box(
                                        Modifier
                                            .size(26.dp)
                                            .clip(CardShape)
                                            .background(p.primarySoft)
                                            .border(1.dp, p.primary, CardShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "${stepIndex + 1}",
                                            color = p.primary, fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        step,
                                        color = p.text, fontSize = 15.sp,
                                        lineHeight = 22.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (stepIndex < section.steps.lastIndex) {
                                    Spacer(Modifier.height(12.dp))
                                }
                            }
                            section.note?.let { note ->
                                Spacer(Modifier.height(12.dp))
                                DividerLine()
                                Spacer(Modifier.height(10.dp))
                                NoteText(note)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
            DividerLine()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SecondaryButton("← Volver a temas") { selected = null }
                Box(Modifier.weight(1f)) {
                    if (index < topics.lastIndex) {
                        PrimaryButton("Siguiente tema") { selected = index + 1 }
                    } else {
                        PrimaryButton("Terminar") { onClose() }
                    }
                }
            }
        }
    }
}

@Composable
private fun TutorialTopicRow(
    number: Int,
    title: String,
    summary: String,
    onClick: () -> Unit
) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(p.surface)
            .border(1.dp, p.border, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .semantics { contentDescription = "Tema $number: $title" }
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(CardShape)
                .background(p.primarySoft)
                .border(1.dp, p.primary, CardShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "$number",
                color = p.primary, fontSize = 15.sp, fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(3.dp))
            Text(
                summary, color = p.textSecondary, fontSize = 13.5.sp,
                lineHeight = 19.sp
            )
        }
        Spacer(Modifier.width(8.dp))
        Text("›", color = p.primary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    }
}

private data class TutorialSection(
    val heading: String,
    val steps: List<String>,
    val note: String? = null
)

private data class TutorialTopic(
    val title: String,
    val summary: String,
    val intro: String,
    val sections: List<TutorialSection>
)

private val tutorialTopics: List<TutorialTopic> = listOf(
    // ---------------------------------------------------------------- 1
    TutorialTopic(
        title = "Bienvenida: qué es Baterion",
        summary = "Qué mide, qué guía y qué no puede hacer. Sin humo.",
        intro = "Baterion mide tu batería y te guía para cuidarla y gastar menos. " +
            "Todo se guarda en tu teléfono: sin cuentas y sin anuncios.",
        sections = listOf(
            TutorialSection(
                heading = "Lo que sí hace",
                steps = listOf(
                    "Mide el nivel, la carga, la temperatura y cuánto baja la " +
                        "batería cuando no usas el teléfono (drenaje en reposo).",
                    "Te avisa al llegar a tu límite de carga, si se calienta o si " +
                        "el drenaje de la noche fue raro.",
                    "Te ayuda a poner un límite de carga a tu gusto y a ver qué " +
                        "apps usas más.",
                    "Te muestra la salud real de la batería y tus ciclos, con " +
                        "datos medidos en este teléfono."
                )
            ),
            TutorialSection(
                heading = "Lo que no hace (honesto)",
                steps = listOf(
                    "No arregla el firmware ni repara la batería: si el sistema " +
                        "gasta de más, Baterion lo mide y te lo muestra, pero la " +
                        "corrección depende del fabricante.",
                    "No promete milagros de autonomía: el ahorro real depende de " +
                        "tu uso, tu señal y tus apps.",
                    "El consumo por app es una estimación por tiempo de uso, " +
                        "porque Android no deja ver el consumo exacto de cada app " +
                        "a una app normal. Siempre verás la palabra «estimación»."
                ),
                note = "Cuando un dato no está disponible en tu teléfono, " +
                    "Baterion lo dice así y no inventa un número."
            ),
            TutorialSection(
                heading = "Primeros pasos",
                steps = listOf(
                    "Deja el monitor activado en Ajustes: es el que registra " +
                        "nivel, cargas y temperatura para medir drenaje y salud.",
                    "En Samsung, pon Baterion «Sin restricciones» para que el " +
                        "sistema no lo detenga: Ajustes del teléfono, " +
                        "Aplicaciones, Baterion, Batería, Sin restricciones.",
                    "Concede el «Acceso al uso» si quieres ver el tiempo por app " +
                        "y las apps olvidadas. Sin ese permiso, esa parte queda " +
                        "sin datos y la app te lo dice.",
                    "Usa el teléfono normal unos días: con más registros, los " +
                        "veredictos de drenaje y salud son más firmes."
                )
            )
        )
    ),
    // ---------------------------------------------------------------- 2
    TutorialTopic(
        title = "Salud de la batería",
        summary = "Salud real con tope 100%, ciclos y cómo cuidarla.",
        intro = "En la pestaña Salud ves cómo está tu batería de verdad, " +
            "medido en este teléfono, no una adivinanza.",
        sections = listOf(
            TutorialSection(
                heading = "Salud real",
                steps = listOf(
                    "Abre la pestaña Salud y mira el porcentaje de salud real.",
                    "Ese número compara la capacidad que tu batería guarda hoy " +
                        "contra su capacidad original.",
                    "Tiene tope de 100%: nunca verás 101% ni cifras infladas.",
                    "Si aún no hay datos suficientes, la app te lo dice y te " +
                        "pide seguir usando y cargando normal unos días."
                )
            ),
            TutorialSection(
                heading = "Ciclos",
                steps = listOf(
                    "Un ciclo es usar el 100% acumulado: bajar de 100% a 50% " +
                        "dos veces suma 1 ciclo.",
                    "Baterion cuenta los ciclos desde que empezó a registrar en " +
                        "este teléfono, no desde que el teléfono era nuevo.",
                    "Menos ciclos y menos calor, en general, es batería que " +
                        "envejece más lento."
                )
            ),
            TutorialSection(
                heading = "Cómo cuidarla",
                steps = listOf(
                    "Usa un límite de carga (por ejemplo 85%) en el día a día; " +
                        "el tema «Cargando» lo explica paso a paso.",
                    "Evita cargar con mucho calor: si pasa de 40 °C cargando, " +
                        "quita el cover o prueba otro cargador o cable.",
                    "No dejes el teléfono al sol ni cargando sobre la cama o " +
                        "bajo la almohada.",
                    "Si necesitas el 100% un día, cárgalo sin culpa: el cuidado " +
                        "es un hábito, no una obligación diaria."
                )
            )
        )
    ),
    // ---------------------------------------------------------------- 3
    TutorialTopic(
        title = "Cargando: límite, horario y modo de paso",
        summary = "Límite a tu gusto, presets, carga completa a tu hora y más.",
        intro = "Aquí mandas tú: hasta dónde carga, a qué hora sube al 100% " +
            "y qué pasa con cada cargador. Todo en la pestaña Cargando.",
        sections = listOf(
            TutorialSection(
                heading = "Límite a tu gusto",
                steps = listOf(
                    "Abre la pestaña Cargando y busca «Limitar carga a tu gusto».",
                    "Activa «Limitar carga» y mueve «Carga máxima» a tu gusto, " +
                        "por ejemplo 85%.",
                    "Si quieres, ajusta el «Nivel de recarga»: la carga se " +
                        "reanuda cuando bajes de ese nivel.",
                    "Toca «Aplicar límite» y confirma que el estado diga que el " +
                        "límite quedó aplicado.",
                    "Si Samsung quita el límite, Baterion lo reaplica solo " +
                        "cuando puede; si falta permiso, te avisa al llegar.",
                    "Si en Samsung pones la protección en Básica, Baterion " +
                        "la respeta: no vuelve a poner Máxima solo. Solo " +
                        "cambia si tocas «Aplicar límite» en Baterion."
                ),
                note = "El corte lo hace el limitador integrado de Samsung con " +
                    "tu porcentaje. Sin el permiso (vía Shizuku), Baterion solo " +
                    "avisa: no finge que cortó la carga."
            ),
            TutorialSection(
                heading = "Presets de un toque (nuevo en 2.6.0)",
                steps = listOf(
                    "En Cargando, mira los presets de un toque: son ajustes ya " +
                        "armados para no configurar todo a mano.",
                    "Toca el preset que se parezca a tu rutina.",
                    "Revisa los valores que dejó (límite, horario y hora de " +
                        "carga completa) antes de darlo por bueno.",
                    "Ajusta a mano lo que quieras: el preset es un punto de " +
                        "partida, no una camisa de fuerza."
                )
            ),
            TutorialSection(
                heading = "Horario noche y día",
                steps = listOf(
                    "Activa «Horario del límite» en «Horario y cargador».",
                    "Pon el «Límite de noche» y el «Límite de día» que quieras.",
                    "Elige a qué hora empieza y termina tu noche.",
                    "Revisa «Límite vigente ahora» para confirmar cuál manda " +
                        "en este momento."
                )
            ),
            TutorialSection(
                heading = "Límite según cargador",
                steps = listOf(
                    "Activa «Límite según cargador» si quieres un límite con " +
                        "carga rápida y otro con carga lenta.",
                    "Pon el límite para rápida y el límite para lenta.",
                    "Ajusta «Rápida desde» para decir desde qué potencia un " +
                        "cargador cuenta como rápido.",
                    "Ten claro el orden: el límite según cargador manda sobre " +
                        "el horario. Si tu plan es por horario, déjalo apagado."
                )
            ),
            TutorialSection(
                heading = "Carga completa a tu hora (ejemplo exacto)",
                steps = listOf(
                    "Activa el horario del límite y pon: noche 85% desde las " +
                        "22:00, y de tarde (límite de día) también 85%.",
                    "Deja apagado «Límite según cargador», porque ese manda " +
                        "sobre el horario y rompería este plan.",
                    "Activa «Carga completa a tu hora» y pon hora objetivo " +
                        "5:00 con objetivo 100%.",
                    "Enchufa en la noche: protege en 85% mientras duermes y " +
                        "sube al 100% justo para las 5:00.",
                    "Revisa el «Plan de esta noche» para ver a qué hora " +
                        "empezará a subir."
                ),
                note = "Si no da tiempo de llegar al objetivo, la app sube ya " +
                    "y te lo dice. No promete una hora imposible."
            ),
            TutorialSection(
                heading = "Modo de paso: se alimenta del cargador",
                steps = listOf(
                    "Activa «Modo de paso (omitir batería)» en Cargando. " +
                        "Necesita cargador USB-PD PPS de 25 W o más y un " +
                        "modelo que lo soporte («Pause USB PD» de Samsung).",
                    "Omitir la batería significa que la energía del " +
                        "cargador va al teléfono y NO entra a la " +
                        "batería: por eso no puede cargar a la vez. " +
                        "El umbral es el punto donde empieza a " +
                        "omitir: si lo pones en 50%, al llegar a 50% " +
                        "se queda ahí alimentándose del cargador y " +
                        "no sube más.",
                    "El umbral lo pones tú y Baterion no lo cambia " +
                        "solo: si quieres cargar hasta 85% y ahí " +
                        "omitir, pon el umbral en 85% tú mismo. Si " +
                        "lo dejas en 70% con límite 85%, al llegar " +
                        "a 70% empieza a omitir y se queda ahí, sin " +
                        "llegar a 85%; la app solo te avisa.",
                    "«Activo: usando el cargador, batería en pausa» " +
                        "significa que funciona: el % se quedará quieto " +
                        "a propósito, no entra carga a la batería y el " +
                        "teléfono usa la energía del cargador. Eso es " +
                        "lo correcto, no un fallo; la corriente a la " +
                        "batería cerca de 0 también es lo esperado.",
                    "Si dice «Cargando normal hasta…», aún no llega " +
                        "a tu umbral y el modo de paso está " +
                        "apagado a propósito para no frenar la " +
                        "carga. Si dice «No se activó» enchufado " +
                        "sobre el umbral, revisa cargador PPS de 25 W o " +
                        "más, cable, modelo y permiso de Shizuku."
                )
            ),
            TutorialSection(
                heading = "Despertador inteligente y aviso de enchufe",
                steps = listOf(
                    "Activa el despertador inteligente si quieres que la carga " +
                        "completa se guíe por tu hora de despertar.",
                    "Elige tu hora y deja el teléfono enchufado en la noche.",
                    "Activa también el aviso si olvidas enchufar: si llega tu " +
                        "hora de dormir y no estás cargando, te avisa.",
                    "Si una noche no quieres avisos, apágalo solo esa noche y " +
                        "vuelve a encenderlo después."
                )
            ),
            TutorialSection(
                heading = "Carga por Wi-Fi de casa y trabajo",
                steps = listOf(
                    "Activa «Límite por Wi-Fi conocido» en los perfiles de carga.",
                    "Escribe el nombre exacto del Wi-Fi de tu casa y el de tu " +
                        "trabajo.",
                    "Pon el límite de casa y el límite de trabajo.",
                    "Guarda las redes y comprueba en casa que el límite " +
                        "vigente sea el de casa."
                ),
                note = "Leer el nombre del Wi-Fi puede pedir permiso de " +
                    "ubicación. Si no se puede leer, la app lo dice y no adivina."
            ),
            TutorialSection(
                heading = "Cargador inestable y temperatura al cargar",
                steps = listOf(
                    "Si la carga se corta y vuelve varias veces en pocos " +
                        "minutos, el detector de cable malo te avisa: revisa " +
                        "cable y puerto.",
                    "Haz la «Prueba de cargador y cable» en Cargando para ver " +
                        "la potencia y si el cargador es estable.",
                    "Activa «Suspender carga por calor» y elige a partir de " +
                        "qué temperatura pausar; se reanuda al enfriar.",
                    "Activa el aviso de calor al cargar: si pasa de 40 °C, te " +
                        "avisa una vez por carga para que quites el cover o " +
                        "cambies de cargador.",
                    "Si quieres un aviso que se oiga, activa «Desconecta ya» " +
                        "con sonido fuerte al llegar a tu límite."
                )
            )
        )
    ),
    // ---------------------------------------------------------------- 4
    TutorialTopic(
        title = "Drenaje: ¿por qué bajó?",
        summary = "Reposo, noche, comparar con ayer y veredictos claros.",
        intro = "En la pestaña Drenaje ves cuánto baja tu batería sin usar " +
            "el teléfono y si eso es normal o raro.",
        sections = listOf(
            TutorialSection(
                heading = "Drenaje en reposo y de noche",
                steps = listOf(
                    "Abre Drenaje y mira «Tu drenaje ahora» y el de anoche.",
                    "El número clave es el ritmo por hora con la pantalla " +
                        "apagada: poco por hora es sano; mucho, hay algo despierto.",
                    "Activa «Detectar consumo nocturno» y el «Resumen de la " +
                        "mañana» en Ajustes para recibir el veredicto al despertar.",
                    "Usa «Medir drenaje en reposo» cuando quieras una medición " +
                        "guiada y limpia."
                )
            ),
            TutorialSection(
                heading = "¿Por qué bajó?",
                steps = listOf(
                    "Lee el veredicto de la noche: cuánto bajó, a qué ritmo y " +
                        "si es normal o anormal.",
                    "Revisa «¿Quién despertó el teléfono anoche?» y qué lo " +
                        "mantuvo despierto.",
                    "Si el drenaje apagado supera 1,5 %/h sostenido, la alerta " +
                        "de drenaje anormal te avisa con la app sospechosa " +
                        "según su tiempo en segundo plano (estimación).",
                    "Sigue la «Guía para corregirlo» y los consejos para gastar " +
                        "menos, uno por uno, y mide la noche siguiente."
                )
            ),
            TutorialSection(
                heading = "Apps gastonas en segundo plano",
                steps = listOf(
                    "En Drenaje, activa «Desactivar apps gastonas " +
                        "automáticamente» si quieres que Baterion vigile " +
                        "por ti.",
                    "Pon tus umbrales: tiempo en segundo plano y en " +
                        "pantalla en 24 h (estimación por tiempo de uso, " +
                        "no mAh exactos).",
                    "Con Shizuku, la app que pase el umbral queda con el " +
                        "fondo restringido y verificado; sin Shizuku solo " +
                        "recibes el aviso y la guía.",
                    "Nunca toca apps del sistema, mensajería, llamadas, " +
                        "alarma, tu lista blanca ni la app que estás usando.",
                    "En el registro puedes reactivar cada app o tocar " +
                        "«Permitir siempre» para que no la toque más.",
                    "No queda dormida para siempre: si la abres se " +
                        "reactiva al momento, y si pasa tu tiempo de " +
                        "calma y ya no consume, se reactiva sola como " +
                        "estaba antes."
                ),
                note = "Restringir el fondo puede retrasar las " +
                    "notificaciones de esa app hasta que la abras."
            ),
            TutorialSection(
                heading = "Comparar con ayer y antes/después",
                steps = listOf(
                    "Usa «Comparar con ayer» para ver si hoy drenaste más o " +
                        "menos que ayer, en igualdad de condiciones.",
                    "Antes de un cambio grande (una app nueva, un ajuste), " +
                        "guarda la comparación; después, compara de nuevo.",
                    "Cambia una sola cosa por vez: así sabes qué ayudó de verdad."
                )
            )
        )
    ),
    // ---------------------------------------------------------------- 5
    TutorialTopic(
        title = "Uso: apps, olvidadas y desinstalar",
        summary = "Estimación etiquetada, apps olvidadas con costo y limpieza.",
        intro = "Uso tiene tres pestañas claras: Resumen, Apps y Sueño profundo. " +
                    "En la pestaña Uso ves en qué se te va el tiempo de pantalla " +
            "y qué apps olvidadas siguen ocupando espacio.",
        sections = listOf(
            TutorialSection(
                heading = "Consumo estimado por app",
                steps = listOf(
                    "Concede el «Acceso al uso» en Ajustes si aún no lo hiciste.",
                    "Abre Uso y mira «Qué gastó tu batería».",
                    "Recuerda la etiqueta: es una estimación por tiempo de uso, " +
                        "no el consumo exacto, porque Android no expone ese dato " +
                        "a una app normal.",
                    "Con el modo avanzado y Shizuku puede haber datos reales " +
                        "del sistema; sin eso, Baterion no los inventa."
                )
            ),
            TutorialSection(
                heading = "Apps olvidadas",
                steps = listOf(
                    "Revisa «Apps olvidadas con costo»: apps que no abres hace " +
                        "mucho y ocupan espacio.",
                    "Toca una app para ver su detalle antes de decidir.",
                    "Si ya no la necesitas, desinstálala desde ahí; Android " +
                        "muestra su diálogo de confirmación.",
                    "Si es una app del sistema, Baterion te lo dice y no finge " +
                        "desinstalarla: esas se desactivan desde Ajustes del " +
                        "teléfono, si el sistema lo permite."
                )
            ),
            TutorialSection(
                heading = "Desinstalar con cuidado",
                steps = listOf(
                    "Confirma en el diálogo del sistema solo si estás seguro.",
                    "Al volver, Baterion verifica que la app ya no exista " +
                        "antes de decir «desinstalada» y quitarla de las listas.",
                    "Si cancelaste, la app sigue en la lista, como debe ser."
                )
            )
        )
    ),
    // ---------------------------------------------------------------- 6
    TutorialTopic(
        title = "Mods: Hz, AOD, doze, perfiles y ultra ahorro",
        summary = "Ajustes fuertes, con vuelta atrás.",
        intro = "Mods vive en Ajustes, botón «Abrir Mods». Todo viene " +
            "apagado por defecto, salvo el interruptor principal. Varios " +
            "mods necesitan Shizuku; si el sistema rechaza un cambio, la " +
            "app lo dice tal cual.",
        sections = listOf(
            TutorialSection(
                heading = "Interruptor principal que restaura todo",
                steps = listOf(
                    "Antes de tocar nada, ubica el «Interruptor maestro» arriba " +
                        "de Mods.",
                    "Si algo se ve raro, apágalo: restaura Hz, doze, radios, " +
                        "límite puesto por perfiles o ultra ahorro y sale del " +
                        "ultra ahorro.",
                    "Úsalo como botón de pánico: todo vuelve a como estaba."
                )
            ),
            TutorialSection(
                heading = "Hz de la pantalla",
                steps = listOf(
                    "Toca un modo y se aplica como en Samsung: Estándar " +
                        "60 Hz fijo, Adaptable 60–120 Hz y Alto 120 Hz " +
                        "fijo. Los sliders se actualizan solos.",
                    "Si quieres, baja ahorro o batería baja con los " +
                        "sliders y toca «Aplicar Hz ahora».",
                    "Confirma los Hz reales que reporta tu panel; si " +
                        "Samsung no acepta el cambio, la app lo dice y " +
                        "no lo marca como aplicado.",
                    "Activa «Hz por app» si quieres un tope distinto por app, " +
                        "por ejemplo 60 Hz en lectura y 120 Hz en juegos.",
                    "Si no te gusta, toca «Restaurar Hz originales»."
                ),
                note = "Menos Hz suele gastar menos, pero se nota en el " +
                    "desplazamiento. Prueba un día y compara tu drenaje."
            ),
            TutorialSection(
                heading = "AOD y protección térmica",
                steps = listOf(
                    "Activa «Hz bajos en Always On Display» y pon el tope del AOD.",
                    "Si no quieres bajar el AOD cargando, activa esa opción.",
                    "Activa la «Protección térmica de Hz»: si la batería pasa " +
                        "tu umbral, acota los Hz y al enfriar los devuelve."
                )
            ),
            TutorialSection(
                heading = "Doze rápido",
                steps = listOf(
                    "Activa «Doze rápido al apagar pantalla» para forzar el " +
                        "reposo profundo al apagar, vía Shizuku.",
                    "Elige el modo de mantenimiento: cada cuánto el sistema " +
                        "puede despertar para sincronizar.",
                    "Añade a la lista blanca las apps que nunca deben dormir, " +
                        "como tu mensajería principal.",
                    "Si algo llega tarde, usa «Retirar doze forzado» o apaga " +
                        "el mod: alarmas y llamadas no deben verse afectadas, " +
                        "pero cada teléfono se comporta distinto."
                )
            ),
            TutorialSection(
                heading = "Perfiles Casa, Trabajo, Juego y Viaje",
                steps = listOf(
                    "Abre «Perfiles completos» y mira Casa, Trabajo, Juego y Viaje.",
                    "Toca «Aplicar» en un perfil para usarlo ya, con un toque: " +
                        "aplica Hz, brillo, sincronización, datos, doze y límite.",
                    "Edita un perfil a tu gusto y guarda; si ese perfil manda " +
                        "ahora, se reaplica solo.",
                    "Activa «Perfil por hora» para ventanas horarias y «Perfil " +
                        "por app» si una app debe mandar al abrirla.",
                    "Recuerda el orden: app en primer plano manda sobre horario, " +
                        "y horario sobre el manual."
                )
            ),
            TutorialSection(
                heading = "Ultra ahorro, radios y noche tranquila",
                steps = listOf(
                    "Activa el «Ultra ahorro propio» cuando necesites estirar " +
                        "la batería al máximo, y sal con «Salir del ultra ahorro».",
                    "En «Radios» decide qué pasa con datos, Wi-Fi, Bluetooth y " +
                        "NFC con la pantalla apagada o al dormir; al desbloquear " +
                        "se restaura tal como estaba.",
                    "Activa el modo avión de noche si quieres cero radios " +
                        "mientras duermes, con su horario.",
                    "Activa «No molestar por batería» para silenciar avisos no " +
                        "urgentes cuando la batería esté baja.",
                    "Si algo no se puede leer o cambiar, Baterion no lo apaga " +
                        "a ciegas: te lo dice y sigue."
                )
            ),
            TutorialSection(
                heading = "Novedades 2.6.6 en Ajustes",
                steps = listOf(
                    "Iconos de la barra: oculta alarma, NFC, Bluetooth y otros iconos del sistema vía Shizuku, con original guardado; tu marca puede ignorar alguno y la app lo dice.",
                    "No molestar al cargar de noche: horario configurable y se restaura al desconectar.",
                    "Apps que despiertan, historial de carga por día, cargador lento contra tu mejor carga y aviso si la salud baja rápido en un mes.",
                    "Widget salud+límite para pantalla de inicio, copia automática verificada en tu archivo, prueba guiada de drenaje antes/después y modo viaje de un toque reversible.",
                    "Busca cualquiera en el buscador de Ajustes."
                )
            )

        )
    ),
    // ---------------------------------------------------------------- 7
    TutorialTopic(
        title = "Shizuku paso a paso",
        summary = "Instalar, iniciar y autorizar Baterion, sin miedo.",
        intro = "Shizuku es una app puente que permite a Baterion hacer lo " +
            "que Android no deja a una app normal: aplicar tu límite de " +
            "carga, el modo de paso, Hz, doze y radios. Es opcional.",
        sections = listOf(
            TutorialSection(
                heading = "Instalar e iniciar Shizuku",
                steps = listOf(
                    "Instala Shizuku desde su fuente oficial (la tienda de tu " +
                        "teléfono).",
                    "Ábrelo y sigue su asistente de inicio: en la mayoría de " +
                        "teléfonos se inicia con la depuración inalámbrica, " +
                        "emparejando con un código que muestra el sistema.",
                    "Completa el emparejamiento y toca iniciar hasta que " +
                        "Shizuku diga que está en ejecución.",
                    "Si reinicias el teléfono, puede que tengas que iniciar " +
                        "Shizuku otra vez. Es normal."
                )
            ),
            TutorialSection(
                heading = "Autorizar Baterion",
                steps = listOf(
                    "Vuelve a Baterion, Ajustes, «Modo avanzado (opcional)».",
                    "Confirma que diga «Shizuku en este teléfono: Instalado».",
                    "Activa «Activar modo avanzado» y acepta el diálogo de " +
                        "autorización de Shizuku para Baterion.",
                    "Prueba en Cargando con «Aplicar límite»: debe decir que " +
                        "el límite quedó aplicado, no solo avisado."
                )
            ),
            TutorialSection(
                heading = "Si Shizuku no está",
                steps = listOf(
                    "Baterion sigue midiendo, avisando y guiándote igual.",
                    "Lo que no puede hacer sin permiso, lo dice con la verdad: " +
                        "por ejemplo, avisa al llegar a tu límite en vez de " +
                        "cortar la carga.",
                    "Nunca verás un «aplicado» falso: si el sistema no lo " +
                        "confirmó, la app lo declara."
                )
            )
        )
    ),
    // ---------------------------------------------------------------- 8
    TutorialTopic(
        title = "Ajustes, temas y este tutorial",
        summary = "Idioma, temas, alertas, monitor y dónde volver aquí.",
        intro = "En Ajustes vive todo lo demás: información de la batería, " +
            "alertas, tema, idioma y este tutorial guardado.",
        sections = listOf(
            TutorialSection(
                heading = "Buscar una función",
                steps = listOf(
                    "Arriba de Ajustes, en «Buscar en Baterion», escribe " +
                        "lo que buscas, con o sin acentos: límite, Hz, " +
                        "barra, respaldo, widget…",
                    "Toca un resultado y la app te lleva directo a esa " +
                        "tarjeta, a Mods, a este tutorial o a la pestaña " +
                        "donde vive la función."
                )
            ),
            TutorialSection(
                heading = "Temas e idioma",
                steps = listOf(
                    "En «Tema» elige: Ajuste del teléfono, Blanco, Gris oscuro " +
                        "frío, Liquid Glass o Negro AMOLED.",
                    "El negro AMOLED ahorra en pantallas OLED/AMOLED porque " +
                        "esos píxeles se apagan; en LCD el ahorro es mínimo.",
                    "Liquid Glass usa tarjetas de cristal con desenfoque real " +
                        "en Android 12 o más nuevo; antes se ve translúcido.",
                    "En «Idioma» deja el del teléfono o fija Español."
                )
            ),
            TutorialSection(
                heading = "Monitor y alertas",
                steps = listOf(
                    "Deja el «Monitor activado»: registra nivel, pantalla, " +
                        "cargas y temperatura, solo en tu teléfono.",
                    "Si la notificación permanente te molesta, activa «Ocultar " +
                        "notificación»; el registro continúa.",
                    "Ajusta tus alertas: carga, temperatura, calor al cargar, " +
                        "cable malo, resumen semanal y modo bolsillo.",
                    "Revisa «Info de la batería» y «Temperatura del teléfono» " +
                        "cuando quieras los datos crudos."
                )
            ),
            TutorialSection(
                heading = "Volver a este tutorial",
                steps = listOf(
                    "Abre Ajustes y busca la entrada del tutorial.",
                    "Entra directo al tema que necesites, sin repetir todo.",
                    "«Repetir configuración» vuelve al asistente inicial sin " +
                        "borrar tus registros ni tu historial."
                )
            )
        )
    ),
    // ---------------------------------------------------------------- 9
    TutorialTopic(
        title = "Actualizaciones dentro y fuera de la app",
        summary = "Aviso dentro, aviso fuera y descarga sin salir de Baterion.",
        intro = "Baterion se actualiza sola desde su web oficial. Internet " +
            "se usa para eso y, solo si lo activas, para la comunidad anónima.",
        sections = listOf(
            TutorialSection(
                heading = "Dentro de la app",
                steps = listOf(
                    "Si hay versión nueva, el aviso sale solo en Ajustes, " +
                        "«Actualizaciones», con la lista de novedades.",
                    "Toca «Actualizar ahora»: descarga dentro de la app con " +
                        "su progreso, y puedes cancelar.",
                    "Si Android pide permitir que Baterion instale apps, toca " +
                        "«Permitir en Ajustes», actívalo y vuelve.",
                    "Toca «Instalar actualización» y confirma en el diálogo " +
                        "del sistema."
                )
            ),
            TutorialSection(
                heading = "Fuera de la app",
                steps = listOf(
                    "Deja activado «Avisarme de actualizaciones» para recibir " +
                        "una notificación cuando haya versión nueva y no estés " +
                        "en la app.",
                    "Toca la notificación para abrir Baterion y actualizar.",
                    "Con «Buscar actualización» compruebas a mano cuando quieras.",
                    "La «Última comprobación» te dice cuándo fue y qué resultó, " +
                        "para que puedas verificarlo tú mismo."
                )
            )
        )
    ),
    // --------------------------------------------------------------- 10
    TutorialTopic(
        title = "Comunidad y estadísticas anónimas",
        summary = "Opt-in, apagado por defecto, sin identificadores.",
        intro = "Si quieres, puedes comparar tu drenaje y salud con otros " +
            "teléfonos parecidos. Es totalmente opcional.",
        sections = listOf(
            TutorialSection(
                heading = "Activar y comparar",
                steps = listOf(
                    "Busca «Comunidad y estadísticas anónimas» en Ajustes.",
                    "Lee qué se enviaría antes de activar: modelo, drenaje " +
                        "nocturno, salud, banda de Hz y límite de carga.",
                    "Actívalo solo si estás de acuerdo y toca «Enviar y " +
                        "comparar ahora».",
                    "Mira tu posición frente a teléfonos parecidos y usa " +
                        "«Borrar comparación» cuando quieras."
                ),
                note = "Viene apagado por defecto. Sin cuentas, sin nombre, " +
                    "sin identificadores de tu teléfono. Si lo apagas, deja " +
                    "de enviar."
            )
        )
    ),
    // --------------------------------------------------------------- 11
    TutorialTopic(
        title = "Respaldo: exportar, importar y automático",
        summary = "Tu historial en un archivo tuyo, local y recuperable.",
        intro = "Tus registros valen: con el respaldo los guardas, los " +
            "mueves a otro teléfono y los recuperas si cambias de equipo.",
        sections = listOf(
            TutorialSection(
                heading = "Exportar e importar",
                steps = listOf(
                    "En «Tu historial», toca «Exportar historial» y elige dónde " +
                        "guardar el archivo.",
                    "Guarda una copia fuera del teléfono si el historial te " +
                        "importa mucho.",
                    "Para recuperar, toca «Importar historial», elige el " +
                        "archivo y lee el aviso antes de confirmar.",
                    "Comprueba después que tus noches y salud se vean como esperas."
                )
            ),
            TutorialSection(
                heading = "Respaldo automático local",
                steps = listOf(
                    "En Mods, abre «Respaldo automático local» y actívalo.",
                    "Elige la carpeta donde Baterion guardará el archivo: es " +
                        "un archivo local tuyo, no una nube de Baterion.",
                    "Toca «Respaldar ahora» para probar que se crea bien.",
                    "Para volver atrás, usa «Restaurar desde un respaldo» y " +
                        "elige el archivo."
                )
            )
        )
    ),
    // --------------------------------------------------------------- 12
    TutorialTopic(
        title = "Widgets, tiles, atajos y voz",
        summary = "Baterion en tu pantalla de inicio y en tus ajustes rápidos.",
        intro = "Sin abrir la app: nivel, límite, drenaje de anoche y hasta " +
            "preguntar por voz.",
        sections = listOf(
            TutorialSection(
                heading = "Widgets",
                steps = listOf(
                    "Mantén pulsada la pantalla de inicio y toca «Widgets».",
                    "Busca Baterion y arrastra el widget que quieras.",
                    "El completo muestra nivel, drenaje de anoche y salud real.",
                    "«Baterion Carga» muestra nivel, límite vigente, modo de " +
                        "paso y tiempo hasta el límite.",
                    "«Baterion drenaje» y el widget grande de la noche muestran " +
                        "la última noche y su veredicto en grande.",
                    "Toca cualquier widget para abrir Baterion."
                )
            ),
            TutorialSection(
                heading = "Tiles y atajos",
                steps = listOf(
                    "Abre tus ajustes rápidos y toca editar para añadir tiles.",
                    "Añade «Límite de carga» y «Modo de paso» para encenderlos " +
                        "o apagarlos de un toque.",
                    "Mantén pulsado el icono de Baterion para ver sus atajos, " +
                        "como activar el límite sin entrar a la app."
                )
            ),
            TutorialSection(
                heading = "Preguntar por voz",
                steps = listOf(
                    "En «Informe y voz», toca «Preguntar por voz: ¿cuánto " +
                        "drené anoche?».",
                    "Habla claro y espera la respuesta con tus datos reales.",
                    "Toca «Escuchar respuesta» si prefieres oírla en vez de " +
                        "leerla.",
                    "También tienes el atajo de voz manteniendo pulsado el " +
                        "icono de Baterion."
                )
            )
        )
    ),
    // --------------------------------------------------------------- 13
    TutorialTopic(
        title = "Novedades 2.6.0",
        summary = "Las 10 funciones nuevas, explicadas una por una.",
        intro = "Lo nuevo de esta versión, con la misma regla de siempre: " +
            "si es estimación o depende de tu teléfono, la app lo dice.",
        sections = listOf(
            TutorialSection(
                heading = "Salud por mes y fecha estimada al 80%",
                steps = listOf(
                    "Abre Salud y mira tu salud mes a mes con su tendencia.",
                    "Revisa la fecha estimada en que llegarías al 80% según " +
                        "tu ritmo real de desgaste.",
                    "Úsala como guía para planear, no como promesa: si cambias " +
                        "hábitos, la fecha se mueve."
                ),
                note = "La estimación sale de tus datos reales registrados. " +
                    "Con pocos meses de datos, la app lo declara y la fecha " +
                    "es menos firme."
            ),
            TutorialSection(
                heading = "Aviso de posible batería hinchada o dañada",
                steps = listOf(
                    "Si el sistema muestra señales raras (salud que cae de " +
                        "golpe, temperatura o voltaje anormales), Baterion te " +
                        "avisa de una posible batería hinchada o dañada.",
                    "Lee la guía del aviso y revisa el teléfono: tapa que se " +
                        "levanta, pantalla despegada o bulto son señales físicas.",
                    "Si ves algo así, deja de cargar y ve a un servicio " +
                        "técnico cuanto antes.",
                    "No intentes abrir el teléfono ni pinchar la batería."
                ),
                note = "Es un aviso por señales del sistema, nunca un " +
                    "diagnóstico seguro. Solo un técnico puede confirmarlo."
            ),
            TutorialSection(
                heading = "Modo bolsillo mejorado",
                steps = listOf(
                    "Activa «Modo bolsillo» en Ajustes, Alertas.",
                    "Usa el sensor de proximidad: si la pantalla sigue " +
                        "encendida y tapada más de un minuto, te avisa.",
                    "Sirve para bolsillo o bolso: evitas toques fantasma y " +
                        "gasto innecesario.",
                    "Funciona con el monitor activo y gasta muy poco."
                )
            ),
            TutorialSection(
                heading = "Carga inalámbrica Qi",
                steps = listOf(
                    "Pon el teléfono en tu base Qi y abre Cargando: verás que " +
                        "detecta carga inalámbrica.",
                    "Pon un límite propio para Qi, distinto al de cable si " +
                        "quieres.",
                    "Activa el aviso de calor propio de Qi: la carga " +
                        "inalámbrica calienta más, y te avisa si pasa tu umbral.",
                    "Si calienta seguido, quita el cover grueso y centra bien " +
                        "el teléfono en la base."
                )
            ),
            TutorialSection(
                heading = "Estadísticas por cargador",
                steps = listOf(
                    "Abre «Tus cargadores» en Cargando.",
                    "Mira por cada cargador: sesiones, velocidad media y calor " +
                        "medio.",
                    "Compara tu cargador rápido contra el lento con datos, no " +
                        "con sensaciones.",
                    "Si uno calienta mucho o carga raro, la prueba de cargador " +
                        "y cable te ayuda a confirmarlo."
                )
            ),
            TutorialSection(
                heading = "Ahorro por app: reposo profundo guiado",
                steps = listOf(
                    "En Uso, toca la app que más gasta en segundo plano.",
                    "Toca la opción de reposo profundo guiado de un toque.",
                    "Sigue la guía: Baterion te lleva al ajuste exacto del " +
                        "sistema para poner esa app en reposo profundo.",
                    "Mide la noche siguiente y compara el drenaje."
                ),
                note = "Una app en reposo profundo puede tardar en avisarte. " +
                    "No lo uses en tu mensajería principal si necesitas " +
                    "avisos al instante."
            ),
            TutorialSection(
                heading = "Notificación persistente configurable",
                steps = listOf(
                    "En Ajustes, Monitor de batería, elige qué muestra la " +
                        "notificación permanente.",
                    "Activa o apaga cada dato: nivel, límite, Hz y temperatura.",
                    "Deja solo lo que miras de verdad para que no estorbe.",
                    "Si no quieres verla, «Ocultar notificación» sigue ahí y " +
                        "el registro continúa."
                )
            ),
            TutorialSection(
                heading = "Historial de límites aplicados",
                steps = listOf(
                    "En Cargando, abre «Historial de límites».",
                    "Mira qué límite mandó cada noche y por qué: horario, " +
                        "cargador, Wi-Fi, perfil o carga completa a tu hora.",
                    "Si una noche cargó distinto a lo que esperabas, ahí está " +
                        "la explicación sin adivinar.",
                    "Ajusta la regla que mandó si no era lo que querías."
                )
            ),
            TutorialSection(
                heading = "Prueba de autonomía antes y después",
                steps = listOf(
                    "Abre la «Prueba de autonomía» guiada antes de tu cambio " +
                        "(una app, un ajuste, un perfil).",
                    "Sigue los pasos y deja que mida tu autonomía real.",
                    "Haz tu cambio y repite la prueba después, en condiciones " +
                        "parecidas.",
                    "Comparte el informe antes/después con quien quieras " +
                        "desde el botón de compartir."
                )
            ),
            TutorialSection(
                heading = "Accesos rápidos en bloqueo y AOD",
                steps = listOf(
                    "Busca los accesos rápidos de Baterion para pantalla de " +
                        "bloqueo o AOD en Ajustes.",
                    "Si tu sistema lo permite, añádelos para ver nivel y " +
                        "límite sin desbloquear.",
                    "Si tu teléfono no lo permite, Baterion te lo dice y te " +
                        "ofrece el atajo equivalente: widget, tile o atajo del " +
                        "icono.",
                    "Elige el que tu sistema sí deje y pruébalo bloqueando " +
                        "la pantalla."
                ),
                note = "No todos los teléfonos dejan accesos en bloqueo o " +
                    "AOD. Cuando no se puede, la app lo declara y da la " +
                    "alternativa honesta."
            )
        )
    )
)
