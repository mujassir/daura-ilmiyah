package com.mujassir.daura.core.audio

import android.content.Intent
import android.os.IBinder
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * Keeps the recitation going with the app closed or the phone locked, and gives Android Auto its lists ([CarLibrary]), for which
 * the car may start it by itself. [RecitationPlayer] owns the player and the session.
 */
@OptIn(UnstableApi::class)
class RecitationService : MediaLibraryService() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    internal interface Parts { fun player(): RecitationPlayer }

    private val player by lazy { EntryPointAccessors.fromApplication(this, Parts::class.java).player() }

    override fun onCreate() {
        super.onCreate()
        current = this
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = player.sessionFor(isBrowsed)

    override fun onBind(intent: Intent?): IBinder? {
        if (intent?.action == BROWSER) isBrowsed = true
        return super.onBind(intent)
    }

    override fun onRebind(intent: Intent?) {
        if (intent?.action == BROWSER) isBrowsed = true
        super.onRebind(intent)
    }

    /** true: to be told when somebody comes again. */
    override fun onUnbind(intent: Intent?): Boolean {
        super.onUnbind(intent)
        if (intent?.action == BROWSER) { isBrowsed = false; player.carLeft() }
        return true
    }

    /** The app was swiped away: what is playing goes on, what is paused ends. */
    override fun onTaskRemoved(rootIntent: Intent?) { if (!isPlaybackOngoing) pauseAllPlayersAndStopSelf() }

    override fun onDestroy() {
        if (current === this) { current = null; isBrowsed = false }
        super.onDestroy()
    }

    /** All only on the main thread. */
    internal companion object {
        private const val BROWSER = "android.media.browse.MediaBrowserService"
        private var current: RecitationService? = null
        /** A car, or another app with lists, is connected. */
        var isBrowsed = false
            private set

        fun close(session: MediaSession) { current?.run { if (isSessionAdded(session)) removeSession(session); stopSelf() } }
    }
}
