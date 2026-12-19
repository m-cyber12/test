package ai.opencode.android.ui.common

import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import ai.opencode.android.ui.theme.ChatTheme

/** The alpha of a diff row's tint: visible, and the text stays readable on it. */
private const val DIFF_TINT_ALPHA = 0.16f

/**
 * The tint of one diff row (2026-12-19, owner): green for an added line, red for a removed one, none for context. Used by
 * every diff, so the Changes screen and the pull request files look the same.
 */
@Composable
internal fun diffTint(line: String): Color = when {
    line.startsWith("+") -> ChatTheme.chat.success.copy(alpha = DIFF_TINT_ALPHA)
    line.startsWith("-") -> MaterialTheme.colorScheme.error.copy(alpha = DIFF_TINT_ALPHA)
    else -> Color.Transparent
}

/** A line number of a diff, four digits wide, in the muted colour. Blank when the line has no number on that side. */
@Composable
internal fun DiffNumber(number: Int?, style: TextStyle) {
    Text(
        text = number?.toString()?.padStart(4) ?: "    ",
        style = style,
        color = ChatTheme.chat.muted,
    )
}
