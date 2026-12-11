package com.jondude1.orbit.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.jondude1.orbit.data.Household
import com.jondude1.orbit.data.HouseStore
import com.jondude1.orbit.data.HouseSystem
import com.jondude1.orbit.data.Media
import com.jondude1.orbit.data.PhotoStore
import com.jondude1.orbit.data.Season
import com.jondude1.orbit.data.Thing
import com.jondude1.orbit.data.Thought
import com.jondude1.orbit.data.ThoughtStore

// ---- Room page -------------------------------------------------------------------

/**
 * Everything about one room: its open ideas, the things in it, upkeep, past
 * projects with how they ended, and the photos from all of them.
 */
@Composable
fun RoomPage(
    uid: String,
    onOpen: (Long) -> Unit,
    onBack: (() -> Unit)?,
    onGone: () -> Unit,
    modifier: Modifier = Modifier.fillMaxSize(),
) {
    val allRooms by HouseStore.allRooms.collectAsState()
    val allThings by HouseStore.allThings.collectAsState()
    val thoughts by ThoughtStore.thoughts.collectAsState()
    val me by Household.me.collectAsState()
    val room = allRooms.firstOrNull { it.uid == uid && it.deletedAt == 0L }
    // Removed here or on another device: go back to the list.
    LaunchedEffect(room == null) { if (room == null) onGone() }
    if (room == null) return

    val things = remember(allThings, uid) { HouseStore.liveThings(allThings).filter { it.roomUid == uid } }
    val ideas = remember(thoughts, uid) { thoughts.filter { it.roomUid == uid } }
    var editing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var thingOpen by remember { mutableStateOf<Thing?>(null) }
    var addingThing by remember { mutableStateOf(false) }
    var notes by remember(uid) { mutableStateOf(room.notes) }
    var modelOpen by remember { mutableStateOf(false) }
    var measuring by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    val arOk = com.jondude1.orbit.ar.rememberArSupported()

    LazyColumn(modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Spacer(Modifier.height(16.dp))
            PageTitle(room.name, room.floor, onBack) {
                if (!me.guest && !room.fromHomeAssistant) {
                    IconButton(onClick = { editing = true }) { Icon(Icons.Rounded.Edit, "Rename") }
                }
            }
            if (room.fromHomeAssistant) Note("From Home Assistant. Its name and floor follow Home Assistant.")
            Spacer(Modifier.height(12.dp))
            if (me.guest) {
                if (room.notes.isNotBlank()) Text(room.notes, style = MaterialTheme.typography.bodyMedium)
            } else {
                OutlinedTextField(
                    value = notes,
                    onValueChange = { v -> notes = v; HouseStore.updateRoom(uid) { it.copy(notes = v) } },
                    label = { Text("Notes about this room") },
                    placeholder = { Text("Paint colour, measurements, what's behind the wall") },
                    minLines = 2,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(16.dp))
            SectionLabel("The model")
            if (room.measured) {
                val placedCount = thoughts.sumOf { t -> if (t.isOpen) t.placements.count { it.roomUid == uid } else 0 }
                RoomModelPreview(room, Modifier.fillMaxWidth().height(220.dp)) { modelOpen = true }
                Spacer(Modifier.height(4.dp))
                Note(
                    "${com.jondude1.orbit.house.Length.sqft(room.shape.area)} · " +
                        (if (placedCount == 1) "1 idea placed" else "$placedCount ideas placed")
                )
                TextButton(onClick = { modelOpen = true }) { Text("Open the model") }
            } else if (me.guest) {
                Note("Not measured yet.")
            } else {
                Note("Measure the room to place ideas in it and see whether they fit.")
                Row {
                    if (arOk) TextButton(onClick = { scanning = true }) { Text("Scan it with the camera") }
                    TextButton(onClick = { measuring = true }) { Text(if (arOk) "Type in its size" else "Measure this room") }
                }
            }
            Spacer(Modifier.height(16.dp))
            SectionLabel("Add an idea for this room")
            CaptureBox(minLines = 2, roomUid = uid, physicalOnly = true, onSaved = {})
        }
        ideaSections(ideas, onOpen)
        item {
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Things in this room", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (!me.guest) {
                    TextButton(onClick = { addingThing = true }) {
                        Icon(Icons.Rounded.Add, null)
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            }
            if (things.isEmpty()) Note("Appliances, lights, sensors, furniture worth remembering.")
        }
        items(things, key = { "thing:${it.uid}" }) { t -> ThingRow(t, showRoom = false) { thingOpen = t } }
        photoSection(ideas, onOpen)
        if (!me.guest && !room.fromHomeAssistant) {
            item {
                Spacer(Modifier.height(24.dp))
                TextButton(onClick = { removing = true }) {
                    Text("Remove this room", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }

    if (modelOpen) RoomModelDialog(uid, onOpenIdea = { id -> modelOpen = false; onOpen(id) }, onDismiss = { modelOpen = false })
    if (measuring) MeasureRoomDialog(room, onDismiss = { measuring = false }, onScan = if (arOk) ({ measuring = false; scanning = true }) else null)
    if (scanning) RoomScanDialog(room, onDismiss = { scanning = false })
    if (editing) {
        RoomDialog("Rename room", room.name, room.floor, onDismiss = { editing = false }) { name, floor ->
            editing = false
            HouseStore.updateRoom(uid) { it.copy(name = name.trim(), floor = floor.trim()) }
        }
    }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text("Remove ${room.name}?") },
            text = { Text("Its ideas and things stay in Orbit, just without a room. This removes it from every device.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = false
                    HouseStore.deleteRoom(uid)
                    ideas.filter { it.roomUid == uid }.forEach { t -> ThoughtStore.update(t.id) { it.copy(roomUid = "") } }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("Keep it") } },
        )
    }
    if (addingThing) ThingDialog(null, defaultRoom = uid, defaultSystem = "", readOnly = false) { addingThing = false }
    thingOpen?.let { t -> ThingDialog(t, t.roomUid, t.system, readOnly = me.guest) { thingOpen = null } }
}

// ---- System page -----------------------------------------------------------------

/** One system across the whole house: heating, plumbing, solar and so on. */
@Composable
fun SystemPage(
    system: HouseSystem,
    onOpen: (Long) -> Unit,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier.fillMaxSize(),
) {
    val allThings by HouseStore.allThings.collectAsState()
    val thoughts by ThoughtStore.thoughts.collectAsState()
    val me by Household.me.collectAsState()
    val things = remember(allThings, system) { HouseStore.liveThings(allThings).filter { it.system == system.name } }
    val ideas = remember(thoughts, system) { thoughts.filter { it.system == system.name } }
    var thingOpen by remember { mutableStateOf<Thing?>(null) }
    var addingThing by remember { mutableStateOf(false) }

    LazyColumn(modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Spacer(Modifier.height(16.dp))
            PageTitle(system.label, "", onBack) {}
            Spacer(Modifier.height(12.dp))
            SectionLabel("Add an idea for ${system.label.lowercase()}")
            CaptureBox(minLines = 2, system = system.name, physicalOnly = true, onSaved = {})
        }
        ideaSections(ideas, onOpen)
        item {
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Equipment", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (!me.guest) {
                    TextButton(onClick = { addingThing = true }) {
                        Icon(Icons.Rounded.Add, null)
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            }
            if (things.isEmpty()) Note("The furnace, the water heater, the panel, the inverter: whatever this system runs on.")
        }
        items(things, key = { "thing:${it.uid}" }) { t -> ThingRow(t, showRoom = true) { thingOpen = t } }
        photoSection(ideas, onOpen)
        item { Spacer(Modifier.height(32.dp)) }
    }

    if (addingThing) ThingDialog(null, defaultRoom = "", defaultSystem = system.name, readOnly = false) { addingThing = false }
    thingOpen?.let { t -> ThingDialog(t, t.roomUid, t.system, readOnly = me.guest) { thingOpen = null } }
}

// ---- Shared parts ----------------------------------------------------------------

@Composable
private fun PageTitle(title: String, subtitle: String, onBack: (() -> Unit)?, actions: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to the house") }
            Spacer(Modifier.width(4.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            if (subtitle.isNotBlank()) Note(subtitle)
        }
        actions()
    }
}

/** Open ideas, then upkeep, then past projects with how each one ended. */
private fun LazyListScope.ideaSections(ideas: List<Thought>, onOpen: (Long) -> Unit) {
    val open = ideas.filter { it.isOpen && !it.repeats && it.season == Season.NONE }.sortedByDescending { it.updatedAt }
    val upkeep = ideas.filter { it.isOpen && (it.repeats || it.season != Season.NONE) }.sortedBy { it.surfaceAt }
    val past = ideas.filter { !it.isOpen }.sortedByDescending { it.restedAt }
    item {
        Spacer(Modifier.height(20.dp))
        Text("Open ideas", style = MaterialTheme.typography.titleLarge)
        if (open.isEmpty()) Note("Nothing open here yet.")
    }
    items(open, key = { "idea:${it.id}" }) { t -> IdeaRow(t) { onOpen(t.id) } }
    if (upkeep.isNotEmpty()) {
        item {
            Spacer(Modifier.height(20.dp))
            Text("Upkeep", style = MaterialTheme.typography.titleLarge)
        }
        items(upkeep, key = { "upkeep:${it.id}" }) { t -> UpkeepRow(t) { onOpen(t.id) } }
    }
    if (past.isNotEmpty()) {
        item {
            Spacer(Modifier.height(20.dp))
            Text("Past projects", style = MaterialTheme.typography.titleLarge)
        }
        items(past, key = { "past:${it.id}" }) { t -> IdeaRow(t) { onOpen(t.id) } }
    }
}

/** Every photo from these ideas, newest first; a tap opens its idea. */
private fun LazyListScope.photoSection(ideas: List<Thought>, onOpen: (Long) -> Unit) {
    val photos: List<Pair<Long, Media>> = ideas.flatMap { t -> t.photos.map { t.id to it } }.sortedByDescending { it.second.createdAt }
    if (photos.isEmpty()) return
    item {
        Spacer(Modifier.height(20.dp))
        Text("Photos", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(photos, key = { it.second.fileName }) { (id, m) ->
                AsyncImage(
                    model = PhotoStore.file(m),
                    contentDescription = "Photo from an idea",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(112.dp).clip(RoundedCornerShape(12.dp)).clickable { onOpen(id) },
                )
            }
        }
    }
}

@Composable
private fun ThingRow(t: Thing, showRoom: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Text(t.name, style = MaterialTheme.typography.bodyLarge)
        val bits = buildList {
            listOf(t.maker, t.model).filter { it.isNotBlank() }.joinToString(" ").takeIf { it.isNotBlank() }?.let { add(it) }
            HouseSystem.from(t.system)?.let { add(it.label) }
            if (showRoom) HouseStore.room(t.roomUid)?.let { add(it.name) }
            if (t.fromHomeAssistant) add("from Home Assistant")
        }
        if (bits.isNotEmpty()) Note(bits.joinToString(" · "))
    }
}

/** Add or edit a thing. Things read from Home Assistant keep its name and model; notes, room and system are yours. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThingDialog(thing: Thing?, defaultRoom: String, defaultSystem: String, readOnly: Boolean, onDismiss: () -> Unit) {
    val rooms = HouseStore.liveRooms()
    var name by remember { mutableStateOf(thing?.name ?: "") }
    var maker by remember { mutableStateOf(thing?.maker ?: "") }
    var model by remember { mutableStateOf(thing?.model ?: "") }
    var notes by remember { mutableStateOf(thing?.notes ?: "") }
    var roomUid by remember { mutableStateOf(thing?.roomUid ?: defaultRoom) }
    var system by remember { mutableStateOf(thing?.system ?: defaultSystem) }
    var picking by remember { mutableStateOf(false) }
    val fixedName = readOnly || thing?.fromHomeAssistant == true

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (thing == null) "Add a thing" else thing.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, enabled = !fixedName)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(maker, { maker = it }, label = { Text("Maker") }, singleLine = true, enabled = !fixedName, modifier = Modifier.weight(1f))
                    OutlinedTextField(model, { model = it }, label = { Text("Model") }, singleLine = true, enabled = !fixedName, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(
                    notes, { notes = it }, label = { Text("Notes") }, minLines = 2, enabled = !readOnly,
                    placeholder = { Text("Filter size, when it was serviced, where the manual is") },
                )
                Box {
                    OutlinedButton(enabled = !readOnly, onClick = { picking = true }) {
                        Text(rooms.firstOrNull { it.uid == roomUid }?.label() ?: "No room")
                    }
                    DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                        DropdownMenuItem(text = { Text("No room") }, onClick = { roomUid = ""; picking = false })
                        rooms.forEach { r -> DropdownMenuItem(text = { Text(r.label()) }, onClick = { roomUid = r.uid; picking = false }) }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HouseSystem.entries.forEach { s ->
                        FilterChip(
                            selected = system == s.name,
                            enabled = !readOnly,
                            onClick = { system = if (system == s.name) "" else s.name },
                            label = { Text(s.label) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (!readOnly) {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    if (thing == null) {
                        val t = HouseStore.addThing(name, roomUid, system)
                        HouseStore.updateThing(t.uid) { it.copy(maker = maker.trim(), model = model.trim(), notes = notes.trim()) }
                    } else {
                        HouseStore.updateThing(thing.uid) {
                            it.copy(
                                name = if (fixedName) it.name else name.trim(),
                                maker = if (fixedName) it.maker else maker.trim(),
                                model = if (fixedName) it.model else model.trim(),
                                notes = notes.trim(),
                                roomUid = roomUid,
                                system = system,
                            )
                        }
                    }
                    onDismiss()
                }) { Text("Save") }
            } else {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = {
            if (!readOnly) {
                Row {
                    if (thing != null && !thing.fromHomeAssistant) {
                        TextButton(onClick = { HouseStore.deleteThing(thing.uid); onDismiss() }) {
                            Text("Remove", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                }
            }
        },
    )
}
