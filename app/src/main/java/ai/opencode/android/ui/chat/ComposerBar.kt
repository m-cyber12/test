package ai.opencode.android.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The composer's bar, laid out so its parts move between two states (2026-11-30, owner: the input
 * changes into a rounded rectangle when focused, and the controls move with it).
 *
 * Collapsed (pill): one row - attach, the field, the trailing control - inside the pill.
 * Expanded (rounded rectangle): the field takes the top row across the full width, and attach and
 * the trailing control sit on the bottom row, as in the reference.
 *
 * [progress] is 0 for the pill and 1 for the rectangle. The caller drives it (the keyboard's own height,
 * see the composer), so every position and the height follow it frame for frame: the controls travel to
 * their new places instead of cross-fading, and they move exactly with the keyboard.
 *
 * [endPad] is the gap between the trailing control and the container's right edge (2026-11-30,
 * owner: the Send button must not touch the rounded corner).
 */
@Composable
internal fun ComposerBar(
    progress: Float,
    attach: @Composable () -> Unit,
    field: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    endPad: Dp = 12.dp,
) {
    Layout(
        content = {
            attach()
            field()
            trailing()
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val t = progress
        val startPad = 8.dp.roundToPx()
        val rightPad = endPad.roundToPx()
        val gap = 6.dp.roundToPx()
        val padTop = 10.dp.roundToPx()
        val padBottom = 8.dp.roundToPx()
        val width = constraints.maxWidth

        val attachP = measurables[0].measure(Constraints())
        val trailingP = measurables[2].measure(Constraints())
        val controlsH = max(attachP.height, trailingP.height)

        val fullW = (width - startPad - rightPad).coerceAtLeast(0)
        val inlineW = (fullW - attachP.width - trailingP.width - 2 * gap).coerceAtLeast(0)
        val fieldW = lerpPx(inlineW, fullW, t).coerceAtLeast(0)
        val fieldP = measurables[1].measure(Constraints(minWidth = fieldW, maxWidth = fieldW))

        val inlineH = max(controlsH, fieldP.height) + 2 * startPad
        val expandedH = padTop + fieldP.height + gap + controlsH + padBottom
        val height = lerpPx(inlineH, expandedH, t)

        val inlineFieldY = (inlineH - fieldP.height) / 2
        val bottomRowTop = padTop + fieldP.height + gap

        val fieldX = lerpPx(startPad + attachP.width + gap, startPad, t)
        val fieldY = lerpPx(inlineFieldY, padTop, t)

        val attachX = startPad
        val attachY = lerpPx((inlineH - attachP.height) / 2, bottomRowTop + (controlsH - attachP.height) / 2, t)

        val trailX = width - rightPad - trailingP.width
        val trailY = lerpPx((inlineH - trailingP.height) / 2, bottomRowTop + (controlsH - trailingP.height) / 2, t)

        layout(width, height) {
            attachP.placeRelative(attachX, attachY)
            fieldP.placeRelative(fieldX, fieldY)
            trailingP.placeRelative(trailX, trailY)
        }
    }
}

private fun lerpPx(from: Int, to: Int, t: Float): Int = (from + (to - from) * t).roundToInt()

/**
 * The Pause mark (2026-11-30, owner): a rounded-corner square drawn as an outline, not a solid block.
 * Drawn with strokes so the shape is exact at any size.
 */
@Composable
internal fun PauseMark(color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size).clearAndSetSemantics { }) {
        val stroke = 2.0.dp.toPx()
        val inset = stroke / 2f
        drawRoundRect(
            color = color,
            topLeft = Offset(inset, inset),
            size = Size(this.size.width - stroke, this.size.height - stroke),
            cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
            style = Stroke(width = stroke),
        )
    }
}
