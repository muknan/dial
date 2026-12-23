package app.dial.tv.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import app.dial.tv.device.Press
import app.dial.tv.device.first
import app.dial.tv.device.held
import app.dial.tv.device.press as meaning
import app.dial.tv.device.argb
import app.dial.tv.device.readable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Ink {
    val page = Color(0xFF0C0E12)
    val sheet = Color(0xFF14171D)
    val raised = Color(0xFF1D2129)
    val line = Color(0xFF2B303A)
    val paper = Color(0xFFF4F1EA)
    val text = paper
    val soft = Color(0xFFB4B5BA)
    val faint = Color(0xFF858992)
    val live = Color(0xFFFF6A4D)
    val danger = Color(0xFFE5484D)
}

object Type {
    val display = TextStyle(fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp)
    val title = TextStyle(fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
    val heading = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val item = TextStyle(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
    val body = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
    val small = TextStyle(fontSize = 12.5.sp, lineHeight = 16.sp)
    val number = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum")
}

val round = RoundedCornerShape(10.dp)
/** Keeps everything that matters off a TV's cropped edges. */
val edgeX = 48.dp
val edgeY = 27.dp

/** Text and icons on a focused (light) surface turn dark by reading these. */
val LocalInk = compositionLocalOf { Ink.text }
val LocalSoft = compositionLocalOf { Ink.soft }

@Composable
fun Txt(text: String, modifier: Modifier = Modifier, style: TextStyle = Type.body, color: Color = LocalInk.current, lines: Int = 1, align: TextAlign = TextAlign.Start, weight: FontWeight? = null, size: TextUnit? = null) {
    var s = style.copy(color = color, textAlign = align)
    if (weight != null) s = s.copy(fontWeight = weight)
    if (size != null) s = s.copy(fontSize = size, lineHeight = size * 1.2f)
    BasicText(text, modifier, s, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
fun Soft(text: String, modifier: Modifier = Modifier, style: TextStyle = Type.small, lines: Int = 1) = Txt(text, modifier, style, LocalSoft.current, lines)

@Composable
fun Glyph(icon: ImageVector, modifier: Modifier = Modifier, size: Dp = 20.dp, tint: Color = LocalInk.current) =
    Box(modifier.size(size).drawWithPainter(rememberVectorPainter(icon), tint))

private fun Modifier.drawWithPainter(p: androidx.compose.ui.graphics.painter.Painter, tint: Color) = drawBehind { with(p) { draw(size, colorFilter = ColorFilter.tint(tint)) } }

private val okKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.ButtonA)

/** OK and hold-OK on a remote. A key-up that began on another screen is ignored, so one press never does two things. */
fun Modifier.press(onLong: (() -> Unit)? = null, taps: Boolean = true, onTap: () -> Unit = {}, onClick: () -> Unit): Modifier = composed {
    val click by rememberUpdatedState(onClick)
    val long by rememberUpdatedState(onLong); val tap by rememberUpdatedState(onTap)
    var down by remember { mutableStateOf(false) }
    onKeyEvent { e ->
        if (e.meaning == Press.MENU && long != null) { if (e.type == KeyEventType.KeyUp) long?.invoke(); return@onKeyEvent true }
        if (e.key !in okKeys) return@onKeyEvent false
        when {
            e.type == KeyEventType.KeyDown && e.first -> down = true
            e.type == KeyEventType.KeyDown && down && long != null && e.held -> { down = false; long?.invoke() }
            e.type == KeyEventType.KeyUp && down -> { down = false; click() }
        }
        true
    }.then(if (!taps) Modifier else Modifier.pointerInput(Unit) { detectTapGestures(onLongPress = if (byMouse) null else ({ long?.invoke() }), onTap = { tap(); click() }) })
        .then(if (!byMouse) Modifier else Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed && long != null && e.changes.none { it.isConsumed }) { e.changes.forEach { it.consume() }; tap(); long?.invoke() } } } })
        .semantics(mergeDescendants = true) { role = Role.Button; onClick { click(); true }; if (long != null) onLongClick { long?.invoke(); true } }
}

/**
 * Anything the remote can land on. Focus is a light surface with dark text: readable from a couch, with no guessing.
 * Under a mouse things only lift a shade; [main] marks the one button a page is about, which is light then.
 */
@Composable
fun Pressable(
    onClick: () -> Unit, modifier: Modifier = Modifier, onLong: (() -> Unit)? = null, shape: Shape = round, rest: Color = Color.Transparent,
    focus: FocusRequester? = null, grow: Float = 1f, chosen: Boolean = false, label: String? = null, enabled: Boolean = true, main: Boolean = false,
    onFocus: ((Boolean) -> Unit)? = null, content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val ui = LocalUi.current; val self = remember { FocusRequester() }; val spare = remember { FocusRequester() }
    val hover = remember { MutableInteractionSource() }; val over = byMouse && hover.collectIsHoveredAsState().value && Pointing.on
    val lit = if (Pointing.on) main else focused
    val scale by animateFloatAsState(if (over || focused && !Pointing.on) grow else 1f, tween(140), label = "grow")
    Box(
        // Always there, so that becoming the chosen one never rebuilds what follows and drops the focus.
        modifier.focusRequester(focus ?: spare)
            .focusRequester(self)
            // Under a mouse only the click itself chooses: focus passes over other things on its way there.
            .onFocusChanged { if (it.isFocused != focused) { focused = it.isFocused; if (focused && ui.panel == null && !ui.closing) ui.returnTo = self; if (!Pointing.on || !focused) onFocus?.invoke(focused) } }
            .press(onLong, onTap = { if (Pointing.on) { runCatching { self.requestFocus() }; onFocus?.invoke(true) } }, onClick = onClick)
            .then(if (byMouse) Modifier.hoverable(hover) else Modifier)
            .semantics { selected = chosen; if (label != null) contentDescription = label }
            .focusable(enabled, remember { MutableInteractionSource() })
            .graphicsLayer { scaleX = scale; scaleY = scale }.clip(shape).background(if (lit) (if (over) Color.White else Ink.paper) else if (over) (if (rest == Ink.raised) Ink.line else Ink.raised) else rest, shape),
    ) {
        CompositionLocalProvider(LocalInk provides if (lit) Ink.page else Ink.text, LocalSoft provides if (lit) Color(0xFF4A4D55) else Ink.soft) { content(lit) }
    }
}

@Composable
fun Btn(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, focus: FocusRequester? = null, busy: Boolean = false, on: Boolean = false, main: Boolean = false, onFocus: ((Boolean) -> Unit)? = null) =
    Pressable({ if (!busy) onClick() }, modifier.height(40.dp), rest = Ink.raised, focus = focus, chosen = on, main = main, onFocus = onFocus) { focused ->
        Row(Modifier.fillMaxHeight().padding(horizontal = 16.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            if (busy) Ring() else if (icon != null) Glyph(icon, size = 19.dp, tint = if (on && !focused) Ink.live else LocalInk.current)
            Txt(text, style = Type.item)
        }
    }

/** The small turning ring beside words that say what's happening. */
@Composable
fun Ring(size: Dp = 16.dp, color: Color = LocalInk.current) {
    val turn by rememberInfiniteTransition(label = "ring").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "turn")
    Box(Modifier.size(size).drawBehind { drawArc(color, turn, 280f, false, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round), topLeft = Offset(2f, 2f), size = Size(this.size.width - 4f, this.size.height - 4f)) })
}

@Composable
fun Busy(text: String, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Ring(); Txt(text, style = Type.body, color = Ink.soft) }

@Composable
fun Line(fraction: Float, modifier: Modifier = Modifier, height: Dp = 3.dp, color: Color = Ink.live, track: Color = LocalInk.current.copy(alpha = .18f)) =
    Box(modifier.height(height).drawBehind {
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        if (fraction > 0) drawRoundRect(color, size = Size((size.width * fraction.coerceIn(0f, 1f)).coerceAtLeast(size.height), size.height), cornerRadius = r)
    })

/** Logos drawn in black or navy vanish on a dark tile; these get a light one. Remembered per picture. */
private val darkLogos = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
private fun isDark(b: coil3.BitmapImage): Boolean {
    var light = 0f; var n = 0; var clear = 0
    for (y in 1..22) for (x in 1..22) {
        val c = Color(b.argb(x * (b.width - 1) / 23, y * (b.height - 1) / 23))
        if (c.alpha < .5f) clear++ else { light += 0.3f * c.red + 0.59f * c.green + 0.11f * c.blue; n++ }
    }
    return clear > 40 && n > 0 && light / n < .3f
}

/** A channel's logo, or its name set in type when it has none or it doesn't load. */
@Composable
fun Logo(url: String, name: String, modifier: Modifier = Modifier, focused: Boolean = false, size: TextUnit = 11.sp, inset: Dp = 4.dp) {
    var ok by remember(url) { mutableStateOf(false) }
    var dark by remember(url) { mutableStateOf(darkLogos[url] == true) }
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(if (ok && dark) Color(0xFFE9E6DF) else if (focused) Color(0xFF22262F) else Color(0xFF1A1E25)), Alignment.Center) {
        if (!ok) Txt(if (size >= 14.sp && name.length <= 24) name else initials(name), Modifier.padding(horizontal = inset), style = Type.small, color = Ink.soft, weight = FontWeight.Bold, size = size, align = TextAlign.Center, lines = if (size >= 14.sp) 3 else 1)
        if (url.isNotBlank()) {
            val context = coil3.compose.LocalPlatformContext.current
            AsyncImage(remember(url) { coil3.request.ImageRequest.Builder(context).data(url).readable().build() }, null, Modifier.fillMaxSize().padding(inset), contentScale = ContentScale.Fit, onState = { s ->
                if (s is AsyncImagePainter.State.Success) { (s.result.image as? coil3.BitmapImage)?.let { b -> dark = darkLogos.getOrPut(url) { isDark(b) } }; ok = true } else ok = false
            })
        }
    }
}

fun initials(name: String): String {
    val w = name.substringBefore(" (").split(' ', '-').map { it.trim { c -> !c.isLetterOrDigit() && c != '+' } }.filter { it.isNotEmpty() }
    return when {
        w.isEmpty() -> ""
        w[0].length <= 5 -> (listOf(w[0]) + w.drop(1).filter { it.all(Char::isDigit) }.take(1)).joinToString(" ")
        else -> w.take(3).joinToString("") { if (it.all(Char::isDigit) || it == "TV") it else it.take(1).uppercase() }.let { if (it.length == 1) w[0].take(4) else it }
    }
}

/** A picture that never shows a broken icon: without one, the title itself fills the space. */
@Composable
fun Art(url: String, name: String, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop, titled: Boolean = true, onFail: () -> Unit = {}) {
    var ok by remember(url) { mutableStateOf(false) }
    Box(modifier.background(Brush.verticalGradient(listOf(Color(0xFF262B35), Color(0xFF171A21))))) {
        if (!ok && titled) Txt(name, Modifier.align(Alignment.BottomStart).padding(10.dp), Type.item, Ink.soft, lines = 4)
        if (url.isNotBlank()) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = scale, onState = { ok = it is AsyncImagePainter.State.Success; if (it is AsyncImagePainter.State.Error) onFail() })
    }
}

/** Focus ring for pictures, which can't turn light the way rows do. */
fun Modifier.ring(focused: Boolean, shape: Shape = round) = if (focused) border(2.5.dp, Ink.paper, shape) else this

@Composable
fun PictureCard(url: String, name: String, width: Dp, height: Dp, onClick: () -> Unit, modifier: Modifier = Modifier, under: String? = null, progress: Float = 0f, focus: FocusRequester? = null, onLong: (() -> Unit)? = null, onFocus: ((Boolean) -> Unit)? = null) {
    var f by remember { mutableStateOf(false) }
    Column(modifier.width(width)) {
        Pressable(onClick, Modifier.size(width, height), onLong, focus = focus, grow = 1.05f, label = name, onFocus = { f = it; onFocus?.invoke(it) }) { focused ->
            Art(url, name, Modifier.fillMaxSize().clip(round))
            if (progress > 0) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(26.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))))
                Line(progress, Modifier.align(Alignment.BottomCenter).padding(horizontal = 9.dp, vertical = 8.dp).fillMaxWidth(), track = Color(0x66FFFFFF))
            }
            Box(Modifier.fillMaxSize().ring(focused))
        }
        if (under != null) {
            // Room for a name of two lines under every card, so a row's height never depends on which names are in view.
            Column(Modifier.heightIn(min = with(LocalDensity.current) { Type.small.lineHeight.toDp() } * 3 + 9.dp).padding(top = 9.dp)) {
                Txt(name, style = Type.small, color = if (f && !Pointing.on) Ink.text else Ink.soft, weight = FontWeight.Medium, lines = 2)
                if (under.isNotEmpty()) Txt(under, style = Type.small, color = Ink.faint)
            }
        }
    }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) =
    Row(modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Txt(text, style = Type.heading); trailing?.invoke(this) }

/** What a blank page says: why it's empty and the one thing to do about it. */
@Composable
fun Empty(title: String, say: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) =
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        Txt(title, style = Type.title)
        Txt(say, Modifier.width(420.dp), Type.body, Ink.soft, lines = 4)
        if (action != null) { Spacer(Modifier.height(6.dp)); action() }
    }

@Composable
fun Dot(color: Color = Ink.live, size: Dp = 7.dp) = Box(Modifier.size(size).clip(CircleShape).background(color))

// ---- Times, all in the TV's own zone ----

private val clockTime = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val dayName = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
private val fullDate = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)

fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
fun clock(ms: Long): String = at(ms).format(clockTime)
/** "8:00 – 11:00 PM", or both halves when they differ. */
fun span(a: Long, b: Long): String { val x = clock(a); val y = clock(b); return if (x.takeLast(2) == y.takeLast(2)) "${x.dropLast(3)} – $y" else "$x – $y" }
fun day(ms: Long, now: Long): String {
    val d = at(ms).toLocalDate(); val t = at(now).toLocalDate()
    return when (d) { t -> "Today"; t.plusDays(1) -> "Tomorrow"; t.minusDays(1) -> "Yesterday"; else -> d.format(dayName) }
}
fun date(ms: Long): String = at(ms).format(fullDate)
fun weekday(d: LocalDate): String = d.format(dayName)
fun runtime(minutes: Int) = when { minutes <= 0 -> ""; minutes < 60 -> "$minutes min"; minutes % 60 == 0 -> "${minutes / 60} h"; else -> "${minutes / 60} h ${minutes % 60} min" }
fun timecode(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
fun facts(vararg parts: String?) = parts.filter { !it.isNullOrBlank() }.joinToString("  ·  ")
fun through(start: Long, stop: Long, now: Long) = if (stop > start) ((now - start).toFloat() / (stop - start)).coerceIn(0f, 1f) else 0f
fun count(n: Int, one: String, many: String = one + "s") = "%,d %s".format(n, if (n == 1) one else many)
