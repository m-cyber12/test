package ai.opencode.android.ui.chat

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Create
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import ai.opencode.android.R
import ai.opencode.android.ui.common.IncognitoGlyph
import ai.opencode.android.ui.theme.ChatTheme

const val TAG_NEW_MENU_CONVERSATION = "new_menu_conversation"
const val TAG_NEW_MENU_WORKFLOW = "new_menu_workflow"
const val TAG_NEW_MENU_INCOGNITO = "new_menu_incognito"

/**
 * The small menu behind New (2026-11-30, owner): three options. A Chat is an ordinary chat. A
 * Workflow starts a chat that carries the chosen workflow as system-level instructions. An
 * Incognito Chat works like a Chat but is never saved, listed or kept after it ends.
 */
@Composable
fun NewChatMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onConversation: () -> Unit,
    onWorkflow: () -> Unit,
    onIncognito: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.new_menu_conversation)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Create,
                    contentDescription = null,
                    tint = ChatTheme.chat.muted,
                    modifier = Modifier.size(18.dp).clearAndSetSemantics { },
                )
            },
            onClick = onConversation,
            modifier = Modifier.semantics { testTag = TAG_NEW_MENU_CONVERSATION },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.new_menu_workflow)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.List,
                    contentDescription = null,
                    tint = ChatTheme.chat.attention,
                    modifier = Modifier.size(18.dp).clearAndSetSemantics { },
                )
            },
            onClick = onWorkflow,
            modifier = Modifier.semantics { testTag = TAG_NEW_MENU_WORKFLOW },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.new_menu_incognito)) },
            leadingIcon = {
                Icon(
                    imageVector = IncognitoGlyph,
                    contentDescription = null,
                    tint = ChatTheme.chat.muted,
                    modifier = Modifier.size(18.dp).clearAndSetSemantics { },
                )
            },
            onClick = onIncognito,
            modifier = Modifier.semantics { testTag = TAG_NEW_MENU_INCOGNITO },
        )
    }
}
