package com.mujassir.daura.feature.quiz

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.HowToReg
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.HeroCard
import com.mujassir.daura.core.design.LoadingState
import com.mujassir.daura.core.design.MessageState

/** A round to register for or to be reminded of: the next one, or the one after it, of which the server says less. */
internal data class Target(val id: String, val startsAt: Long, val joinOpensAt: Long, val registerClosesAt: Long, val questions: Int, val registered: Boolean, val chosen: Boolean, val languages: List<SalahLanguage>) {
    fun reminded(title: String) = RemindedRound(id, title, startsAt, joinOpensAt, isAsked = !registered)
}

internal val QuizNext.name get() = title.ifBlank { QuizCard.TITLE }
internal fun QuizNext.target(id: String): Target? {
    val round = round ?: return null
    if (round.id == id) return Target(round.id, round.startsAt, round.joinOpensAt, round.registerClosesAt, round.questions, me?.of(id) != null, me?.of(id)?.enrolled == true, allowed(round.languages))
    val next = following?.takeIf { it.id == id } ?: return null
    val later = next.startsAt - round.startsAt
    return Target(next.id, next.startsAt, round.joinOpensAt + later, round.registerClosesAt + later, round.questions, me?.of(id) != null, me?.of(id)?.enrolled == true, allowed(next.languages))
}

/** The quiz as it is now: how to play before it, where a registered player stands, and joining in the last minute. */
@Composable
internal fun QuizScreen(onBack: () -> Unit, onOpen: (Any) -> Unit, model: QuizModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val now = rememberQuizNow(model.quiz.clock)
    val next = state.next
    LaunchedEffect(Unit) { model.run("refresh") { model.quiz.refresh() } }
    val round = next?.takeIf { it.on }?.round
    val phase by remember(round) { derivedStateOf { round?.phase(now.value) } }
    val isLate by remember(round, state.joined) { derivedStateOf { phase == QuizPhase.Running && state.joined != round?.id && round?.canJoinLate(now.value) == true } }
    DauraScreen(next?.name ?: QuizCard.TITLE, onBack) { padding ->
        when {
            next == null -> if (model.problem == null) LoadingState("One moment…", Modifier.padding(padding)) else MessageState("The quiz could not be loaded", model.problem?.message.orEmpty(), Modifier.padding(padding), Icons.Rounded.CloudOff, "Try Again") { model.run("refresh") { model.quiz.refresh() } }
            round == null -> Page(padding, end = {
                Mine(model, null, onOpen)
                if (next.me != null) Leaving(model, null, next)
            }) {
                MessageState(if (next.on) next.name else "No quiz at the moment", if (next.on) ANNOUNCED else "When there is one, it shows at the end of Learn Salah.", Modifier.heightIn(max = 320.dp), Icons.Rounded.EmojiEvents)
                if (next.on) DemoButton(onOpen)
                Problem(model.problem?.message?.takeIf { model.problem?.isOffline != true })
            }
            // One page, so that a name being typed stays when the quiz starts.
            phase == QuizPhase.Joining || isLate -> JoinPage(padding, model, next, round, now, onOpen)
            else -> {
                val isOpen = phase == QuizPhase.Open
                val target = next.target(if (isOpen) round.id else next.following?.id.orEmpty())
                Page(padding, end = {
                    // The server has not been asked since the end of this one.
                    Mine(model, round.takeIf { phase == QuizPhase.Finished }, onOpen)
                    // Also without a registration for this one: the email stays confirmed on the server until it is deleted.
                    if (next.me != null) Leaving(model, target?.takeIf { it.registered }, next)
                    OrganiserNote(next.rules != null) { onOpen(QuizRules) }
                }) {
                    val named = target?.takeIf { !it.registered }?.let { state.named[it.id] }
                    if (!isOpen) Notice(phase, state.joined == round.id, target != null, named != null) { onOpen(PlayQuiz(round.id)) }
                    // A question asked about one quiz is never answered about another.
                    if (target != null && named != null) key(target.id) { EnrolledByNameCard(model, target, named, isKnown = state.token != null, onOpen) }
                    AlsoRegistered(next, rememberTimes(model.quiz.clock))
                    if (target != null) LanguageNews(model, target.id, target.languages)
                    if (target == null) { if (!isOpen) Note("$ANNOUNCED.") }
                    else if (target.registered) Registered(model, next, target, onOpen)
                    else Choose(model, next, target, named != null, now.value, onOpen)
                    Problem(model.problem?.message?.takeIf { model.problem?.isOffline != true || model.busy == null })
                }
            }
        }
    }
}

/** The way to the latest quiz and to all of them. */
@Composable
private fun Mine(model: QuizModel, /** Just over. */ over: QuizRound?, onOpen: (Any) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    // The score and the certificate of a quiz whose results were not opened yet.
    LaunchedEffect(Unit) { model.quiz.refreshPlayed() }
    val next = state.next
    val last = over?.let { LatestQuiz(it.id, it.startsAt) } ?: next?.lastResults?.let { LatestQuiz(it, next.lastResultsStartsAt ?: 0) }
    val latest = LatestQuiz.of(last?.takeIf { next?.maySee(it.roundId, state.joined) == true }, state.played.map { it.quiz })
    MineCard(latest, latest?.let { state.certificate(it.roundId) }, onOpen)
}

@Composable
private fun AlsoRegistered(next: QuizNext, times: QuizTimes) { next.alsoRegistered?.let { Note(alsoRegistered(it, times)) } }

/** Once: this round is not in the language the player had before. */
@Composable
private fun LanguageNews(model: QuizModel, round: String, allowed: List<SalahLanguage>) {
    val wish by model.wish.collectAsStateWithLifecycle()
    val isNew = rememberSaveable(round) { model.quiz.isToTell(round) }
    if (!isNew || !wish.misses(allowed)) return
    LaunchedEffect(round) { model.quiz.told(round) }
    DauraCard { Text("This quiz is in ${wish.of(allowed).title}.", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink) }
}

@Composable
private fun Notice(phase: QuizPhase?, hasJoined: Boolean, hasNext: Boolean, isInNext: Boolean, onReturn: () -> Unit) = HeroCard {
    val isReturn = phase == QuizPhase.Running && hasJoined
    Text(
        when (phase) { QuizPhase.Running -> "Quiz is on"; QuizPhase.Cancelled -> "This quiz is cancelled"; else -> "The quiz is over" }, Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
    )
    Text(
        listOfNotNull(
            when { isReturn -> "Questions missed meanwhile score 0."; phase == QuizPhase.Running -> "Joining has closed."; phase == QuizPhase.Cancelled -> "The organiser cancelled it."; else -> "Thank you to everyone who played." },
            if (!hasNext || isReturn) null else if (isInNext) "You are enrolled for the next one." else "You can enroll for the next one.",
        ).joinToString(" "),
        Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge,
    )
    if (isReturn) MainButton("Return", Modifier.padding(top = 14.dp), colors = ButtonDefaults.buttonColors(Gold, OnGold), onClick = onReturn)
}

// How do you want to play?

@Composable
private fun ColumnScope.Choose(model: QuizModel, next: QuizNext, target: Target, /** With a name only: [EnrolledByNameCard] is there in place of the question and of the way to just play. */ isNamed: Boolean, now: Long, onOpen: (Any) -> Unit) {
    val times = rememberTimes(model.quiz.clock)
    val me = next.me
    val reminded by model.reminders.rounds.collectAsStateWithLifecycle()
    if (!isNamed) {
        BigTitle("How do you want to play?")
        Note(whenAndWhat(target, times))
    }
    val canRegister = now < target.registerClosesAt
    val declined by model.declined.collectAsStateWithLifecycle()
    // Until it is answered, in place of the usual way.
    if (canRegister && me?.invited == true && target.id == next.round?.id && target.id !in declined) Invited(model, next.name, target, me) { onOpen(RegisterForQuiz(target.id)) }
    else if (canRegister) DauraCard(Modifier.border(BorderStroke(2.dp, Daura.colors.green), MaterialTheme.shapes.large), padding = 18.dp) {
        Way("Play for the prize", Icons.Rounded.EmojiEvents, Daura.colors.goldDeep) {
            Point(if (me == null) "Confirm your email with a code. If you win, we contact you there." else "Your email ${me.email} is confirmed. If you win, we contact you there.")
            Point(if (me?.invited == true) "You’re invited: you are approved about a minute after you confirm" else "An admin then approves you for the prize round")
            Point("Once approved, you can win 1st, 2nd or 3rd place")
        }
        // Above the button, so that nobody enrolls without having seen it.
        Note("Enrolling alone does not put you in the prize round.", Modifier.padding(top = 12.dp))
        if (me == null) MainButton("Enroll with email", Modifier.padding(top = 12.dp)) { onOpen(RegisterForQuiz(target.id)) }
        else MainButton(if (model.busy == "again") "Enrolling…" else "Enroll as ${me.name}", Modifier.padding(top = 12.dp), model.busy != "again") { model.run("again") { model.quiz.registerAgain(target.id, me.name) } }
    }
    if (!isNamed) DauraCard(padding = 18.dp) {
        Way("Just play", Icons.Rounded.Group, Daura.colors.green) {
            Point("No email needed")
            Point("Same questions, and your own report card")
            Point("You cannot win a place", isGiven = false)
        }
        val isReminded = reminded.any { it.id == target.id }
        SecondButton("Enroll with name only", Modifier.padding(top = 16.dp)) { onOpen(EnrollByName(target.id)) }
        // Set before there was a name to give.
        if (isReminded) SecondButton("Change my reminders", Modifier.padding(top = 8.dp)) { onOpen(QuizReminding(target.id)) }
    }
    Note(
        if (canRegister) "Enrolling closes at ${times.time(target.registerClosesAt)} ${times.comingOn(target.registerClosesAt)}. After that you can still join and just play."
        else "Enrolling is closed. Join ${times.comingShort(target.joinOpensAt)} and just play.",
        Modifier.fillMaxWidth(), TextAlign.Center,
    )
    DemoButton(onOpen)
}

private fun whenAndWhat(target: Target, times: QuizTimes) = "${times.coming(target.startsAt)} your time." + if (target.questions > 0) " Everyone gets the same ${count(target.questions, "question")}." else ""

/** An enrollment with a name only: what it is, its reminders, and the way to delete either. [isKnown]: this phone also has a confirmed email. */
@Composable
private fun EnrolledByNameCard(model: QuizModel, target: Target, name: String, isKnown: Boolean, onOpen: (Any) -> Unit) = DauraCard(Modifier.border(BorderStroke(2.dp, Daura.colors.green), MaterialTheme.shapes.large), padding = 18.dp) {
    val times = rememberTimes(model.quiz.clock)
    val moments = rememberMoments(model, target)
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.HowToReg, null, Modifier.size(28.dp), tint = Daura.colors.green)
        Text("Enrolled as $name", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Daura.colors.ink)
        TextButton({ onOpen(EnrollByName(target.id)) }, Modifier.semantics { contentDescription = "Change name or language" }) { Text("Change") }
    }
    Column(Modifier.padding(top = 8.dp, bottom = 14.dp), Arrangement.spacedBy(12.dp)) {
        Note(whenAndWhat(target, times))
        Point("Join ${times.comingShort(target.joinOpensAt)}, just to play")
        Point("You cannot win a place", isGiven = false)
    }
    HorizontalDivider(Modifier.padding(bottom = 10.dp), color = Daura.colors.line)
    RemindersLine(model, moments) { onOpen(QuizReminding(target.id)) }
    HorizontalDivider(Modifier.padding(top = 10.dp), color = Daura.colors.line)
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // The app cannot change the calendar.
        val calendar = "If you added the quiz to your calendar, delete it there."
        if (moments.isNotEmpty()) Deleting("Delete reminders", "Delete your reminders?", "You stay enrolled, but no reminder comes for this quiz. $calendar", "Keep them") { model.deleteReminders(target.id) }
        Deleting(
            "Delete enrollment", "Delete your enrollment?",
            (if (isKnown) "Your enrollment and reminders for this quiz are removed. Your confirmed email stays." else "Your name and your reminders for this quiz are removed from this phone and from Daura.") + " This cannot be undone. $calendar",
            "Keep it",
        ) { model.deleteNamed(target.id) }
    }
}

/** A red button that asks first. */
@Composable
private fun Deleting(action: String, title: String, text: String, keep: String, onDelete: () -> Unit) {
    var asks by rememberSaveable { mutableStateOf(false) }
    TextButton({ asks = true }) { Text(action, color = Daura.colors.red, textAlign = TextAlign.Center) }
    if (asks) AlertDialog(
        { asks = false }, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton({ asks = false; onDelete() }, colors = ButtonDefaults.textButtonColors(contentColor = Daura.colors.red)) { Text(action) } },
        dismissButton = { TextButton({ asks = false }) { Text(keep) } },
    )
}

/** Three practice questions on this phone alone, for whoever wants to see what a round is like. */
@Composable
private fun DemoButton(onOpen: (Any) -> Unit) = SecondButton("Try a demo") { onOpen(PlayDemo) }

@Composable
private fun Way(title: String, icon: ImageVector, tint: Color, points: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(30.dp), tint = tint)
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)
    }
    points()
}

// Registered

@Composable
private fun ColumnScope.Registered(model: QuizModel, next: QuizNext, target: Target, onOpen: (Any) -> Unit) {
    val times = rememberTimes(model.quiz.clock)
    val day = times.near(target.startsAt)?.lowercase() ?: times.soon(target.startsAt)
    val start = times.time(target.startsAt)
    val now by rememberQuizNow(model.quiz.clock)
    val isApproving = next.isApproving(target.id, now)
    HeroCard {
        Text(if (target.chosen) "You’re in the prize round" else "You’re enrolled", Modifier.fillMaxWidth().semantics { heading() }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("Starts ${times.until(target.startsAt)}, $day at $start", Modifier.fillMaxWidth().padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        if (isApproving) Text("Your prize place is confirmed in about a minute.", Modifier.fillMaxWidth().padding(top = 6.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
    DauraCard {
        CardTitle("What happens next", Modifier.padding(bottom = 12.dp))
        val join = "Join ${times.comingShort(target.joinOpensAt)}"
        Step(StepState.Done, "Email confirmed", "If you win, we contact you at this address.")
        if (target.chosen) {
            Step(StepState.Done, "Approved for the prize round", "You can win 1st, 2nd or 3rd place.")
            Step(StepState.Next, join, "Be on time, to play every question.", isLast = true)
        } else if (isApproving) {
            Step(StepState.Next, "Your prize place", "Confirmed in about a minute. This page shows it by itself.")
            Step(StepState.Later, join, "Be on time, to play every question.", isLast = true)
        } else {
            Step(StepState.Next, "Waiting for approval", "You are not in the prize round yet. An admin approves players before $start ${times.comingOn(target.startsAt)}. We email you when you are approved.")
            Step(StepState.Later, join, "Not approved? You still play every question and get your report card.", isLast = true)
        }
    }
    next.me?.let { me ->
        var isNaming by rememberSaveable { mutableStateOf(false) }
        DauraCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Enrolled as", style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
                    Text(me.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)
                    Text(me.email, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.ink)
                }
                TextButton({ model.problem = null; isNaming = true }) { Text("Change name") }
            }
        }
        if (isNaming) NameDialog(me.name, model.busy == "name", model.problem?.message, { isNaming = false }) { name -> model.run("name", { isNaming = false }) { model.quiz.registerAgain(target.id, name) } }
    }
    val wish by model.wish.collectAsStateWithLifecycle()
    LanguageCard(target.languages, wish, model.quiz::speak)
    RemindersCard(model, target) { onOpen(QuizReminding(target.id)) }
    DemoButton(onOpen)
}

private enum class StepState(val said: String) { Done("Done"), Next("Next"), Later("Later") }

@Composable
private fun Step(state: StepState, title: String, text: String, isLast: Boolean = false) = Row(Modifier.height(IntrinsicSize.Min).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp)) {
    Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
        val tint = when (state) { StepState.Done -> Daura.colors.green; StepState.Next -> Daura.colors.goldDeep; StepState.Later -> Daura.colors.muted }
        Box(Modifier.size(30.dp).then(if (state == StepState.Done) Modifier.background(tint, CircleShape) else Modifier.border(2.dp, tint, CircleShape)), Alignment.Center) {
            Icon(
                when (state) { StepState.Done -> Icons.Rounded.Check; StepState.Next -> Icons.Rounded.Schedule; StepState.Later -> Icons.Rounded.ChevronRight }, state.said, Modifier.size(18.dp),
                tint = if (state == StepState.Done) MaterialTheme.colorScheme.onPrimary else tint,
            )
        }
        if (!isLast) Box(Modifier.width(2.dp).weight(1f).heightIn(min = 8.dp).background(Daura.colors.line))
    }
    Column(Modifier.weight(1f).padding(bottom = if (isLast) 0.dp else 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)
        Note(text)
    }
}

@Composable
private fun RemindersCard(model: QuizModel, target: Target, onChange: () -> Unit) = DauraCard { RemindersLine(model, rememberMoments(model, target), onChange) }

/** The reminders of a quiz that are still to come. */
@Composable
private fun rememberMoments(model: QuizModel, target: Target): List<Long> {
    val reminded by model.reminders.rounds.collectAsStateWithLifecycle()
    val choices by model.reminders.choices.collectAsStateWithLifecycle()
    val now by rememberQuizNow(model.quiz.clock)
    return reminded.firstOrNull { it.id == target.id }?.moments(choices).orEmpty().filter { it > now }
}

/** How many reminders are set, and when they come. */
@Composable
private fun ColumnScope.RemindersLine(model: QuizModel, moments: List<Long>, onChange: () -> Unit) {
    val times = rememberTimes(model.quiz.clock)
    val may = rememberMayRemind(model.reminders)
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Notifications, null, tint = Daura.colors.green)
        Column(Modifier.weight(1f)) {
            Text(if (moments.isEmpty()) "No reminders set" else "${count(moments.size, "reminder")} set", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)
            if (moments.isNotEmpty()) Note(moments.map(times::time).let { if (it.size == 1) it[0] else it.dropLast(1).joinToString(", ") + " and " + it.last() })
        }
        TextButton(onChange, Modifier.semantics { contentDescription = if (moments.isEmpty()) "Set reminders" else "Change reminders" }) { Text(if (moments.isEmpty()) "Set" else "Change") }
    }
    if (moments.isNotEmpty()) MayRemindNote(may)
}

@Composable
private fun Leaving(model: QuizModel, target: Target?, next: QuizNext) {
    val times = rememberTimes(model.quiz.clock)
    // Closed when another quiz becomes the next one: the answer would be about that.
    var asks by rememberSaveable(target?.id) { mutableStateOf(false) }
    TextButton({ asks = true }, enabled = model.busy != "leave") { Text(if (target == null) "Delete my enrollment" else "Cancel or delete my enrollment", color = Daura.colors.red, textAlign = TextAlign.Center) }
    if (asks) AlertDialog(
        { asks = false }, title = { Text(if (target == null) "Delete your enrollment?" else "Cancel or delete?") },
        text = { Text(if (target == null) "Your name, email and answers are removed from Daura. This cannot be undone." else "Cancel for ${times.comingDay(target.startsAt, inSentence = true)} only, and ${next.me?.email ?: "your email"} stays confirmed for the next quiz.\n\nOr delete your enrollment: your name, email and answers are removed from Daura. This cannot be undone.") },
        // Below each other, as each needs a full sentence.
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (target != null) TextButton({ asks = false; model.run("leave") { model.quiz.cancel(target.id) } }) { Text("Cancel for this quiz", textAlign = TextAlign.End) }
                TextButton({ asks = false; model.run("leave") { model.quiz.delete() } }, colors = ButtonDefaults.textButtonColors(contentColor = Daura.colors.red)) { Text("Delete my enrollment", textAlign = TextAlign.End) }
                TextButton({ asks = false }) { Text("Keep it") }
            }
        },
    )
}

@Composable
private fun NameDialog(old: String, isBusy: Boolean, problem: String?, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(old) }
    AlertDialog(
        onDismiss, title = { Text("Your name in the quiz") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { NameField(name, !isBusy) { name = it }; Note("First name or nickname only."); Problem(problem) } },
        confirmButton = { TextButton({ onSave(name) }, enabled = !isBusy && name.isNotBlank()) { Text(if (isBusy) "Saving…" else "Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

/** The server decides what a name may be; here only its length is kept. */
@Composable
internal fun NameField(name: String, enabled: Boolean = true, onDone: (() -> Unit)? = null, onChange: (String) -> Unit) = OutlinedTextField(
    name, { onChange(it.take(20)) }, Modifier.fillMaxWidth().semantics { contentDescription = "Your name in the quiz" }, enabled, singleLine = true, shape = MaterialTheme.shapes.medium,
    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = if (onDone == null) ImeAction.Next else ImeAction.Done), keyboardActions = KeyboardActions(onDone = onDone?.let { { it() } }),
)

// The last minute, and joining late

@Composable
private fun JoinPage(padding: androidx.compose.foundation.layout.PaddingValues, model: QuizModel, next: QuizNext, round: QuizRound, now: androidx.compose.runtime.State<Long>, onOpen: (Any) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val isRegistered = next.me?.of(round.id) != null
    val isIn = state.joined == round.id
    var name by rememberSaveable { mutableStateOf(state.name) }
    val wish by model.wish.collectAsStateWithLifecycle()
    val languages = allowed(round.languages)
    // null before the start.
    val question by remember(round) { derivedStateOf { if (round.phase(now.value) == QuizPhase.Running) round.questionAt(now.value) else null } }
    val left = question?.let { round.questions - it }
    val plays = if (left == null) "All ${count(round.questions, "question")} and your own report card" else "The questions that are left, and your own report card"
    val join = {
        model.quiz.agree(languages)
        if (isRegistered || isIn) onOpen(PlayQuiz(round.id))
        else if (name.isNotBlank()) model.run("name", { onOpen(PlayQuiz(round.id)) }) { model.quiz.named(name) }
    }
    Page(padding, end = {
        MainButton(if (left == null) "Join now" else "Join late", enabled = isRegistered || isIn || name.isNotBlank(), onClick = join)
        OrganiserNote(next.rules != null) { onOpen(QuizRules) }
    }) {
        question?.let { number ->
            HeroCard {
                Text("Question $number of ${round.questions} is on", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold)
                QuizProgress(number, round.questions, Modifier.padding(vertical = 14.dp))
                Text(if (left == 1) "Join now and play the last question." else "Join now and play the $left questions that are left.", style = MaterialTheme.typography.bodyLarge)
            }
        } ?: HeroCard {
            Text("Starts in", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(QuizTimes.countdown(round.startsAt - now.value), Modifier.fillMaxWidth(), style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        AlsoRegistered(next, rememberTimes(model.quiz.clock))
        LanguageNews(model, round.id, languages)
        if (isRegistered || isIn) DauraCard {
            CardTitle("You’re playing as ${if (isRegistered) next.me?.name else state.name}", Modifier.padding(bottom = 10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Point(plays)
                if (next.me?.of(round.id)?.enrolled == true) Point("You can win 1st, 2nd or 3rd place") else Point("You cannot win a place this time", isGiven = false)
            }
        } else {
            DauraCard {
                CardTitle("Your name in the quiz", Modifier.padding(bottom = 10.dp))
                NameField(name, onDone = join) { name = it }
                Note("First name or nickname only. Other players see it if you are in the top three.", Modifier.padding(top = 8.dp))
            }
            DauraCard {
                CardTitle("You’re joining just to play", Modifier.padding(bottom = 10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Point(plays)
                    Point("You cannot win a place this time", isGiven = false)
                    Note("To be considered for the prize next time, enroll with your email after the quiz.")
                }
            }
        }
        LanguageCard(languages, wish, model.quiz::speak)
    }
}
