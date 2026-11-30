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
import ai.opencode.android.ui.theme.ChatTheme

const val TAG_NEW_MENU_CONVERSATION = "new_menu_conversation"
const val TAG_NEW_MENU_WORKFLOW = "new_menu_workflow"

/**
 * The small menu behind New (2026-11-30, owner): exactly two options. A conversation is an ordinary
 * chat; a workflow starts a chat that carries the chosen workflow as system-level instructions.
 * The workflow icon is a list (the steps), so a workflow chat is recognisable in the session list.
 */
@Composable
fun NewChatMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onConversation: () -> Unit,
    onWorkflow: () -> Unit,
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
    }
}
