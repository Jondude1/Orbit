package com.jondude1.orbit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.jondude1.orbit.data.HouseStore
import com.jondude1.orbit.data.HouseSystem
import com.jondude1.orbit.data.Money
import com.jondude1.orbit.data.PhotoStore
import com.jondude1.orbit.data.ThoughtStore

/**
 * An idea to look at, not change: what a guest sees when she opens one.
 * Everything Jon has worked out is here, from the room to the parts and steps.
 */
@Composable
fun IdeaViewDialog(id: Long, onDismiss: () -> Unit) {
    val all by ThoughtStore.thoughts.collectAsState()
    val t = all.firstOrNull { it.id == id }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(0.94f).fillMaxHeight(0.85f),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (t == null) {
                    Text("This idea isn't here any more.", style = MaterialTheme.typography.titleMedium)
                } else {
                    Text(t.title, style = MaterialTheme.typography.headlineSmall)
                    Note(
                        buildList {
                            add(t.kind.label)
                            add(metaText(t))
                            HouseStore.room(t.roomUid)?.let { add(it.name) }
                            HouseSystem.from(t.system)?.let { add(it.label) }
                            if (t.place.isNotBlank()) add(t.place)
                            if (t.author.isNotBlank()) add("added by ${t.author}")
                        }.joinToString(" · ")
                    )
                    val body = t.text.lines().drop(1).joinToString("\n").trim()
                    if (body.isNotBlank()) Text(body, style = MaterialTheme.typography.bodyLarge)
                    if (t.notes.isNotBlank()) Text(t.notes, style = MaterialTheme.typography.bodyMedium)
                    if (t.photos.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(t.photos, key = { it.fileName }) { m ->
                                AsyncImage(
                                    model = PhotoStore.file(m),
                                    contentDescription = "Photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(140.dp).clip(RoundedCornerShape(12.dp)),
                                )
                            }
                        }
                    }
                    if (t.parts.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        SectionLabel("Parts")
                        t.parts.forEach { p ->
                            Row {
                                Text(
                                    (if (p.owned) "✓ " else "") + if (p.quantity > 1) "${p.name} × ${p.quantity}" else p.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                p.costCents?.let { Text(Money.text(it * p.quantity), style = MaterialTheme.typography.bodyMedium) }
                            }
                        }
                    }
                    if (t.steps.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        SectionLabel("Steps")
                        t.steps.forEachIndexed { i, s ->
                            Text("${i + 1}. " + (if (s.done) "✓ " else "") + s.text, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onDismiss, modifier = Modifier.padding(top = 4.dp)) { Text("Close") }
            }
        }
    }
}
