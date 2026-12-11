package ai.opencode.android.ui.common

import ai.opencode.android.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The four project surfaces - conversation, files, file changes, terminal - as a bottom bar. The owner's v8 decision
 * (thumb-reachable) still holds; the look is the floating bar of the navigator design (2026-12-12, the file
 * NavigatorBar.md): a rounded dark bubble with a gold rim, a soft shadow, and a wide gold-edged pill with the icon and
 * the name on the active surface. Every other surface shows its icon only.
 *
 * The contract is unchanged: same enum, same `project_tab_*` tags, same Tab role and selected state, same callback
 * shape, so the UI gates and the device driver's tab walk keep guarding the same surface. The bar stays in the layout
 * flow of each screen (the screen's own inset padding keeps it above the system bar).
 */
enum class ProjectTab { CHAT, FILES, CHANGES, TERMINAL }

// The navigator design's colours.
private val BarBgTop = Color(0xFF1B1810)
private val BarBg = Color(0xFF14120C)
private val BarBorder = Color(0xFF2E2A1C)
private val PuckBg = Color(0xFF241F10)
private val Gold = Color(0xFFEBC04C)
private val GoldLight = Color(0xFFF6D77A)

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

@Composable
fun ProjectTabs(
    current: ProjectTab,
    onSelect: (ProjectTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val bubble = RoundedCornerShape(40.dp)
    val chat = stringResource(R.string.project_tab_chat)
    val files = stringResource(R.string.project_tab_files)
    val changes = stringResource(R.string.project_tab_changes)
    val terminal = stringResource(R.string.project_tab_terminal)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            // floating: a soft black shadow and a faint gold glow
            .shadow(
                elevation = 24.dp,
                shape = bubble,
                ambientColor = Color.Black,
                spotColor = Gold.copy(alpha = 0.35f),
            )
            .clip(bubble)
            .background(Brush.verticalGradient(listOf(BarBgTop, BarBg)))
            // glassy rim: lighter gold on top, darker at the bottom
            .border(
                width = 0.5.dp,
                brush = Brush.verticalGradient(listOf(Gold.copy(alpha = 0.28f), BarBorder)),
                shape = bubble,
            ),
    ) {
        // top highlight, like light hitting a bubble
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(0.4f)
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, GoldLight.copy(alpha = 0.35f), Color.Transparent),
                    ),
                ),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val tabs = listOf(
                ProjectTab.CHAT to chat,
                ProjectTab.FILES to files,
                ProjectTab.CHANGES to changes,
                ProjectTab.TERMINAL to terminal,
            )
            tabs.forEach { (tab, label) ->
                val active = tab == current
                NavTab(
                    tab = tab,
                    label = label,
                    active = active,
                    onSelect = onSelect,
                    modifier = Modifier.weight(if (active) 126f else 66f),
                )
            }
        }
    }
}

@Composable
private fun NavTab(
    tab: ProjectTab,
    label: String,
    active: Boolean,
    onSelect: (ProjectTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val puck = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .height(48.dp)
            .then(
                if (active) {
                    Modifier
                        .clip(puck)
                        .background(PuckBg)
                        .border(0.5.dp, Gold.copy(alpha = 0.35f), puck)
                } else {
                    Modifier
                },
            )
            .clickable(enabled = !active) { onSelect(tab) }
            // The tag template stays INLINE in the semantics block: the harness selfcheck resolves gate lookups
            // against literals on `testTag` lines, and a tag built on a separate line is invisible to it.
            .semantics {
                testTag = "project_tab_${tab.name.lowercase()}"
                role = Role.Tab
                selected = active
                contentDescription = label
            },
        contentAlignment = Alignment.Center,
    ) {
        if (active) {
            // a small gold notch on top of the active pill
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .width(18.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(Gold),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            NavIcon(index = tab.ordinal, active = active)
            if (active) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = label,
                    color = GoldLight,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

/** The 3D isometric icon of each surface (96x96 grid, static). Index = [ProjectTab.ordinal]. */
@Composable
private fun NavIcon(index: Int, active: Boolean) {
    val c = if (active) OnPal else OffPal
    val iconSize = if (active) 38.dp else 34.dp

    Canvas(Modifier.size(iconSize)) {
        val s = this.size.minDimension / 96f

        withTransform({ scale(s, s, Offset.Zero) }) {
            when (index) {
                // Chat
                0 -> {
                    listOf(7f to c.dark, 3.5f to c.mid, 0f to c.gold).forEach { (d, col) ->
                        rr(col, 12f + d, 20f + d, 64f, 42f, 10f)
                        poly(col, 30f + d, 58f + d, 46f + d, 58f + d, 30f + d, 74f + d)
                    }
                    rro(c.light, 12f, 20f, 64f, 42f, 10f)
                    dot(c.ink, 30f, 41f, 4f)
                    dot(c.ink, 44f, 41f, 4f)
                    dot(c.ink, 58f, 41f, 4f)
                }

                // Sandbox
                1 -> {
                    poly(c.mid, 20f, 34f, 48f, 48f, 48f, 80f, 20f, 66f)
                    poly(c.dark, 48f, 48f, 76f, 34f, 76f, 66f, 48f, 80f)
                    poly(c.ink, 48f, 20f, 76f, 34f, 48f, 48f, 20f, 34f)
                    poly(c.gold, 20f, 34f, 48f, 48f, 48f, 53f, 20f, 39f)
                    poly(c.mid, 48f, 48f, 76f, 34f, 76f, 39f, 48f, 53f)
                    poly(c.light, 48f, 20f, 76f, 34f, 48f, 48f, 20f, 34f)
                }

                // Diff
                2 -> {
                    rr(c.dark, 17f, 31f, 44f, 54f, 8f)
                    rr(c.mid, 12f, 26f, 44f, 54f, 8f)
                    rr(c.light, 24f, 50.5f, 20f, 5f, 2.5f)
                    rr(c.mid, 45f, 21f, 44f, 54f, 8f)
                    rr(c.gold, 40f, 16f, 44f, 54f, 8f)
                    rro(c.light, 40f, 16f, 44f, 54f, 8f)
                    rr(c.ink, 52f, 40.5f, 20f, 5f, 2.5f)
                    rr(c.ink, 59.5f, 33f, 5f, 20f, 2.5f)
                }

                // Terminal
                else -> {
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
                    rr(c.light, 36f, 45f, 9f, 3.5f, 1.5f)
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
