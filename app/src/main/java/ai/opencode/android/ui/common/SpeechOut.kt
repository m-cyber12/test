package ai.opencode.android.ui.common

import android.content.Context
import android.speech.tts.TextToSpeech

/**
 * Read-aloud (2026-11-29, owner: keep it simple, text-to-speech level only). One system
 * [TextToSpeech] engine, created on first use and kept for the app's life. Must be called on the
 * main thread (a tap handler is).
 */
object SpeechOut {

    private var engine: TextToSpeech? = null
    private var ready = false
    private var waiting: String? = null

    fun speak(context: Context, text: String) {
        val spoken = plain(text)
        if (spoken.isBlank()) return
        if (engine == null) {
            engine = TextToSpeech(context.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                val next = waiting
                waiting = null
                if (ready && next != null) play(next)
            }
        }
        if (ready) play(spoken) else waiting = spoken
    }

    fun stop() {
        waiting = null
        engine?.stop()
    }

    private fun play(text: String) {
        engine?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "reply")
    }

    /** Reads the words, not the markdown marks around them. */
    internal fun plain(text: String): String =
        text.replace(Regex("[*_#`>|~]"), " ").replace(Regex("\\s+"), " ").trim()
}
