package com.baterion.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import com.baterion.app.ui.theme.LocalPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlin.math.max
import kotlin.math.min

val CardShape = RoundedCornerShape(8.dp)

/**
 * Bloqueo del deslizar entre pestañas (2.7.4): mientras un slider
 * horizontal está tocado/arrastrándose, el HorizontalPager de la
 * raíz no se mueve, para que el slider no pelee con el cambio de
 * pestaña. La raíz lo provee; sin proveedor no hace nada.
 */
val LocalPagerScrollLock =
    compositionLocalOf<((Boolean) -> Unit)?> { null }

/** Altura máxima de la lista de novedades en el banner de actualización:
 *  con 10 novedades ocupaba toda la pantalla y no se llegaba a los botones
 *  (2.1.1). La lista se desplaza dentro; los botones quedan fijos fuera. */
const val UPDATE_CHANGES_MAX_HEIGHT_DP = 240

/**
 * Fuente del blur de las tarjetas Liquid Glass: el fondo con resplandores.
 * Lo provee la raíz; si no hay, la tarjeta queda translúcida sin blur.
 */
val LocalCardHazeState = androidx.compose.runtime.staticCompositionLocalOf<HazeState?> { null }

@Composable
fun BCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 17.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalPalette.current
    val cardHaze = LocalCardHazeState.current
    // En Liquid Glass la tarjeta es cristal con blur real (Haze) del fondo
    // con resplandores que pasa por detrás, velo blanco translúcido y borde
    // luminoso; en Android <12 Haze deja la translucidez sin desenfoque.
    // En los demás temas, superficie sólida.
    val bg = when {
        p.glass && cardHaze != null -> Modifier.hazeEffect(
            state = cardHaze,
            style = HazeStyle(
                backgroundColor = p.background,
                tints = listOf(HazeTint(Color.White.copy(alpha = 0.08f))),
                blurRadius = 18.dp
            )
        )
        p.glass -> Modifier.background(
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.05f))
            )
        )
        else -> Modifier.background(p.surface)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .then(bg)
            .border(1.dp, p.border, CardShape)
            .padding(contentPadding),
        content = content
    )
}

/** Título de grupo de la vista previa: naranja, mayúsculas, chiquito. */
@Composable
fun SectionTitle(text: String) {
    val p = LocalPalette.current
    Text(
        text.uppercase(), color = p.primary, fontSize = 13.sp,
        fontWeight = FontWeight.ExtraBold, letterSpacing = 0.4.sp
    )
    Spacer(Modifier.height(8.dp))
}

@Composable
fun GroupTitle(text: String) = SectionTitle(text)

@Composable
fun ScreenTitle(title: String, subtitle: String? = null) {
    val p = LocalPalette.current
    Spacer(Modifier.height(6.dp))
    Text(
        title, color = p.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.4).sp
    )
    if (subtitle != null) {
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle, color = p.textSecondary, fontSize = 14.5.sp, lineHeight = 21.5.sp
        )
    }
    Spacer(Modifier.height(18.dp))
}

@Composable
fun InfoRow(label: String, value: String, valueColor: Color? = null) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Etiqueta y valor con peso: sin peso en el valor, un valor
        // largo aplastaba la etiqueta a unos pocos px y la fila
        // crecía con un hueco enorme (Extras 2.6.1, S25+).
        Text(label, color = p.textSecondary, fontSize = 14.5.sp, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(14.dp))
        Text(
            value, color = valueColor ?: p.text, fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End,
            modifier = Modifier.weight(1.3f)
        )
    }
}

@Composable
fun NoteText(text: String) {
    val p = LocalPalette.current
    Text(text, color = p.textSecondary, fontSize = 13.5.sp, lineHeight = 21.5.sp)
}

/** Novedades completas de la versión nueva, una por línea con viñeta.
 *  Con maxHeight la lista se desplaza dentro de esa altura y lo que va
 *  después (los botones) queda siempre visible. */
@Composable
fun UpdateChanges(changes: List<String>, maxHeight: Dp? = null) {
    val p = LocalPalette.current
    val scrollModifier = if (maxHeight != null) {
        Modifier.heightIn(max = maxHeight)
            .verticalScroll(rememberScrollState())
    } else {
        Modifier
    }
    Column(
        modifier = scrollModifier,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        changes.forEach { change ->
            Row {
                Text("•  ", color = p.primary, fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold, lineHeight = 20.sp)
                Text(change, color = p.textSecondary, fontSize = 13.5.sp,
                    lineHeight = 20.sp)
            }
        }
    }
}

@Composable
fun DividerLine() {
    val p = LocalPalette.current
    Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
}

/** Anillo de batería: verde de 100 a 21%, rojo de 20 a 1%. Solo aquí va ese semáforo. */
@Composable
fun BatteryRing(level: Int, size: Dp = 196.dp, stateLabel: String = "batería") {
    val p = LocalPalette.current
    val color = if (level >= 21) p.ok else p.danger
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = 14.dp.toPx()
            // El trazo se centra en el arco: sin inset sobresale stroke/2 de la caja.
            val inset = stroke / 2f
            val arcSize = androidx.compose.ui.geometry.Size(
                this.size.width - stroke, this.size.height - stroke
            )
            drawArc(
                color = p.track, startAngle = -90f, sweepAngle = 360f,
                useCenter = false, topLeft = Offset(inset, inset), size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
            drawArc(
                color = color, startAngle = -90f, sweepAngle = 360f * level / 100f,
                useCenter = false, topLeft = Offset(inset, inset), size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "$level", color = p.text, fontSize = 58.sp,
                    fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.7).sp,
                    lineHeight = 58.sp
                )
                Text(
                    "%", color = p.textSecondary, fontSize = 26.sp,
                    fontWeight = FontWeight.Bold, lineHeight = 58.sp
                )
            }
            Spacer(Modifier.height(5.dp))
            Text(stateLabel, color = p.textSecondary, fontSize = 13.5.sp)
        }
    }
}

/** Marca de Baterion dibujada: cuadrado degradado naranja, batería blanca, rayo recortado. */
@Composable
fun LogoMark(size: Dp = 40.dp) {
    val p = LocalPalette.current
    Canvas(
        Modifier.size(size).clip(RoundedCornerShape(8.dp))
            .background(Brush.verticalGradient(listOf(p.primary, p.amber)))
    ) {
        val w = this.size.width; val h = this.size.height
        val bw = w * 0.42f; val bh = h * 0.58f
        val left = (w - bw) / 2; val top = h * 0.26f
        // borne
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.42f, h * 0.17f),
            size = androidx.compose.ui.geometry.Size(w * 0.16f, h * 0.10f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.03f)
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(left, top),
            size = androidx.compose.ui.geometry.Size(bw, bh),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.07f)
        )
        // rayo en el color del fondo (recorte visual)
        val bolt = Path().apply {
            moveTo(w * 0.56f, h * 0.36f)
            lineTo(w * 0.42f, h * 0.58f)
            lineTo(w * 0.50f, h * 0.58f)
            lineTo(w * 0.45f, h * 0.76f)
            lineTo(w * 0.60f, h * 0.52f)
            lineTo(w * 0.52f, h * 0.52f)
            close()
        }
        drawPath(bolt, Brush.verticalGradient(listOf(p.primary, p.amber)))
    }
}

@Composable
fun PrimaryButton(
    text: String, enabled: Boolean = true, fillWidth: Boolean = true, onClick: () -> Unit
) {
    val p = LocalPalette.current
    Button(
        onClick = onClick, enabled = enabled, shape = CardShape,
        modifier = if (fillWidth) Modifier.fillMaxWidth().height(48.dp) else Modifier.height(48.dp),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 13.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = p.primary, contentColor = if (p.dark) Color(0xFF1A0E00) else Color.White,
            disabledContainerColor = p.surfaceAlt, disabledContentColor = p.textSecondary
        )
    ) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold) }
}

@Composable
fun SecondaryButton(
    text: String, enabled: Boolean = true, fillWidth: Boolean = false, onClick: () -> Unit
) {
    val p = LocalPalette.current
    OutlinedButton(
        onClick = onClick, enabled = enabled, shape = CardShape,
        modifier = if (fillWidth) Modifier.fillMaxWidth() else Modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 11.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = p.text, containerColor = p.surface
        ),
        border = androidx.compose.foundation.BorderStroke(1.dp, p.border)
    ) { Text(text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun FilterChips(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    val p = LocalPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { opt ->
            val active = opt == selected
            Box(
                Modifier.clip(RoundedCornerShape(999.dp))
                    .background(if (active) p.ok.copy(alpha = if (p.dark) 0.18f else 0.14f) else Color.Transparent)
                    .border(1.5.dp, if (active) p.ok else p.border, RoundedCornerShape(999.dp))
                    .clickable { onSelect(opt) }
                    .height(36.dp)
                    .padding(horizontal = 15.dp)
            ) {
                Text(
                    opt,
                    color = if (active) p.ok else p.textSecondary,
                    fontSize = 13.5.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
    }
}

@Composable
fun ToggleRow(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (detail != null) Text(detail, color = p.textSecondary, fontSize = 13.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = p.primary,
                uncheckedThumbColor = p.textSecondary,
                uncheckedTrackColor = p.surfaceAlt,
                uncheckedBorderColor = p.border
            )
        )
    }
}

@Composable
fun SliderRow(
    title: String, detail: String, value: Float, range: ClosedFloatingPointRange<Float>,
    valueLabel: String, onChange: (Float) -> Unit
) {
    val p = LocalPalette.current
    // Al tocar/arrastrar el slider se bloquea el pager (2.7.4): el
    // gesto horizontal es del slider, no del cambio de pestaña. La
    // presión se detecta al apoyar el dedo, antes del arrastre.
    val interactionSource = remember { MutableInteractionSource() }
    val dragged by interactionSource.collectIsDraggedAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val pagerLock = LocalPagerScrollLock.current
    LaunchedEffect(dragged, pressed) { pagerLock?.invoke(dragged || pressed) }
    DisposableEffect(Unit) { onDispose { pagerLock?.invoke(false) } }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(valueLabel, color = p.primary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Text(detail, color = p.textSecondary, fontSize = 13.sp)
        Slider(
            value = value, onValueChange = onChange, valueRange = range,
            interactionSource = interactionSource,
            colors = SliderDefaults.colors(
                thumbColor = p.primary, activeTrackColor = p.primary,
                inactiveTrackColor = p.surfaceAlt
            )
        )
    }
}

/** Línea simple con relleno suave; escala automática a los datos. */
@Composable
fun SimpleLineChart(values: List<Float>, modifier: Modifier = Modifier, color: Color? = null) {
    val p = LocalPalette.current
    val lineColor = color ?: p.primary
    Canvas(modifier.fillMaxWidth().height(110.dp)) {
        if (values.size < 2) {
            drawLine(
                p.border, Offset(0f, size.height / 2),
                Offset(size.width, size.height / 2), strokeWidth = 2f
            )
            return@Canvas
        }
        val minV = values.min()
        val maxV = values.max()
        val span = max(1f, maxV - minV)
        val pad = span * 0.15f
        val lo = minV - pad; val hi = maxV + pad
        fun x(i: Int) = size.width * i / (values.size - 1)
        fun y(v: Float) = size.height - (v - lo) / (hi - lo) * size.height
        val fill = Path().apply {
            moveTo(0f, size.height)
            values.forEachIndexed { i, v -> lineTo(x(i), y(v)) }
            lineTo(size.width, size.height)
            close()
        }
        drawPath(fill, lineColor.copy(alpha = 0.18f))
        val line = Path().apply {
            values.forEachIndexed { i, v ->
                if (i == 0) moveTo(x(i), y(v)) else lineTo(x(i), y(v))
            }
        }
        drawPath(line, lineColor, style = Stroke(3f, cap = StrokeCap.Round))
    }
}

/** Barras de la semana (tiempo al 100%). */
@Composable
fun WeekBars(data: List<Pair<String, Float>>) {
    val p = LocalPalette.current
    val maxV = max(0.5f, data.maxOfOrNull { it.second } ?: 0.5f)
    Row(
        Modifier.fillMaxWidth().height(118.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Bottom
    ) {
        data.forEach { (label, hours) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val barH = (hours / maxV * 84f).coerceAtLeast(3f)
                Box(
                    Modifier.width(30.dp).height(barH.dp)
                        .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 3.dp, bottomEnd = 3.dp))
                        .background(
                            when {
                                hours <= 0f -> p.track
                                hours >= 2f -> Color(0xFF9A3412)
                                else -> p.primary
                            }
                        )
                )
                Spacer(Modifier.height(7.dp))
                Text(label, color = p.textSecondary, fontSize = 12.sp)
            }
        }
    }
}

/** Barra de progreso fina (salud, consejos). */
@Composable
fun ProgressBar(fraction: Float, color: Color? = null) {
    val p = LocalPalette.current
    Box(
        Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(8.dp))
            .background(p.track)
    ) {
        Box(
            Modifier.fillMaxWidth(min(1f, max(0f, fraction))).height(10.dp)
                .clip(RoundedCornerShape(8.dp)).background(color ?: p.primary)
        )
    }
}


/** Vista previa aprobada: pregunta grande (25/900) + frase corta debajo.
 *  [title] queda como nombre de pantalla para accesibilidad/compatibilidad;
 *  en pantalla manda la pregunta, igual que en la vista previa. */
@Composable
fun QuestionHeader(title: String, question: String, phrase: String) {
    val p = LocalPalette.current
    Spacer(Modifier.height(8.dp))
    Text(question, color = p.text, fontSize = 25.sp, lineHeight = 29.sp,
        fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp)
    Spacer(Modifier.height(4.dp))
    Text(phrase, color = p.textSecondary, fontSize = 14.sp, lineHeight = 20.sp)
    Spacer(Modifier.height(16.dp))
}

/** Pastilla de estado de la vista previa: punto + «Muy bien» / «Bien» / aviso. */
@Composable
fun StatusPill(text: String, good: Boolean? = true) {
    val p = LocalPalette.current
    val fg = when (good) { true -> p.ok; false -> p.danger; null -> p.amber }
    Row(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(fg.copy(alpha = if (p.dark) 0.16f else 0.13f))
            .padding(horizontal = 11.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(7.dp).clip(RoundedCornerShape(999.dp)).background(fg))
        Spacer(Modifier.width(6.dp))
        Text(text, color = fg, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
    }
}

/** Frase «qué significa» de la vista previa: texto principal, no gris chiquito. */
@Composable
fun MeaningText(text: String) {
    val p = LocalPalette.current
    Text(text, color = p.text, fontSize = 14.5.sp, lineHeight = 21.5.sp)
}

/** Enlace «¿Qué es…?» naranja de la vista previa. */
@Composable
fun WhyText(text: String, onClick: (() -> Unit)? = null) {
    val p = LocalPalette.current
    Text(
        text, color = p.primary, fontSize = 13.5.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(top = 6.dp, bottom = 2.dp)
    )
}

/** Tarjeta de la vista previa: etiqueta, número grande protagonista,
 *  pastilla bien/mal arriba a la derecha y frase de qué significa. */
@Composable
fun BigMetricCard(
    label: String, value: String, unit: String, phrase: String,
    status: String? = null, statusGood: Boolean? = true,
    valueColor: Color? = null
) {
    val p = LocalPalette.current
    BCard(contentPadding = PaddingValues(16.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Text(label, color = p.textSecondary, fontSize = 13.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (status != null) StatusPill(status, statusGood)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, color = valueColor ?: p.primary, fontSize = 52.sp,
                lineHeight = 56.sp, fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-1.5).sp)
            if (unit.isNotEmpty()) Text(unit, color = p.textSecondary,
                fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 56.sp)
        }
        Spacer(Modifier.height(4.dp))
        MeaningText(phrase)
    }
    Spacer(Modifier.height(12.dp))
}

/** Tarjeta mitad de la rejilla 2×2 de la vista previa (grid2). */
@Composable
fun MiniMetricCard(
    label: String, value: String, unit: String, phrase: String,
    why: String? = null, modifier: Modifier = Modifier,
    valueColor: Color? = null
) {
    val p = LocalPalette.current
    BCard(modifier = modifier, contentPadding = PaddingValues(16.dp)) {
        Text(label, color = p.textSecondary, fontSize = 13.sp,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, color = valueColor ?: p.text, fontSize = 29.sp,
                lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.6).sp)
            if (unit.isNotEmpty()) Text(unit, color = p.textSecondary,
                fontSize = 14.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp)
        }
        Spacer(Modifier.height(4.dp))
        MeaningText(phrase)
        if (why != null) {
            Spacer(Modifier.weight(1f))
            WhyText(why)
        }
    }
}

/** Estado vacío como la vista previa: número «—», qué falta y qué hacer,
 *  sin inventar datos. */
@Composable
fun EmptyPreviewCard(label: String, phrase: String, status: String = "Sin medición") {
    BigMetricCard(label, "—", "", phrase, status = status, statusGood = null)
}

/** Barra segmentada (sueño profundo / ligero / despierto) de la vista previa. */
@Composable
fun SegmentBar(parts: List<Pair<Float, Color>>) {
    val total = parts.sumOf { it.first.toDouble() }.toFloat()
    Row(
        Modifier.fillMaxWidth().height(14.dp)
            .clip(RoundedCornerShape(999.dp)),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        parts.forEach { (v, c) ->
            if (v > 0f && total > 0f) {
                Box(Modifier.weight(v / total).height(14.dp).background(c))
            }
        }
        if (total <= 0f) Box(Modifier.fillMaxWidth().height(14.dp).background(LocalPalette.current.track))
    }
}

/** Pestañas internas tipo pastilla de la vista previa (tabs):
 *  borde fino, activa naranja con texto oscuro. */
@Composable
fun InnerTabs(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { opt ->
            val active = opt == selected
            Box(
                Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(999.dp))
                    .background(if (active) p.primary else Color.Transparent)
                    .border(1.5.dp, if (active) p.primary else p.border, RoundedCornerShape(999.dp))
                    .clickable { onSelect(opt) }
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(opt, color = if (active) {
                        if (p.dark) Color(0xFF1A0E00) else Color.White
                    } else p.textSecondary,
                    fontSize = if (opt.length > 10) 12.5.sp else 14.sp,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    maxLines = 1, softWrap = false)
            }
        }
    }
    Spacer(Modifier.height(16.dp))
}

/** Detalle completo sin perder funciones: tarjeta desplegable «+ / –»
 *  como los «Detalles técnicos» de la vista previa. */
@Composable
fun VerMasSection(
    title: String, phrase: String,
    expandedState: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalPalette.current
    var internalExpanded by remember { mutableStateOf(false) }
    val expanded = expandedState ?: internalExpanded
    fun setExpanded(v: Boolean) {
        internalExpanded = v
        onExpandedChange?.invoke(v)
    }
    BCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 15.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { setExpanded(!expanded) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = p.text, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                if (phrase.isNotEmpty()) Text(phrase, color = p.textSecondary,
                    fontSize = 13.sp, lineHeight = 18.sp)
            }
            Spacer(Modifier.width(10.dp))
            Text(if (expanded) "–" else "+", color = p.primary,
                fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
    if (expanded) {
        Spacer(Modifier.height(12.dp))
        Column { content() }
    }
    Spacer(Modifier.height(12.dp))
}
