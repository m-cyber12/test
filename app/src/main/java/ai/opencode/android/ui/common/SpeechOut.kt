package ai.opencode.android.ui.common

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Read-aloud (2026-11-29, owner: text-to-speech level only; repaired 2026-11-30).
 *
 * One system [TextToSpeech] engine, created on first use and kept for the app's life. The earlier
 * version failed without a word: on Android 11 and later the engine is hidden from the app unless the
 * manifest names it (the `<queries>` entries), it never set a voice, and it waited forever when the
 * engine did not start. Now a failure goes back to the caller, which says so, and the next tap starts
 * the engine again.
 *
 * Must be called on the main thread; a tap handler is, and so is the engine's init callback.
 */
object SpeechOut {

    private var engine: TextToSpeech? = null
    private var ready = false
    private var pending: Pending? = null

    private class Pending(val text: String, val onUnavailable: () -> Unit)

    /** Reads [text] aloud. [onUnavailable] runs when no engine can speak it. */
    fun speak(context: Context, text: String, onUnavailable: () -> Unit = {}) {
        val spoken = plain(text)
        if (spoken.isBlank()) return
        val current = engine
        if (current != null && ready) {
            play(current, spoken, onUnavailable)
            return
        }
        pending = Pending(spoken, onUnavailable)
        if (current == null) {
            engine = TextToSpeech(context.applicationContext) { status -> onInit(status) }
        }
    }

    /** Stops the reading in progress and drops anything waiting for the engine. */
    fun stop() {
        pending = null
        runCatching { engine?.stop() }
    }

    private fun onInit(status: Int) {
        val current = engine ?: return
        if (status != TextToSpeech.SUCCESS) {
            fail()
            return
        }
        ready = true
        // The phone's own language when the engine has a voice for it; otherwise the engine's default.
        runCatching { current.setLanguage(Locale.getDefault()) }
        val next = pending
        pending = null
        if (next != null) play(current, next.text, next.onUnavailable)
    }

    private fun play(tts: TextToSpeech, text: String, onUnavailable: () -> Unit) {
        val result = runCatching { tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "reply") }
            .getOrDefault(TextToSpeech.ERROR)
        if (result == TextToSpeech.ERROR) {
            fail()
            onUnavailable()
        }
    }

    /** Drops the engine so the next tap starts a fresh one; tells whoever was waiting. */
    private fun fail() {
        val old = engine
        engine = null
        ready = false
        val next = pending
        pending = null
        runCatching { old?.shutdown() }
        next?.onUnavailable?.invoke()
    }

    /** Reads the words, not the markdown marks around them. */
    internal fun plain(text: String): String =
        text.replace(Regex("[*_#`>|~]"), " ").replace(Regex("\\s+"), " ").trim()
}
