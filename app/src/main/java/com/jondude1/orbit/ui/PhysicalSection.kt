package com.jondude1.orbit.ui

import com.jondude1.orbit.data.Household
import com.jondude1.orbit.house.Checks
import com.jondude1.orbit.house.Geo
import com.jondude1.orbit.house.Model
import com.jondude1.orbit.house.Placed
import com.jondude1.orbit.house.Pt
import com.jondude1.orbit.house.Snap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.jondude1.orbit.data.HouseStore
import com.jondude1.orbit.data.HouseSystem
import com.jondude1.orbit.data.Media
import com.jondude1.orbit.data.Money
import com.jondude1.orbit.data.Orbit
import com.jondude1.orbit.data.Part
import com.jondude1.orbit.data.PhotoStore
import com.jondude1.orbit.data.Season
import com.jondude1.orbit.data.Size
import com.jondude1.orbit.data.Step
import com.jondude1.orbit.data.Thought
import com.jondude1.orbit.data.ThoughtStore
import kotlinx.coroutines.launch
import java.io.File

/** The physical side of a card: where it goes, photos, parts and cost, and steps. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhysicalSection(t: Thought) {
    val id = t.id
    var place by remember(id) { mutableStateOf(t.place) }

    SectionLabel("How big is it")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Size.entries.forEach { s ->
            FilterChip(
                selected = t.size == s,
                onClick = { ThoughtStore.update(id) { it.copy(size = s) } },
                label = { Text(s.label) },
            )
        }
    }

    Spacer(Modifier.height(16.dp))
    RoomAndSystem(t)

    InTheModel(t)

    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = place,
        onValueChange = { v -> place = v; ThoughtStore.update(id) { it.copy(place = v) } },
        label = { Text("Where exactly") },
        placeholder = { Text("e.g. by the window, left of the TV") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )

    Spacer(Modifier.height(20.dp))
    PhotoStrip(t)

    Spacer(Modifier.height(20.dp))
    AiPlan(t)

    Spacer(Modifier.height(20.dp))
    PartsList(t)

    Spacer(Modifier.height(20.dp))
    StepsList(t)

    Spacer(Modifier.height(20.dp))
    Timing(t)
}

// ---- Room and system -----------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomAndSystem(t: Thought) {
    val all by HouseStore.allRooms.collectAsState()
    val rooms = remember(all) { HouseStore.liveRooms(all) }
    var picking by remember { mutableStateOf(false) }
    val current = rooms.firstOrNull { it.uid == t.roomUid }

    SectionLabel("Room")
    Box {
        OutlinedButton(onClick = { picking = true }) {
            Text(current?.name ?: if (rooms.isEmpty()) "No rooms yet" else "Pick a room")
        }
        DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
            DropdownMenuItem(text = { Text("No room") }, onClick = {
                picking = false
                ThoughtStore.update(t.id) { it.copy(roomUid = "") }
            })
            rooms.forEach { r ->
                DropdownMenuItem(
                    text = { Text(if (r.floor.isBlank()) r.name else "${r.name} · ${r.floor}") },
                    onClick = {
                        picking = false
                        ThoughtStore.update(t.id) { it.copy(roomUid = r.uid) }
                    },
                )
            }
        }
    }
    if (rooms.isEmpty()) {
        Text(
            "Add rooms on the House page, or read them from Home Assistant.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Spacer(Modifier.height(12.dp))
    SectionLabel("Part of a system")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HouseSystem.entries.forEach { sys ->
            FilterChip(
                selected = t.system == sys.name,
                onClick = { ThoughtStore.update(t.id) { it.copy(system = if (it.system == sys.name) "" else sys.name) } },
                label = { Text(sys.label) },
            )
        }
    }
}

// ---- Season and upkeep ---------------------------------------------------------

private val REPEAT_CHOICES = listOf(0 to "Once", 30 to "Monthly", 90 to "Every 3 months", 180 to "Twice a year", 365 to "Yearly")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Timing(t: Thought) {
    SectionLabel("Best time of year")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Season.entries.forEach { s ->
            FilterChip(
                selected = t.season == s,
                onClick = { ThoughtStore.setSeason(t.id, s) },
                label = { Text(s.label) },
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    SectionLabel("Does it come round again")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        REPEAT_CHOICES.forEach { (days, label) ->
            FilterChip(
                selected = t.repeatDays == days,
                onClick = { ThoughtStore.setRepeat(t.id, days) },
                label = { Text(label) },
            )
        }
    }
    val note = when {
        t.repeats && t.lastDoneAt > 0 -> "Last done ${Orbit.agoText(t.lastDoneAt)}. Marking it done brings it back next time it's due."
        t.repeats -> "Marking it done brings it back next time it's due, steps unticked."
        t.season != Season.NONE -> "It comes back in review when ${t.season.label.lowercase()} starts."
        else -> null
    }
    note?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun SuggestedTag(onKeep: () -> Unit) {
    TextButton(onClick = onKeep, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Icon(Icons.Rounded.Check, null, Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text("Keep")
    }
}

// ---- Photos --------------------------------------------------------------------

@Composable
private fun PhotoStrip(t: Thought) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<Media?>(null) }
    // Survives the activity being recreated while the camera app is open.
    var pendingCapture by rememberSaveable { mutableStateOf<String?>(null) }

    fun add(uri: android.net.Uri, after: () -> Unit = {}) {
        busy = true
        scope.launch {
            try {
                val m = PhotoStore.importImage(context, uri)
                ThoughtStore.update(t.id) { it.copy(photos = it.photos + m) }
            } catch (e: Exception) {
                Toast.makeText(context, e.message ?: "Couldn't add that photo", Toast.LENGTH_SHORT).show()
            } finally {
                busy = false
                after()
            }
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        uris.forEach { add(it) }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingCapture?.let(::File)
        pendingCapture = null
        if (ok && f != null && f.length() > 0) add(android.net.Uri.fromFile(f)) { f.delete() } else f?.delete()
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionLabel("Photos", Modifier.weight(1f))
        if (busy) Text("Adding…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(t.photos, key = { it.id }) { m ->
            AsyncImage(
                model = PhotoStore.file(m),
                contentDescription = "Photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(96.dp).clip(RoundedCornerShape(12.dp)).clickable { viewing = m },
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = {
                    runCatching {
                        val (f, uri) = PhotoStore.newCaptureTarget(context)
                        pendingCapture = f.absolutePath
                        camera.launch(uri)
                    }.onFailure {
                        pendingCapture = null
                        Toast.makeText(context, "No camera app found", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Take")
                }
                OutlinedButton(onClick = {
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) {
                    Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add")
                }
            }
        }
    }

    viewing?.let { m ->
        PhotoViewer(
            m,
            onDismiss = { viewing = null },
            onRemove = {
                viewing = null
                ThoughtStore.update(t.id) { it.copy(photos = it.photos.filterNot { p -> p.id == m.id }) }
            },
        )
    }
}

@Composable
private fun PhotoViewer(m: Media, onDismiss: () -> Unit, onRemove: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                AsyncImage(
                    model = PhotoStore.file(m),
                    contentDescription = "Photo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                Row(Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                    TextButton(onClick = { confirm = true }) { Text("Remove") }
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Close") }
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Remove this photo?") },
            text = { Text("It comes off this card.") },
            confirmButton = { TextButton(onClick = { confirm = false; onRemove() }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep") } },
        )
    }
}

// ---- Parts ---------------------------------------------------------------------

@Composable
private fun PartsList(t: Thought) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionLabel("Parts and cost", Modifier.weight(1f))
        if (t.hasCosts) {
            Text(
                "${Money.text(t.toBuyCents)} to buy",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
    }
    t.parts.forEach { p -> PartRow(t.id, p) }
    TextButton(onClick = {
        ThoughtStore.update(t.id) { it.copy(parts = it.parts + Part(name = "")) }
    }) {
        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Add a part")
    }
}

@Composable
private fun PartRow(thoughtId: Long, p: Part) {
    var name by remember(p.id) { mutableStateOf(p.name) }
    var qty by remember(p.id) { mutableStateOf(p.quantity.toString()) }
    var cost by remember(p.id) { mutableStateOf(p.costCents?.let { Money.text(it).removePrefix("$") } ?: "") }

    fun edit(block: (Part) -> Part) = ThoughtStore.update(thoughtId) { t ->
        t.copy(parts = t.parts.map { if (it.id == p.id) block(it) else it })
    }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
        Checkbox(checked = p.owned, onCheckedChange = { v -> edit { it.copy(owned = v) } })
        OutlinedTextField(
            value = name,
            onValueChange = { v -> name = v; edit { it.copy(name = v) } },
            placeholder = { Text("Part") },
            label = if (p.suggested) ({ Text("Suggested") }) else null,
            supportingText = if (p.store.isNotBlank()) ({ Text(p.store) }) else null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(6.dp))
        OutlinedTextField(
            value = qty,
            onValueChange = { v ->
                qty = v.filter(Char::isDigit).take(4)
                qty.toIntOrNull()?.let { n -> edit { it.copy(quantity = n) } }
            },
            label = { Text("Qty") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.width(72.dp),
        )
        Spacer(Modifier.width(6.dp))
        OutlinedTextField(
            value = cost,
            onValueChange = { v ->
                cost = v
                val cents = Money.parse(v)
                if (v.isBlank() || cents != null) {
                    edit { it.copy(costCents = cents, costDate = if (cents != null) System.currentTimeMillis() else 0L) }
                }
            },
            label = { Text("Each $") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            isError = cost.isNotBlank() && Money.parse(cost) == null,
            modifier = Modifier.width(104.dp),
        )
        if (p.suggested) SuggestedTag { edit { it.copy(suggested = false) } }
        IconButton(onClick = {
            ThoughtStore.update(thoughtId) { t -> t.copy(parts = t.parts.filterNot { it.id == p.id }) }
        }) {
            Icon(Icons.Rounded.Close, "Remove part", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---- Steps ---------------------------------------------------------------------

@Composable
private fun StepsList(t: Thought) {
    var newStep by remember(t.id) { mutableStateOf("") }
    fun addStep() {
        val s = newStep.trim()
        if (s.isEmpty()) return
        ThoughtStore.update(t.id) { it.copy(steps = it.steps + Step(text = s)) }
        newStep = ""
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionLabel("Steps", Modifier.weight(1f))
        if (t.steps.isNotEmpty()) {
            Text(
                "${t.stepsDone} of ${t.steps.size} done",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
    }
    if (t.steps.isNotEmpty()) {
        LinearProgressIndicator(
            progress = { t.stepsDone.toFloat() / t.steps.size },
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        )
    }
    t.steps.forEach { s ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = s.done, onCheckedChange = { v ->
                ThoughtStore.update(t.id) { th -> th.copy(steps = th.steps.map { if (it.id == s.id) it.copy(done = v) else it }) }
            })
            Column(Modifier.weight(1f)) {
                if (s.suggested) {
                    Text("Suggested", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Text(
                    s.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (s.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
            if (s.suggested) SuggestedTag {
                ThoughtStore.update(t.id) { th -> th.copy(steps = th.steps.map { if (it.id == s.id) it.copy(suggested = false) else it }) }
            }
            IconButton(onClick = {
                ThoughtStore.update(t.id) { th -> th.copy(steps = th.steps.filterNot { it.id == s.id }) }
            }) {
                Icon(Icons.Rounded.Close, "Remove step", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    OutlinedTextField(
        value = newStep,
        onValueChange = { newStep = it },
        placeholder = { Text("Add a step") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { addStep() }),
        trailingIcon = {
            IconButton(onClick = { addStep() }, enabled = newStep.isNotBlank()) { Icon(Icons.Rounded.Add, "Add step") }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}


/** Where the idea is placed in the measured rooms, with each spot's verdict. */
@Composable
private fun InTheModel(t: Thought) {
    val allRooms by HouseStore.allRooms.collectAsState()
    val allThings by HouseStore.allThings.collectAsState()
    val thoughts by ThoughtStore.thoughts.collectAsState()
    val me by Household.me.collectAsState()
    var open by remember { mutableStateOf<Pair<String, Pick?>?>(null) }
    var fullSize by remember { mutableStateOf<Pair<String, Pick.Idea>?>(null) }
    val arOk = com.jondude1.orbit.ar.rememberArSupported()
    val room = allRooms.firstOrNull { it.uid == t.roomUid && it.deletedAt == 0L }
    val placements = t.placements.mapNotNull { p ->
        val r = allRooms.firstOrNull { it.uid == p.roomUid && it.deletedAt == 0L && it.measured } ?: return@mapNotNull null
        Triple(r, p, Model.current(p, Checks.run(p, Model.scene(r, t, p, thoughts, allThings, allRooms))))
    }
    if (placements.isEmpty() && room?.measured != true) return

    Spacer(Modifier.height(12.dp))
    SectionLabel("In the model")
    placements.forEach { (r, p, v) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(v.call.label, color = callColor(v.call), style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(64.dp))
            Column(Modifier.weight(1f)) {
                Text(if (placements.size > 1 || p.name != t.title) "${p.name} · ${r.name}" else r.name, style = MaterialTheme.typography.bodyLarge)
                Text(v.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row {
            TextButton(onClick = { open = r.uid to Pick.Idea(t.id, p.id) }) { Text("See it in the model") }
            if (arOk) TextButton(onClick = { fullSize = r.uid to Pick.Idea(t.id, p.id) }) { Text("At full size") }
        }
    }
    if (placements.isEmpty() && room != null && !me.guest) {
        Text(
            "${room.name} is measured. Place the idea there to see whether it fits.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = {
            val placed = Snap.box(Placed.starter(room.uid, t.title.take(40), room.shape.copy(origin = Pt.ZERO, turn = 0.0).let { Geo.centroid(it.outline) }), room.shape.copy(origin = Pt.ZERO, turn = 0.0))
            ThoughtStore.update(t.id) { it.copy(placements = it.placements + placed) }
            open = room.uid to Pick.Idea(t.id, placed.id)
        }) { Text("Place it in ${room.name}") }
    }
    fullSize?.let { (uid, pick) -> ArPreviewDialog(uid, pick, onDismiss = { fullSize = null }) }
    open?.let { (uid, pick) ->
        RoomModelDialog(uid, focus = pick, onOpenIdea = { open = null }, onDismiss = { open = null })
    }
}
