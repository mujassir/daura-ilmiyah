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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.content.prayer.SalahBook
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
    val language by model.language.collectAsStateWithLifecycle()
    val book by model.book.collectAsStateWithLifecycle()
    val kept by model.quiz.state.collectAsStateWithLifecycle()
    // Also after Android stopped the app: the key of the round brings it back.
    LaunchedEffect(round) { model.live.enter(round) }
    LaunchedEffect(state.stage) { if (state.stage == LiveState.Stage.Finished && state.round == round) onFinished() }
    WholeWindow()
    val view = LocalView.current
    DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    val about = kept.next?.round?.takeIf { it.id == round }
    LivePage(state, about, kept.next?.name ?: QuizCard.TITLE, language, book, model.quiz.clock, onBack, onNext, { model.live.leave(); model.live.enter(round) }) { index, option -> model.live.choose(index, option) }
}

@Composable
internal fun LivePage(
    state: LiveState, round: QuizRound?, title: String, language: SalahLanguage, book: SalahBook?, clock: QuizClock, onBack: () -> Unit, onNext: () -> Unit, onRetry: () -> Unit, onChoose: (Int, String) -> Unit,
) {
    var asks by rememberSaveable { mutableStateOf(false) }
    val isPlaying = state.stage == LiveState.Stage.Question || state.stage == LiveState.Stage.Reveal
    BackHandler(isPlaying) { asks = true }
    when (state.stage) {
        LiveState.Stage.Idle, LiveState.Stage.Entering -> Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            LoadingState("Joining the quiz…", Modifier.weight(1f))
            OutlinedButton(onBack) { Text("Leave") }
        }
        LiveState.Stage.Waiting -> WaitingRoom(state, round, title, clock, onBack)
        LiveState.Stage.Question, LiveState.Stage.Reveal -> state.question?.let { QuestionPage(state, it, round, language, book, clock, onChoose) }
        LiveState.Stage.Finished -> LoadingState("The results are coming…")
        LiveState.Stage.Cancelled -> Stopped("This quiz is cancelled", "The organiser cancelled it. You can register for the next one.", "See the next quiz", onNext, onBack)
        LiveState.Stage.Refused -> when (state.problem?.code) {
            "closed" -> Stopped("The quiz has started", "Nobody can join after the start. You can register for the next one.", "See the next quiz", onNext, onBack)
            "full" -> Stopped("The quiz is full", "No more players can join this time. You can register for the next one.", "See the next quiz", onNext, onBack)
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
private fun WaitingRoom(state: LiveState, round: QuizRound?, title: String, clock: QuizClock, onLeave: () -> Unit) {
    val now = rememberQuizNow(clock)
    WhiteStatusBar()
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF1A4731)).safeDrawingPadding().semantics { paneTitle = "Waiting room" }, Alignment.TopCenter) {
            val height = maxHeight
            val isLow = maxHeight < 480.dp && maxWidth > maxHeight
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.widthIn(max = if (isLow) 900.dp else 560.dp).fillMaxWidth().heightIn(min = height).padding(16.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
                    val left = state.startsAt - now.value
                    val clockFace: @Composable () -> Unit = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            Text("$title starts in", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                            val whole = round?.let { (it.startsAt - it.joinOpensAt).coerceAtLeast(1) } ?: 60_000L
                            ProgressRing((left.toFloat() / whole).coerceIn(0f, 1f), Gold, Modifier.sizeIn(minWidth = if (isLow) 150.dp else 220.dp, minHeight = if (isLow) 150.dp else 220.dp), 10.dp) {
                                Text(
                                    QuizTimes.countdown(left), Modifier.padding(24.dp).semantics { contentDescription = "Starts in ${count(((left.coerceAtLeast(0) + 999) / 1000).toInt(), "second")}" },
                                    style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold,
                                )
                            }
                            // 30 and 10 seconds before, and no more than that.
                            Spoken(when ((left + 999) / 1000) { in 26..30 -> "Starts in 30 seconds"; in 6..10 -> "Starts in 10 seconds"; else -> null })
                        }
                    }
                    val rest: @Composable () -> Unit = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (state.name.isBlank()) "You’re in" else "You’re in, ${state.name}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                            Text(joined(state.joined), style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.88f))
                            if (!state.isConnected) Lost(Color.White)
                            if (round != null) Column(Modifier.padding(top = 18.dp).fillMaxWidth().background(Color.White.copy(alpha = 0.1f), MaterialTheme.shapes.large).padding(18.dp), Arrangement.spacedBy(12.dp)) {
                                Rule(Icons.Rounded.Schedule, "${round.answerSeconds} seconds for each of the ${count(round.questions, "question")}")
                                Rule(Icons.Rounded.Check, "Your first tap is final")
                                Rule(Icons.Rounded.EmojiEvents, "${count(round.points, "point")} for each right answer. Speed only separates equal scores.")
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
private fun WhiteStatusBar() {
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

@Composable
private fun QuestionPage(state: LiveState, question: LiveQuestion, round: QuizRound?, language: SalahLanguage, book: SalahBook?, clock: QuizClock, onChoose: (Int, String) -> Unit) = InDirection(language) {
    val now = rememberQuizNow(clock)
    val isUrdu = language == SalahLanguage.Urdu
    BoxWithConstraints(Modifier.fillMaxSize().background(Daura.colors.canvas).safeDrawingPadding().semantics { paneTitle = "Question ${question.index + 1} of ${question.total}" }, Alignment.TopCenter) {
        // A phone on its side: the question beside its answers, so that both are seen at once.
        val isLow = maxHeight < 480.dp && maxWidth > maxHeight
        val height = maxHeight
        Column(Modifier.widthIn(max = if (isLow) 1000.dp else QuizWidth).fillMaxSize()) {
            if (isLow) Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
                Number(question, isUrdu)
                Box(Modifier.weight(1f)) { Timer(question, now, clock, isUrdu) }
                Points(state, isUrdu)
            } else Column(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp), Arrangement.spacedBy(10.dp)) {
                FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Number(question, isUrdu); Points(state, isUrdu) }
                Timer(question, now, clock, isUrdu)
                // Its room is always kept: answers that move under the finger would be tapped by mistake.
                if (state.isConnected) Box(Modifier.alpha(0f).clearAndSetSemantics {}) { Lost(Daura.colors.red) } else Lost(Daura.colors.red)
            }
            val asked: @Composable (Modifier) -> Unit = { modifier -> QuizWords(question.text, language, MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), modifier.fillMaxWidth().semantics { heading() }, Daura.colors.ink) }
            val answers: @Composable ColumnScope.() -> Unit = {
                val isOpen by remember(question) { derivedStateOf { question.answer == null && question.choice == null && now.value < question.closesAt } }
                question.options.forEachIndexed { index, option -> Option(question, option, if (isUrdu) urdu(index + 1) else "${'A' + index}", language, isOpen, isLow) { onChoose(question.index, option.id) } }
            }
            if (isLow) Row(Modifier.weight(1f).padding(horizontal = 16.dp), Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f).verticalScroll(remember(question.index) { androidx.compose.foundation.ScrollState(0) }).padding(vertical = 12.dp), Arrangement.spacedBy(12.dp)) { if (!state.isConnected) Lost(Daura.colors.red); asked(Modifier); Below(question, language, state, round, book, now) }
                Column(Modifier.weight(1f).verticalScroll(remember(question.index) { androidx.compose.foundation.ScrollState(0) }).padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), content = answers)
            } else {
                val scroll = remember(question.index) { androidx.compose.foundation.ScrollState(0) }
                Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
                    asked(Modifier.padding(top = if (height < 600.dp) 0.dp else 4.dp, bottom = if (height < 600.dp) 6.dp else 14.dp))
                    answers()
                    Below(question, language, state, round, book, now)
                }
            }
        }
    }
}

@Composable
private fun Number(question: LiveQuestion, isUrdu: Boolean) =
    HeadText("Question ${question.index + 1} of ${question.total}", "سوال ${urdu(question.index + 1)} از ${urdu(question.total)}", isUrdu, Daura.colors.ink)

@Composable
private fun Points(state: LiveState, isUrdu: Boolean) = HeadText(count(state.points, "point"), "${urdu(state.points)} پوائنٹس", isUrdu, Daura.colors.goldDeep)

@Composable
private fun HeadText(text: String, inUrdu: String, isUrdu: Boolean, color: Color) =
    // TalkBack may have no Urdu voice for the digits.
    if (isUrdu) Nastaliq(inUrdu, Modifier.clearAndSetSemantics { contentDescription = text }, MaterialTheme.typography.titleMedium, color)
    else Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = color)

/** The bar and the seconds that are left, by the server's time. */
@Composable
private fun Timer(question: LiveQuestion, now: State<Long>, clock: QuizClock, isUrdu: Boolean) {
    val isOver = question.answer != null
    val length = (question.closesAt - question.opensAt).coerceAtLeast(1)
    fun share(at: Long) = if (isOver) 0f else ((question.closesAt - at).toFloat() / length).coerceIn(0f, 1f)
    val still = rememberStill()
    val share = remember(question.index) { mutableFloatStateOf(share(clock.now())) }
    LaunchedEffect(question.index, isOver, still) {
        share.floatValue = share(clock.now())
        // With the animations off it goes down by whole seconds, below.
        while (!still && share.floatValue > 0f) withFrameMillis { share.floatValue = share(clock.now()) }
    }
    val seconds = if (isOver) 0 else ((question.closesAt - now.value).coerceAtLeast(0) + 999).div(1000).toInt().coerceAtMost((length / 1000).toInt())
    val isShort = seconds in 1..5
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        val full = if (isShort) Daura.colors.red else Daura.colors.gold
        val rest = Daura.colors.line
        val fromRight = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
        Box(Modifier.weight(1f).height(10.dp).drawBehind {
            val round = CornerRadius(size.height / 2)
            drawRoundRect(rest, cornerRadius = round)
            val wide = size.width * if (still) share(now.value) else share.floatValue
            if (wide > 0) drawRoundRect(full, Offset(if (fromRight) size.width - wide else 0f, 0f), Size(wide, size.height), round)
        })
        val said = Modifier.widthIn(min = 32.dp).clearAndSetSemantics { contentDescription = "${count(seconds, "second")} left" }
        if (isUrdu) Nastaliq(urdu(seconds), said, MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), if (isShort) Daura.colors.red else Daura.colors.ink, TextAlign.Center)
        else Text("$seconds", said, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold, color = if (isShort) Daura.colors.red else Daura.colors.ink, textAlign = TextAlign.Center)
    }
    // Twice for a question, and only while there is something to do. The seconds themselves are read when touched.
    Spoken(if (question.choice != null) null else when (seconds) { in 8..10 -> "10 seconds left"; in 3..5 -> "5 seconds left"; else -> null })
}

/** One answer to choose from. What it is once the question is closed shows in a colour, an icon and a word. */
@Composable
private fun Option(question: LiveQuestion, option: QuizOption, letter: String, language: SalahLanguage, isOpen: Boolean, isLow: Boolean, onChoose: () -> Unit) {
    val haptics = rememberHaptics()
    val isMine = question.choice == option.id
    val answer = question.answer
    val isRight = answer?.correct == option.id
    val isWrong = answer != null && isMine && !isRight
    val shape = RoundedCornerShape(20.dp)
    val back = when { isRight -> Color(0xFF1F6438); else -> Daura.colors.card }
    val ink = if (isRight) Color.White else Daura.colors.ink
    val border: Pair<Dp, Color> = when { isWrong -> 2.dp to Daura.colors.red; isRight -> 2.dp to back; isMine -> 2.dp to Daura.colors.green; else -> 1.5.dp to Daura.colors.line }
    val word = when { isRight && isMine -> "Your answer, right"; isRight -> "Right answer"; isWrong -> "Your answer, wrong"; isMine -> "Your answer"; else -> null }
    Row(
        Modifier.fillMaxWidth().alpha(if (isMine || isRight || isOpen || question.choice == null && answer == null) 1f else 0.6f).clip(shape).background(back).border(border.first, border.second, shape)
            .clickable(isOpen, role = Role.Button) { haptics.tick(); onChoose() }
            .semantics(mergeDescendants = true) { selected = isMine; if (word != null) stateDescription = word }.heightIn(min = if (isLow) 52.dp else 64.dp).padding(horizontal = 16.dp, vertical = if (isLow) 4.dp else 10.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.background(if (isRight) Color.White.copy(alpha = 0.2f) else Daura.colors.gold.copy(alpha = 0.16f), MaterialTheme.shapes.small).sizeIn(minWidth = 34.dp, minHeight = 34.dp), Alignment.Center) {
            val tint = if (isRight) Color.White else Daura.colors.goldDeep
            if (language == SalahLanguage.Urdu) Nastaliq(letter, color = tint, style = MaterialTheme.typography.titleSmall, align = TextAlign.Center) else Text(letter, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = tint)
        }
        Column(Modifier.weight(1f)) {
            QuizWords(option.text, language, MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), Modifier.fillMaxWidth(), ink)
            if (word != null && answer != null) Text(word, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium, color = if (isWrong) Daura.colors.red else ink)
        }
        when {
            isRight -> Icon(Icons.Rounded.Check, null, tint = Color.White)
            isWrong -> Icon(Icons.Rounded.Close, null, tint = Daura.colors.red)
            isMine && question.isSent -> Icon(Icons.Rounded.CheckCircle, null, tint = Daura.colors.green)
        }
    }
}

/** Under the answers: what became of the tap, and then how it was. English, like every word that is not a question's own. */
@Composable
private fun ColumnScope.Below(question: LiveQuestion, language: SalahLanguage, state: LiveState, round: QuizRound?, book: SalahBook?, now: State<Long>) = InDirection(SalahLanguage.English) {
    val answer = question.answer
    if (answer == null) {
        val isClosed by remember(question) { derivedStateOf { now.value >= question.closesAt } }
        val text = when {
            question.isLate -> "That was too late, so it is not counted."
            question.isSent -> "Your answer is sent. You cannot change it."
            question.choice != null && !state.isConnected -> "Your answer is sent as soon as the connection is back."
            question.choice != null -> "Sending your answer…"
            isClosed -> "Time is up."
            else -> "Tap once. You cannot change it after."
        }
        Text(
            text, Modifier.fillMaxWidth().padding(vertical = 12.dp).semantics { if (question.choice != null) liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium,
            color = if (question.isLate) Daura.colors.red else Daura.colors.muted, textAlign = TextAlign.Center,
        )
    } else {
        val tint = if (answer.isRight) Daura.colors.green else Daura.colors.goldDeep
        Column(Modifier.fillMaxWidth().background(tint.copy(alpha = 0.12f), MaterialTheme.shapes.large).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive }.padding(16.dp), Arrangement.spacedBy(6.dp)) {
            Row {
                Text(
                    when { answer.isRight -> "Right"; question.isLate -> "Too late"; question.choice == null -> "No answer"; else -> "Not right" }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = tint,
                )
                Text(if (answer.isRight && round != null) "+${count(round.points, "point")}" else if (answer.isRight) "" else "0 points", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = tint)
            }
            // Seen on the option itself; said here, as it may be far from it.
            if (!answer.isRight) question.options.firstOrNull { it.id == answer.correct }?.let { right -> Box(Modifier.semantics { contentDescription = "The right answer is: ${right.text[language]}" }) }
            book?.placeName(answer.chapter, answer.lesson)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.ink) }
        }
        val left = ((answer.until - now.value).coerceAtLeast(0) + 999) / 1000
        val isLast = question.index + 1 >= question.total
        Text(
            if (isLast) "The results are next." else if (left == 0L) "Next question" else "Next question in ${count(left.toInt(), "second")}", Modifier.fillMaxWidth().padding(vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted, textAlign = TextAlign.Center,
        )
    }
}
