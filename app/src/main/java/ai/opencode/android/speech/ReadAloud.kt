package ai.opencode.android.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Where the one reply being read is (2026-11-30, owner: Pause freezes the timeline, the bubble stays). */
enum class ReadPhase { Preparing, Playing, Paused, Finished }

/**
 * The reply being read aloud. [seekable] is false on an engine that cannot save audio: the reply is then
 * spoken straight through, and only Stop works.
 */
data class ReadState(
    val key: String,
    val phase: ReadPhase,
    val positionMs: Long,
    val durationMs: Long,
    val seekable: Boolean,
)

/**
 * Read Aloud (2026-11-30, owner). It uses the phone's own text-to-speech engine ([TextToSpeech]); the
 * voices and languages are whatever that engine offers, read at run time.
 *
 * Latency: the engine starts when the app starts ([warm]), not on the first tap. Each reply is written
 * to a cache file once, so a replay starts at once, and the file gives a real duration, pause and seek.
 *
 * One reply at a time. [keepOnly] and [stop] clear it when its message leaves the transcript, and
 * [pause] runs when the app stops, so no playback is left running without its bubble.
 *
 * Must be driven from the main thread (tap handlers and lifecycle callbacks are). Engine callbacks
 * arrive on other threads and are moved to the main thread before they touch state.
 */
object ReadAloud {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<ReadState?>(null)
    val state: StateFlow<ReadState?> = _state.asStateFlow()

    private val _engineReady = MutableStateFlow(false)
    /** True once the engine is up. Voice Options waits for this before it lists voices. */
    val engineReady: StateFlow<Boolean> = _engineReady.asStateFlow()

    private val _languages = MutableStateFlow<List<Locale>>(emptyList())
    /** Languages the engine has voices for, by display name. */
    val languages: StateFlow<List<Locale>> = _languages.asStateFlow()

    private var engine: TextToSpeech? = null
    private var ready = false
    private var appContext: Context? = null
    private val waiting = ArrayList<(Boolean) -> Unit>()

    private var player: MediaPlayer? = null
    private var ticker: Job? = null

    /** Bumped on every start and stop, so a late engine callback for an old reply does nothing. */
    private var generation = 0

    // ---- engine ------------------------------------------------------------------------------

    /** Starts the engine if it is not running. Called once at app start; safe to call again. */
    fun warm(context: Context) {
        appContext = context.applicationContext
        if (engine != null) return
        engine = TextToSpeech(context.applicationContext) { status -> onInit(status) }
    }

    private fun onInit(status: Int) {
        val tts = engine ?: return
        if (status != TextToSpeech.SUCCESS) {
            // The engine failed: drop it, so the next use starts a fresh one, and tell whoever waits.
            runCatching { tts.shutdown() }
            engine = null
            ready = false
            _engineReady.value = false
            val callers = waiting.toList()
            waiting.clear()
            callers.forEach { it(false) }
            return
        }
        ready = true
        _engineReady.value = true
        _languages.value = runCatching { tts.availableLanguages?.toList().orEmpty() }
            .getOrDefault(emptyList())
            .sortedBy { it.getDisplayName(Locale.getDefault()) }
        val callers = waiting.toList()
        waiting.clear()
        callers.forEach { it(true) }
    }

    /** Runs [action] once the engine is up, or reports false when it cannot start. */
    private fun whenReady(context: Context, action: (Boolean) -> Unit) {
        warm(context)
        if (ready) action(true) else waiting += action
    }

    /** Applies the chosen language, voice and speed to the engine. A language it lacks falls back to the phone's. */
    private fun configure(tts: TextToSpeech, context: Context) {
        val wanted = SpeechPrefs.language(context)
        val locale = if (wanted.isNotEmpty()) Locale.forLanguageTag(wanted) else Locale.getDefault()
        val result = tts.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.getDefault())
        }
        val voiceName = SpeechPrefs.voice(context)
        if (voiceName.isNotEmpty()) {
            runCatching { tts.voices }.getOrNull()?.firstOrNull { it.name == voiceName }?.let { tts.setVoice(it) }
        }
        tts.setSpeechRate(SpeechPrefs.rate(context))
        tts.setPitch(SpeechPrefs.pitch(context))
    }

    /** The voices the engine offers for one language, the ones that work offline first. */
    fun voicesFor(language: String): List<Voice> {
        val tts = engine ?: return emptyList()
        val lang = Locale.forLanguageTag(language).language
        return runCatching { tts.voices }.getOrNull().orEmpty()
            .filter { it.locale.language == lang }
            .sortedWith(compareBy<Voice> { it.isNetworkConnectionRequired }.thenBy { it.name })
    }

    // ---- reading -----------------------------------------------------------------------------

    /** Reads [spoken] (already filtered by [SpokenText]) as the reply named [key]. */
    fun start(context: Context, key: String, spoken: String, onUnavailable: () -> Unit = {}) {
        if (spoken.isBlank()) return
        stop()
        val token = generation
        _state.value = ReadState(key, ReadPhase.Preparing, 0L, 0L, seekable = true)
        whenReady(context) { ok ->
            if (token != generation) return@whenReady
            val tts = engine
            if (!ok || tts == null) return@whenReady fail(onUnavailable)
            configure(tts, context)
            val file = cacheFile(context, spoken)
            if (file.length() > 0L) {
                play(file, token, key, onUnavailable)
                return@whenReady
            }
            file.parentFile?.let { prune(it, keep = file) }
            val utterance = "read-$token"
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) {
                    if (id == utterance) scope.launch { if (token == generation) play(file, token, key, onUnavailable) }
                }
                @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
                override fun onError(id: String?) = onSynthesisError(id, utterance, token, key, spoken, onUnavailable)
                override fun onError(id: String?, errorCode: Int) =
                    onSynthesisError(id, utterance, token, key, spoken, onUnavailable)
            })
            val written = runCatching { tts.synthesizeToFile(spoken, Bundle(), file, utterance) }
                .getOrDefault(TextToSpeech.ERROR)
            if (written == TextToSpeech.ERROR) {
                file.delete()
                speakDirectly(tts, key, spoken, token, utterance, onUnavailable)
            }
        }
    }

    private fun onSynthesisError(
        id: String?,
        utterance: String,
        token: Int,
        key: String,
        spoken: String,
        onUnavailable: () -> Unit,
    ) {
        if (id != utterance) return
        scope.launch {
            if (token != generation) return@launch
            // The audio file could not be written: speak it straight through instead (no pause or seek).
            val tts = engine ?: return@launch fail(onUnavailable)
            speakDirectly(tts, key, spoken, token, utterance + "-direct", onUnavailable)
        }
    }

    private fun speakDirectly(
        tts: TextToSpeech,
        key: String,
        spoken: String,
        token: Int,
        utterance: String,
        onUnavailable: () -> Unit,
    ) {
        val result = runCatching { tts.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, utterance) }
            .getOrDefault(TextToSpeech.ERROR)
        if (result == TextToSpeech.ERROR) return fail(onUnavailable)
        _state.value = ReadState(key, ReadPhase.Playing, 0L, 0L, seekable = false)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit
            override fun onDone(id: String?) = finishedDirect(token, utterance, id)
            @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
            override fun onError(id: String?) = finishedDirect(token, utterance, id)
            override fun onError(id: String?, errorCode: Int) = finishedDirect(token, utterance, id)
        })
    }

    private fun finishedDirect(token: Int, utterance: String, id: String?) {
        if (id != utterance) return
        scope.launch {
            if (token != generation) return@launch
            ticker?.cancel()
            _state.value = _state.value?.copy(phase = ReadPhase.Finished)
        }
    }

    private fun play(file: File, token: Int, key: String, onUnavailable: () -> Unit) {
        if (token != generation) return
        val mp = MediaPlayer()
        val opened = runCatching {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            mp.setDataSource(file.absolutePath)
            mp.prepare()
        }.isSuccess
        if (!opened) {
            runCatching { mp.release() }
            file.delete()
            return fail(onUnavailable)
        }
        mp.setOnCompletionListener {
            if (token == generation) {
                ticker?.cancel()
                _state.value = _state.value?.copy(phase = ReadPhase.Finished, positionMs = mp.duration.toLong())
            }
        }
        player = mp
        mp.start()
        _state.value = ReadState(key, ReadPhase.Playing, 0L, mp.duration.toLong(), seekable = true)
        startTicker(token)
    }

    private fun startTicker(token: Int) {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive && token == generation) {
                delay(200)
                val mp = player ?: break
                val st = _state.value ?: break
                if (st.phase == ReadPhase.Playing) {
                    _state.value = st.copy(positionMs = mp.currentPosition.toLong(), durationMs = mp.duration.toLong())
                }
            }
        }
    }

    /** Play when paused or finished, pause when playing. A reply that cannot pause is left alone. */
    fun toggle() {
        val st = _state.value ?: return
        val mp = player ?: return
        if (!st.seekable) return
        when (st.phase) {
            ReadPhase.Playing -> {
                mp.pause()
                _state.value = st.copy(phase = ReadPhase.Paused, positionMs = mp.currentPosition.toLong())
            }
            ReadPhase.Paused -> {
                mp.start()
                _state.value = st.copy(phase = ReadPhase.Playing)
                startTicker(generation)
            }
            ReadPhase.Finished -> {
                mp.seekTo(0)
                mp.start()
                _state.value = st.copy(phase = ReadPhase.Playing, positionMs = 0L)
                startTicker(generation)
            }
            ReadPhase.Preparing -> Unit
        }
    }

    /** Moves the reading to [fraction] of its length (0 to 1). Only works on seekable audio. */
    fun seekTo(fraction: Float) {
        val st = _state.value ?: return
        val mp = player ?: return
        if (!st.seekable || st.durationMs <= 0L) return
        val target = (st.durationMs * fraction.coerceIn(0f, 1f)).toLong()
        mp.seekTo(target.toInt())
        _state.value = st.copy(
            positionMs = target,
            phase = if (st.phase == ReadPhase.Finished) ReadPhase.Paused else st.phase,
        )
    }

    /** Pauses the reading when the app leaves the screen (ON_STOP). A direct reading has no pause, so it stops. */
    fun pause() {
        val st = _state.value ?: return
        if (st.phase != ReadPhase.Playing) return
        if (st.seekable) toggle() else stop()
    }

    /** Stops the reading and removes its bubble. Also stops anything the engine is saying. */
    fun stop() {
        generation++
        ticker?.cancel()
        ticker = null
        player?.let { mp ->
            runCatching { mp.stop() }
            runCatching { mp.release() }
        }
        player = null
        runCatching { engine?.stop() }
        _state.value = null
    }

    /** Stops the reading only when it belongs to [key]: Regenerate, Undo and Retry use this. */
    fun stopFor(key: String) {
        if (_state.value?.key == key) stop()
    }

    /** Stops the reading when its reply is no longer among [keys] (the transcript changed, or the chat was left). */
    fun keepOnly(keys: Set<String>) {
        val st = _state.value ?: return
        if (st.key !in keys) stop()
    }

    // ---- preview -----------------------------------------------------------------------------

    /** Speaks [sentence] in one voice at one speed, for the Voice Options page. Stops any reading first. */
    fun preview(context: Context, sentence: String, voiceName: String, language: String, rate: Float) {
        stop()
        whenReady(context) { ok ->
            val tts = engine ?: return@whenReady
            if (!ok) return@whenReady
            val locale = Locale.forLanguageTag(language)
            tts.setLanguage(locale)
            runCatching { tts.voices }.getOrNull()?.firstOrNull { it.name == voiceName }?.let { tts.setVoice(it) }
            tts.setSpeechRate(rate)
            // 2026-12-03 (owner, item 9): the pitch chosen with the voice, so each voice sounds distinct.
            tts.setPitch(SpeechPrefs.pitch(context))
            tts.speak(sentence, TextToSpeech.QUEUE_FLUSH, null, "preview-${System.nanoTime()}")
        }
    }

    // ---- files -------------------------------------------------------------------------------

    private fun cacheFile(context: Context, spoken: String): File {
        val voice = SpeechPrefs.voice(context)
        val rate = SpeechPrefs.rate(context)
        val lang = SpeechPrefs.language(context)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$lang|$voice|$rate|${SpeechPrefs.pitch(context)}|$spoken".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val dir = File(appContext?.cacheDir ?: context.cacheDir, "read-aloud").apply { mkdirs() }
        return File(dir, "$digest.wav")
    }

    /** Keeps the cache small: only the file for the current reply stays. */
    private fun prune(dir: File, keep: File) {
        dir.listFiles()?.forEach { if (it != keep) runCatching { it.delete() } }
    }

    private fun fail(onUnavailable: () -> Unit) {
        stop()
        onUnavailable()
    }
}
