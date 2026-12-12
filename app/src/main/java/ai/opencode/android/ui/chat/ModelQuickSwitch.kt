package ai.opencode.android.ui.chat

import ai.opencode.android.R
import ai.opencode.android.client.ModelRefCodec
import ai.opencode.android.client.OpenCodeApi
import ai.opencode.android.ui.common.rememberLoadingPulse
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Star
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
    /** 2026-12-12 (owner): the workflow page's sheet also has a Setup tab. Only used when the capsule owns its sheet. */
    hasSetup: Boolean = false,
    setupContent: @Composable (close: () -> Unit) -> Unit = {},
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
            hasSetup = hasSetup,
            setupContent = setupContent,
            modelContent = { close ->
                ModelListSheetBody(
                    current = current,
                    modelsLoading = modelsLoading,
                    starred = starred,
                    freeModels = freeModels,
                    allModels = freeModels + providerGroups.flatMap { it.models },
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
/** The side inset of the sheet's rows and fields. 16 dp (was 20 dp): the rows run a little wider. */
private val SheetSidePad = 16.dp

@Composable
internal fun ModelListSheetBody(
    current: OpenCodeApi.ModelRef?,
    modelsLoading: Boolean,
    starred: List<OpenCodeApi.ModelRef>,
    freeModels: List<QuickModel>,
    /** Every model in the catalog, for the display names of the starred rows. */
    allModels: List<QuickModel> = emptyList(),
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
        activeVariant = activeVariant,
        levels = levelsOfCurrent,
        modelsLoading = modelsLoading,
        starred = starred,
        freeModels = freeModels,
        allModels = allModels,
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
            .padding(horizontal = SheetSidePad, vertical = 6.dp)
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
 * The sheet body. The thinking level and the search line sit at the top and stay put; only the model
 * groups scroll below them (2026-12-12, owner: the levels must not scroll away with the list).
 *
 * v11 (owner, B.108): the thinking level is a chip row for the CURRENT model. The per-model triangles
 * and inline level lists are gone, and so are the stars on the rows.
 */
@Composable
private fun QuickModelList(
    current: OpenCodeApi.ModelRef?,
    activeVariant: String,
    levels: List<String>,
    modelsLoading: Boolean,
    starred: List<OpenCodeApi.ModelRef>,
    freeModels: List<QuickModel>,
    allModels: List<QuickModel>,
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
    val names = remember(allModels) { allModels.associate { it.ref to it.label } }

    Column(Modifier.fillMaxSize().semantics { testTag = "model_quick_list" }) {
        // ---- fixed at the top: the current model's thinking level, then the search ----
        if (current != null) {
            if (levels.isEmpty() && !modelsLoading) {
                // The catalog has answered and this model reports no levels.
                // While it is still loading, the menu says nothing (no claim).
                Text(
                    text = stringResource(R.string.chat_thinking_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = chat.muted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = SheetSidePad, vertical = 6.dp)
                        .semantics { testTag = "thinking_empty" },
                )
            } else if (levels.isNotEmpty()) {
                ThinkingLevelRow(levels = levels, activeVariant = activeVariant, onPick = onPickVariant)
            }
        }
        ModelSearchField(query = query, onQuery = onQuery)

        // ---- the scrolling part: the groups. A fading band sits over its top edge (2026-12-12, owner: the
        // rows under the search field fade out instead of being cut off). ----
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                // ---- the selected model, first in the list (2026-12-12, owner) ----
                if (current != null) {
                    val currentLabel = names[current] ?: current.modelID.substringAfterLast('/')
                    if (modelMatches(q, currentLabel + " " + current.modelID)) {
                        item(key = "current_row") {
                            ModelLineRow(
                                model = QuickModel(current, currentLabel),
                                onPick = { onPick(current.providerID, current.modelID) },
                                rowTag = "model_current_row",
                                current = current,
                            )
                        }
                    }
                }

                // ---- Free Models (Zen), collapsible, expanded by default --------
                if (freeShown.isNotEmpty()) {
                    item(key = "free_head") {
                        QuickGroupHeader(
                            title = stringResource(R.string.chat_model_free_title),
                            count = freeModels.size,
                            expanded = freeOpen,
                            tag = "model_free_header",
                            onToggle = { freeOpen = !freeOpen },
                        )
                    }
                    // The list opens and closes with a transition (2026-12-12, owner).
                    item(key = "free_rows") {
                        RevealRows(visible = freeOpen || q.isNotEmpty()) {
                            Column {
                                freeShown.forEach { iv ->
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
                    }
                }

                // ---- the starred shortlist ---------------------------------------
                item(key = "starred_head") {
                    Row(
                        modifier = Modifier.padding(horizontal = SheetSidePad, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp).clearAndSetSemantics { },
                        )
                        Text(
                            text = stringResource(R.string.chat_model_starred_title),
                            style = MaterialTheme.typography.labelSmall,
                            color = chat.muted,
                        )
                    }
                }
                if (starred.isEmpty()) {
                    item(key = "starred_empty") {
                        Text(
                            text = stringResource(R.string.chat_model_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = chat.muted,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = SheetSidePad, vertical = 6.dp)
                                .semantics { testTag = "model_quick_switch_empty" },
                        )
                    }
                } else {
                    items(starShown, key = { "star_${it.index}" }) { iv ->
                        val ref = iv.value
                        val pid = ref.providerID
                        val mid = ref.modelID
                        ModelLineRow(
                            model = QuickModel(ref, names[ref] ?: mid.substringAfterLast('/')),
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
                            .padding(horizontal = SheetSidePad, vertical = 10.dp)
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
            // The fade band over the top edge of the list: the list's colour, then transparent.
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(Brush.verticalGradient(listOf(sheetSurface(), Color.Transparent))),
            )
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
            .padding(horizontal = SheetSidePad, vertical = 8.dp)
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

/** A group header: the title, its count, and the fold chevron. */
@Composable
private fun QuickGroupHeader(
    title: String,
    count: Int,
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
            .padding(horizontal = SheetSidePad, vertical = 8.dp)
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
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = chat.muted,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(chat.toolContainer)
                .padding(horizontal = 7.dp, vertical = 1.dp),
        )
        Spacer(Modifier.weight(1f))
        Icon(
            imageVector = Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            tint = chat.muted,
            modifier = Modifier.size(18.dp).rotate(foldTurn).clearAndSetSemantics { },
        )
    }
}

/**
 * One model, as a rounded container: the provider's logo, the model's name in bold, its full id
 * (provider/model) in a smaller monospace line below, and a check on the active model.
 */
@Composable
private fun ModelLineRow(
    model: QuickModel,
    onPick: () -> Unit,
    rowTag: String,
    current: OpenCodeApi.ModelRef?,
) {
    val chat = ChatTheme.chat
    val primary = MaterialTheme.colorScheme.primary
    val isSelected = current != null &&
        current.providerID == model.ref.providerID && current.modelID == model.ref.modelID
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SheetSidePad, vertical = 4.dp)
            .clip(shape)
            .background(if (isSelected) primary.copy(alpha = 0.10f) else chat.toolContainer)
            .border(1.dp, if (isSelected) primary.copy(alpha = 0.45f) else chat.toolBorder, shape)
            .clickable(onClick = onPick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .semantics {
                testTag = rowTag
                contentDescription = model.label
                role = Role.Button
                selected = isSelected
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ProviderMark(providerID = model.ref.providerID, modelID = model.ref.modelID)
        Column(Modifier.weight(1f)) {
            Text(
                text = model.label,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = if (isSelected) primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = ModelRefCodec.encode(model.ref),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = chat.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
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
 * The provider's logo in a small square. A model's own vendor wins over the router it is served by
 * (openrouter/openai/gpt-4o-mini shows OpenAI). With no known logo, the square shows the provider's
 * first two letters.
 */
@Composable
private fun ProviderMark(providerID: String, modelID: String) {
    val chat = ChatTheme.chat
    val logo = providerLogoRes(providerID, modelID)
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(chat.toolBorder.copy(alpha = 0.35f))
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        if (logo != null) {
            Icon(
                painter = painterResource(logo),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp).clearAndSetSemantics { },
            )
        } else {
            Text(
                text = providerLetters(providerID),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** The letters shown when no logo is bundled. Zen (opencode) is "OC"; others use their first two letters. */
internal fun providerLetters(providerID: String): String = when (providerID.lowercase()) {
    "opencode" -> "OC"
    "openrouter" -> "OR"
    else -> providerID.take(2).uppercase()
}

/** The logo drawable for a model's vendor, or null when none is bundled. The model id is read first. */
internal fun providerLogoRes(providerID: String, modelID: String): Int? {
    val m = modelID.lowercase()
    val p = providerID.lowercase()
    return when {
        "gpt" in m || "openai" in m -> R.drawable.ai_logo_openai
        "gemini" in m || "gemma" in m || "google" in m -> R.drawable.ai_logo_googlegemini
        "claude" in m || "anthropic" in m -> R.drawable.ai_logo_anthropic
        "nemotron" in m || "nvidia" in m -> R.drawable.ai_logo_nvidia
        "llama" in m || "meta-" in m -> R.drawable.ai_logo_meta
        "mistral" in m || "mixtral" in m -> R.drawable.ai_logo_mistralai
        "deepseek" in m -> R.drawable.ai_logo_deepseek
        "qwen" in m -> R.drawable.ai_logo_qwen
        "gpt" in p || "openai" in p -> R.drawable.ai_logo_openai
        "gemini" in p || "google" in p -> R.drawable.ai_logo_googlegemini
        "claude" in p || "anthropic" in p -> R.drawable.ai_logo_anthropic
        p == "openrouter" -> R.drawable.ai_logo_openrouter
        else -> null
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

/** The reveal of a group's rows. A top-level helper, so the call never meets the Column scope's extension. */
@Composable
private fun RevealRows(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(tween(260)) + fadeIn(tween(260)),
        exit = shrinkVertically(tween(200)) + fadeOut(tween(160)),
    ) {
        content()
    }
}
