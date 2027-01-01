package com.mujassir.daura.feature.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mujassir.daura.core.data.AppStart
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.FeatureRow
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Counts the days on which the app was used, on this phone only. Settings has "Rate Daura" from the third. */
@Singleton
class RateApp @Inject constructor(private val settings: AppSettings) : AppStart {
    val isShown: Flow<Boolean> = settings.flow(Settings.rateDays).map(::isEnough)
    val isShownNow get() = isEnough(settings[Settings.rateDays])

    override fun onForeground() = used(LocalDate.now())

    internal fun used(day: LocalDate) {
        val kept = settings[Settings.rateDays]
        if (!isEnough(kept) && day.toString() !in days(kept)) settings[Settings.rateDays] = (days(kept) + day.toString()).joinToString(",")
    }

    private fun days(kept: String) = kept.split(",").filter { it.isNotEmpty() }
    private fun isEnough(kept: String) = days(kept).size >= DAYS

    private companion object { const val DAYS = 3 }
}

@Module
@InstallIn(SingletonComponent::class)
internal interface RateAppModule {
    @Binds @IntoSet fun rate(it: RateApp): AppStart
}

/** Opens the store page, not Google's own prompt: that one may show nothing when it is tapped. */
@Composable
internal fun RateRow(onClick: () -> Unit) = FeatureRow("Rate Daura", Icons.Rounded.Star, Daura.colors.goldDeep, onClick = onClick) {
    Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Opens Google Play", Modifier.size(20.dp), tint = Daura.colors.muted)
}

/** The Play app, or the web page on a phone without it. */
internal fun openListing(context: Context, id: String = context.packageName.removeSuffix(".debug")) {
    for (address in listOf("market://details?id=$id", "https://play.google.com/store/apps/details?id=$id")) {
        try { return context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address))) } catch (_: ActivityNotFoundException) { }
    }
}
