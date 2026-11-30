package ai.opencode.android.ui.workflow

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ai.opencode.android.R
import ai.opencode.android.client.OpenCodeApi
import ai.opencode.android.ui.common.AppTopBar
import ai.opencode.android.ui.theme.ChatTheme
import ai.opencode.android.workflow.WorkflowTemplate

const val TAG_WORKFLOW_CREATE_FIELD = "workflow_create_field"
const val TAG_WORKFLOW_CREATE_BUTTON = "workflow_create_button"
const val TAG_WORKFLOW_REVIEW_USE = "workflow_review_use"
const val TAG_WORKFLOW_REVIEW_EDIT = "workflow_review_edit"
const val TAG_WORKFLOW_REVIEW_REGENERATE = "workflow_review_regenerate"

/**
 * What the builder keeps while the user moves between its pages: the request, the model chosen for it,
 * and the configuration the model produced. It survives leaving the page, so nothing is lost on a detour.
 */
data class WorkflowBuilderDraft(
    val request: String = "",
    val model: OpenCodeApi.ModelRef? = null,
    val template: WorkflowTemplate? = null,
)

private enum class BuilderPage { Input, Generating, Review, Edit }

/**
 * Create Custom Workflow (2026-11-30, owner): a description, the model selector and "Create Workflow". The
 * reply is an executable configuration, shown on a review page with Use Workflow, Edit Workflow and Regenerate.
 * Use Workflow approves it: it is saved, listed in Discovery, and starts a workflow chat.
 */
@Composable
fun WorkflowCreateScreen(
    draft: WorkflowBuilderDraft,
    onDraftChange: (WorkflowBuilderDraft) -> Unit,
    modelPicker: @Composable (current: OpenCodeApi.ModelRef?, onPick: (OpenCodeApi.ModelRef) -> Unit) -> Unit,
    generate: suspend (String, OpenCodeApi.ModelRef) -> WorkflowTemplate,
    onUse: (WorkflowTemplate) -> Unit,
    onBack: () -> Unit,
) {
    var page by remember {
        mutableStateOf(if (draft.template != null) BuilderPage.Review else BuilderPage.Input)
    }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun create(request: String, model: OpenCodeApi.ModelRef) {
        failed = false
        page = BuilderPage.Generating
        scope.launch {
            runCatching { generate(request, model) }
                .onSuccess { t ->
                    onDraftChange(WorkflowBuilderDraft(request = request, model = model, template = t))
                    page = BuilderPage.Review
                }
                .onFailure {
                    // The reason stays out of the UI: one plain sentence, and the user can try again.
                    failed = true
                    page = BuilderPage.Input
                }
        }
    }

    fun back() {
        when (page) {
            BuilderPage.Edit -> page = BuilderPage.Review
            BuilderPage.Review -> page = BuilderPage.Input
            BuilderPage.Input, BuilderPage.Generating -> onBack()
        }
    }

    BackHandler { back() }

    val title = when (page) {
        BuilderPage.Review -> stringResource(R.string.workflow_review_title)
        BuilderPage.Edit -> stringResource(R.string.workflow_edit_title)
        BuilderPage.Input, BuilderPage.Generating -> stringResource(R.string.workflow_create_title)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = title, onBack = { back() })
        AnimatedContent(
            targetState = page,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
            label = "workflow builder page",
        ) { current ->
            when (current) {
                BuilderPage.Input -> InputPage(
                    request = draft.request,
                    onRequestChange = { onDraftChange(draft.copy(request = it)) },
                    model = draft.model,
                    onPickModel = { onDraftChange(draft.copy(model = it)) },
                    modelPicker = modelPicker,
                    failed = failed,
                    onCreate = {
                        val model = draft.model
                        if (model != null && draft.request.isNotBlank()) create(draft.request.trim(), model)
                    },
                )
                BuilderPage.Generating -> GeneratingPage()
                BuilderPage.Review -> draft.template?.let { t ->
                    ReviewPage(
                        template = t,
                        onUse = { onUse(t) },
                        onEdit = { page = BuilderPage.Edit },
                        onRegenerate = {
                            val model = draft.model
                            if (model != null) create(draft.request, model)
                        },
                    )
                }
                BuilderPage.Edit -> draft.template?.let { t ->
                    EditPage(
                        template = t,
                        onSave = { edited ->
                            onDraftChange(draft.copy(template = edited))
                            page = BuilderPage.Review
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun InputPage(
    request: String,
    onRequestChange: (String) -> Unit,
    model: OpenCodeApi.ModelRef?,
    onPickModel: (OpenCodeApi.ModelRef) -> Unit,
    modelPicker: @Composable (current: OpenCodeApi.ModelRef?, onPick: (OpenCodeApi.ModelRef) -> Unit) -> Unit,
    failed: Boolean,
    onCreate: () -> Unit,
) {
    val chat = ChatTheme.chat
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Text(
            text = stringResource(R.string.workflow_create_label),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = request,
            onValueChange = onRequestChange,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { testTag = TAG_WORKFLOW_CREATE_FIELD },
            shape = RoundedCornerShape(18.dp),
            minLines = 4,
            placeholder = { Text(stringResource(R.string.workflow_create_placeholder), color = chat.muted) },
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.workflow_create_model),
            style = MaterialTheme.typography.labelLarge,
            color = chat.muted,
        )
        Spacer(Modifier.height(6.dp))
        modelPicker(model, onPickModel)
        if (failed) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.workflow_create_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onCreate,
            enabled = request.isNotBlank() && model != null,
            shape = RoundedCornerShape(percent = 50),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { testTag = TAG_WORKFLOW_CREATE_BUTTON },
        ) {
            Text(stringResource(R.string.workflow_create_button))
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun GeneratingPage() {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.workflow_create_busy),
            style = MaterialTheme.typography.bodyMedium,
            color = ChatTheme.chat.muted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ReviewPage(
    template: WorkflowTemplate,
    onUse: () -> Unit,
    onEdit: () -> Unit,
    onRegenerate: () -> Unit,
) {
    val chat = ChatTheme.chat
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Text(
            text = template.name,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Text(text = template.category, style = MaterialTheme.typography.bodyMedium, color = chat.muted)
        DetailSection(stringResource(R.string.workflow_section_description)) {
            Text(text = template.description, style = MaterialTheme.typography.bodyMedium)
        }
        DetailSection(stringResource(R.string.workflow_section_steps)) {
            template.steps.forEachIndexed { i, step ->
                ListLine(marker = "${i + 1}.", text = step)
            }
        }
        DetailSection(stringResource(R.string.workflow_section_config)) {
            Text(
                text = stringResource(R.string.workflow_section_starts),
                style = MaterialTheme.typography.labelLarge,
                color = chat.muted,
            )
            Text(text = template.trigger, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.workflow_section_output),
                style = MaterialTheme.typography.labelLarge,
                color = chat.muted,
            )
            template.expectedOutput.forEach { line -> ListLine(marker = "\u2022", text = line) }
            if (template.requirements.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.workflow_section_requirements),
                    style = MaterialTheme.typography.labelLarge,
                    color = chat.muted,
                )
                template.requirements.forEach { line -> ListLine(marker = "\u2022", text = line) }
            }
        }
        Spacer(Modifier.height(22.dp))
        Button(
            onClick = onUse,
            shape = RoundedCornerShape(percent = 50),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { testTag = TAG_WORKFLOW_REVIEW_USE },
        ) {
            Text(stringResource(R.string.workflow_use_button))
        }
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onEdit,
                shape = RoundedCornerShape(percent = 50),
                modifier = Modifier
                    .weight(1f)
                    .semantics { testTag = TAG_WORKFLOW_REVIEW_EDIT },
            ) {
                Text(stringResource(R.string.workflow_edit_button))
            }
            OutlinedButton(
                onClick = onRegenerate,
                shape = RoundedCornerShape(percent = 50),
                modifier = Modifier
                    .weight(1f)
                    .semantics { testTag = TAG_WORKFLOW_REVIEW_REGENERATE },
            ) {
                Text(stringResource(R.string.workflow_regenerate_button))
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun EditPage(template: WorkflowTemplate, onSave: (WorkflowTemplate) -> Unit) {
    var name by remember(template.id) { mutableStateOf(template.name) }
    var description by remember(template.id) { mutableStateOf(template.description) }
    var trigger by remember(template.id) { mutableStateOf(template.trigger) }
    var steps by remember(template.id) { mutableStateOf(template.steps.joinToString("\n")) }
    var output by remember(template.id) { mutableStateOf(template.expectedOutput.joinToString("\n")) }
    var requirements by remember(template.id) { mutableStateOf(template.requirements.joinToString("\n")) }

    val stepList = linesOf(steps)
    val outputList = linesOf(output)
    val requirementList = linesOf(requirements)
    val valid = name.isNotBlank() && description.isNotBlank() && stepList.isNotEmpty() && outputList.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        EditField(stringResource(R.string.workflow_edit_name), name, { name = it }, singleLine = true)
        EditField(stringResource(R.string.workflow_edit_description), description, { description = it }, minLines = 3)
        EditField(stringResource(R.string.workflow_edit_trigger), trigger, { trigger = it }, singleLine = true)
        EditField(stringResource(R.string.workflow_edit_steps), steps, { steps = it }, minLines = 4)
        EditField(stringResource(R.string.workflow_edit_output), output, { output = it }, minLines = 2)
        EditField(stringResource(R.string.workflow_edit_requirements), requirements, { requirements = it }, minLines = 2)
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = {
                onSave(
                    template.copy(
                        name = name.trim().take(40),
                        description = description.trim(),
                        trigger = trigger.trim(),
                        steps = stepList,
                        expectedOutput = outputList,
                        requirements = requirementList,
                    ),
                )
            },
            enabled = valid,
            shape = RoundedCornerShape(percent = 50),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.workflow_save))
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun EditField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    singleLine: Boolean = false,
    minLines: Int = 1,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = singleLine,
        minLines = minLines,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    )
}

/** One item per non-blank line. */
private fun linesOf(text: String): List<String> =
    text.lines().map { it.trim() }.filter { it.isNotEmpty() }
