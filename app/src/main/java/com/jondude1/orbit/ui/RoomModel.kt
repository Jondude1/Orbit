package com.jondude1.orbit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jondude1.orbit.ai.AiUnavailable
import com.jondude1.orbit.ai.Judge
import com.jondude1.orbit.builder.BuildSetup
import com.jondude1.orbit.data.HouseStore
import com.jondude1.orbit.data.Household
import com.jondude1.orbit.data.Room
import com.jondude1.orbit.data.Thought
import com.jondude1.orbit.data.ThoughtStore
import com.jondude1.orbit.house.Call
import com.jondude1.orbit.house.Check
import com.jondude1.orbit.house.Checks
import com.jondude1.orbit.house.Effect
import com.jondude1.orbit.house.Fixture
import com.jondude1.orbit.house.FixtureKind
import com.jondude1.orbit.house.Floors
import com.jondude1.orbit.house.Geo
import com.jondude1.orbit.house.Length
import com.jondude1.orbit.house.Level
import com.jondude1.orbit.house.Measured
import com.jondude1.orbit.house.Model
import com.jondude1.orbit.house.Opening
import com.jondude1.orbit.house.OpeningKind
import com.jondude1.orbit.house.Placed
import com.jondude1.orbit.house.PlacedShape
import com.jondude1.orbit.house.Pt
import com.jondude1.orbit.house.RoomShape
import com.jondude1.orbit.house.Snap
import com.jondude1.orbit.house.Spot
import com.jondude1.orbit.house.Swing
import com.jondude1.orbit.house.Verdict
import com.jondude1.orbit.house.Walls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What a tap on the plan adds, when a tool is picked. */
private enum class Tool(val label: String) {
    DOOR("Door"), WINDOW("Window"), OPENING("Open doorway"),
    OUTLET("Outlet"), SWITCH("Switch"), VENT("Vent"), RADIATOR("Heat"), LIGHT("Ceiling light"), DATA("Network jack"),
}

/**
 * The room's measured model, full screen: the plan or the dollhouse, with
 * the room's doors, outlets and things, and the ideas placed in it. Tapping
 * picks something; dragging it moves it, and the checks and the verdict
 * follow it as it moves.
 */
@Composable
fun RoomModelDialog(roomUid: String, focus: Pick? = null, onOpenIdea: (Long) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            RoomModel(roomUid, focus, onOpenIdea, onDismiss)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomModel(roomUid: String, focus: Pick?, onOpenIdea: (Long) -> Unit, onClose: () -> Unit) {
    val allRooms by HouseStore.allRooms.collectAsState()
    val allThings by HouseStore.allThings.collectAsState()
    val thoughts by ThoughtStore.thoughts.collectAsState()
    val me by Household.me.collectAsState()
    val room = allRooms.firstOrNull { it.uid == roomUid && it.deletedAt == 0L }
    LaunchedEffect(room == null) { if (room == null) onClose() }
    if (room == null) return
    val owner = !me.guest

    var mode by remember { mutableStateOf(ViewMode.PLAN) }
    var selected by remember { mutableStateOf(focus) }
    var tool by remember { mutableStateOf<Tool?>(null) }
    var placingIdea by remember { mutableStateOf<Long?>(null) }
    var placingThing by remember { mutableStateOf<String?>(null) }
    var drag by remember { mutableStateOf<Pair<Pick, Pt>?>(null) }
    var measuring by remember { mutableStateOf(!room.measured && owner) }
    var joining by remember { mutableStateOf(false) }
    var pickingIdea by remember { mutableStateOf(false) }
    var pickingThing by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var fullSize by remember { mutableStateOf<Pick.Idea?>(null) }
    var showFullSize by remember { mutableStateOf(false) }
    val arOk = com.jondude1.orbit.ar.rememberArSupported()
    val viewState = remember { ModelViewState() }

    // The model is drawn in the room's own inches, so its place on the floor is left out here.
    val local = room.shape.copy(origin = Pt.ZERO, turn = 0.0)
    val thingsHere = HouseStore.liveThings(allThings).filter { it.roomUid == roomUid }
    val placedHere = Model.placedIn(roomUid, thoughts)

    fun livePlaced(p: Placed, thoughtId: Long): Placed {
        val d = drag ?: return p
        val pick = d.first
        return if (pick is Pick.Idea && pick.thoughtId == thoughtId && pick.placedId == p.id) Snap.box(p.movedTo(d.second), local) else p
    }

    val checksFor = HashMap<String, List<Check>>()
    val modelPlaced = placedHere.map { (t, p0) ->
        val p = livePlaced(p0, t.id)
        val checks = Checks.run(p, Model.scene(room, t, p, thoughts, allThings, allRooms))
        checksFor[p.id] = checks
        ModelPlaced(t.id, t.title, roomUid, p, Model.current(p, checks).call)
    }
    val modelThings = thingsHere.mapNotNull { th ->
        val s0 = th.spot ?: return@mapNotNull null
        val d = drag
        val s = if (d != null && d.first == Pick.ThingAt(th.uid)) s0.copy(at = d.second) else s0
        ModelThing(th.uid, th.name, roomUid, s)
    }
    val liveShape = drag?.let { (pick, p) ->
        when (pick) {
            is Pick.Fixture -> local.copy(fixtures = local.fixtures.map { if (it.id == pick.id) it.copy(at = Snap.onWall(p, local)) else it })
            is Pick.Door -> local.snap(p)?.let { (wall, along) -> local.copy(openings = local.openings.map { if (it.id == pick.id) it.copy(wall = wall, along = along) else it }) }
            else -> null
        }
    } ?: local
    val modelRooms = listOf(ModelRoom(roomUid, room.name, liveShape))

    fun commit(pick: Pick) {
        val d = drag ?: return
        drag = null
        val p = d.second
        when (pick) {
            is Pick.Idea -> {
                ThoughtStore.update(pick.thoughtId) { t ->
                    t.copy(placements = t.placements.map { if (it.id == pick.placedId) Snap.box(it.movedTo(p), local) else it })
                }
            }
            is Pick.ThingAt -> HouseStore.updateThing(pick.uid) { th -> th.copy(spot = th.spot?.copy(at = p)) }
            is Pick.Fixture -> HouseStore.updateRoom(roomUid) { r ->
                r.copy(shape = r.shape.copy(fixtures = r.shape.fixtures.map { if (it.id == pick.id) it.copy(at = Snap.onWall(p, r.shape)) else it }))
            }
            is Pick.Door -> HouseStore.updateRoom(roomUid) { r ->
                val (wall, along) = r.shape.snap(p) ?: return@updateRoom r
                r.copy(shape = r.shape.copy(openings = r.shape.openings.map { if (it.id == pick.id) it.copy(wall = wall, along = along) else it }))
            }
            is Pick.RoomAt -> Unit
        }
    }

    fun onTap(p: Pt, hit: Pick?) {
        val t = tool
        val idea = placingIdea
        val thing = placingThing
        when {
            t != null && owner -> {
                tool = null
                val snapped = local.snap(p) ?: return
                when (t) {
                    Tool.DOOR, Tool.WINDOW, Tool.OPENING -> {
                        val kind = when (t) { Tool.DOOR -> OpeningKind.DOOR; Tool.WINDOW -> OpeningKind.WINDOW; else -> OpeningKind.OPENING }
                        val o = Opening(kind = kind, wall = snapped.first, along = snapped.second)
                        HouseStore.updateRoom(roomUid) { r -> r.copy(shape = r.shape.copy(openings = r.shape.openings + o)) }
                        selected = Pick.Door(roomUid, o.id)
                    }
                    else -> {
                        val kind = FixtureKind.valueOf(t.name)
                        val at = if (kind == FixtureKind.LIGHT) p else Snap.onWall(p, local)
                        val f = Fixture(kind = kind, at = at)
                        HouseStore.updateRoom(roomUid) { r -> r.copy(shape = r.shape.copy(fixtures = r.shape.fixtures + f)) }
                        selected = Pick.Fixture(roomUid, f.id)
                    }
                }
            }
            idea != null && owner -> {
                placingIdea = null
                val th = ThoughtStore.get(idea) ?: return
                val placed = Snap.box(Placed.starter(roomUid, th.title.take(40), p), local)
                ThoughtStore.update(idea) { it.copy(placements = it.placements + placed, roomUid = it.roomUid.ifBlank { roomUid }) }
                selected = Pick.Idea(idea, placed.id)
            }
            thing != null && owner -> {
                placingThing = null
                HouseStore.updateThing(thing) { it.copy(spot = Spot(at = p), roomUid = roomUid) }
                selected = Pick.ThingAt(thing)
            }
            else -> selected = hit?.takeUnless { it is Pick.RoomAt }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 760.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close the model") }
                Column(Modifier.weight(1f)) {
                    Text(room.name, style = MaterialTheme.typography.titleLarge)
                    if (room.measured) {
                        Note("${Length.sqft(room.shape.area)} · ${Length.text(room.shape.ceiling)} ceiling · ${room.shape.measured.label.lowercase()}")
                    }
                }
                SingleChoiceSegmentedButtonRow {
                    ViewMode.entries.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = mode == m,
                            onClick = { mode = m },
                            shape = SegmentedButtonDefaults.itemShape(i, ViewMode.entries.size),
                        ) { Text(m.label) }
                    }
                }
            }
            val hint = when {
                tool != null -> "Tap the wall where the ${tool!!.label.lowercase()} goes."
                placingIdea != null -> "Tap where the idea goes. You can drag it after."
                placingThing != null -> "Tap where it stands."
                else -> null
            }
            hint?.let {
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(it, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f))
                    TextButton(onClick = { tool = null; placingIdea = null; placingThing = null }) { Text("Cancel") }
                }
            }
            val panel: @Composable (Modifier) -> Unit = { m ->
                Column(m.verticalScroll(rememberScrollState()).padding(16.dp)) {
                    when (val s = selected) {
                        is Pick.Idea -> {
                            val pair = placedHere.firstOrNull { it.thought.id == s.thoughtId && it.placed.id == s.placedId }
                            if (pair == null) {
                                selected = null
                            } else {
                                IdeaPanel(room, pair.thought, livePlaced(pair.placed, pair.thought.id), checksFor[pair.placed.id].orEmpty(), owner, onOpenIdea,
                                    onFullSize = if (arOk) ({ fullSize = s; showFullSize = true }) else null) { selected = null }
                            }
                        }
                        is Pick.ThingAt -> {
                            val th = thingsHere.firstOrNull { it.uid == s.uid }
                            if (th?.spot == null) selected = null else ThingPanel(th.uid, th.name, th.spot, owner) { selected = null }
                        }
                        is Pick.Door -> {
                            val o = room.shape.openings.firstOrNull { it.id == s.id }
                            if (o == null) selected = null else OpeningPanel(room, o, owner) { selected = null }
                        }
                        is Pick.Fixture -> {
                            val f = room.shape.fixtures.firstOrNull { it.id == s.id }
                            if (f == null) selected = null else FixturePanel(room, f, owner) { selected = null }
                        }
                        else -> RoomPanel(
                            room = room,
                            owner = owner,
                            placedCount = placedHere.size,
                            onTool = { tool = it; placingIdea = null; placingThing = null },
                            onMeasure = { measuring = true },
                            onJoin = { joining = true },
                            onPlaceIdea = { pickingIdea = true },
                            onPlaceThing = { pickingThing = true },
                            onScan = if (arOk) ({ scanning = true }) else null,
                            onFullSize = if (arOk && room.measured) ({ fullSize = null; showFullSize = true }) else null,
                        )
                    }
                }
            }
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    ModelArea(room, modelRooms, modelThings, modelPlaced, mode, selected, viewState, owner,
                        onTap = ::onTap, onMove = { pick, p -> drag = pick to p }, onMoveEnd = ::commit,
                        modifier = Modifier.weight(1f).fillMaxHeight())
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    panel(Modifier.width(360.dp).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    ModelArea(room, modelRooms, modelThings, modelPlaced, mode, selected, viewState, owner,
                        onTap = ::onTap, onMove = { pick, p -> drag = pick to p }, onMoveEnd = ::commit,
                        modifier = Modifier.fillMaxWidth().weight(1.2f))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    panel(Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }

    // Keep the verdict current: the measured call is saved as soon as it changes,
    // and the Nexus hub is asked to weigh it once the object has stopped moving.
    val sel = selected as? Pick.Idea
    val selChecks = sel?.let { s -> placedHere.firstOrNull { it.placed.id == s.placedId }?.let { checksFor[it.placed.id] } }
    val selKey = selChecks?.let(Checks::key)
    LaunchedEffect(sel, selKey, drag == null) {
        if (sel == null || selChecks == null || selKey == null || drag != null || !owner) return@LaunchedEffect
        val stored = placedHere.firstOrNull { it.placed.id == sel.placedId }?.placed?.verdict
        if (stored?.checksKey == selKey && stored.source != Checks.SOURCE) return@LaunchedEffect
        if (stored?.checksKey != selKey) saveVerdict(sel, Checks.verdict(selChecks, selKey))
        if (!BuildSetup.current.aiReady) return@LaunchedEffect
        delay(1500)
        val t = ThoughtStore.get(sel.thoughtId) ?: return@LaunchedEffect
        val p = t.placements.firstOrNull { it.id == sel.placedId } ?: return@LaunchedEffect
        val v = try {
            withContext(Dispatchers.IO) { Judge.judge(t, p, room.name, selChecks) }
        } catch (_: AiUnavailable) {
            null
        }
        if (v != null) saveVerdict(sel, v)
    }

    if (measuring) MeasureRoomDialog(room, onDismiss = { measuring = false }, onScan = if (arOk) ({ measuring = false; scanning = true }) else null)
    if (scanning) RoomScanDialog(room, onDismiss = { scanning = false })
    if (showFullSize) ArPreviewDialog(roomUid, fullSize, onDismiss = { showFullSize = false })
    if (joining) JoinRoomDialog(room, allRooms, onDismiss = { joining = false })
    if (pickingIdea) {
        IdeaPicker(thoughts, roomUid, onDismiss = { pickingIdea = false }) { id ->
            pickingIdea = false
            placingIdea = id
            tool = null
            placingThing = null
        }
    }
    if (pickingThing) {
        ThingPicker(allThings.filter { it.deletedAt == 0L && it.spot == null && (it.roomUid == roomUid || it.roomUid.isBlank()) }.map { it.uid to it.name },
            onDismiss = { pickingThing = false }) { uid ->
            pickingThing = false
            placingThing = uid
            tool = null
            placingIdea = null
        }
    }
}

/** Saves a verdict on the object, as long as the object still matches the checks it came from. */
private fun saveVerdict(pick: Pick.Idea, v: Verdict) {
    ThoughtStore.update(pick.thoughtId) { t ->
        t.copy(placements = t.placements.map { if (it.id == pick.placedId) it.copy(verdict = v) else it })
    }
}

@Composable
private fun ModelArea(
    room: Room,
    rooms: List<ModelRoom>,
    things: List<ModelThing>,
    placed: List<ModelPlaced>,
    mode: ViewMode,
    selected: Pick?,
    state: ModelViewState,
    owner: Boolean,
    onTap: (Pt, Pick?) -> Unit,
    onMove: (Pick, Pt) -> Unit,
    onMoveEnd: (Pick) -> Unit,
    modifier: Modifier,
) {
    Box(modifier) {
        if (!room.measured) {
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("This room isn't measured yet.", style = MaterialTheme.typography.titleMedium)
                Note(if (owner) "Type in its size to start, and scan it with the Pixel later." else "It shows up here once it's measured.")
            }
        } else {
            ModelView(
                rooms = rooms,
                things = things,
                placed = placed,
                mode = mode,
                selected = selected,
                state = state,
                modifier = Modifier.fillMaxSize(),
                canMove = { owner && it !is Pick.RoomAt },
                onTap = onTap,
                onMove = onMove,
                onMoveEnd = onMoveEnd,
            )
            TextButton(onClick = { state.reset() }, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)) { Text("Recenter") }
        }
    }
}

// ---- Panels ------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomPanel(
    room: Room,
    owner: Boolean,
    placedCount: Int,
    onTool: (Tool) -> Unit,
    onMeasure: () -> Unit,
    onJoin: () -> Unit,
    onPlaceIdea: () -> Unit,
    onPlaceThing: () -> Unit,
    onScan: (() -> Unit)?,
    onFullSize: (() -> Unit)?,
) {
    Text("The room", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(4.dp))
    if (room.measured) {
        val s = room.shape
        Note("${s.walls.size} walls, ${s.openings.size} doors and windows, ${s.fixtures.size} outlets and fixtures, $placedCount ideas placed.")
        Note("Tap anything to see it or move it. Drag with two fingers to zoom.")
    }
    if (!owner) return
    Spacer(Modifier.height(12.dp))
    if (room.measured) {
        Button(onClick = onPlaceIdea) { Text("Place an idea here") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onPlaceThing) { Text("Place something already here") }
        Spacer(Modifier.height(16.dp))
        SectionLabel("Add to the walls")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tool.entries.forEach { t -> FilterChip(selected = false, onClick = { onTool(t) }, label = { Text(t.label) }) }
        }
        Spacer(Modifier.height(16.dp))
    }
    onFullSize?.let {
        Button(onClick = it) { Text("See it at full size") }
        Note("Through the camera, with every placed idea standing where it would go.")
        Spacer(Modifier.height(12.dp))
    }
    onScan?.let {
        OutlinedButton(onClick = it) { Text(if (room.measured) "Scan it again with the camera" else "Scan it with the camera") }
        Spacer(Modifier.height(8.dp))
    }
    OutlinedButton(onClick = onMeasure) { Text(if (room.measured) "Change its size and shape" else "Type in its size") }
    if (room.measured) {
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onJoin) { Text("Line it up with another room") }
    }
}

@Composable
private fun CallBadge(call: Call) {
    val color = when (call) {
        Call.YES -> OrbitColors.green
        Call.MAYBE -> OrbitColors.amber
        Call.NO -> OrbitColors.danger
    }
    Box(Modifier.clip(RoundedCornerShape(8.dp)).background(color).padding(horizontal = 12.dp, vertical = 4.dp)) {
        Text(call.label, color = OrbitColors.bg, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun CheckRow(c: Check) {
    val color = when (c.level) {
        Level.OK -> OrbitColors.green
        Level.INFO -> OrbitColors.muted
        Level.CONCERN -> OrbitColors.amber
        Level.FAIL -> OrbitColors.danger
    }
    Row(Modifier.padding(vertical = 4.dp)) {
        Box(Modifier.padding(top = 6.dp).size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(c.name, style = MaterialTheme.typography.labelLarge)
            Text(c.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IdeaPanel(
    room: Room,
    t: Thought,
    p: Placed,
    checks: List<Check>,
    owner: Boolean,
    onOpenIdea: (Long) -> Unit,
    onFullSize: (() -> Unit)?,
    onDone: () -> Unit,
) {
    val verdict = Model.current(p, checks)
    fun edit(block: (Placed) -> Placed) = ThoughtStore.update(t.id) { th ->
        th.copy(placements = th.placements.map { if (it.id == p.id) block(it) else it })
    }
    var removing by remember { mutableStateOf(false) }

    Text(p.name.ifBlank { t.title }, style = MaterialTheme.typography.titleMedium)
    if (p.name.isNotBlank() && p.name != t.title) Note(t.title)
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        CallBadge(verdict.call)
        Spacer(Modifier.width(10.dp))
        Text(if (verdict.source == Checks.SOURCE) "From the measurements" else verdict.source.ifBlank { "Nexus hub" },
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.height(6.dp))
    Text(verdict.reason, style = MaterialTheme.typography.bodyLarge)
    if (owner && verdict.source == Checks.SOURCE && BuildSetup.current.aiReady) Note("Asking the Nexus hub to weigh it…")
    Spacer(Modifier.height(12.dp))
    SectionLabel("What the model measured")
    checks.forEach { CheckRow(it) }
    onFullSize?.let {
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = it) { Text("See it at full size") }
    }

    Spacer(Modifier.height(16.dp))
    if (!owner) {
        TextButton(onClick = { onOpenIdea(t.id) }) { Text("Open the idea") }
        return
    }
    SectionLabel("Turn it")
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { edit { it.copy(turn = Floors.norm(it.turn - 15)) } }) { Icon(Icons.AutoMirrored.Rounded.RotateLeft, "Turn left") }
        IconButton(onClick = { edit { it.copy(turn = Floors.norm(it.turn + 15)) } }) { Icon(Icons.AutoMirrored.Rounded.RotateRight, "Turn right") }
        TextButton(onClick = { edit { it.copy(turn = Floors.norm(it.turn + 90)) } }) { Text("Quarter turn") }
        TextButton(onClick = { edit { Snap.box(it, room.shape.copy(origin = Pt.ZERO, turn = 0.0)) } }) { Text("Against the wall") }
    }
    Spacer(Modifier.height(8.dp))
    SectionLabel("Size")
    if (p.shape == PlacedShape.BOX) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LengthField("Wide", p.w, Modifier.width(100.dp)) { v -> edit { it.copy(w = v) } }
            LengthField("Deep", p.d, Modifier.width(100.dp)) { v -> edit { it.copy(d = v) } }
            LengthField("Tall", p.h, Modifier.width(100.dp)) { v -> edit { it.copy(h = v) } }
            LengthField("Off the floor", p.z, Modifier.width(130.dp), allowZero = true) { v -> edit { it.copy(z = v) } }
        }
    }
    Spacer(Modifier.height(12.dp))
    SectionLabel("What it does")
    var effectMenu by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { effectMenu = true }) { Text(p.effect.label) }
        DropdownMenu(expanded = effectMenu, onDismissRequest = { effectMenu = false }) {
            Effect.entries.forEach { e ->
                DropdownMenuItem(text = { Text(e.label) }, onClick = {
                    effectMenu = false
                    edit { it.copy(effect = e, range = e.range, spread = e.spread) }
                })
            }
        }
    }
    if (p.effect.hasCone) {
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LengthField("Reach", p.range, Modifier.width(110.dp)) { v -> edit { it.copy(range = v) } }
            NumberField("Angle", p.spread, Modifier.width(100.dp)) { v -> edit { it.copy(spread = v.coerceIn(5.0, 360.0)) } }
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Plugs in", modifier = Modifier.weight(1f))
        Switch(checked = p.needsPower, onCheckedChange = { on -> edit { it.copy(needsPower = on) } })
    }
    if (p.needsPower) LengthField("Cord length", p.cord, Modifier.width(140.dp)) { v -> edit { it.copy(cord = v) } }
    if (p.shape == PlacedShape.BOX) {
        Spacer(Modifier.height(8.dp))
        LengthField("Room needed in front", p.front, Modifier.width(200.dp), allowZero = true) { v -> edit { it.copy(front = v) } }
    }
    Spacer(Modifier.height(16.dp))
    Row {
        TextButton(onClick = { onOpenIdea(t.id) }) { Text("Open the idea") }
        TextButton(onClick = { removing = true }) { Text("Take it out", color = MaterialTheme.colorScheme.error) }
    }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text("Take it out of the model?") },
            text = { Text("The idea stays; only its place in this room goes.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = false
                    onDone()
                    ThoughtStore.update(t.id) { th -> th.copy(placements = th.placements.filterNot { it.id == p.id }) }
                }) { Text("Take it out") }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("Keep it") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThingPanel(uid: String, name: String, spot: Spot, owner: Boolean, onDone: () -> Unit) {
    fun edit(block: (Spot) -> Spot) = HouseStore.updateThing(uid) { th -> th.copy(spot = th.spot?.let(block)) }
    Text(name, style = MaterialTheme.typography.titleMedium)
    Note("Already in the room. New ideas are checked against it.")
    Spacer(Modifier.height(12.dp))
    if (!owner) {
        Note("${Length.text(spot.w)} wide, ${Length.text(spot.d)} deep, ${Length.text(spot.h)} tall.")
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LengthField("Wide", spot.w, Modifier.width(100.dp)) { v -> edit { it.copy(w = v) } }
        LengthField("Deep", spot.d, Modifier.width(100.dp)) { v -> edit { it.copy(d = v) } }
        LengthField("Tall", spot.h, Modifier.width(100.dp)) { v -> edit { it.copy(h = v) } }
        LengthField("Off the floor", spot.z, Modifier.width(130.dp), allowZero = true) { v -> edit { it.copy(z = v) } }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { edit { it.copy(turn = Floors.norm(it.turn - 15)) } }) { Icon(Icons.AutoMirrored.Rounded.RotateLeft, "Turn left") }
        IconButton(onClick = { edit { it.copy(turn = Floors.norm(it.turn + 15)) } }) { Icon(Icons.AutoMirrored.Rounded.RotateRight, "Turn right") }
        TextButton(onClick = { edit { it.copy(turn = Floors.norm(it.turn + 90)) } }) { Text("Quarter turn") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Zigbee router")
            Note("Plugged-in Zigbee devices that pass signals on")
        }
        Switch(checked = spot.router, onCheckedChange = { on -> edit { it.copy(router = on) } })
    }
    Spacer(Modifier.height(12.dp))
    TextButton(onClick = {
        onDone()
        HouseStore.updateThing(uid) { it.copy(spot = null) }
    }) { Text("Take it out of the model", color = MaterialTheme.colorScheme.error) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OpeningPanel(room: Room, o: Opening, owner: Boolean, onDone: () -> Unit) {
    fun edit(block: (Opening) -> Opening) = HouseStore.updateRoom(room.uid) { r ->
        r.copy(shape = r.shape.copy(openings = r.shape.openings.map { if (it.id == o.id) block(it) else it }))
    }
    val wallLength = room.shape.walls.getOrNull(o.wall)?.length ?: 0.0
    Text(o.kind.label, style = MaterialTheme.typography.titleMedium)
    Note("On wall ${o.wall + 1} (${Length.text(wallLength)}), ${Length.text(o.along)} from its corner to the middle.")
    if (!owner) return
    Spacer(Modifier.height(12.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OpeningKind.entries.forEach { k -> FilterChip(selected = o.kind == k, onClick = { edit { it.copy(kind = k, swing = if (k == OpeningKind.DOOR) it.swing else Swing.NONE) } }, label = { Text(k.label) }) }
    }
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LengthField("Wide", o.width, Modifier.width(100.dp)) { v -> edit { it.copy(width = v) } }
        LengthField("Tall", o.height, Modifier.width(100.dp)) { v -> edit { it.copy(height = v) } }
        if (o.kind == OpeningKind.WINDOW) LengthField("Sill height", o.sill, Modifier.width(120.dp), allowZero = true) { v -> edit { it.copy(sill = v) } }
        LengthField("From the corner", o.along, Modifier.width(150.dp), allowZero = true) { v -> edit { it.copy(along = v.coerceAtMost(wallLength)) } }
    }
    if (o.kind == OpeningKind.DOOR) {
        Spacer(Modifier.height(8.dp))
        SectionLabel("Which way it swings")
        Swing.entries.forEach { sw ->
            FilterChip(selected = o.swing == sw, onClick = { edit { it.copy(swing = sw) } }, label = { Text(sw.label) })
        }
    }
    Spacer(Modifier.height(12.dp))
    TextButton(onClick = {
        onDone()
        HouseStore.updateRoom(room.uid) { r -> r.copy(shape = r.shape.copy(openings = r.shape.openings.filterNot { it.id == o.id })) }
    }) { Text("Remove it", color = MaterialTheme.colorScheme.error) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FixturePanel(room: Room, f: Fixture, owner: Boolean, onDone: () -> Unit) {
    fun edit(block: (Fixture) -> Fixture) = HouseStore.updateRoom(room.uid) { r ->
        r.copy(shape = r.shape.copy(fixtures = r.shape.fixtures.map { if (it.id == f.id) block(it) else it }))
    }
    Text(f.kind.label, style = MaterialTheme.typography.titleMedium)
    if (!owner) return
    Spacer(Modifier.height(12.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FixtureKind.entries.forEach { k -> FilterChip(selected = f.kind == k, onClick = { edit { it.copy(kind = k, z = k.height) } }, label = { Text(k.label) }) }
    }
    if (f.kind != FixtureKind.LIGHT) {
        Spacer(Modifier.height(8.dp))
        LengthField("Height off the floor", f.z, Modifier.width(180.dp), allowZero = true) { v -> edit { it.copy(z = v) } }
    }
    Spacer(Modifier.height(12.dp))
    TextButton(onClick = {
        onDone()
        HouseStore.updateRoom(room.uid) { r -> r.copy(shape = r.shape.copy(fixtures = r.shape.fixtures.filterNot { it.id == f.id })) }
    }) { Text("Remove it", color = MaterialTheme.colorScheme.error) }
}

// ---- Fields ------------------------------------------------------------------------

/** A length typed the way a tape reads (5' 3", 63, 160 cm). Saves when what's typed reads as a length. */
@Composable
fun LengthField(label: String, inches: Double, modifier: Modifier = Modifier, allowZero: Boolean = false, onChange: (Double) -> Unit) {
    var text by remember(inches) { mutableStateOf(if (allowZero && inches == 0.0) "0" else Length.text(inches)) }
    val parsed = if (allowZero && text.trim() == "0") 0.0 else Length.parse(text)
    OutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v
            val n = if (allowZero && v.trim() == "0") 0.0 else Length.parse(v)
            if (n != null && n != inches) onChange(n)
        },
        label = { Text(label) },
        isError = parsed == null && text.isNotBlank(),
        singleLine = true,
        modifier = modifier,
    )
}

@Composable
private fun NumberField(label: String, value: Double, modifier: Modifier = Modifier, onChange: (Double) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toInt().toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v
            v.trim().toDoubleOrNull()?.takeIf { it > 0 && it != value }?.let(onChange)
        },
        label = { Text(label) },
        singleLine = true,
        modifier = modifier,
    )
}

// ---- Pickers and dialogs -----------------------------------------------------------

@Composable
private fun IdeaPicker(thoughts: List<Thought>, roomUid: String, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val open = thoughts.filter { it.isOpen && it.kind.physical }
        .sortedWith(compareByDescending<Thought> { it.roomUid == roomUid }.thenByDescending { it.updatedAt })
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Which idea?") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (open.isEmpty()) Note("No open house ideas yet. Capture one first.")
                open.forEach { t ->
                    TextButton(onClick = { onPick(t.id) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(t.title, style = MaterialTheme.typography.bodyLarge)
                            val placed = t.placements.size
                            Note(t.kind.label + (if (t.roomUid == roomUid) " · this room" else "") + (if (placed > 0) " · placed $placed times" else ""))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ThingPicker(things: List<Pair<String, String>>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What's already here?") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (things.isEmpty()) Note("Everything in this room is placed. Add things on the room's page first.")
                things.forEach { (uid, name) ->
                    TextButton(onClick = { onPick(uid) }, modifier = Modifier.fillMaxWidth()) { Text(name, modifier = Modifier.fillMaxWidth()) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Typing a room's size: a plain rectangle, or each wall in turn for rooms
 * with corners. The phone scan fills the same shape in later.
 */
@Composable
fun MeasureRoomDialog(room: Room, onDismiss: () -> Unit, onScan: (() -> Unit)? = null) {
    val existing = room.shape
    val wasRect = existing.outline.size == 4
    var walls by remember { mutableStateOf(!wasRect && existing.hasOutline) }
    val (lo, hi) = Geo.bounds(existing.outline)
    var width by remember { mutableStateOf(if (existing.hasOutline) Length.text(hi.x - lo.x) else "") }
    var depth by remember { mutableStateOf(if (existing.hasOutline) Length.text(hi.y - lo.y) else "") }
    var ceiling by remember { mutableStateOf(Length.text(existing.ceiling)) }
    var runs by remember {
        mutableStateOf(
            if (existing.hasOutline) existing.walls.mapIndexed { i, w ->
                val next = existing.walls[(i + 1) % existing.walls.size]
                val right = (w.b - w.a).cross(next.b - next.a) * (if (Geo.signedArea(existing.outline) > 0) 1 else -1) > 0
                Length.text(w.length) to right
            } else List(4) { "" to true }
        )
    }
    val ceil = Length.parse(ceiling)
    val result: List<Pt>? = if (walls) {
        val parsed = runs.map { (l, r) -> Length.parse(l)?.let { Walls.Run(it, r) } }
        if (parsed.any { it == null } || parsed.size < 3) null else Walls.outline(parsed.filterNotNull()).outline
    } else {
        val w = Length.parse(width)
        val d = Length.parse(depth)
        if (w == null || d == null) null else RoomShape.rectangle(w, d).outline
    }
    val gap = if (walls) runs.map { (l, r) -> Length.parse(l)?.let { Walls.Run(it, r) } }.takeIf { it.none { x -> x == null } && it.size >= 3 }
        ?.let { Walls.outline(it.filterNotNull()).gap } ?: 0.0 else 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Measure ${room.name}") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                SingleChoiceSegmentedButtonRow {
                    SegmentedButton(selected = !walls, onClick = { walls = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Rectangle") }
                    SegmentedButton(selected = walls, onClick = { walls = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Wall by wall") }
                }
                Spacer(Modifier.height(12.dp))
                if (!walls) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(width, { width = it }, label = { Text("Width") }, singleLine = true, isError = width.isNotBlank() && Length.parse(width) == null, modifier = Modifier.weight(1f))
                        OutlinedTextField(depth, { depth = it }, label = { Text("Length") }, singleLine = true, isError = depth.isNotBlank() && Length.parse(depth) == null, modifier = Modifier.weight(1f))
                    }
                } else {
                    Note("Start in a corner and go round the room, typing each wall and which way you turn at its end.")
                    runs.forEachIndexed { i, (len, right) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(len, { v -> runs = runs.toMutableList().also { it[i] = v to right } },
                                label = { Text("Wall ${i + 1}") }, singleLine = true, isError = len.isNotBlank() && Length.parse(len) == null,
                                modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            TextButton(onClick = { runs = runs.toMutableList().also { it[i] = len to !right } }) { Text(if (right) "then right" else "then left") }
                        }
                    }
                    Row {
                        TextButton(onClick = { runs = runs + ("" to true) }) { Text("Add a wall") }
                        if (runs.size > 3) TextButton(onClick = { runs = runs.dropLast(1) }) { Text("Remove the last") }
                    }
                    if (gap > 3) Note("These walls miss the starting corner by ${Length.text(gap)}. The last wall closes the gap; a tape check would help.")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(ceiling, { ceiling = it }, label = { Text("Ceiling height") }, singleLine = true, isError = ceil == null, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Note("Type 12' 6\", 150, or 381 cm. Doors, windows and outlets go on in the model.")
                onScan?.let {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = it) { Text("Scan it with the camera instead") }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = result != null && ceil != null && Geo.area(result) > 144, onClick = {
                val pts = result ?: return@TextButton
                HouseStore.updateRoom(room.uid) { r ->
                    r.copy(shape = r.shape.withOutline(pts).copy(ceiling = ceil ?: 96.0, measured = if (r.shape.measured == Measured.SCANNED) Measured.TAPED else Measured.TYPED))
                }
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Lines this room up with another on the same floor by a doorway they share. */
@Composable
private fun JoinRoomDialog(room: Room, allRooms: List<Room>, onDismiss: () -> Unit) {
    val others = allRooms.filter { it.deletedAt == 0L && it.uid != room.uid && it.measured && it.floor.equals(room.floor, ignoreCase = true) }
    val myDoors = room.shape.openings.filter { it.kind != OpeningKind.WINDOW }
    var mine by remember { mutableStateOf(myDoors.firstOrNull()) }
    var other by remember { mutableStateOf(others.firstOrNull()) }
    var theirs by remember(other) { mutableStateOf(other?.shape?.openings?.firstOrNull { it.kind != OpeningKind.WINDOW }) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Line up ${room.name}") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                when {
                    others.isEmpty() -> Note("No other measured room on ${room.floor.ifBlank { "this floor" }} yet. Measure the next room first.")
                    myDoors.isEmpty() -> Note("Add the door or doorway between the rooms first, then line them up by it.")
                    else -> {
                        SectionLabel("The doorway in ${room.name}")
                        myDoors.forEach { o -> FilterChip(selected = mine == o, onClick = { mine = o }, label = { Text("${o.kind.label} on wall ${o.wall + 1}") }) }
                        Spacer(Modifier.height(8.dp))
                        SectionLabel("The room on the other side")
                        others.forEach { r -> FilterChip(selected = other?.uid == r.uid, onClick = { other = r }, label = { Text(r.name) }) }
                        other?.let { r ->
                            val doors = r.shape.openings.filter { it.kind != OpeningKind.WINDOW }
                            Spacer(Modifier.height(8.dp))
                            SectionLabel("Its side of the doorway")
                            if (doors.isEmpty()) Note("${r.name} has no door or doorway marked yet.")
                            doors.forEach { o -> FilterChip(selected = theirs == o, onClick = { theirs = o }, label = { Text("${o.kind.label} on wall ${o.wall + 1}") }) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val ok = mine != null && other != null && theirs != null
            TextButton(enabled = ok, onClick = {
                val fixed = other ?: return@TextButton
                val moved = Floors.join(fixed.shape, theirs!!, room.shape, mine!!) ?: return@TextButton
                HouseStore.updateRoom(room.uid) { it.copy(shape = it.shape.copy(origin = moved.origin, turn = moved.turn)) }
                onDismiss()
            }) { Text("Line them up") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Shows a small read-only plan of the room; tapping it opens the full model. */
@Composable
fun RoomModelPreview(room: Room, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val thoughts by ThoughtStore.thoughts.collectAsState()
    val allThings by HouseStore.allThings.collectAsState()
    val allRooms by HouseStore.allRooms.collectAsState()
    val local = room.shape.copy(origin = Pt.ZERO, turn = 0.0)
    val placed = Model.placedIn(room.uid, thoughts).map { (t, p) ->
        val checks = Checks.run(p, Model.scene(room, t, p, thoughts, allThings, allRooms))
        ModelPlaced(t.id, t.title, room.uid, p, Model.current(p, checks).call)
    }
    val things = allThings.filter { it.deletedAt == 0L && it.roomUid == room.uid }.mapNotNull { th -> th.spot?.let { ModelThing(th.uid, th.name, room.uid, it) } }
    val state = remember { ModelViewState() }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
        ModelView(
            rooms = listOf(ModelRoom(room.uid, room.name, local)),
            things = things,
            placed = placed,
            mode = ViewMode.PLAN,
            selected = null,
            state = state,
            showLengths = false,
            modifier = Modifier.fillMaxSize(),
            onTap = { _, _ -> onOpen() },
        )
    }
}

/** The color that goes with a verdict, for lists. */
fun callColor(call: Call): Color = when (call) {
    Call.YES -> OrbitColors.green
    Call.MAYBE -> OrbitColors.amber
    Call.NO -> OrbitColors.danger
}

