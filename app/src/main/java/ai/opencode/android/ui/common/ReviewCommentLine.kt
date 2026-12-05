package ai.opencode.android.ui.common

import ai.opencode.android.R
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/**
 * 2026-12-06 (owner: an option to remove comments): one review comment under its line, with a Remove button at its end.
 * The comment is removed at once; the review's Send button counts what is left.
 */
@Composable
fun ReviewCommentLine(quote: String, onRemove: () -> Unit) {
    Row(
        modifier = Modifier.padding(start = 40.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = quote,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = onRemove,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier.semantics { testTag = "review_comment_remove" },
        ) {
            Text(
                text = stringResource(R.string.changes_comment_remove),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}
