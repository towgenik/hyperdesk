package dev.hyperdesk

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.BatteryManager
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.layout.onSizeChanged
import android.media.AudioManager
import android.view.KeyEvent
import dev.hyperdesk.shell.ShellClient
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object C {
    /** The active theme. Snapshot state, so Compose redraws when it changes. */
    var theme by mutableStateOf(Themes.all.first { it.id == Themes.FALLBACK })
        private set

    val dark: Boolean get() = theme.dark
    val accent: Color get() = Color(theme.accent)
    /** Text colour that reads on top of [accent]. */
    val onAccent: Color get() = if (accent.red * 0.299f + accent.green * 0.587f + accent.blue * 0.114f > 0.6f) Color.Black else Color.White

    /** App background. */
    val bg get() = Color(theme.bg)
    val bar get() = Color(theme.bar)
    val surface get() = Color(theme.surface)
    val card get() = Color(theme.card)
    /** Code blocks, pairing boxes and other sunken panels. */
    val code get() = Color(theme.code)
    val field get() = Color(theme.field)
    val hover get() = Color(theme.hover)
    val active get() = Color(theme.active)
    val stroke get() = Color(theme.stroke)
    /** Tooltips and other floating hints. */
    val tip get() = Color(theme.tip)
    /** Background behind window thumbnails and screenshots. */
    val preview get() = Color(theme.preview)
    val text get() = Color(theme.text)
    val dim get() = Color(theme.dim)
    val danger get() = Color(theme.danger)
    val ok get() = Color(theme.ok)

    /** Read the chosen theme (Settings → Look, or Super+Ctrl+T). */
    fun apply(ctx: Context) { theme = Themes.byId(Prefs.themeName, ctx) }

    fun applyTo(id: String, ctx: Context) {
        Prefs.themeName = id
        theme = Themes.byId(id, ctx)
    }
}

@Composable
fun DeskTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    // "Dynamic" follows the OS palette, so re-apply when the system's night mode changes.
    remember(systemDark) { C.apply(ctx) }
    content()
}

/** Panels fade and rise into place from [origin] when they are shown. */
@Composable
fun Appear(origin: TransformOrigin = TransformOrigin(0.5f, 1f), content: @Composable () -> Unit) {
    val k = remember { Animatable(0f) }
    LaunchedEffect(Unit) { k.animateTo(1f, tween(170)) }
    Box(
        Modifier.graphicsLayer {
            alpha = k.value
            scaleX = 0.96f + 0.04f * k.value
            scaleY = 0.96f + 0.04f * k.value
            translationY = (1f - k.value) * 14.dp.toPx()
            transformOrigin = origin
        },
    ) { content() }
}

enum class Icon { Wifi, Bluetooth, Phone, Camera, Record, Volume, Gear, Prev, Play, Next, Search, Globe, Equals, Layout, Dock, Moon }

/** Small line icons drawn in code, so they stay crisp at any density and need no assets. */
@Composable
fun Glyph(icon: Icon, color: Color, size: Dp = 18.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height
    val st = Stroke(w * 0.09f, cap = StrokeCap.Round)
    fun line(x0: Float, y0: Float, x1: Float, y1: Float) = drawLine(color, Offset(w * x0, h * y0), Offset(w * x1, h * y1), st.width, StrokeCap.Round)
    when (icon) {
        Icon.Wifi -> {
            for ((i, r) in listOf(0.78f, 0.52f, 0.26f).withIndex()) {
                drawArc(color, 225f, 90f, false, Offset(w * (0.5f - r / 1.2f), h * (0.86f - r / 1.2f)), Size(w * r / 0.6f, h * r / 0.6f), style = st, alpha = 1f - i * 0f)
            }
            drawCircle(color, w * 0.06f, Offset(w * 0.5f, h * 0.84f))
        }
        Icon.Bluetooth -> {
            line(0.5f, 0.08f, 0.5f, 0.92f); line(0.5f, 0.08f, 0.74f, 0.3f); line(0.74f, 0.3f, 0.26f, 0.7f)
            line(0.5f, 0.92f, 0.74f, 0.7f); line(0.74f, 0.7f, 0.26f, 0.3f)
        }
        Icon.Phone -> {
            drawRoundRect(color, Offset(w * 0.27f, h * 0.06f), Size(w * 0.46f, h * 0.88f), CornerRadius(w * 0.1f), style = st)
            line(0.44f, 0.82f, 0.56f, 0.82f)
        }
        Icon.Camera -> {
            drawRoundRect(color, Offset(w * 0.08f, h * 0.26f), Size(w * 0.84f, h * 0.58f), CornerRadius(w * 0.1f), style = st)
            drawCircle(color, w * 0.15f, Offset(w * 0.5f, h * 0.55f), style = st)
            line(0.36f, 0.26f, 0.42f, 0.14f); line(0.42f, 0.14f, 0.58f, 0.14f); line(0.58f, 0.14f, 0.64f, 0.26f)
        }
        Icon.Record -> {
            drawCircle(color, w * 0.32f, Offset(w / 2, h / 2))
            drawCircle(color.copy(alpha = 0.4f), w * 0.44f, Offset(w / 2, h / 2), style = st)
        }
        Icon.Volume -> {
            val p = Path().apply { moveTo(w * 0.1f, h * 0.38f); lineTo(w * 0.28f, h * 0.38f); lineTo(w * 0.5f, h * 0.18f); lineTo(w * 0.5f, h * 0.82f); lineTo(w * 0.28f, h * 0.62f); lineTo(w * 0.1f, h * 0.62f); close() }
            drawPath(p, color)
            drawArc(color, -45f, 90f, false, Offset(w * 0.38f, h * 0.3f), Size(w * 0.4f, h * 0.4f), style = st)
            drawArc(color, -45f, 90f, false, Offset(w * 0.3f, h * 0.14f), Size(w * 0.64f, h * 0.72f), style = st)
        }
        Icon.Gear -> {
            drawCircle(color, w * 0.14f, Offset(w / 2, h / 2), style = st)
            for (i in 0 until 8) rotate(i * 45f) { drawLine(color, Offset(w / 2, h * 0.08f), Offset(w / 2, h * 0.22f), st.width, StrokeCap.Round) }
            drawCircle(color, w * 0.3f, Offset(w / 2, h / 2), style = st)
        }
        Icon.Prev -> { drawRect(color, Offset(w * 0.12f, h * 0.2f), Size(w * 0.1f, h * 0.6f)); drawPath(Path().apply { moveTo(w * 0.9f, h * 0.2f); lineTo(w * 0.3f, h * 0.5f); lineTo(w * 0.9f, h * 0.8f); close() }, color) }
        Icon.Next -> { drawRect(color, Offset(w * 0.78f, h * 0.2f), Size(w * 0.1f, h * 0.6f)); drawPath(Path().apply { moveTo(w * 0.1f, h * 0.2f); lineTo(w * 0.7f, h * 0.5f); lineTo(w * 0.1f, h * 0.8f); close() }, color) }
        Icon.Play -> {
            drawPath(Path().apply { moveTo(w * 0.08f, h * 0.18f); lineTo(w * 0.5f, h * 0.5f); lineTo(w * 0.08f, h * 0.82f); close() }, color)
            drawRect(color, Offset(w * 0.6f, h * 0.2f), Size(w * 0.11f, h * 0.6f)); drawRect(color, Offset(w * 0.81f, h * 0.2f), Size(w * 0.11f, h * 0.6f))
        }
        Icon.Globe -> {
            drawCircle(color, w * 0.4f, Offset(w / 2, h / 2), style = st)
            drawOval(color, Offset(w * 0.32f, h * 0.1f), Size(w * 0.36f, h * 0.8f), style = st)
            line(0.1f, 0.5f, 0.9f, 0.5f)
        }
        Icon.Equals -> { line(0.2f, 0.38f, 0.8f, 0.38f); line(0.2f, 0.62f, 0.8f, 0.62f) }
        Icon.Layout -> {
            // Four tiles with a gap, the arrangement every tiling layout descends from.
            val r = w * 0.32f
            val gap = w * 0.14f
            for ((x, y) in listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f)) {
                drawRoundRect(
                    color, Offset(w * 0.1f + x * (r + gap), h * 0.1f + y * (r + gap)), Size(r, r),
                    CornerRadius(w * 0.05f), style = st,
                )
            }
        }
        Icon.Dock -> {
            drawRoundRect(color, Offset(w * 0.08f, h * 0.12f), Size(w * 0.84f, h * 0.76f), CornerRadius(w * 0.14f), style = st)
            drawRoundRect(color, Offset(w * 0.2f, h * 0.64f), Size(w * 0.6f, h * 0.12f), CornerRadius(w * 0.06f))
        }
        Icon.Moon -> {
            // A crescent: the outer disc with a smaller disc bitten out of its top right.
            drawPath(
                Path().apply {
                    fillType = PathFillType.EvenOdd
                    addOval(Rect(Offset(w * 0.08f, h * 0.08f), Size(w * 0.84f, h * 0.84f)))
                    addOval(Rect(Offset(w * 0.44f, h * 0.16f), Size(w * 0.4f, h * 0.4f)))
                },
                color,
            )
        }
        Icon.Search -> { drawCircle(color, w * 0.28f, Offset(w * 0.43f, h * 0.43f), style = st); line(0.64f, 0.64f, 0.88f, 0.88f) }
    }
}

@Composable
fun Label(
    text: String, size: TextUnit = 13.sp, color: Color = C.text, weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier, maxLines: Int = 1, align: TextAlign = TextAlign.Start, mono: Boolean = false,
) = BasicText(
    text, modifier,
    TextStyle(color = color, fontSize = size, fontWeight = weight, textAlign = align, fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default),
    maxLines = maxLines, overflow = TextOverflow.Ellipsis,
)

/** Primary click, right-click (or long-press) as the secondary action, and middle-click as a third. */
fun Modifier.mouseClick(onSecondary: (() -> Unit)? = null, onTertiary: (() -> Unit)? = null, onClick: () -> Unit): Modifier =
    pointerInput(onClick, onSecondary, onTertiary) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            val secondary = currentEvent.buttons.isSecondaryPressed
            val tertiary = currentEvent.buttons.isTertiaryPressed
            var timedOut = false
            val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() }
                ?: run { timedOut = true; null }
            when {
                tertiary && onTertiary != null -> onTertiary()
                (secondary || timedOut) && onSecondary != null -> onSecondary()
                up != null -> onClick()
            }
        }
    }

@Composable
fun HoverBox(
    modifier: Modifier = Modifier, selected: Boolean = false, radius: Dp = 0.dp,
    onSecondary: (() -> Unit)? = null, onTertiary: (() -> Unit)? = null, onHover: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit, content: @Composable () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    if (onHover != null) LaunchedEffect(hovered) { onHover(hovered) }
    Box(
        modifier
            .clip(RoundedCornerShape(radius))
            .background(if (selected) C.active else if (hovered) C.hover else Color.Transparent)
            .hoverable(src)
            .mouseClick(onSecondary, onTertiary, onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

// ---------------------------------------------------------------- taskbar

@Composable
fun TaskbarContent(desk: Desk) {
    // Omarchy's bar is clear by default: the themed wallpaper shows through. It can also be
    // glassy or opaque, cycled from the menu.
    val bg = when (desk.barBackground) {
        2 -> C.bar
        1 -> C.bar.copy(alpha = 0.65f)
        else -> Color.Transparent
    }
    Row(Modifier.fillMaxSize().background(bg).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        // Left: the menu and the workspaces. Running apps live in the dock, or here when the dock is off.
        BarSectionRow(desk, BarSection.LEFT, Modifier.weight(1f), Arrangement.spacedBy(6.dp, Alignment.Start))
        // Centre: the clock, like Omarchy's.
        BarSectionRow(desk, BarSection.CENTER, arrangement = Arrangement.Center)
        // Right: the tray - helper state and the quick settings.
        BarSectionRow(desk, BarSection.RIGHT, Modifier.weight(1f), Arrangement.spacedBy(10.dp, Alignment.End))
    }
}

/** Drag state shared by the widgets of one bar section. */
private class BarDrag {
    var widget by mutableStateOf<BarWidget?>(null)
    var from by mutableStateOf(-1)
    var to by mutableStateOf(-1)
    var dx by mutableStateOf(0f)
    val active get() = widget != null
}

/**
 * One section of the bar: its widgets in the saved order, each draggable within the section.
 * While dragging, an accent line marks the side the widget will land on; the order is saved on release.
 */
@Composable
private fun BarSectionRow(
    desk: Desk, section: BarSection,
    modifier: Modifier = Modifier,
    arrangement: Arrangement.Horizontal = Arrangement.Start,
) {
    val order = desk.barWidgets(section)
    val drag = remember { BarDrag() }
    val centers = remember { HashMap<BarWidget, Float>() }
    Row(modifier, horizontalArrangement = arrangement, verticalAlignment = Alignment.CenterVertically) {
        order.forEachIndexed { i, w ->
            key(w) {
                Box(
                    Modifier
                        .onGloballyPositioned { centers[w] = it.boundsInParent().center.x }
                        .zIndex(if (drag.widget == w) 1f else 0f)
                        .graphicsLayer {
                            translationX = if (drag.widget == w) drag.dx else 0f
                            alpha = if (drag.widget == w) 0.82f else 1f
                        }
                        .pointerInput(w, order) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                // Right- and middle-click stay the widget's own actions; only the primary button drags.
                                if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                                var dx = 0f
                                awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                                    change.consume()
                                    dx = over
                                } ?: return@awaitEachGesture
                                drag.from = i
                                drag.widget = w
                                drag.dx = dx
                                drag.to = i
                                horizontalDrag(down.id) { change ->
                                    dx += change.positionChange().x
                                    drag.dx = dx
                                    val x = (centers[w] ?: 0f) + dx
                                    drag.to = order.indices.count { j -> j != i && (centers[order[j]] ?: 0f) < x }
                                        .coerceIn(0, maxOf(0, order.lastIndex))
                                    change.consume()
                                }
                                val from = drag.from
                                val to = drag.to
                                drag.widget = null
                                drag.from = -1
                                drag.to = -1
                                drag.dx = 0f
                                if (to != from) desk.moveBarWidget(section, from, to)
                            }
                        },
                ) {
                    BarWidgetContent(desk, w)
                    if (drag.active && drag.to == i && drag.from != i) {
                        Box(
                            Modifier.align(if (drag.to < drag.from) Alignment.CenterStart else Alignment.CenterEnd)
                                .width(2.dp).height(22.dp).background(C.accent),
                        )
                    }
                }
            }
        }
    }
}

/** One bar widget. Hidden states (mirror badge, app strip) draw nothing, leaving the slot empty. */
@Composable
private fun BarWidgetContent(desk: Desk, w: BarWidget) {
    when (w) {
        BarWidget.MENU -> HoverBox(Modifier.size(26.dp, 24.dp), selected = desk.menuOpen, onClick = { desk.toggleMenu() }) { OmarchyGlyph() }
        BarWidget.WORKSPACES -> WorkspacePills(desk)
        BarWidget.APPS -> if (!desk.dockEnabled) {
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                desk.entries.forEach { e -> key(e.pkg) { AppButton(desk, e) } }
            }
        }
        BarWidget.CLOCK -> HoverBox(Modifier.height(24.dp), selected = desk.quickOpen, onClick = { desk.toggleQuick() }) {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (Notifs.list.isNotEmpty()) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(C.accent))
                    Spacer(Modifier.width(7.dp))
                }
                Clock()
            }
        }
        BarWidget.MIRROR -> if (desk.bridged) {
            // The monitor is mirroring the phone and the desk draws through the bridge (Android 17).
            Box(Modifier.background(C.field).padding(horizontal = 6.dp, vertical = 2.dp)) {
                Label("mirrored", 10.sp, C.dim, FontWeight.Medium, mono = true)
            }
        }
        BarWidget.HELPER -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (desk.recordingPath != null) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(C.danger))
            }
            if (desk.nightLight) {
                Glyph(Icon.Moon, C.accent, 11.dp)
            }
            if (!desk.helper) {
                Box(Modifier.background(C.accent.copy(alpha = 0.2f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                    Label("offline", 10.sp, C.accent, FontWeight.Medium, mono = true)
                }
            } else {
                Box(Modifier.size(5.dp).clip(CircleShape).background(C.ok))
            }
        }
        BarWidget.GEAR -> HoverBox(Modifier.size(24.dp), selected = desk.quickOpen, onClick = { desk.toggleQuick() }) { Glyph(Icon.Gear, C.text, 13.dp) }
    }
}

/** Omarchy Waybar-style workspace indicators: crisp monospace numbers with an accent underline on active. */
@Composable
private fun WorkspacePills(desk: Desk) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 1..desk.wsCount) {
            val active = i == desk.workspace
            val occupied = desk.workspaceHasWindows(i)
            Box(
                Modifier.size(22.dp, 24.dp)
                    .background(if (active) C.active else Color.Transparent)
                    .mouseClick { desk.switchWorkspace(i) },
                contentAlignment = Alignment.Center,
            ) {
                Label(
                    "$i", 11.sp,
                    if (active) C.accent else if (occupied) C.text else C.dim,
                    if (active) FontWeight.Bold else FontWeight.Normal,
                    mono = true,
                )
                if (active) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(C.accent))
                }
            }
        }
    }
}

@Composable
private fun AppButton(desk: Desk, e: BarEntry) {
    val app = Apps.get(desk.ctx, e.pkg) ?: return
    var x by remember { mutableStateOf(0) }
    var hovered by remember { mutableStateOf(false) }
    LaunchedEffect(hovered) {
        if (hovered) { delay(450); desk.showTip(x, app.label, if (e.running) e.pkg else null) } else desk.hideTip()
    }
    val indicator by animateDpAsState(if (e.focused) 14.dp else if (e.running) 5.dp else 0.dp, label = "indicator")
    HoverBox(
        Modifier.padding(horizontal = 1.dp).size(38.dp, 32.dp).onGloballyPositioned { x = it.positionInWindow().x.toInt() },
        selected = e.focused,
        onSecondary = { desk.showPopup(x, desk.menuFor(e)) },
        onTertiary = { desk.closeApp(e.pkg) },
        onHover = { h -> hovered = h },
        onClick = { desk.dismissPopup(); desk.hideTip(); desk.onBarClick(e.pkg) },
    ) {
        val lift by animateFloatAsState(if (hovered) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "lift")
        Image(app.icon, app.label, Modifier.size(24.dp).graphicsLayer { translationY = -2.dp.toPx() * lift; scaleX = 1f + 0.08f * lift; scaleY = 1f + 0.08f * lift })
        Box(Modifier.fillMaxSize().padding(bottom = 2.dp), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.size(indicator, 3.dp).clip(RoundedCornerShape(2.dp)).background(if (e.focused) C.accent else C.dim))
        }
    }
}

/** Minimal geometric Omarchy emblem (Arch-inspired delta + ring), replacing the old Windows 4-square logo. */
@Composable
private fun OmarchyGlyph() = Canvas(Modifier.size(16.dp)) {
    val w = size.width
    val h = size.height
    val st = Stroke(w * 0.13f, cap = StrokeCap.Square)
    val p = Path().apply {
        moveTo(w * 0.5f, h * 0.1f)
        lineTo(w * 0.88f, h * 0.86f)
        lineTo(w * 0.64f, h * 0.86f)
        lineTo(w * 0.5f, h * 0.58f)
        lineTo(w * 0.36f, h * 0.86f)
        lineTo(w * 0.12f, h * 0.86f)
        close()
    }
    drawPath(p, C.accent)
    drawCircle(C.bg, w * 0.11f, Offset(w * 0.5f, h * 0.44f))
    drawCircle(C.text, w * 0.05f, Offset(w * 0.5f, h * 0.44f), style = st)
}

@Composable
private fun Clock() {
    val ctx = LocalContext.current
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            val t = System.currentTimeMillis()
            value = t
            delay(60_000L - (t % 60_000L) + 50L)
        }
    }
    var battery by remember {
        mutableStateOf(
            ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1,
        )
    }
    DisposableEffect(ctx) {
        val rx = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                if (lvl != battery) battery = lvl
            }
        }
        ctx.registerReceiver(rx, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        onDispose { try { ctx.unregisterReceiver(rx) } catch (_: Exception) {} }
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dateFmt = remember { SimpleDateFormat("EEE d MMM", Locale.getDefault()) }
    val minute = now / 60_000L
    val time = remember(minute) { timeFmt.format(Date(now)) }
    val date = remember(minute) { dateFmt.format(Date(now)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(date, 11.sp, C.dim, mono = true)
        Spacer(Modifier.width(8.dp))
        Label(time, 11.sp, C.text, FontWeight.SemiBold, mono = true)
        if (battery >= 0) {
            Spacer(Modifier.width(10.dp))
            Label("$battery%", 10.sp, C.dim, mono = true)
        }
    }
}

// ---------------------------------------------------------------- dock

/** A few pixels along the bottom edge that bring the auto-hidden dock back. */
@Composable
fun DockEdge(desk: Desk) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    LaunchedEffect(hovered) { if (hovered) desk.revealDock(true) }
    Box(Modifier.fillMaxSize().hoverable(src).mouseClick { desk.revealDock(true) })
}

/** Drag-to-reorder state shared by the dock's pinned icons. */
private class DockDrag {
    var from by mutableStateOf(-1)
    var to by mutableStateOf(-1)
    var dx by mutableStateOf(0f)
    val active get() = from >= 0
}

/** Omarchy's separate dock: the apps button plus pinned and running apps, at the bottom of the monitor. */
@Composable
fun DockContent(desk: Desk) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    var entered by remember { mutableStateOf(false) }
    val drag = remember { DockDrag() }
    // Pinned apps come first in the entries, so their index is also their place in Prefs.pinned.
    val pins = desk.entries.count { it.pinned }
    LaunchedEffect(hovered, drag.active) {
        if (hovered || drag.active) {
            entered = true
            // Keep it up while the pointer rests here or a drag is in progress, even if no new motion events arrive.
            while (true) { desk.keepDock(); delay(1000) }
        } else if (entered) {
            desk.revealDock(false)
        }
    }
    fun drop(from: Int, to: Int) {
        if (from == to || from !in 0 until pins || to !in 0 until pins) return
        val order = desk.entries.filter { it.pinned }.map { it.pkg }.toMutableList()
        order.add(to, order.removeAt(from))
        desk.reorderPinned(order)
    }
    val shape = RoundedCornerShape(0.dp)
    Box(Modifier.hoverable(src)) {
        Appear(TransformOrigin(0.5f, 1f)) {
            Row(
                Modifier.clip(shape).background(C.bg.copy(alpha = 0.94f)).border(1.dp, C.stroke, shape)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                HoverBox(Modifier.size(40.dp), selected = desk.appsOpen, onClick = { desk.toggleApps() }) { OmarchyGlyph() }
                Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(22.dp).background(C.stroke))
                desk.entries.forEachIndexed { i, e ->
                    key(e.pkg) { DockButton(desk, e, i, pins, drag, onDrop = ::drop) }
                }
            }
        }
    }
}

@Composable
private fun DockButton(desk: Desk, e: BarEntry, index: Int, pins: Int, drag: DockDrag, onDrop: (Int, Int) -> Unit) {
    val app = Apps.get(desk.ctx, e.pkg) ?: return
    val view = LocalView.current
    var x by remember { mutableStateOf(0) }
    var hovered by remember { mutableStateOf(false) }
    val itemW = with(LocalDensity.current) { 48.dp.toPx() }
    val mine = drag.active && drag.from == index
    // Other pinned icons slide out of the way of the dragged one.
    val shift = when {
        !drag.active || mine -> 0f
        drag.from < drag.to && index in drag.from + 1..drag.to -> -itemW
        drag.to < drag.from && index in drag.to until drag.from -> itemW
        else -> 0f
    }
    LaunchedEffect(hovered, drag.active) {
        if (hovered && !drag.active) {
            delay(450)
            desk.showTip(x, app.label, if (e.running) e.pkg else null, fromBottom = true)
        } else {
            desk.hideTip()
        }
    }
    val indicator by animateDpAsState(if (e.focused) 16.dp else if (e.running) 6.dp else 0.dp, label = "dockIndicator")
    HoverBox(
        Modifier.size(46.dp, 44.dp)
            .onGloballyPositioned {
                val loc = IntArray(2)
                view.getLocationOnScreen(loc)
                x = loc[0] + it.positionInWindow().x.toInt()
            }
            .zIndex(if (mine) 1f else 0f)
            .graphicsLayer {
                translationX = if (mine) drag.dx else shift
                scaleX = if (mine) 1.1f else 1f
                scaleY = if (mine) 1.1f else 1f
            }
            .pointerInput(e.pkg, e.pinned, index, pins) {
                if (!e.pinned) return@pointerInput
                val step = 48.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // Right- and middle-click stay menu and close; only the primary button drags.
                    if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                    var dx = 0f
                    awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                        change.consume()
                        dx = over
                    } ?: return@awaitEachGesture
                    drag.from = index
                    drag.to = index
                    drag.dx = dx
                    desk.dismissPopup()
                    desk.hideTip()
                    horizontalDrag(down.id) { change ->
                        dx += change.positionChange().x
                        drag.dx = dx
                        drag.to = (index + (dx / step).roundToInt()).coerceIn(0, pins - 1)
                        change.consume()
                    }
                    val to = drag.to
                    drag.from = -1
                    drag.to = -1
                    drag.dx = 0f
                    if (to != index) onDrop(index, to)
                }
            },
        selected = e.focused,
        onSecondary = { desk.showPopup(x, desk.menuFor(e), fromBottom = true) },
        onTertiary = { desk.closeApp(e.pkg) },
        onHover = { h -> hovered = h },
        onClick = { desk.dismissPopup(); desk.hideTip(); desk.onBarClick(e.pkg) },
    ) {
        Box(Modifier.fillMaxSize()) {
            val lift by animateFloatAsState(if (hovered) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "dockLift")
            Image(
                app.icon, app.label,
                Modifier.align(Alignment.Center).size(30.dp)
                    .graphicsLayer { translationY = -3.dp.toPx() * lift; scaleX = 1f + 0.1f * lift; scaleY = 1f + 0.1f * lift },
            )
            Box(Modifier.align(Alignment.BottomCenter).size(indicator, 2.dp).background(if (e.focused) C.accent else C.dim))
            if (drag.active && drag.to == index && drag.from != index) {
                // Where the dragged icon will land.
                Box(
                    Modifier.align(if (drag.to < drag.from) Alignment.CenterStart else Alignment.CenterEnd)
                        .width(2.dp).height(28.dp).background(C.accent),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Omarchy menu & Walker app launcher

/** One row of the Omarchy menu: a section header, a submenu category, or an action. */
class MenuRow(
    val label: String,
    val hint: String = "",
    val header: Boolean = false,
    val submenu: Boolean = false,
    val action: (() -> Unit)? = null,
)

/**
 * Omarchy's menu (omarchy-menu / Walker style): compact, hierarchical, sharp-bordered with the
 * theme's accent, searchable across every action, and driven by keys or the mouse.
 */
@Composable
fun MenuContent(desk: Desk) {
    val visible = desk.menuRows()
    val category = desk.menuCategory
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: Exception) {} }
    Column(
        Modifier.fillMaxWidth().heightIn(max = 460.dp)
            .background(C.bg.copy(alpha = 0.96f))
            .border(2.dp, C.accent)
            .padding(vertical = 8.dp),
    ) {
        if (category != null && desk.menuQuery.isEmpty()) {
            Row(
                Modifier.fillMaxWidth()
                    .mouseClick { desk.menuBack() }
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label("← $category", 11.sp, C.accent, FontWeight.SemiBold, mono = true)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                .background(C.surface)
                .border(1.dp, C.stroke)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(">", 13.sp, C.accent, FontWeight.Bold, mono = true)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (desk.menuQuery.isEmpty()) {
                    Label(if (category == null) "Omarchy menu…" else "Filter $category…", 13.sp, C.dim, mono = true)
                }
                BasicTextField(
                    desk.menuQuery, { desk.updateMenuQuery(it) }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                    textStyle = TextStyle(color = C.text, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(C.accent),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (visible.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                    Label("No matching actions", 12.sp, C.dim, mono = true)
                }
            }
            visible.forEachIndexed { i, row ->
                if (row.header) {
                    Label(row.label.uppercase(), 10.sp, C.dim, FontWeight.SemiBold, Modifier.padding(start = 14.dp, top = 8.dp, bottom = 4.dp), mono = true)
                } else {
                    val selected = i == desk.menuIndex
                    val src = remember { MutableInteractionSource() }
                    val hovered by src.collectIsHoveredAsState()
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (selected) C.active else if (hovered) C.hover else Color.Transparent)
                            .hoverable(src)
                            .mouseClick {
                                if (row.submenu) {
                                    row.action?.invoke()
                                } else {
                                    desk.hideMenu()
                                    row.action?.invoke()
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(3.dp).height(34.dp).background(if (selected) C.accent else Color.Transparent))
                        Row(
                            Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Label(
                                row.label, 13.sp,
                                if (selected) C.accent else C.text,
                                if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f), mono = true,
                            )
                            if (row.submenu) {
                                Label("›", 14.sp, if (selected) C.accent else C.dim, mono = true)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Walker-style Omarchy app launcher (Super+Space): sharp-bordered, centered, single-column
 * searchable app list with instant keyboard navigation (Up/Down/Enter/Esc) and live search results.
 */
@Composable
fun AppLauncherContent(desk: Desk) {
    val apps = desk.filteredApps()
    val extras = desk.launcherExtras()
    val running = remember(desk.entries) { desk.entries.filter { it.running }.map { it.pkg }.toSet() }
    val listState = rememberLazyListState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: Exception) {} }
    LaunchedEffect(desk.appsIndex, apps.size, extras.size) {
        val total = apps.size + extras.size
        if (total > 0) listState.animateScrollToItem(desk.appsIndex.coerceIn(0, total - 1))
    }
    Column(
        Modifier.fillMaxSize()
            .background(C.bg.copy(alpha = 0.96f))
            .border(2.dp, C.accent)
            .padding(vertical = 8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                .background(C.surface)
                .border(1.dp, C.stroke)
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(">", 14.sp, C.accent, FontWeight.Bold, mono = true)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (desk.appsQuery.isEmpty()) Label("Search apps…", 13.sp, C.dim, mono = true)
                BasicTextField(
                    desk.appsQuery, { desk.updateAppsQuery(it) }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                    textStyle = TextStyle(color = C.text, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(C.accent),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        if (apps.isEmpty() && extras.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Label(if (Apps.all.isEmpty()) "Loading apps…" else "No matches for \"${desk.appsQuery}\"", 12.sp, C.dim, mono = true)
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
                itemsIndexed(apps, key = { _, a -> a.pkg }) { i, app ->
                    val selected = i == desk.appsIndex
                    val src = remember { MutableInteractionSource() }
                    val hovered by src.collectIsHoveredAsState()
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (selected) C.active else if (hovered) C.hover else Color.Transparent)
                            .hoverable(src)
                            .mouseClick(onSecondary = { desk.togglePin(app.pkg) }, onClick = { desk.launch(app.pkg) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(3.dp).height(40.dp).background(if (selected) C.accent else Color.Transparent))
                        Row(
                            Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Image(app.icon, null, Modifier.size(24.dp))
                            Spacer(Modifier.width(12.dp))
                            Label(
                                app.label, 13.sp,
                                if (selected) C.accent else C.text,
                                if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f), mono = true,
                            )
                            if (app.pkg in running) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(C.accent))
                            }
                        }
                    }
                }
                itemsIndexed(extras) { ei, r ->
                    val idx = apps.size + ei
                    val selected = idx == desk.appsIndex
                    val src = remember { MutableInteractionSource() }
                    val hovered by src.collectIsHoveredAsState()
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (selected) C.active else if (hovered) C.hover else Color.Transparent)
                            .hoverable(src)
                            .mouseClick { desk.hideMenu(); r.action(desk) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(3.dp).height(40.dp).background(if (selected) C.accent else Color.Transparent))
                        Row(
                            Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Glyph(r.icon, if (selected) C.accent else C.dim, 16.dp)
                            Spacer(Modifier.width(12.dp))
                            Label(
                                r.title, 13.sp,
                                if (selected) C.accent else C.text,
                                if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f), mono = true,
                            )
                            Label(r.hint, 11.sp, C.dim, mono = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Pill(text: String, accent: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val bg = if (accent) C.accent else if (hovered) C.active else C.field
    Box(
        Modifier.background(bg).border(1.dp, if (accent) C.accent else C.stroke).hoverable(src).mouseClick(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) { Label(text, 12.sp, if (accent) C.onAccent else C.text, FontWeight.Medium, mono = true) }
}

// ---------------------------------------------------------------- quake console

private fun quakeColor(kind: QuakeKind) = when (kind) {
    QuakeKind.Input -> C.accent
    QuakeKind.Error -> C.danger
    QuakeKind.Output -> C.text
}

/** The Quake console: a shell over the desktop, scrollable output above one command line. */
@Composable
fun QuakeConsoleContent(desk: Desk) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: Exception) {} }
    // The field keeps its own selection; Desk holds only the text, so history and submit can replace it.
    var field by remember { mutableStateOf(TextFieldValue(desk.quakeInput)) }
    LaunchedEffect(desk.quakeInput) {
        if (field.text != desk.quakeInput) field = TextFieldValue(desk.quakeInput, TextRange(desk.quakeInput.length))
    }
    val scroll = rememberScrollState()
    // Follow the tail: the first frame lays the new line out, the second sees the new scroll range.
    LaunchedEffect(desk.quakeLines, desk.quakeRunning) {
        withFrameNanos {}
        withFrameNanos {}
        scroll.scrollTo(scroll.maxValue)
    }
    Column(
        Modifier.fillMaxSize().background(C.bg.copy(alpha = 0.95f)).border(1.dp, C.stroke)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Label("Console", 11.sp, C.dim, FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Label(
                if (desk.quakeRunning) "running…" else "Esc to close",
                11.sp, if (desk.quakeRunning) C.accent else C.dim,
            )
        }
        Spacer(Modifier.height(6.dp))
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
            for (line in desk.quakeLines) {
                BasicText(
                    line.text.ifEmpty { " " },
                    Modifier.fillMaxWidth().padding(vertical = 1.dp),
                    TextStyle(color = quakeColor(line.kind), fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().background(C.surface).border(1.dp, C.stroke)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText("$", style = TextStyle(color = C.accent, fontSize = 13.sp, fontFamily = FontFamily.Monospace))
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                field, { v -> field = v; desk.updateQuakeInput(v.text) }, Modifier.weight(1f).focusRequester(focus),
                singleLine = true,
                textStyle = TextStyle(color = C.text, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                cursorBrush = SolidColor(C.accent),
            )
        }
    }
}

// ---------------------------------------------------------------- context menu

@Composable
fun PopupContent(items: List<MenuItem>, dismiss: () -> Unit) {
    Appear(TransformOrigin(0f, 1f)) {
    Column(Modifier.width(240.dp).background(C.bg.copy(alpha = 0.96f)).border(2.dp, C.accent).padding(4.dp)) {
        items.forEach { item ->
            val src = remember { MutableInteractionSource() }
            val hovered by src.collectIsHoveredAsState()
            Box(
                Modifier.fillMaxWidth().background(if (hovered) C.active else Color.Transparent)
                    .hoverable(src).mouseClick { dismiss(); item.action() }.padding(horizontal = 12.dp, vertical = 8.dp),
            ) { Label(item.label, 12.sp, if (item.danger) C.danger else C.text, mono = true) }
        }
    }
    }
}

// ---------------------------------------------------------------- desktop

/**
 * Clean wallpaper right-click surface (active only while the workspace has no open windows).
 */
@Composable
fun DesktopContent(desk: Desk) {
    Box(Modifier.fillMaxSize().desktopMenu(desk))
}

/** Right-click or long-press anywhere in this element, with the press position in the desk's coordinates. */
private fun Modifier.desktopMenu(desk: Desk): Modifier = pointerInput(desk) {
    awaitEachGesture {
        val at = awaitFirstDown(requireUnconsumed = false).position
        val secondary = currentEvent.buttons.isSecondaryPressed
        val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() }
        if (secondary || up == null) desk.showDesktopMenu(at.x.toInt(), at.y.toInt() + desk.deskArea.top)
    }
}

// ---------------------------------------------------------------- Alt+Tab switcher

@Composable
fun SwitcherContent(desk: Desk) {
    Appear(TransformOrigin(0.5f, 0.5f)) {
        Row(
            Modifier.background(C.bg.copy(alpha = 0.96f)).border(2.dp, C.accent).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            desk.switcher.take(8).forEachIndexed { i, t ->
                val app = Apps.get(desk.ctx, t.pkg)
                val sel = i == desk.switcherIndex
                val ring by animateColorAsState(if (sel) C.accent else C.stroke, tween(110), label = "ring")
                Column(
                    Modifier.width(236.dp).background(if (sel) C.active else C.surface).border(if (sel) 2.dp else 1.dp, ring).padding(8.dp),
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(132.dp).background(C.preview),
                        contentAlignment = Alignment.Center,
                    ) {
                        val p = desk.previews[t.id]
                        if (p != null) Image(p, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                        else if (app != null) Image(app.icon, null, Modifier.size(48.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (app != null) Image(app.icon, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Label(app?.label ?: t.pkg, 12.sp, if (sel) C.accent else C.dim, if (sel) FontWeight.SemiBold else FontWeight.Normal, mono = true)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- full screen

/** Invisible strip along the top edge while a window is full screen. */
@Composable
fun FullscreenEdge(desk: Desk) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    LaunchedEffect(hovered) { if (hovered) desk.offerFullscreenExit() }
    Box(Modifier.fillMaxSize().hoverable(src).mouseClick { desk.offerFullscreenExit() })
}

@Composable
fun FullscreenPill(desk: Desk) {
    Appear(TransformOrigin(0.5f, 0f)) { Pill("Exit full screen", accent = true) { desk.exitFullscreen() } }
}

// ---------------------------------------------------------------- region screenshot

/**
 * Full-screen picker over a frozen capture of the monitor: drag out a rectangle, release to save it,
 * right-click or Esc (in DeskService) to cancel. The selection is drawn in overlay pixels and only
 * the size label is already in capture pixels.
 */
@Composable
fun RegionShotContent(desk: Desk) {
    val bmp = desk.regionImage ?: return
    val image = remember(bmp) { bmp.asImageBitmap() }
    var start by remember { mutableStateOf<Offset?>(null) }
    var end by remember { mutableStateOf<Offset?>(null) }
    var view by remember { mutableStateOf(IntSize.Zero) }
    val a = start
    val b = end
    val sel = if (a != null && b != null && view.width > 0 && view.height > 0) {
        Rect(
            minOf(a.x, b.x).coerceIn(0f, view.width.toFloat()),
            minOf(a.y, b.y).coerceIn(0f, view.height.toFloat()),
            maxOf(a.x, b.x).coerceIn(0f, view.width.toFloat()),
            maxOf(a.y, b.y).coerceIn(0f, view.height.toFloat()),
        )
    } else null
    Box(
        Modifier.fillMaxSize().onSizeChanged { view = it }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (currentEvent.buttons.isSecondaryPressed) {
                    desk.closeRegion()
                    return@awaitEachGesture
                }
                start = down.position
                end = down.position
                drag(down.id) { change ->
                    end = change.position
                    change.consume()
                }
                val from = start
                val to = end
                if (from != null && to != null) desk.finishRegion(from, to, view.width, view.height)
            }
        },
    ) {
        Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Canvas(Modifier.fillMaxSize()) {
            val dim = Color.Black.copy(alpha = 0.45f)
            if (sel == null) {
                drawRect(dim)
            } else {
                drawRect(dim, Offset.Zero, Size(size.width, sel.top))
                drawRect(dim, Offset(0f, sel.bottom), Size(size.width, size.height - sel.bottom))
                drawRect(dim, Offset(0f, sel.top), Size(sel.left, sel.height))
                drawRect(dim, Offset(sel.right, sel.top), Size(size.width - sel.right, sel.height))
                drawRect(C.accent, sel.topLeft, sel.size, style = Stroke(2.dp.toPx()))
            }
        }
        if (sel != null) {
            val w = (sel.width / view.width * bmp.width).roundToInt()
            val h = (sel.height / view.height * bmp.height).roundToInt()
            Label(
                "$w × $h", 12.sp, Color.White,
                modifier = Modifier
                    .offset {
                        IntOffset(
                            sel.left.roundToInt().coerceIn(0, (view.width - 110.dp.toPx()).toInt().coerceAtLeast(0)),
                            (sel.top - 24.dp.toPx()).roundToInt().coerceAtLeast(0),
                        )
                    }
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

// ---------------------------------------------------------------- colour picker

/**
 * Full-screen picker over a frozen capture: the pixel under the pointer is magnified and labelled with
 * its hex colour, a primary click copies it, right-click or Esc (in DeskService) cancels.
 */
@Composable
fun ColourPickerContent(desk: Desk) {
    val bmp = desk.pickerImage ?: return
    val image = remember(bmp) { bmp.asImageBitmap() }
    var at by remember { mutableStateOf<Offset?>(null) }
    var view by remember { mutableStateOf(IntSize.Zero) }
    val p = at
    val px = if (p != null && view.width > 0) (p.x / view.width * bmp.width).toInt().coerceIn(0, bmp.width - 1) else -1
    val py = if (p != null && view.height > 0) (p.y / view.height * bmp.height).toInt().coerceIn(0, bmp.height - 1) else -1
    val pixel = if (px >= 0 && py >= 0) try { bmp.getPixel(px, py) } catch (_: Exception) { null } else null
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { view = it }
            .pointerInput(bmp) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull() ?: continue
                        at = c.position
                        if (e.type != PointerEventType.Press) continue
                        when {
                            e.buttons.isSecondaryPressed -> { desk.closePicker(); return@awaitPointerEventScope }
                            e.buttons.isPrimaryPressed -> {
                                c.consume()
                                desk.pickColour(
                                    (c.position.x / size.width * bmp.width).roundToInt(),
                                    (c.position.y / size.height * bmp.height).roundToInt(),
                                )
                                return@awaitPointerEventScope
                            }
                        }
                    }
                }
            },
    ) {
        Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        if (p != null) {
            Canvas(Modifier.fillMaxSize()) {
                val x = p.x.coerceIn(0f, size.width)
                val y = p.y.coerceIn(0f, size.height)
                drawLine(C.accent, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                drawLine(C.accent, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }
        }
        if (p != null && pixel != null) {
            val magnifier = 144.dp
            val pad = 8.dp
            val gap = 18.dp
            val height = magnifier + 24.dp + pad * 2
            Column(
                Modifier
                    .offset {
                        val x = if (p.x + gap.toPx() + magnifier.toPx() <= view.width) p.x + gap.toPx()
                            else (p.x - gap.toPx() - magnifier.toPx()).coerceAtLeast(0f)
                        val y = if (p.y + gap.toPx() + height.toPx() <= view.height) p.y + gap.toPx()
                            else (p.y - gap.toPx() - height.toPx()).coerceAtLeast(0f)
                        IntOffset(x.roundToInt(), y.roundToInt())
                    }
                    .clip(RoundedCornerShape(8.dp))
                    .background(C.surface)
                    .border(1.dp, C.stroke, RoundedCornerShape(8.dp))
                    .padding(pad),
            ) {
                Canvas(Modifier.size(magnifier)) {
                    // 16 capture pixels across, nearest-neighbour so each one stays a crisp square.
                    val span = 16
                    val sx = (px - span / 2).coerceIn(0, (bmp.width - span).coerceAtLeast(0))
                    val sy = (py - span / 2).coerceIn(0, (bmp.height - span).coerceAtLeast(0))
                    val sw = minOf(span, bmp.width - sx)
                    val sh = minOf(span, bmp.height - sy)
                    drawImage(
                        image,
                        srcOffset = IntOffset(sx, sy),
                        srcSize = IntSize(sw, sh),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                        filterQuality = FilterQuality.None,
                    )
                    val cell = size.width / sw
                    drawRect(C.accent, Offset((px - sx) * cell, (py - sy) * cell), Size(cell, cell), style = Stroke(1.dp.toPx()))
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).background(Color(pixel)))
                    Spacer(Modifier.width(6.dp))
                    Label(colourHex(pixel), 12.sp, C.text, FontWeight.Medium)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- toast and tooltip

@Composable
fun ToastContent(text: String) {
    Box(Modifier.background(C.bg.copy(alpha = 0.96f)).border(2.dp, C.accent).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Label(text, 12.sp, C.text, FontWeight.Medium, mono = true)
    }
}

/**
 * One OSD line: the state change in words plus a single indicator - a badge (workspace number), an
 * icon, a level bar, or an accent dot for changes that have no picture of their own. [action] adds a
 * button (and makes the OSD's window take clicks) for hints that can be settled on the spot.
 */
data class Osd(
    val text: String,
    val icon: Icon? = null,
    val badge: String? = null,
    val level: Float? = null,
    val tint: Color = C.accent,
    val action: String? = null,
)

@Composable
fun OsdContent(osd: Osd?, onAction: () -> Unit = {}) {
    if (osd == null) return
    Row(
        Modifier.background(C.bg.copy(alpha = 0.96f)).border(2.dp, C.accent).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val badge = osd.badge
        val icon = osd.icon
        val level = osd.level
        when {
            badge != null -> Box(
                Modifier.size(24.dp).background(osd.tint),
                contentAlignment = Alignment.Center,
            ) { Label(badge, 13.sp, C.onAccent, FontWeight.Bold, mono = true) }
            icon != null -> Glyph(icon, osd.tint, 18.dp)
            level != null -> LevelBar(level)
            else -> Box(Modifier.size(8.dp).background(osd.tint))
        }
        Spacer(Modifier.width(10.dp))
        Label(osd.text, 12.sp, C.text, FontWeight.Medium, mono = true)
        osd.action?.let {
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.background(C.accent).mouseClick { onAction() }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) { Label(it, 11.sp, C.onAccent, FontWeight.Bold, mono = true) }
        }
    }
}

/** A small bar for values that move in steps: interface size now, media volume if the desk ever gets it. */
@Composable
private fun LevelBar(level: Float) {
    Box(Modifier.width(40.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(C.stroke)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(level.coerceIn(0f, 1f)).background(C.accent))
    }
}

@Composable
fun TipContent(text: String, preview: androidx.compose.ui.graphics.ImageBitmap? = null) {
    Appear {
        Column(Modifier.background(C.tip).border(1.dp, C.accent).padding(if (preview != null) 6.dp else 0.dp)) {
            if (preview != null) {
                Image(
                    preview, null, Modifier.size(240.dp, 140.dp).background(Color.Black),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                )
                Spacer(Modifier.height(6.dp))
                Label(text, 11.sp, C.text, FontWeight.Medium, Modifier.padding(horizontal = 4.dp, vertical = 2.dp), mono = true)
            } else {
                Label(text, 11.sp, C.text, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), mono = true)
            }
        }
    }
}

// ---------------------------------------------------------------- notifications (Mako style)

@Composable
fun NotifToastContent(desk: Desk) {
    val n = desk.toastNotif ?: return
    key(n.key, n.time) {
        Appear(TransformOrigin(1f, 0f)) {
            Box(Modifier.fillMaxWidth().background(C.bg.copy(alpha = 0.96f)).border(2.dp, C.accent)) {
                NotifRow(desk, n, Modifier.padding(4.dp), big = true)
            }
        }
    }
}

@Composable
private fun NotifRow(desk: Desk, n: Notif, modifier: Modifier = Modifier, big: Boolean = false) {
    val app = Apps.get(desk.ctx, n.pkg)
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (hovered) C.hover else Color.Transparent)
            .hoverable(src).mouseClick(onSecondary = { Notifs.dismiss(n); desk.dismissNotifToast() }) { desk.openNotification(n) }
            .padding(horizontal = 12.dp, vertical = if (big) 12.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (app != null) Image(app.icon, null, Modifier.size(if (big) 34.dp else 26.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(n.title.ifEmpty { app?.label ?: n.pkg }, 13.sp, C.text, FontWeight.Medium, Modifier.weight(1f))
                if (big) Label(app?.label ?: "", 11.sp, C.dim)
            }
            if (n.text.isNotEmpty()) Label(n.text, 12.sp, C.dim, maxLines = if (big) 3 else 1)
        }
    }
}

// ---------------------------------------------------------------- call banner

/** Incoming-call banner at the top of the monitor, with the notification's own answer/decline buttons. */
@Composable
fun CallBannerContent(desk: Desk) {
    val n = desk.callNotif ?: return
    val app = Apps.get(desk.ctx, n.pkg)
    val shape = RoundedCornerShape(0.dp)
    key(n.key) {
        Appear(TransformOrigin(0.5f, 0f)) {
            Row(
                Modifier.width(440.dp).clip(shape).background(C.bg.copy(alpha = 0.96f)).border(2.dp, C.accent, shape)
                    .then(if (n.actions.isEmpty()) Modifier.mouseClick { desk.openCall(n) } else Modifier)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (app != null) Image(app.icon, null, Modifier.size(36.dp)) else Glyph(Icon.Phone, C.accent, 22.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Label(n.title.ifEmpty { app?.label ?: n.pkg }, 14.sp, C.text, FontWeight.Medium)
                    if (n.text.isNotEmpty()) Label(n.text, 12.sp, C.dim, maxLines = 2)
                }
                if (n.actions.isNotEmpty()) {
                    Spacer(Modifier.width(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        n.actions.forEach { a -> CallAction(a) { desk.callAction(a) } }
                    }
                }
            }
        }
    }
}

/** One of the call notification's actions: answer reads as the accent, decline and hang up as danger. */
@Composable
private fun CallAction(action: Notif.Action, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val t = action.title.lowercase()
    val fg = when {
        t.contains("answer") || t.contains("accept") -> C.accent
        t.contains("decline") || t.contains("reject") || t.contains("end") || t.contains("hang") -> C.danger
        else -> C.text
    }
    Box(
        Modifier.clip(RoundedCornerShape(10.dp)).background(if (hovered) C.active else C.field)
            .hoverable(src).mouseClick(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    ) { Label(action.title, 12.sp, fg, FontWeight.Medium) }
}

// ---------------------------------------------------------------- quick settings

/** The night-light tint: warm amber at 12%, enough to take the blue out without washing the desktop out. */
private val NightTint = Color(0xFFFFB300).copy(alpha = 0.12f)

/**
 * The monitor's night light. It is drawn by a non-touchable full-screen overlay on the desk's own
 * display, so it shades the monitor and nothing else.
 */
@Composable
fun NightLightTint() {
    Box(Modifier.fillMaxSize().background(NightTint))
}

@Composable
fun QuickPanelContent(desk: Desk) {
    val ctx = LocalContext.current
    val audio = remember { ctx.getSystemService(AudioManager::class.java) }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volume by remember { mutableStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()) }
    var wifi by remember { mutableStateOf<Boolean?>(null) }
    var bt by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        desk.refreshRecording()
        ShellClient.request("sh", "settings get global wifi_on; settings get global bluetooth_on") { r ->
            val lines = r?.lines().orEmpty()
            wifi = lines.getOrNull(0)?.trim()?.let { it != "0" && it != "null" }
            bt = lines.getOrNull(1)?.trim()?.let { it != "0" && it != "null" }
        }
    }
    fun media(code: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            val t = System.currentTimeMillis()
            value = t
            delay(60_000L - (t % 60_000L) + 50L)
        }
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dateFmt = remember { SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()) }
    val minute = now / 60_000L
    val time = remember(minute) { timeFmt.format(Date(now)) }
    val date = remember(minute) { dateFmt.format(Date(now)) }
    val battery = remember {
        ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    }
    val shape = RoundedCornerShape(0.dp)
    Appear(TransformOrigin(1f, 1f)) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(C.bg.copy(alpha = 0.96f)).border(2.dp, C.accent, shape).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Label(time, 34.sp, C.text, FontWeight.Light)
                    Label(date, 13.sp, C.dim)
                }
                if (battery >= 0) BatteryBadge(battery)
            }

            if (desk.helper) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile(Modifier.weight(1f), Icon.Wifi, "Wi-Fi", wifi == true) {
                        val on = wifi != true
                        wifi = on
                        ShellClient.request("sh", "svc wifi ${if (on) "enable" else "disable"}")
                    }
                    Tile(Modifier.weight(1f), Icon.Bluetooth, "Bluetooth", bt == true) {
                        val on = bt != true
                        bt = on
                        ShellClient.request("sh", "svc bluetooth ${if (on) "enable" else "disable"}")
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile(Modifier.weight(1f), Icon.Phone, "Phone screen", !desk.panelOff) { desk.setPanel(desk.panelOff) }
                    Tile(Modifier.weight(1f), Icon.Camera, "Screenshot", false) { desk.screenshot() }
                }
            }
            // Outside the helper block: pressing it while the helper is offline says so instead of doing nothing.
            Tile(Modifier.fillMaxWidth(), Icon.Record, if (desk.recordingPath != null) "Stop recording" else "Record the monitor", false, dot = desk.recordingPath != null) { desk.toggleRecording() }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile(Modifier.weight(1f), Icon.Moon, "Night light", desk.nightLight) { desk.toggleNightLight() }
            }

            Row(
                Modifier.fillMaxWidth().background(C.surface).border(1.dp, C.stroke).padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(Icon.Volume, C.text, 18.dp)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    Slider(volume) { v ->
                        volume = v
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max + 0.5f).toInt(), 0)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Label("${(volume * 100).toInt()}", 12.sp, C.dim, modifier = Modifier.width(24.dp), align = TextAlign.End)
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MediaButton(Modifier.weight(1f), Icon.Prev) { media(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
                MediaButton(Modifier.weight(1f), Icon.Play) { media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
                MediaButton(Modifier.weight(1f), Icon.Next) { media(KeyEvent.KEYCODE_MEDIA_NEXT) }
            }

            val notifs = Notifs.list
            if (notifs.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().background(C.surface).border(1.dp, C.stroke).padding(6.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Label("Notifications", 12.sp, C.dim, FontWeight.Medium, Modifier.weight(1f))
                        HoverBox(Modifier.height(26.dp), radius = 8.dp, onClick = { Notifs.clear() }) {
                            Label("Clear all", 12.sp, C.dim, modifier = Modifier.padding(horizontal = 8.dp))
                        }
                    }
                    notifs.take(4).forEach { n -> key(n.key) { NotifRow(desk, n) } }
                    if (notifs.size > 4) Label("+${notifs.size - 4} more on the phone", 11.sp, C.dim, modifier = Modifier.padding(start = 12.dp, bottom = 6.dp, top = 2.dp))
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                HoverBox(Modifier.height(36.dp), onClick = { desk.hideQuick(); desk.launch(desk.ctx.packageName) }) {
                    Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Glyph(Icon.Gear, C.dim, 16.dp)
                        Spacer(Modifier.width(8.dp))
                        Label("HyperDesk settings", 13.sp, C.text)
                    }
                }
                Spacer(Modifier.weight(1f))
                if (!desk.helper) Label("Helper offline", 12.sp, C.accent)
            }
        }
    }
}

@Composable
private fun BatteryBadge(level: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(26.dp, 13.dp)) {
            val st = 1.4.dp.toPx()
            drawRoundRect(C.dim, Offset(0f, 0f), Size(size.width - 3.dp.toPx(), size.height), CornerRadius(3.5.dp.toPx()), style = Stroke(st))
            drawRoundRect(C.dim, Offset(size.width - 2.dp.toPx(), size.height * 0.3f), Size(2.dp.toPx(), size.height * 0.4f), CornerRadius(1.dp.toPx()))
            val inner = (size.width - 3.dp.toPx() - st * 3) * level / 100f
            drawRoundRect(if (level <= 15) C.danger else C.text, Offset(st * 1.5f, st * 1.5f), Size(inner, size.height - st * 3), CornerRadius(2.dp.toPx()))
        }
        Spacer(Modifier.width(8.dp))
        Label("$level%", 13.sp, C.dim)
    }
}

/** A quick-settings tile: icon and label, filled with the accent colour when on, with a red dot while [dot]. */
@Composable
private fun Tile(modifier: Modifier, icon: Icon, text: String, on: Boolean, dot: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val bg by animateColorAsState(if (on) C.accent else if (hovered) C.active else C.field, tween(160), label = "tile")
    val fg by animateColorAsState(if (on) C.onAccent else C.text, tween(160), label = "tileFg")
    val press by animateFloatAsState(if (hovered) 1f else 0f, tween(120), label = "tilePress")
    Row(
        modifier.graphicsLayer { scaleX = 1f + 0.015f * press; scaleY = 1f + 0.015f * press }
            .background(bg).border(1.dp, if (on) C.accent else C.stroke).hoverable(src).mouseClick(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon, fg, 18.dp)
        Spacer(Modifier.width(10.dp))
        Label(text, 13.sp, fg, FontWeight.Medium)
        if (dot) {
            Spacer(Modifier.width(8.dp))
            Box(Modifier.align(Alignment.CenterVertically).size(8.dp).background(C.danger, CircleShape))
        }
    }
}

@Composable
private fun Slider(value: Float, onChange: (Float) -> Unit) {
    var width by remember { mutableStateOf(1) }
    fun at(x: Float) = onChange((x / width).coerceIn(0f, 1f))
    val shown by animateFloatAsState(value.coerceIn(0f, 1f), tween(90), label = "slider")
    Box(
        Modifier.fillMaxWidth().height(24.dp).onSizeChanged { width = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) { detectTapGestures { at(it.x) } }
            .pointerInput(Unit) { detectDragGestures { change, _ -> at(change.position.x) } },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(C.active))
        Box(Modifier.fillMaxWidth(shown).height(6.dp).clip(RoundedCornerShape(3.dp)).background(C.accent))
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color.White, 7.dp.toPx(), Offset((size.width * shown).coerceIn(7.dp.toPx(), size.width - 7.dp.toPx()), size.height / 2))
        }
    }
}

@Composable
private fun MediaButton(modifier: Modifier, icon: Icon, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val bg by animateColorAsState(if (hovered) C.active else C.field, tween(140), label = "media")
    Box(
        modifier.background(bg).border(1.dp, C.stroke).hoverable(src).mouseClick(onClick = onClick).padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, C.text, 16.dp) }
}

// ---------------------------------------------------------------- clipboard history

private fun clipPreview(text: String) =
    text.replace('\n', ' ').replace('\t', ' ').trim().ifEmpty { "(blank)" }

/**
 * Clipboard history. Android only shows the clipboard to the focused app, so this focusable panel
 * reads it when it opens and while it stays open; entries older than that are not seen.
 * Click or Enter pastes, right-click or the × removes one entry, Clear all empties the list.
 */
@Composable
fun ClipboardPanelContent(desk: Desk) {
    val entries = desk.clipHistory
    val list = rememberLazyListState()
    LaunchedEffect(desk.clipIndex, entries.size) {
        if (entries.isNotEmpty()) list.animateScrollToItem(desk.clipIndex.coerceIn(0, entries.lastIndex))
    }
    val shape = RoundedCornerShape(0.dp)
    Column(Modifier.fillMaxSize().clip(shape).background(C.bg.copy(alpha = 0.96f)).border(2.dp, C.accent, shape).padding(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Label("Clipboard history", 15.sp, C.text, FontWeight.SemiBold, Modifier.weight(1f))
            if (entries.isNotEmpty()) {
                HoverBox(Modifier.height(28.dp), radius = 8.dp, onClick = { desk.clipClear() }) {
                    Label("Clear all", 12.sp, C.dim, modifier = Modifier.padding(horizontal = 8.dp))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (entries.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Label("Nothing captured yet", 13.sp, C.text)
                    Spacer(Modifier.height(4.dp))
                    Label("Copy something, then open this panel again.", 11.sp, C.dim, align = TextAlign.Center)
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(entries) { i, text ->
                    Row(
                        Modifier.fillMaxWidth().padding(2.dp)
                            .background(if (i == desk.clipIndex) C.active else Color.Transparent),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            Modifier.weight(1f)
                                .mouseClick(onSecondary = { desk.clipDelete(i) }, onClick = { desk.clipPaste(i) })
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Label(clipPreview(text), 12.sp, C.text, maxLines = 2)
                                Label(if (text.length == 1) "1 character" else "${text.length} characters", 10.sp, C.dim)
                            }
                        }
                        HoverBox(Modifier.size(26.dp), radius = 8.dp, onClick = { desk.clipDelete(i) }) {
                            Label("×", 14.sp, C.dim)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Label(
            "Android hides the clipboard from background apps: entries are read while this panel is open - " +
                "through the helper when it is connected, else from the clipboard Android shares with the " +
                "focused app. Text only, kept in memory.",
            10.sp, C.dim, maxLines = 3,
        )
        Spacer(Modifier.height(4.dp))
        Label("Click or Enter pastes · right-click or × removes · Esc closes", 10.sp, C.dim)
    }
}

/** The theme chooser as a desktop overlay, opened by Super+Ctrl+T or the menu. */
@Composable
fun ThemePickerContent(desk: Desk) {
    Column(Modifier.fillMaxSize().background(C.bg.copy(alpha = 0.96f)).border(2.dp, C.accent).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("Theme", 15.sp, C.accent, FontWeight.SemiBold, Modifier.weight(1f), mono = true)
            Label("${Themes.all.size} Omarchy themes + Dynamic", 11.sp, C.dim, mono = true)
        }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            ThemePicker(C.theme.id) { id ->
                desk.applyTheme(id)
                desk.hideThemePicker()
            }
        }
    }
}

// ---------------------------------------------------------------- keymap help

/** The Super+K overlay: every desktop shortcut with the user's rebinds, straight from the keymap. */
@Composable
fun HelpContent(onClose: () -> Unit = {}) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val groups = Keymap.grouped().filter { g ->
        q.isEmpty() || g.title.contains(q, ignoreCase = true) ||
            Keymap.groupLabels(g).any { it.contains(q, ignoreCase = true) }
    }
    Column(
        Modifier.fillMaxSize().background(C.bg.copy(alpha = 0.96f)).border(2.dp, C.accent).padding(16.dp)
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) { onClose(); true } else false
            },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("Keyboard shortcuts", 15.sp, C.accent, FontWeight.SemiBold, Modifier.weight(1f), mono = true)
            Label("Esc closes", 11.sp, C.dim, mono = true)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().background(C.surface).border(1.dp, C.stroke).padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(">", 13.sp, C.accent, FontWeight.Bold, mono = true)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Label("Search shortcuts…", 12.sp, C.dim, mono = true)
                BasicTextField(
                    query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    textStyle = TextStyle(color = C.text, fontSize = 12.sp, fontFamily = FontFamily.Monospace), cursorBrush = SolidColor(C.accent),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            groups.forEach { g ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(260.dp).padding(end = 10.dp)) {
                        Label(Keymap.groupLabels(g).joinToString(" / "), 12.sp, C.accent, FontWeight.Medium, maxLines = 2, mono = true)
                    }
                    Label(g.title, 12.sp, C.text, mono = true)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- theme picker

/** The theme chooser: every Omarchy theme plus Dynamic, as colour swatches. */
@Composable
fun ThemePicker(current: String, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val sysDark = isSystemInDarkTheme()
    val themes = remember(sysDark) { Themes.pickerList(ctx) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        themes.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { th ->
                    val sel = th.id == current
                    Column(
                        Modifier.weight(1f).background(Color(th.bg))
                            .border(if (sel) 2.dp else 1.dp, if (sel) C.accent else C.stroke)
                            .mouseClick { onPick(th.id) }.padding(8.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.size(10.dp).background(Color(th.accent)))
                            Box(Modifier.size(10.dp).background(Color(th.text)))
                            Box(Modifier.size(10.dp).background(Color(th.surface)))
                        }
                        Spacer(Modifier.height(6.dp))
                        Label(th.name, 10.sp, Color(th.text), maxLines = 1, mono = true)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
