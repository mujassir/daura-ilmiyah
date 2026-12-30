package com.mujassir.daura.feature.quiz

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen

/**
 * Enrolling with a name only: the name and the quiz language of someone who just plays.
 * [onDone]: enrolled for the first time; the reminders come next. Changing the name goes back instead.
 */
@Composable
internal fun NameScreen(round: String, onBack: () -> Unit, model: QuizModel = hiltViewModel(), onDone: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    // As it was when the page opened: saving must not turn the page into the other one.
    val isChange = remember { state.named[round] != null }
    // Somebody new who is signed in to Family finds that name, to change or to keep.
    var name by rememberSaveable { mutableStateOf(state.named[round] ?: state.name.ifBlank { model.parent.takeIf { state.token == null }?.name.orEmpty() }) }
    val wish by model.wish.collectAsStateWithLifecycle()
    val target = state.next?.target(round)
    val times = rememberTimes(model.quiz.clock)
    val idle = model.busy == null
    val save = {
        if (idle && name.isNotBlank()) model.run("name", if (isChange) onBack else onDone) {
            target?.let { model.quiz.agree(it.languages) }
            model.quiz.enroll(round, name)
        }
    }
    DauraScreen(if (isChange) "Change name" else "Enroll with name only", onBack) { padding ->
        Page(padding, end = { MainButton(if (isChange) "Save" else "Continue", enabled = idle && name.isNotBlank(), onClick = save) }) {
            BigTitle("Your name and language")
            if (target != null) Note("${times.coming(target.startsAt)} your time.")
            DauraCard {
                CardTitle("Your name in the quiz", Modifier.padding(bottom = 10.dp))
                NameField(name, idle, onDone = save) { name = it }
                Note("First name or nickname only. Other players see it if you are in the top three.", Modifier.padding(top = 8.dp))
                Problem(model.problem?.message)
            }
            if (target != null) LanguageCard(target.languages, wish, model.quiz::speak)
            DauraCard {
                CardTitle("You’re enrolling just to play", Modifier.padding(bottom = 10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Point("Every question, and your own report card")
                    Point("You cannot win a place", isGiven = false)
                    Note("Your name is sent to Daura now, so that the organisers see who is coming. Your answers are sent as you play.")
                }
            }
        }
    }
}
