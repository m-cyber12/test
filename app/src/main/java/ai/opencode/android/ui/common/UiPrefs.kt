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
enum class TextSizeChoice(val scale: Float) {
    DEFAULT(1f),
    MEDIUM(1.15f),
    LARGE(1.3f);

    companion object {
        /**
         * Three sizes (2026-11-30, owner: Default, Medium, Large). Installs that saved the old names
         * move across: the old LARGE (1.15) becomes MEDIUM, the old LARGEST (1.3) becomes LARGE.
         */
        fun restore(current: String?, legacy: String?): TextSizeChoice {
            current?.let { name -> runCatching { valueOf(name) }.getOrNull()?.let { return it } }
            return when (legacy) {
                "LARGE" -> MEDIUM
                "LARGEST" -> LARGE
                else -> DEFAULT
            }
        }
    }
}
