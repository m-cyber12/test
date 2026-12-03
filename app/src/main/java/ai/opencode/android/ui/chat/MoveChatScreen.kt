package ai.opencode.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.opencode.android.R
import ai.opencode.android.client.AppMode
import ai.opencode.android.client.MoveOptions
import ai.opencode.android.ui.common.AppTopBar
import ai.opencode.android.ui.theme.ChatTheme

/**
 * The Move page (2026-12-03, owner, item 1): where the chat goes, and what the move carries. Tapping a destination
 * moves the chat with the options as they are switched now. The options are the owner's: keep the original, the
 * attachments, and the project context.
 */
@Composable
fun MoveChatScreen(
    chatTitle: String,
    modeTarget: AppMode?,
    projects: List<Pair<String, String>>,
    onMoveMode: (AppMode, MoveOptions) -> Unit,
    onMoveToProject: (String, MoveOptions) -> Unit,
    onBack: () -> Unit,
) {
    var keepOriginal by rememberSaveable { mutableStateOf(false) }
    var attachments by rememberSaveable { mutableStateOf(true) }
    var context by rememberSaveable { mutableStateOf(true) }
    val options = MoveOptions(keepOriginal = keepOriginal, attachments = attachments, context = context)
    val chat = ChatTheme.chat

    Column(Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.move_page_title), onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = chatTitle,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.move_destination_heading),
                style = MaterialTheme.typography.labelLarge,
                color = chat.muted,
            )
            if (modeTarget == null && projects.isEmpty()) {
                Text(
                    text = stringResource(R.string.move_no_destination),
                    style = MaterialTheme.typography.bodyMedium,
                    color = chat.muted,
                )
            }
            if (modeTarget != null) {
                DestinationRow(
                    label = ai.opencode.android.ui.chat.appModeLabel(modeTarget),
                    tag = "move_destination_mode",
                ) { onMoveMode(modeTarget, options) }
            }
            for ((name, directory) in projects) {
                DestinationRow(label = name, tag = "move_destination_project") { onMoveToProject(directory, options) }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.move_options_heading),
                style = MaterialTheme.typography.labelLarge,
                color = chat.muted,
            )
            OptionRow(
                title = stringResource(R.string.move_option_keep_title),
                body = stringResource(R.string.move_option_keep_body),
                checked = keepOriginal,
                onChange = { keepOriginal = it },
                tag = "move_option_keep",
            )
            OptionRow(
                title = stringResource(R.string.move_option_attachments_title),
                body = stringResource(R.string.move_option_attachments_body),
                checked = attachments,
                onChange = { attachments = it },
                tag = "move_option_attachments",
            )
            OptionRow(
                title = stringResource(R.string.move_option_context_title),
                body = stringResource(R.string.move_option_context_body),
                checked = context,
                onChange = { context = it },
                tag = "move_option_context",
            )
        }
    }
}

/** One place the chat can go: a card with its name and an arrow. */
@Composable
private fun DestinationRow(label: String, tag: String, onClick: () -> Unit) {
    val chat = ChatTheme.chat
    Surface(
        onClick = onClick,
        color = chat.toolContainer,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, chat.toolBorder),
        modifier = Modifier.fillMaxWidth().semantics { testTag = tag },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = chat.muted,
                modifier = Modifier.size(18.dp).clearAndSetSemantics { },
            )
        }
    }
}

/** One option: its name and what it does, with a switch. */
@Composable
private fun OptionRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit, tag: String) {
    val chat = ChatTheme.chat
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(text = body, style = MaterialTheme.typography.bodySmall, color = chat.muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier.semantics { testTag = tag },
        )
    }
}
