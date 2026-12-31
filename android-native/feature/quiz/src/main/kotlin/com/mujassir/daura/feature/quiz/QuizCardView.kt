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
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Drafts
import androidx.compose.material.icons.rounded.EmojiEvents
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
    if (hidden != false) return
    card?.let { QuizCardView(it, now.value, rememberTimes(model.quiz.clock), modifier, live.question?.index?.takeIf { live.isOn }, state.next?.alsoRegistered, state.named, onOpen) }
    // While the quiz was not reached, this is the only way to the earlier ones and to the certificates. Turned off by an admin, nothing is shown.
        ?: if (state.next?.on != false && (state.certificates.isNotEmpty() || state.played.isNotEmpty())) SecondButton("My quizzes and certificates", modifier) { onOpen(MyQuizzes) } else Unit
}

/** All of it is one button, and the strip at its foot says what that does: gold when it does not wait. Everything else is on the pages it opens. */
@Composable
internal fun QuizCardView(card: QuizCard, now: Long, times: QuizTimes, modifier: Modifier = Modifier, question: Int? = null, /** Another quiz the player is registered for. */ also: MyRound? = null, /** Quizzes enrolled for with a name only, and that name. */ named: Map<String, String> = emptyMap(), onOpen: (Any) -> Unit) {
    val nextOne = { at: Long -> "Next one: ${times.comingDay(at, inSentence = true)}" }
    val note = also?.let { alsoRegistered(it, times) }
    when (card) {
        is QuizCard.Register -> named[card.round.id].let { name ->
            Small(card.title, times.coming(card.round.startsAt), if (name != null) "Details" else if (card.canRegister) ENROLL else "How to play", modifier, more = name?.let { "Enrolled as $it, to just play" }, note = note) { onOpen(Routes.Quiz) }
        }
        is QuizCard.Invited -> Small("You’re invited to the prize round", "${card.title}, ${times.coming(card.round.startsAt, inSentence = true)}", "Confirm your place", modifier, icon = Icons.Rounded.Drafts, note = note) { onOpen(Routes.Quiz) }
        is QuizCard.Registered -> Small(if (card.chosen) "You’re in the prize round" else "You’re enrolled", if (card.chosen) "Starts ${times.until(card.round.startsAt)}" else if (card.approving) "Your prize place is confirmed in about a minute" else "Waiting for approval", "Details", modifier) { onOpen(Routes.Quiz) }
        is QuizCard.Join -> Small(
            "Starts in ${QuizTimes.countdown(card.round.startsAt - now)}", if (card.registered) joined(card.round.joined) else "Just play, without the prize", "Join now", modifier, isNow = true, note = note,
            // Registered, there is nothing to ask.
        ) { onOpen(if (card.registered) PlayQuiz(card.round.id) else Routes.Quiz) }
        is QuizCard.Return -> Running(question?.plus(1) ?: card.round.questionAt(now), card.round.questions, "Return", modifier, note) { onOpen(PlayQuiz(card.round.id)) }
        // Enrolled, there is nothing to ask. Others give a name first.
        is QuizCard.Late -> Running(card.round.questionAt(now), card.round.questions, "Join late", modifier, note) { onOpen(if (card.registered) PlayQuiz(card.round.id) else Routes.Quiz) }
        is QuizCard.Between -> Small(
            if (card.why == QuizCard.Between.Why.Running) "Quiz is on" else "This quiz is cancelled",
            card.next?.let { nextOne(it.startsAt) } ?: if (card.why == QuizCard.Between.Why.Running) "Joining has closed" else ANNOUNCED,
            if (card.next == null || card.registered) "Details" else ENROLL, modifier, note = note,
        ) { onOpen(Routes.Quiz) }
        is QuizCard.Unplanned -> Small(card.title, ANNOUNCED, "Open the quiz", modifier) { onOpen(Routes.Quiz) }
        is QuizCard.Results -> Small("The quiz is over", card.next?.let(nextOne) ?: "The results are out", "See who won", modifier) { onOpen(QuizResult(card.round)) }
    }
}

/** Every quiz has its own date, and nobody knows the next one before it is planned. */
/** The button of the card, and the title of the form. */
internal const val ENROLL = "Enroll for Quiz"
internal const val ANNOUNCED = "The next date will be announced here"

internal fun alsoRegistered(round: MyRound, times: QuizTimes) = "You are also enrolled for ${times.comingDay(round.startsAt, inSentence = true)}."

@Composable
private fun AlsoLine(note: String?) { if (note != null) Text(note, Modifier.fillMaxWidth().padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.88f)) }

internal fun joined(number: Int) = if (number == 1) "1 player has joined" else "$number players have joined"

/** For someone an admin has put on the list, on the page of the quiz until it is answered: one tap registers, and never without it. */
@Composable
internal fun Invited(model: QuizModel, title: String, target: Target, me: QuizMe, onChange: () -> Unit) = HeroCard {
    val times = rememberTimes(model.quiz.clock)
    val context = LocalContext.current
    // Asked once, after the tap that registers: registered players are reminded.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.reminders.mayShow() }
    val isBusy = model.busy == "confirm"
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Sign(Icons.Rounded.Drafts)
        Column(Modifier.weight(1f)) {
            Text("You’re invited to the prize round", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("$title, ${times.coming(target.startsAt, inSentence = true)}", style = MaterialTheme.typography.bodyMedium)
        }
    }
    Row(Modifier.padding(top = 14.dp).fillMaxWidth().background(Color.White.copy(alpha = 0.12f), MaterialTheme.shapes.medium).padding(start = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(me.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(me.email, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.88f))
        }
        TextButton(onChange, Modifier.semantics { contentDescription = "Change name or email" }, enabled = !isBusy, colors = ButtonDefaults.textButtonColors(contentColor = Gold)) { Text("Change") }
    }
    MainButton(if (isBusy) "Confirming…" else "Confirm my place", Modifier.padding(top = 14.dp), !isBusy, ButtonDefaults.buttonColors(Color.White, OnGold)) {
        model.run("confirm", {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && model.quiz.asksToNotify()) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        }) {
            model.quiz.agree(target.languages)
            model.quiz.registerAgain(target.id, me.name)
        }
    }
    Text("You are approved about a minute after you confirm.", Modifier.fillMaxWidth().padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.88f), textAlign = TextAlign.Center)
    TextButton({ model.problem = null; model.quiz.decline(target.id) }, Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp), enabled = !isBusy, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text("Not this time") }
}

@Composable
private fun Sign(icon: ImageVector) = Box(Modifier.size(56.dp).background(Gold, CircleShape), Alignment.Center) { Icon(icon, null, Modifier.size(28.dp), tint = OnGold) }

/** From edge to edge at the foot of the card. */
@Composable
private fun Strip(action: String, isNow: Boolean) {
    val tint = if (isNow) OnGold else Color.White
    Row(
        Modifier.padding(top = 18.dp).layout { measurable, limits ->
            // Past the room the card leaves around its words.
            val room = 20.dp.roundToPx()
            val placed = measurable.measure(limits.copy(minWidth = limits.maxWidth + 2 * room, maxWidth = limits.maxWidth + 2 * room))
            layout(limits.maxWidth, placed.height - room) { placed.place(-room, 0) }
        }.background(if (isNow) Gold else Color.White.copy(alpha = 0.13f)).heightIn(min = 50.dp).padding(horizontal = 20.dp, vertical = 10.dp),
        Arrangement.SpaceBetween, Alignment.CenterVertically,
    ) {
        Text(action, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = tint)
        Icon(Icons.Rounded.ChevronRight, null, tint = tint)
    }
}

/** While the quiz runs: how far it is, and the way in. */
@Composable
private fun Running(question: Int, total: Int, action: String, modifier: Modifier, note: String?, onOpen: () -> Unit) = HeroCard(modifier.semantics { role = Role.Button }, onOpen) {
    val figures = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Text("Quiz is on", Modifier.padding(end = 12.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Question $question of $total", style = figures, color = Color.White.copy(alpha = 0.88f))
    }
    QuizProgress(question, total, Modifier.padding(vertical = 14.dp))
    Text(questionsLeft(question, total), style = figures, fontWeight = FontWeight.Medium)
    AlsoLine(note)
    Strip(action, isNow = true)
}

internal fun questionsLeft(question: Int, total: Int) = (total - question).let { if (it <= 0) "Last question" else "${count(it, "question")} left" }

/** One part for each question: those that were, the one that is on, and those that are left. The words beside it say the same. */
@Composable
internal fun QuizProgress(question: Int, total: Int, modifier: Modifier = Modifier) =
    // With very many the gaps would leave nothing of the parts.
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(if (total > 30) 1.dp else 3.dp)) {
        for (number in 1..total) Box(Modifier.weight(1f).height(7.dp).background(if (number == question) Gold else Color.White.copy(alpha = if (number < question) 0.6f else 0.2f), CircleShape))
    }

/** [isNow]: the strip is gold, as it does not wait. */
@Composable
private fun Small(title: String, text: String, action: String, modifier: Modifier, isNow: Boolean = false, icon: ImageVector = Icons.Rounded.EmojiEvents, more: String? = null, note: String? = null, onOpen: () -> Unit) = HeroCard(modifier.semantics { role = Role.Button }, onOpen) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Sign(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold)
            for (line in listOfNotNull(text, more)) Text(line, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), color = Color.White.copy(alpha = 0.88f))
        }
    }
    AlsoLine(note)
    Strip(action, isNow)
}
