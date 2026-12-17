package com.jondude1.orbit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jondude1.orbit.data.Kind
import com.jondude1.orbit.data.Status
import com.jondude1.orbit.data.Thought
import com.jondude1.orbit.data.ThoughtStore

private enum class Filter(val label: String, val test: (Thought) -> Boolean) {
    OPEN("Open", { it.isOpen }),
    NEW("New", { it.status == Status.INBOX }),
    ORBITING("Orbiting", { it.status == Status.ORBITING }),
    ACTIVE("In motion", { it.status == Status.ACTIVE }),
    DONE("Done", { it.status == Status.DONE }),
    RELEASED("Let go", { it.status == Status.RELEASED }),
    NOT_HERE("Not here", { it.status == Status.NOT_HERE }),
    ALL("Everything", { true }),
}

private enum class Sort(val label: String) { RECENT("Newest"), SPARK("Most spark"), SOON("Coming back soon") }

@Composable
fun LibraryScreen(
    wide: Boolean,
    selectedId: Long?,
    onSelect: (Long?) -> Unit,
    /** The search and the folder live in the shell, so the top bar and side menu can set them. */
    query: String,
    onQuery: (String) -> Unit,
    kind: Kind?,
    onKind: (Kind?) -> Unit,
) {
    val all by ThoughtStore.thoughts.collectAsState()
    var filter by rememberSaveable { mutableStateOf(Filter.OPEN) }
    var sort by rememberSaveable { mutableStateOf(Sort.RECENT) }

    val shown = remember(all, query, filter, kind, sort) {
        val q = query.trim().lowercase()
        all.asSequence()
            .filter(filter.test)
            .filter { kind == null || it.kind == kind }
            .filter {
                q.isEmpty() || it.text.lowercase().contains(q) || it.notes.lowercase().contains(q) ||
                    it.nextStep.lowercase().contains(q) || it.visibleTags.any { tag -> tag.lowercase().contains(q) }
            }
            .let { seq ->
                when (sort) {
                    Sort.RECENT -> seq.sortedByDescending { it.createdAt }
                    Sort.SPARK -> seq.sortedWith(compareByDescending<Thought> { it.spark }.thenByDescending { it.createdAt })
                    Sort.SOON -> seq.sortedBy { if (it.isOpen && it.status != Status.ACTIVE) it.surfaceAt else Long.MAX_VALUE }
                }
            }
            .toList()
    }

    val edge = if (wide) 4.dp else 16.dp

    val list: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            // On a tablet the search box is in the top bar.
            if (!wide) {
                GlassSearchField(
                    query,
                    onQuery,
                    "Search ideas, notes, tags",
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
                Spacer(Modifier.height(10.dp))
            }
            LazyRow(contentPadding = PaddingValues(horizontal = edge), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Filter.entries) { f ->
                    val count = all.count(f.test)
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text("${f.label} $count") })
                }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = edge), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Kind.entries) { k ->
                    FilterChip(
                        selected = kind == k,
                        onClick = { onKind(if (kind == k) null else k) },
                        label = { Text(k.label) },
                    )
                }
                item { Spacer(Modifier.height(1.dp)) }
                items(Sort.entries) { s ->
                    FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label) })
                }
            }
            LazyColumn(
                contentPadding = PaddingValues(start = edge, end = edge, top = 10.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                if (shown.isEmpty()) {
                    item { EmptyNote("Nothing here", "Try another filter, or catch something new on the home screen.") }
                }
                items(shown, key = { it.id }) { t ->
                    ThoughtRow(t, selected = wide && t.id == selectedId) { onSelect(t.id) }
                }
            }
        }
    }

    if (wide) {
        Row(Modifier.fillMaxSize()) {
            list(Modifier.weight(0.45f).fillMaxHeight())
            Spacer(Modifier.width(14.dp))
            Box(
                Modifier.weight(0.55f).fillMaxHeight().padding(bottom = 4.dp).glass(RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (selectedId != null && all.any { it.id == selectedId }) {
                    ThoughtEditor(selectedId, Modifier.fillMaxSize(), onClose = { onSelect(null) })
                } else {
                    EmptyNote(
                        "Pick a thought",
                        "Tap anything on the left to flesh it out, give it a next step, or decide when it comes back.",
                        Modifier.padding(top = 120.dp),
                    )
                }
            }
        }
    } else {
        list(Modifier.fillMaxSize())
        if (selectedId != null) ThoughtEditorDialog(selectedId) { onSelect(null) }
    }
}
