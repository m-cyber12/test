package ai.opencode.android.speech

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent

/**
 * The languages the phone's speech recogniser accepts for voice typing (2026-11-30, owner). The list
 * comes from the recogniser itself (its own broadcast), so it is never a guess from this app.
 */
object VoiceTyping {

    /** Asks the recogniser for its languages (BCP-47 tags). [onResult] gets an empty list when it cannot say. */
    fun supportedLanguages(context: Context, onResult: (List<String>) -> Unit) {
        val intent = runCatching { RecognizerIntent.getVoiceDetailsIntent(context) }.getOrNull()
        if (intent == null) {
            onResult(emptyList())
            return
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                val list = getResultExtras(true)?.getStringArrayList(RecognizerIntent.EXTRA_SUPPORTED_LANGUAGES)
                onResult(list?.toList().orEmpty())
            }
        }
        runCatching {
            context.applicationContext.sendOrderedBroadcast(
                intent,
                null,
                receiver,
                Handler(Looper.getMainLooper()),
                Activity.RESULT_OK,
                null,
                null,
            )
        }.onFailure { onResult(emptyList()) }
    }
}
