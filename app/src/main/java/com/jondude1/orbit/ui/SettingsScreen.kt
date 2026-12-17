package com.jondude1.orbit.ui

import android.Manifest
import android.app.TimePickerDialog
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import com.jondude1.orbit.builder.BuildConfigState
import com.jondude1.orbit.builder.BuildSetup
import com.jondude1.orbit.BuildConfig
import com.jondude1.orbit.data.NoteStore
import com.jondude1.orbit.data.Orbit
import com.jondude1.orbit.data.Household
import com.jondude1.orbit.data.Settings
import com.jondude1.orbit.data.ThoughtStore
import com.jondude1.orbit.notify.ReviewScheduler
import com.jondude1.orbit.update.UpdateState
import com.jondude1.orbit.update.Updater
import java.time.LocalDate
import kotlin.math.roundToInt
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val s by Settings.state.collectAsState()
    val update by Updater.state.collectAsState()
    val me by Household.me.collectAsState()

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) Toast.makeText(context, "Notifications are off — Orbit can't nudge you.", Toast.LENGTH_LONG).show()
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            runCatching {
                val backup = NoteStore.exportTo(JSONObject(ThoughtStore.exportJson())).toString(2)
                context.contentResolver.openOutputStream(uri)?.use { it.write(backup.toByteArray()) }
            }.onSuccess { Toast.makeText(context, "Backup saved", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(context, "Couldn't save: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val json = context.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() } ?: ""
                val thoughts = ThoughtStore.importJson(json)
                val notes = if (json.trim().startsWith("{")) NoteStore.importFrom(JSONObject(json)) else 0
                thoughts to notes
            }.onSuccess { (thoughts, notes) ->
                val words = if (notes > 0) "Brought in $thoughts thoughts and $notes notes" else "Brought in $thoughts thoughts"
                Toast.makeText(context, words, Toast.LENGTH_SHORT).show()
            }
                .onFailure { Toast.makeText(context, "That file didn't look like an Orbit backup", Toast.LENGTH_LONG).show() }
        }
    }

    fun reschedule() = ReviewScheduler.schedule(context)

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 760.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Settings", style = MaterialTheme.typography.headlineMedium)

            SyncSettingsPanel()

            // A guest's device shows the house side only: no review, nudges, AI or backups.
            if (!me.guest) {
            Panel {
                Column {
                    SectionLabel("When ideas come back")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Review time", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Thoughts only resurface at this time, on the days below. Pick when you usually have a little headspace.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        OutlinedButton(onClick = {
                            TimePickerDialog(context, { _, h, m ->
                                Settings.update { it.copy(reviewHour = h, reviewMinute = m) }
                                reschedule()
                            }, s.reviewHour, s.reviewMinute, false).show()
                        }) { Text(Orbit.slotTimeText(s)) }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("Review days", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEachIndexed { i, label ->
                            val day = i + 1
                            FilterChip(
                                selected = day in s.reviewDays,
                                onClick = {
                                    Settings.update {
                                        val d = if (day in it.reviewDays) it.reviewDays - day else it.reviewDays + day
                                        it.copy(reviewDays = d.ifEmpty { setOf(day) })
                                    }
                                    reschedule()
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("Thoughts per review: ${s.perReview}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Small batches are easier to say yes to. You can always keep going.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = s.perReview.toFloat(),
                        onValueChange = { v -> Settings.update { it.copy(perReview = v.roundToInt()) } },
                        valueRange = 3f..12f,
                        steps = 8,
                    )
                    Text("Gentle limit on things in motion: ${s.focusLimit}", style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = s.focusLimit.toFloat(),
                        onValueChange = { v -> Settings.update { it.copy(focusLimit = v.roundToInt()) } },
                        valueRange = 1f..8f,
                        steps = 6,
                    )
                }
            }

            Panel {
                Column {
                    SectionLabel("Nudges")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Notify me at review time", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Only when something has actually come back around.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = s.notifications, onCheckedChange = { on ->
                            Settings.update { it.copy(notifications = on) }
                            if (on && Build.VERSION.SDK_INT >= 33 && !ReviewScheduler.canNotify(context)) {
                                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        })
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = {
                        if (Build.VERSION.SDK_INT >= 33 && !ReviewScheduler.canNotify(context)) {
                            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            ReviewScheduler.notifyIfDue(context, force = true)
                        }
                    }) { Text("Send a test nudge") }
                }
            }

            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel("Catch thoughts faster")
                    Tip("Quick Settings tile", "Swipe down twice, tap the pencil, and drag \"Catch a thought\" into your tiles. One tap from anywhere.")
                    Tip("Long-press the Orbit icon", "Jump straight to New thought, Voice thought or Review.")
                    Tip("Share to Orbit", "From any app (browser, YouTube, Reddit), tap Share → Orbit to save the link or text.")
                    Tip("Keyboard cover", "Ctrl + Enter saves what you've typed.")
                }
            }

            BuildSettingsPanel()

            Panel {
                Column {
                    SectionLabel("Backup")
                    Text(
                        "Nexus keeps a dated copy every day once sync is set up. A backup file is still handy now and then (Drive, Downloads, anywhere).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { exportLauncher.launch("orbit-backup-${LocalDate.now()}.json") }) { Text("Save backup") }
                        OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }) {
                            Text("Restore from file")
                        }
                    }
                }
            }

            }

            Panel {
                Column {
                    SectionLabel("Updates")
                    Text("Orbit ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    val u = update
                    Text(
                        when (u) {
                            UpdateState.Idle -> "Checks for new versions automatically."
                            UpdateState.Checking -> "Checking…"
                            UpdateState.UpToDate -> "You're on the latest version."
                            is UpdateState.Available -> "${u.release.tag} is ready to install."
                            is UpdateState.Downloading -> "Downloading ${(u.progress * 100).roundToInt()}%…"
                            is UpdateState.Error -> "Couldn't check: ${u.message}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    if (u is UpdateState.Available) {
                        Button(onClick = { Updater.downloadAndInstall(context, u.release) }) { Text("Install ${u.release.tag}") }
                    } else {
                        OutlinedButton(onClick = { Updater.check() }, enabled = u !is UpdateState.Checking && u !is UpdateState.Downloading) {
                            Text("Check for updates")
                        }
                    }
                }
            }
            Spacer(Modifier.fillMaxWidth().height(24.dp))
        }
    }
}

@Composable
private fun Tip(title: String, body: String) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BuildSettingsPanel() {
    val cfg by BuildSetup.state.collectAsState()

    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("AI")
            Text(
                "Expand, naming a photo and app specs all go to the Nexus hub over Tailscale. Hermes answers first, then the Nexus brain. Orbit keeps no keys or tokens; the hub holds them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = cfg.hubUrl,
                onValueChange = { v -> BuildSetup.update { it.copy(hubUrl = v) } },
                label = { Text("Nexus hub address") },
                placeholder = { Text(BuildConfigState.DEFAULT_HUB_URL) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            if (cfg.hubUrl.trim() != BuildConfigState.DEFAULT_HUB_URL) {
                TextButton(onClick = { BuildSetup.update { it.copy(hubUrl = BuildConfigState.DEFAULT_HUB_URL) } }) {
                    Text("Use the usual address")
                }
            }
            Text(
                "This device needs to be on Tailscale. Each card says who answered.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SyncSettingsPanel() {
    val cfg by BuildSetup.state.collectAsState()
    val me by Household.me.collectAsState()

    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("Sync")
            Text(
                if (me.guest) "You're signed in on Nexus as ${me.name.ifBlank { "a guest" }}. You can see the house side and add ideas to it."
                else "Keeps this device and your others in step through Orbit's sync service on Nexus, photos included. " +
                    "Nexus works out who you are from Tailscale, so there's nothing to sign in to.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SyncLine()
            OutlinedTextField(
                value = cfg.syncUrl,
                onValueChange = { v -> BuildSetup.update { it.copy(syncUrl = v) } },
                label = { Text("Nexus sync address") },
                placeholder = { Text(BuildConfigState.DEFAULT_SYNC_URL) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            if (cfg.syncUrl.trim() != BuildConfigState.DEFAULT_SYNC_URL) {
                TextButton(onClick = { BuildSetup.update { it.copy(syncUrl = BuildConfigState.DEFAULT_SYNC_URL) } }) {
                    Text("Use the usual address")
                }
            }
        }
    }
}
