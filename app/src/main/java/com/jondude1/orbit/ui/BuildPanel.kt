package com.jondude1.orbit.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.jondude1.orbit.builder.BuildSetup
import com.jondude1.orbit.builder.Handoff
import com.jondude1.orbit.builder.SpecWriter
import com.jondude1.orbit.data.Kind
import com.jondude1.orbit.data.Status
import com.jondude1.orbit.data.Thought
import com.jondude1.orbit.data.ThoughtStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Jumps to Settings (closing any open editor). Provided by the app shell. */
val LocalOpenSettings = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Idea → spec → hand-off for a repo. Lives in the thought editor.
 * [onNeedSetup] takes the person to Settings when the hub address is missing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BuildPanel(t: Thought, onNeedSetup: (() -> Unit)?) {
    val cfg by BuildSetup.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val uri = LocalUriHandler.current

    var spec by remember(t.id) { mutableStateOf(t.spec) }
    var writing by remember(t.id) { mutableStateOf(false) }
    var error by remember(t.id) { mutableStateOf<String?>(null) }
    var confirmRewrite by remember(t.id) { mutableStateOf(false) }
    var repoName by remember(t.id) { mutableStateOf("") }
    var linkText by remember(t.id) { mutableStateOf("") }
    var linkError by remember(t.id) { mutableStateOf<String?>(null) }

    fun writeSpec() {
        if (writing) return
        error = null
        writing = true
        scope.launch {
            try {
                val latest = ThoughtStore.get(t.id) ?: t
                val result = withContext(Dispatchers.IO) { SpecWriter.write(latest) }
                spec = result
                repoName = ""
                ThoughtStore.update(t.id) { it.copy(spec = result) }
            } catch (e: Exception) {
                error = e.message ?: "Couldn't write the spec"
            } finally {
                writing = false
            }
        }
    }

    fun saveLink(repoName: String) {
        val url = Handoff.repoUrl(linkText)
        if (url == null) {
            linkError = "That doesn't look like a GitHub repo link, like https://github.com/you/$repoName"
            return
        }
        linkError = null
        linkText = ""
        ThoughtStore.update(t.id) {
            it.copy(
                repoUrl = url,
                status = Status.ACTIVE,
                nextStep = it.nextStep.ifBlank { "Open Claude Code on ${url.substringAfterLast('/')} and paste the build prompt" },
                notes = (it.notes.trimEnd() + "\n\nRepo: $url").trim(),
            )
        }
    }

    Panel {
        Column {
            SectionLabel("Build it")

            if (spec.isBlank()) {
                Text(
                    "Turn this into a one-page spec, then hand it over to have its GitHub repo made.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                if (writing) {
                    Working("Writing the spec on the Nexus hub…")
                } else if (!cfg.aiReady) {
                    SetupHint("Add the Nexus hub's address in Settings first.", onNeedSetup)
                } else {
                    Button(onClick = { writeSpec() }) {
                        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Write a spec")
                    }
                }
            } else {
                OutlinedTextField(
                    value = spec,
                    onValueChange = { v -> spec = v; ThoughtStore.update(t.id) { it.copy(spec = v) } },
                    label = { Text("Spec (edit freely)") },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    minLines = 6,
                    maxLines = 22,
                    enabled = !writing,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (writing) {
                        Working("Rewriting…")
                    } else {
                        TextButton(onClick = { if (cfg.aiReady) confirmRewrite = true else onNeedSetup?.invoke() }) {
                            Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Rewrite")
                        }
                        TextButton(onClick = {
                            context.startActivity(Intent.createChooser(
                                Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_SUBJECT, SpecWriter.nameFrom(spec) ?: t.title)
                                    .putExtra(Intent.EXTRA_TEXT, spec),
                                "Share spec",
                            ))
                        }) {
                            Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Share")
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                if (t.repoUrl.isNotBlank()) {
                    RepoDone(
                        t.repoUrl,
                        onOpen = { uri.openUri(it) },
                        onCopy = { clipboard.setText(AnnotatedString(it)) },
                        onChange = { linkText = t.repoUrl; ThoughtStore.update(t.id) { it.copy(repoUrl = "") } },
                    )
                } else {
                    val suggested = SpecWriter.nameFrom(spec) ?: t.title.take(40)
                    val nameText = repoName.ifBlank { suggested }
                    val repo = SpecWriter.repoName(nameText)
                    val handoff = Handoff.prompt(repo, spec, androidApp = t.kind == Kind.APP)
                    var copied by remember(t.id, handoff) { mutableStateOf(false) }
                    Text("Hand it over", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Orbit doesn't make repos itself. Copy the hand-off for whoever makes your repos, like Helios or Claude Code, then paste the repo's link here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = nameText,
                        onValueChange = { repoName = it },
                        label = { Text("App name") },
                        supportingText = { Text("Repo: $repo") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { clipboard.setText(AnnotatedString(handoff)); copied = true }) {
                            Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                            Text(if (copied) "Copied" else "Copy hand-off")
                        }
                        OutlinedButton(onClick = {
                            context.startActivity(Intent.createChooser(
                                Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_SUBJECT, "New repo: $repo")
                                    .putExtra(Intent.EXTRA_TEXT, handoff),
                                "Hand over the spec",
                            ))
                        }) {
                            Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Share hand-off")
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = linkText,
                        onValueChange = { linkText = it; linkError = null },
                        label = { Text("Repo link, once it's made") },
                        placeholder = { Text("https://github.com/you/$repo") },
                        isError = linkError != null,
                        supportingText = linkError?.let { msg -> @Composable { Text(msg) } },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { saveLink(repo) }, enabled = linkText.isNotBlank()) {
                        Icon(Icons.Rounded.Link, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Save link")
                    }
                }
            }

            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (confirmRewrite) {
        AlertDialog(
            onDismissRequest = { confirmRewrite = false },
            title = { Text("Write a fresh spec?") },
            text = { Text("This replaces the current spec, including your edits. It uses the latest thought, notes and tags.") },
            confirmButton = { TextButton(onClick = { confirmRewrite = false; writeSpec() }) { Text("Rewrite") } },
            dismissButton = { TextButton(onClick = { confirmRewrite = false }) { Text("Keep it") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RepoDone(url: String, onOpen: (String) -> Unit, onCopy: (String) -> Unit, onChange: () -> Unit) {
    var copied by remember(url) { mutableStateOf(false) }
    Text("Repo ready", style = MaterialTheme.typography.titleSmall)
    Text(url.removePrefix("https://"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
    Spacer(Modifier.height(4.dp))
    Text(
        "Next: paste the build prompt into Claude Code. The first release has an APK you install once, and after that it updates itself.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(10.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onCopy(Handoff.buildPrompt(url)); copied = true }) {
            Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text(if (copied) "Copied" else "Copy build prompt")
        }
        OutlinedButton(onClick = { onOpen(url) }) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Open repo")
        }
        OutlinedButton(onClick = { onOpen("$url/releases") }) { Text("Releases") }
        TextButton(onClick = onChange) { Text("Change link") }
    }
}

@Composable
private fun Working(label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SetupHint(text: String, onNeedSetup: (() -> Unit)?) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (onNeedSetup != null) {
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = onNeedSetup) { Text("Open settings") }
    }
}
