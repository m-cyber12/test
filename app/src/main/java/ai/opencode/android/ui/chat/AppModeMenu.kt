package ai.opencode.android.ui.chat

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Create
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import ai.opencode.android.R
import ai.opencode.android.client.AppMode
import ai.opencode.android.ui.theme.ChatTheme

const val TAG_MODE_AGENT = "mode_option_agent"
const val TAG_MODE_CHAT = "mode_option_chat"
const val TAG_MODE_WORKFLOW = "mode_option_workflow"

/** The name of a mode, as the drawer and the menu show it (2026-12-01). */
@Composable
fun appModeLabel(mode: AppMode): String = stringResource(
    when (mode) {
        AppMode.AGENT -> R.string.app_mode_agent
        AppMode.CHAT -> R.string.app_mode_chat
        AppMode.WORKFLOW -> R.string.app_mode_workflow
    },
)

/**
 * The mode menu at the top of the drawer (2026-12-01, owner). It uses the same dropdown as the New menu: one row
 * per mode, with the current one checked. Picking a row switches to that mode's experience.
 */
@Composable
fun AppModeMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    current: AppMode,
    onPick: (AppMode) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        ModeOption(AppMode.AGENT, Icons.Filled.Build, TAG_MODE_AGENT, current, onPick)
        ModeOption(AppMode.CHAT, Icons.Filled.Create, TAG_MODE_CHAT, current, onPick)
        ModeOption(AppMode.WORKFLOW, Icons.AutoMirrored.Filled.List, TAG_MODE_WORKFLOW, current, onPick)
    }
}

@Composable
private fun ModeOption(
    mode: AppMode,
    icon: ImageVector,
    tag: String,
    current: AppMode,
    onPick: (AppMode) -> Unit,
) {
    val chat = ChatTheme.chat
    DropdownMenuItem(
        text = { Text(appModeLabel(mode)) },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = chat.muted,
                modifier = Modifier.size(18.dp).clearAndSetSemantics { },
            )
        },
        trailingIcon = {
            if (mode == current) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = chat.attention,
                    modifier = Modifier.size(18.dp).clearAndSetSemantics { },
                )
            }
        },
        onClick = { onPick(mode) },
        modifier = Modifier.semantics { testTag = tag },
    )
}
