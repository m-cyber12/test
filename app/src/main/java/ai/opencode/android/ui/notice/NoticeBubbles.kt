package ai.opencode.android.ui.notice

import ai.opencode.android.client.NoticeTone
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** One notice on the queue. [id] is the counter value it was set with. */
private data class Bubble(val id: Int, val text: String, val tone: NoticeTone) {
    /** How long it stays before it leaves to the right. Errors stay a little longer: they are the ones to read. */
    val holdMs: Long get() = if (tone == NoticeTone.ERROR) 6_000L else 3_000L
}

/**
 * 2026-12-12 (owner): every notice appears as a bubble from the right edge of the screen, in the colour of what it says:
 * green when it worked, yellow while a restore or fork is still running, red when it failed, grey otherwise. A bubble
 * leaves to the right after 3 seconds (6 for errors), or sooner when the user drags it to the right.
 *
 * [notice] with its [seq] queues a bubble. The repository bumps [seq] for every notice, so the same text twice still
 * shows. [progress] shows its own yellow bubble while it is not empty; that one does not leave by itself.
 */
@Composable
fun NoticeBubbles(
    notice: String,
    tone: NoticeTone,
    seq: Int,
    progress: String,
    // A bubble that is new when the screen opens (the fork's notice, shown on the chat page it opens): its [seq] counts.
    startWithNotice: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val queue = remember { mutableStateListOf<Bubble>() }
    // The counter this screen starts with is not a new notice: only a change makes one (unless [startWithNotice]).
    var lastSeq by remember { mutableStateOf(if (startWithNotice) seq - 1 else seq) }
    LaunchedEffect(seq) {
        if (seq != lastSeq) {
            lastSeq = seq
            if (notice.isNotBlank()) {
                queue.add(Bubble(seq, notice, tone))
                // A burst of notices must not pile up off the screen: the oldest waiting ones go first.
                while (queue.size > 3) queue.removeAt(0)
            }
        }
    }
    val head = queue.firstOrNull()
    // The timer belongs to the bubble on top. When it ends, that bubble leaves and the next one starts its own timer.
    LaunchedEffect(head?.id) {
        val current = head ?: return@LaunchedEffect
        delay(current.holdMs)
        queue.remove(current)
    }

    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.End,
    ) {
        AnimatedVisibility(
            visible = progress.isNotEmpty(),
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
        ) {
            BubbleBody(
                text = progress,
                tone = NoticeTone.PROGRESS,
                tag = "notice_progress",
            )
        }
        AnimatedContent(
            targetState = head,
            transitionSpec = {
                (slideInHorizontally(initialOffsetX = { it }) + fadeIn()) togetherWith
                    (slideOutHorizontally(targetOffsetX = { it }) + fadeOut())
            },
            label = "notice_bubble",
        ) { shown ->
            if (shown != null) {
                SwipeAwayBubble(bubble = shown, onDismiss = { queue.remove(shown) })
            }
        }
    }
}

/**
 * The bubble follows a drag to the right. Released past 64 dp, it leaves to the right; released short, it springs back.
 * A drag to the left does nothing.
 */
@Composable
private fun SwipeAwayBubble(bubble: Bubble, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val dragX = remember(bubble.id) { Animatable(0f) }
    val leaveAt = with(density) { 64.dp.toPx() }
    BubbleBody(
        text = bubble.text,
        tone = bubble.tone,
        tag = "notice_bubble",
        modifier = Modifier
            .offset { IntOffset(dragX.value.roundToInt(), 0) }
            .pointerInput(bubble.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (dragX.value > leaveAt) {
                                dragX.animateTo(4_000f)
                                onDismiss()
                            } else {
                                dragX.animateTo(0f)
                            }
                        }
                    },
                    onDragCancel = { scope.launch { dragX.animateTo(0f) } },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        scope.launch { dragX.snapTo((dragX.value + amount).coerceAtLeast(0f)) }
                    },
                )
            },
    )
}

@Composable
private fun BubbleBody(
    text: String,
    tone: NoticeTone,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val accent = accentOf(tone)
    Surface(
        modifier = modifier.widthIn(max = 340.dp).semantics { testTag = tag },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.5.dp, accent),
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // A still dot, not a spinner: an indeterminate spinner is an infinite animation, and the UI gates
            // (Compose test clock) hang on those. The words say what is running.
            Box(Modifier.size(10.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** The colour of each tone. Green = done, yellow = working, red = failed, grey = plain information. */
@Composable
private fun accentOf(tone: NoticeTone): Color = when (tone) {
    NoticeTone.SUCCESS -> ChatTheme.chat.success
    NoticeTone.PROGRESS -> ChatTheme.chat.goldBright
    NoticeTone.ERROR -> MaterialTheme.colorScheme.error
    NoticeTone.INFO -> MaterialTheme.colorScheme.outline
}
