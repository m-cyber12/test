package ai.opencode.android.ui.chat

import ai.opencode.android.R
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Which tab of the one model/setup sheet is up. The model capsule opens the Model tab; the Build/Plan capsule opens
 * the Setup tab. Both capsules share one state, so there is one sheet, not two.
 */
class ModelSetupSheetState {
    var open by mutableStateOf(false)
        private set
    var tab by mutableIntStateOf(MODEL_TAB)
        private set

    fun show(tab: Int) {
        this.tab = tab
        open = true
    }

    fun selectTab(tab: Int) {
        this.tab = tab
    }

    fun hide() {
        open = false
    }

    companion object {
        const val MODEL_TAB = 0
        const val SETUP_TAB = 1
    }
}

@Composable
fun rememberModelSetupSheetState(): ModelSetupSheetState = remember { ModelSetupSheetState() }

private val SheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

/**
 * The sheet's background: the chat page's cream in the light theme, the surface in the dark theme.
 * The list uses the same colour for its top fade.
 */
@Composable
internal fun sheetSurface(): Color {
    val chat = ChatTheme.chat
    return if (chat.backdropTop.luminance() < 0.5f) MaterialTheme.colorScheme.surface else chat.backdropTop
}

/**
 * The one sheet, 62.5% of the screen tall (half plus 25%), with two underline tabs (Model, Setup) when [hasSetup]
 * is true.
 *
 * This is a plain dialog sheet, not a ModalBottomSheet: a ModalBottomSheet drags whenever a scroll reaches its
 * edge, and this Material version cannot turn that off. Here only the faint handle at the top drags the sheet
 * (down past a quarter of its height closes it; less snaps back). Scrolling the list never moves the sheet.
 *
 * The sheet keeps the tags the UI gates use: the Model tab carries `model_quick_switch_menu`, the Setup tab
 * carries `mode_menu`. [modelContent] and [setupContent] get the close function, so a pick can shut the sheet first.
 */
@Composable
fun ModelSetupSheet(
    state: ModelSetupSheetState,
    hasSetup: Boolean,
    modelContent: @Composable (close: () -> Unit) -> Unit,
    setupContent: @Composable (close: () -> Unit) -> Unit = {},
) {
    if (!state.open) return
    val scope = rememberCoroutineScope()
    val chat = ChatTheme.chat
    val sheetHeight = (LocalConfiguration.current.screenHeightDp * 0.625f).dp
    val heightPx = with(LocalDensity.current) { sheetHeight.toPx() }
    // How far the sheet sits below its resting place: starts at its own height and slides up.
    val offsetY = remember(heightPx) { Animatable(heightPx) }
    LaunchedEffect(heightPx) { offsetY.animateTo(0f, tween(260)) }
    val close: () -> Unit = {
        scope.launch { offsetY.animateTo(heightPx, tween(200)) }.invokeOnCompletion { state.hide() }
    }
    val onModelTab = !hasSetup || state.tab == ModelSetupSheetState.MODEL_TAB
    val scrim = (1f - offsetY.value / heightPx).coerceIn(0f, 1f) * 0.5f

    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrim))
                    .clickable(onClick = close),
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(sheetHeight)
                    .offset { IntOffset(0, offsetY.value.roundToInt()) }
                    .semantics {
                        testTag = if (onModelTab) "model_quick_switch_menu" else "mode_menu"
                    }
                    .clip(SheetShape)
                    .background(sheetSurface())
                    .border(1.dp, chat.toolBorder, SheetShape),
            ) {
                // The handle is the only part that drags the sheet.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .pointerInput(heightPx) {
                            detectVerticalDragGestures(
                                onDragEnd = {
                                    if (offsetY.value > heightPx * 0.25f) {
                                        close()
                                    } else {
                                        scope.launch { offsetY.animateTo(0f, tween(200)) }
                                    }
                                },
                                onDragCancel = { scope.launch { offsetY.animateTo(0f, tween(200)) } },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    scope.launch {
                                        offsetY.snapTo((offsetY.value + dragAmount).coerceAtLeast(0f))
                                    }
                                },
                            )
                        }
                        .padding(top = 10.dp, bottom = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(chat.muted.copy(alpha = 0.4f)),
                    )
                }
                if (hasSetup) {
                    SheetTabs(tab = state.tab, onSelect = { state.selectTab(it) })
                }
                HorizontalDivider(color = chat.toolBorder)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .windowInsetsPadding(WindowInsets.navigationBars),
                ) {
                    if (onModelTab) modelContent(close) else setupContent(close)
                }
            }
        }
    }
}

/**
 * The two tabs. The row has a fixed height and each tab wraps its own label. The gold underline is drawn
 * inside the tab, so it never stretches the tab across the row (that stretch pushed Setup off the sheet).
 */
@Composable
private fun SheetTabs(tab: Int, onSelect: (Int) -> Unit) {
    val chat = ChatTheme.chat
    val gold = MaterialTheme.colorScheme.primary
    val tabs = listOf(
        Triple(R.string.chat_sheet_tab_model, Icons.Filled.List, "sheet_tab_model"),
        Triple(R.string.chat_sheet_tab_setup, Icons.Filled.Settings, "sheet_tab_setup"),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEachIndexed { i, (labelRes, icon, tag) ->
            val active = i == tab
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .clickable(role = Role.Tab, onClick = { onSelect(i) })
                    .drawBehind {
                        if (active) {
                            val h = 2.dp.toPx()
                            drawRect(color = gold, topLeft = Offset(0f, size.height - h), size = Size(size.width, h))
                        }
                    }
                    .semantics {
                        testTag = tag
                        selected = active
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (active) gold else chat.muted,
                    modifier = Modifier.size(18.dp).clearAndSetSemantics { },
                )
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (active) MaterialTheme.colorScheme.onSurface else chat.muted,
                )
            }
        }
    }
}
