package com.mujassir.daura.feature.quran

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.mujassir.daura.core.design.Routes

/** [onShowQuran] shows the Qur'an tab with its lists, from the reader that is open in any tab. */
fun NavGraphBuilder.quranGraph(nav: NavController, onShowQuran: () -> Unit) {
    composable<Routes.Quran> { QuranScreen(nav) }
    composable<Routes.FlowingReader> { FlowingReader(nav, onShowQuran = onShowQuran) }
    composable<Routes.Mushaf> { MushafReader(nav) }
    composable<Routes.FindAyah> { FindAyahScreen(nav) }
    composable<Routes.OfflineRecitations> { OfflineRecitationsScreen(nav) }
    composable<Routes.TajweedColours> { TajweedColoursScreen({ nav.popBackStack() }) }
    composable<Downloads> { DownloadsScreen(nav) }
}
