package ai.opencode.android.ui.chat

import ai.opencode.android.R
import ai.opencode.android.client.AppMode

/*
 * 2026-12-03 (owner, item 10): the mode icons are the ones supplied in icon.txt, used exactly as supplied:
 * chat = robot face, agent = chevrons with sparkle, workflow = branching flow. A custom mode gets the
 * fourth icon in that file, "custom" (the owner asked for three; this one is for the custom modes the model
 * creates, which the three cannot express).
 *
 * Two versions of each: the full gold tile (the mode switch), and the glyph alone with no tile (item 11: the
 * mode menu shows the same icons without backgrounds, and a glyph sits inside tiles that already have one).
 */

internal fun modeIconRes(mode: AppMode): Int = when (mode) {
    AppMode.AGENT -> R.drawable.ic_mode_agent
    AppMode.CHAT -> R.drawable.ic_mode_chat
    AppMode.WORKFLOW -> R.drawable.ic_mode_workflow
}

internal fun modeGlyphRes(mode: AppMode): Int = when (mode) {
    AppMode.AGENT -> R.drawable.ic_mode_agent_glyph
    AppMode.CHAT -> R.drawable.ic_mode_chat_glyph
    AppMode.WORKFLOW -> R.drawable.ic_mode_workflow_glyph
}

internal fun customModeIconRes(): Int = R.drawable.ic_mode_custom

internal fun customModeGlyphRes(): Int = R.drawable.ic_mode_custom_glyph
