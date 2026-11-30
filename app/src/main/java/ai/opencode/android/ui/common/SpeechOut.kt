package ai.opencode.android.ui.common

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

/**
 * Read-aloud (2026-11-29, owner: text-to-speech level only; repaired 2026-11-30; play and pause
 * state added 2026-11-30).
 *
 * One system [TextToSpeech] engine, created on first use and kept for the app's life. A failure
 * goes back to the caller, which says so, and the next tap starts the engine again.
 *
 * [speakingKey] names the reply being read (null when silent). Each reply's button reads it, so
 * only the reply that is playing shows Pause.
 *
 * Must be called on the main thread; a tap handler is, and the engine's callbacks only set a
 * [StateFlow], which is safe from any thread.
 */
object SpeechOut {

    private val _speakingKey = MutableStateFlow<String?>(null)
    val speakingKey: StateFlow<String?> = _speakingKey.asStateFlow()

    private var engine: TextToSpeech? = null
    private var ready = false
    private var pending: Pending? = null

    private class Pending(val key: String, val text: String, val onUnavailable: () -> Unit)

    /** Reads [text] aloud as the reply named [key]. [onUnavailable] runs when no engine can speak it. */
    fun speak(context: Context, key: String, text: String, onUnavailable: () -> Unit = {}) {
        val spoken = plain(text)
        if (spoken.isBlank()) return
        _speakingKey.value = key
        val current = engine
        if (current != null && ready) {
            play(current, key, spoken, onUnavailable)
            return
        }
        pending = Pending(key, spoken, onUnavailable)
        if (current == null) {
            engine = TextToSpeech(context.applicationContext) { status -> onInit(status) }
        }
    }

    /** Stops the reading in progress and drops anything waiting for the engine. */
    fun stop() {
        pending = null
        _speakingKey.value = null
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
        runCatching { current.setOnUtteranceProgressListener(progress) }
        val next = pending
        pending = null
        if (next != null) play(current, next.key, next.text, next.onUnavailable)
    }

    private fun play(tts: TextToSpeech, key: String, text: String, onUnavailable: () -> Unit) {
        val result = runCatching { tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, key) }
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
        _speakingKey.value = null
        runCatching { old?.shutdown() }
        next?.onUnavailable?.invoke()
    }

    /** Clears the playing state only for the reply that finished, so a newer reply is not cut off. */
    private fun finished(utteranceId: String?) {
        _speakingKey.update { if (it == utteranceId) null else it }
    }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}
        override fun onDone(utteranceId: String?) = finished(utteranceId)
        @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
        override fun onError(utteranceId: String?) = finished(utteranceId)
        override fun onError(utteranceId: String?, errorCode: Int) = finished(utteranceId)
        override fun onStop(utteranceId: String?, interrupted: Boolean) = finished(utteranceId)
    }

    /** Reads the words, not the markdown marks around them. */
    internal fun plain(text: String): String =
        text.replace(Regex("[*_#`>|~]"), " ").replace(Regex("\\s+"), " ").trim()
}
