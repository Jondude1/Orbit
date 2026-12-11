package com.jondude1.orbit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.jondude1.orbit.data.Household
import com.jondude1.orbit.data.HouseStore
import com.jondude1.orbit.data.HouseSystem
import com.jondude1.orbit.data.Money
import com.jondude1.orbit.data.Orbit
import com.jondude1.orbit.data.Room
import com.jondude1.orbit.data.ShopItem
import com.jondude1.orbit.data.Shopping
import com.jondude1.orbit.data.Thought
import com.jondude1.orbit.data.ThoughtStore
import com.jondude1.orbit.sync.SyncEngine
import com.jondude1.orbit.sync.SyncScheduler
import kotlinx.coroutines.launch

/** Which page of the house is open: a room, a system, or the overview. */
private sealed interface HousePage {
    data class RoomPage(val uid: String) : HousePage
    data class SystemPage(val system: HouseSystem) : HousePage
}

private fun encode(p: HousePage?): String = when (p) {
    is HousePage.RoomPage -> "room:${p.uid}"
    is HousePage.SystemPage -> "system:${p.system.name}"
    null -> ""
}

private fun decode(s: String): HousePage? = when {
    s.startsWith("room:") -> HousePage.RoomPage(s.removePrefix("room:"))
    s.startsWith("system:") -> HouseSystem.from(s.removePrefix("system:"))?.let { HousePage.SystemPage(it) }
    else -> null
}

/**
 * The house side: rooms and systems, each with its own page, plus what to
 * buy and the upkeep that comes round. On the tablet the list and the open
 * page sit side by side.
 */
@Composable
fun HouseScreen(onOpen: (Long) -> Unit) {
    var pageKey by rememberSaveable { mutableStateOf("") }
    val page = decode(pageKey)
    val open: (HousePage?) -> Unit = { pageKey = encode(it) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 760.dp) {
            Row(Modifier.fillMaxSize()) {
                HouseOverview(
                    selected = page,
                    onPick = open,
                    onOpen = onOpen,
                    withShopping = false,
                    modifier = Modifier.width(340.dp).fillMaxHeight(),
                )
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val right = Modifier.weight(1f).fillMaxHeight()
                when (page) {
                    is HousePage.RoomPage -> RoomPage(page.uid, onOpen, onBack = null, onGone = { open(null) }, modifier = right)
                    is HousePage.SystemPage -> SystemPage(page.system, onOpen, onBack = null, modifier = right)
                    null -> ShoppingAndUpkeep(onOpen, right)
                }
            }
        } else {
            if (page != null) BackHandler { open(null) }
            when (page) {
                is HousePage.RoomPage -> RoomPage(page.uid, onOpen, onBack = { open(null) }, onGone = { open(null) })
                is HousePage.SystemPage -> SystemPage(page.system, onOpen, onBack = { open(null) })
                null -> HouseOverview(selected = null, onPick = open, onOpen = onOpen, withShopping = true, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

// ---- Overview ------------------------------------------------------------------

@Composable
private fun HouseOverview(
    selected: HousePage?,
    onPick: (HousePage?) -> Unit,
    onOpen: (Long) -> Unit,
    withShopping: Boolean,
    modifier: Modifier,
) {
    val allRooms by HouseStore.allRooms.collectAsState()
    val allThings by HouseStore.allThings.collectAsState()
    val thoughts by ThoughtStore.thoughts.collectAsState()
    val me by Household.me.collectAsState()
    val rooms = remember(allRooms) { HouseStore.liveRooms(allRooms) }
    val things = remember(allThings) { HouseStore.liveThings(allThings) }
    val physical = remember(thoughts) { thoughts.filter { it.kind.physical } }
    val roomless = remember(physical, rooms) {
        val live = rooms.map { it.uid }.toSet()
        physical.filter { it.isOpen && it.roomUid !in live }.sortedByDescending { it.updatedAt }
    }
    var adding by remember { mutableStateOf(false) }
    var showAllRoomless by rememberSaveable { mutableStateOf(false) }
    var haNote by remember { mutableStateOf<String?>(null) }
    var haBusy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LazyColumn(modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Spacer(Modifier.height(24.dp))
            Text("House", style = MaterialTheme.typography.headlineMedium)
            SyncLine()
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Rooms", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (!me.guest) {
                    TextButton(onClick = { adding = true }) {
                        Icon(Icons.Rounded.Add, null)
                        Spacer(Modifier.width(4.dp))
                        Text("Add room")
                    }
                }
            }
            if (!me.guest) {
                TextButton(
                    enabled = !haBusy,
                    onClick = {
                        haBusy = true
                        haNote = "Reading Home Assistant through Nexus…"
                        scope.launch {
                            haNote = SyncScheduler.homeAssistant()
                            haBusy = false
                        }
                    },
                ) { Text("Read rooms and devices from Home Assistant") }
                haNote?.let { Note(it) }
            }
            if (rooms.isEmpty()) {
                Note(
                    if (me.guest) "No rooms yet. They show up here once Jon adds them."
                    else "No rooms yet. Add one, or read them from Home Assistant. Orbit only reads from it and never changes anything there."
                )
            }
        }
        val byFloor = rooms.groupBy { it.floor }
        val showFloors = byFloor.keys.any { it.isNotBlank() }
        byFloor.forEach { (floor, list) ->
            if (showFloors) item(key = "floor:$floor") { SectionLabel(floor.ifBlank { "Other" }, Modifier.padding(top = 12.dp)) }
            val measured = list.filter { it.measured }
            if (measured.isNotEmpty()) {
                item(key = "plan:$floor") {
                    FloorPlanCard(measured, thoughts, things) { uid -> onPick(HousePage.RoomPage(uid)) }
                }
            }
            items(list, key = { "room:${it.uid}" }) { r ->
                val ideas = physical.count { it.roomUid == r.uid && it.isOpen }
                val count = things.count { it.roomUid == r.uid }
                PageRow(
                    title = r.name,
                    detail = counts(ideas, count),
                    selected = selected == HousePage.RoomPage(r.uid),
                    onClick = { onPick(HousePage.RoomPage(r.uid)) },
                )
            }
        }
        item {
            Spacer(Modifier.height(20.dp))
            Text("Systems", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
        }
        items(HouseSystem.entries, key = { "system:${it.name}" }) { sys ->
            val ideas = physical.count { it.system == sys.name && it.isOpen }
            val count = things.count { it.system == sys.name }
            PageRow(
                title = sys.label,
                detail = counts(ideas, count),
                selected = selected == HousePage.SystemPage(sys),
                onClick = { onPick(HousePage.SystemPage(sys)) },
            )
        }
        if (roomless.isNotEmpty()) {
            item {
                Spacer(Modifier.height(20.dp))
                Text("Not in a room yet", style = MaterialTheme.typography.titleLarge)
                Note("Open a card and pick its room to file it.")
                Spacer(Modifier.height(4.dp))
            }
            val shown = if (showAllRoomless) roomless else roomless.take(5)
            items(shown, key = { "loose:${it.id}" }) { t -> IdeaRow(t) { onOpen(t.id) } }
            if (roomless.size > shown.size) {
                item { TextButton(onClick = { showAllRoomless = true }) { Text("Show all ${roomless.size}") } }
            }
        }
        if (withShopping) shoppingAndUpkeepItems(thoughts, onOpen)
        item { Spacer(Modifier.height(32.dp)) }
    }

    if (adding) {
        RoomDialog(
            title = "Add a room",
            initialName = "",
            initialFloor = "",
            onDismiss = { adding = false },
            onSave = { name, floor ->
                adding = false
                val r = HouseStore.addRoom(name, floor)
                onPick(HousePage.RoomPage(r.uid))
            },
        )
    }
}

private fun counts(ideas: Int, things: Int): String = buildList {
    if (ideas > 0) add(if (ideas == 1) "1 open idea" else "$ideas open ideas")
    if (things > 0) add(if (things == 1) "1 thing" else "$things things")
}.joinToString(" · ").ifEmpty { "Nothing yet" }

@Composable
private fun PageRow(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Note(detail)
        }
    }
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

/** An idea in a list, with who added it when it wasn't Jon. */
@Composable
fun IdeaRow(t: Thought, onClick: () -> Unit) {
    Column {
        ThoughtRow(t, onClick = onClick)
        if (t.author.isNotBlank()) Note("added by ${t.author}", Modifier.padding(start = 8.dp, top = 2.dp, bottom = 4.dp))
    }
}

/** When this device last synced, and a way to sync now. */
@Composable
fun SyncLine() {
    val status by SyncEngine.status.collectAsState()
    val scope = rememberCoroutineScope()
    val error = status.error
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            when {
                status.running -> "Syncing…"
                error != null -> error
                status.lastOkAt > 0 -> "Synced ${Orbit.agoText(status.lastOkAt)}" +
                    if (status.photosWaiting > 0) " · ${status.photosWaiting} photos still coming" else ""
                else -> "Not synced with Nexus yet"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(enabled = !status.running, onClick = { scope.launch { SyncScheduler.now() } }) {
            Icon(Icons.Rounded.Sync, null)
            Spacer(Modifier.width(4.dp))
            Text("Sync now")
        }
    }
}

// ---- Shopping list and upkeep (from release 2) --------------------------------------

@Composable
private fun ShoppingAndUpkeep(onOpen: (Long) -> Unit, modifier: Modifier) {
    val all by ThoughtStore.thoughts.collectAsState()
    LazyColumn(modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item { Spacer(Modifier.height(8.dp)) }
        shoppingAndUpkeepItems(all, onOpen)
        item { Spacer(Modifier.height(32.dp)) }
    }
}

private fun LazyListScope.shoppingAndUpkeepItems(all: List<Thought>, onOpen: (Long) -> Unit) {
    val groups = Shopping.list(all)
    val upkeep = Shopping.upkeep(all)
    val total = Shopping.totalCents(groups)
    item {
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Shopping list", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (total > 0) {
                Text("about ${Money.text(total)}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        Note(
            if (groups.isEmpty()) "Nothing to buy. Parts you don't own yet on open House, Build, Fix and Gear ideas show up here."
            else "Tick a part once you have it. Prices are the estimates on each card."
        )
    }
    groups.forEach { g ->
        item(key = "store:${g.store.lowercase()}") {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                SectionLabel(g.store.ifBlank { "Anywhere" }, Modifier.weight(1f))
                if (g.totalCents > 0) {
                    Note(
                        Money.text(g.totalCents) + if (g.unpriced > 0) " + ${g.unpriced} unpriced" else "",
                        Modifier.padding(bottom = 8.dp),
                    )
                }
            }
        }
        items(g.items, key = { "part:${it.part.id}" }) { item -> ShopRow(item, onOpen) }
    }
    item {
        Spacer(Modifier.height(28.dp))
        Text("Upkeep and seasons", style = MaterialTheme.typography.titleLarge)
        Note(
            if (upkeep.isEmpty()) "Set \"Best time of year\" or \"Does it come round again\" on a card and it shows up here."
            else "These come back in review when they're due."
        )
        Spacer(Modifier.height(8.dp))
    }
    items(upkeep, key = { "upkeep:${it.id}" }) { t -> UpkeepRow(t) { onOpen(t.id) } }
}

@Composable
fun UpkeepRow(t: Thought, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Text(t.title, style = MaterialTheme.typography.bodyLarge)
        Note(
            buildList {
                add("due ${Orbit.whenText(t.surfaceAt)}")
                if (t.lastDoneAt > 0) add("last done ${Orbit.agoText(t.lastDoneAt)}")
                HouseStore.room(t.roomUid)?.let { add(it.name) }
                if (t.place.isNotBlank()) add(t.place)
            }.joinToString(" · ")
        )
    }
}

@Composable
private fun ShopRow(item: ShopItem, onOpen: (Long) -> Unit) {
    val p = item.part
    val guest = Household.isGuest
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.widthIn(max = 720.dp)) {
        Checkbox(checked = false, enabled = !guest, onCheckedChange = {
            ThoughtStore.update(item.thoughtId) { t ->
                t.copy(parts = t.parts.map { if (it.id == p.id) it.copy(owned = true) else it })
            }
        })
        Column(Modifier.weight(1f).clickable { onOpen(item.thoughtId) }.padding(vertical = 6.dp)) {
            Text(if (p.quantity > 1) "${p.name} × ${p.quantity}" else p.name, style = MaterialTheme.typography.bodyLarge)
            Note("for ${item.thoughtTitle}")
        }
        p.costCents?.let {
            Text(Money.text(p.toBuyCents), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// ---- Dialogs -----------------------------------------------------------------

@Composable
fun RoomDialog(
    title: String,
    initialName: String,
    initialFloor: String,
    onDismiss: () -> Unit,
    onSave: (name: String, floor: String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var floor by remember { mutableStateOf(initialFloor) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                OutlinedTextField(
                    value = floor, onValueChange = { floor = it }, label = { Text("Floor (optional)") }, singleLine = true,
                    placeholder = { Text("e.g. Ground, Upstairs, Basement") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name, floor) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A room's name with its floor, for pickers and page titles. */
fun Room.label(): String = if (floor.isBlank()) name else "$name · $floor"


/** The measured rooms of one floor, laid out where they've been lined up. Tapping a room opens it. */
@Composable
private fun FloorPlanCard(
    rooms: List<com.jondude1.orbit.data.Room>,
    thoughts: List<com.jondude1.orbit.data.Thought>,
    things: List<com.jondude1.orbit.data.Thing>,
    onRoom: (String) -> Unit,
) {
    val state = remember { ModelViewState() }
    val modelRooms = rooms.map { ModelRoom(it.uid, it.name, it.shape) }
    val placed = rooms.flatMap { r ->
        com.jondude1.orbit.house.Model.placedIn(r.uid, thoughts).map { (t, p) -> ModelPlaced(t.id, t.title, r.uid, p, p.verdict?.call) }
    }
    val spots = things.mapNotNull { th ->
        val s = th.spot ?: return@mapNotNull null
        if (rooms.none { it.uid == th.roomUid }) null else ModelThing(th.uid, th.name, th.roomUid, s)
    }
    Box(
        Modifier.fillMaxWidth().height(if (rooms.size > 1) 260.dp else 180.dp).padding(vertical = 4.dp)
            .clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        ModelView(
            rooms = modelRooms,
            things = spots,
            placed = placed,
            mode = ViewMode.PLAN,
            selected = null,
            state = state,
            showLengths = false,
            modifier = Modifier.fillMaxSize(),
            onTap = { _, hit ->
                when (hit) {
                    is Pick.RoomAt -> onRoom(hit.uid)
                    is Pick.Idea -> placed.firstOrNull { it.thoughtId == hit.thoughtId }?.let { onRoom(it.roomUid) }
                    is Pick.ThingAt -> spots.firstOrNull { it.uid == hit.uid }?.let { onRoom(it.roomUid) }
                    is Pick.Door -> onRoom(hit.roomUid)
                    is Pick.Fixture -> onRoom(hit.roomUid)
                    null -> Unit
                }
            },
        )
    }
}
