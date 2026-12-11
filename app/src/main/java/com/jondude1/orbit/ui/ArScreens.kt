package com.jondude1.orbit.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jondude1.orbit.ar.Aim
import com.jondude1.orbit.ar.ArCamera
import com.jondude1.orbit.ar.ArEngine
import com.jondude1.orbit.ar.ArMath
import com.jondude1.orbit.ar.ArPainter
import com.jondude1.orbit.ar.World
import com.jondude1.orbit.data.HouseStore
import com.jondude1.orbit.data.Household
import com.jondude1.orbit.data.Room
import com.jondude1.orbit.data.ThoughtStore
import com.jondude1.orbit.house.Checks
import com.jondude1.orbit.house.Floors
import com.jondude1.orbit.house.Geo
import com.jondude1.orbit.house.Length
import com.jondude1.orbit.house.Measured
import com.jondude1.orbit.house.Model
import com.jondude1.orbit.house.Opening
import com.jondude1.orbit.house.OpeningKind
import com.jondude1.orbit.house.Pt
import com.jondude1.orbit.house.Snap

private val Good = Color(0xFF7FD17A)
private val Wait = Color(0xFFFFB547)
private val Line = Color(0xFF8C9BFF)

/** Panel at the bottom of a camera screen, readable over any picture. */
@Composable
private fun CameraPanel(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.72f)).navigationBarsPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

@Composable
private fun CameraTop(title: String, detail: String?, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close", tint = Color.White) }
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium)
            detail?.let { Text(it, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

private enum class ScanStep { CORNERS, DOORS, CEILING }

/**
 * Scanning a room with the phone: aim at each corner where the floor meets
 * the walls and mark it, going round the room; then the doors; then the
 * ceiling. The result replaces the room's typed shape.
 */
@Composable
fun RoomScanDialog(room: Room, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val context = LocalContext.current
        val engine = remember { ArEngine(context.applicationContext) }
        val frame by engine.frame.collectAsState()
        val measurer = rememberTextMeasurer()
        var step by remember { mutableStateOf(ScanStep.CORNERS) }
        var corners by remember { mutableStateOf(listOf<World>()) }
        var doors by remember { mutableStateOf(listOf<Pair<World, World>>()) }
        var doorSide by remember { mutableStateOf<World?>(null) }
        var ceiling by remember { mutableStateOf<Double?>(null) }

        val scan = ArMath.scan(corners)
        val reticle = frame.reticle
        val floorAim = reticle?.takeIf { it.aim == Aim.FLOOR }
        val floorY = frame.floorY
        val ceilingAim = if (floorY != null && reticle != null) ArMath.ceiling(floorY, reticle.at) else null

        fun save() {
            val s = scan ?: return
            HouseStore.updateRoom(room.uid) { r ->
                val sameWalls = r.shape.walls.size == s.outline.size
                var shape = r.shape.copy(
                    outline = s.outline,
                    ceiling = ceiling ?: r.shape.ceiling,
                    measured = Measured.SCANNED,
                    openings = if (sameWalls) r.shape.openings else emptyList(),
                    fixtures = if (sameWalls) r.shape.fixtures else emptyList(),
                )
                val added = doors.mapNotNull { (a, b) ->
                    ArMath.door(shape, s.local(a), s.local(b))?.let { (wall, along, width) ->
                        Opening(kind = OpeningKind.DOOR, wall = wall, along = along, width = width)
                    }
                }
                // A scanned door replaces a typed one in the same spot.
                val kept = shape.openings.filterNot { o -> added.any { it.wall == o.wall && kotlin.math.abs(it.along - o.along) < 24 } }
                shape = shape.copy(openings = kept + added)
                r.copy(shape = shape)
            }
            onDismiss()
        }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            ArCamera(engine, Modifier.fillMaxSize()) {
                Canvas(Modifier.fillMaxSize()) {
                    val p = ArPainter(frame)
                    with(p) {
                        frame.floors.forEach { polygon(it, Line.copy(alpha = 0.12f), Line.copy(alpha = 0.35f), 2f) }
                        corners.zipWithNext().forEach { (a, b) ->
                            line(a, b, Good, 6f)
                            label(measurer, Length.text(ArMath.inches(Pt(a.x, a.z).dist(Pt(b.x, b.z)))), World((a.x + b.x) / 2, a.y, (a.z + b.z) / 2))
                        }
                        if (step == ScanStep.CORNERS && floorAim != null && corners.isNotEmpty()) {
                            val last = corners.last()
                            line(last, floorAim.at, Good.copy(alpha = 0.6f), 4f)
                            label(measurer, Length.text(ArMath.inches(Pt(last.x, last.z).dist(Pt(floorAim.at.x, floorAim.at.z)))), floorAim.at)
                        }
                        if (step != ScanStep.CORNERS && corners.size >= 3) line(corners.last(), corners.first(), Good, 6f)
                        corners.forEach { dot(it, Good) }
                        doors.forEach { (a, b) -> line(a, b, Wait, 10f); dot(a, Wait, 8f); dot(b, Wait, 8f) }
                        doorSide?.let { dot(it, Wait, 8f) }
                        val ok = when (step) {
                            ScanStep.CORNERS, ScanStep.DOORS -> floorAim != null
                            ScanStep.CEILING -> ceilingAim != null
                        }
                        if (frame.tracking) crosshair(if (ok) Good else Color.White)
                    }
                }
                Column(Modifier.fillMaxSize()) {
                    CameraTop(
                        "Scan ${room.name}",
                        scan?.let { "${Length.sqft(Geo.area(it.outline))}, ${corners.size} corners" + (ceiling?.let { c -> ", ${Length.text(c)} ceiling" } ?: "") },
                        onDismiss,
                    )
                    Spacer(Modifier.weight(1f))
                    CameraPanel {
                        frame.note?.let { Text(it, color = Wait, style = MaterialTheme.typography.bodyLarge) }
                        when (step) {
                            ScanStep.CORNERS -> {
                                Text(
                                    if (corners.isEmpty()) "Aim the cross at a corner where the floor meets the walls, and mark it. Then go round the room, marking each corner in turn."
                                    else "Aim at the next corner and mark it. Finish when you're back where you started.",
                                    color = Color.White,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Button(enabled = floorAim != null, onClick = { floorAim?.let { corners = corners + it.at } }) { Text("Mark corner") }
                                    if (corners.isNotEmpty()) TextButton(onClick = { corners = corners.dropLast(1) }) { Text("Undo", color = Color.White) }
                                    Spacer(Modifier.weight(1f))
                                    OutlinedButton(enabled = corners.size >= 3, onClick = { step = ScanStep.DOORS }) { Text("That's every corner", color = Color.White) }
                                }
                            }
                            ScanStep.DOORS -> {
                                Text(
                                    if (doorSide == null) "For each door or doorway, aim at one side of it on the floor and mark it, then the other side. Skip this if you'd rather add doors in the model."
                                    else "Now the other side of the same door.",
                                    color = Color.White,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Button(enabled = floorAim != null, onClick = {
                                        val at = floorAim?.at ?: return@Button
                                        val first = doorSide
                                        if (first == null) doorSide = at else {
                                            doors = doors + (first to at)
                                            doorSide = null
                                        }
                                    }) { Text(if (doorSide == null) "Mark a door's side" else "Mark the other side") }
                                    if (doors.isNotEmpty() || doorSide != null) TextButton(onClick = {
                                        if (doorSide != null) doorSide = null else doors = doors.dropLast(1)
                                    }) { Text("Undo", color = Color.White) }
                                    Spacer(Modifier.weight(1f))
                                    OutlinedButton(onClick = { doorSide = null; step = ScanStep.CEILING }) { Text("Next", color = Color.White) }
                                }
                            }
                            ScanStep.CEILING -> {
                                Text(
                                    ceilingAim?.let { "That spot is ${Length.text(it)} up. Mark it if it's where the wall meets the ceiling." }
                                        ?: "Aim at the line where a wall meets the ceiling to measure the height.",
                                    color = Color.White,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Button(enabled = ceilingAim != null, onClick = { ceiling = ceilingAim }) { Text("Mark ceiling") }
                                    Spacer(Modifier.weight(1f))
                                    Button(onClick = ::save) { Text(if (ceiling == null) "Save without it" else "Save the room") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class FitStep { CORNER, WALL, LIVE }

/**
 * The room's ideas at full size through the camera. Two taps line the model
 * up with the real room; then each placed idea stands where it would go,
 * colored by its verdict, and can be moved by aiming at the floor.
 */
@Composable
fun ArPreviewDialog(roomUid: String, focus: Pick.Idea? = null, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val context = LocalContext.current
        val engine = remember { ArEngine(context.applicationContext) }
        val frame by engine.frame.collectAsState()
        val measurer = rememberTextMeasurer()
        val allRooms by HouseStore.allRooms.collectAsState()
        val allThings by HouseStore.allThings.collectAsState()
        val thoughts by ThoughtStore.thoughts.collectAsState()
        val me by Household.me.collectAsState()
        val room = allRooms.firstOrNull { it.uid == roomUid && it.deletedAt == 0L }
        if (room == null || !room.measured) {
            onDismiss()
            return@Dialog
        }
        val local = room.shape.copy(origin = Pt.ZERO, turn = 0.0)
        var step by remember { mutableStateOf(FitStep.CORNER) }
        var corner by remember { mutableStateOf<Pt?>(null) }
        var fit by remember { mutableStateOf<ArMath.Fit?>(null) }
        var selected by remember { mutableStateOf(focus) }

        val placed = Model.placedIn(roomUid, thoughts).map { (t, p) ->
            val checks = Checks.run(p, Model.scene(room, t, p, thoughts, allThings, allRooms))
            Triple(t, p, Model.current(p, checks))
        }
        val things = allThings.filter { it.deletedAt == 0L && it.roomUid == roomUid }.mapNotNull { th -> th.spot?.let { th.name to it } }
        val reticle = frame.reticle
        val floorAim = reticle?.takeIf { it.aim == Aim.FLOOR }
        val floorY = frame.floorY
        val sel = placed.firstOrNull { (t, p, _) -> selected?.thoughtId == t.id && selected?.placedId == p.id }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            ArCamera(engine, Modifier.fillMaxSize()) {
                Canvas(Modifier.fillMaxSize()) {
                    val p = ArPainter(frame)
                    val f = fit
                    with(p) {
                        if (f == null || floorY == null) {
                            frame.floors.forEach { polygon(it, Line.copy(alpha = 0.12f), Line.copy(alpha = 0.35f), 2f) }
                            corner?.let { c -> if (floorY != null) dot(World(ArMath.meters(c.x), floorY, ArMath.meters(c.y)), Good) }
                        } else {
                            fun w(pt: Pt, z: Double = 0.0) = f.world(pt, z, floorY)
                            polygon(local.outline.map { w(it) }, null, Line, 5f)
                            local.openings.forEach { o -> local.ends(o)?.let { e -> line(w(e.a), w(e.b), if (o.kind == OpeningKind.WINDOW) Line else Wait, 10f) } }
                            things.forEach { (name, s) ->
                                box(s.footprint().map { w(it) }, floorY + ArMath.meters(s.z), floorY + ArMath.meters(s.top), Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.6f), 2f)
                                label(measurer, name, w(s.at, s.top + 4))
                            }
                            placed.forEach { (t, pl, v) ->
                                val isSel = sel?.second?.id == pl.id
                                val c = callColor(v.call)
                                if (isSel) pl.effectArea()?.let { area -> polygon(area.map { w(it) }, c.copy(alpha = 0.15f), c.copy(alpha = 0.5f), 2f) }
                                if (pl.points.size >= 2) {
                                    pl.points.zipWithNext().forEach { (a, b) -> line(w(a, pl.z), w(b, pl.z), c, if (isSel) 10f else 6f) }
                                } else {
                                    box(pl.footprint().map { w(it) }, floorY + ArMath.meters(pl.z), floorY + ArMath.meters(pl.top), c.copy(alpha = if (isSel) 0.35f else 0.22f), c, if (isSel) 5f else 3f)
                                }
                                label(measurer, "${pl.name.ifBlank { t.title }} · ${v.call.label}", w(pl.center, pl.top + 6), if (isSel) c else Color.White)
                            }
                        }
                        val ok = floorAim != null
                        if (frame.tracking) crosshair(if (ok) Good else Color.White)
                    }
                }
                Column(Modifier.fillMaxSize()) {
                    CameraTop("${room.name} at full size", sel?.let { "${it.second.name.ifBlank { it.first.title }}: ${it.third.call.label}" }, onDismiss)
                    Spacer(Modifier.weight(1f))
                    CameraPanel {
                        frame.note?.let { Text(it, color = Wait, style = MaterialTheme.typography.bodyLarge) }
                        when (step) {
                            FitStep.CORNER, FitStep.WALL -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    WallOneMap(local.outline, Modifier.size(84.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        if (step == FitStep.CORNER) "First, line the model up. Aim at the corner marked in green, where wall 1 starts, and mark it."
                                        else "Now aim at the floor anywhere along wall 1, the green wall, a few feet from that corner.",
                                        color = Color.White,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(enabled = floorAim != null, onClick = {
                                        val at = floorAim?.at?.plan ?: return@Button
                                        if (step == FitStep.CORNER) {
                                            corner = at
                                            step = FitStep.WALL
                                        } else {
                                            val c = corner ?: return@Button
                                            fit = ArMath.fit(local, c, at)
                                            if (fit != null) step = FitStep.LIVE
                                        }
                                    }) { Text(if (step == FitStep.CORNER) "Mark the corner" else "Mark the wall") }
                                    if (step == FitStep.WALL) TextButton(onClick = { corner = null; step = FitStep.CORNER }) { Text("Start over", color = Color.White) }
                                }
                            }
                            FitStep.LIVE -> {
                                if (placed.isEmpty()) {
                                    Text("No ideas are placed in this room yet. Place one in the model first.", color = Color.White)
                                } else {
                                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        placed.forEach { (t, pl, v) ->
                                            FilterChip(
                                                selected = sel?.second?.id == pl.id,
                                                onClick = { selected = Pick.Idea(t.id, pl.id) },
                                                label = { Text("${pl.name.ifBlank { t.title }} · ${v.call.label}") },
                                            )
                                        }
                                    }
                                }
                                sel?.let { (t, pl, v) ->
                                    Text(v.reason, color = Color.White)
                                    if (!me.guest) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Button(enabled = floorAim != null, onClick = {
                                                val f = fit ?: return@Button
                                                val at = floorAim?.at?.plan ?: return@Button
                                                val spot = f.toRoom(at)
                                                ThoughtStore.update(t.id) { th ->
                                                    th.copy(placements = th.placements.map { if (it.id == pl.id) Snap.box(it.movedTo(spot), local) else it })
                                                }
                                            }) { Text("Move it here") }
                                            IconButton(onClick = { turn(t.id, pl.id, -15.0) }) { Icon(Icons.AutoMirrored.Rounded.RotateLeft, "Turn left", tint = Color.White) }
                                            IconButton(onClick = { turn(t.id, pl.id, 15.0) }) { Icon(Icons.AutoMirrored.Rounded.RotateRight, "Turn right", tint = Color.White) }
                                        }
                                    }
                                }
                                TextButton(onClick = { fit = null; corner = null; step = FitStep.CORNER }) { Text("Line it up again", color = Color.White) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun turn(thoughtId: Long, placedId: String, by: Double) {
    ThoughtStore.update(thoughtId) { th ->
        th.copy(placements = th.placements.map { if (it.id == placedId) it.copy(turn = Floors.norm(it.turn + by)) else it })
    }
}

/** A small map of the room with its first corner and first wall in green, for lining up. */
@Composable
private fun WallOneMap(outline: List<Pt>, modifier: Modifier) {
    Canvas(modifier.background(Color.White.copy(alpha = 0.08f))) {
        if (outline.size < 3) return@Canvas
        val (lo, hi) = Geo.bounds(outline)
        val span = maxOf(hi.x - lo.x, hi.y - lo.y).coerceAtLeast(1.0)
        val k = (size.minDimension * 0.8f) / span.toFloat()
        val ox = (size.width - (hi.x - lo.x).toFloat() * k) / 2
        val oy = (size.height - (hi.y - lo.y).toFloat() * k) / 2
        fun at(p: Pt) = Offset(ox + (p.x - lo.x).toFloat() * k, oy + (p.y - lo.y).toFloat() * k)
        val path = Path().apply {
            moveTo(at(outline[0]).x, at(outline[0]).y)
            outline.drop(1).forEach { lineTo(at(it).x, at(it).y) }
            close()
        }
        drawPath(path, Color.White.copy(alpha = 0.7f), style = Stroke(3f))
        drawLine(Good, at(outline[0]), at(outline[1]), 7f)
        drawCircle(Good, 8f, at(outline[0]))
    }
}
