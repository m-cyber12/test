package ai.opencode.android.ui.projects

import ai.opencode.android.ui.common.SheetDialog
import ai.opencode.android.ui.common.SheetScrim
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.opencode.android.R
import ai.opencode.android.ui.chat.sheetSurface
import ai.opencode.android.ui.theme.ChatTheme

/** How a confirmation reads: a destructive one is red; a plain one (such as Merge) takes the primary colour. */
internal enum class ConfirmTone { DESTRUCTIVE, PRIMARY }

/**
 * The one confirmation style of the projects, worktree and pull request screens (2026-12-19, owner: every confirmation
 * looks the same, and the old system alert is gone). A rounded card on the sheet surface: an icon in a tinted disc
 * that settles into place, a title, a short body, an optional [detail] line in the project's monospace face that names
 * the thing being changed, and two capsule buttons. It fades and scales in, and it fades out before the answer is acted
 * on, so no action runs while the card is still on screen (DESIGN §0 transition, §5 finite motion).
 */
@Composable
internal fun ConfirmCard(
    @DrawableRes icon: Int,
    tone: ConfirmTone,
    title: String,
    body: String,
    confirmText: String,
    confirmTag: String,
    cancelTag: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    detail: String = "",
) {
    val shown = remember { MutableTransitionState(false) }
    var then by remember { mutableStateOf<(() -> Unit)?>(null) }
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        shown.targetState = true
        settled = true
    }
    LaunchedEffect(shown.isIdle, shown.targetState) {
        if (shown.isIdle && !shown.targetState) {
            val action = then
            then = null
            action?.invoke()
        }
    }
    fun close(action: () -> Unit) {
        then = action
        shown.targetState = false
    }
    val accent = if (tone == ConfirmTone.DESTRUCTIVE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val discScale by animateFloatAsState(if (settled) 1f else 0.6f, tween(280), label = "confirmDisc")
    SheetDialog(onDismissRequest = { close(onDismiss) }) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            SheetScrim(shown)
            AnimatedVisibility(
                visibleState = shown,
                enter = fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.92f),
                exit = fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.92f),
            ) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(sheetSurface())
                        .border(1.dp, ChatTheme.chat.toolBorder, RoundedCornerShape(28.dp))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .graphicsLayer {
                                scaleX = discScale
                                scaleY = discScale
                            }
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(icon),
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(26.dp).clearAndSetSemantics { },
                        )
                    }
                    Text(
                        title,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        body,
                        color = ChatTheme.chat.muted,
                        fontSize = 14.sp,
                    )
                    if (detail.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(ChatTheme.chat.toolContainer)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text(
                                detail,
                                color = ChatTheme.chat.onToolContainer,
                                fontFamily = Mono,
                                fontSize = 13.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ConfirmButton(
                            text = stringResource(R.string.action_cancel),
                            tag = cancelTag,
                            fill = ChatTheme.chat.toolContainer,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            onClick = { close(onDismiss) },
                        )
                        ConfirmButton(
                            text = confirmText,
                            tag = confirmTag,
                            fill = accent,
                            color = if (tone == ConfirmTone.DESTRUCTIVE) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.weight(1f),
                            onClick = { close(onConfirm) },
                        )
                    }
                }
            }
        }
    }
}

/** A capsule button of a [ConfirmCard]. */
@Composable
private fun ConfirmButton(text: String, tag: String, fill: Color, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .height(52.dp)
            .clip(CircleShape)
            .background(fill)
            .clickable(onClick = onClick)
            .semantics { testTag = tag },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = color, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}
