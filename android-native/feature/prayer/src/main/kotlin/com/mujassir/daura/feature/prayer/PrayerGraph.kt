package com.mujassir.daura.feature.prayer

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.mujassir.daura.core.design.Routes
import com.mujassir.daura.core.design.rememberSlots

fun NavGraphBuilder.prayerGraph(nav: NavController) {
    val back: () -> Unit = { nav.popBackStack() }
    composable<Routes.Prayer> { PrayerScreen(back, { nav.navigate(Routes.Qibla) }, { nav.navigate(Routes.Tracker) }, { nav.navigate(Routes.Tasbeeh) }, { nav.navigate(Routes.SalahAlert) { launchSingleTop = true } }) }
    composable<Routes.SalahAlert> { SalahAlertScreen(back) }
    composable<Routes.Tracker> { TrackerScreen(back) }
    composable<Routes.Tasbeeh> { TasbeehScreen(back) }
    composable<Routes.Qibla> { QiblaScreen(back) }
    composable<Routes.Learn> { LearnScreen({ nav.navigate(it) }) { rememberSlots().quiz().Card(Modifier.padding(top = 8.dp)) { nav.navigate(it) { launchSingleTop = true } } } }
    composable<Routes.Duas> { DuasScreen(back, it.toRoute<Routes.Duas>().query) }
    val open: (Any) -> Unit = { nav.navigate(it) { launchSingleTop = true } }
    composable<Routes.LearnDuas> { LearnDuasScreen(back, open) }
    composable<Routes.LearnDuaSet> { LearnDuaSetScreen(it.toRoute<Routes.LearnDuaSet>().set, back, open) }
    composable<Routes.LearnDua> { it.toRoute<Routes.LearnDua>().let { dua -> LearnDuaScreen(dua.id, dua.quranOnly, back) } }
    // The first screen of its tab.
    composable<Routes.LearnHadith> { LearnDuasScreen(null, open, hiltViewModel<LearnHadithModel>()) }
    composable<Routes.HadithSet> { LearnDuaSetScreen(it.toRoute<Routes.HadithSet>().set, back, open, hiltViewModel<LearnHadithModel>()) }
    composable<Routes.OneHadith> { LearnDuaScreen(it.toRoute<Routes.OneHadith>().id, false, back, hiltViewModel<LearnHadithModel>()) }
    composable<Routes.HadithBook> { HadithBookScreen(it.toRoute<Routes.HadithBook>().book, back, open) }
    composable<Routes.HadithChapter> { it.toRoute<Routes.HadithChapter>().let { spot -> HadithChapterScreen(spot.chapter, spot.hadith, back) } }
    composable<Routes.LearnSalah> { SalahScreen(back, open) { rememberSlots().quiz().Card(Modifier.padding(bottom = 12.dp), open) } }
    composable<Routes.SalahChapter> { SalahChapterScreen(it.toRoute<Routes.SalahChapter>().id, back, open) }
    composable<Routes.SalahLesson> { SalahLessonScreen(it.toRoute<Routes.SalahLesson>().id, back) }
}
