package ai.opencode.android.ui.workflow

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ai.opencode.android.R
import ai.opencode.android.ui.common.AppTopBar
import ai.opencode.android.ui.theme.ChatTheme
import ai.opencode.android.workflow.CustomWorkflows
import ai.opencode.android.workflow.WorkflowTemplate
import ai.opencode.android.workflow.WorkflowTemplates
import androidx.compose.ui.text.style.TextOverflow

/**
 * Workflow Discovery (2026-11-29, owner; 2026-11-30 redesign): a two-column grid of the library's
 * workflows. A card opens the details page. Its "Use Workflow" button starts a workflow chat (see
 * WorkflowChats): the chat opens with the workflow applied as system-level configuration, and the
 * input stays empty for the user's prompt. The page keeps its own back step: details, then the grid, then the chat.
 */
@Composable
fun WorkflowDiscoveryScreen(
    onBack: () -> Unit,
    onUse: (WorkflowTemplate) -> Unit,
    onCreate: () -> Unit = {},
) {
    var openId by rememberSaveable { mutableStateOf("") }
    val open = WorkflowTemplates.byId(openId)
    BackHandler(enabled = open != null) { openId = "" }

    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(
            title = open?.name ?: stringResource(R.string.workflow_discovery_title),
            onBack = { if (open != null) openId = "" else onBack() },
        )
        AnimatedContent(
            targetState = open,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                fadeIn(tween(220)) togetherWith fadeOut(tween(160))
            },
            label = "workflow discovery page",
        ) { page ->
            if (page == null) {
                WorkflowGrid(onOpen = { openId = it.id }, onCreate = onCreate)
            } else {
                WorkflowDetails(
                    template = page,
                    custom = CustomWorkflows.byId(page.id) != null,
                    onUse = { onUse(page) },
                )
            }
        }
    }
}

@Composable
private fun WorkflowGrid(onOpen: (WorkflowTemplate) -> Unit, onCreate: () -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 2026-11-30 (owner): the workflows the user saved come first, each with a Custom tag; then the library;
        // then the way to make another one.
        val custom = CustomWorkflows.items
        val customIDs = custom.map { it.id }.toSet()
        items(custom + WorkflowTemplates.all, key = { it.id }) { template ->
            WorkflowCard(
                template = template,
                custom = template.id in customIDs,
                onClick = { onOpen(template) },
            )
        }
        item(key = "create_custom") {
            CreateCard(onClick = onCreate)
        }
    }
}

@Composable
private fun WorkflowCard(template: WorkflowTemplate, custom: Boolean, onClick: () -> Unit) {
    val chat = ChatTheme.chat
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .height(WORKFLOW_CARD_HEIGHT)
            .clickable(onClick = onClick)
            .semantics { testTag = "workflow_card_${template.id}" },
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = iconFor(template),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp).clearAndSetSemantics { },
                )
                if (custom) {
                    Spacer(Modifier.weight(1f))
                    CustomTag()
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = template.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = template.category,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = chat.muted,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = shortDescription(template),
                style = MaterialTheme.typography.bodySmall,
                color = chat.muted,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The last card of the grid: the same size as every workflow card (2026-11-30, owner). */
@Composable
private fun CreateCard(onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(WORKFLOW_CARD_HEIGHT)
            .clickable(onClick = onClick)
            .semantics { testTag = "workflow_card_create" },
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp).clearAndSetSemantics { },
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.workflow_create_card_title),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.workflow_create_card_body),
                style = MaterialTheme.typography.bodySmall,
                color = ChatTheme.chat.muted,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun WorkflowDetails(template: WorkflowTemplate, custom: Boolean, onUse: () -> Unit) {
    val chat = ChatTheme.chat
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        if (custom) {
            CustomTag()
            Spacer(Modifier.height(8.dp))
        }
        if (template.priority.isNotBlank()) {
            Text(
                text = stringResource(R.string.workflow_priority, template.priority),
                style = MaterialTheme.typography.labelLarge,
                color = chat.muted,
            )
            Spacer(Modifier.height(4.dp))
        }
        Text(
            text = template.category,
            style = MaterialTheme.typography.bodyMedium,
            color = chat.muted,
        )
        DetailSection(stringResource(R.string.workflow_section_description)) {
            Text(text = template.description, style = MaterialTheme.typography.bodyMedium)
        }
        DetailSection(stringResource(R.string.workflow_section_starts)) {
            Text(text = template.trigger, style = MaterialTheme.typography.bodyMedium)
        }
        DetailSection(stringResource(R.string.workflow_section_output)) {
            template.expectedOutput.forEach { line ->
                ListLine(marker = "\u2022", text = line)
            }
        }
        DetailSection(stringResource(R.string.workflow_section_tasks)) {
            template.steps.forEachIndexed { i, step ->
                ListLine(marker = "${i + 1}.", text = step)
            }
        }
        if (template.requirements.isNotEmpty()) {
            DetailSection(stringResource(R.string.workflow_section_requirements)) {
                template.requirements.forEach { line ->
                    ListLine(marker = "\u2022", text = line)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onUse,
            shape = RoundedCornerShape(percent = 50),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { testTag = "workflow_use_${template.id}" },
        ) {
            Text(stringResource(R.string.workflow_use_button))
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** One line of a list: a marker (a number or bullet) and the text. The text is catalogue copy, not UI copy. */
@Composable
internal fun CustomTag() {
    Surface(
        shape = RoundedCornerShape(percent = 50),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.semantics { testTag = TAG_WORKFLOW_CUSTOM_TAG },
    ) {
        Text(
            text = stringResource(R.string.workflow_custom_tag),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

const val TAG_WORKFLOW_CUSTOM_TAG = "workflow_custom_tag"

@Composable
internal fun ListLine(marker: String, text: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(text = marker, style = MaterialTheme.typography.bodyMedium, color = ChatTheme.chat.muted)
        Spacer(Modifier.width(8.dp))
        Text(text = text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun DetailSection(title: String, content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 18.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        content()
    }
}

/** The first sentence of the description, as the card's short text. */
internal fun shortDescription(template: WorkflowTemplate): String {
    val first = template.description.substringBefore(". ").trimEnd('.')
    return "$first."
}

/** One minimal icon per workflow, from the core icon set. */
private fun iconFor(template: WorkflowTemplate): ImageVector = when (template.id) {
    "autonomous-project-onboarding" -> Icons.Filled.Home
    "one-tap-bug-investigation" -> Icons.Filled.Warning
    "research-to-report" -> Icons.Filled.Edit
    "multi-agent-task-delegation" -> Icons.Filled.Person
    "daily-knowledge-capture" -> Icons.Filled.Favorite
    "document-to-deliverable" -> Icons.Filled.Create
    "personal-learning-assistant" -> Icons.Filled.Star
    "smart-download-organizer" -> Icons.Filled.Lock
    "fix-test-explain" -> Icons.Filled.Build
    "intelligent-code-review" -> Icons.Filled.Check
    "project-wide-refactoring" -> Icons.Filled.Refresh
    "git-release-assistant" -> Icons.Filled.Add
    else -> Icons.Filled.Star
}

/** Every workflow card has this exact size (2026-11-30, owner): the same width and height. */
private val WORKFLOW_CARD_HEIGHT = 196.dp
