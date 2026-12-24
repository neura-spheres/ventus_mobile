package com.ardia.android.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.ardia.android.theme.MaterialType
import com.ardia.design.Corners

/** Asks before something is deleted. Questions about one item can be turned off; those about [everything] always come up. */
class DeleteQuestion(
    val title: String,
    val detail: String? = null,
    val action: String = "Delete",
    val everything: Boolean = false,
    val delete: () -> Unit,
)

/** The one place that asks, shown over whatever screen the question came from. */
object DeleteQuestions {
    private const val SKIPS = "delete_without_asking"

    var asked by mutableStateOf<DeleteQuestion?>(null)
        private set
    var skips by mutableStateOf(false)
        private set

    fun load(context: Context) {
        skips = context.getSharedPreferences(GlassLook.FILE, Context.MODE_PRIVATE).getBoolean(SKIPS, false)
    }

    fun skip(context: Context, skips: Boolean) {
        this.skips = skips
        context.getSharedPreferences(GlassLook.FILE, Context.MODE_PRIVATE).edit { putBoolean(SKIPS, skips) }
    }

    fun ask(question: DeleteQuestion) {
        if (skips && !question.everything) question.delete() else asked = question
    }

    fun close() {
        asked = null
    }
}

@Composable
fun DeleteQuestionHost() {
    // A question belongs to the screen that asked it, and that is gone when Android builds the window again.
    DisposableEffect(Unit) { onDispose(DeleteQuestions::close) }
    val question = DeleteQuestions.asked ?: return
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var never by remember(question) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = DeleteQuestions::close,
        shape = Corners.panel,
        title = { Text(question.title, style = MaterialType.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                question.detail?.let { Text(it, style = MaterialType.bodyMedium, color = scheme.onSurfaceVariant) }
                if (!question.everything) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Corners.tile).toggleable(never, role = Role.Checkbox) { never = it },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Checkbox(never, onCheckedChange = null)
                        Text("Don’t ask again", style = MaterialType.bodyLarge, color = scheme.onSurface)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                DeleteQuestions.close()
                if (never) DeleteQuestions.skip(context, true)
                question.delete()
            }) { Text(question.action, color = scheme.error) }
        },
        dismissButton = { TextButton(onClick = DeleteQuestions::close) { Text("Cancel") } },
    )
}
