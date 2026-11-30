package ai.opencode.android.ui.workflow

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import ai.opencode.android.R

const val TAG_WORKFLOW_USE_KEYBOARD = "workflow_use_keyboard"
const val TAG_WORKFLOW_CHIP_CLEAR = "workflow_chip_clear"

/**
 * Above the composer (2026-11-29, owner): the Use Workflow button appears while the keyboard is open,
 * and a chip names the workflow that starts with the next prompt. Clearing the chip drops it.
 */
@Composable
fun WorkflowStrip(
    activeName: String,
    keyboardOpen: Boolean,
    onOpen: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clearLabel = stringResource(R.string.workflow_chip_clear)
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedVisibility(
            visible = activeName.isNotEmpty(),
            enter = fadeIn(tween(220)) + expandVertically(tween(220)),
            exit = fadeOut(tween(160)) + shrinkVertically(tween(160)),
        ) {
            Surface(
                shape = RoundedCornerShape(percent = 50),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.workflow_chip_active, activeName),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier.size(36.dp).semantics {
                            testTag = TAG_WORKFLOW_CHIP_CLEAR
                            contentDescription = clearLabel
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = null,
                            modifier = Modifier.clearAndSetSemantics { },
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = keyboardOpen,
            enter = fadeIn(tween(200)) + expandVertically(tween(200)),
            exit = fadeOut(tween(140)) + shrinkVertically(tween(140)),
        ) {
            Button(
                onClick = onOpen,
                shape = RoundedCornerShape(percent = 50),
                modifier = Modifier.padding(bottom = 4.dp).semantics {
                    testTag = TAG_WORKFLOW_USE_KEYBOARD
                },
            ) {
                Text(stringResource(R.string.workflow_use_button))
            }
        }
    }
}
