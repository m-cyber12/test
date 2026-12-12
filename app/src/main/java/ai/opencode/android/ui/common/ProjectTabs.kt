package ai.opencode.android.ui.common

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.FastOutSlowInEasing
import ai.opencode.android.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

/**
 * The four project surfaces - conversation, files, file changes, terminal - as the bottom bar. The owner's v8 decision
 * (thumb-reachable) holds. The look is the navigator design (NavigatorBar.md, with the icon motion from the owner's snippet):
 * a floating dark bubble with a gold rim, the active surface in a wide gold-edged pill with its icon and name, and the
 * other surfaces as icons that move when they are picked.
 *
 * The contract is unchanged: the same [ProjectTab] enum, the same `project_tab_*` tags, the Tab role and the selected
 * state, and the same callback, so the UI gates and the device driver's tab walk keep guarding the same surfaces.
 * The bar stays in the layout flow of each screen; the screen's own inset padding keeps it above the system bar.
 */
enum class ProjectTab { CHAT, FILES, CHANGES, TERMINAL }

/** The four surfaces in bar order. The names match [ProjectTab] (they make the `project_tab_*` tags). */
enum class NavKind(val labelRes: Int) {
    CHAT(R.string.project_tab_chat),
    FILES(R.string.project_tab_files),
    CHANGES(R.string.project_tab_changes),
    TERMINAL(R.string.project_tab_terminal),
}

// The navigator design's colours.
private val BarBgTop = Color(0xFF1B1810)
private val BarBg = Color(0xFF14120C)
private val BarBorder = Color(0xFF2E2A1C)
private val PuckBg = Color(0xFF241F10)
private val Gold = Color(0xFFEBC04C)
private val GoldLight = Color(0xFFF6D77A)

private val TabActiveW: Dp = 126.dp
private val TabH: Dp = 48.dp
private val Gap: Dp = 6.dp
private val Pad: Dp = 8.dp

private class IconPal(
    val light: Color,
    val gold: Color,
    val mid: Color,
    val dark: Color,
    val ink: Color,
)

private val OnPal = IconPal(
    light = Color(0xFFF6D77A),
    gold = Color(0xFFEBC04C),
    mid = Color(0xFFB88A1E),
    dark = Color(0xFF6E4F0C),
    ink = Color(0xFF2A1D04),
)

private val OffPal = IconPal(
    light = Color(0xFF8C8776),
    gold = Color(0xFF6F6A5B),
    mid = Color(0xFF524E43),
    dark = Color(0xFF3A372F),
    ink = Color(0xFF1D1B15),
)

/** The app's bar: [current] is the surface on screen; a tap on another surface calls [onSelect]. */
@Composable
fun ProjectTabs(
    current: ProjectTab,
    onSelect: (ProjectTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = ProjectTab.values()
    FloatingNavBar(
        selected = current.ordinal,
        onSelect = { index -> onSelect(tabs[index]) },
        modifier = modifier,
        items = NavKind.values().toList(),
    )
}

/** The bar is the dark gold bubble in the dark theme and the paper bubble in the light theme. */
@Composable
private fun navDarkTheme(): Boolean = ChatTheme.chat.backdropTop.luminance() < 0.5f

@Composable
fun FloatingNavBar(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    items: List<NavKind> = NavKind.values().toList(),
) {
    val haptic = LocalHapticFeedback.current
    val dark = navDarkTheme()
    val chat = ChatTheme.chat
    val barShape = RoundedCornerShape(40.dp)
    val puckShape = RoundedCornerShape(24.dp)

    BoxWithConstraints(
        modifier
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .fillMaxWidth()
            .shadow(24.dp, barShape, ambientColor = Color.Black, spotColor = Gold.copy(alpha = 0.35f))
            .clip(barShape)
            .background(
                if (dark) Brush.verticalGradient(listOf(BarBgTop, BarBg)) else SolidColor(chat.toolContainer),
            )
            .border(
                0.5.dp,
                if (dark) Brush.verticalGradient(listOf(Gold.copy(alpha = 0.28f), BarBorder)) else SolidColor(chat.toolBorder),
                barShape,
            ),
    ) {
        // inactive tabs stretch so the row fills the bubble edge to edge
        val tabW = (maxWidth - Pad * 2 - Gap * (items.size - 1) - TabActiveW) / (items.size - 1)

        val puckX by animateDpAsState(
            targetValue = (tabW + Gap) * selected,
            animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow),
            label = "puckX",
        )

        // liquid stretch while the puck travels
        val stretch = remember { Animatable(1f) }
        var lastSelected by remember { mutableIntStateOf(selected) }
        LaunchedEffect(selected) {
            if (selected != lastSelected) {
                lastSelected = selected
                stretch.animateTo(1.16f, tween(110))
                stretch.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessLow))
            }
        }

        // top highlight of the bubble
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(0.4f)
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, GoldLight.copy(alpha = 0.35f), Color.Transparent),
                    ),
                ),
        )

        Box(Modifier.padding(Pad)) {
            Box(
                Modifier
                    .offset { IntOffset(puckX.roundToPx(), 0) }
                    .size(TabActiveW, TabH)
                    .graphicsLayer {
                        scaleX = stretch.value
                        scaleY = 1f - (stretch.value - 1f) * 0.35f
                    }
                    .clip(puckShape)
                    .background(if (dark) PuckBg else chat.selectedContainer)
                    .border(0.5.dp, Gold.copy(alpha = 0.35f), puckShape)
                    .drawBehind {
                        drawRoundRect(
                            color = Gold,
                            topLeft = Offset(size.width / 2 - 9.dp.toPx(), 0f),
                            size = Size(18.dp.toPx(), 3.dp.toPx()),
                            cornerRadius = CornerRadius(1.5.dp.toPx()),
                        )
                    },
            )

            Row(horizontalArrangement = Arrangement.spacedBy(Gap)) {
                items.forEachIndexed { i, kind ->
                    NavTab(
                        kind = kind,
                        active = selected == i,
                        tabW = tabW,
                        onClick = {
                            if (selected != i) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(i)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun NavTab(kind: NavKind, active: Boolean, tabW: Dp, onClick: () -> Unit) {
    // Each page builds its own bar, so a tab is new on every page. Its width starts at the inactive width and eases
    // to the target on the first frame; a state that starts at the target never animates (the owner's device showed
    // no transition for that reason).
    val widthTarget = if (active) TabActiveW else tabW
    val width = remember { Animatable(tabW.value) }
    LaunchedEffect(widthTarget) { width.animateTo(widthTarget.value, tween(320, easing = FastOutSlowInEasing)) }
    // The label starts hidden and is told it is shown on the first frame, so it always enters. "Shown" as the
    // start state would skip the transition.
    val labelShown = remember { MutableTransitionState(false) }
    LaunchedEffect(active) { labelShown.targetState = active }
    val tone by animateFloatAsState(if (active) 1f else 0f, tween(350), label = "tone")

    // The icon's motion: a 1.2 s timeline that replays on every selection. 1 is the resting pose. Finite on purpose:
    // the static checks forbid infinite animations in ui/.
    // The icon plays on a tap only. A bar is built again on every page, and a tab that is active from its first
    // frame must not start from 0: that is what made the icons vanish and come back on each page change.
    val play = remember { Animatable(1f) }
    val seen = remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (active) {
            if (seen.value) {
                play.snapTo(0f)
                play.animateTo(1f, tween(1200, easing = LinearEasing))
            }
        } else {
            play.snapTo(1f)
        }
        seen.value = true
    }
    // The terminal's cursor blinks three times during the timeline, then stays on.
    val p = play.value
    val blink = if (active && p < 1f) (if ((p * 6f).toInt() % 2 == 0) 1f else 0f) else 1f

    // press squash
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy),
        label = "press",
    )

    val label = stringResource(kind.labelRes)
    Row(
        modifier = Modifier
            .width(width.value.dp)
            .height(TabH)
            .graphicsLayer {
                scaleX = press
                scaleY = press
            }
            .clickable(
                interactionSource = source,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            // The tag template stays INLINE in the semantics block: the harness selfcheck resolves gate lookups
            // against literals on `testTag` lines, and a tag built on a separate line is invisible to it.
            .semantics {
                testTag = "project_tab_${kind.name.lowercase()}"
                selected = active
                contentDescription = label
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon3D(
            kind = kind,
            tone = tone,
            p = p,
            blink = blink,
            modifier = Modifier
                .size(34.dp)
                .graphicsLayer {
                    val s = 1f + 0.12f * tone
                    scaleX = s
                    scaleY = s
                    translationY = -1.5.dp.toPx() * tone
                },
        )
        AnimatedVisibility(
            visibleState = labelShown,
            // Soft left-to-right reveal: the name fades in while it slides out from the icon, clipped to its own space.
            enter = fadeIn(tween(280, delayMillis = 60, easing = FastOutSlowInEasing)) +
                expandHorizontally(tween(300, easing = FastOutSlowInEasing)) +
                slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { -it / 2 },
            exit = fadeOut(tween(140)) + shrinkHorizontally(tween(180, easing = FastOutSlowInEasing)),
        ) {
            Text(
                text = label,
                color = if (navDarkTheme()) GoldLight else ChatTheme.chat.goldDeep,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.clipToBounds().padding(start = 6.dp),
            )
        }
    }
}

/**
 * The 3D isometric icon of a surface (96x96 grid). [tone] (0 = off, 1 = on) moves the colours; [p] (0 to 1, once per
 * selection) moves the shapes; [blink] is the terminal cursor (1 = shown). At rest p = 1 and blink = 1.
 */
@Composable
private fun Icon3D(kind: NavKind, tone: Float, p: Float, blink: Float, modifier: Modifier = Modifier) {
    val c = IconPal(
        light = lerp(OffPal.light, OnPal.light, tone),
        gold = lerp(OffPal.gold, OnPal.gold, tone),
        mid = lerp(OffPal.mid, OnPal.mid, tone),
        dark = lerp(OffPal.dark, OnPal.dark, tone),
        ink = lerp(OffPal.ink, OnPal.ink, tone),
    )
    // one hop while the icon is picked: 0 at the start and at rest
    val hop = sin(p * PI).toFloat()

    Canvas(modifier) {
        val s = this.size.minDimension / 96f

        withTransform({ scale(s, s, Offset.Zero) }) {
            when (kind) {
                // Chat: the bubble hops, and its three dots pop in one after another
                NavKind.CHAT -> withTransform({ translate(0f, -4f * hop) }) {
                    listOf(7f to c.dark, 3.5f to c.mid, 0f to c.gold).forEach { (d, col) ->
                        rr(col, 12f + d, 20f + d, 64f, 42f, 10f)
                        poly(col, 30f + d, 58f + d, 46f + d, 58f + d, 30f + d, 74f + d)
                    }
                    rro(c.light, 12f, 20f, 64f, 42f, 10f)
                    for (i in 0..2) {
                        val k = ((p - i * 0.2f) / 0.35f).coerceIn(0f, 1f)
                        if (k > 0f) dot(c.ink, 30f + 14f * i, 41f, 4f * k)
                    }
                }

                // Sandbox: the cube hops high and rocks side to side as it lands (one finite cycle per selection).
                NavKind.FILES -> withTransform({ translate(0f, -11f * hop) }) {
                    rotate(degrees = 9f * sin(p * 2f * PI).toFloat() * hop, pivot = Offset(48f, 60f)) {
                        poly(c.mid, 20f, 34f, 48f, 48f, 48f, 80f, 20f, 66f)
                        poly(c.dark, 48f, 48f, 76f, 34f, 76f, 66f, 48f, 80f)
                        poly(c.ink, 48f, 20f, 76f, 34f, 48f, 48f, 20f, 34f)
                        poly(c.gold, 20f, 34f, 48f, 48f, 48f, 53f, 20f, 39f)
                        poly(c.mid, 48f, 48f, 76f, 34f, 76f, 39f, 48f, 53f)
                        poly(c.light, 48f, 20f, 76f, 34f, 48f, 48f, 20f, 34f)
                    }
                }

                // Diff: the top sheet slides in from the left
                NavKind.CHANGES -> {
                    rr(c.dark, 17f, 31f, 44f, 54f, 8f)
                    rr(c.mid, 12f, 26f, 44f, 54f, 8f)
                    rr(c.light, 24f, 50.5f, 20f, 5f, 2.5f)
                    rr(c.mid, 45f, 21f, 44f, 54f, 8f)
                    withTransform({ translate((1f - p) * -12f, 0f) }) {
                        rr(c.gold, 40f, 16f, 44f, 54f, 8f)
                        rro(c.light, 40f, 16f, 44f, 54f, 8f)
                        rr(c.ink, 52f, 40.5f, 20f, 5f, 2.5f)
                        rr(c.ink, 59.5f, 33f, 5f, 20f, 2.5f)
                    }
                }

                // Terminal: the window hops, and the cursor blinks
                NavKind.TERMINAL -> withTransform({ translate(0f, -3f * hop) }) {
                    rr(c.dark, 18f, 24f, 72f, 52f, 10f)
                    rr(c.mid, 14f, 20f, 72f, 52f, 10f)
                    rr(c.gold, 10f, 16f, 72f, 52f, 10f)
                    rro(c.light, 10f, 16f, 72f, 52f, 10f)
                    dot(c.ink, 20f, 23f, 2f)
                    dot(c.ink, 26f, 23f, 2f)
                    dot(c.ink, 32f, 23f, 2f)
                    rr(BarBg, 16f, 29f, 60f, 33f, 5f)
                    drawPath(
                        path = Path().apply {
                            moveTo(24f, 38f)
                            lineTo(31f, 43f)
                            lineTo(24f, 48f)
                        },
                        color = c.light,
                        style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    if (blink > 0.5f) rr(c.light, 36f, 45f, 9f, 3.5f, 1.5f)
                    rr(c.mid, 24f, 54f, 30f, 3f, 1.5f)
                }
            }
        }
    }
}

/* drawing shorthands (no logic, just shapes) */

private fun DrawScope.poly(color: Color, vararg p: Float) {
    val path = Path().apply {
        moveTo(p[0], p[1])
        var i = 2
        while (i < p.size) {
            lineTo(p[i], p[i + 1])
            i += 2
        }
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.rr(color: Color, x: Float, y: Float, w: Float, h: Float, r: Float) =
    drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r))

private fun DrawScope.rro(color: Color, x: Float, y: Float, w: Float, h: Float, r: Float) =
    drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r), style = Stroke(1.5f))

private fun DrawScope.dot(color: Color, cx: Float, cy: Float, r: Float) =
    drawCircle(color, r, Offset(cx, cy))
