package com.mujassir.daura.feature.quiz

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.content.prayer.SalahBook
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.HeroCard
import com.mujassir.daura.core.design.LoadingState
import com.mujassir.daura.core.design.LocalArabicFont
import com.mujassir.daura.core.design.MessageState
import com.mujassir.daura.core.design.Routes
import com.mujassir.daura.core.media.Reports
import com.mujassir.daura.core.media.SharedFiles
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Which of the two PDFs of the page is being made. */
internal enum class Sharing { Report, Certificate }

@Composable
internal fun ResultsScreen(round: String, onBack: () -> Unit, onOpen: (Any) -> Unit, model: QuizModel = hiltViewModel(), isEarlier: Boolean = false) {
    val results by model.results.collectAsStateWithLifecycle()
    val state by model.state.collectAsStateWithLifecycle()
    val bar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var reports by rememberSaveable { mutableStateOf(false) }
    val wish by model.wish.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val font = LocalArabicFont.current
    var sharing by remember { mutableStateOf<Sharing?>(null) }
    LaunchedEffect(round) { model.loadResults(round, isEarlier) }
    LaunchedEffect(model.isRefused) { if (model.isRefused) onBack() }
    model.winner?.takeIf { results != null }?.let { place -> return WinnerScreen(place, onBack, model::celebrated) }
    DauraScreen("Results", onBack, snackbar = bar) { padding ->
        val shown = results ?: return@DauraScreen if (model.problem == null) LoadingState("Working out the results…", Modifier.padding(padding))
            else MessageState("The results could not be loaded", model.problem?.message.orEmpty(), Modifier.padding(padding), Icons.Rounded.CloudOff, "Try Again") { model.loadResults(round, isEarlier) }
        val times = rememberTimes(model.quiz.clock)
        // Made on the phone and handed to the phone's own list of apps. Nothing is sent to the server.
        fun share(what: Sharing, make: suspend () -> File) {
            if (sharing == null) scope.launch {
                sharing = what
                try { SharedFiles.share(context, make(), Reports.Format.Pdf.type) }
                catch (stopped: CancellationException) { throw stopped } catch (_: Exception) { bar.showSnackbar("The PDF could not be made. Try again.") } finally { sharing = null }
            }
        }
        val certificate = state.certificate(round)
        ResultsPage(
            padding, shown, state.token != null, times, { onOpen(QuizReview(round)) }, { reports = true }, sharing, certificate, { onOpen(ShowCertificate(round)) },
            { if (certificate != null) share(Sharing.Certificate) { CertificateDrawing(context, certificate).pdf() } },
        ) { share(Sharing.Report) { QuizReport(context, shown, state.device, model.salah(), wish.of(allowed(shown.languages)), times, font).pdf() } }
        if (reports) ReportDialog(shown, model.busy == "report", { reports = false }) { name ->
            model.run("report", { reports = false; scope.launch { bar.showSnackbar("Thank you. We will look at this name.") } }) { model.quiz.report(round, name) }
        }
        // Loading has its own words.
        LaunchedEffect(model.problem) { model.problem?.let { if (results != null) { reports = false; bar.showSnackbar(it.message.orEmpty()) } } }
    }
}

@Composable
internal fun ResultsPage(padding: PaddingValues, results: QuizResults, hasToken: Boolean, times: QuizTimes, onReview: () -> Unit, onReport: () -> Unit, sharing: Sharing? = null, certificate: Certificate? = null, onCertificate: () -> Unit = {}, onShareCertificate: () -> Unit = {}, onShare: () -> Unit = {}) = Page(padding, end = {
    if (results.review.isNotEmpty()) MainButton("See all answers", onClick = onReview)
    if (results.won.isNotEmpty()) TextButton(onReport) { Text("Report a winner’s name") }
    OrganiserNote()
}) {
    val hadPlayers = (results.prizePlayers ?: 0) > 0 || results.me?.enrolled == true
    val nobody = if (hadPlayers) "Nobody won this time: no prize player had a right answer." else "There were no prize players in this quiz."
    if (results.won.isEmpty()) HeroCard {
        Text(nobody, Modifier.fillMaxWidth().semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    } else Winners(results.won.sortedBy { it.place }, nobody)
    certificate?.let { CertificateCard(it, sharing == Sharing.Certificate, onCertificate, onShareCertificate) }
    results.me?.let { ReportCard(it, results, sharing == Sharing.Report, onShare) }
    results.me?.takeIf { !it.enrolled }?.let { me ->
        Note(
            if (me.registered) "You were enrolled but not approved for the prize round this time, so this score has no place."
            else "You joined just to play, so this score has no place." + if (hasToken) "" else " Enroll with your email to be considered for the prize next time.",
        )
    }
    if (results.me == null) Note("You did not play in this quiz.")
}

/** Nobody takes a place with 0 points, whatever the server says. */
private val QuizResults.won get() = winners.filter { it.points > 0 }
/** One of the first three, who gets a page with a party popper. */
internal val QuizResults.winnerPlace get() = me?.won?.takeIf { it in 1..3 }
private val QuizResults.Mine.won get() = place?.takeIf { points > 0 }

private val Silver = Color(0xFFC9CDD2)
private val Bronze = Color(0xFFD9A074)
internal fun medal(place: Int) = when (place) { 1 -> Gold; 2 -> Silver; else -> Bronze }

/** Three beside each other, the first in the middle and highest. In a list with large text, or when a shared place makes more of them. */
@Composable
private fun Winners(winners: List<QuizResults.Winner>, /** What to say when none of them is in the prize round. */ nobody: String) {
    val isList = winners.size > 3 || LocalDensity.current.fontScale > 1.3f
    // Without a prize player among them nobody won: they just played.
    val hasWinner = winners.any { it.prize }
    val title = if (hasWinner) "Winners" else "Top players"
    if (isList) HeroCard {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (!hasWinner) Text(nobody, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium)
        for (one in winners) Row(Modifier.padding(top = 12.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(Icons.Rounded.EmojiEvents, null, Modifier.size(30.dp), tint = medal(one.place))
            Column { Text("${ordinal(one.place)}: ${one.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); Text(count(one.points, "point") + if (one.prize) "" else " · Just playing", style = MaterialTheme.typography.bodyMedium) }
        }
    } else HeroCard {
        Text(title, Modifier.fillMaxWidth().semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (!hasWinner) Text(nobody, Modifier.fillMaxWidth().padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).semantics { isTraversalGroup = true }, Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.Bottom) {
            for (index in listOf(1, 0, 2)) winners.getOrNull(index)?.let { one ->
                val height: Dp = when (one.place) { 1 -> 96.dp; 2 -> 68.dp; else -> 48.dp }
                Column(Modifier.weight(1f, fill = false).widthIn(max = 160.dp).semantics(mergeDescendants = true) { traversalIndex = index.toFloat() }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.EmojiEvents, null, Modifier.size(if (one.place == 1) 46.dp else 38.dp), tint = medal(one.place))
                    Text(one.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Text(count(one.points, "point"), Modifier.padding(bottom = if (one.prize) 8.dp else 0.dp), style = MaterialTheme.typography.bodySmall)
                    if (!one.prize) Text("Just playing", Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Box(Modifier.fillMaxWidth().heightIn(min = height).background(medal(one.place), RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)), Alignment.Center) {
                        Text(ordinal(one.place), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color(0xFF2B2310))
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportCard(me: QuizResults.Mine, results: QuizResults, isSharing: Boolean, onShare: () -> Unit) = DauraCard {
    val players = results.prizePlayers
    Text("Your report card", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Daura.colors.muted)
    val place = me.won
    Text(if (place != null) "${ordinal(place)} place" else count(me.points, "point"), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Daura.colors.green)
    Text(if (place == null) (if (me.points > 0) "Well played, ${me.name}" else "Thank you for playing, ${me.name}") else if (players != null) "of ${count(players, "player")} in the prize round" else "in the prize round", style = MaterialTheme.typography.bodyLarge, color = Daura.colors.ink)
    me.lateness?.let { Text("$it: ${me.right} of ${me.total} right", style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted) }
    HorizontalDivider(Modifier.padding(vertical = 14.dp), color = Daura.colors.line)
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Arrangement.spacedBy(12.dp)) {
        if (place != null) Fact("${me.points}", if (me.points == 1) "point" else "points")
        Fact("${me.right} of ${me.total}", "right")
        if (results.review.isNotEmpty()) { Fact("${(me.total - me.right - results.missed).coerceAtLeast(0)}", "wrong"); Fact("${results.missed}", "missed") }
        me.averageMs?.let { Fact("%.1f s".format(Locale.ROOT, it / 1000.0), "average time") }
    }
    // The player's own results with every question, to keep or to send to somebody.
    OutlinedButton(onShare, Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 48.dp), enabled = !isSharing) {
        Icon(Icons.Rounded.Share, null, Modifier.padding(end = 10.dp).size(20.dp))
        Text(if (isSharing) "Making the PDF…" else "Share report card", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Fact(value: String, name: String) = Column(Modifier.padding(horizontal = 6.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Daura.colors.ink)
    Text(name, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
}

@Composable
private fun ReportDialog(results: QuizResults, isBusy: Boolean, onDismiss: () -> Unit, onSend: (String) -> Unit) {
    val names = results.winners.map { it.name }.distinct()
    var chosen by rememberSaveable { mutableStateOf(names.singleOrNull()) }
    AlertDialog(
        onDismiss, title = { Text("Report a name") },
        text = {
            Column(Modifier.selectableGroup()) {
                Text("Which name should not be shown? The organiser looks at it and can remove it.")
                for (name in names) Row(Modifier.fillMaxWidth().selectable(name == chosen, role = Role.RadioButton) { chosen = name }.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    RadioButton(name == chosen, null)
                    Text(name, style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = { TextButton({ chosen?.let(onSend) }, enabled = chosen != null && !isBusy) { Text(if (isBusy) "Sending…" else "Report") } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

// Every question once more

@Composable
internal fun ReviewScreen(round: String, onBack: () -> Unit, onOpen: (Any) -> Unit, model: QuizModel = hiltViewModel()) {
    val results by model.results.collectAsStateWithLifecycle()
    val state by model.state.collectAsStateWithLifecycle()
    val book by model.book.collectAsStateWithLifecycle()
    val wish by model.wish.collectAsStateWithLifecycle()
    LaunchedEffect(round) { model.openBook(); model.loadResults(round, isEarlier = true) }
    LaunchedEffect(model.isRefused) { if (model.isRefused) onBack() }
    DauraScreen("All answers", onBack) { padding ->
        val shown = results ?: return@DauraScreen if (model.problem == null) LoadingState("One moment…", Modifier.padding(padding))
            else MessageState("The questions could not be loaded", model.problem?.message.orEmpty(), Modifier.padding(padding), Icons.Rounded.CloudOff, "Try Again") { model.loadResults(round, isEarlier = true) }
        ReviewPage(padding, shown, state.device, book, wish.of(allowed(shown.languages)), onOpen = onOpen)
    }
}

@Composable
internal fun ReviewPage(
    padding: PaddingValues, results: QuizResults, device: String, book: SalahBook?, language: SalahLanguage,
    /** Above and below the questions. The demo has its score and its buttons there. */
    head: (@Composable () -> Unit)? = null, foot: (@Composable () -> Unit)? = null, onOpen: (Any) -> Unit,
) = Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
    LazyColumn(Modifier.widthIn(max = QuizWidth), contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 4.dp, 16.dp, padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (head != null) item("head") { head() }
        items(results.review, { it.index }) { one ->
            DauraCard {
                val isRight = one.yourChoice == one.correct
                FlowRow(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { heading() }, Arrangement.SpaceBetween) {
                    Text("Question ${one.index + 1}", style = MaterialTheme.typography.titleSmall, color = Daura.colors.muted)
                    if (results.me != null) Text(if (isRight) "Right" else if (one.yourChoice == null) "Missed" else "Wrong", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = if (isRight) Daura.colors.green else Daura.colors.goldDeep)
                }
                InDirection(language) {
                    Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                        QuizWords(one.text, language, MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), Modifier.fillMaxWidth(), Daura.colors.ink)
                        // In the order it had on this phone.
                        one.options.shuffledFor(device, results.roundId, one.index).forEach { Answered(it, it.id == one.correct, it.id == one.yourChoice, language) }
                    }
                }
                book?.placeName(one.chapter, one.lesson)?.let { name ->
                    // Left out if this version of the app does not have the lesson.
                    val lesson = one.lesson?.takeIf { book.topic(it) != null }
                    TextButton({ onOpen(if (lesson != null) Routes.SalahLesson(lesson) else Routes.SalahChapter(one.chapter)) }, Modifier.padding(top = 6.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.MenuBook, "Open the lesson", Modifier.padding(end = 10.dp).size(20.dp))
                        Text(name, Modifier.weight(1f))
                    }
                }
            }
        }
        if (foot != null) item("foot") { foot() }
    }
}

@Composable
private fun Answered(option: QuizOption, isRight: Boolean, isMine: Boolean, language: SalahLanguage) = Row(
    Modifier.fillMaxWidth().background(if (isRight) Daura.colors.green.copy(alpha = 0.14f) else Color.Transparent, MaterialTheme.shapes.small).semantics(mergeDescendants = true) {}.padding(horizontal = 10.dp, vertical = 8.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Box(Modifier.sizeIn(minWidth = 22.dp)) {
        if (isRight) Icon(Icons.Rounded.Check, null, Modifier.size(22.dp), tint = Daura.colors.green) else if (isMine) Icon(Icons.Rounded.Close, null, Modifier.size(22.dp), tint = Daura.colors.red)
    }
    Column(Modifier.weight(1f)) {
        QuizWords(option.text, language, MaterialTheme.typography.bodyLarge, Modifier.fillMaxWidth(), Daura.colors.ink)
        val word = if (isRight && isMine) "Your answer, right" else if (isRight) "Right answer" else if (isMine) "Your answer" else null
        if (word != null) Text(word, style = MaterialTheme.typography.labelMedium, color = if (isRight) Daura.colors.green else Daura.colors.red)
    }
}

// The prize rules

@Composable
internal fun RulesScreen(onBack: () -> Unit, model: QuizModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val wish by model.wish.collectAsStateWithLifecycle()
    // They can be in languages that this quiz is not in.
    val language = wish.chosen ?: wish.of(allowed(state.next?.round?.languages.orEmpty()))
    DauraScreen("Prize rules", onBack) { padding ->
        Page(padding) {
            state.next?.rules?.let { DauraCard { QuizWords(it, language, MaterialTheme.typography.bodyLarge, Modifier.fillMaxWidth(), Daura.colors.ink) } }
            Note(ORGANISER)
        }
    }
}
