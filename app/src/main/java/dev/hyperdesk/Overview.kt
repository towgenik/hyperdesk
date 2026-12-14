package dev.hyperdesk

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.hyperdesk.shell.Task

/** One window in the overview: its task and the thumbnail captured when the overview opened. */
data class OverviewItem(val task: Task, val shot: ImageBitmap? = null)

/**
 * The overview: every workspace along the top, the windows of the active one below as a grid of
 * thumbnails. Selection lives in [Desk], so the keyboard and the mouse drive the same state.
 */
@Composable
fun OverviewContent(desk: Desk) {
    Box(Modifier.fillMaxSize()) {
        // The scrim is a sibling behind the content: a click that misses a card lands here and closes.
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).mouseClick { desk.hideOverview() })
        Appear(TransformOrigin(0.5f, 0f)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 20.dp)) {
                WorkspaceStrip(desk)
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Label("Workspace ${desk.workspace}", 15.sp, C.text, FontWeight.SemiBold, Modifier.weight(1f))
                    if (!desk.helper) Label("helper offline", 11.sp, C.accent)
                    else Label("${desk.overviewItems.size} windows", 12.sp, C.dim)
                }
                Spacer(Modifier.height(10.dp))
                if (desk.overviewItems.isEmpty()) EmptyOverview(desk, Modifier.weight(1f))
                else OverviewGrid(desk, Modifier.weight(1f))
                Spacer(Modifier.height(10.dp))
                Label(
                    "Arrows select · Enter focuses · X closes · Esc overview", 11.sp, C.dim,
                    modifier = Modifier.fillMaxWidth(), align = TextAlign.Center,
                )
            }
        }
    }
}

/** The workspace strip: every workspace, the current one highlighted, a dot where there are windows. */
@Composable
private fun WorkspaceStrip(desk: Desk) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        for (i in 1..desk.wsCount) {
            val active = i == desk.workspace
            val occupied = desk.workspaceHasWindows(i)
            val src = remember { MutableInteractionSource() }
            val hovered by src.collectIsHoveredAsState()
            val shape = RoundedCornerShape(12.dp)
            Column(
                Modifier.size(58.dp).clip(shape)
                    .background(if (active) C.active else if (hovered) C.hover else C.surface.copy(alpha = 0.75f))
                    .border(if (active) 2.dp else 1.dp, if (active) C.accent else C.stroke, shape)
                    .hoverable(src)
                    .mouseClick { desk.overviewToWorkspace(i) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Label(
                    "$i", 15.sp, if (active) C.accent else if (occupied) C.text else C.dim,
                    if (active) FontWeight.SemiBold else FontWeight.Normal,
                )
                Spacer(Modifier.height(5.dp))
                Box(
                    Modifier.size(5.dp).clip(CircleShape)
                        .background(if (occupied) (if (active) C.accent else C.text) else C.stroke),
                )
            }
        }
    }
}

@Composable
private fun OverviewGrid(desk: Desk, modifier: Modifier) {
    val cols = desk.overviewCols()
    val rows = desk.overviewItems.chunked(cols)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEachIndexed { r, row ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEachIndexed { c, item -> OverviewCard(desk, item, r * cols + c, Modifier.weight(1f)) }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun OverviewCard(desk: Desk, item: OverviewItem, index: Int, modifier: Modifier) {
    val t = item.task
    val app = Apps.get(desk.ctx, t.pkg)
    val selected = index == desk.overviewIndex
    val focused = t.id == desk.focusedTask()?.id
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.fillMaxHeight().clip(shape)
            .background(if (selected) C.active else if (hovered) C.hover else C.surface.copy(alpha = 0.96f))
            .border(
                if (selected) 2.dp else 1.dp,
                when {
                    selected -> C.accent
                    focused -> C.accent.copy(alpha = 0.65f)
                    else -> C.stroke
                },
                shape,
            )
            .hoverable(src)
            .mouseClick(onTertiary = { desk.overviewClose(t) }, onClick = { desk.overviewActivate(t) })
            .padding(10.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(10.dp)).background(C.preview),
            contentAlignment = Alignment.Center,
        ) {
            val shot = item.shot
            if (shot != null) Image(shot, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            else if (app != null) Image(app.icon, null, Modifier.size(52.dp))
            else Label(t.pkg, 12.sp, C.dim)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (app != null) Image(app.icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Label(
                app?.label ?: t.pkg, 13.sp,
                if (selected) C.text else C.dim, if (selected) FontWeight.Medium else FontWeight.Normal,
                Modifier.weight(1f),
            )
            if (focused) Box(Modifier.size(7.dp).clip(CircleShape).background(C.accent))
        }
    }
}

@Composable
private fun EmptyOverview(desk: Desk, modifier: Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(64.dp, 46.dp).border(2.dp, C.dim, RoundedCornerShape(8.dp)))
            Spacer(Modifier.height(16.dp))
            Label("No windows on workspace ${desk.workspace}", 15.sp, C.text, FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Label("Open an app, or pick another workspace from the strip above.", 12.sp, C.dim)
        }
    }
}
