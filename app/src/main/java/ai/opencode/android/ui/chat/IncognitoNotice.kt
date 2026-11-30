package ai.opencode.android.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ai.opencode.android.R
import ai.opencode.android.ui.common.IncognitoGlyph
import ai.opencode.android.ui.theme.ChatTheme

const val TAG_INCOGNITO_NOTICE = "incognito_notice"

/**
 * The line above the messages of an Incognito Chat (2026-11-30, owner): it says the chat is
 * temporary, not saved to history, and deleted when the user leaves it.
 */
@Composable
fun IncognitoNotice() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .semantics { testTag = TAG_INCOGNITO_NOTICE },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = IncognitoGlyph,
            contentDescription = null,
            tint = ChatTheme.chat.muted,
            modifier = Modifier.size(16.dp).clearAndSetSemantics { },
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.incognito_notice),
            style = MaterialTheme.typography.labelSmall,
            color = ChatTheme.chat.muted,
            textAlign = TextAlign.Center,
        )
    }
}
