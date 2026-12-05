package ai.opencode.android.client

import android.content.SharedPreferences

/**
 * 2026-12-05 (owner: trim the chat): the Changes timeline's two settings, kept on the device.
 * [trim] removes the later prompts from the chat when the files go back (upstream's commit of the staged revert).
 * [noticeAnswered] is set once the first-use notice has been answered, so it is not shown again.
 */
class TimelineSettings(private val prefs: SharedPreferences) {

    var trim: Boolean
        get() = prefs.getBoolean(KEY_TRIM, false)
        set(value) {
            prefs.edit().putBoolean(KEY_TRIM, value).apply()
        }

    var noticeAnswered: Boolean
        get() = prefs.getBoolean(KEY_NOTICE_ANSWERED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_NOTICE_ANSWERED, value).apply()
        }

    companion object {
        const val FILE = "changes_timeline"
        private const val KEY_TRIM = "trim"
        private const val KEY_NOTICE_ANSWERED = "notice_answered"
    }
}
