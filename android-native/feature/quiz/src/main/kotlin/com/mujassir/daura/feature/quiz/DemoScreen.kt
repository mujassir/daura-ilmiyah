package com.mujassir.daura.feature.quiz

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.HeroCard
import com.mujassir.daura.core.design.LoadingState
import com.mujassir.daura.core.design.ProgressRing
import com.mujassir.daura.core.design.WholeWindow
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Runs a [QuizDemo] in time. It belongs to one visit to the demo: leaving the screen ends it, and turning the phone does not. */
@HiltViewModel
class DemoModel @Inject constructor(internal val quiz: Quiz) : ViewModel() {
    val wish: StateFlow<LanguageWish> = quiz.wish.stateIn(viewModelScope, SharingStarted.Eagerly, quiz.wishNow)
    /** The phone's running time, which no answer of the server and no change of the clock can move. */
    internal val time: () -> Long = SystemClock::elapsedRealtime
    internal var demo by mutableStateOf<QuizDemo?>(null)
        private set
    /** Of the demo that was played to its end. */
    internal var played by mutableStateOf<QuizDemo?>(null)
        private set
    private var work: Job? = null

    fun start() {
        stop()
        played = null
        demo = QuizDemo.start(time(), quiz.state.value.device)
        work = viewModelScope.launch {
            while (true) {
                val wakes = demo?.wakes ?: break
                // In short steps, so that a phone that was away catches up at once.
                delay((wakes - time()).coerceIn(0, 250))
                val now = demo?.pass(time()) ?: break
                if (now.isOver) { played = now; demo = null } else demo = now
            }
        }
    }

    fun stop() {
        work?.cancel()
        demo = null
    }

    fun choose(index: Int, option: String) { demo = demo?.choose(index, option, time()) }
}

/** What the demo is, a short countdown, the three questions on the round's own page, and the answers. */
@Composable
internal fun DemoScreen(onBack: () -> Unit, model: DemoModel = hiltViewModel()) {
    val wish by model.wish.collectAsStateWithLifecycle()
    val languages = remember { allowed(QuizDemo.LANGUAGES) }
    val demo = model.demo
    val played = model.played
    when {
        demo != null -> {
            WholeWindow()
            val view = LocalView.current
            DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
            // Nothing is lost by leaving, so nothing is asked.
            BackHandler { model.stop() }
            DemoPlay(demo.state, wish.of(languages), model.time, model::stop, model::choose)
        }
        played != null -> DauraScreen("Demo", onBack) { padding -> DemoResult(padding, played.results, played.device, wish.of(languages), model::start, onBack) }
        else -> DauraScreen("Demo", onBack) { padding -> DemoIntro(padding, languages, wish, model.quiz::speak, model::start) }
    }
}

@Composable
internal fun DemoIntro(padding: PaddingValues, languages: List<SalahLanguage>, wish: LanguageWish, onSpeak: (SalahLanguage) -> Unit, onStart: () -> Unit) = Page(padding, end = { MainButton("Start", onClick = onStart) }) {
    HeroCard {
        Text("Try the quiz", Modifier.fillMaxWidth().semantics { heading() }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("${count(QuizDemo.items.size, "practice question")}, ${QuizDemo.ANSWER / 1000} seconds each. Nothing is saved.", Modifier.fillMaxWidth().padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
    DauraCard(padding = 18.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Point("It plays like the real quiz")
            Point("You can change your answer until time is up")
            Point("The right answers come at the end")
            Point("These questions are never in the real quiz")
            Point("No points and no places", isGiven = false)
        }
    }
    LanguageCard(languages, wish, onSpeak)
}

@Composable
internal fun DemoPlay(state: LiveState, language: SalahLanguage, time: () -> Long, onLeave: () -> Unit, onChoose: (Int, String) -> Unit) {
    val question = state.question
    when {
        state.stage == LiveState.Stage.Question && question != null -> QuestionPage(state, question, language, time, onLeave, onChoose, isDemo = true)
        state.stage == LiveState.Stage.Waiting -> DemoCountdown(state.startsAt, time, onLeave)
        else -> LoadingState("One moment…")
    }
}

/** A few seconds to get ready, in the look of the waiting room. */
@Composable
private fun DemoCountdown(startsAt: Long, time: () -> Long, onLeave: () -> Unit) {
    val now = rememberQuizNow(time)
    val still = rememberStill()
    val smooth = remember { mutableLongStateOf(time()) }
    // With the animations off the ring goes down by whole seconds.
    LaunchedEffect(still) { while (!still) withFrameMillis { smooth.longValue = time() } }
    val seconds = ((startsAt - now.value).coerceAtLeast(0) + 999) / 1000
    WhiteStatusBar()
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(Modifier.fillMaxSize().background(Color(0xFF1A4731)).safeDrawingPadding().padding(16.dp).semantics { paneTitle = "Demo" }, Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(20.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Text("The demo starts in", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                ProgressRing(((startsAt - if (still) now.value else smooth.longValue).toFloat() / QuizDemo.LEAD).coerceIn(0f, 1f), Gold, Modifier.sizeIn(minWidth = 220.dp, minHeight = 220.dp), 10.dp) {
                    Text(
                        if (seconds > 0) "$seconds" else "Now", Modifier.padding(24.dp).semantics { contentDescription = "Starts in ${count(seconds.toInt(), "second")}"; liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold,
                    )
                }
                Text("${count(QuizDemo.items.size, "question")}, ${QuizDemo.ANSWER / 1000} seconds each", style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.88f), textAlign = TextAlign.Center)
            }
            OutlinedButton(
                onLeave, Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(min = 52.dp), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
            ) { Text("Leave", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
internal fun DemoResult(padding: PaddingValues, results: QuizResults, device: String, language: SalahLanguage, onAgain: () -> Unit, onDone: () -> Unit) = ReviewPage(
    padding, results, device, null, language,
    head = {
        HeroCard {
            Text(
                "${results.me?.right ?: 0} of ${results.questions} right", Modifier.fillMaxWidth().semantics { heading(); liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            )
            Text("This was a demo. Nothing was saved.", Modifier.fillMaxWidth().padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        }
    },
    foot = {
        Column(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp)) {
            MainButton("Done", onClick = onDone)
            SecondButton("Play again", onClick = onAgain)
        }
    },
) {}
