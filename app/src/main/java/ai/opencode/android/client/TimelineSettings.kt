package ai.opencode.android.client

import android.content.SharedPreferences

/**
 * 2026-12-05 (owner: trim the chat): the Changes timeline's settings, kept on the device. [trim] removes the later
 * prompts from the chat when the files go back (upstream's commit of the staged revert). The settings screen keeps
 * this store for further options.
 */
class TimelineSettings(private val prefs: SharedPreferences) {

    var trim: Boolean
        get() = prefs.getBoolean(KEY_TRIM, false)
        set(value) {
            prefs.edit().putBoolean(KEY_TRIM, value).apply()
        }

    companion object {
        const val FILE = "changes_timeline"
        private const val KEY_TRIM = "trim"
    }
}
