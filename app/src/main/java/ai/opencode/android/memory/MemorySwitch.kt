package ai.opencode.android.memory

import android.content.Context
import android.content.SharedPreferences

/**
 * Item 13 (2026-12-01): whether the global memory is used by Agent, Chat and Workflow. Memory is opt-in: a new install
 * starts off. An install that already has a global file keeps it on, so nothing it relied on changes.
 */
class MemorySwitch private constructor(private val prefs: SharedPreferences) {
    /** [fallback] applies only until the user has chosen. */
    fun isOn(fallback: Boolean): Boolean = if (prefs.contains(KEY)) prefs.getBoolean(KEY, false) else fallback

    fun set(on: Boolean) {
        prefs.edit().putBoolean(KEY, on).apply()
    }

    companion object {
        private const val PREFS = "memory_switch"
        private const val KEY = "global_on"

        @Volatile
        private var instance: MemorySwitch? = null

        fun get(context: Context): MemorySwitch =
            instance ?: synchronized(this) {
                instance ?: MemorySwitch(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
                    .also { instance = it }
            }
    }
}
