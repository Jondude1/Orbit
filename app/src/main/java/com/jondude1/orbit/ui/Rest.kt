package com.jondude1.orbit.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.jondude1.orbit.data.Status
import com.jondude1.orbit.data.Thought
import com.jondude1.orbit.data.ThoughtStore

val RestStatuses = setOf(Status.DONE, Status.RELEASED, Status.NOT_HERE)

/**
 * Putting an idea to rest: Done, Let go or Not here, with an optional line
 * on why, so the archive remembers the reason and not just the verdict.
 */
@Composable
fun RestDialog(t: Thought, status: Status, onDismiss: () -> Unit, onRested: () -> Unit = {}) {
    var why by remember(t.id, status) { mutableStateOf("") }
    val repeatsDone = status == Status.DONE && t.repeats
    val title = when (status) {
        Status.DONE -> if (repeatsDone) "Done for this round" else "Mark it done"
        Status.RELEASED -> "Let it go"
        else -> "Not for here"
    }
    val hint = when (status) {
        Status.DONE -> "How it went, what you'd change"
        Status.RELEASED -> "Why it's not worth it"
        else -> "Why it doesn't fit this house or spot"
    }
    fun finish() {
        ThoughtStore.putToRest(t.id, status, why)
        onDismiss()
        onRested()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(t.title, style = MaterialTheme.typography.bodyLarge)
                if (repeatsDone) {
                    Text(
                        "It comes back when it's next due, with its steps unticked.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                OutlinedTextField(
                    value = why,
                    onValueChange = { why = it.replace('\n', ' ') },
                    label = { Text("One line on why (optional)") },
                    placeholder = { Text(hint) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { finish() }),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { finish() }) { Text(status.label) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
