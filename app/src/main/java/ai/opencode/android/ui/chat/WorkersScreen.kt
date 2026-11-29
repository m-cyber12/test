package ai.opencode.android.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.opencode.android.R
import ai.opencode.android.client.Transcript
import ai.opencode.android.ui.common.AppTopBar
import ai.opencode.android.ui.theme.ChatTheme
import ai.opencode.android.ui.theme.MonoSmall
import ai.opencode.android.workflow.Worker
import ai.opencode.android.workflow.WorkflowAgents

/**
 * One subagent run as the live activity shows it: the worker, its state, the prompt the manager
 * sent, and the messages of the run's child session. Built from the transcript and never written
 * back, so the view cannot change the manager's conversation or the prompt.
 */
internal data class WorkerRun(
    val callID: String,
    val title: String,
    val status: String,
    val prompt: String,
    val messages: List<Transcript.Message>,
)

/** What a run is doing now, read from the newest part of its child session. */
internal enum class TaskKind { Waiting, Thinking, Writing, Tool, Done, Failed }

internal data class ActiveTask(val kind: TaskKind, val detail: String = "")

/**
 * The active task of a run (2026-11-29, owner): a running tool by its title, otherwise thinking or
 * writing from the newest part, otherwise done or failed from the run's own status. Read only.
 */
internal fun activeTaskOf(run: WorkerRun): ActiveTask {
    if (run.status == "completed") return ActiveTask(TaskKind.Done)
    if (run.status == "error") return ActiveTask(TaskKind.Failed)
    val parts = run.messages.flatMap { it.parts }
    val tool = parts.lastOrNull { it.type == "tool" && (it.status == "running" || it.status == "pending") }
    if (tool != null) return ActiveTask(TaskKind.Tool, tool.title.ifBlank { tool.tool })
    return when (parts.lastOrNull()?.type) {
        "reasoning" -> ActiveTask(TaskKind.Thinking)
        "text" -> ActiveTask(TaskKind.Writing)
        else -> ActiveTask(TaskKind.Waiting)
    }
}

/** The newest subagent runs of the manager's session (at most [limit]), with their child messages. */
internal fun workerRuns(
    snap: Transcript.Snapshot?,
    managerSession: String,
    workers: List<Worker>,
    limit: Int = 8,
): List<WorkerRun> {
    if (snap == null || managerSession.isEmpty()) return emptyList()
    val manager = snap.sessions.firstOrNull { it.sessionID == managerSession } ?: return emptyList()
    val info = SubagentInfo(workers, emptyMap())
    val calls = manager.messages.asReversed()
        .flatMap { m -> m.parts.asReversed().filter { it.tool == "subagent" && it.callID.isNotEmpty() } }
    return calls.take(limit).map { part ->
        val view = subagentView(part, info)
        val child = subagentSessionID(part).orEmpty()
        WorkerRun(
            callID = part.callID,
            title = view.title,
            status = part.status,
            prompt = view.prompt,
            messages = snap.sessions.firstOrNull { it.sessionID == child }?.messages.orEmpty(),
        )
    }
}

/**
 * The Subagent Configuration page (2026-11-29, owner): the worker cards, the editor for one worker
 * (name, duty, model, thinking level, save, remove), and a live activity view of the subagent runs.
 * Pure: everything comes in as parameters, and every change goes out through [onSave], so the app
 * keeps the one save path.
 *
 * [variantsFor] maps each model ("provider/model") to its thinking levels.
 */
@Composable
fun WorkersScreen(
    workers: List<Worker>,
    modelOptions: List<String>,
    variantsFor: Map<String, List<String>>,
    transcript: Transcript.Snapshot?,
    managerSession: String,
    onSave: (List<Worker>) -> Unit,
    onBack: () -> Unit,
) {
    // null = the list; -1 = a new worker; otherwise the index of the worker being edited.
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    val current = editing
    // The editor is one level deeper than the list: back closes the editor first.
    BackHandler(enabled = current != null) { editing = null }
    val runs = remember(transcript, managerSession, workers) { workerRuns(transcript, managerSession, workers) }

    Column(Modifier.fillMaxSize()) {
        AppTopBar(
            title = stringResource(R.string.workers_page_title),
            onBack = { if (current != null) editing = null else onBack() },
        )
        AnimatedContent(
            targetState = current,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                (fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 12 }) togetherWith fadeOut(tween(160))
            },
            label = "workers-page",
        ) { target ->
            if (target == null) {
                WorkerList(
                    workers = workers,
                    runs = runs,
                    onOpen = { index -> editing = index },
                    onAdd = { editing = -1 },
                )
            } else {
                WorkerEditor(
                    initial = workers.getOrNull(target),
                    modelOptions = modelOptions,
                    variantsFor = variantsFor,
                    onCancel = { editing = null },
                    onSave = { worker ->
                        val next = if (target < 0) {
                            workers + worker
                        } else {
                            workers.mapIndexed { i, w -> if (i == target) worker else w }
                        }
                        onSave(next)
                        editing = null
                    },
                    onRemove = if (target >= 0) {
                        {
                            onSave(workers.filterIndexed { i, _ -> i != target })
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
    runs: List<WorkerRun>,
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
                EnterMotion {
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
                }
                Spacer(Modifier.height(10.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.workflow_add))
        }

        Spacer(Modifier.height(28.dp))
        Text(
            text = stringResource(R.string.workers_activity_title),
            style = MaterialTheme.typography.titleSmall,
            color = chat.onToolContainer,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.workers_activity_body),
            style = MaterialTheme.typography.bodySmall,
            color = chat.muted,
        )
        Spacer(Modifier.height(12.dp))
        if (runs.isEmpty()) {
            Text(
                text = stringResource(R.string.workers_activity_empty),
                style = MaterialTheme.typography.bodySmall,
                color = chat.muted,
            )
        } else {
            runs.forEach { run ->
                key(run.callID) {
                    EnterMotion { LiveRunCard(run) }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

/**
 * A rectangular card with the worker's name only, centred. It lifts slightly while pressed, and
 * tapping it opens the editor.
 */
@Composable
private fun WorkerCard(
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chat = ChatTheme.chat
    val shape = RoundedCornerShape(12.dp)
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "worker-press",
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(chat.toolContainer)
            .border(1.dp, chat.toolBorder, shape)
            .clickable(interactionSource = source, indication = LocalIndication.current, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleSmall,
            color = chat.onToolContainer,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * One live run: the worker and its state, a progress line while it works, the prompt, then the
 * child session's messages. The messages follow the newest output and never take focus from the
 * manager's prompt.
 */
@Composable
private fun LiveRunCard(run: WorkerRun) {
    val chat = ChatTheme.chat
    val shape = RoundedCornerShape(12.dp)
    val running = run.status == "running" || run.status == "pending"
    val statusText = when (run.status) {
        "error" -> stringResource(R.string.workers_activity_failed)
        "completed" -> stringResource(R.string.workers_activity_done)
        "pending" -> stringResource(R.string.workers_activity_pending)
        else -> stringResource(R.string.workers_activity_running)
    }
    val task = activeTaskOf(run)
    val taskText = when (task.kind) {
        TaskKind.Waiting -> stringResource(R.string.workers_task_waiting)
        TaskKind.Thinking -> stringResource(R.string.workers_task_thinking)
        TaskKind.Writing -> stringResource(R.string.workers_task_writing)
        TaskKind.Tool -> stringResource(R.string.workers_task_tool, task.detail)
        TaskKind.Done -> stringResource(R.string.workers_task_done)
        TaskKind.Failed -> stringResource(R.string.workers_task_failed)
    }
    val scroll = rememberScrollState()
    // Follow the newest output while the run is still going.
    LaunchedEffect(run.messages) {
        if (scroll.maxValue > 0) scroll.animateScrollTo(scroll.maxValue)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(chat.toolContainer)
            .border(1.dp, chat.toolBorder, shape)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = run.title,
                style = MaterialTheme.typography.titleSmall,
                color = chat.onToolContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = if (run.status == "error") MaterialTheme.colorScheme.error else chat.muted,
            )
        }
        // The active task names what the run is doing right now, and updates as it changes.
        Spacer(Modifier.height(4.dp))
        Text(
            text = taskText,
            style = MaterialTheme.typography.labelMedium,
            color = if (task.kind == TaskKind.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        if (running) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (run.prompt.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = run.prompt,
                style = MaterialTheme.typography.bodySmall,
                color = chat.muted,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (run.messages.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(scroll),
            ) {
                run.messages.forEachIndexed { i, message ->
                    MessageRow(
                        message = message,
                        streaming = running && i == run.messages.lastIndex,
                        showHeader = false,
                        showFooter = false,
                    )
                }
            }
        }
    }
}

/** Fades and rises a block in the first time it appears, so new cards and runs feel placed, not popped in. */
@Composable
private fun EnterMotion(content: @Composable () -> Unit) {
    val state = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(
        visibleState = state,
        enter = fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 10 },
    ) {
        content()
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
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        // The remove control sits at the top, so it is reachable without scrolling.
        if (onRemove != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(40.dp),
                    colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.workers_remove_description),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.workflow_name_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = duty,
            onValueChange = { duty = it },
            label = { Text(stringResource(R.string.workflow_duty_hint)) },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(16.dp))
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
                    .heightIn(max = 220.dp)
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
            Spacer(Modifier.height(16.dp))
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

        Spacer(Modifier.height(16.dp))
        if (shownProblem.isNotEmpty()) {
            Text(
                text = shownProblem,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(10.dp))
        }
        // Cancel and Save share one line on the right; Cancel is compact.
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onCancel) {
                Text(stringResource(R.string.workflow_cancel))
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = { onSave(candidate) }, enabled = problems.isEmpty()) {
                Text(stringResource(R.string.workflow_save))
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
