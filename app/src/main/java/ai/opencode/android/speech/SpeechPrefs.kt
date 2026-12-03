package ai.opencode.android.speech

import android.content.Context

/**
 * The speech choices the user makes on the Voice Options page (2026-11-30, owner). They live on the
 * device only. An empty string means "the phone's own choice".
 */
object SpeechPrefs {
    private const val PREFS = "speech"
    private const val KEY_LANGUAGE = "tts_language"
    private const val KEY_VOICE = "tts_voice"
    private const val KEY_RATE = "tts_rate"
    private const val KEY_DICTATION = "dictation_language"

    /** Reading speed limits: half speed to double speed. */
    const val MIN_RATE = 0.5f
    const val MAX_RATE = 2f

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The read-aloud language as a BCP-47 tag, or "" for the phone's language. */
    fun language(context: Context): String = prefs(context).getString(KEY_LANGUAGE, "").orEmpty()
    fun setLanguage(context: Context, tag: String) = prefs(context).edit().putString(KEY_LANGUAGE, tag).apply()

    /** The chosen voice's engine name, or "" for the engine's default voice of that language. */
    fun voice(context: Context): String = prefs(context).getString(KEY_VOICE, "").orEmpty()
    fun setVoice(context: Context, name: String) = prefs(context).edit().putString(KEY_VOICE, name).apply()

    /** 2026-12-03 (owner, item 9): each voice has its own pitch, so the voices sound different. */
    fun pitch(context: Context): Float = prefs(context).getFloat("pitch", 1f)
    fun setPitch(context: Context, pitch: Float) = prefs(context).edit().putFloat("pitch", pitch).apply()

    fun rate(context: Context): Float = prefs(context).getFloat(KEY_RATE, 1f).coerceIn(MIN_RATE, MAX_RATE)
    fun setRate(context: Context, rate: Float) =
        prefs(context).edit().putFloat(KEY_RATE, rate.coerceIn(MIN_RATE, MAX_RATE)).apply()

    /** The voice-typing language as a BCP-47 tag, or "" for the phone's language. */
    fun dictationLanguage(context: Context): String = prefs(context).getString(KEY_DICTATION, "").orEmpty()
    fun setDictationLanguage(context: Context, tag: String) =
        prefs(context).edit().putString(KEY_DICTATION, tag).apply()
}
