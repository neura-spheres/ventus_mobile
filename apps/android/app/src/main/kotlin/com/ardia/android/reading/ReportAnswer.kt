package com.ardia.android.reading

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ardia.android.account.CloudKeys
import com.ardia.android.account.CloudProblem
import com.ardia.android.account.VentusCloud
import com.ardia.android.theme.MaterialType
import com.ardia.design.Corners
import kotlinx.coroutines.launch
import org.json.JSONObject

private val reasons = listOf("Offensive or hateful", "Sexual", "Dangerous or harmful", "Wrong or misleading", "Something else")

/** Google Play asks for a way to report what AI wrote without leaving the app. */
@Composable
internal fun ReportAnswer(feature: String, question: String, answer: String, writer: String) {
    if (!CloudKeys.built.ready) return
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text("Report") }
    if (open) ReportDialog(feature, question, answer, writer) { open = false }
}

@Composable
private fun ReportDialog(feature: String, question: String, answer: String, writer: String, close: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var reason by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun send(why: String) {
        busy = true
        problem = null
        scope.launch {
            try {
                val context = JSONObject().put("feature", feature).put("writer", writer).put("question", question.take(1_000)).put("answer", answer.take(12_000))
                VentusCloud.built(CloudKeys.built).report("ai_answer", listOf(why, note.trim()).filter(String::isNotEmpty).joinToString(": "), context)
                sent = true
            } catch (error: CloudProblem) {
                problem = error.message
            } finally {
                busy = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = close,
        shape = Corners.panel,
        title = { Text(if (sent) "Thanks for the report" else "Report this answer") },
        text = {
            if (sent) {
                Text("We’ll look at it and use it to make answers better.", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialType.bodyMedium, color = scheme.onSurfaceVariant)
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("What is wrong with it?", style = MaterialType.bodyMedium, color = scheme.onSurfaceVariant)
                    Column(Modifier.selectableGroup()) {
                        reasons.forEach { choice ->
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Corners.tile).selectable(choice == reason, enabled = !busy, role = Role.RadioButton) { reason = choice },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                RadioButton(choice == reason, onClick = null)
                                Text(choice, style = MaterialType.bodyLarge, color = scheme.onSurface)
                            }
                        }
                    }
                    OutlinedTextField(note, { note = it.take(1_000) }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("Details (optional)") }, maxLines = 4, shape = Corners.tile)
                    Text("This sends us the answer, ${if (feature == "Page summary") "the page’s title" else "what you searched for"}, and your reason. It doesn’t say who you are.", style = MaterialType.bodySmall, color = scheme.onSurfaceVariant)
                    problem?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialType.bodySmall, color = scheme.error) }
                }
            }
        },
        confirmButton = {
            if (sent) TextButton(onClick = close) { Text("Done") }
            else TextButton(enabled = reason != null && !busy, onClick = { reason?.let(::send) }) { Text(if (busy) "Sending…" else "Send Report") }
        },
        dismissButton = if (sent) null else ({ TextButton(onClick = close) { Text("Cancel") } }),
    )
}
