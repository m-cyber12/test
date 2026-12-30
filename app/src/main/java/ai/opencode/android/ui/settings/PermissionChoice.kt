package ai.opencode.android.ui.settings

import ai.opencode.android.R
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp

// A semantic denial stays visibly red even when Material You supplies a pastel error role.
private val PermissionDenyTone = Color(0xFFD83A3A)

/** The same selector is used by onboarding and Settings; policy writes stay with the caller. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PermissionChoices(
    permission: String,
    key: String,
    current: String,
    enabled: Boolean,
    onChoose: (String) -> Unit,
) {
    val selected = current.takeIf { it in setOf("ask", "allow", "deny") } ?: "ask"
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // One selected label gets the available width, not one third of a narrow screen. FlowRow
        // wraps whole controls at large font scales instead of cutting a word or shrinking a target.
        val labelWidth = (maxWidth - 72.dp).coerceAtLeast(1.dp)
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (value in listOf("ask", "allow", "deny")) {
                val label = stringResource(when (value) {
                    "allow" -> R.string.settings_permission_value_allow
                    "deny" -> R.string.settings_permission_value_deny
                    else -> R.string.settings_permission_value_ask
                })
                PermissionChoice(
                    value = value,
                    label = label,
                    accessibilityLabel = stringResource(R.string.settings_permission_choice_accessibility, permission, label),
                    selected = value == selected,
                    enabled = enabled,
                    labelWidth = labelWidth,
                    tag = "policy_${key}_$value",
                    onClick = { if (value != selected) onChoose(value) },
                )
            }
        }
    }
}

@Composable
private fun PermissionChoice(
    value: String,
    label: String,
    accessibilityLabel: String,
    selected: Boolean,
    enabled: Boolean,
    labelWidth: androidx.compose.ui.unit.Dp,
    tag: String,
    onClick: () -> Unit,
) {
    val chat = ChatTheme.chat
    val scheme = MaterialTheme.colorScheme
    val tone = when (value) {
        "allow" -> chat.success
        "deny" -> PermissionDenyTone
        else -> scheme.primary
    }
    val onTone = when (value) {
        "allow" -> scheme.onSecondary
        "deny" -> Color.White
        else -> scheme.onPrimary
    }
    val motion = tween<Color>(240, easing = FastOutSlowInEasing)
    val circle by animateColorAsState(
        if (selected) tone else chat.toolContainer, motion, label = "permission-circle-$tag",
    )
    val ink by animateColorAsState(
        if (selected) onTone else tone, motion, label = "permission-icon-$tag",
    )
    val container by animateColorAsState(
        if (selected) tone.copy(alpha = 0.12f) else Color.Transparent, motion, label = "permission-surface-$tag",
    )
    val opacity = if (enabled) 1f else 0.55f
    Surface(
        color = container.copy(alpha = container.alpha * opacity),
        shape = CircleShape,
        border = if (selected) BorderStroke(1.dp, tone.copy(alpha = 0.3f * opacity)) else null,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {
                testTag = tag
                contentDescription = accessibilityLabel
            },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(circle.copy(alpha = opacity), CircleShape)
                    .border(1.dp, if (selected) Color.Transparent else chat.toolBorder, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (value == "ask") {
                    Icon(
                        painterResource(R.drawable.ic_permission_ask),
                        contentDescription = null,
                        tint = ink.copy(alpha = opacity),
                        modifier = Modifier.size(24.dp),
                    )
                } else {
                    Icon(
                        imageVector = if (value == "allow") Icons.Filled.Check else Icons.Filled.Close,
                        contentDescription = null,
                        tint = ink.copy(alpha = opacity),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            AnimatedVisibility(
                visible = selected,
                enter = expandHorizontally(tween(260, easing = FastOutSlowInEasing), expandFrom = Alignment.Start) +
                    fadeIn(tween(180, delayMillis = 60)),
                exit = shrinkHorizontally(tween(220, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Start) +
                    fadeOut(tween(120)),
            ) {
                Row(Modifier.padding(end = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurface.copy(alpha = opacity),
                        modifier = Modifier.widthIn(max = labelWidth).clearAndSetSemantics { },
                    )
                }
            }
        }
    }
}
