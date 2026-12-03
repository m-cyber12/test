package ai.opencode.android.ui.settings

import android.speech.tts.Voice
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlinx.coroutines.launch
import ai.opencode.android.R
import ai.opencode.android.speech.ReadAloud
import ai.opencode.android.speech.SpeechPrefs
import ai.opencode.android.speech.VoiceCast
import ai.opencode.android.speech.VoiceNames
import ai.opencode.android.speech.VoiceTyping
import ai.opencode.android.ui.common.SectionCard
import ai.opencode.android.ui.theme.ChatTheme

const val TAG_VOICE_SQUARE_PREFIX = "voice_square_"
const val TAG_VOICE_CAROUSEL = "voice_carousel"
const val TAG_VOICE_LANGUAGE_TOGGLE = "voice_language_toggle"
const val TAG_VOICE_SPEED = "voice_speed"
const val TAG_VOICE_NETWORK_NOTICE = "voice_network_notice"
const val TAG_VOICE_TYPING_TOGGLE = "voice_typing_toggle"

private val CARD_WIDTH = 156.dp
private val CARD_HEIGHT = 200.dp
private val CARD_GAP = 22.dp
/** How far the row's ends drop below its middle: the cards sit on a shallow arc (2026-12-01, owner). */
private val ARC_DEPTH = 12.dp
private val CARD_RADIUS = 26.dp

/** The light of a card's rim and reflections: a full turn of the spectrum, red again at the end. */
private val RGB_LIGHT = listOf(
    Color(0xFFFF4D6D), Color(0xFFFFC53D), Color(0xFF3DDC97),
    Color(0xFF3DB8FF), Color(0xFF9B5DE5), Color(0xFFFF4D6D),
)

/** Each voice's glass orb has its own colour, so neighbours in the row are easy to tell apart. */
private val ORB_COLORS = listOf(
    Color(0xFFFF6B8A), Color(0xFF5BE0B0), Color(0xFF6BA8FF),
    Color(0xFFFFC75A), Color(0xFFB27BFF), Color(0xFF5FE3F0),
)

/**
 * Voice Options (2026-11-30, owner; 2026-12-01, owner: the voices are a horizontal row of 3D cards at the top
 * of the page, three male and three female where the engine names them). Choosing a voice saves it and speaks
 * a short sentence in it. Reading speed, the language, and the voice-typing language sit below.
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
                ?.toLanguageTag() ?: engineLanguages.firstOrNull()?.toLanguageTag() ?: ""
        }
    }
    val voices = remember(engineReady, language) { if (engineReady) ReadAloud.voicesFor(language) else emptyList() }
    val cast = remember(voices) { VoiceCast.pick(voices) { it.name } }
    var savedVoice by remember { mutableStateOf(SpeechPrefs.voice(context)) }
    val activeIndex = cast.indexOfFirst { it.voice.name == savedVoice }.let { if (it < 0) 0 else it }
    val activeName = VoiceNames.nameFor(activeIndex)
    var rate by remember { mutableFloatStateOf(SpeechPrefs.rate(context)) }
    var languageOpen by remember { mutableStateOf(false) }

    // Opening the page speaks a sentence in the chosen voice, once the engine is up.
    LaunchedEffect(engineReady, language, cast.size) {
        if (engineReady && cast.isNotEmpty()) {
            ReadAloud.preview(context, VoiceNames.sentenceFor(activeName), cast[activeIndex].voice.name, language, rate)
        }
    }

    // A chosen voice is saved, and a sentence is spoken in it at the current speed.
    val choose: (Int) -> Unit = { index ->
        val voice = cast[index].voice
        SpeechPrefs.setVoice(context, voice.name)
        SpeechPrefs.setPitch(context, VoiceCast.pitchFor(index))
        savedVoice = voice.name
        ReadAloud.preview(context, VoiceNames.sentenceFor(VoiceNames.nameFor(index)), voice.name, language, rate)
    }

    Text(
        text = stringResource(R.string.voice_voices),
        style = MaterialTheme.typography.labelLarge,
        color = ChatTheme.chat.muted,
    )
    Spacer(Modifier.height(8.dp))
    when {
        !engineReady -> Text(stringResource(R.string.voice_loading), style = MaterialTheme.typography.bodyMedium)
        cast.isEmpty() -> Text(stringResource(R.string.voice_voices_none), style = MaterialTheme.typography.bodyMedium)
        else -> {
            VoiceCarousel(cast = cast, activeIndex = activeIndex, onChoose = choose)
            Spacer(Modifier.height(10.dp))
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
    }

    Spacer(Modifier.height(14.dp))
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
                if (cast.isNotEmpty()) {
                    ReadAloud.preview(context, VoiceNames.sentenceFor(activeName), cast[activeIndex].voice.name, language, rate)
                }
            },
        )
    }

    Spacer(Modifier.height(14.dp))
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
 * The voices in one row of cards, on a shallow arc (2026-12-01, owner: lighter, spaced, sideways scroll that
 * works). A swipe either way moves to the adjacent card and snaps it to the centre (no free scrolling); a tap
 * on a card chooses that card.
 */
@Composable
private fun VoiceCarousel(
    cast: List<VoiceCast.Pick<Voice>>,
    activeIndex: Int,
    onChoose: (Int) -> Unit,
) {
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val currentActive by rememberUpdatedState(activeIndex)
    val currentChoose by rememberUpdatedState(onChoose)

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // The side padding lets the first and last card reach the middle.
        val side = ((maxWidth - CARD_WIDTH) / 2).coerceAtLeast(0.dp)
        val sidePx = with(density) { side.roundToPx() }
        val currentSidePx by rememberUpdatedState(sidePx)

        // Opening the page (and a new voice list) centres the chosen voice. That is a jump, not a choice.
        LaunchedEffect(cast.size) {
            if (cast.isNotEmpty()) listState.scrollToItem(activeIndex.coerceIn(0, cast.lastIndex), -currentSidePx)
        }

        // 2026-12-01 (owner): no free scrolling. The row moves only to the card a swipe points at, one card per
        // swipe, and the card snaps to the centre. Whatever changes the chosen voice (a swipe, a tap) moves the row.
        LaunchedEffect(activeIndex, cast.size) {
            if (cast.isNotEmpty()) {
                listState.animateScrollToItem(activeIndex.coerceIn(0, cast.lastIndex), -currentSidePx)
            }
        }

        // The swipe threshold: a short drag counts, so the card follows a deliberate flick or drag.
        val swipePx = with(density) { 40.dp.toPx() }
        var dragTotal by remember { mutableFloatStateOf(0f) }

        LazyRow(
            state = listState,
            // Scrolling is by swipe only (see the snap below), never by a free fling.
            userScrollEnabled = false,
            contentPadding = PaddingValues(horizontal = side),
            horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
            // Room for the arc: the drop at the ends is drawn inside the row, not clipped.
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = ARC_DEPTH)
                .pointerInput(cast.size) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragTotal = 0f },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            dragTotal += amount
                        },
                        onDragEnd = {
                            val step = when {
                                dragTotal <= -swipePx -> 1
                                dragTotal >= swipePx -> -1
                                else -> 0
                            }
                            val target = (currentActive + step).coerceIn(0, (cast.size - 1).coerceAtLeast(0))
                            if (step != 0 && target != currentActive) {
                                currentChoose(target)
                            } else {
                                scope.launch { listState.animateScrollToItem(currentActive.coerceAtLeast(0), -currentSidePx) }
                            }
                        },
                        onDragCancel = {
                            scope.launch { listState.animateScrollToItem(currentActive.coerceAtLeast(0), -currentSidePx) }
                        },
                    )
                }
                .semantics { testTag = TAG_VOICE_CAROUSEL },
        ) {
            itemsIndexed(cast) { index, pick ->
                VoiceCard(
                    name = VoiceNames.nameFor(index),
                    gender = pick.gender,
                    index = index,
                    selected = index == activeIndex,
                    listState = listState,
                    onClick = {
                        currentChoose(index)
                        scope.launch { listState.animateScrollToItem(index, -currentSidePx) }
                    },
                )
            }
        }
    }
}

/**
 * One voice: a lighter glass card with a coloured orb, a thin RGB rim, a soft reflection, and a single sheen when
 * it is chosen. Cards turn a little and sit lower towards the ends, so the row reads as a shallow arc. The
 * animations are finite, so the UI tests can still reach idle.
 */
@Composable
private fun VoiceCard(
    name: String,
    gender: VoiceCast.Gender?,
    index: Int,
    selected: Boolean,
    listState: LazyListState,
    onClick: () -> Unit,
) {
    val lift by animateFloatAsState(
        targetValue = if (selected) 1.03f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
        label = "voiceCardScale",
    )
    val sheen = remember { Animatable(1f) }
    LaunchedEffect(selected) {
        if (selected) {
            sheen.snapTo(0f)
            sheen.animateTo(1f, tween(durationMillis = 900, easing = LinearEasing))
        }
    }
    val accent = MaterialTheme.colorScheme.primary
    val surfaceTop = MaterialTheme.colorScheme.surfaceVariant
    val surfaceBottom = MaterialTheme.colorScheme.surface
    val orb = ORB_COLORS[index % ORB_COLORS.size]
    val shape = RoundedCornerShape(CARD_RADIUS)
    val label = stringResource(if (selected) R.string.voice_square_selected else R.string.voice_square_idle, name)
    val edgeAlpha by animateFloatAsState(
        targetValue = if (selected) 0.7f else 0.3f,
        animationSpec = tween(durationMillis = 220),
        label = "voiceCardRim",
    )

    Box(
        modifier = Modifier
            .width(CARD_WIDTH)
            .height(CARD_HEIGHT)
            .graphicsLayer {
                // Position along the row: 0 in the middle, 1 at the ends. Used for the turn and the arc.
                val info = listState.layoutInfo
                val item = info.visibleItemsInfo.firstOrNull { it.index == index }
                val span = (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
                val turn = if (item == null) {
                    0f
                } else {
                    val centre = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                    ((item.offset + item.size / 2f - centre) / span).coerceIn(-1f, 1f)
                }
                rotationY = -turn * 12f
                cameraDistance = 14f * density
                translationY = ARC_DEPTH.toPx() * turn * turn
                scaleX = lift
                scaleY = lift
            }
            .shadow(if (selected) 10.dp else 4.dp, shape, clip = false, spotColor = accent, ambientColor = Color.Black)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(surfaceTop, surfaceBottom)))
            .drawWithContent {
                val w = size.width
                val h = size.height
                // A faint RGB reflection: a diagonal band of coloured light, and a gloss across the top.
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Red.copy(alpha = 0.07f),
                            Color.Green.copy(alpha = 0.06f),
                            Color.Blue.copy(alpha = 0.08f),
                            Color.Transparent,
                        ),
                        start = Offset(0f, 0f),
                        end = Offset(w, h * 0.75f),
                    ),
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = 0.12f), Color.Transparent),
                        startY = 0f,
                        endY = h * 0.42f,
                    ),
                    size = Size(w, h * 0.42f),
                )
                // The sheen: one soft pass across the card when it is chosen.
                val x = w * (sheen.value * 2f - 0.5f)
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.16f), Color.Transparent),
                        start = Offset(x - w * 0.25f, 0f),
                        end = Offset(x + w * 0.25f, h * 0.7f),
                    ),
                )
                drawContent()
                // The RGB rim, drawn inside the edge so the stroke is not clipped.
                val rim = 1.5.dp.toPx()
                drawRoundRect(
                    brush = Brush.sweepGradient(RGB_LIGHT),
                    topLeft = Offset(rim / 2f, rim / 2f),
                    size = Size(w - rim, h - rim),
                    cornerRadius = CornerRadius(CARD_RADIUS.toPx(), CARD_RADIUS.toPx()),
                    style = Stroke(width = rim),
                    alpha = edgeAlpha,
                )
            }
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                testTag = TAG_VOICE_SQUARE_PREFIX + name
                contentDescription = label
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // The orb: a glass sphere lit from the upper left, with a thin RGB ring.
            Box(
                modifier = Modifier
                    .size(74.dp)
                    .clearAndSetSemantics { }
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color.White.copy(alpha = 0.9f), orb, Color.Black.copy(alpha = 0.5f)),
                                center = Offset(size.width * 0.32f, size.height * 0.28f),
                                radius = size.width * 0.85f,
                            ),
                        )
                        drawCircle(
                            brush = Brush.sweepGradient(RGB_LIGHT),
                            style = Stroke(width = 1.5.dp.toPx()),
                            alpha = 0.5f,
                        )
                    },
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clearAndSetSemantics { },
            )
            if (gender != null) {
                Text(
                    text = stringResource(
                        if (gender == VoiceCast.Gender.Male) R.string.voice_gender_male else R.string.voice_gender_female,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = ChatTheme.chat.muted,
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
        }
    }
}
