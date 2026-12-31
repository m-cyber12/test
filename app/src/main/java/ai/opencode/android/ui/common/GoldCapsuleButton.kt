package ai.opencode.android.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ai.opencode.android.ui.theme.ChatTheme

/** Dark ink for text on the gold gradient (the same value WorktreesSheet uses). */
private val GoldInk = Color(0xFF1A1407)

/**
 * The primary action of a screen (DESIGN.md section 3): a 52 dp capsule on the gold gradient with
 * dark ink text. Disabled, it takes the tool surface with muted text, so it never looks tappable
 * when it is not (UI review 2, items 12 and 21).
 */
@Composable
fun GoldCapsuleButton(
    label: String,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val chat = ChatTheme.chat
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(CircleShape)
            .background(
                if (enabled) {
                    Brush.verticalGradient(listOf(chat.goldBright, chat.goldDeep))
                } else {
                    Brush.verticalGradient(listOf(chat.toolContainer, chat.toolContainer))
                },
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { testTag = tag },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) GoldInk else chat.muted,
            textAlign = TextAlign.Center,
        )
    }
}
