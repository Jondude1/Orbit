package com.jondude1.orbit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jondude1.orbit.ai.Ai
import com.jondude1.orbit.ai.CardGuess
import com.jondude1.orbit.ai.CardReader
import com.jondude1.orbit.ai.Expander
import com.jondude1.orbit.builder.BuildSetup
import com.jondude1.orbit.data.PhotoStore
import com.jondude1.orbit.data.Thought
import com.jondude1.orbit.data.ThoughtStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Titles a picture-only capture gets until it has a name. */
val PLACEHOLDER_TITLES = setOf("photo idea", "sketch", "picture idea")

/**
 * AI on a physical card: Expand plans parts, cost, tools, steps and prints;
 * "Name it from the photo" reads a picture-only capture. Everything AI adds
 * comes in as a suggestion to keep or drop, and the card says who answered.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiPlan(t: Thought) {
    val cfg by BuildSetup.state.collectAsState()
    val scope = rememberCoroutineScope()
    val openSettings = LocalOpenSettings.current
    var busy by remember(t.id) { mutableStateOf<String?>(null) }
    var error by remember(t.id) { mutableStateOf<String?>(null) }
    var guess by remember(t.id) { mutableStateOf<Pair<CardGuess, String>?>(null) }
    val ready = Ai.plan(cfg).isNotEmpty()
    val unnamed = t.title.isBlank() || t.title.lowercase() in PLACEHOLDER_TITLES

    fun run(what: String, job: suspend (Thought, List<ByteArray>) -> Unit) {
        if (busy != null) return
        error = null
        busy = what
        scope.launch {
            try {
                val latest = ThoughtStore.get(t.id) ?: t
                val images = PhotoStore.forAi(latest.photos)
                job(latest, images)
            } catch (e: Exception) {
                error = e.message ?: "AI didn't answer"
            } finally {
                busy = null
            }
        }
    }

    SectionLabel("Plan it")
    if (!ready) {
        Text(
            "Expand needs Nexus's address and model, or a Claude key.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (openSettings != null) TextButton(onClick = openSettings) { Text("Open settings") }
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = busy == null && t.title.isNotBlank() && !unnamed, onClick = {
            run("Planning…") { latest, images ->
                val (e, source) = withContext(Dispatchers.IO) { Expander.expand(latest, images) }
                ThoughtStore.update(t.id) { Expander.apply(it, e, source) }
            }
        }) {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (t.aiSource.isBlank()) "Expand" else "Expand again")
        }
        if (t.photos.isNotEmpty() && (unnamed || t.aiSource.isBlank())) {
            OutlinedButton(enabled = busy == null, onClick = {
                run("Looking at the photo…") { latest, images ->
                    guess = withContext(Dispatchers.IO) { CardReader.read(latest, images) }
                }
            }) { Text("Name it from the photo") }
        }
    }
    if (unnamed && t.photos.isNotEmpty()) {
        Text(
            "Give it a name first, or let AI name it from the photo.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
    busy?.let {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(it, style = MaterialTheme.typography.bodySmall)
        }
    }
    error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
    }
    if (t.aiSource.isNotBlank()) {
        Text(
            "Last answered by ${t.aiSource}. Prices are rough estimates.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
    if (t.suggestionCount > 0) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Text(
                "${t.suggestionCount} suggested ${if (t.suggestionCount == 1) "item" else "items"} below",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { ThoughtStore.dropSuggestions(t.id) }) { Text("Drop them") }
            TextButton(onClick = { ThoughtStore.acceptSuggestions(t.id) }) { Text("Keep all") }
        }
    }
    if (t.questions.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text("Worth deciding", style = MaterialTheme.typography.labelLarge)
        t.questions.forEach { q ->
            Text("• $q", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
        }
    }
    ChipList("Tools", t.tools) { gone -> ThoughtStore.update(t.id) { it.copy(tools = it.tools - gone) } }
    ChipList("Worth printing", t.toPrint) { gone -> ThoughtStore.update(t.id) { it.copy(toPrint = it.toPrint - gone) } }

    guess?.let { (g, source) ->
        AlertDialog(
            onDismissRequest = { guess = null },
            title = { Text(g.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    g.kind?.let { Text("Kind: ${it.label}") }
                    if (g.place.isNotBlank()) Text("Where: ${g.place}")
                    if (g.tags.isNotEmpty()) Text("Tags: ${g.tags.joinToString()}")
                    Text(
                        "From $source",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    guess = null
                    ThoughtStore.update(t.id) { CardReader.apply(it, g, source) }
                }) { Text("Use this") }
            },
            dismissButton = { TextButton(onClick = { guess = null }) { Text("Not this") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipList(label: String, items: List<String>, onRemove: (String) -> Unit) {
    if (items.isEmpty()) return
    Spacer(Modifier.height(10.dp))
    Text(label, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { item ->
            InputChip(
                selected = false,
                onClick = { onRemove(item) },
                label = { Text(item) },
                trailingIcon = { Icon(Icons.Rounded.Close, "Remove $item", Modifier.size(16.dp)) },
            )
        }
    }
}
