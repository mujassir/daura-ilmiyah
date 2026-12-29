package com.mujassir.daura.feature.tazkiyah

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.mujassir.daura.core.design.Routes
import kotlinx.serialization.Serializable

/** The pages that only this feature opens. */
internal object Pages {
    @Serializable data class Category(val id: String)
    @Serializable data object Levels
    @Serializable data class Level(val id: String)
    @Serializable data class Entry(val id: String)
    @Serializable data class Plan(val id: String)
    @Serializable data object Questions
    @Serializable data object Repentance
    @Serializable data object Deeds
    @Serializable data object Review
    @Serializable data object Settings
}

fun NavGraphBuilder.tazkiyahGraph(nav: NavController) {
    val back: () -> Unit = { nav.popBackStack() }
    val open: (Any) -> Unit = { nav.navigate(it) { launchSingleTop = true } }
    composable<Routes.Tazkiyah> { TazkiyahScreen(back, open) }
    composable<Pages.Category> { CategoryScreen(it.toRoute<Pages.Category>().id, back, open) }
    composable<Pages.Levels> { LevelsScreen(back, open) }
    composable<Pages.Level> { LevelScreen(it.toRoute<Pages.Level>().id, back, open) }
    composable<Pages.Entry> { EntryScreen(it.toRoute<Pages.Entry>().id, back, open) }
    composable<Pages.Plan> { PlanScreen(it.toRoute<Pages.Plan>().id, back) }
    composable<Pages.Questions> { QuestionsScreen(back, open) }
    composable<Pages.Repentance> { RepentanceScreen(back, open) }
    composable<Pages.Deeds> { DeedsScreen(back) }
    composable<Pages.Review> { ReviewScreen(back) }
    composable<Pages.Settings> { TazkiyahSettingsScreen(back) }
}
