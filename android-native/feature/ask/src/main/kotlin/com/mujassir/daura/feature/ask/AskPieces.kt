package com.mujassir.daura.feature.ask

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.IconTile
import com.mujassir.daura.core.design.Tints
import com.mujassir.daura.core.design.nastaliq
import com.mujassir.daura.feature.ask.AskVoice.Phase
import java.util.Locale
import kotlinx.coroutines.delay

// The parts that Search is made of: its field, the mic to hold, and the rows.

/** Text in any of the languages: Urdu in Nastaliq, and Urdu and Arabic from the right. */
@Composable
internal fun Words(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Daura.colors.ink, lines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Ellipsis) {
    val turned = style.copy(textDirection = TextDirection.Content)
    Text(
        text, modifier, color, maxLines = lines, overflow = overflow,
        style = if (!AskText.isUrdu(text)) turned else turned.copy(
            fontFamily = nastaliq(LocalContext.current.assets), lineHeight = TextUnit.Unspecified, letterSpacing = TextUnit.Unspecified, localeList = LocaleList("ur"),
        ),
    )
}

@Composable
internal fun QuestionField(
    question: String, onChange: (String) -> Unit, voice: AskVoice.State, cancels: Boolean, field: FocusRequester, onTyping: (Boolean) -> Unit, onSubmit: () -> Unit, onClear: () -> Unit, prompt: String,
) {
    var isFocused by remember { mutableStateOf(false) }
    val isActive = isFocused || voice.isOn
    val line = if (cancels) Daura.colors.red else if (isActive) Daura.colors.green else Daura.colors.line
    Surface(Modifier.padding(16.dp, 8.dp).widthIn(max = 728.dp), CircleShape, Daura.colors.card, border = BorderStroke(if (isActive) 2.dp else 1.dp, line)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (voice.isOn) Icons.Rounded.Mic else Icons.Rounded.Search, null, tint = if (cancels) Daura.colors.red else if (isActive) Daura.colors.green else Daura.colors.muted)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                // It keeps the keyboard, and what was typed, while the words that are heard are shown in its place.
                TextField(
                    question, onChange,
                    Modifier.fillMaxWidth().focusRequester(field).onFocusChanged { isFocused = it.isFocused; onTyping(it.isFocused) }
                        .then(if (voice.isOn) Modifier.alpha(0f).semantics { hideFromAccessibility() } else Modifier),
                    placeholder = { Text(prompt, maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = if (question.isEmpty()) TextDirection.Ltr else TextDirection.Content),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { onSubmit() },
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                )
                if (voice.isOn) {
                    val none = voice.text.isEmpty()
                    // Cut off at the start: the newest words are at the end.
                    Words(if (none) (if (voice.isHearing) "Speak now" else "") else voice.text, MaterialTheme.typography.bodyLarge, Modifier.fillMaxWidth().padding(horizontal = 16.dp), if (none || cancels) Daura.colors.muted else Daura.colors.ink, 1, TextOverflow.StartEllipsis)
                }
            }
            if (question.isNotEmpty() && !voice.isOn) IconButton(onClear) { Icon(Icons.Rounded.Close, "Clear", tint = Daura.colors.muted) }
        }
    }
}

/** In the place of everything else, while the mic is held. */
@Composable
internal fun ListeningNow(voice: AskVoice.State, cancels: Boolean, isHolding: Boolean, usesAi: Boolean) =
    Column(Modifier.fillMaxWidth().padding(top = 48.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        val isDone = voice.phase == Phase.Heard
        Text(if (cancels) "Release to cancel" else if (isDone) "Finding your words…" else "Listening", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = if (cancels) Daura.colors.red else Daura.colors.ink)
        val next = if (cancels) "Nothing is sent" else if (isDone) null else if (!isHolding) "Double-tap the mic to send" else if (usesAi) "Release to send" else "Release to search"
        if (next != null) Text(next, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = Daura.colors.muted)
    }

/**
 * Over the keyboard, or at the bottom without it: the mic at the right, and [beside] it what else there is to do. The mic is the same
 * part of the screen all along, so a hold is never lost.
 */
@Composable
internal fun MicBar(
    voice: AskVoice.State, cancels: Boolean, isHolding: Boolean, hint: Boolean, onStop: () -> Unit, onCancels: (Boolean) -> Unit,
    onPress: () -> Unit, onLetGo: (held: Long, isKept: Boolean) -> Unit, onToggle: () -> Unit, beside: @Composable (Modifier) -> Unit,
) = Box(Modifier.fillMaxWidth().background(Daura.colors.canvas), contentAlignment = Alignment.Center) {
    val isListening = voice.phase == Phase.Listening
    val wash = if (!isListening) Color.Transparent else (if (cancels) Daura.colors.red else Daura.colors.green).copy(alpha = 0.12f)
    Row(Modifier.fillMaxWidth().background(wash).padding(16.dp, 8.dp), Arrangement.Center) {
        Row(Modifier.widthIn(max = 728.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.weight(1f).heightIn(min = 56.dp), contentAlignment = Alignment.CenterStart) {
                if (isListening) {
                    if (!cancels) HeldBar(voice, isHolding, onStop)
                } else if (voice.phase == Phase.Idle) beside(Modifier.fillMaxWidth())
            }
            Box(contentAlignment = Alignment.CenterEnd) {
                HoldMic(isListening, cancels, hint, onCancels, onPress, onLetGo, onToggle)
                // In the place that the mic has left.
                if (isListening && cancels) SmallerText {
                    Text("Slide back to keep", Modifier.wrapContentWidth(Alignment.End, unbounded = true), style = MaterialTheme.typography.bodyMedium, color = Daura.colors.red, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** There is no room for the largest sizes beside the mic. */
@Composable
private fun SmallerText(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f)), content)
}

/** Next to the mic while it is held: for how long, how loud it is, and the way out. */
@Composable
private fun HeldBar(voice: AskVoice.State, isHolding: Boolean, onStop: () -> Unit) {
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); seconds++ } }
    SmallerText {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Text("%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60), style = MaterialTheme.typography.bodyMedium, color = Daura.colors.green)
            Row(Modifier.weight(1f), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
                for (level in voice.levels) {
                    val height by animateDpAsState(6.dp + 26.dp * level, tween(120), label = "level")
                    Box(Modifier.width(3.dp).height(height).clip(CircleShape).background(Daura.colors.green))
                }
            }
            if (isHolding) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ChevronLeft, null, Modifier.size(18.dp), tint = Daura.colors.muted)
                Text("Slide to cancel", style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted, maxLines = 1)
            } else TextButton(onStop) { Text("Cancel") }
        }
    }
}

/** Held to speak and let go to send; slid to the left, letting go sends nothing. */
@Composable
private fun HoldMic(isListening: Boolean, cancels: Boolean, hint: Boolean, onCancels: (Boolean) -> Unit, onPress: () -> Unit, onLetGo: (Long, Boolean) -> Unit, onToggle: () -> Unit) {
    var slide by remember { mutableFloatStateOf(0f) }
    val listens by rememberUpdatedState(isListening)
    val press by rememberUpdatedState(onPress)
    val letGo by rememberUpdatedState(onLetGo)
    val away by rememberUpdatedState(onCancels)
    val isAway = cancels && isListening
    val color = if (isAway) Daura.colors.red else Daura.colors.green
    Box(contentAlignment = Alignment.BottomEnd) {
        Box(
            Modifier.size(56.dp).pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var isAsked = false
                    var isEnded = false
                    try {
                        press()
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                isEnded = true
                                // Android takes the touch away with one that is used up already, as for a call: then nothing is sent.
                                letGo((change?.uptimeMillis ?: 0) - down.uptimeMillis, change != null && !change.isConsumed && !isAsked)
                                break
                            }
                            change.consume()
                            val moved = (change.position.x - down.position.x).coerceAtMost(0f)
                            slide = moved
                            val now = listens && moved < -FAR.toPx()
                            if (now != isAsked) { isAsked = now; away(now) }
                        }
                    } finally {
                        slide = 0f
                        if (!isEnded) letGo(0, false)
                    }
                }
            }.clearAndSetSemantics {
                role = Role.Button
                contentDescription = if (isListening) "Stop and send" else "Speak your question"
                onClick(if (isListening) "send" else "start listening. Double-tap again to send") { onToggle(); true }
            },
            Alignment.Center,
        ) {
            // The keyboard is under it, so it grows a little only.
            val size by animateFloatAsState(if (isListening && !isAway) 1.15f else 1f, label = "mic")
            val moved = with(LocalDensity.current) { if (!isListening) 0.dp else if (isAway) -AWAY else slide.toDp() * 0.6f }
            if (isListening) {
                // Moves at once, also before the first sound. It stands still where the phone's animations are off.
                val ring by rememberInfiniteTransition(label = "ring").animateFloat(1f, 1.12f, infiniteRepeatable(tween(550), RepeatMode.Reverse), label = "ring")
                Box(Modifier.offset(x = moved).size(56.dp).scale(size * 1.12f * ring).background(color.copy(alpha = 0.25f), CircleShape))
            }
            Box(Modifier.offset(x = moved).size(56.dp).scale(size).background(color, CircleShape), Alignment.Center) {
                Icon(if (isAway) Icons.Rounded.Delete else Icons.Rounded.Mic, null, Modifier.size(26.dp), tint = Daura.colors.card)
            }
        }
        // Over the mic, without a place of its own.
        Box(Modifier.size(0.dp).align(Alignment.TopEnd)) {
            AnimatedVisibility(hint, Modifier.pinnedAbove(), enter = fadeIn(), exit = fadeOut()) {
                Surface(shape = CircleShape, color = Daura.colors.ink, contentColor = Daura.colors.canvas) {
                    Text("Hold the mic while you speak", Modifier.padding(14.dp, 9.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
/** How far to slide to cancel, and where the mic then waits. */
private val FAR = 80.dp
private val AWAY = 170.dp

/** Its end and bottom are at the place it stands on, 12 dp up. */
private fun Modifier.pinnedAbove() = layout { measurable, _ ->
    val shown = measurable.measure(Constraints())
    layout(0, 0) { shown.place(-shown.width, -shown.height - 12.dp.roundToPx()) }
}

/** The language to listen in. [chosen] null: Auto. */
@Composable
internal fun Languages(chosen: AskVoice.Language?, hasAuto: Boolean, modifier: Modifier, onChoose: (AskVoice.Language?) -> Unit) =
    Row(modifier.horizontalScroll(rememberScrollState()).selectableGroup().semantics { contentDescription = "Language you speak" }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        for (one in (if (hasAuto) listOf(null) else emptyList()) + AskVoice.Language.entries) {
            val isOn = one == chosen
            Surface(
                Modifier.clip(CircleShape).selectable(isOn, role = Role.RadioButton) { onChoose(one) }.then(if (one == null) Modifier else Modifier.semantics { contentDescription = one.title }),
                CircleShape, if (isOn) Daura.colors.green else Daura.colors.card, border = if (isOn) null else BorderStroke(1.dp, Daura.colors.line),
            ) {
                Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp), Alignment.Center) {
                    Words(one?.ownName ?: "Auto", MaterialTheme.typography.titleSmall, if (one == null) Modifier else Modifier.clearAndSetSemantics {}, if (isOn) Daura.colors.card else Daura.colors.ink, 1)
                }
            }
        }
    }

@Composable
internal fun AskAgain(text: String, modifier: Modifier, onClick: () -> Unit) = Surface(onClick, modifier.widthIn(max = 728.dp).fillMaxWidth(), shape = CircleShape, color = Daura.colors.card, border = BorderStroke(1.dp, Daura.colors.line)) {
    Box(Modifier.heightIn(min = 56.dp).padding(horizontal = 20.dp), Alignment.CenterStart) { Text(text, color = Daura.colors.muted, style = MaterialTheme.typography.bodyLarge) }
}

/** How a spoken question was heard. When another language was meant, its words are a tap away. */
@Composable
internal fun HeardAs(said: AskVoice.Spoken, onMeant: (AskVoice.Language) -> Unit) = Box {
    var isOpen by remember(said) { mutableStateOf(false) }
    Row(
        (if (said.others.isEmpty()) Modifier else Modifier.clip(CircleShape).clickable(onClickLabel = "show what was heard in other languages", role = Role.Button) { isOpen = true }.heightIn(min = 48.dp)).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Heard as ${said.language.title}", style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
        if (said.others.isNotEmpty()) Icon(Icons.Rounded.ExpandMore, null, Modifier.size(20.dp), tint = Daura.colors.muted)
    }
    DropdownMenu(isOpen, { isOpen = false }) {
        for ((one, words) in said.others) DropdownMenuItem({ Words("${one.title}: $words", MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr)) }, { isOpen = false; onMeant(one) })
    }
}

// Rows

@Composable
internal fun Heading(text: String, icon: ImageVector? = null) = Row(Modifier.padding(horizontal = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = Daura.colors.green)
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Daura.colors.muted)
}

/** Rows in one card. */
@Composable
internal fun AskRows(content: @Composable ColumnScope.() -> Unit) = Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, Daura.colors.card) { Column(content = content) }

@Composable
internal fun Line() = HorizontalDivider(Modifier.padding(start = 16.dp), color = Daura.colors.line.copy(alpha = 0.7f))

/** [onRemove] shows a button that takes the row away. */
@Composable
internal fun AskRow(title: String, icon: ImageVector, tint: Color, detail: String? = null, onRemove: (() -> Unit)? = null, onClick: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Row(Modifier.weight(1f).clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(start = 14.dp, end = if (onRemove == null) 14.dp else 0.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        IconTile(icon, tint)
        Column(Modifier.weight(1f)) {
            Words(title, MaterialTheme.typography.bodyLarge.copy(fontWeight = if (onRemove == null) FontWeight.SemiBold else FontWeight.Normal), Modifier.fillMaxWidth(), lines = if (onRemove == null) Int.MAX_VALUE else 2)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
        }
        if (onRemove == null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Daura.colors.muted)
    }
    if (onRemove != null) IconButton(onRemove) { Icon(Icons.Rounded.Close, "Remove $title", Modifier.size(18.dp), tint = Daura.colors.muted) }
}

/** What was searched for or opened last, each with a button to take it away. */
@Composable
internal fun Recent(all: List<AskRecent>, onClear: () -> Unit, onRemove: (AskRecent) -> Unit, onOpen: (AskRecent) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Heading("Recent") }
        TextButton(onClear) { Text("Clear All", Modifier.semantics { contentDescription = "Clear all recent searches" }) }
    }
    AskRows {
        all.forEachIndexed { at, item ->
            if (at > 0) Line()
            val (icon, tint) = when (item.kind) {
                AskRecent.Kind.Screen -> item.screen!!.icon to item.screen.tint
                AskRecent.Kind.Ayat -> Icons.AutoMirrored.Rounded.MenuBook to GREEN
                AskRecent.Kind.Hadith -> Icons.Rounded.FormatQuote to GOLD
                AskRecent.Kind.Other -> Icons.Rounded.Search to Tints.gray
            }
            AskRow(item.screen?.title ?: item.text, icon, tint, onRemove = { onRemove(item) }) { onOpen(item) }
        }
    }
}

// The first question

/** Asks, before the first question is sent, whether it may be. null: closed without an answer, so it is asked again next time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PermissionSheet(onDecide: (Boolean?) -> Unit) = ModalBottomSheet({ onDecide(null) }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Daura.colors.canvas) { PermissionWords(onDecide) }

@Composable
internal fun PermissionWords(onDecide: (Boolean?) -> Unit) {
    var showsAll by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp), Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(32.dp), tint = Daura.colors.green)
        Text("Search with AI?", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Your question goes through Daura’s service to Claude, an AI made by Anthropic. It finds the matching places in Daura.", style = MaterialTheme.typography.bodyLarge)
        Text("Not sent: your name, your account, your voice, or anything about your children.", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        TextButton({ showsAll = !showsAll }) {
            Text("What is sent and kept")
            Icon(if (showsAll) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (showsAll) "Shown" else "Hidden", Modifier.padding(start = 4.dp).size(20.dp))
        }
        if (showsAll) for (text in listOf(
            "Your question goes through Daura’s service on Cloudflare. Your last two questions and the places found for them go with it, so you can ask a follow-up. So do short pieces of the hadith Daura found on this phone, for Claude to choose from, and a random number for this phone, used only to limit how much is asked in a day.",
            "Daura’s service does not keep your questions. Anthropic normally deletes them within 30 days. Your recent searches are kept only on this phone. Please leave out personal details.",
        )) Text(text, style = MaterialTheme.typography.bodyMedium)
        Button({ onDecide(true) }, Modifier.fillMaxWidth()) { Text("Allow", Modifier.padding(vertical = 6.dp)) }
        TextButton({ onDecide(false) }, Modifier.fillMaxWidth()) { Text("Search Without AI", Modifier.padding(vertical = 6.dp)) }
        Text("Asked once. The AI switch changes it at any time.", Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted, textAlign = TextAlign.Center)
    }
}
