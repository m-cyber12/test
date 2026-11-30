package ai.opencode.android.ui.common

/**
 * The only presentation choices the app persists for itself.
 *
 * Deliberately tiny: a theme and whether to use Material You colours. Everything
 * else the UI shows is server state, and the Phase 6 fence is that the UI layer
 * does not grow a state model of its own.
 */
enum class ThemeChoice { DARK, LIGHT, SYSTEM }

/**
 * Accessibility (2026-11-29, owner): how big the text is. The factor multiplies the system font
 * scale for every `sp` size; layout (`dp`) keeps its size.
 */
enum class TextSizeChoice(val scale: Float) { DEFAULT(1f), LARGE(1.15f), LARGEST(1.3f) }
