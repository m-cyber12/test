package ai.opencode.android.ui.common

import ai.opencode.android.R
import ai.opencode.android.ui.theme.MonoSmall
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 2026-12-07 (owner): a comment is one line in the same mono type as the code, under the line it belongs to. It has no
 * button. Tapping it opens the edit page, where the comment can be changed or removed.
 */
@Composable
fun ReviewCommentLine(quote: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.changes_comment_open), onClick = onClick)
            .semantics { testTag = "review_comment_line" },
    ) {
        // The same gutter as the line numbers (four digits), so the comment lines up with the code.
        Text(text = stringResource(R.string.review_comment_gutter), style = MonoSmall)
        Spacer(Modifier.width(6.dp))
        Text(
            text = quote,
            style = MonoSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
