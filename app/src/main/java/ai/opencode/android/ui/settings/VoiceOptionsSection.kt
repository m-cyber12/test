package ai.opencode.android.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.delay
import ai.opencode.android.R
import ai.opencode.android.speech.ReadAloud
import ai.opencode.android.speech.SpeechPrefs
import ai.opencode.android.speech.VoiceNames
import ai.opencode.android.speech.VoiceTyping
import ai.opencode.android.ui.common.SectionCard
import ai.opencode.android.ui.theme.ChatTheme

const val TAG_VOICE_SQUARE_PREFIX = "voice_square_"
const val TAG_VOICE_LANGUAGE_TOGGLE = "voice_language_toggle"
const val TAG_VOICE_SPEED = "voice_speed"
const val TAG_VOICE_NETWORK_NOTICE = "voice_network_notice"
const val TAG_VOICE_TYPING_TOGGLE = "voice_typing_toggle"

/**
 * Voice Options (2026-11-30, owner): a page in the main Settings. Read aloud's language and voice, shown as
 * glass squares with a reflection; tapping a square, or opening the page, speaks a short sentence in that voice.
 * Reading speed, and the voice-typing language that the recogniser is asked for.
 */
@Composable
fun VoiceOptionsSection() {
    val context = LocalContext.current
    val engineReady by ReadAloud.engineReady.collectAsState()
    val engineLanguages by ReadAloud.languages.collectAsState()
    LaunchedEffect(Unit) { ReadAloud.warm(context) }

    val phoneTag = Locale.getDefault().toLanguageTag()
    var savedLanguage by remember { mutableStateOf(SpeechPrefs.language(context)) }
    // The language to read in: the user's pick, else the phone's own when the engine has it, else the engine's first.
    val language = remember(engineLanguages, savedLanguage) {
        when {
            savedLanguage.isNotEmpty() -> savedLanguage
            else -> engineLanguages.firstOrNull { it.language == Locale.forLanguageTag(phoneTag).language }
                ?.toLanguageTag() ?: engineLanguages.firstOrNull()?.toLanguageTag().orEmpty()
        }
    }
    val voices = remember(engineReady, language) { if (engineReady) ReadAloud.voicesFor(language) else emptyList() }
    var savedVoice by remember { mutableStateOf(SpeechPrefs.voice(context)) }
    val activeIndex = voices.indexOfFirst { it.name == savedVoice }.let { if (it < 0) 0 else it }
    val activeName = VoiceNames.nameFor(activeIndex)
    var rate by remember { mutableFloatStateOf(SpeechPrefs.rate(context)) }
    var languageOpen by remember { mutableStateOf(false) }

    // Opening the page speaks a sentence in the chosen voice, once the engine is up.
    LaunchedEffect(engineReady, language, voices.size) {
        if (engineReady && voices.isNotEmpty()) {
            ReadAloud.preview(context, VoiceNames.sentenceFor(activeName), voices[activeIndex].name, language, rate)
        }
    }

    SectionCard(title = stringResource(R.string.voice_section_read), body = stringResource(R.string.voice_intro)) {
        Text(
            text = stringResource(R.string.voice_language),
            style = MaterialTheme.typography.labelLarge,
            color = ChatTheme.chat.muted,
        )
        Spacer(Modifier.height(6.dp))
        when {
            !engineReady -> Text(stringResource(R.string.voice_loading), style = MaterialTheme.typography.bodyMedium)
            engineLanguages.isEmpty() -> Text(
                stringResource(R.string.voice_language_none),
                style = MaterialTheme.typography.bodyMedium,
            )
            else -> {
                ToggleRow(
                    label = displayName(language),
                    open = languageOpen,
                    tag = TAG_VOICE_LANGUAGE_TOGGLE,
                    onClick = { languageOpen = !languageOpen },
                )
                AnimatedVisibility(visible = languageOpen) {
                    Column {
                        engineLanguages.forEach { locale ->
                            val tag = locale.toLanguageTag()
                            ChoiceRow(
                                label = locale.getDisplayName(Locale.getDefault()),
                                selected = tag == language,
                                onClick = {
                                    SpeechPrefs.setLanguage(context, tag)
                                    SpeechPrefs.setVoice(context, "")
                                    savedLanguage = tag
                                    savedVoice = ""
                                    languageOpen = false
                                },
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.voice_voices),
            style = MaterialTheme.typography.labelLarge,
            color = ChatTheme.chat.muted,
        )
        Spacer(Modifier.height(8.dp))
        if (voices.isEmpty()) {
            Text(
                text = stringResource(if (engineReady) R.string.voice_voices_none else R.string.voice_loading),
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            val indexed = voices.mapIndexed { i, voice -> i to voice }
            indexed.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (i, voice) ->
                        val name = VoiceNames.nameFor(i)
                        GlassVoiceSquare(
                            name = name,
                            selected = i == activeIndex,
                            onClick = {
                                SpeechPrefs.setVoice(context, voice.name)
                                savedVoice = voice.name
                                ReadAloud.preview(context, VoiceNames.sentenceFor(name), voice.name, language, rate)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // Keep the last row's squares the same size as the full rows.
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(10.dp))
            }
            Text(
                text = stringResource(R.string.voice_tap_hint),
                style = MaterialTheme.typography.bodySmall,
                color = ChatTheme.chat.muted,
            )
            if (voices.any { it.isNetworkConnectionRequired }) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.voice_network_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = ChatTheme.chat.muted,
                    modifier = Modifier.semantics { testTag = TAG_VOICE_NETWORK_NOTICE },
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.voice_speed),
            style = MaterialTheme.typography.labelLarge,
            color = ChatTheme.chat.muted,
        )
        Text(
            text = stringResource(R.string.voice_speed_value, rate),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { testTag = TAG_VOICE_SPEED },
        )
        Slider(
            value = rate,
            onValueChange = { rate = it },
            valueRange = SpeechPrefs.MIN_RATE..SpeechPrefs.MAX_RATE,
            steps = 5,
            onValueChangeFinished = {
                SpeechPrefs.setRate(context, rate)
                if (voices.isNotEmpty()) {
                    ReadAloud.preview(context, VoiceNames.sentenceFor(activeName), voices[activeIndex].name, language, rate)
                }
            },
        )
    }

    SectionCard(title = stringResource(R.string.voice_section_typing), body = stringResource(R.string.voice_typing_body)) {
        // The recogniser's own list. Until it answers, or when it cannot say, the phone's language is the choice.
        var typingLanguages by remember { mutableStateOf<List<String>?>(null) }
        LaunchedEffect(Unit) {
            VoiceTyping.supportedLanguages(context) { typingLanguages = it }
            delay(4_000)
            if (typingLanguages == null) typingLanguages = emptyList()
        }
        val listed = typingLanguages
        var typingSaved by remember { mutableStateOf(SpeechPrefs.dictationLanguage(context)) }
        val typing = typingSaved.ifEmpty { phoneTag }
        val options = (listed.orEmpty() + phoneTag).distinct()

        Text(
            text = stringResource(R.string.voice_typing_language),
            style = MaterialTheme.typography.labelLarge,
            color = ChatTheme.chat.muted,
        )
        Spacer(Modifier.height(6.dp))
        when {
            listed == null -> Text(stringResource(R.string.voice_typing_loading), style = MaterialTheme.typography.bodyMedium)
            else -> {
                var typingOpen by remember { mutableStateOf(false) }
                ToggleRow(
                    label = displayName(typing),
                    open = typingOpen,
                    tag = TAG_VOICE_TYPING_TOGGLE,
                    onClick = { typingOpen = !typingOpen },
                )
                AnimatedVisibility(visible = typingOpen) {
                    Column {
                        options.forEach { tag ->
                            ChoiceRow(
                                label = displayName(tag),
                                selected = tag == typing,
                                onClick = {
                                    SpeechPrefs.setDictationLanguage(context, tag)
                                    typingSaved = tag
                                    typingOpen = false
                                },
                            )
                        }
                    }
                }
                if (listed.isEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.voice_typing_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = ChatTheme.chat.muted,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.voice_typing_selected, displayName(typing)),
                    style = MaterialTheme.typography.bodySmall,
                    color = ChatTheme.chat.muted,
                )
            }
        }
    }
}

private fun displayName(tag: String): String {
    if (tag.isEmpty()) return ""
    return Locale.forLanguageTag(tag).getDisplayName(Locale.getDefault()).ifEmpty { tag }
}

@Composable
private fun ToggleRow(label: String, open: Boolean, tag: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics { testTag = tag },
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(if (open) "\u2303" else "\u2304", style = MaterialTheme.typography.bodyLarge, color = ChatTheme.chat.muted)
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp).clearAndSetSemantics { },
            )
        }
    }
}

/**
 * One voice as a rounded glass square (2026-11-30, owner): a faint frosted fill, a light reflection across
 * the top, and a single sheen that sweeps once when it is chosen. The animation is finite, so the UI tests
 * can still reach idle.
 */
@Composable
private fun GlassVoiceSquare(
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.04f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow),
        label = "voiceSquareScale",
    )
    val sheen = remember { Animatable(1f) }
    LaunchedEffect(selected) {
        if (selected) {
            sheen.snapTo(0f)
            sheen.animateTo(1f, tween(durationMillis = 900, easing = LinearEasing))
        }
    }
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(22.dp)
    val edge by animateColorAsState(
        targetValue = if (selected) accent else Color.White.copy(alpha = 0.22f),
        animationSpec = tween(durationMillis = 220),
        label = "voiceSquareBorder",
    )
    val label = stringResource(if (selected) R.string.voice_square_selected else R.string.voice_square_idle, name)
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .scale(scale)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .background(
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = if (selected) 0.26f else 0.14f),
                        Color.White.copy(alpha = 0.03f),
                    ),
                ),
            )
            .border(BorderStroke(1.dp, edge), shape)
            .drawWithContent {
                drawContent()
                val w = size.width
                val h = size.height
                // The reflection: light on the upper half, like a pane of glass.
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = 0.20f), Color.Transparent),
                        startY = 0f,
                        endY = h * 0.5f,
                    ),
                    size = Size(w, h * 0.5f),
                )
                // The sheen, moving once across the square.
                val x = w * (sheen.value * 2f - 0.5f)
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.30f), Color.Transparent),
                        start = Offset(x - w * 0.25f, 0f),
                        end = Offset(x + w * 0.25f, h * 0.7f),
                    ),
                )
            }
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                testTag = TAG_VOICE_SQUARE_PREFIX + name
                contentDescription = label
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(8.dp),
        )
    }
}
