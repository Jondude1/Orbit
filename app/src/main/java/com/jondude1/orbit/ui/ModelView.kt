package com.jondude1.orbit.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.jondude1.orbit.house.Call
import com.jondude1.orbit.house.Camera
import com.jondude1.orbit.house.FixtureKind
import com.jondude1.orbit.house.Geo
import com.jondude1.orbit.house.Length
import com.jondude1.orbit.house.OpeningKind
import com.jondude1.orbit.house.Placed
import com.jondude1.orbit.house.PlacedShape
import com.jondude1.orbit.house.Pt
import com.jondude1.orbit.house.RoomShape
import com.jondude1.orbit.house.Spot
import com.jondude1.orbit.house.V3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A room as the model draws it; its shape's place on the floor decides where. */
data class ModelRoom(val uid: String, val name: String, val shape: RoomShape)

data class ModelThing(val uid: String, val name: String, val roomUid: String, val spot: Spot)

data class ModelPlaced(val thoughtId: Long, val title: String, val roomUid: String, val placed: Placed, val call: Call?)

enum class ViewMode(val label: String) { PLAN("Plan"), DOLLHOUSE("3D") }

/** What a tap landed on. */
sealed interface Pick {
    data class Idea(val thoughtId: Long, val placedId: String) : Pick
    data class ThingAt(val uid: String) : Pick
    data class Door(val roomUid: String, val id: String) : Pick
    data class Fixture(val roomUid: String, val id: String) : Pick
    data class RoomAt(val uid: String) : Pick
}

/** The plan view's zoom and pan, and the 3D camera's angle, kept while the screen is open. */
class ModelViewState {
    var zoom by mutableStateOf(1.0)
    var pan by mutableStateOf(Offset.Zero)
    var yaw by mutableStateOf(-60.0)
    var pitch by mutableStateOf(50.0)
    var distanceScale by mutableStateOf(1.0)
    var target by mutableStateOf<Pt?>(null)

    fun reset() {
        zoom = 1.0
        pan = Offset.Zero
        yaw = -60.0
        pitch = 50.0
        distanceScale = 1.0
        target = null
    }
}

/**
 * The measured model: a flat plan, or a 3D dollhouse with the walls nearest
 * you cut down so you can see in. Positions are on the floor's plan, in inches.
 * A tap reports the floor point and what it hit; dragging something that
 * [canMove] allows moves it, and anything else pans, zooms or turns the view.
 */
@Composable
fun ModelView(
    rooms: List<ModelRoom>,
    things: List<ModelThing>,
    placed: List<ModelPlaced>,
    mode: ViewMode,
    selected: Pick?,
    state: ModelViewState,
    modifier: Modifier = Modifier,
    showLengths: Boolean = true,
    canMove: (Pick) -> Boolean = { false },
    onTap: (Pt, Pick?) -> Unit = { _, _ -> },
    onMove: (Pick, Pt) -> Unit = { _, _ -> },
    onMoveEnd: (Pick) -> Unit = {},
) {
    val measurer = rememberTextMeasurer()
    var size by remember { mutableStateOf(IntSize.Zero) }
    val outline = remember(rooms) { rooms.flatMap { r -> r.shape.outline.map(r.shape::toFloor) } }
    val ceiling = remember(rooms) { rooms.maxOfOrNull { it.shape.ceiling } ?: 96.0 }

    fun camera(): Camera {
        val base = Camera.framing(outline.ifEmpty { listOf(Pt.ZERO, Pt(120.0, 120.0)) }, size.width.toDouble().coerceAtLeast(1.0), size.height.toDouble().coerceAtLeast(1.0), ceiling)
        val t = state.target
        return base.copy(
            yaw = state.yaw,
            pitch = state.pitch,
            distance = base.distance * state.distanceScale,
            target = if (t == null) base.target else V3(t.x, t.y, base.target.z),
        )
    }

    val plan = remember(outline, size, state.zoom, state.pan) { PlanTransform.fit(outline, size, state.zoom, state.pan) }
    val view = Projector(mode, plan, if (mode == ViewMode.DOLLHOUSE) camera() else null)

    val currentRooms by rememberUpdatedState(rooms)
    val currentThings by rememberUpdatedState(things)
    val currentPlaced by rememberUpdatedState(placed)
    val currentView by rememberUpdatedState(view)
    val currentSelected by rememberUpdatedState(selected)
    val currentCanMove by rememberUpdatedState(canMove)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnMoveEnd by rememberUpdatedState(onMoveEnd)
    val slop = LocalViewConfiguration.current.touchSlop

    Canvas(
        modifier
            .onSizeChanged { size = it }
            .pointerInput(mode) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val v0 = currentView
                    val startPlan = v0.toPlan(down.position)
                    val tol = v0.inchesPerPixel(down.position) * 28
                    val hit = startPlan?.let { hitTest(it, tol, currentRooms, currentThings, currentPlaced, currentSelected) }
                    val moving = hit?.takeIf { currentCanMove(it) }
                    var grabOffset = Pt.ZERO
                    if (moving != null && startPlan != null) {
                        centerOf(moving, currentRooms, currentThings, currentPlaced)?.let { grabOffset = it - startPlan }
                    }
                    var travelled = 0f
                    var dragged = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            // Two fingers: zoom and pan (and in 3D, the drag turns nothing).
                            val a = pressed[0]
                            val b = pressed[1]
                            val before = (a.previousPosition - b.previousPosition).getDistance()
                            val after = (a.position - b.position).getDistance()
                            val zoom = if (before > 1f) (after / before).toDouble() else 1.0
                            val mid = (a.position + b.position) / 2f
                            val prevMid = (a.previousPosition + b.previousPosition) / 2f
                            val shift = mid - prevMid
                            if (mode == ViewMode.PLAN) {
                                state.zoom = (state.zoom * zoom).coerceIn(0.3, 12.0)
                                state.pan += shift
                            } else {
                                state.distanceScale = (state.distanceScale / zoom).coerceIn(0.2, 4.0)
                                val cam = currentView.camera ?: break
                                val moved = cam.panned(shift.x.toDouble(), shift.y.toDouble())
                                state.target = Pt(moved.target.x, moved.target.y)
                            }
                            travelled += slop * 2
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        val c = pressed[0]
                        val delta = c.positionChange()
                        travelled += delta.getDistance()
                        if (travelled < slop) continue
                        dragged = true
                        if (moving != null) {
                            currentView.toPlan(c.position)?.let { p -> currentOnMove(moving, p + grabOffset) }
                        } else if (mode == ViewMode.PLAN) {
                            state.pan += delta
                        } else {
                            state.yaw += delta.x * 0.35
                            state.pitch = (state.pitch + delta.y * 0.25).coerceIn(12.0, 89.0)
                        }
                        c.consume()
                    }
                    if (!dragged && travelled < slop && startPlan != null) currentOnTap(startPlan, hit)
                    if (dragged && moving != null) currentOnMoveEnd(moving)
                }
            },
    ) {
        if (outline.isEmpty()) return@Canvas
        val label = TextStyle(color = OrbitColors.text, fontSize = 12.sp)
        val small = TextStyle(color = OrbitColors.muted, fontSize = 11.sp)
        when (mode) {
            ViewMode.PLAN -> drawPlan(view, rooms, things, placed, selected, showLengths) { text, at, style ->
                val layout = measurer.measure(text, style ?: label)
                drawText(layout, topLeft = at - Offset(layout.size.width / 2f, layout.size.height / 2f))
            }
            ViewMode.DOLLHOUSE -> drawDollhouse(view, rooms, things, placed, selected) { text, at, style ->
                val layout = measurer.measure(text, style ?: label)
                drawText(layout, topLeft = at - Offset(layout.size.width / 2f, layout.size.height / 2f))
            }
        }
        if (mode == ViewMode.PLAN && showLengths) {
            val bar = scaleBar(view)
            if (bar != null) {
                val y = this.size.height - 18f
                drawLine(OrbitColors.muted, Offset(16f, y), Offset(16f + bar.first, y), strokeWidth = 2f)
                val layout = measurer.measure(bar.second, small)
                drawText(layout, topLeft = Offset(16f, y - layout.size.height - 4f))
            }
        }
    }
}

/** How the plan sits on the screen: a scale in pixels per inch and an offset. */
data class PlanTransform(val scale: Double, val ox: Double, val oy: Double) {
    fun toScreen(p: Pt) = Offset((ox + p.x * scale).toFloat(), (oy + p.y * scale).toFloat())
    fun toPlan(o: Offset) = Pt((o.x - ox) / scale, (o.y - oy) / scale)

    companion object {
        fun fit(outline: List<Pt>, size: IntSize, zoom: Double, pan: Offset): PlanTransform {
            if (outline.isEmpty() || size.width == 0 || size.height == 0) return PlanTransform(1.0, 0.0, 0.0)
            val (lo, hi) = Geo.bounds(outline)
            val w = max(hi.x - lo.x, 24.0)
            val h = max(hi.y - lo.y, 24.0)
            val margin = 56.0
            val s = min((size.width - margin * 2) / w, (size.height - margin * 2) / h).coerceAtLeast(0.05) * zoom
            val cx = (lo.x + hi.x) / 2
            val cy = (lo.y + hi.y) / 2
            return PlanTransform(s, size.width / 2.0 - cx * s + pan.x, size.height / 2.0 - cy * s + pan.y)
        }
    }
}

/** Turns plan points into screen points for either view, and back. */
class Projector(val mode: ViewMode, val plan: PlanTransform, val camera: Camera?) {
    fun screen(p: Pt, z: Double = 0.0): Offset? = if (mode == ViewMode.PLAN || camera == null) plan.toScreen(p)
    else camera.project(V3(p.x, p.y, z))?.let { Offset(it.x.toFloat(), it.y.toFloat()) }

    fun toPlan(o: Offset): Pt? = if (mode == ViewMode.PLAN || camera == null) plan.toPlan(o) else camera.toPlan(o.x.toDouble(), o.y.toDouble())

    /** About how many inches one pixel covers near [o], for touch tolerance. */
    fun inchesPerPixel(o: Offset): Double {
        val a = toPlan(o) ?: return 1.0 / plan.scale
        val b = toPlan(o + Offset(10f, 0f)) ?: return 1.0 / plan.scale
        return (a.dist(b) / 10.0).coerceIn(0.01, 50.0)
    }

    fun depth(p: Pt, z: Double): Double = camera?.project(V3(p.x, p.y, z))?.depth ?: 0.0
}

// ---- Hit testing -------------------------------------------------------------------

private fun roomOf(uid: String, rooms: List<ModelRoom>) = rooms.firstOrNull { it.uid == uid }

private fun floorFootprint(m: ModelPlaced, rooms: List<ModelRoom>): Pair<List<Pt>, List<Pt>>? {
    val r = roomOf(m.roomUid, rooms) ?: return null
    return m.placed.footprint().map(r.shape::toFloor) to m.placed.points.map(r.shape::toFloor)
}

/** The middle of something movable, on the floor's plan. */
fun centerOf(pick: Pick, rooms: List<ModelRoom>, things: List<ModelThing>, placed: List<ModelPlaced>): Pt? = when (pick) {
    is Pick.Idea -> placed.firstOrNull { it.thoughtId == pick.thoughtId && it.placed.id == pick.placedId }?.let { m ->
        roomOf(m.roomUid, rooms)?.shape?.toFloor(m.placed.center)
    }
    is Pick.ThingAt -> things.firstOrNull { it.uid == pick.uid }?.let { t -> roomOf(t.roomUid, rooms)?.shape?.toFloor(t.spot.at) }
    is Pick.Fixture -> roomOf(pick.roomUid, rooms)?.let { r -> r.shape.fixtures.firstOrNull { it.id == pick.id }?.let { r.shape.toFloor(it.at) } }
    is Pick.Door -> roomOf(pick.roomUid, rooms)?.let { r -> r.shape.openings.firstOrNull { it.id == pick.id }?.let { o -> r.shape.center(o)?.let(r.shape::toFloor) } }
    is Pick.RoomAt -> null
}

/** What's under a floor point, the selected thing first, then ideas, things, fixtures, doors and rooms. */
fun hitTest(p: Pt, tol: Double, rooms: List<ModelRoom>, things: List<ModelThing>, placed: List<ModelPlaced>, selected: Pick?): Pick? {
    fun ideaHit(m: ModelPlaced): Boolean {
        val (fp, pts) = floorFootprint(m, rooms) ?: return false
        return when (m.placed.shape) {
            PlacedShape.LINE -> pts.zipWithNext().any { (a, b) -> com.jondude1.orbit.house.Seg(a, b).distTo(p) <= tol }
            else -> Geo.contains(fp, p, tol = tol / 2) || (fp.isNotEmpty() && Geo.centroid(fp).dist(p) <= tol)
        }
    }
    fun thingHit(t: ModelThing): Boolean {
        val r = roomOf(t.roomUid, rooms) ?: return false
        val fp = t.spot.footprint().map(r.shape::toFloor)
        return Geo.contains(fp, p, tol = tol / 2)
    }
    val ideas = placed.map { Pick.Idea(it.thoughtId, it.placed.id) to it }
    if (selected is Pick.Idea) ideas.firstOrNull { it.first == selected && ideaHit(it.second) }?.let { return it.first }
    // Smallest first, so a sensor on a shelf can still be picked.
    ideas.filter { ideaHit(it.second) }.minByOrNull { Geo.area(floorFootprint(it.second, rooms)?.first.orEmpty()) }?.let { return it.first }
    things.filter(::thingHit).minByOrNull { it.spot.w * it.spot.d }?.let { return Pick.ThingAt(it.uid) }
    for (r in rooms) {
        r.shape.fixtures.firstOrNull { r.shape.toFloor(it.at).dist(p) <= tol }?.let { return Pick.Fixture(r.uid, it.id) }
    }
    for (r in rooms) {
        r.shape.openings.firstOrNull { o ->
            val e = r.shape.ends(o) ?: return@firstOrNull false
            com.jondude1.orbit.house.Seg(r.shape.toFloor(e.a), r.shape.toFloor(e.b)).distTo(p) <= tol * 0.7
        }?.let { return Pick.Door(r.uid, it.id) }
    }
    rooms.firstOrNull { r -> Geo.contains(r.shape.outline.map(r.shape::toFloor), p) }?.let { return Pick.RoomAt(it.uid) }
    return null
}

// ---- Drawing -----------------------------------------------------------------------

private typealias Label = DrawScope.(String, Offset, TextStyle?) -> Unit

private fun callColor(c: Call?): Color = when (c) {
    Call.YES -> OrbitColors.green
    Call.MAYBE -> OrbitColors.amber
    Call.NO -> OrbitColors.danger
    null -> OrbitColors.periwinkle
}

private fun fixtureColor(k: FixtureKind): Color = when (k) {
    FixtureKind.OUTLET -> OrbitColors.amber
    FixtureKind.SWITCH -> OrbitColors.periwinkle
    FixtureKind.VENT -> OrbitColors.teal
    FixtureKind.RADIATOR -> OrbitColors.orange
    FixtureKind.LIGHT -> OrbitColors.lemon
    FixtureKind.DATA -> OrbitColors.sky
}

private fun fixtureLetter(k: FixtureKind): String = when (k) {
    FixtureKind.OUTLET -> "O"
    FixtureKind.SWITCH -> "S"
    FixtureKind.VENT -> "V"
    FixtureKind.RADIATOR -> "H"
    FixtureKind.LIGHT -> "L"
    FixtureKind.DATA -> "N"
}

private fun path(points: List<Offset>, close: Boolean = true): Path = Path().apply {
    points.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
    if (close) close()
}

/** A scale bar a sensible length (1, 2, 5 or 10 feet) for the zoom, in pixels, with its label. */
private fun scaleBar(view: Projector): Pair<Float, String>? {
    val s = view.plan.scale
    if (s <= 0) return null
    val feet = listOf(1, 2, 5, 10, 20, 50).firstOrNull { it * 12 * s >= 60 } ?: return null
    return (feet * 12 * s).toFloat() to "$feet ft"
}

private fun DrawScope.drawPlan(
    view: Projector,
    rooms: List<ModelRoom>,
    things: List<ModelThing>,
    placed: List<ModelPlaced>,
    selected: Pick?,
    showLengths: Boolean,
    label: Label,
) {
    val wall = 5f
    for (r in rooms) {
        val s = r.shape
        if (!s.hasOutline) continue
        val pts = s.outline.map { view.plan.toScreen(s.toFloor(it)) }
        val roomSelected = selected is Pick.RoomAt && selected.uid == r.uid
        drawPath(path(pts), OrbitColors.surfaceHigh.copy(alpha = if (roomSelected) 1f else 0.85f))
        drawPath(path(pts), OrbitColors.text.copy(alpha = 0.85f), style = Stroke(wall))
        // Doors, windows and doorways cut into the wall.
        for (o in s.openings) {
            val e = s.ends(o) ?: continue
            val a = view.plan.toScreen(s.toFloor(e.a))
            val b = view.plan.toScreen(s.toFloor(e.b))
            val isSel = selected is Pick.Door && selected.id == o.id
            drawLine(OrbitColors.surfaceHigh, a, b, strokeWidth = wall + 2f)
            when (o.kind) {
                OpeningKind.WINDOW -> drawLine(OrbitColors.sky, a, b, strokeWidth = 2.5f)
                OpeningKind.DOOR -> {
                    s.swingArea(o)?.let { sw ->
                        drawPath(path(sw.map { view.plan.toScreen(s.toFloor(it)) }), OrbitColors.muted.copy(alpha = 0.6f),
                            style = Stroke(1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))))
                    }
                }
                OpeningKind.OPENING -> Unit
            }
            if (isSel) drawLine(OrbitColors.amber, a, b, strokeWidth = wall + 3f)
        }
        if (showLengths) {
            s.walls.forEachIndexed { i, w ->
                if (w.length < 18) return@forEachIndexed
                val mid = w.mid + s.inward(i) * (-14.0 / view.plan.scale)
                label(Length.text(w.length), view.plan.toScreen(s.toFloor(mid)), TextStyle(color = OrbitColors.muted, fontSize = 10.sp))
            }
        }
        for (f in s.fixtures) {
            val at = view.plan.toScreen(s.toFloor(f.at))
            val isSel = selected is Pick.Fixture && selected.id == f.id
            drawCircle(fixtureColor(f.kind), radius = if (isSel) 10f else 7f, center = at)
            label(fixtureLetter(f.kind), at, TextStyle(color = OrbitColors.bg, fontSize = 9.sp))
        }
        if (rooms.size > 1) label(r.name, view.plan.toScreen(Geo.centroid(s.outline.map(s::toFloor))), null)
    }
    for (t in things) {
        val r = roomOf(t.roomUid, rooms) ?: continue
        val pts = t.spot.footprint().map { view.plan.toScreen(r.shape.toFloor(it)) }
        val isSel = selected is Pick.ThingAt && selected.uid == t.uid
        drawPath(path(pts), OrbitColors.muted.copy(alpha = 0.35f))
        drawPath(path(pts), if (isSel) OrbitColors.amber else OrbitColors.muted, style = Stroke(if (isSel) 3f else 1.5f))
        if (t.spot.router) drawCircle(OrbitColors.teal, 5f, view.plan.toScreen(r.shape.toFloor(t.spot.at)))
        label(t.name, view.plan.toScreen(r.shape.toFloor(t.spot.at)), TextStyle(color = OrbitColors.muted, fontSize = 10.sp))
    }
    for (m in placed) {
        val r = roomOf(m.roomUid, rooms) ?: continue
        val s = r.shape
        val p = m.placed
        val isSel = selected is Pick.Idea && selected.placedId == p.id
        val color = callColor(m.call)
        p.effectArea()?.let { area ->
            drawPath(path(area.map { view.plan.toScreen(s.toFloor(it)) }), color.copy(alpha = if (isSel) 0.18f else 0.08f))
        }
        p.frontArea()?.let { fa ->
            drawPath(path(fa.map { view.plan.toScreen(s.toFloor(it)) }), color.copy(alpha = 0.6f),
                style = Stroke(1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f))))
        }
        when (p.shape) {
            PlacedShape.LINE -> {
                val pts = p.points.map { view.plan.toScreen(s.toFloor(it)) }
                drawPath(path(pts, close = false), color, style = Stroke(if (isSel) 6f else 4f))
            }
            else -> {
                val pts = p.footprint().map { view.plan.toScreen(s.toFloor(it)) }
                drawPath(path(pts), color.copy(alpha = if (p.shape == PlacedShape.AREA) 0.25f else 0.55f))
                drawPath(path(pts), if (isSel) OrbitColors.text else color, style = Stroke(if (isSel) 3f else 2f))
                if (p.shape == PlacedShape.BOX) {
                    // A tick on its front edge shows which way it faces.
                    val fwd = Pt(0.0, 1.0).rotated(p.turn)
                    val a = view.plan.toScreen(s.toFloor(p.at + fwd * (p.d / 2)))
                    val b = view.plan.toScreen(s.toFloor(p.at + fwd * (p.d / 2 + 6)))
                    drawLine(if (isSel) OrbitColors.text else color, a, b, strokeWidth = 2f)
                }
            }
        }
        label(p.name.ifBlank { m.title }.take(28), view.plan.toScreen(s.toFloor(p.center)), TextStyle(color = OrbitColors.text, fontSize = 11.sp))
    }
}

/** One flat shape in the 3D view, drawn back to front. */
private class Face(val pts: List<Offset>, val fill: Color, val edge: Color?, val depth: Double, val edgeWidth: Float = 1.2f)

private fun shade(base: Color, normal: Pt?): Color {
    if (normal == null) return base
    val light = Pt(0.5, -0.8).unit()
    val k = (0.62 + 0.38 * abs(normal.unit().dot(light))).toFloat()
    return Color(base.red * k, base.green * k, base.blue * k, base.alpha)
}

private fun DrawScope.drawDollhouse(
    view: Projector,
    rooms: List<ModelRoom>,
    things: List<ModelThing>,
    placed: List<ModelPlaced>,
    selected: Pick?,
    label: Label,
) {
    val cam = view.camera ?: return
    val eye = cam.eyeOnPlan
    fun sp(p: Pt, z: Double) = view.screen(p, z)

    // Floors and what's drawn on them come first: they're under everything.
    for (r in rooms) {
        val s = r.shape
        if (!s.hasOutline) continue
        val pts = s.outline.map { sp(s.toFloor(it), 0.0) }
        if (pts.any { it == null }) continue
        drawPath(path(pts.filterNotNull()), OrbitColors.surfaceHigh)
        drawPath(path(pts.filterNotNull()), ModelOutline, style = Stroke(1.5f))
    }
    for (m in placed) {
        val r = roomOf(m.roomUid, rooms) ?: continue
        val p = m.placed
        val isSel = selected is Pick.Idea && selected.placedId == p.id
        val color = callColor(m.call)
        p.effectArea()?.let { area ->
            val pts = area.map { sp(r.shape.toFloor(it), 0.2) }
            if (pts.none { it == null }) drawPath(path(pts.filterNotNull()), color.copy(alpha = if (isSel) 0.2f else 0.1f))
        }
        if (p.shape == PlacedShape.AREA) {
            val pts = p.points.map { sp(r.shape.toFloor(it), 0.3) }
            if (pts.none { it == null }) drawPath(path(pts.filterNotNull()), color.copy(alpha = 0.35f))
        }
        if (p.shape == PlacedShape.LINE) {
            val pts = p.points.map { sp(r.shape.toFloor(it), max(p.z, 0.5)) }
            if (pts.none { it == null }) drawPath(path(pts.filterNotNull(), close = false), color, style = Stroke(if (isSel) 6f else 4f))
        }
    }

    val faces = ArrayList<Face>()
    for (r in rooms) {
        val s = r.shape
        if (!s.hasOutline) continue
        s.walls.forEachIndexed { i, w ->
            val a = s.toFloor(w.a)
            val b = s.toFloor(w.b)
            val out = s.inward(i).rotated(s.turn) * -1.0
            val mid = Pt((a.x + b.x) / 2, (a.y + b.y) / 2)
            // Walls between you and the room are cut down so you can see in.
            val near = (eye - mid).dot(out) > 0
            val top = if (near) 6.0 else s.ceiling
            val quad = listOf(sp(a, 0.0), sp(b, 0.0), sp(b, top), sp(a, top))
            if (quad.any { it == null }) return@forEachIndexed
            val depth = view.depth(mid, top / 2)
            faces += Face(quad.filterNotNull(), shade(OrbitColors.surfaceHighest, out).copy(alpha = if (near) 0.95f else 0.92f), ModelOutline, depth)
            if (!near) {
                // Doors and windows on this wall, a hair in front of it.
                for (o in s.openings.filter { it.wall == i }) {
                    val e = s.ends(o) ?: continue
                    val inset = s.inward(i) * 0.6
                    val ea = s.toFloor(e.a + inset)
                    val eb = s.toFloor(e.b + inset)
                    val lo = o.sill
                    val hi = min(o.sill + o.height, s.ceiling)
                    val q = listOf(sp(ea, lo), sp(eb, lo), sp(eb, hi), sp(ea, hi))
                    if (q.any { it == null }) continue
                    val fill = when (o.kind) {
                        OpeningKind.WINDOW -> OrbitColors.sky.copy(alpha = 0.55f)
                        OpeningKind.DOOR -> OrbitColors.surface
                        OpeningKind.OPENING -> OrbitColors.bg
                    }
                    faces += Face(q.filterNotNull(), fill, if (selected is Pick.Door && selected.id == o.id) OrbitColors.amber else ModelOutline, depth - 0.5)
                }
            }
        }
    }
    fun box(fp: List<Pt>, z0: Double, z1: Double, fill: Color, edge: Color, edgeWidth: Float = 1.2f) {
        if (fp.size < 3) return
        val mid = Geo.centroid(fp)
        val boxDepth = view.depth(mid, (z0 + z1) / 2)
        val sides = ArrayList<Face>()
        for (i in fp.indices) {
            val a = fp[i]
            val b = fp[(i + 1) % fp.size]
            val sideMid = Pt((a.x + b.x) / 2, (a.y + b.y) / 2)
            val out = (sideMid - mid).unit()
            if ((eye - sideMid).dot(out) <= 0) continue
            val q = listOf(sp(a, z0), sp(b, z0), sp(b, z1), sp(a, z1))
            if (q.any { it == null }) continue
            sides += Face(q.filterNotNull(), shade(fill, out), edge, view.depth(sideMid, (z0 + z1) / 2), edgeWidth)
        }
        val topQ = fp.map { sp(it, z1) }
        if (topQ.none { it == null }) sides += Face(topQ.filterNotNull(), fill, edge, boxDepth - 1000.0, edgeWidth)
        // Keep a box's own faces together, sorted among themselves.
        val group = sides.sortedByDescending { it.depth }
        group.forEachIndexed { k, f -> faces += Face(f.pts, f.fill, f.edge, boxDepth - k * 1e-3, f.edgeWidth) }
    }
    for (t in things) {
        val r = roomOf(t.roomUid, rooms) ?: continue
        val isSel = selected is Pick.ThingAt && selected.uid == t.uid
        box(t.spot.footprint().map(r.shape::toFloor), t.spot.z, t.spot.top, OrbitColors.muted.copy(alpha = 0.85f), if (isSel) OrbitColors.amber else ModelOutline, if (isSel) 3f else 1.2f)
    }
    for (m in placed) {
        if (m.placed.shape != PlacedShape.BOX) continue
        val r = roomOf(m.roomUid, rooms) ?: continue
        val isSel = selected is Pick.Idea && selected.placedId == m.placed.id
        box(m.placed.footprint().map(r.shape::toFloor), m.placed.z, m.placed.top, callColor(m.call).copy(alpha = 0.9f),
            if (isSel) OrbitColors.text else OrbitColors.bg, if (isSel) 3f else 1.2f)
    }
    faces.sortByDescending { it.depth }
    for (f in faces) {
        val p = path(f.pts)
        drawPath(p, f.fill)
        f.edge?.let { drawPath(p, it, style = Stroke(f.edgeWidth)) }
    }
    for (r in rooms) {
        if (!r.shape.hasOutline || rooms.size < 2) continue
        sp(Geo.centroid(r.shape.outline.map(r.shape::toFloor)), r.shape.ceiling * 0.1)?.let { label(r.name, it, null) }
    }
    for (m in placed) {
        val r = roomOf(m.roomUid, rooms) ?: continue
        val p = m.placed
        sp(r.shape.toFloor(p.center), p.top + 8)?.let { label(p.name.ifBlank { m.title }.take(28), it, TextStyle(color = OrbitColors.text, fontSize = 11.sp)) }
    }
}

/** Edges of walls and boxes in the 3D view. */
private val ModelOutline = androidx.compose.ui.graphics.Color(0xFF3A4166)
