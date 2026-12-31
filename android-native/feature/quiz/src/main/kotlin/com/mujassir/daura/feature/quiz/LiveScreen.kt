package com.mujassir.daura.feature.quiz

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.design.ConfirmDialog
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.LoadingState
import com.mujassir.daura.core.design.MessageState
import com.mujassir.daura.core.design.Nastaliq
import com.mujassir.daura.core.design.ProgressRing
import com.mujassir.daura.core.design.WholeWindow
import com.mujassir.daura.core.design.rememberHaptics

/** The whole round, from the waiting room to the last answer. [onNext]: to register for the next one. */
@Composable
internal fun LiveScreen(round: String, onBack: () -> Unit, onNext: () -> Unit, model: LiveModel = hiltViewModel(), onFinished: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val wish by model.wish.collectAsStateWithLifecycle()
    val kept by model.quiz.state.collectAsStateWithLifecycle()
    // Also after Android stopped the app: the key of the round brings it back.
    LaunchedEffect(round) { model.live.enter(round) }
    LaunchedEffect(state.stage) { if (state.stage == LiveState.Stage.Finished && state.round == round) onFinished() }
    WholeWindow()
    val view = LocalView.current
    DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    val about = kept.next?.round?.takeIf { it.id == round }
    val languages = allowed(state.languages.ifEmpty { about?.languages.orEmpty() })
    LivePage(state, about, kept.next?.name ?: QuizCard.TITLE, languages, wish, model.quiz.clock, onBack, onNext, { model.live.leave(); model.live.enter(round) }, model.quiz::speak) { index, option -> model.live.choose(index, option) }
}

@Composable
internal fun LivePage(
    state: LiveState, round: QuizRound?, title: String, languages: List<SalahLanguage>, wish: LanguageWish, clock: QuizClock, onBack: () -> Unit, onNext: () -> Unit, onRetry: () -> Unit, onSpeak: (SalahLanguage) -> Unit, onChoose: (Int, String) -> Unit,
) {
    var asks by rememberSaveable { mutableStateOf(false) }
    val isPlaying = state.stage == LiveState.Stage.Question
    BackHandler(isPlaying) { asks = true }
    when (state.stage) {
        LiveState.Stage.Idle, LiveState.Stage.Entering -> Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            LoadingState("Joining the quiz…", Modifier.weight(1f))
            OutlinedButton(onBack) { Text("Leave") }
        }
        LiveState.Stage.Waiting -> WaitingRoom(state, round, title, languages, wish.of(languages), clock, onSpeak, onBack)
        LiveState.Stage.Question -> state.question?.let { QuestionPage(state, it, wish.of(languages), clock::now, { asks = true }, onChoose) }
        LiveState.Stage.Finished -> LoadingState(WORKING_OUT)
        LiveState.Stage.Cancelled -> Stopped("This quiz is cancelled", "The organiser cancelled it.", "About the quiz", onNext, onBack)
        LiveState.Stage.Refused -> when (state.problem?.code) {
            "closed" -> Stopped("Joining has closed", "The last question is on, or the quiz is over.", "About the quiz", onNext, onBack)
            "full" -> Stopped("The quiz is full", "No more players can join this time.", "About the quiz", onNext, onBack)
            "not_open" -> Stopped("Joining is not open yet", state.problem.text, "Try Again", onRetry, onBack)
            // Another name can be given there.
            else -> Stopped("You could not join", state.problem?.text.orEmpty(), "Go back", onBack, null)
        }
    }
    if (asks) ConfirmDialog("Leave the quiz?", "Questions you miss score 0. You can come back until the quiz ends.", "Leave", onBack, { asks = false }, dismiss = "Stay")
}

@Composable
private fun Stopped(title: String, text: String, action: String, onAction: () -> Unit, onBack: (() -> Unit)?) = Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    MessageState(title, text, Modifier.weight(1f), Icons.Rounded.EmojiEvents, action, onAction)
    if (onBack != null) OutlinedButton(onBack) { Text("Close") }
}

// The waiting room

@Composable
private fun WaitingRoom(state: LiveState, round: QuizRound?, title: String, languages: List<SalahLanguage>, language: SalahLanguage, clock: QuizClock, onSpeak: (SalahLanguage) -> Unit, onLeave: () -> Unit) {
    val now = rememberQuizNow(clock)
    WhiteStatusBar()
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF1A4731)).safeDrawingPadding().semantics { paneTitle = "Waiting room" }, Alignment.TopCenter) {
            val height = maxHeight
            val isLow = maxHeight < 480.dp && maxWidth > maxHeight
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.widthIn(max = if (isLow) 900.dp else 560.dp).fillMaxWidth().heightIn(min = height).padding(16.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
                    val left = state.opensAt - now.value
                    val starts = if (state.isLate) "Opens" else "Starts"
                    val clockFace: @Composable () -> Unit = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            Text(if (state.isLate) "Your first question opens in" else "$title starts in", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                            val whole = round?.let { (if (state.isLate) it.step else it.startsAt - it.joinOpensAt).coerceAtLeast(1) } ?: 60_000L
                            ProgressRing((left.toFloat() / whole).coerceIn(0f, 1f), Gold, Modifier.sizeIn(minWidth = if (isLow) 150.dp else 220.dp, minHeight = if (isLow) 150.dp else 220.dp), 10.dp) {
                                Text(
                                    QuizTimes.countdown(left), Modifier.padding(24.dp).semantics { contentDescription = "$starts in ${count(((left.coerceAtLeast(0) + 999) / 1000).toInt(), "second")}" },
                                    style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold,
                                )
                            }
                            // 30 and 10 seconds before, and no more than that.
                            Spoken(when ((left + 999) / 1000) { in 26..30 -> "$starts in 30 seconds"; in 6..10 -> "$starts in 10 seconds"; else -> null })
                        }
                    }
                    val rest: @Composable () -> Unit = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (state.name.isBlank()) "You’re in" else "You’re in, ${state.name}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                            Text(joined(state.joined), style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.88f))
                            if (state.registered && !state.enrolled) Text("You are not in the prize round this time." + if (state.isLate) "" else " You play every question.", style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.88f), textAlign = TextAlign.Center)
                            if (state.enrolled) Text("You’re in the prize round", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = Gold, textAlign = TextAlign.Center)
                            if (!state.isConnected) Lost(Color.White)
                            if (round != null) Column(Modifier.padding(top = 18.dp).fillMaxWidth().background(Color.White.copy(alpha = 0.1f), MaterialTheme.shapes.large).padding(18.dp), Arrangement.spacedBy(12.dp)) {
                                val total = if (state.total > 0) state.total else round.questions
                                val mine = total - state.first
                                if (state.isLate) Rule(Icons.Rounded.PlayArrow, if (mine == 1) "You joined late, so you play the last question" else "You joined late, so you play the $mine questions that are left: ${state.first + 1} to $total")
                                Rule(Icons.Rounded.Schedule, if (mine == 1) "${round.answerSeconds} seconds for the question" else "${round.answerSeconds} seconds for each of the ${count(mine, "question")}")
                                Rule(Icons.Rounded.Check, "You can change your answer until time is up")
                                Rule(Icons.Rounded.EmojiEvents, "${count(round.points, "point")} for each right answer. Speed only separates equal scores.")
                                Rule(Icons.Rounded.Star, "The right answers and your points come at the end")
                            }
                            Box(Modifier.padding(top = 8.dp).fillMaxWidth().background(Color.White.copy(alpha = 0.1f), MaterialTheme.shapes.large).padding(18.dp)) {
                                LanguageChoice(languages, language, Color.White, Color.White.copy(alpha = 0.88f), Gold, onSpeak)
                            }
                        }
                    }
                    if (isLow) Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f), Alignment.Center) { clockFace() }; Box(Modifier.weight(1f)) { rest() } }
                    else { Box(Modifier.padding(top = 24.dp, bottom = 24.dp)) { clockFace() }; rest() }
                    OutlinedButton(
                        onLeave, Modifier.padding(top = 20.dp).fillMaxWidth().heightIn(min = 52.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)),
                        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    ) { Text("Leave", style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
    }
}

/** The clock and signs at the top of the phone, on a page that is dark in the light look too. */
@Composable
internal fun WhiteStatusBar() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val before = bars.isAppearanceLightStatusBars
        bars.isAppearanceLightStatusBars = false
        onDispose { bars.isAppearanceLightStatusBars = before }
    }
}

@Composable
private fun Rule(icon: ImageVector, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    Icon(icon, null, Modifier.size(22.dp), tint = Gold)
    Text(text, style = MaterialTheme.typography.bodyLarge)
}

/** Said by TalkBack when it changes, and never drawn. */
@Composable
private fun Spoken(text: String?) = Box(Modifier.size(1.dp).semantics { if (text != null) { contentDescription = text; liveRegion = LiveRegionMode.Polite } })

@Composable
private fun Lost(color: Color) = InDirection(SalahLanguage.English) {
    Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Icon(Icons.Rounded.CloudOff, null, Modifier.size(18.dp), tint = color)
        Text("Connection lost. Coming back…", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = color)
    }
}

// A question

private fun urdu(number: Int) = number.toString().map { '۰' + (it - '0') }.joinToString("")

private const val WORKING_OUT = "Working out the results…"

/** The same page from the moment a question opens until the next one, whatever was tapped and whether or not it was right. [time]: the server's, and in the demo the phone's own. */
@Composable
internal fun QuestionPage(state: LiveState, question: LiveQuestion, language: SalahLanguage, time: () -> Long, onLeave: () -> Unit, onChoose: (Int, String) -> Unit, isDemo: Boolean = false) = InDirection(language) {
    val now = rememberQuizNow(time)
    val isUrdu = language == SalahLanguage.Urdu
    // The server says so a little later than the time is up.
    val isOver by remember(question) { derivedStateOf { question.isClosed || now.value >= question.closesAt } }
    // A miss is not to be overlooked: the edge of the screen lights up once, in gold.
    val still = rememberStill()
    val flash = remember { Animatable(0f) }
    val gold = Daura.colors.gold
    LaunchedEffect(question.index, isOver && question.isMissed) {
        if (isOver && question.isMissed && !still) { flash.snapTo(1f); delay(150); flash.animateTo(0f, tween(800)) }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Daura.colors.canvas).drawWithContent { drawContent(); if (flash.value > 0f) drawRect(gold.copy(alpha = flash.value), style = Stroke(12.dp.toPx())) }.safeDrawingPadding().semantics { paneTitle = "Question ${question.index + 1} of ${question.total}" }, Alignment.TopCenter) {
        // A phone on its side: the question beside its answers, so that both are seen at once.
        val isLow = maxHeight < 480.dp && maxWidth > maxHeight
        val height = maxHeight
        Column(Modifier.widthIn(max = if (isLow) 1000.dp else QuizWidth).fillMaxSize()) {
            if (isLow) Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
                Number(question, isUrdu, isDemo)
                Box(Modifier.weight(1f)) { Timer(question, now, time) }
                TextButton(onLeave) { Text("Leave") }
            } else Column(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp), Arrangement.spacedBy(6.dp)) {
                val head = @Composable { FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) { Number(question, isUrdu, isDemo); TextButton(onLeave) { Text("Leave") } } }
                // In Urdu the seconds are in the centre of the top line, between the counter and Leave, where there is room for them.
                if (isUrdu && (LocalDensity.current.fontScale <= 1.3f || this@BoxWithConstraints.maxWidth >= 480.dp)) Timer(question, now, time, head) else { head(); Timer(question, now, time) }
                // Its room is always kept: answers that move under the finger would be tapped by mistake.
                if (state.isConnected) Box(Modifier.alpha(0f).clearAndSetSemantics {}) { Lost(Daura.colors.ink) } else Lost(Daura.colors.ink)
            }
            val asked: @Composable (Modifier) -> Unit = { modifier -> QuizWords(question.text, language, MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), modifier.fillMaxWidth().semantics { heading() }, Daura.colors.ink) }
            val answers: @Composable ColumnScope.() -> Unit = {
                question.options.forEachIndexed { index, option -> Option(question, option, if (isUrdu) urdu(index + 1) else "${'A' + index}", language, question.choice != option.id && !question.isLate && !isOver, isLow, isOver) { onChoose(question.index, option.id) } }
            }
            if (isLow) Row(Modifier.weight(1f).padding(horizontal = 16.dp), Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f).verticalScroll(remember(question.index) { androidx.compose.foundation.ScrollState(0) }).padding(vertical = 12.dp), Arrangement.spacedBy(12.dp)) { if (!state.isConnected) Lost(Daura.colors.ink); asked(Modifier); if (isOver) PauseCard(question, now, time) else Below(question) }
                Column(Modifier.weight(1f).verticalScroll(remember(question.index) { androidx.compose.foundation.ScrollState(0) }).padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), content = answers)
            } else {
                val scroll = remember(question.index) { androidx.compose.foundation.ScrollState(0) }
                Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
                    asked(Modifier.padding(top = if (height < 600.dp) 0.dp else 4.dp, bottom = if (height < 600.dp) 6.dp else 14.dp))
                    answers()
                    if (!isOver) Below(question)
                }
                // In the pause: what happened and what comes, in a card that comes up from below. The answers stay where they are.
                AnimatedVisibility(isOver, enter = slideInVertically { it / 2 } + fadeIn(), exit = ExitTransition.None) { PauseCard(question, now, time, Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) }
            }
        }
    }
}

@Composable
private fun Number(question: LiveQuestion, isUrdu: Boolean, isDemo: Boolean) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
    val text = "Question ${question.index + 1} of ${question.total}"
    // In Urdu the word in Nastaliq, and on its left the numbers, which everyone reads the same way: from the left, also on a page that goes from the right.
    if (isUrdu) Row(Modifier.clearAndSetSemantics { contentDescription = text }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Nastaliq("سوال", style = MaterialTheme.typography.titleMedium, color = Daura.colors.ink, maxLines = 1)
        Text("\u2066${question.index + 1}/${question.total}\u2069", style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.SemiBold, color = Daura.colors.ink, maxLines = 1)
    }
    else Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)
    // Nobody should take the demo for the round.
    if (isDemo) Text("Demo", Modifier.background(Daura.colors.gold.copy(alpha = 0.18f), CircleShape).padding(horizontal = 10.dp, vertical = 3.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Daura.colors.goldDeep, maxLines = 1)
}

/** The bar and the seconds that are left, by the server's time. It runs on after an answer, and its colours never change. */
@Composable
private fun Timer(question: LiveQuestion, now: State<Long>, time: () -> Long, head: (@Composable () -> Unit)? = null) {
    val length = (question.closesAt - question.opensAt).coerceAtLeast(1)
    fun share(at: Long) = if (question.isClosed) 0f else ((question.closesAt - at).toFloat() / length).coerceIn(0f, 1f)
    val still = rememberStill()
    val share = remember(question.index) { mutableFloatStateOf(share(time())) }
    LaunchedEffect(question.index, question.closesAt, question.isClosed, still) {
        share.floatValue = share(time())
        // With the animations off it goes down by whole seconds, below.
        while (!still && share.floatValue > 0f) withFrameMillis { share.floatValue = share(time()) }
    }
    val seconds = if (question.isClosed) 0 else ((question.closesAt - now.value).coerceAtLeast(0) + 999).div(1000).toInt().coerceAtMost(((length + 999) / 1000).toInt())
    // In ordinary digits in every language, as everyone reads them.
    val left = @Composable { modifier: Modifier ->
        Text("$seconds", modifier.widthIn(min = 32.dp).clearAndSetSemantics { contentDescription = "${count(seconds, "second")} left" }, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold, color = Daura.colors.ink, textAlign = TextAlign.Center)
    }
    if (head != null) Box(Modifier.fillMaxWidth(), Alignment.Center) { head(); left(Modifier) }
    Row(Modifier.padding(top = if (head != null) 6.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        val full = Daura.colors.gold
        val rest = Daura.colors.line
        val fromRight = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
        Box(Modifier.weight(1f).height(10.dp).drawBehind {
            val round = CornerRadius(size.height / 2)
            drawRoundRect(rest, cornerRadius = round)
            val wide = size.width * if (still) share(now.value) else share.floatValue
            if (wide > 0) drawRoundRect(full, Offset(if (fromRight) size.width - wide else 0f, 0f), Size(wide, size.height), round)
        })
        if (head == null) left(Modifier)
    }
    // Twice for a question, and only while there is something to do. The seconds themselves are read when touched.
    Spoken(if (question.choice != null) null else when (seconds) { in 8..10 -> "10 seconds left"; in 3..5 -> "5 seconds left"; else -> null })
}

/** One answer to choose from. The chosen one is marked in no colour that speaks of right or wrong, and without a sign. */
@Composable
private fun Option(question: LiveQuestion, option: QuizOption, letter: String, language: SalahLanguage, isOpen: Boolean, isLow: Boolean, isOver: Boolean, onChoose: () -> Unit) {
    val haptics = rememberHaptics()
    val isMine = question.choice == option.id
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().alpha(if (isMine || isOpen) 1f else if (isOver) 0.45f else 0.6f).clip(shape).background(Daura.colors.card).background(if (isMine) Daura.colors.ink.copy(alpha = 0.08f) else Color.Transparent)
            .border(if (isMine) 2.dp else 1.5.dp, if (isMine) Daura.colors.ink else Daura.colors.line, shape)
            .clickable(isOpen, role = Role.Button) { haptics.tick(); onChoose() }
            .semantics(mergeDescendants = true) { selected = isMine; if (isMine) stateDescription = MINE }.heightIn(min = if (isLow) 52.dp else 64.dp).padding(horizontal = 16.dp, vertical = if (isLow) 4.dp else 10.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.background(Daura.colors.gold.copy(alpha = 0.16f), MaterialTheme.shapes.small).sizeIn(minWidth = 34.dp, minHeight = 34.dp), Alignment.Center) {
            if (language == SalahLanguage.Urdu) Nastaliq(letter, color = Daura.colors.goldDeep, style = MaterialTheme.typography.titleSmall, align = TextAlign.Center)
            else Text(letter, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Daura.colors.goldDeep)
        }
        Column(Modifier.weight(1f)) {
            QuizWords(option.text, language, MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), Modifier.fillMaxWidth(), Daura.colors.ink)
            if (isMine) Text(if (isOver && !question.isLate) "Submitted" else MINE, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium, color = Daura.colors.ink)
        }
        // Locked, which says nothing of right or wrong.
        if (isMine && isOver && !question.isLate) Icon(Icons.Rounded.Lock, null, Modifier.size(18.dp), tint = Daura.colors.muted)
    }
}
private const val MINE = "Your answer"

/** Under the answers while the question is open: what became of the tap. English, like every word that is not a question's own. */
@Composable
private fun Below(question: LiveQuestion) = InDirection(SalahLanguage.English) {
    val tap = when {
        question.isLate -> "Too late"
        question.isSent -> "Answer sent. You can still change it."
        question.choice != null -> "Sending…"
        else -> "You can change your answer until time is up."
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        Text(
            tap, Modifier.semantics { if (question.choice != null) liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge, fontWeight = if (question.choice != null) FontWeight.SemiBold else FontWeight.Normal,
            color = if (question.choice != null) Daura.colors.ink else Daura.colors.muted, textAlign = TextAlign.Center,
        )
    }
}

/**
 * The pause between two questions: that the answer is in, or that the question was missed, and that the next one is coming.
 * Neither green nor red, and neither tick nor cross: nothing here may look like right or wrong. A miss is gold, and the phone buzzes.
 */
@Composable
private fun PauseCard(question: LiveQuestion, now: State<Long>, time: () -> Long, modifier: Modifier = Modifier) = InDirection(SalahLanguage.English) {
    val isMiss = question.isMissed
    val isLast = question.index + 1 >= question.total
    val title = if (isMiss) "You missed this one" else "Answer submitted"
    val text = if (!isMiss) "Locked in. The right answers come at the end." else if (isLast) "No worries. Your results are on their way." else "No worries, the quiz is still on. Get ready for the next one."
    val next = if (isLast) "Working out the results" else "Loading the next question"
    val still = rememberStill()
    val haptics = rememberHaptics()
    val shake = remember { Animatable(0f) }
    LaunchedEffect(question.index, isMiss) {
        if (!isMiss) return@LaunchedEffect
        haptics.reject()
        if (!still) for (to in listOf(-14f, 12f, -8f, 5f, 0f)) shake.animateTo(to, tween(90))
    }
    // The bar fills while the pause lasts. Before the server has said how long, by what it always is.
    val until = question.pauseUntil.takeIf { it > question.closesAt } ?: (question.closesAt + PAUSE)
    fun done(at: Long) = ((at - question.closesAt).toFloat() / (until - question.closesAt)).coerceIn(0f, 1f)
    val bar = remember(question.index) { Animatable(done(time())) }
    LaunchedEffect(question.index, until, still) {
        bar.snapTo(done(time()))
        if (!still) bar.animateTo(1f, tween((until - time()).coerceIn(0, 10_000).toInt(), easing = LinearEasing))
    }
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(Daura.colors.card).background(if (isMiss) Daura.colors.gold.copy(alpha = 0.16f) else Color.Transparent)
            .border(1.5.dp, if (isMiss) Daura.colors.gold.copy(alpha = 0.7f) else Daura.colors.line, shape).padding(16.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(if (isMiss) Daura.colors.goldDeep else Daura.colors.ink, CircleShape), Alignment.Center) {
                Icon(if (isMiss) Icons.Rounded.HourglassBottom else Icons.Rounded.Lock, null, Modifier.size(20.dp).rotate(shake.value), tint = Daura.colors.canvas)
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Daura.colors.ink)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(next, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)
            if (!still) Dots(Daura.colors.ink)
        }
        val full = Daura.colors.gold
        val rest = Daura.colors.line
        Box(Modifier.fillMaxWidth().height(8.dp).drawBehind {
            val round = CornerRadius(size.height / 2)
            drawRoundRect(rest, cornerRadius = round)
            val wide = size.width * if (still) done(now.value) else bar.value
            if (wide > 0) drawRoundRect(full, size = Size(wide, size.height), cornerRadius = round)
        })
    }
}
/** The server's pause after a question, with the moment it takes to close one. */
private const val PAUSE = 2_500L

/** Three dots that take turns, for as long as something is on its way. */
@Composable
private fun Dots(color: Color) {
    val turn by rememberInfiniteTransition(label = "dots").animateFloat(0f, 1f, infiniteRepeatable(tween(1_000, easing = LinearEasing)), label = "turn")
    Row(Modifier.clearAndSetSemantics {}, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        repeat(3) { place ->
            val up = kotlin.math.sin(((turn - place * 0.15f + 1f) % 1f).coerceAtMost(0.5f) * 2 * Math.PI).toFloat().coerceAtLeast(0f)
            Box(Modifier.size(6.dp).graphicsLayer { translationY = -3.dp.toPx() * up; alpha = 0.35f + 0.65f * up }.background(color, CircleShape))
        }
    }
}
