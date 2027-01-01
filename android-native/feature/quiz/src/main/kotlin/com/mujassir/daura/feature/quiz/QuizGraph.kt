package com.mujassir.daura.feature.quiz

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.mujassir.daura.core.data.AppStart
import com.mujassir.daura.core.design.QuizParts
import com.mujassir.daura.core.design.Routes
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Inject
import kotlinx.serialization.Serializable

@Serializable internal data class RegisterForQuiz(val round: String)
/** Enrolling with a name only, or changing that name. */
@Serializable internal data class EnrollByName(val round: String)
/** [isStep]: the last of the three steps of registering. */
@Serializable internal data class QuizReminding(val round: String, val isStep: Boolean = false)
@Serializable internal data class PlayQuiz(val round: String)
/** [isEarlier]: opened from the list of quizzes. */
@Serializable internal data class QuizResult(val round: String, val isEarlier: Boolean = false)
@Serializable internal data class QuizReview(val round: String)
@Serializable internal data object QuizRules
@Serializable internal data class ShowCertificate(val round: String)
@Serializable internal data object MyQuizzes
@Serializable internal data object PlayDemo

fun NavGraphBuilder.quizGraph(nav: NavController) {
    val back: () -> Unit = { nav.popBackStack() }
    val open: (Any) -> Unit = { nav.navigate(it) { launchSingleTop = true } }
    composable<Routes.Quiz> { ForGrownUps(back) { QuizScreen(back, open) } }
    composable<RegisterForQuiz> { entry ->
        val round = entry.toRoute<RegisterForQuiz>().round
        ForGrownUps(back) {
            RegisterScreen(round, back, onJustPlay = { nav.navigate(EnrollByName(round)) { popUpTo<RegisterForQuiz> { inclusive = true } } }) {
                nav.navigate(QuizReminding(round, isStep = true)) { popUpTo<RegisterForQuiz> { inclusive = true } }
            }
        }
    }
    composable<EnrollByName> { entry ->
        val round = entry.toRoute<EnrollByName>().round
        ForGrownUps(back) { NameScreen(round, back) { nav.navigate(QuizReminding(round)) { popUpTo<EnrollByName> { inclusive = true } } } }
    }
    composable<QuizReminding> { entry -> entry.toRoute<QuizReminding>().let { ForGrownUps(back) { RemindersScreen(it.round, it.isStep, back) } } }
    composable<PlayQuiz> { entry ->
        val round = entry.toRoute<PlayQuiz>().round
        ForGrownUps(back) {
            LiveScreen(round, back, onNext = { nav.navigate(Routes.Quiz) { popUpTo<PlayQuiz> { inclusive = true }; launchSingleTop = true } }) {
                nav.navigate(QuizResult(round)) { popUpTo<PlayQuiz> { inclusive = true } }
            }
        }
    }
    composable<QuizResult> { entry -> ForGrownUps(back) { entry.toRoute<QuizResult>().let { ResultsScreen(it.round, back, open, isEarlier = it.isEarlier) } } }
    composable<QuizReview> { entry -> ForGrownUps(back) { ReviewScreen(entry.toRoute<QuizReview>().round, back, open) } }
    composable<ShowCertificate> { entry -> ForGrownUps(back) { CertificateScreen(entry.toRoute<ShowCertificate>().round, back) } }
    composable<MyQuizzes> { ForGrownUps(back) { MyQuizzesScreen(back, open) } }
    composable<QuizRules> { ForGrownUps(back) { RulesScreen(back) } }
    composable<PlayDemo> { ForGrownUps(back) { DemoScreen(back) } }
}

/** Nothing of the quiz shows to a child, however it was opened. */
@Composable
private fun ForGrownUps(back: () -> Unit, model: QuizModel = hiltViewModel(), content: @Composable () -> Unit) {
    val hidden by model.isHidden.collectAsStateWithLifecycle()
    when (hidden) {
        true -> LaunchedEffect(Unit) { back() }
        false -> content()
        null -> {}
    }
}

internal class Parts @Inject constructor() : QuizParts {
    @Composable override fun Card(modifier: Modifier, onOpen: (Any) -> Unit) = LearnCard(modifier, onOpen)
}

@Module
@InstallIn(SingletonComponent::class)
internal interface QuizModule {
    @Binds @IntoSet fun quiz(it: Quiz): AppStart
    @Binds @IntoSet fun live(it: LiveQuiz): AppStart
    @Binds fun parts(it: Parts): QuizParts

    companion object { @Provides fun address(): QuizAddress = QuizAddress.built }
}
