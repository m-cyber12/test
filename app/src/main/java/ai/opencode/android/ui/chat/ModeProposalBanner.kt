package ai.opencode.android.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.opencode.android.R
import ai.opencode.android.client.CustomModeRefusal
import ai.opencode.android.client.ModeProposal
import ai.opencode.android.client.ProposalParse

/**
 * Slice 5, Phase B (2026-12-02): a mode the model proposed, waiting for the user. Nothing changes until Save is
 * pressed. A proposal that cannot be saved shows its reason and can only be dismissed.
 */
@Composable
fun ModeProposalBanner(
    proposal: ProposalParse,
    onSave: (ModeProposal) -> CustomModeRefusal?,
    onDismiss: (String) -> Unit,
) {
    var error by remember(proposal) { mutableStateOf<CustomModeRefusal?>(null) }
    val callID = when (proposal) {
        is ProposalParse.Ok -> proposal.proposal.callID
        is ProposalParse.Invalid -> proposal.callID
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .semantics { testTag = "mode_proposal" },
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (proposal) {
                is ProposalParse.Ok -> ProposalDetails(proposal.proposal)
                is ProposalParse.Invalid -> Text(
                    stringResource(R.string.mode_proposal_invalid),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            error?.let { why ->
                Text(
                    stringResource(customModeErrorText(why)),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { onDismiss(callID) },
                    modifier = Modifier.semantics { testTag = "mode_proposal_dismiss" },
                ) {
                    Text(stringResource(R.string.mode_proposal_dismiss))
                }
                if (proposal is ProposalParse.Ok) {
                    Button(
                        onClick = {
                            val why = onSave(proposal.proposal)
                            if (why != null) error = why
                        },
                        modifier = Modifier.semantics { testTag = "mode_proposal_save" },
                    ) {
                        Text(stringResource(R.string.mode_proposal_save))
                    }
                }
            }
        }
    }
}

@Composable
private fun ProposalDetails(p: ModeProposal) {
    Text(
        stringResource(
            if (p.modeID == null) R.string.mode_proposal_new else R.string.mode_proposal_change,
            p.name,
        ),
        style = MaterialTheme.typography.titleSmall,
    )
    if (p.reason.isNotBlank()) {
        Text(p.reason, style = MaterialTheme.typography.bodySmall)
    }
    Text(
        p.instructions,
        style = MaterialTheme.typography.bodySmall,
        maxLines = 4,
        overflow = TextOverflow.Ellipsis,
    )
    p.steps?.let { n ->
        Text(stringResource(R.string.mode_proposal_steps, n), style = MaterialTheme.typography.bodySmall)
    }
    if (p.seniorEngineer) {
        Text(stringResource(R.string.mode_proposal_senior), style = MaterialTheme.typography.bodySmall)
    }
    Text(
        stringResource(R.string.mode_proposal_hint),
        style = MaterialTheme.typography.bodySmall,
    )
}
