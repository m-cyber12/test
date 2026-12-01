package ai.opencode.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import ai.opencode.android.R
import ai.opencode.android.speech.ReadAloud
import ai.opencode.android.speech.ReadPhase
import ai.opencode.android.speech.ReadState
import ai.opencode.android.ui.common.PlayPauseMorph
import ai.opencode.android.ui.theme.ChatTheme

const val TAG_READ_ALOUD_BUBBLE = "read_aloud_bubble"
const val TAG_READ_ALOUD_TOGGLE = "read_aloud_toggle"
const val TAG_READ_ALOUD_TIMELINE = "read_aloud_timeline"
const val TAG_READ_ALOUD_CLOSE = "read_aloud_close"

/**
 * The playback bubble under the Read Aloud button (2026-11-30, owner, after the reference): a play or
 * pause control, a seekable timeline with the elapsed time, and an X on the right. Pause freezes the
 * timeline and keeps the bubble. Only the X stops the reading and removes the bubble.
 */
@Composable
fun ReadAloudBubble(state: ReadState, modifier: Modifier = Modifier) {
    val chat = ChatTheme.chat
    val closeLabel = stringResource(R.string.read_aloud_close)
    val toggleLabel = stringResource(if (state.phase == ReadPhase.Playing) R.string.chat_read_aloud_pause else R.string.chat_read_aloud)
    // The slider shows the drag while the finger is down, and the playback position otherwise.
    var dragging by remember { mutableStateOf<Float?>(null) }
    val total = state.durationMs.coerceAtLeast(1L)
    val fraction = dragging ?: (state.positionMs.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val elapsedMs = (fraction * total.toFloat()).toLong()
    val preparing = state.phase == ReadPhase.Preparing

    // 2026-12-01 (owner): a rectangle with softened corners, not a pill.
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, chat.toolBorder),
        modifier = modifier
            .widthIn(max = 360.dp)
            .semantics { testTag = TAG_READ_ALOUD_BUBBLE },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp),
        ) {
            IconButton(
                onClick = { ReadAloud.toggle() },
                enabled = !preparing && state.seekable,
                modifier = Modifier.size(40.dp).semantics {
                    testTag = TAG_READ_ALOUD_TOGGLE
                    contentDescription = toggleLabel
                },
            ) {
                if (preparing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    PlayPauseMorph(
                        playing = state.phase == ReadPhase.Playing,
                        tint = MaterialTheme.colorScheme.onSurface,
                        iconSize = 19.dp,
                    )
                }
            }
            if (preparing) {
                Text(
                    text = stringResource(R.string.read_aloud_preparing),
                    style = MaterialTheme.typography.labelMedium,
                    color = chat.muted,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
            } else {
                Slider(
                    value = fraction,
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        dragging?.let { ReadAloud.seekTo(it) }
                        dragging = null
                    },
                    enabled = state.seekable,
                    modifier = Modifier.weight(1f).semantics { testTag = TAG_READ_ALOUD_TIMELINE },
                )
                Text(
                    text = clock(elapsedMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = chat.muted,
                    modifier = Modifier.padding(horizontal = 4.dp).clearAndSetSemantics { },
                )
            }
            IconButton(
                onClick = { ReadAloud.stop() },
                modifier = Modifier.size(40.dp).semantics {
                    testTag = TAG_READ_ALOUD_CLOSE
                    contentDescription = closeLabel
                },
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = null,
                    tint = chat.muted,
                    modifier = Modifier.size(18.dp).clearAndSetSemantics { },
                )
            }
        }
    }
}

/** Minutes and seconds, as the bubble shows the elapsed time: 00:08. */
internal fun clock(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
