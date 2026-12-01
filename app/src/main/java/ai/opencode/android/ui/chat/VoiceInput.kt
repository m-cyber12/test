package ai.opencode.android.ui.chat

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import ai.opencode.android.R
import ai.opencode.android.ui.theme.ChatTheme
import ai.opencode.android.ui.theme.goldAccentBrush
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role

const val TAG_VOICE_PANEL = "voice_panel"
const val TAG_VOICE_CANCEL = "voice_cancel"
const val TAG_VOICE_DONE = "voice_done"
const val TAG_VOICE_RETRY = "voice_retry"

/** Where a voice input is in its life (2026-11-30, owner: an in-app recording state). */
enum class VoicePhase { Idle, Starting, Listening, Finishing, Error }

/** Why voice input stopped, so each case has its own message. */
enum class VoiceProblem { Permission, Unavailable, NoSpeech, Network, Busy, Audio, Generic }

/**
 * Speech to text inside the app (2026-11-30, owner: no redirect to a web page). It uses the
 * device's own [SpeechRecognizer] - Google's recognition service on most phones - and shows the
 * words as they are recognised. The app asks for the microphone only when the user taps the mic.
 * Recognised text goes into the draft, where the user can edit it before sending.
 */
class VoiceRecorder internal constructor(
    private val context: Context,
    private val deliver: (String) -> Unit,
) {
    var phase by mutableStateOf(VoicePhase.Idle)
        private set
    var partial by mutableStateOf("")
        private set
    var level by mutableFloatStateOf(0f)
        private set
    var problem by mutableStateOf<VoiceProblem?>(null)
        private set

    /** Asks the system for the microphone; set by the composable that owns the permission launcher. */
    internal var askPermission: (() -> Unit)? = null

    private var recognizer: SpeechRecognizer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val finishTimeout = Runnable {
        // The recogniser did not return a result after Done: keep what was heard, or report nothing heard.
        if (phase == VoicePhase.Finishing) {
            if (partial.isNotBlank()) finishWith(partial) else fail(VoiceProblem.NoSpeech)
        }
    }

    val active: Boolean get() = phase != VoicePhase.Idle

    /** The mic was tapped. */
    fun start() {
        if (phase == VoicePhase.Starting || phase == VoicePhase.Listening || phase == VoicePhase.Finishing) return
        problem = null
        partial = ""
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            phase = VoicePhase.Starting
            val ask = askPermission
            if (ask != null) ask() else fail(VoiceProblem.Permission)
            return
        }
        begin()
    }

    /** The permission dialog answered. */
    fun onPermissionResult(granted: Boolean) {
        if (granted) begin() else fail(VoiceProblem.Permission)
    }

    /** Done: stop listening and let the recogniser finish its last result. */
    fun finish() {
        if (phase != VoicePhase.Listening) return
        phase = VoicePhase.Finishing
        handler.removeCallbacks(finishTimeout)
        handler.postDelayed(finishTimeout, FINISH_TIMEOUT_MS)
        runCatching { recognizer?.stopListening() }
    }

    /** Cancel: drop what was heard and deliver nothing. */
    fun cancel() {
        release()
        phase = VoicePhase.Idle
        partial = ""
        problem = null
        level = 0f
    }

    /** Try again after an error. */
    fun retry() = start()

    /** Called when the owning composable leaves the screen. */
    fun dispose() = release()

    private fun begin() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            fail(VoiceProblem.Unavailable)
            return
        }
        phase = VoicePhase.Starting
        level = 0f
        val created = runCatching {
            SpeechRecognizer.createSpeechRecognizer(context).also { rec ->
                rec.setRecognitionListener(listener)
                rec.startListening(recognitionIntent())
            }
        }
        created.onSuccess { recognizer = it }.onFailure { fail(VoiceProblem.Unavailable) }
    }

    private fun recognitionIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        // 2026-11-30 (owner): the language chosen on Voice Options is the one recognition uses.
        putExtra(
            RecognizerIntent.EXTRA_LANGUAGE,
            ai.opencode.android.speech.SpeechPrefs.dictationLanguage(context).ifEmpty { Locale.getDefault().toLanguageTag() },
        )
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
    }

    private fun finishWith(text: String) {
        release()
        val spoken = text.trim()
        if (spoken.isEmpty()) {
            fail(VoiceProblem.NoSpeech)
            return
        }
        deliver(spoken)
        phase = VoicePhase.Idle
        partial = ""
        problem = null
        level = 0f
    }

    private fun fail(reason: VoiceProblem) {
        release()
        problem = reason
        phase = VoicePhase.Error
        level = 0f
    }

    private fun release() {
        handler.removeCallbacks(finishTimeout)
        recognizer?.let { rec -> runCatching { rec.cancel(); rec.destroy() } }
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (phase == VoicePhase.Starting) phase = VoicePhase.Listening
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {
            level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            if (phase == VoicePhase.Listening) phase = VoicePhase.Finishing
        }

        override fun onError(error: Int) {
            if (phase == VoicePhase.Finishing && partial.isNotBlank()) {
                finishWith(partial)
            } else {
                fail(problemFor(error))
            }
        }

        override fun onResults(results: Bundle?) {
            val text = firstOf(results).ifBlank { partial }
            finishWith(text)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = firstOf(partialResults)
            if (text.isNotBlank()) partial = text
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun firstOf(bundle: Bundle?): String =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

    private fun problemFor(code: Int): VoiceProblem = when (code) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> VoiceProblem.Permission
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceProblem.NoSpeech
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> VoiceProblem.Network
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> VoiceProblem.Busy
        SpeechRecognizer.ERROR_AUDIO -> VoiceProblem.Audio
        else -> VoiceProblem.Generic
    }

    private companion object {
        const val FINISH_TIMEOUT_MS = 4_000L
    }
}

/** Creates the recorder for this screen and wires the microphone permission launcher. */
@Composable
fun rememberVoiceRecorder(onText: (String) -> Unit): VoiceRecorder {
    val context = LocalContext.current.applicationContext
    val latestOnText by rememberUpdatedState(onText)
    val recorder = remember(context) { VoiceRecorder(context) { spoken -> latestOnText(spoken) } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        recorder.onPermissionResult(granted)
    }
    SideEffect {
        recorder.askPermission = { permission.launch(Manifest.permission.RECORD_AUDIO) }
    }
    DisposableEffect(recorder) {
        onDispose { recorder.dispose() }
    }
    return recorder
}

/**
 * The in-app recording state that replaces the input row while the mic is listening: a level
 * indicator, the words as they arrive, and Cancel / Done. Errors show their own message and a retry.
 *
 * Sized to sit inside the capsule (2026-11-30, owner: the check button was too large and reached
 * past the container). The row is a fixed 56 dp, the same height as the collapsed input, and both
 * round buttons are 28 dp, centred vertically with the same margin on each side.
 */
@Composable
fun VoicePanel(recorder: VoiceRecorder, modifier: Modifier = Modifier) {
    val chat = ChatTheme.chat
    val cancelLabel = stringResource(R.string.voice_cancel_label)
    val doneLabel = stringResource(R.string.voice_done_label)
    val retryLabel = stringResource(R.string.voice_retry)
    val gradient = goldAccentBrush()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(start = 8.dp, end = 12.dp)
            .semantics { testTag = TAG_VOICE_PANEL },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button) { recorder.cancel() }
                .semantics {
                    testTag = TAG_VOICE_CANCEL
                    contentDescription = cancelLabel
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = null,
                tint = chat.muted,
                modifier = Modifier.size(16.dp).clearAndSetSemantics { },
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (recorder.phase == VoicePhase.Listening) {
                    LevelDot(level = recorder.level)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = voiceStatus(recorder),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (recorder.phase == VoicePhase.Error) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
            if (recorder.partial.isNotBlank()) {
                Text(
                    text = recorder.partial,
                    style = MaterialTheme.typography.bodySmall,
                    color = chat.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        when (recorder.phase) {
            VoicePhase.Listening -> Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(brush = gradient, shape = CircleShape)
                    .clickable(role = Role.Button) { recorder.finish() }
                    .semantics {
                        testTag = TAG_VOICE_DONE
                        contentDescription = doneLabel
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp).clearAndSetSemantics { },
                )
            }
            VoicePhase.Error -> TextButton(
                onClick = { recorder.retry() },
                modifier = Modifier.semantics { testTag = TAG_VOICE_RETRY },
            ) {
                Text(retryLabel, style = MaterialTheme.typography.labelLarge)
            }
            VoicePhase.Starting, VoicePhase.Finishing -> CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
            )
            VoicePhase.Idle -> Unit
        }
    }
}

/** The microphone indicator: a dot that grows with the voice level. */
@Composable
private fun LevelDot(level: Float) {
    val size by animateDpAsState(
        targetValue = (8f + 8f * level).dp,
        animationSpec = tween(durationMillis = 120),
        label = "voiceLevel",
    )
    Box(modifier = Modifier.size(18.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(size)
                .background(color = ChatTheme.chat.attention, shape = CircleShape),
        )
    }
}

@Composable
private fun voiceStatus(recorder: VoiceRecorder): String = when (recorder.phase) {
    VoicePhase.Idle -> ""
    VoicePhase.Starting -> stringResource(R.string.voice_starting)
    VoicePhase.Listening -> stringResource(R.string.voice_listening)
    VoicePhase.Finishing -> stringResource(R.string.voice_finishing)
    VoicePhase.Error -> when (recorder.problem) {
        VoiceProblem.Permission -> stringResource(R.string.voice_problem_permission)
        VoiceProblem.Unavailable -> stringResource(R.string.voice_problem_unavailable)
        VoiceProblem.NoSpeech -> stringResource(R.string.voice_problem_no_speech)
        VoiceProblem.Network -> stringResource(R.string.voice_problem_network)
        VoiceProblem.Busy -> stringResource(R.string.voice_problem_busy)
        VoiceProblem.Audio -> stringResource(R.string.voice_problem_audio)
        VoiceProblem.Generic, null -> stringResource(R.string.voice_problem_generic)
    }
}
