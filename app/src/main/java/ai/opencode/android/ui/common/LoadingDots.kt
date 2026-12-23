package ai.opencode.android.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Three dots that take turns while a value loads (2026-12-22, owner: the placeholder keeps its three dots and gains motion).
 * One dot is lit at a time, and the lit dot moves on every 320 ms. It is a timer with finite animations, not an infinite
 * animation, because the UI gates do not allow infinite animations.
 */
@Composable
internal fun LoadingDots(color: Color, modifier: Modifier = Modifier) {
    var lit by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(320L)
            lit = (lit + 1) % 3
        }
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { i ->
            val dotAlpha by animateFloatAsState(
                targetValue = if (i == lit) 0.95f else 0.3f,
                animationSpec = tween(durationMillis = 260),
                label = "loadingDot",
            )
            Box(Modifier.size(5.dp).alpha(dotAlpha).background(color, CircleShape))
        }
    }
}
