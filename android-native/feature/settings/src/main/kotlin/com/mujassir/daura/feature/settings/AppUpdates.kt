package com.mujassir.daura.feature.settings

import android.app.Activity
import android.content.Context
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.ActivityResult
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.mujassir.daura.core.data.AppStart
import com.mujassir.daura.core.data.db.AppScope
import dagger.Binds
import dagger.Lazy
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** A newer version on Google Play. Play tells its [version] code only, not its name. [isInApp]: it can be downloaded without leaving the app. */
data class AppUpdate(val version: Int, val stage: Stage, val isInApp: Boolean = true) {
    enum class Stage { Available, Downloading, Ready }

    /** Offered once for each version. [asked] is the version offered last. */
    fun isOffered(asked: Int) = stage == Stage.Available && isInApp && version > asked

    companion object {
        /** Null when there is nothing to update. */
        internal fun of(version: Int, availability: Int, status: Int, isInApp: Boolean): AppUpdate? = when (status) {
            InstallStatus.DOWNLOADED -> AppUpdate(version, Stage.Ready)
            InstallStatus.PENDING, InstallStatus.DOWNLOADING, InstallStatus.INSTALLING -> AppUpdate(version, Stage.Downloading)
            else -> if (availability == UpdateAvailability.UPDATE_AVAILABLE) AppUpdate(version, Stage.Available, isInApp) else null
        }
    }
}

/**
 * Updates from Google Play that download while the app is used, and are installed when the user restarts it.
 * An app that did not come from Google Play, such as a debug build, never has one.
 */
@Singleton
class AppUpdates @Inject constructor(private val play: Lazy<AppUpdateManager>, @AppScope private val scope: CoroutineScope) : AppStart {
    private val _update = MutableStateFlow<AppUpdate?>(null)
    val update: StateFlow<AppUpdate?> = _update

    /** Play finishes or drops a download on its own. */
    private val listener = InstallStateUpdatedListener {
        // Told again and again while it downloads.
        if (it.installStatus() != InstallStatus.DOWNLOADING || _update.value?.stage != AppUpdate.Stage.Downloading) check()
    }
    private var isListening = false

    override fun onForeground() = check()

    fun check() { scope.launch { read() } }

    /** Not from Google Play, or no answer: then nothing is known of an update. */
    private suspend fun read(): AppUpdateInfo? = orNull {
        val manager = play.get()
        synchronized(this) { if (!isListening) { manager.registerListener(listener); isListening = true } }
        manager.appUpdateInfo.await()
    }.also { info ->
        // What is known already stays when Play cannot be asked, as without internet.
        if (info != null) _update.value = AppUpdate.of(info.availableVersionCode(), info.updateAvailability(), info.installStatus(), info.isUpdateTypeAllowed(FLEXIBLE))
    }

    /** Google Play asks the user, and downloads it if they agree. False when it could not ask. */
    suspend fun start(activity: Activity): Boolean {
        val info = read() ?: return false
        if (_update.value?.stage != AppUpdate.Stage.Available || !info.isUpdateTypeAllowed(FLEXIBLE)) return false
        val answer = orNull { play.get().startUpdateFlow(info, activity, FLEXIBLE).await() }
        return answer != null && answer != ActivityResult.RESULT_IN_APP_UPDATE_FAILED
    }

    /** Installs what was downloaded. The app closes and opens again. */
    fun restart() { scope.launch { if (orNull { play.get().completeUpdate().await(); true } == null) read() } }

    private suspend fun <T> orNull(work: suspend () -> T): T? =
        try { work() } catch (error: CancellationException) { throw error } catch (_: Exception) { null }

    private companion object { val FLEXIBLE: AppUpdateOptions = AppUpdateOptions.defaultOptions(AppUpdateType.FLEXIBLE) }
}

@Module
@InstallIn(SingletonComponent::class)
internal interface AppUpdatesModule {
    @Binds @IntoSet fun updates(it: AppUpdates): AppStart

    companion object {
        @Provides @Singleton fun play(@ApplicationContext context: Context): AppUpdateManager = AppUpdateManagerFactory.create(context)
    }
}
