package com.mujassir.daura.feature.quiz

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Drafts
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.design.HeroCard
import com.mujassir.daura.core.design.Routes

/** The last thing on the Learn tab. It changes with the server's time, and is not there without a quiz or for a child. */
@Composable
internal fun LearnCard(modifier: Modifier, onOpen: (Any) -> Unit, model: QuizModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val seen by model.seen.collectAsStateWithLifecycle()
    val hidden by model.isHidden.collectAsStateWithLifecycle()
    val live by model.live.state.collectAsStateWithLifecycle()
    val now = rememberQuizNow(model.quiz.clock)
    val declined by model.declined.collectAsStateWithLifecycle()
    val card by remember(state, seen, declined) { derivedStateOf { QuizCard.of(state.next, state.joined, seen, now.value, declined) } }
    val context = LocalContext.current
    // Asked once, after the tap that registers: registered players are reminded.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.reminders.mayShow() }
    val inviting = Inviting(model.busy == "confirm", model.problem?.message, onConfirm = { round ->
        model.run("confirm", {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && model.quiz.asksToNotify()) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        }) {
            val next = model.quiz.now.next
            next?.target(round)?.let { model.quiz.agree(it.languages) }
            model.quiz.registerAgain(round, next?.me?.name.orEmpty())
        }
    }, onDecline = { model.problem = null; model.quiz.decline(it) })
    if (hidden != false) return
    card?.let { QuizCardView(it, now.value, rememberTimes(model.quiz.clock), modifier, live.question?.index?.takeIf { live.isOn }, state.next?.alsoRegistered, inviting, state.named, onOpen) }
}

@Composable
internal fun QuizCardView(card: QuizCard, now: Long, times: QuizTimes, modifier: Modifier = Modifier, question: Int? = null, /** Another quiz the player is registered for. */ also: MyRound? = null, inviting: Inviting = Inviting(), /** Quizzes enrolled for with a name only, and that name. */ named: Map<String, String> = emptyMap(), onOpen: (Any) -> Unit) {
    val nextOne = { at: Long -> "Next one: ${times.comingDay(at, inSentence = true)}" }
    val note = also?.let { alsoRegistered(it, times) }
    val last = card.last?.let { round -> "See the last results" to { onOpen(QuizResult(round)) } }
    when (card) {
        is QuizCard.Register -> Invitation(card, times, modifier, last, note, named[card.round.id]) { onOpen(Routes.Quiz) }
        is QuizCard.Invited -> Invited(card, times, modifier, last, inviting) { onOpen(RegisterForQuiz(card.round.id)) }
        is QuizCard.Registered -> Small(if (card.chosen) "You’re in the prize round" else "You’re enrolled", if (card.chosen) "Starts ${times.until(card.round.startsAt)}" else if (card.approving) "Your prize place is confirmed in about a minute" else "Waiting for approval", "Details", modifier, link = last) { onOpen(Routes.Quiz) }
        is QuizCard.Join -> Small(
            "Starts in ${QuizTimes.countdown(card.round.startsAt - now)}", if (card.registered) joined(card.round.joined) else "Just play, without the prize", "Join", modifier, isNow = true, note = note,
            // Registered, there is nothing to ask.
        ) { onOpen(if (card.registered) PlayQuiz(card.round.id) else Routes.Quiz) }
        is QuizCard.Return -> Running(question?.plus(1) ?: card.round.questionAt(now), card.round.questions, "Return", modifier, note) { onOpen(PlayQuiz(card.round.id)) }
        // Enrolled, there is nothing to ask. Others give a name first.
        is QuizCard.Late -> Running(card.round.questionAt(now), card.round.questions, "Join late", modifier, note) { onOpen(if (card.registered) PlayQuiz(card.round.id) else Routes.Quiz) }
        is QuizCard.Between -> Small(
            if (card.why == QuizCard.Between.Why.Running) "Quiz is on" else "This quiz is cancelled",
            card.next?.let { nextOne(it.startsAt) } ?: if (card.why == QuizCard.Between.Why.Running) "Joining has closed" else ANNOUNCED,
            if (card.next == null) null else if (card.registered) "Details" else ENROLL, modifier, link = last, note = note,
        ) { onOpen(Routes.Quiz) }
        is QuizCard.Unplanned -> Small(card.title, ANNOUNCED, null, modifier, link = last) {}
        is QuizCard.Results -> Small("See who won", card.next?.let(nextOne), "Results", modifier, link = if (card.next == null) null else "Enroll for the next one" to { onOpen(Routes.Quiz) }) { onOpen(QuizResult(card.round)) }
    }
}

/** Every quiz has its own date, and nobody knows the next one before it is planned. */
/** The button of the card, and the title of the form. */
internal const val ENROLL = "Enroll for Quiz"
internal const val ANNOUNCED = "The next date will be announced here"

internal fun alsoRegistered(round: MyRound, times: QuizTimes) = "You are also enrolled for ${times.comingDay(round.startsAt, inSentence = true)}."

@Composable
private fun AlsoLine(note: String?, align: TextAlign? = null) { if (note != null) Text(note, Modifier.fillMaxWidth().padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.88f), textAlign = align) }

internal fun joined(number: Int) = if (number == 1) "1 player has joined" else "$number players have joined"

@Composable
private fun Invitation(card: QuizCard.Register, times: QuizTimes, modifier: Modifier, link: Pair<String, () -> Unit>?, note: String?, named: String?, onOpen: () -> Unit) = HeroCard(modifier) {
    val round = card.round
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).background(Gold, CircleShape), Alignment.Center) { Icon(Icons.Rounded.EmojiEvents, null, Modifier.size(28.dp), tint = OnGold) }
        Column(Modifier.weight(1f)) {
            Text(card.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(times.coming(round.startsAt), style = MaterialTheme.typography.bodyMedium)
        }
    }
    Text("${count(round.questions, "question")} on Learn Salah. Everyone plays at the same time.", Modifier.padding(vertical = 14.dp), style = MaterialTheme.typography.bodyLarge)
    MainButton(if (card.canRegister && named == null) ENROLL else "Details", colors = ButtonDefaults.buttonColors(Color.White, OnGold), onClick = onOpen)
    Text(
        if (named != null) "Enrolled as $named, to just play. Join ${times.comingShort(round.joinOpensAt)}."
        else "Not enrolling? Join ${times.comingShort(round.joinOpensAt)} and just play.", Modifier.fillMaxWidth().padding(top = 14.dp),
        style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.88f), textAlign = TextAlign.Center,
    )
    AlsoLine(note, TextAlign.Center)
    Link(link, Modifier.align(Alignment.CenterHorizontally))
}

/** What the two buttons of an invitation do, with the round's id. */
internal class Inviting(val isBusy: Boolean = false, val problem: String? = null, val onConfirm: (String) -> Unit = {}, val onDecline: (String) -> Unit = {})

/** For someone an admin has put on the list. */
@Composable
private fun Invited(card: QuizCard.Invited, times: QuizTimes, modifier: Modifier, link: Pair<String, () -> Unit>?, inviting: Inviting, onChange: () -> Unit) = HeroCard(modifier) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).background(Gold, CircleShape), Alignment.Center) { Icon(Icons.Rounded.Drafts, null, Modifier.size(28.dp), tint = OnGold) }
        Column(Modifier.weight(1f)) {
            Text("You’re invited to the prize round", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("${card.title}, ${times.coming(card.round.startsAt, inSentence = true)}", style = MaterialTheme.typography.bodyMedium)
        }
    }
    Row(Modifier.padding(top = 14.dp).fillMaxWidth().background(Color.White.copy(alpha = 0.12f), MaterialTheme.shapes.medium).padding(start = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(card.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(card.email, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.88f))
        }
        TextButton(onChange, Modifier.semantics { contentDescription = "Change name or email" }, enabled = !inviting.isBusy, colors = ButtonDefaults.textButtonColors(contentColor = Gold)) { Text("Change") }
    }
    if (inviting.problem != null) Text(inviting.problem, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    MainButton(if (inviting.isBusy) "Confirming…" else "Confirm my place", Modifier.padding(top = 14.dp), !inviting.isBusy, ButtonDefaults.buttonColors(Color.White, OnGold)) { inviting.onConfirm(card.round.id) }
    TextButton({ inviting.onDecline(card.round.id) }, Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp), enabled = !inviting.isBusy, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text("Not this time") }
    Link(link, Modifier.align(Alignment.CenterHorizontally))
}

@Composable
private fun Link(link: Pair<String, () -> Unit>?, modifier: Modifier = Modifier) {
    if (link != null) TextButton(link.second, modifier, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(link.first, textDecoration = TextDecoration.Underline) }
}

/** While the quiz runs: how far it is, and the way in. */
@Composable
private fun Running(question: Int, total: Int, action: String, modifier: Modifier, note: String?, onOpen: () -> Unit) = HeroCard(modifier) {
    val figures = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Text("Quiz is on", Modifier.padding(end = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Question $question of $total", style = figures, color = Color.White.copy(alpha = 0.88f))
    }
    QuizProgress(question, total, Modifier.padding(vertical = 14.dp))
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(questionsLeft(question, total), Modifier.padding(end = 12.dp), style = figures, fontWeight = FontWeight.Medium)
        Button(onOpen, Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(Gold, OnGold)) { Text(action, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
    }
    AlsoLine(note)
}

internal fun questionsLeft(question: Int, total: Int) = (total - question).let { if (it <= 0) "Last question" else "${count(it, "question")} left" }

/** One part for each question: those that were, the one that is on, and those that are left. The words beside it say the same. */
@Composable
internal fun QuizProgress(question: Int, total: Int, modifier: Modifier = Modifier) =
    // With very many the gaps would leave nothing of the parts.
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(if (total > 30) 1.dp else 3.dp)) {
        for (number in 1..total) Box(Modifier.weight(1f).height(7.dp).background(if (number == question) Gold else Color.White.copy(alpha = if (number < question) 0.6f else 0.2f), CircleShape))
    }

/** [isNow]: the button is gold, as it does not wait. */
@Composable
private fun Small(title: String, text: String?, action: String?, modifier: Modifier, isNow: Boolean = false, link: Pair<String, () -> Unit>? = null, note: String? = null, onOpen: () -> Unit) = HeroCard(modifier) {
    // The button goes below the words where they do not fit beside it.
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.padding(end = 12.dp).semantics(mergeDescendants = true) {}) {
            Text(title, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold)
            if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), color = Color.White.copy(alpha = 0.88f))
        }
        if (action != null) Button(onOpen, Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(if (isNow) Gold else Color.White, OnGold)) {
            Text(action, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
    AlsoLine(note)
    Link(link, Modifier.padding(top = 4.dp))
}
