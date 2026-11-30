package ai.opencode.android.ui

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Items the Android share sheet sent to this app (2026-11-29, owner): text, and files or photos
 * from any app. [MainActivity] offers the payload; [AppRoot] takes it once and puts it into the
 * prompt - text into the draft, files through the same staging as the attach menu.
 */
object ShareIntake {

    data class Payload(val text: String, val uris: List<Uri>)

    private val _pending = MutableStateFlow<Payload?>(null)
    val pending: StateFlow<Payload?> = _pending.asStateFlow()

    fun offer(payload: Payload) {
        if (payload.text.isBlank() && payload.uris.isEmpty()) return
        _pending.value = payload
    }

    /** Returns the waiting payload and clears it, so it is applied only once. */
    fun take(): Payload? {
        val p = _pending.value
        _pending.value = null
        return p
    }
}
