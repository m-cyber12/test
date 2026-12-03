package ai.opencode.android.ui.chat

import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/**
 * 2026-12-02 (owner, item 9): where the last prompt sat in the chat, and where the input is, in root coordinates.
 * Both are written during layout. The bubble stays recorded after it leaves the chat, which is what lets the capsule
 * fly from where it was. Plain fields: nothing recomposes when they change, and they are read only on a restore.
 */
internal class PromptFlightAnchors {
    var bubble: Rect? = null
    var input: Rect? = null
}

/** Records the last user prompt's place in the chat. */
internal fun Modifier.promptFlightBubble(anchors: PromptFlightAnchors): Modifier =
    this.onGloballyPositioned { anchors.bubble = it.boundsInRoot() }

/** Records the composer's place, the target of the flight. */
internal fun Modifier.promptFlightInput(anchors: PromptFlightAnchors): Modifier =
    this.onGloballyPositioned { anchors.input = it.boundsInRoot() }

/** The arithmetic of the flight and its fade, kept pure so the JVM tests can check it. */
internal object PromptFlightMath {
    const val DURATION_MS = 460

    /** The capsule holds full opacity until this part of the flight, then fades out by the time it lands. */
    const val FADE_FROM = 0.85f

    /** Opacity at [progress] in 0..1: full until [FADE_FROM], then linear to 0 at the end. */
    fun fade(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        if (p <= FADE_FROM) return 1f
        return (1f - p) / (1f - FADE_FROM)
    }

    /** Linear interpolation, with [t] clamped to 0..1. */
    fun lerp(from: Float, to: Float, t: Float): Float = from + (to - from) * t.coerceIn(0f, 1f)
}

/**
 * The capsule that flies from the chat into the input when an untouched prompt is restored. A change of [seq]
 * starts one flight carrying [text]. The first composition never flies, so opening a chat does not replay an old
 * restore. A restore with no text (attachments only) does not fly.
 */
@Composable
internal fun PromptFlightLayer(anchors: PromptFlightAnchors, seq: Int, text: String) {
    val density = LocalDensity.current
    val chat = ChatTheme.chat
    val progress = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(seq) }
    var flight by remember { mutableStateOf<Pair<Rect, Rect>?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(seq) {
        if (seq == seen) return@LaunchedEffect
        seen = seq
        if (text.isBlank()) return@LaunchedEffect
        val target = anchors.input ?: return@LaunchedEffect
        // With no bubble on record (the chat was never shown), the capsule rises from just above the input.
        val lift = with(density) { 96.dp.toPx() }
        val start = anchors.bubble
            ?: Rect(target.left, target.top - lift, target.right, target.bottom - lift)
        flight = start to target
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMillis = PromptFlightMath.DURATION_MS, easing = FastOutSlowInEasing))
        flight = null
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() },
    ) {
        val current = flight ?: return@Box
        val (start, target) = current
        val p = progress.value
        val left = PromptFlightMath.lerp(start.left, target.left, p)
        val top = PromptFlightMath.lerp(start.top, target.top, p)
        val width = PromptFlightMath.lerp(start.width, target.width, p)
        val height = PromptFlightMath.lerp(start.height, target.height, p)
        Surface(
            color = chat.toolContainer,
            shape = RoundedCornerShape(percent = 50),
            border = BorderStroke(1.dp, chat.toolBorder),
            shadowElevation = 6.dp,
            modifier = Modifier
                .offset { IntOffset((left - origin.x).toInt(), (top - origin.y).toInt()) }
                .size(with(density) { DpSize(width.toDp(), height.toDp()) })
                .graphicsLayer { alpha = PromptFlightMath.fade(p) }
                .clearAndSetSemantics { },
        ) {
            Text(
                text = text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * 2026-12-02 (owner, item 9): a blank chat's heading and icon come back to their places. They rise in and fade up
 * whenever the blank state is shown again, for example after an untouched prompt is restored.
 */
@Composable
internal fun Modifier.blankChatReturn(): Modifier {
    val returned = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        returned.animateTo(1f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
    }
    return this.graphicsLayer {
        alpha = returned.value
        translationY = (1f - returned.value) * 24.dp.toPx()
    }
}
