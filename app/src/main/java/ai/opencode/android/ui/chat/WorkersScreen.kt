package ai.opencode.android.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.opencode.android.R
import ai.opencode.android.ui.common.AppTopBar
import ai.opencode.android.ui.theme.ChatTheme
import ai.opencode.android.ui.theme.MonoSmall
import ai.opencode.android.workflow.Worker
import ai.opencode.android.workflow.WorkflowAgents

/**
 * The dedicated Workers page (2026-11-29, owner): the list of workers as plain cards, and an editor
 * for one worker (name, duty, model, thinking level, save, remove). Pure: everything comes in as
 * parameters, and every change goes out through [onSave], so the app keeps the one save path.
 *
 * [variantsFor] maps each model ("provider/model") to its thinking levels.
 */
@Composable
fun WorkersScreen(
    workers: List<Worker>,
    modelOptions: List<String>,
    variantsFor: Map<String, List<String>>,
    onSave: (List<Worker>) -> Unit,
    onBack: () -> Unit,
) {
    // null = the list; -1 = a new worker; otherwise the index of the worker being edited.
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    val current = editing
    // The editor is one level deeper than the list: back closes the editor first.
    BackHandler(enabled = current != null) { editing = null }

    Column(Modifier.fillMaxSize()) {
        AppTopBar(
            title = stringResource(R.string.workers_page_title),
            onBack = { if (current != null) editing = null else onBack() },
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (current == null) {
                WorkerList(workers = workers, onOpen = { index -> editing = index }, onAdd = { editing = -1 })
            } else {
                WorkerEditor(
                    initial = workers.getOrNull(current),
                    modelOptions = modelOptions,
                    variantsFor = variantsFor,
                    onCancel = { editing = null },
                    onSave = { worker ->
                        val next = if (current < 0) {
                            workers + worker
                        } else {
                            workers.mapIndexed { i, w -> if (i == current) worker else w }
                        }
                        onSave(next)
                        editing = null
                    },
                    onRemove = if (current >= 0) {
                        {
                            onSave(workers.filterIndexed { i, _ -> i != current })
                            editing = null
                        }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

@Composable
private fun WorkerList(
    workers: List<Worker>,
    onOpen: (Int) -> Unit,
    onAdd: () -> Unit,
) {
    val chat = ChatTheme.chat
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        Text(
            text = stringResource(R.string.workers_page_body),
            style = MaterialTheme.typography.bodySmall,
            color = chat.muted,
        )
        Spacer(Modifier.height(16.dp))
        if (workers.isEmpty()) {
            Text(
                text = stringResource(R.string.workflow_workers_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = chat.muted,
            )
        } else {
            workers.withIndex().toList().chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { indexed ->
                        WorkerCard(
                            name = indexed.value.name,
                            onClick = { onOpen(indexed.index) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.workflow_add))
        }
    }
}

/** A rectangular card that shows only the worker's name. Tapping it opens the editor. */
@Composable
private fun WorkerCard(
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chat = ChatTheme.chat
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(chat.toolContainer)
            .border(1.dp, chat.toolBorder, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleSmall,
            color = chat.onToolContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WorkerEditor(
    initial: Worker?,
    modelOptions: List<String>,
    variantsFor: Map<String, List<String>>,
    onCancel: () -> Unit,
    onSave: (Worker) -> Unit,
    onRemove: (() -> Unit)?,
) {
    val chat = ChatTheme.chat
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var duty by rememberSaveable { mutableStateOf(initial?.duty.orEmpty()) }
    var model by rememberSaveable { mutableStateOf(initial?.model.orEmpty()) }
    var variant by rememberSaveable { mutableStateOf(initial?.variant.orEmpty()) }
    val levels = variantsFor[model].orEmpty()
    val candidate = Worker(
        name = name.trim(),
        duty = duty.trim(),
        model = model,
        variant = if (variant in levels) variant else "",
    )
    val problems = WorkflowAgents.problems(listOf(candidate))
    val shownProblem = if (name.isBlank() && duty.isBlank() && model.isBlank()) "" else problems.firstOrNull().orEmpty()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.workflow_name_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = duty,
            onValueChange = { duty = it },
            label = { Text(stringResource(R.string.workflow_duty_hint)) },
            minLines = 3,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.workers_field_model),
            style = MaterialTheme.typography.labelLarge,
            color = chat.muted,
        )
        Spacer(Modifier.height(6.dp))
        if (modelOptions.isEmpty()) {
            Text(
                text = stringResource(R.string.workflow_no_starred),
                style = MaterialTheme.typography.bodySmall,
                color = chat.muted,
            )
        } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                modelOptions.forEach { option ->
                    val selected = option == model
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) chat.toolContainer else Color.Transparent)
                            .clickable {
                                model = option
                                if (variant !in variantsFor[option].orEmpty()) variant = ""
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = option,
                            style = MonoSmall,
                            color = if (selected) MaterialTheme.colorScheme.primary else chat.onToolContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp).clearAndSetSemantics { },
                            )
                        }
                    }
                }
            }
        }

        if (levels.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.workers_field_thinking),
                style = MaterialTheme.typography.labelLarge,
                color = chat.muted,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LevelChip(
                    label = stringResource(R.string.workers_thinking_default),
                    selected = variant.isEmpty(),
                    onClick = { variant = "" },
                )
                levels.forEach { level ->
                    LevelChip(label = level, selected = variant == level, onClick = { variant = level })
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        if (shownProblem.isNotEmpty()) {
            Text(
                text = shownProblem,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(10.dp))
        }
        Button(
            onClick = { onSave(candidate) },
            enabled = problems.isEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.workflow_save))
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.workflow_cancel))
        }
        if (onRemove != null) {
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onRemove, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.workflow_remove), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** One thinking level, as a small pill. The selected one is filled with the card colour. */
@Composable
private fun LevelChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val chat = ChatTheme.chat
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(if (selected) chat.toolContainer else Color.Transparent)
            .border(1.dp, chat.toolBorder, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else chat.onToolContainer,
            maxLines = 1,
        )
    }
}
