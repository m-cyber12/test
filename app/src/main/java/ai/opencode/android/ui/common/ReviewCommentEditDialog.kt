package ai.opencode.android.ui.common

import ai.opencode.android.R
import ai.opencode.android.client.ReviewComments
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.res.stringResource

/**
 * 2026-12-07 (owner): the page a comment opens when it is tapped. The comment can be edited and saved, or removed.
 * Saving a blank comment is not allowed; Remove deletes it at once.
 */
@Composable
fun ReviewCommentEditDialog(
    comment: ReviewComments.Comment,
    onSave: (String) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(comment.id) { mutableStateOf(comment.text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.changes_comment_edit_title, comment.line)) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text(stringResource(R.string.changes_comment_hint)) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = draft.isNotBlank(),
                onClick = { onSave(draft.trim()) },
            ) {
                Text(stringResource(R.string.changes_comment_save))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onRemove) {
                    Text(stringResource(R.string.changes_comment_remove), color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.changes_comment_cancel))
                }
            }
        },
    )
}
