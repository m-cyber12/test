package ai.opencode.android.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Create
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ai.opencode.android.R
import ai.opencode.android.client.AppMode
import ai.opencode.android.client.CustomMode
import ai.opencode.android.client.CustomModeRefusal
import ai.opencode.android.ui.theme.ChatTheme

const val TAG_MODE_AGENT = "mode_option_agent"
const val TAG_MODE_CHAT = "mode_option_chat"
const val TAG_MODE_WORKFLOW = "mode_option_workflow"
const val TAG_MODE_CUSTOM_NEW = "mode_option_custom_new"
/** Each custom mode row is tagged with this prefix followed by the mode id. */
const val TAG_MODE_CUSTOM_PREFIX = "mode_option_custom_"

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
 *
 * Slice 5 (2026-12-02): custom modes are listed under Agent. Each one has an edit button, and a row at the end
 * creates a new one. A chat started from a custom mode runs as that mode until the user picks another mode.
 */
@Composable
fun AppModeMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    current: AppMode,
    onPick: (AppMode) -> Unit,
    customModes: List<CustomMode> = emptyList(),
    activeCustomMode: String? = null,
    onPickCustom: (String?) -> Unit = {},
    onSaveCustom: (String?, String, String, Int?, Boolean) -> CustomModeRefusal? = { _, _, _, _, _ -> null },
    onDeleteCustom: (String) -> Unit = {},
    undoableCustomModes: Set<String> = emptySet(),
    onUndoCustom: (String) -> CustomModeRefusal? = { null },
) {
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CustomMode?>(null) }
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        // 2026-12-02 (owner, item 5): Chat-style icons per mode.
        ModeOption(AppMode.AGENT, painterResource(R.drawable.ic_smiling_robot), TAG_MODE_AGENT, current, onPick)
        ModeOption(AppMode.CHAT, painterResource(R.drawable.ic_chat_bubble), TAG_MODE_CHAT, current, onPick)
        ModeOption(AppMode.WORKFLOW, painterResource(R.drawable.ic_workflow_flow), TAG_MODE_WORKFLOW, current, onPick)
        for (mode in customModes) {
            CustomModeOption(
                mode = mode,
                active = mode.id == activeCustomMode,
                onPick = {
                    onDismiss()
                    onPickCustom(mode.id)
                },
                onEdit = {
                    onDismiss()
                    editing = mode
                },
            )
        }
        CustomModeNewOption(onClick = {
            onDismiss()
            creating = true
        })
    }
    if (creating) {
        CustomModeDialog(
            existing = null,
            onDismiss = { creating = false },
            onSave = { name, instructions, steps, senior -> onSaveCustom(null, name, instructions, steps, senior) },
            onDelete = null,
            onUndo = null,
        )
    }
    val target = editing
    if (target != null) {
        CustomModeDialog(
            existing = target,
            onDismiss = { editing = null },
            onSave = { name, instructions, steps, senior ->
                onSaveCustom(target.id, name, instructions, steps, senior)
            },
            onDelete = {
                onDeleteCustom(target.id)
                editing = null
            },
            onUndo = if (target.id in undoableCustomModes) ({ onUndoCustom(target.id) }) else null,
        )
    }
}

@Composable
private fun ModeOption(
    mode: AppMode,
    icon: Painter,
    tag: String,
    current: AppMode,
    onPick: (AppMode) -> Unit,
) {
    val chat = ChatTheme.chat
    DropdownMenuItem(
        text = { Text(appModeLabel(mode)) },
        leadingIcon = {
            Icon(
                painter = icon,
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

@Composable
private fun CustomModeOption(
    mode: CustomMode,
    active: Boolean,
    onPick: () -> Unit,
    onEdit: () -> Unit,
) {
    val chat = ChatTheme.chat
    val editLabel = stringResource(R.string.custom_mode_edit_desc, mode.name)
    DropdownMenuItem(
        text = { Text(mode.name) },
        leadingIcon = {
            Icon(
                painter = painterResource(R.drawable.ic_smiling_robot),
                contentDescription = null,
                tint = chat.muted,
                modifier = Modifier.size(18.dp).clearAndSetSemantics { },
            )
        },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (active) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = chat.attention,
                        modifier = Modifier.size(18.dp).clearAndSetSemantics { },
                    )
                }
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(36.dp).semantics { contentDescription = editLabel },
                ) {
                    Icon(
                        imageVector = Icons.Filled.Create,
                        contentDescription = null,
                        tint = chat.muted,
                        modifier = Modifier.size(18.dp).clearAndSetSemantics { },
                    )
                }
            }
        },
        onClick = onPick,
        modifier = Modifier.semantics { testTag = TAG_MODE_CUSTOM_PREFIX + mode.id },
    )
}

@Composable
private fun CustomModeNewOption(onClick: () -> Unit) {
    val chat = ChatTheme.chat
    DropdownMenuItem(
        text = { Text(stringResource(R.string.app_mode_custom_new)) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                tint = chat.muted,
                modifier = Modifier.size(18.dp).clearAndSetSemantics { },
            )
        },
        onClick = onClick,
        modifier = Modifier.semantics { testTag = TAG_MODE_CUSTOM_NEW },
    )
}

/**
 * Create or edit a custom mode. [onSave] returns the refusal, or null when the mode is saved and the dialog closes.
 * [onDelete] is null for a new mode.
 */
@Composable
private fun CustomModeDialog(
    existing: CustomMode?,
    onDismiss: () -> Unit,
    onSave: (String, String, Int?, Boolean) -> CustomModeRefusal?,
    onDelete: (() -> Unit)?,
    /** 2026-12-02 (slice 5, Phase B): restores the values from before the latest change. Null when there is none. */
    onUndo: (() -> CustomModeRefusal?)?,
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var instructions by remember { mutableStateOf(existing?.instructions.orEmpty()) }
    var steps by remember { mutableStateOf(existing?.steps?.toString().orEmpty()) }
    var senior by remember { mutableStateOf(existing?.seniorEngineer ?: false) }
    var error by remember { mutableStateOf<CustomModeRefusal?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (existing == null) R.string.custom_mode_title_new else R.string.custom_mode_title_edit,
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.custom_mode_base_note),
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.custom_mode_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().semantics { testTag = "custom_mode_name" },
                )
                OutlinedTextField(
                    value = instructions,
                    onValueChange = { instructions = it },
                    label = { Text(stringResource(R.string.custom_mode_instructions)) },
                    supportingText = { Text(stringResource(R.string.custom_mode_instructions_hint)) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth().semantics { testTag = "custom_mode_instructions" },
                )
                OutlinedTextField(
                    value = steps,
                    onValueChange = { steps = it.filter { c -> c.isDigit() }.take(3) },
                    label = { Text(stringResource(R.string.custom_mode_steps)) },
                    supportingText = { Text(stringResource(R.string.custom_mode_steps_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().semantics { testTag = "custom_mode_steps" },
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.custom_mode_senior))
                        Text(
                            stringResource(R.string.custom_mode_senior_hint),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(
                        checked = senior,
                        onCheckedChange = { senior = it },
                        modifier = Modifier.semantics { testTag = "custom_mode_senior" },
                    )
                }
                error?.let { why ->
                    Text(
                        stringResource(customModeErrorText(why)),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val stepsText = steps.trim()
                    val parsed = if (stepsText.isEmpty()) null else stepsText.toIntOrNull()
                    if (stepsText.isNotEmpty() && parsed == null) {
                        error = CustomModeRefusal.STEPS_OUT_OF_RANGE
                    } else {
                        val refusal = onSave(name, instructions, parsed, senior)
                        if (refusal == null) onDismiss() else error = refusal
                    }
                },
                modifier = Modifier.semantics { testTag = "custom_mode_save" },
            ) {
                Text(stringResource(R.string.custom_mode_save))
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.semantics { testTag = "custom_mode_delete" },
                    ) {
                        Text(stringResource(R.string.custom_mode_delete))
                    }
                }
                if (onUndo != null) {
                    TextButton(
                        onClick = {
                            val why = onUndo()
                            if (why == null) onDismiss() else error = why
                        },
                        modifier = Modifier.semantics { testTag = "custom_mode_undo" },
                    ) {
                        Text(stringResource(R.string.custom_mode_undo))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.custom_mode_cancel))
                }
            }
        },
    )
}

/** The message for a refused create or edit. */
internal fun customModeErrorText(why: CustomModeRefusal): Int = when (why) {
    CustomModeRefusal.NOT_CLONEABLE -> R.string.custom_mode_err_base
    CustomModeRefusal.NAME_EMPTY -> R.string.custom_mode_err_name_empty
    CustomModeRefusal.NAME_TOO_LONG -> R.string.custom_mode_err_name_long
    CustomModeRefusal.NAME_RESERVED -> R.string.custom_mode_err_name_reserved
    CustomModeRefusal.NAME_TAKEN -> R.string.custom_mode_err_name_taken
    CustomModeRefusal.INSTRUCTIONS_TOO_LONG -> R.string.custom_mode_err_instructions
    CustomModeRefusal.STEPS_OUT_OF_RANGE -> R.string.custom_mode_err_steps
    CustomModeRefusal.ID_EXHAUSTED, CustomModeRefusal.NOT_FOUND -> R.string.custom_mode_err_generic
    CustomModeRefusal.PROPOSAL_UNREADABLE -> R.string.mode_proposal_err_unreadable
    CustomModeRefusal.NOTHING_TO_UNDO -> R.string.custom_mode_err_nothing_to_undo
}
