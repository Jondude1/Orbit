package com.jondude1.orbit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.unit.dp
import com.jondude1.orbit.data.Kind
import com.jondude1.orbit.data.Orbit
import com.jondude1.orbit.data.Settings
import com.jondude1.orbit.data.Status
import com.jondude1.orbit.data.Thought
import com.jondude1.orbit.data.ThoughtStore
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** "Morning, Jon." and friends: the title of Home. */
fun greetingFor(hour: Int): String = when (hour) {
    in 5..11 -> "Morning, Jon."
    in 12..16 -> "Afternoon, Jon."
    else -> "Evening, Jon."
}

fun homeSubtitle(today: LocalDate = LocalDate.now()): String =
    "What's buzzing around up there? · " + today.format(DateTimeFormatter.ofPattern("EEEE, MMM d"))

/** Open pinned ideas, newest change first. */
fun pinnedOf(all: List<Thought>): List<Thought> = all.filter { it.pinned && it.isOpen }.sortedByDescending { it.updatedAt }

/** How many open ideas each kind holds. */
fun openCounts(all: List<Thought>): Map<Kind, Int> = all.filter { it.isOpen }.groupingBy { it.kind }.eachCount()

@Composable
fun HomeScreen(
    wide: Boolean,
    snackbar: SnackbarHostState,
    onReview: () -> Unit,
    onOpen: (Long) -> Unit,
    onLibrary: () -> Unit,
    onKind: (Kind) -> Unit,
) {
    val all by ThoughtStore.thoughts.collectAsState()
    val settings by Settings.state.collectAsState()
    val scope = rememberCoroutineScope()

    val due = remember(all) { ThoughtStore.due(list = all) }
    val active = remember(all) { all.filter { it.status == Status.ACTIVE }.sortedByDescending { it.updatedAt } }
    val recent = remember(all) { all.sortedByDescending { it.createdAt }.take(6) }
    val orbiting = remember(all) { all.filter { it.status == Status.ORBITING || it.status == Status.INBOX } }
    val pinned = remember(all) { pinnedOf(all) }
    val counts = remember(all) { openCounts(all) }
    var randomId by rememberSaveable { mutableStateOf<Long?>(null) }

    val capture: @Composable () -> Unit = {
        Panel {
            CaptureBox(onSaved = { t ->
                scope.launch {
                    snackbar.showSnackbar("Caught. It'll swing back ${Orbit.whenText(t.surfaceAt)}.")
                }
            })
        }
    }

    val reviewCard: @Composable () -> Unit = {
        Panel(onClick = if (due.isNotEmpty()) onReview else null) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        when (due.size) {
                            0 -> "All quiet in orbit"
                            1 -> "1 thought came back around"
                            else -> "${due.size} thoughts came back around"
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (due.isEmpty())
                        "Next nudge at ${Orbit.slotTimeText(settings)}. ${orbiting.size} ideas resting until their time."
                    else
                        "Take a minute: keep them, park them, or let them go.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (due.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = onReview) { Text("Look now") }
                }
            }
        }
    }

    val pinnedRow: @Composable () -> Unit = {
        Column {
            GlassSectionHeader("Pinned") {
                Icon(Icons.Outlined.PushPin, null, tint = OrbitColors.muted, modifier = Modifier.size(18.dp))
            }
            when {
                pinned.isEmpty() -> Text(
                    "Pin an idea from its page and it stays up here, bright and easy to find.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .glass(RoundedCornerShape(18.dp))
                        .padding(16.dp),
                )
                wide && pinned.size <= 3 -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    pinned.forEach { t -> PinnedCard(t, onClick = { onOpen(t.id) }, modifier = Modifier.weight(1f)) }
                    repeat(3 - pinned.size) { Spacer(Modifier.weight(1f)) }
                }
                // A little room above and below, so each card's glow isn't cut off.
                else -> LazyRow(
                    contentPadding = PaddingValues(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(pinned, key = { it.id }) { t ->
                        PinnedCard(t, onClick = { onOpen(t.id) }, modifier = Modifier.width(if (wide) 220.dp else 176.dp))
                    }
                }
            }
        }
    }

    val folders: @Composable (Int) -> Unit = { columns ->
        Column {
            GlassSectionHeader("Folders")
            TileGrid(Kind.entries, columns = columns, spacing = 12.dp) { k, m ->
                FolderTile(k, counts[k] ?: 0, onClick = { onKind(k) }, modifier = m)
            }
        }
    }

    val motion: @Composable () -> Unit = {
        Column {
            GlassSectionHeader("In motion")
            if (active.isEmpty()) {
                Text(
                    "Nothing started yet. When an idea keeps lighting you up in review, hit \"Start it\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                if (active.size > settings.focusLimit) {
                    Text(
                        "${active.size} things in motion. Parking a couple might make the rest easier to finish.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    active.forEach { t -> ThoughtRow(t) { onOpen(t.id) } }
                }
            }
        }
    }

    val surprise: @Composable () -> Unit = {
        Column {
            GlassSectionHeader("Random spark")
            val picked = randomId?.let { id -> all.firstOrNull { it.id == id } }
            if (picked != null) {
                ThoughtRow(picked) { onOpen(picked.id) }
                Spacer(Modifier.height(8.dp))
            }
            OutlinedButton(
                onClick = {
                    val pool = orbiting.filter { it.id != randomId }
                    randomId = pool.randomOrNull()?.id ?: randomId
                },
                enabled = orbiting.isNotEmpty(),
            ) {
                Icon(Icons.Rounded.Casino, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (picked == null) "Pull a forgotten idea" else "Another one")
            }
        }
    }

    val recentTiles: @Composable () -> Unit = {
        Column {
            GlassSectionHeader("Just caught") {
                if (all.size > recent.size) {
                    TextButton(onClick = onLibrary) { Text("See all ${all.size}") }
                }
            }
            if (recent.isEmpty()) {
                Text(
                    "Nothing here yet. Type anything into the box: an app idea, a project, a half-thought. Sorting can wait.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                TileGrid(recent, columns = if (wide) 3 else 2, spacing = 12.dp) { t, m ->
                    ThoughtTile(t, onClick = { onOpen(t.id) }, modifier = m)
                }
            }
        }
    }

    if (wide) {
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(
                Modifier.weight(1.5f).fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(26.dp),
            ) {
                pinnedRow(); folders(4); recentTiles()
            }
            Column(
                Modifier.weight(1f).fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                capture(); reviewCard(); motion(); surprise()
            }
        }
    } else {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            capture(); reviewCard(); pinnedRow(); folders(2); motion(); recentTiles(); surprise()
            Spacer(Modifier.fillMaxWidth().height(24.dp))
        }
    }
}
