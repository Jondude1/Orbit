package com.jondude1.orbit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.Cottage
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.jondude1.orbit.R
import com.jondude1.orbit.data.Kind
import com.jondude1.orbit.data.Thought
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// The dark glass look: a navy night sky lit by soft color glows, frosted panels
// with thin light edges, and bright pinned cards that glow onto the glass.

// ---- Backdrop -----------------------------------------------------------------

private class Star(val x: Float, val y: Float, val radius: Float, val alpha: Float)

private val stars: List<Star> = kotlin.random.Random(11).let { rnd ->
    List(42) { Star(rnd.nextFloat(), rnd.nextFloat(), 0.6f + rnd.nextFloat() * 0.9f, 0.08f + rnd.nextFloat() * 0.32f) }
}

private fun DrawScope.glow(color: Color, cx: Float, cy: Float, reach: Float, alpha: Float) {
    val center = Offset(size.width * cx, size.height * cy)
    val radius = size.maxDimension * reach
    drawCircle(
        brush = Brush.radialGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)), center, radius),
        radius = radius,
        center = center,
    )
}

/** The night sky behind every screen. */
@Composable
fun OrbitBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .background(Brush.verticalGradient(listOf(OrbitColors.bgTop, OrbitColors.bg)))
            .drawBehind {
                glow(OrbitColors.glowOrange, 0.20f, 0.16f, 0.42f, 0.22f)
                glow(OrbitColors.glowBlue, 0.58f, 0.12f, 0.45f, 0.20f)
                glow(OrbitColors.glowGold, 0.96f, 0.30f, 0.34f, 0.15f)
                glow(OrbitColors.glowViolet, 0.35f, 0.98f, 0.50f, 0.16f)
                stars.forEach { s ->
                    drawCircle(
                        color = Color.White.copy(alpha = s.alpha),
                        radius = s.radius.dp.toPx(),
                        center = Offset(size.width * s.x, size.height * s.y),
                    )
                }
            },
        content = content,
    )
}

// ---- Glass --------------------------------------------------------------------

private val glassEdgeBrush = Brush.verticalGradient(listOf(OrbitColors.glassEdge, OrbitColors.glassEdgeFaint))

/** Frosted glass: a faint light fill, an optional color tint and a thin light edge. */
fun Modifier.glass(
    shape: Shape = RoundedCornerShape(20.dp),
    selected: Boolean = false,
    tint: Color = Color.Unspecified,
): Modifier {
    val top = if (selected) OrbitColors.glassSelected else OrbitColors.glassTop
    val tinted = if (tint != Color.Unspecified) {
        Modifier.background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.16f), tint.copy(alpha = 0.03f))), shape)
    } else {
        Modifier
    }
    return this
        .clip(shape)
        .background(Brush.verticalGradient(listOf(top, OrbitColors.glassBottom)), shape)
        .then(tinted)
        .border(1.dp, glassEdgeBrush, shape)
}

/** A solid panel in the same colors, for places glass can't sit on the sky (dialogs, the phone's drawer). */
fun Modifier.solidGlass(shape: Shape = RoundedCornerShape(24.dp)): Modifier = this
    .clip(shape)
    .background(Brush.verticalGradient(listOf(OrbitColors.surfaceHigh, OrbitColors.surface)), shape)
    .border(1.dp, glassEdgeBrush, shape)

/** A soft colored glow rising from the bottom of a tile, like light through frosted glass. */
fun Modifier.bottomGlow(color: Color, strength: Float = 0.34f): Modifier = drawBehind {
    val center = Offset(size.width * 0.78f, size.height * 1.08f)
    val radius = size.width * 0.75f
    drawCircle(
        brush = Brush.radialGradient(listOf(color.copy(alpha = strength), color.copy(alpha = 0f)), center, radius),
        radius = radius,
        center = center,
    )
}

// ---- Shapes -------------------------------------------------------------------

/** A rounded card with its bottom-right corner folded over, like a sticky note. */
class FoldedCornerShape(private val radius: Dp, private val fold: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { radius.toPx() }.coerceAtMost(size.minDimension / 2f)
        val f = with(density) { fold.toPx() }.coerceAtMost(size.minDimension / 2f)
        val w = size.width
        val h = size.height
        val p = Path().apply {
            moveTo(r, 0f)
            lineTo(w - r, 0f)
            arcTo(Rect(w - 2 * r, 0f, w, 2 * r), -90f, 90f, false)
            lineTo(w, h - f)
            lineTo(w - f, h)
            lineTo(r, h)
            arcTo(Rect(0f, h - 2 * r, 2 * r, h), 90f, 90f, false)
            lineTo(0f, r)
            arcTo(Rect(0f, 0f, 2 * r, 2 * r), 180f, 90f, false)
            close()
        }
        return Outline.Generic(p)
    }
}

/** A folder: a rounded body with a tab along the top left. */
class FolderShape(private val radius: Dp, private val tab: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { radius.toPx() }.coerceAtMost(size.minDimension / 4f)
        val t = with(density) { tab.toPx() }.coerceAtMost(size.height / 3f)
        val w = size.width
        val h = size.height
        val tabEnd = w * 0.42f
        val p = Path().apply {
            moveTo(0f, r)
            arcTo(Rect(0f, 0f, 2 * r, 2 * r), 180f, 90f, false)
            lineTo(tabEnd - t, 0f)
            cubicTo(tabEnd - t * 0.3f, 0f, tabEnd - t * 0.2f, t, tabEnd + t * 0.4f, t)
            lineTo(w - r, t)
            arcTo(Rect(w - 2 * r, t, w, t + 2 * r), -90f, 90f, false)
            lineTo(w, h - r)
            arcTo(Rect(w - 2 * r, h - 2 * r, w, h), 0f, 90f, false)
            lineTo(r, h)
            arcTo(Rect(0f, h - 2 * r, 2 * r, h), 90f, 90f, false)
            close()
        }
        return Outline.Generic(p)
    }
}

// ---- Small pieces -------------------------------------------------------------

fun kindIcon(k: Kind): ImageVector = when (k) {
    Kind.APP -> Icons.Rounded.Apps
    Kind.PROJECT -> Icons.Rounded.RocketLaunch
    Kind.THOUGHT -> Icons.Rounded.Lightbulb
    Kind.LEARN -> Icons.Rounded.School
    Kind.HOUSE -> Icons.Rounded.Cottage
    Kind.BUILD -> Icons.Rounded.Construction
    Kind.FIX -> Icons.Rounded.Build
    Kind.GEAR -> Icons.Rounded.ShoppingCart
}

private val shortDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")

/** "Dec 17": the date on a card or tile. */
fun shortDate(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(shortDateFmt)

/** Lays items out in rows of [columns], each cell the same width. */
@Composable
fun <T> TileGrid(
    items: List<T>,
    columns: Int,
    modifier: Modifier = Modifier,
    spacing: Dp = 12.dp,
    cell: @Composable (T, Modifier) -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing)) {
        items.chunked(columns.coerceAtLeast(1)).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing)) {
                row.forEach { item -> cell(item, Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A label above a group, with an optional count. */
@Composable
fun GlassSectionHeader(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

/** The warm glass button at the top: "+ New thought". */
@Composable
fun GlassButton(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .height(44.dp)
            .glass(RoundedCornerShape(14.dp), tint = OrbitColors.amber)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = OrbitColors.amber, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = OrbitColors.amber, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
    }
}

/** A round glass icon button for the phone's top bar. */
@Composable
fun GlassIconButton(icon: ImageVector, description: String, onClick: () -> Unit, tint: Color = MaterialTheme.colorScheme.onSurface) {
    Box(
        Modifier
            .size(42.dp)
            .glass(CircleShape)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = tint, modifier = Modifier.size(21.dp))
    }
}

/** A search box on glass. */
@Composable
fun GlassSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(OrbitColors.amber),
        modifier = modifier.height(44.dp),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxSize().glass(RoundedCornerShape(14.dp)).padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = OrbitColors.muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = OrbitColors.muted, maxLines = 1)
                    }
                    inner()
                }
                if (value.isNotEmpty()) {
                    IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Close, "Clear search", tint = OrbitColors.muted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        },
    )
}

// ---- Cards and tiles ----------------------------------------------------------

/** A little tag on a bright card. */
@Composable
private fun CardChip(text: String, ink: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = ink,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(ink.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** A pinned idea: a bright sticky note that glows onto the glass around it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PinnedCard(t: Thought, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val (light, deep) = OrbitColors.card(t.kind)
    val ink = OrbitColors.onCard(t.kind)
    val fold = 22.dp
    val shape = FoldedCornerShape(18.dp, fold)
    Box(
        modifier
            .height(156.dp)
            .shadow(16.dp, shape, ambientColor = deep, spotColor = deep)
            .clip(shape)
            .background(Brush.linearGradient(listOf(light, deep)))
            .drawBehind {
                // The folded-over corner: the cut corner reflected back onto the card.
                val f = fold.toPx()
                val w = size.width
                val h = size.height
                val flap = Path().apply {
                    moveTo(w, h - f)
                    lineTo(w - f, h)
                    lineTo(w - f, h - f)
                    close()
                }
                drawPath(flap, Color.White.copy(alpha = 0.42f))
                drawPath(flap, Brush.linearGradient(listOf(Color.Transparent, deep.copy(alpha = 0.35f)), Offset(w - f, h - f), Offset(w, h)))
            }
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Text(
                t.title.ifBlank { "(empty)" },
                style = MaterialTheme.typography.titleMedium,
                color = ink,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            val chips = t.visibleTags.take(3).map { "#$it" }.ifEmpty { listOf(t.kind.label) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                chips.forEach { CardChip(it, ink) }
            }
            Spacer(Modifier.weight(1f))
            Text(shortDate(t.createdAt), style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.72f))
        }
    }
}

/** An idea as a frosted tile, glowing in its kind's color. */
@Composable
fun ThoughtTile(t: Thought, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val kc = OrbitColors.kind(t.kind)
    val preview = t.body.ifBlank { t.notes }.ifBlank { t.nextStep }
    Box(
        modifier
            .height(136.dp)
            .glass(RoundedCornerShape(18.dp))
            .bottomGlow(kc)
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Text(t.kind.label, style = MaterialTheme.typography.labelSmall, color = kc)
            Spacer(Modifier.height(4.dp))
            Text(
                t.title.ifBlank { "(empty)" },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (preview.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(shortDate(t.createdAt), style = MaterialTheme.typography.labelSmall, color = OrbitColors.muted)
                Spacer(Modifier.weight(1f))
                if (t.pinned) {
                    Icon(Icons.Rounded.PushPin, "Pinned", tint = OrbitColors.amber, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                }
                SparkDots(t.spark)
            }
        }
    }
}

/** One kind of idea as a glass folder, with how many are open in it. */
@Composable
fun FolderTile(kind: Kind, count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val kc = OrbitColors.kind(kind)
    val shape = FolderShape(16.dp, 14.dp)
    Box(
        modifier
            .height(108.dp)
            .glass(shape, tint = kc)
            .bottomGlow(kc, 0.22f)
            .clickable(role = Role.Button, onClickLabel = "Open ${kind.label}", onClick = onClick)
            .padding(start = 14.dp, end = 14.dp, top = 26.dp, bottom = 12.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Icon(kindIcon(kind), null, tint = kc, modifier = Modifier.size(22.dp))
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    kind.label,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text("$count", style = MaterialTheme.typography.labelLarge, color = OrbitColors.muted)
            }
        }
    }
}

// ---- Side menu ----------------------------------------------------------------

@Composable
private fun MenuLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = OrbitColors.muted,
        modifier = Modifier.padding(start = 8.dp, bottom = 6.dp),
    )
}

@Composable
private fun MenuItem(icon: ImageVector, label: String, selected: Boolean, badge: Int, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .then(if (selected) Modifier.glass(shape, selected = true) else Modifier.clip(shape))
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) OrbitColors.amber else Color.Transparent),
        )
        Spacer(Modifier.width(9.dp))
        Icon(icon, null, tint = if (selected) OrbitColors.text else OrbitColors.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) OrbitColors.text else OrbitColors.text.copy(alpha = 0.82f),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        if (badge > 0) {
            Text(
                "$badge",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(OrbitColors.amber)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun FolderPill(kind: Kind, count: Int, selected: Boolean, onClick: () -> Unit) {
    val kc = OrbitColors.kind(kind)
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(42.dp)
            .glass(shape, selected = selected, tint = if (selected) kc else Color.Unspecified)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Folder, null, tint = kc, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(kind.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(4.dp))
        Text("($count)", style = MaterialTheme.typography.bodyMedium, color = OrbitColors.muted)
        Spacer(Modifier.weight(1f))
        Icon(kindIcon(kind), null, tint = kc.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
    }
}

/**
 * The side menu, like the reference picture: the app's mark, the main places, then
 * a folder for each kind of idea with how many are open in it.
 */
@Composable
fun SideMenu(
    dests: List<Dest>,
    current: Dest,
    selectedKind: Kind?,
    dueCount: Int,
    kinds: List<Kind>,
    counts: Map<Kind, Int>,
    onGo: (Dest) -> Unit,
    onKind: (Kind) -> Unit,
    modifier: Modifier = Modifier,
    solid: Boolean = false,
) {
    val shape = RoundedCornerShape(26.dp)
    Column(
        modifier
            .then(if (solid) Modifier.solidGlass(shape) else Modifier.glass(shape))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 18.dp),
    ) {
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(listOf(OrbitColors.glowGold, OrbitColors.glowOrange, OrbitColors.glowBlue))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_orbit), null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text("Orbit", style = MaterialTheme.typography.titleMedium)
                Text("Ideas in orbit", style = MaterialTheme.typography.labelSmall, color = OrbitColors.muted)
            }
        }
        Spacer(Modifier.height(24.dp))
        MenuLabel("Navigation")
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            dests.forEach { d ->
                MenuItem(
                    icon = d.icon,
                    label = d.label,
                    selected = current == d && (d != Dest.LIBRARY || selectedKind == null),
                    badge = if (d == Dest.REVIEW) dueCount else 0,
                    onClick = { onGo(d) },
                )
            }
        }
        if (kinds.isNotEmpty()) {
            Spacer(Modifier.height(22.dp))
            MenuLabel("Folders")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                kinds.forEach { k ->
                    FolderPill(k, counts[k] ?: 0, selected = current == Dest.LIBRARY && selectedKind == k) { onKind(k) }
                }
            }
        }
    }
}
