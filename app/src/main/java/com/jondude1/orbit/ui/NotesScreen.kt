package com.jondude1.orbit.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jondude1.orbit.data.NoteStore
import com.jondude1.orbit.data.Settings
import com.jondude1.orbit.data.ThoughtStore
import com.jondude1.orbit.notes.Extract
import com.jondude1.orbit.notes.Note
import com.jondude1.orbit.notes.NoteTodo
import com.jondude1.orbit.notes.Topic
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Which part of Notes is open: everything, one topic, or the notes not sorted yet. */
private const val ALL = "all"
private const val LOOSE = "loose"
private const val PER_LINE_KEY = "notes.perLine"

/** Words for the notes side, kept together so the screen and the quick pop-up say the same thing. */
object NoteWords {
    private val clock = DateTimeFormatter.ofPattern("h:mm a")
    private val day = DateTimeFormatter.ofPattern("MMM d")

    fun whenText(ms: Long, today: LocalDate = LocalDate.now()): String {
        val at = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        val d = at.toLocalDate()
        return when {
            d == today -> at.format(clock)
            d == today.minusDays(1) -> "yesterday"
            d.year == today.year -> at.format(day)
            else -> at.format(DateTimeFormatter.ofPattern("MMM d, yyyy"))
        }
    }

    /** "Saved 3 notes. 2 went into Garage & shelf." */
    fun saved(notes: List<Note>, topics: List<Topic>): String {
        if (notes.isEmpty()) return "Nothing to save"
        val head = if (notes.size == 1) "Saved." else "Saved ${notes.size} notes."
        val names = topics.associate { it.uid to it.name }
        val byTopic = notes.groupBy { it.topicUid }
        val filed = byTopic.filterKeys { it.isNotBlank() && it in names }
        val parts = filed.entries.sortedByDescending { it.value.size }.map { (uid, list) ->
            if (notes.size == 1) "Filed under ${names[uid]}." else "${list.size} went into ${names[uid]}."
        }
        val todos = notes.sumOf { it.openTodos.size }
        val todoLine = when (todos) {
            0 -> ""
            1 -> " 1 to-do picked out."
            else -> " $todos to-dos picked out."
        }
        return (listOf(head) + parts.take(2)).joinToString(" ") + todoLine
    }

    fun count(n: Int, one: String, many: String = one + "s") = if (n == 1) "1 $one" else "$n $many"
}

// ---- Capture --------------------------------------------------------------------

/**
 * The quick way in. Every line becomes its own note (that can be switched
 * off), and saying "next note" while dictating starts a new one. The box stays
 * ready after saving so the next thought can follow straight away.
 */
@Composable
fun NoteCaptureBox(
    modifier: Modifier = Modifier,
    autoFocus: Boolean = false,
    startWithVoice: Boolean = false,
    /** Save what's heard straight away, for the voice shortcut. */
    saveVoiceAtOnce: Boolean = false,
    minLines: Int = 3,
    onSaved: (List<Note>) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var perLine by rememberSaveable { mutableStateOf(Settings.getBool(PER_LINE_KEY, true)) }
    var fromVoice by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val parts = remember(text, perLine) { Extract.split(text, perLine) }

    fun save(words: String = text, source: String = if (fromVoice) "voice" else "typed") {
        val made = NoteStore.capture(words, perLine, source)
        if (made.isEmpty()) return
        text = ""
        fromVoice = false
        onSaved(made)
        runCatching { focus.requestFocus() }
    }

    val voice = rememberVoiceInput { heard ->
        if (saveVoiceAtOnce && text.isBlank()) {
            save(heard, "voice")
        } else {
            text = if (text.isBlank()) heard else text.trimEnd() + "\n" + heard
            fromVoice = true
        }
    }

    LaunchedEffect(Unit) {
        if (startWithVoice) voice() else if (autoFocus) runCatching { focus.requestFocus() }
    }

    Column(modifier) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = {
                Text(
                    if (perLine) "One thought per line. Write as many as you like." else "Write it out. It's saved as one note.",
                    style = MaterialTheme.typography.bodyLarge,
                )
            },
            textStyle = MaterialTheme.typography.bodyLarge,
            minLines = minLines,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedBorderColor = Color.Transparent,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp)
                .focusRequester(focus)
                .onPreviewKeyEvent { e ->
                    // Book Cover Keyboard: Ctrl+Enter saves.
                    if (e.type == KeyEventType.KeyDown && e.key == Key.Enter && e.isCtrlPressed) {
                        save(); true
                    } else false
                },
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = perLine,
                onClick = {
                    perLine = !perLine
                    Settings.putBool(PER_LINE_KEY, perLine)
                },
                label = { Text("Each line is a note") },
            )
            Spacer(Modifier.weight(1f))
            FilledTonalIconButton(onClick = voice, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Mic, contentDescription = "Say notes. Say \"next note\" between them.")
            }
            Spacer(Modifier.width(10.dp))
            Button(onClick = { save() }, enabled = parts.isNotEmpty(), modifier = Modifier.height(48.dp)) {
                Text(
                    if (parts.size > 1) "Save ${parts.size}" else "Save",
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (fromVoice) {
            Text(
                "Say \"next note\" between thoughts to split them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

// ---- The screen -----------------------------------------------------------------

@Composable
fun NotesScreen(wide: Boolean, snackbar: SnackbarHostState, onOpenIdea: (Long) -> Unit) {
    val notes by NoteStore.notes.collectAsState()
    val topics by NoteStore.topics.collectAsState()
    val scope = rememberCoroutineScope()

    var view by rememberSaveable { mutableStateOf(ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var openNote by rememberSaveable { mutableStateOf<String?>(null) }

    val live = remember(notes) { NoteStore.live(notes) }
    val shown = remember(topics, notes) { NoteStore.liveTopics(topics, notes) }
    val topicNames = remember(topics) { topics.filter { it.live }.associate { it.uid to it.name } }
    val loose = remember(live, topicNames) { live.filter { it.topicUid !in topicNames } }
    // If the open topic goes away (merged, removed, or on another device), go back to everything.
    LaunchedEffect(view, topicNames) { if (view != ALL && view != LOOSE && view !in topicNames) view = ALL }

    fun saved(made: List<Note>) {
        scope.launch {
            val r = snackbar.showSnackbar(NoteWords.saved(made, NoteStore.topics.value), actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) made.forEach { NoteStore.delete(it.uid) }
        }
    }

    fun deleted(uid: String) {
        NoteStore.delete(uid)
        scope.launch {
            val r = snackbar.showSnackbar("Note deleted", actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) NoteStore.restore(uid)
        }
    }

    val overview: @Composable (Modifier) -> Unit = { m ->
        NotesOverview(
            modifier = m,
            live = live,
            topics = shown,
            topicNames = topicNames,
            looseCount = loose.size,
            query = query,
            onQuery = { query = it },
            selected = if (wide) view else null,
            autoFocus = wide,
            onSaved = ::saved,
            onOpenNote = { openNote = it },
            onOpenTopic = { view = it },
            // On a phone, the recent notes sit under the topics; on a tablet they're on the right.
            showRecent = !wide,
        )
    }

    val detail: @Composable (Modifier) -> Unit = { m ->
        when (view) {
            ALL -> RecentNotes(m, live, topicNames, onOpenNote = { openNote = it })
            else -> TopicView(
                modifier = m,
                topic = if (view == LOOSE) null else shown.firstOrNull { it.uid == view } ?: topics.firstOrNull { it.uid == view },
                notes = if (view == LOOSE) loose else live.filter { it.topicUid == view },
                otherTopics = shown.filter { it.uid != view },
                showBack = !wide,
                onBack = { view = ALL },
                onOpenNote = { openNote = it },
                onOpenIdea = onOpenIdea,
            )
        }
    }

    if (wide) {
        Row(Modifier.fillMaxSize()) {
            overview(Modifier.weight(1f).fillMaxHeight())
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            detail(Modifier.weight(1.15f).fillMaxHeight())
        }
    } else {
        if (view == ALL) {
            overview(Modifier.fillMaxSize())
        } else {
            BackHandler { view = ALL }
            detail(Modifier.fillMaxSize())
        }
    }

    openNote?.let { uid ->
        NoteEditorDialog(
            uid = uid,
            onDismiss = { openNote = null },
            onDelete = {
                openNote = null
                deleted(uid)
            },
            onOpenIdea = onOpenIdea,
        )
    }
}

@Composable
private fun NotesOverview(
    modifier: Modifier,
    live: List<Note>,
    topics: List<Topic>,
    topicNames: Map<String, String>,
    looseCount: Int,
    query: String,
    onQuery: (String) -> Unit,
    selected: String?,
    autoFocus: Boolean,
    onSaved: (List<Note>) -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenTopic: (String) -> Unit,
    showRecent: Boolean,
) {
    val counts = remember(live) { live.groupingBy { it.topicUid }.eachCount() }
    val latest = remember(live) { live.groupBy { it.topicUid }.mapValues { (_, l) -> l.maxOf { it.createdAt } } }
    val ordered = remember(topics, latest) { topics.sortedByDescending { latest[it.uid] ?: it.createdAt } }
    val todos = remember(live) { live.flatMap { n -> n.openTodos.map { n to it } } }
    val found = remember(live, query, topicNames) { search(live, query, topicNames) }
    var allTodos by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier.padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(Modifier.padding(top = 20.dp)) {
                Text("Notes", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Get it out of your head. Orbit sorts it into topics and picks out the to-dos.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { Panel { NoteCaptureBox(autoFocus = autoFocus, onSaved = onSaved) } }
        if (live.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQuery,
                    placeholder = { Text("Search notes") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        { IconButton(onClick = { onQuery("") }) { Icon(Icons.Rounded.Close, "Clear search") } }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (query.isNotBlank()) {
            item { SectionLabel(if (found.isEmpty()) "Nothing matches" else NoteWords.count(found.size, "note")) }
            items(found, key = { "f-" + it.uid }) { n -> NoteRow(n, topicNames[n.topicUid]) { onOpenNote(n.uid) } }
            item { Spacer(Modifier.height(24.dp)) }
            return@LazyColumn
        }

        if (live.isEmpty()) {
            item {
                EmptyNote(
                    "No notes yet",
                    "Type a few lines above, or tap the mic and say \"next note\" between thoughts. Orbit groups them as they pile up.",
                )
            }
            return@LazyColumn
        }

        if (todos.isNotEmpty()) {
            item { SectionLabel("To-dos · ${todos.size}", Modifier.padding(top = 8.dp)) }
            val visible = if (allTodos) todos else todos.take(6)
            items(visible, key = { (n, t) -> "t-" + n.uid + "-" + t.text }) { (n, t) ->
                TodoRow(t, from = n.title, onCheck = { NoteStore.setTodo(n.uid, t.text, it) }) { onOpenNote(n.uid) }
            }
            if (todos.size > 6) {
                item {
                    TextButton(onClick = { allTodos = !allTodos }) {
                        Text(if (allTodos) "Show fewer" else "Show all ${todos.size}")
                    }
                }
            }
        }

        item { SectionLabel("Topics", Modifier.padding(top = 8.dp)) }
        if (ordered.isEmpty() && looseCount == 0) {
            item {
                Text(
                    "Topics appear once a few notes are about the same thing.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(ordered, key = { "topic-" + it.uid }) { t ->
            TopicRow(t.name, counts[t.uid] ?: 0, latest[t.uid], selected == t.uid) { onOpenTopic(t.uid) }
        }
        if (looseCount > 0) {
            item(key = "loose") {
                TopicRow("Not sorted yet", looseCount, null, selected == LOOSE, muted = true) { onOpenTopic(LOOSE) }
            }
        }

        if (showRecent) {
            item { SectionLabel("Latest", Modifier.padding(top = 8.dp)) }
            items(live.take(12), key = { "r-" + it.uid }) { n -> NoteRow(n, topicNames[n.topicUid]) { onOpenNote(n.uid) } }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** Notes whose words, to-dos or topic contain every word searched for. */
internal fun search(notes: List<Note>, query: String, topicNames: Map<String, String>): List<Note> {
    val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (words.isEmpty()) return emptyList()
    return notes.filter { n ->
        val hay = (n.text + " " + topicNames[n.topicUid].orEmpty()).lowercase()
        words.all { it in hay }
    }
}

@Composable
private fun RecentNotes(modifier: Modifier, live: List<Note>, topicNames: Map<String, String>, onOpenNote: (String) -> Unit) {
    LazyColumn(modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SectionLabel("Latest", Modifier.padding(top = 28.dp)) }
        if (live.isEmpty()) {
            item { EmptyNote("Nothing yet", "Notes you save show up here, newest first.") }
        }
        items(live.take(60), key = { it.uid }) { n -> NoteRow(n, topicNames[n.topicUid]) { onOpenNote(n.uid) } }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

// ---- One topic ------------------------------------------------------------------

@Composable
private fun TopicView(
    modifier: Modifier,
    topic: Topic?,
    notes: List<Note>,
    otherTopics: List<Topic>,
    showBack: Boolean,
    onBack: () -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenIdea: (Long) -> Unit,
) {
    val thoughts by ThoughtStore.thoughts.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var merging by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val title = topic?.name ?: "Not sorted yet"
    val todos = remember(notes) { notes.flatMap { n -> n.openTodos.map { n to it } } }
    val ideaUids = remember(notes) { notes.flatMap { it.ideaUids }.distinct() }
    val ideas = remember(ideaUids, thoughts) { ideaUids.mapNotNull { u -> thoughts.firstOrNull { it.uid == u } } }

    LazyColumn(modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (showBack) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to all notes") }
                }
                Column(Modifier.weight(1f).padding(start = if (showBack) 4.dp else 0.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (topic == null) "Notes Orbit hasn't found a home for. Tap one to file it."
                        else NoteWords.count(notes.size, "note"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (topic != null) {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Topic options") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; renaming = true })
                            if (otherTopics.isNotEmpty()) {
                                DropdownMenuItem(text = { Text("Merge into another topic") }, onClick = { menu = false; merging = true })
                            }
                            DropdownMenuItem(text = { Text("Remove topic") }, onClick = { menu = false; removing = true })
                        }
                    }
                }
            }
        }
        if (notes.isEmpty()) {
            item { EmptyNote("Nothing here now", "Notes filed here will show up as you write them.") }
        }
        if (todos.isNotEmpty()) {
            item { SectionLabel("To-dos · ${todos.size}", Modifier.padding(top = 8.dp)) }
            items(todos, key = { (n, t) -> "t-" + n.uid + "-" + t.text }) { (n, t) ->
                TodoRow(t, from = null, onCheck = { NoteStore.setTodo(n.uid, t.text, it) }) { onOpenNote(n.uid) }
            }
        }
        if (ideas.isNotEmpty()) {
            item { SectionLabel("Related ideas", Modifier.padding(top = 8.dp)) }
            items(ideas, key = { "i-" + it.uid }) { t -> ThoughtRow(t) { onOpenIdea(t.id) } }
        }
        if (notes.isNotEmpty()) {
            item { SectionLabel("Notes", Modifier.padding(top = 8.dp)) }
            items(notes, key = { it.uid }) { n -> NoteRow(n, topicName = null) { onOpenNote(n.uid) } }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (topic != null && renaming) {
        NameDialog("Rename topic", topic.name, onDismiss = { renaming = false }) {
            NoteStore.renameTopic(topic.uid, it)
            renaming = false
        }
    }
    if (topic != null && merging) {
        PickTopicDialog("Merge \"${topic.name}\" into", otherTopics, onDismiss = { merging = false }) { into ->
            merging = false
            NoteStore.mergeTopic(topic.uid, into.uid)
            onBack()
        }
    }
    if (topic != null && removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text("Remove \"${topic.name}\"?") },
            text = { Text("The notes stay. They move to Not sorted yet, and Orbit won't file them again on its own.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = false
                    NoteStore.removeTopic(topic.uid)
                    onBack()
                }) { Text("Remove topic") }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("Keep it") } },
        )
    }
}

// ---- Rows -----------------------------------------------------------------------

@Composable
fun NoteRow(n: Note, topicName: String?, onClick: () -> Unit) {
    val rest = remember(n.text) {
        n.text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.drop(1).joinToString(" ")
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(OrbitColors.periwinkle))
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp).weight(1f)) {
                Text(n.title.ifBlank { "(empty)" }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (rest.isNotEmpty()) {
                    Text(
                        rest,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(4.dp))
                val meta = listOfNotNull(
                    topicName,
                    NoteWords.whenText(n.createdAt),
                    n.openTodos.size.takeIf { it > 0 }?.let { NoteWords.count(it, "to-do") },
                ).joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun TopicRow(name: String, count: Int, latest: Long?, selected: Boolean, muted: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.Folder,
                null,
                tint = if (muted) MaterialTheme.colorScheme.outline else OrbitColors.teal,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(
                listOfNotNull(NoteWords.count(count, "note"), latest?.let { NoteWords.whenText(it) }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TodoRow(t: NoteTodo, from: String?, onCheck: (Boolean) -> Unit, onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(14.dp))
            .clickable(onClick = onOpen)
            .padding(end = 14.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = t.done, onCheckedChange = onCheck)
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                t.text,
                style = MaterialTheme.typography.bodyLarge,
                textDecoration = if (t.done) TextDecoration.LineThrough else null,
                color = if (t.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            if (from != null && !from.equals(t.text, ignoreCase = true)) {
                Text(
                    "from: $from",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ---- Editing one note -----------------------------------------------------------

@Composable
fun NoteEditorDialog(uid: String, onDismiss: () -> Unit, onDelete: () -> Unit, onOpenIdea: (Long) -> Unit) {
    val notes by NoteStore.notes.collectAsState()
    val topics by NoteStore.topics.collectAsState()
    val thoughts by ThoughtStore.thoughts.collectAsState()
    val note = notes.firstOrNull { it.uid == uid && it.live }
    if (note == null) {
        // Deleted here or on another device while open.
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    var text by rememberSaveable(uid) { mutableStateOf(note.text) }
    var picking by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    val liveTopics = remember(topics, notes) { NoteStore.liveTopics(topics, notes) }
    val topic = topics.firstOrNull { it.uid == note.topicUid && it.live }
    val ideas = remember(note.ideaUids, thoughts) { note.ideaUids.mapNotNull { u -> thoughts.firstOrNull { it.uid == u } } }

    fun close() {
        if (text.isNotBlank() && text != note.text) NoteStore.edit(uid, text)
        onDismiss()
    }

    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(0.94f).heightIn(max = 760.dp),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Note · ${NoteWords.whenText(note.createdAt)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, "Delete note") }
                    TextButton(onClick = ::close) { Text("Done") }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    minLines = 4,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onPreviewKeyEvent { e ->
                            if (e.type == KeyEventType.KeyDown && e.key == Key.Enter && e.isCtrlPressed) {
                                close(); true
                            } else false
                        },
                )

                Spacer(Modifier.height(16.dp))
                SectionLabel("Topic")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { picking = true }) {
                        Icon(Icons.Rounded.Folder, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(topic?.name ?: "Not sorted yet", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    if (note.topicPinned) {
                        TextButton(onClick = { NoteStore.letOrbitSort(uid) }) { Text("Let Orbit sort it") }
                    }
                }
                Text(
                    if (note.topicPinned) "You chose this, so Orbit leaves it here."
                    else "Orbit picked this. Choose another and it stays where you put it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )

                if (note.todos.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    SectionLabel("To-dos in this note")
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        note.todos.forEach { t ->
                            TodoRow(t, from = null, onCheck = { NoteStore.setTodo(uid, t.text, it) }, onOpen = {})
                        }
                    }
                }

                if (ideas.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    SectionLabel("Related ideas")
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ideas.forEach { t ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    ThoughtRow(t) {
                                        close()
                                        onOpenIdea(t.id)
                                    }
                                }
                                IconButton(onClick = { NoteStore.unlink(uid, t.uid) }) {
                                    Icon(Icons.Rounded.Close, "Not related")
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (picking) {
        PickTopicDialog(
            "File under",
            liveTopics.filter { it.uid != note.topicUid },
            onDismiss = { picking = false },
            extra = {
                HorizontalDivider()
                DialogChoice("New topic…", Icons.Rounded.Edit) { picking = false; naming = true }
                if (note.topicUid.isNotBlank()) {
                    DialogChoice("No topic", Icons.Rounded.Close) { picking = false; NoteStore.moveTo(uid, "") }
                }
            },
        ) { t ->
            picking = false
            NoteStore.moveTo(uid, t.uid)
        }
    }
    if (naming) {
        NameDialog("New topic", "", onDismiss = { naming = false }) { name ->
            naming = false
            val t = NoteStore.newTopic(name)
            NoteStore.moveTo(uid, t.uid)
        }
    }
}

// ---- Small dialogs --------------------------------------------------------------

@Composable
private fun NameDialog(title: String, start: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(start) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { onDone(name) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PickTopicDialog(
    title: String,
    topics: List<Topic>,
    onDismiss: () -> Unit,
    extra: @Composable () -> Unit = {},
    onPick: (Topic) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                topics.sortedBy { it.name.lowercase() }.forEach { t ->
                    DialogChoice(t.name, Icons.Rounded.Folder) { onPick(t) }
                }
                extra()
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun DialogChoice(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
