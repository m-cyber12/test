package ai.opencode.android.ui.chat

import ai.opencode.android.R
import ai.opencode.android.client.ModelRefCodec
import ai.opencode.android.client.OpenCodeApi
import ai.opencode.android.ui.common.rememberLoadingPulse
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The model quick switch, at the top of the chat.
 *
 * v11 (owner, B.107): the menu is a HALF-SCREEN SHEET now, sliding up from the
 * bottom the way Claude's model picker does, instead of a small popup. It is a
 * lazy list, so opening it composes only the first screenful: the owner's
 * "takes seconds to open with no feedback" was the whole catalog composed in a
 * popup on every open. The sheet appears on the tap itself (no waiting for the
 * list), and nothing about a collapsed group is composed at all.
 *
 * The order, top to bottom (v11, owner B.108):
 *  1. the CURRENT model, and its THINKING LEVEL as a row of chips right under it
 *     ("Model default" first, then the levels the server reports);
 *  2. "Free Models" (Zen), collapsible, collapsed by default (2026-11-29);
 *  3. the STARRED models - the only models this menu lists. Every other model of
 *     every provider stays out of the menu (owner, 2026-11-18: "just started
 *     models, no provider models"). Stars are set in Settings' Models card;
 *  4. one "Manage models" entry, which opens Settings.
 *
 * There are no provider groups, no per-model triangles and no inline level lists.
 *
 * Pure: every list is a value and every choice is a callback, which is what
 * lets the Phase 6 gates render it with fabricated state.
 */

/** One row of the quick list: the ref, its display name, its thinking variants. */
data class QuickModel(
    val ref: OpenCodeApi.ModelRef,
    val label: String,
    val variants: List<String> = emptyList(),
)

/** One provider group of the quick menu (every provider except Zen). */
data class QuickProvider(
    val id: String,
    val name: String,
    val models: List<QuickModel>,
    /** Connected providers are pinned under Zen; their headers show, their models fold. */
    val connected: Boolean,
)

// v9.42 (owner): the four brightness frames of the capsule's loading dot.
private val MODEL_LOADING_FRAMES = floatArrayOf(0.25f, 0.55f, 1f, 0.55f)

@Composable
fun ModelQuickSwitch(
    current: OpenCodeApi.ModelRef?,
    starred: List<OpenCodeApi.ModelRef>,
    onPick: (String, String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * The CURRENT model's own reasoning-variant ids, exactly as its catalog row
     * lists them (upstream `Model.variants` keys - low/medium/high/xhigh on the
     * models that have them). Empty = the model reports none, and the menu says
     * so instead of inventing levels the server would ignore.
     */
    variants: List<String> = emptyList(),
    /** The active variant id, "" = the model's default. */
    activeVariant: String = "",
    onPickVariant: (String) -> Unit = {},
    /** v9.41 item 22: the "Free Models" group (all Zen models). */
    freeModels: List<QuickModel> = emptyList(),
    /** Thinking variants for any listed model, keyed `provider/model`. */
    variantsOf: (String, String) -> List<String> = { _, _ -> emptyList() },
    /**
     * v9.42 (owner): "if we can't make model loading any faster, at least
     * replace 'No Model' with 'Loading' and an animation". True while the
     * provider catalog has not arrived - the capsule then says what is
     * happening instead of claiming there is no model.
     */
    modelsLoading: Boolean = false,
    /** v11: every provider except Zen - connected ones first, then the rest. */
    providerGroups: List<QuickProvider> = emptyList(),
    /** The current model's display name from the catalog. Empty = use the id's last segment. */
    currentName: String = "",
    /** The one sheet this capsule opens (the chat header shares one). Null = the capsule keeps its own model sheet. */
    sheet: ModelSetupSheetState? = null,
) {
    val ownSheet = rememberModelSetupSheetState()
    val sheetState = sheet ?: ownSheet
    val chat = ChatTheme.chat
    // The capsule shows the model's own name only: never the provider, and never the
    // "provider/model" id (the id can itself contain slashes, e.g. "minimaxai/...").
    val currentText = currentModelText(current, currentName, modelsLoading)
    val label = stringResource(R.string.chat_model_switch, currentText)

    // v9 premium pass, after the Gemini reference: the switch is a compact
    // glass capsule in the header row (hamburger - model - status), showing
    // just the model's own name. The accessibility label keeps the full
    // "Model: <name>" sentence - it is what the real-device driver taps.
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(chat.toolContainer)
            .border(1.dp, chat.toolBorder, RoundedCornerShape(50))
            .clickable { sheetState.show(ModelSetupSheetState.MODEL_TAB) }
            .heightIn(min = 36.dp)
            .padding(start = 14.dp, end = 6.dp)
            .semantics {
                testTag = "model_quick_switch"
                role = Role.Button
                contentDescription = label
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = currentText,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // v9.4 (owner's bug 5): the label yields to the row instead of
            // pinning a fixed width - inside the header the capsule now gets
            // exactly the space the other controls leave, and a long model
            // name ellipsizes right here.
            modifier = Modifier
                .weight(1f, fill = false)
                .semantics { testTag = "model_quick_switch_label" },
        )
        if (modelsLoading && current == null) {
            // v9.42 (owner): the animation that makes "Loading" a state and
            // not a word - one dot breathing, cleared from the a11y tree
            // (the capsule's own label already says "Loading").
            // four brightness frames, stepped by the shared pulse (bounded by
            // composition - see rememberLoadingPulse)
            val breathe = MODEL_LOADING_FRAMES[rememberLoadingPulse(360) % MODEL_LOADING_FRAMES.size]
            Box(
                Modifier
                    .size(8.dp)
                    .alpha(breathe)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                    .clearAndSetSemantics { },
            )
            Spacer(Modifier.width(6.dp))
        }
        Icon(
            imageVector = Icons.Filled.ArrowDropDown,
            contentDescription = null,
            tint = chat.muted,
            modifier = Modifier.size(20.dp).clearAndSetSemantics { },
        )
    }

    if (sheet == null) {
        ModelSetupSheet(
            state = ownSheet,
            hasSetup = false,
            modelContent = { close ->
                ModelListSheetBody(
                    current = current,
                    currentName = currentName,
                    modelsLoading = modelsLoading,
                    starred = starred,
                    freeModels = freeModels,
                    variantsOf = variantsOf,
                    variants = variants,
                    activeVariant = activeVariant,
                    onPickVariant = onPickVariant,
                    onPick = onPick,
                    onOpenSettings = onOpenSettings,
                    close = close,
                )
            },
        )
    }
}

/** The name the capsule and the sheet show: the model's own name, or what the menu is waiting for. */
@Composable
internal fun currentModelText(current: OpenCodeApi.ModelRef?, currentName: String, modelsLoading: Boolean): String = when {
    // The capsule shows the model's own name only: never the provider, and never the
    // "provider/model" id (the id can itself contain slashes, e.g. "minimaxai/...").
    current != null -> currentName.ifEmpty { current.modelID.substringAfterLast('/') }
    modelsLoading -> stringResource(R.string.chat_model_loading)
    else -> stringResource(R.string.chat_model_none)
}

/**
 * The Model tab's body: the current model and its thinking levels, the search, Free Models, the starred
 * models and Manage models. [close] shuts the sheet before a pick, as the old menu did.
 */
@Composable
internal fun ModelListSheetBody(
    current: OpenCodeApi.ModelRef?,
    currentName: String,
    modelsLoading: Boolean,
    starred: List<OpenCodeApi.ModelRef>,
    freeModels: List<QuickModel>,
    variantsOf: (String, String) -> List<String>,
    variants: List<String>,
    activeVariant: String,
    onPickVariant: (String) -> Unit,
    onPick: (String, String) -> Unit,
    onOpenSettings: () -> Unit,
    close: () -> Unit,
) {
    // v11 (owner, B.108): the levels shown are the CURRENT model's own.
    val levelsOfCurrent = current?.let { c -> variants.ifEmpty { variantsOf(c.providerID, c.modelID) } }.orEmpty()
    var query by rememberSaveable { mutableStateOf("") }
    QuickModelList(
        current = current,
        currentText = currentModelText(current, currentName, modelsLoading),
        activeVariant = activeVariant,
        levels = levelsOfCurrent,
        modelsLoading = modelsLoading,
        starred = starred,
        freeModels = freeModels,
        onPick = { p, m ->
            close()
            onPick(p, m)
        },
        onPickVariant = onPickVariant,
        onOpenSettings = {
            close()
            onOpenSettings()
        },
        query = query,
        onQuery = { query = it },
    )
}

/** Search: a case-insensitive "contains"; an empty query keeps everything. */
private fun modelMatches(query: String, text: String): Boolean =
    query.isEmpty() || text.contains(query, ignoreCase = true)

/** The search line at the top of the Model tab. */
@Composable
private fun ModelSearchField(query: String, onQuery: (String) -> Unit) {
    val chat = ChatTheme.chat
    val placeholder = stringResource(R.string.chat_model_search)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .height(44.dp)
            .clip(RoundedCornerShape(50))
            .background(chat.toolContainer)
            .border(1.dp, chat.toolBorder, RoundedCornerShape(50))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = chat.muted,
            modifier = Modifier.size(18.dp).clearAndSetSemantics { },
        )
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = chat.muted)
            }
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth().semantics { testTag = "model_search" },
            )
        }
    }
}

/**
 * The lazy body of the sheet. Every group is a lazy section; a fold costs nothing.
 *
 * v11 (owner, B.108): the thinking level sits at the TOP, beside the current model,
 * as a row of level chips. The per-model triangles and inline level lists are gone,
 * and so are the stars (the star icon belongs to Settings' Models card only). The
 * providers that are not connected no longer appear at the bottom of the menu.
 */
@Composable
private fun QuickModelList(
    current: OpenCodeApi.ModelRef?,
    currentText: String,
    activeVariant: String,
    levels: List<String>,
    modelsLoading: Boolean,
    starred: List<OpenCodeApi.ModelRef>,
    freeModels: List<QuickModel>,
    onPick: (String, String) -> Unit,
    onPickVariant: (String) -> Unit,
    onOpenSettings: () -> Unit,
    query: String,
    onQuery: (String) -> Unit,
) {
    val chat = ChatTheme.chat
    var freeOpen by remember { mutableStateOf(false) } // collapsed by default (owner, 2026-11-29)
    val q = query.trim()
    val freeShown = freeModels.withIndex().filter { modelMatches(q, it.value.label + " " + it.value.ref.modelID) }
    val starShown = starred.withIndex().filter { modelMatches(q, ModelRefCodec.encode(it.value)) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().semantics { testTag = "model_quick_list" },
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        // ---- the current model, and its thinking level (top of the menu) ----
        if (current != null) {
            item(key = "current") {
                val variantSuffix = activeVariant.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                Column {
                    Text(
                        text = currentText + variantSuffix,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                            .semantics { testTag = "model_current_row" },
                    )
                    if (levels.isEmpty() && !modelsLoading) {
                        // The catalog has answered and this model reports no levels.
                        // While it is still loading, the menu says nothing (no claim).
                        Text(
                            text = stringResource(R.string.chat_thinking_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = chat.muted,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 6.dp)
                                .semantics { testTag = "thinking_empty" },
                        )
                    } else if (levels.isNotEmpty()) {
                        ThinkingLevelRow(levels = levels, activeVariant = activeVariant, onPick = onPickVariant)
                    }
                    HorizontalDivider(color = chat.toolBorder)
                }
            }
        }

        item(key = "search") {
            ModelSearchField(query = query, onQuery = onQuery)
        }

        // ---- Free Models (Zen), collapsible, expanded by default --------
        if (freeShown.isNotEmpty()) {
            item(key = "free_head") {
                QuickGroupHeader(
                    title = stringResource(R.string.chat_model_free_title),
                    expanded = freeOpen,
                    tag = "model_free_header",
                    onToggle = { freeOpen = !freeOpen },
                )
            }
            if (freeOpen || q.isNotEmpty()) {
                items(freeShown, key = { "free_${it.index}" }) { iv ->
                    val qm = iv.value
                    ModelLineRow(
                        model = qm,
                        onPick = { onPick(qm.ref.providerID, qm.ref.modelID) },
                        rowTag = "model_free_${iv.index}",
                        current = current,
                    )
                }
            }
        }

        // ---- the starred shortlist ---------------------------------------
        item(key = "starred_head") {
            Text(
                text = stringResource(R.string.chat_model_starred_title),
                style = MaterialTheme.typography.labelSmall,
                color = chat.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        if (starred.isEmpty()) {
            item(key = "starred_empty") {
                Text(
                    text = stringResource(R.string.chat_model_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = chat.muted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                        .semantics { testTag = "model_quick_switch_empty" },
                )
            }
        } else {
            items(starShown, key = { "star_${it.index}" }) { iv ->
                val ref = iv.value
                val pid = ref.providerID
                val mid = ref.modelID
                ModelLineRow(
                    model = QuickModel(ref, ModelRefCodec.encode(ref)),
                    onPick = { onPick(pid, mid) },
                    rowTag = "model_pick_${iv.index}",
                    current = current,
                )
            }
        }

        item(key = "manage") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .semantics {
                        testTag = "model_quick_switch_settings"
                        role = Role.Button
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.chat_model_open_settings), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/**
 * The thinking-level chips for the CURRENT model: "Model default" first (the empty
 * id), then each level the server reports, spelled as the server spells it. The
 * active one is filled. A level tap sets it for the next send and leaves the menu open.
 */
@Composable
private fun ThinkingLevelRow(
    levels: List<String>,
    activeVariant: String,
    onPick: (String) -> Unit,
) {
    val chat = ChatTheme.chat
    val primary = MaterialTheme.colorScheme.primary
    val defaultLabel = stringResource(R.string.chat_thinking_default)
    val options = listOf("" to defaultLabel) + levels.map { it to it }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .semantics { testTag = "thinking_level_row" },
    ) {
        Text(
            text = stringResource(R.string.chat_thinking_title),
            style = MaterialTheme.typography.labelSmall,
            color = chat.muted,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for ((id, label) in options) {
                val selected = activeVariant == id
                // 2026-11-23 (owner): the label was not centred in its chip. The chip is a
                // Box that centres its content, and the text trims its own line padding so
                // the glyphs sit in the middle, not above it.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) primary.copy(alpha = 0.14f) else chat.toolContainer)
                        .border(1.dp, if (selected) primary else chat.toolBorder, RoundedCornerShape(50))
                        .clickable { onPick(id) }
                        .heightIn(min = 40.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .semantics {
                            // Literal tags, written so the static gate-tag check can see them.
                            testTag = if (id.isEmpty()) "thinking_level_default" else "thinking_level_$id"
                            role = Role.Button
                            contentDescription = label
                            this.selected = selected
                        },
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            lineHeightStyle = LineHeightStyle(
                                alignment = LineHeightStyle.Alignment.Center,
                                trim = LineHeightStyle.Trim.Both,
                            ),
                        ),
                        color = if (selected) primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.clearAndSetSemantics { },
                    )
                }
            }
        }
    }
}

/** A group header. */
@Composable
private fun QuickGroupHeader(
    title: String,
    expanded: Boolean,
    tag: String,
    onToggle: () -> Unit,
) {
    val chat = ChatTheme.chat
    val foldTurn by animateFloatAsState(targetValue = if (expanded) 180f else 0f, animationSpec = tween(220), label = "group_fold")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(onClick = onToggle)
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .semantics {
                testTag = tag
                role = Role.Button
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = chat.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            tint = chat.muted,
            modifier = Modifier.size(18.dp).rotate(foldTurn).clearAndSetSemantics { },
        )
    }
}

/**
 * One model line: the name, and a check mark on the active model. No star and no
 * triangle here (v11, owner B.108): thinking levels live at the top of the menu.
 */
@Composable
private fun ModelLineRow(
    model: QuickModel,
    onPick: () -> Unit,
    rowTag: String,
    current: OpenCodeApi.ModelRef?,
) {
    val primary = MaterialTheme.colorScheme.primary
    val isSelected = current != null &&
        current.providerID == model.ref.providerID && current.modelID == model.ref.modelID
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onPick)
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .semantics {
                testTag = rowTag
                contentDescription = model.label
                role = Role.Button
                selected = isSelected
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = model.label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isSelected) primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (isSelected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = primary,
                modifier = Modifier.size(18.dp).clearAndSetSemantics { },
            )
        }
    }
}

/**
 * The lists the model quick switch shows, built from one catalog snapshot. The chat header and the
 * Create Custom Workflow page use the same lists (2026-11-30).
 */
class QuickCatalog(
    val free: List<QuickModel>,
    val groups: List<QuickProvider>,
    val variantsOf: (String, String) -> List<String>,
)

fun quickCatalogOf(providers: OpenCodeApi.ProviderSnapshot?): QuickCatalog {
    // ZenPolicy: while Zen is "coming soon" the quick switch lists no Zen model.
    val free = if (ai.opencode.android.client.ZenPolicy.hidden(OpenCodeApi.ZEN_PROVIDER_ID)) {
        emptyList<QuickModel>()
    } else {
        providers?.entries?.firstOrNull { it.id == OpenCodeApi.ZEN_PROVIDER_ID }
            ?.models
            ?.map { m -> QuickModel(OpenCodeApi.ModelRef(OpenCodeApi.ZEN_PROVIDER_ID, m.id), m.name, m.variants) }
            ?: emptyList()
    }
    // Every provider except Zen, connected ones first.
    val groups = if (providers == null) {
        emptyList<QuickProvider>()
    } else {
        val connected = providers.connected.toSet()
        providers.entries
            .filter { it.id != OpenCodeApi.ZEN_PROVIDER_ID && it.models.isNotEmpty() }
            .map { e ->
                QuickProvider(
                    id = e.id,
                    name = e.name,
                    models = e.models.map { m -> QuickModel(OpenCodeApi.ModelRef(e.id, m.id), m.name, m.variants) },
                    connected = e.id in connected,
                )
            }
            .sortedBy { !it.connected }
    }
    val index = HashMap<String, List<String>>()
    providers?.entries?.forEach { e -> e.models.forEach { m -> index["${e.id}/${m.id}"] = m.variants } }
    return QuickCatalog(free, groups) { pid, mid -> index["$pid/$mid"] ?: emptyList() }
}

