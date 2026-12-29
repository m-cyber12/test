package ai.opencode.android.ui.common

import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/**
 * The window of a sheet or a confirm card. The window's own dim is switched off here: a dialog window dims the whole
 * screen at full strength the moment it opens, ahead of the sheet, and keeps the dim after the sheet has gone (owner,
 * 2026-12-23: the background darkened for a moment on open and on close). [SheetScrim] fades the dim with the sheet.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SheetDialog(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND) }
        // Dialog has its own Android Compose owner; the Activity's semantics do not cross windows.
        Box(Modifier.semantics { testTagsAsResourceId = true }, propagateMinConstraints = true) {
            content()
        }
    }
}

/** The dim behind a sheet. It fades in with the sheet's own 220 ms fade and out with its 180 ms fade. */
@Composable
fun BoxScope.SheetScrim(shown: MutableTransitionState<Boolean>) {
    AnimatedVisibility(
        visibleState = shown,
        modifier = Modifier.matchParentSize(),
        enter = fadeIn(tween(220)),
        exit = fadeOut(tween(180)),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
    }
}
