package ai.opencode.android.ui.common

import ai.opencode.android.R
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource

/**
 * 2026-12-05: the comment box for one line of a file. Shared by the Changes screen (hunks and created files) and the
 * sandbox viewer, so a comment is written the same way wherever it is made. The caller keeps the draft and decides
 * what an added comment does.
 */
@Composable
fun ReviewCommentDialog(
    line: Int,
    draft: String,
    onDraftChange: (String) -> Unit,
    onAdd: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.changes_comment_title, line)) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                placeholder = { Text(stringResource(R.string.changes_comment_hint)) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = draft.isNotBlank(),
                onClick = { onAdd(draft) },
            ) {
                Text(stringResource(R.string.changes_comment_add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.changes_comment_cancel))
            }
        },
    )
}
