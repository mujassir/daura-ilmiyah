package com.mujassir.daura.feature.quiz

import android.content.Context
import android.os.SystemClock
import android.provider.Settings.Global
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.setting
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The server's time. It is counted from the server's last answer with the phone's running time, which goes on when somebody
 * sets the clock or the zone. After a restart, until the server answers again, it is the phone's clock with what that was
 * wrong by before.
 */
@Singleton
class QuizClock internal constructor(private val settings: AppSettings, private val elapsed: () -> Long, private val wall: () -> Long, private val boot: () -> Int) {
    @Inject constructor(settings: AppSettings, @ApplicationContext context: Context) :
        this(settings, SystemClock::elapsedRealtime, System::currentTimeMillis, { Global.getInt(context.contentResolver, Global.BOOT_COUNT, 0) })

    private var heardAt = Long.MIN_VALUE
    /** The shortest way there and back so far in this live round. Half of it is how old even the quickest message was. */
    @Volatile private var trip: Long? = null
    private val isSameBoot get() = settings.has(BOOT) && settings[BOOT] == boot()

    @Synchronized fun heard(serverTime: Long) {
        val at = elapsed()
        val ahead = serverTime - at
        // The message that was the shortest on its way tells the time best. A clearly different time is a new one.
        val old = settings[AHEAD]
        val isNew = !isSameBoot || heardAt == Long.MIN_VALUE || at - heardAt > FRESH || ahead > old || old - ahead > STEP
        if (!isNew) return
        heardAt = at
        settings[AHEAD] = ahead
        settings[BOOT] = boot()
        settings[SKEW] = serverTime - wall()
    }

    /** Every message is late by its way here, so on a slow connection the server's time would be late too. One slow moment does not count: only the shortest [time] does. */
    @Synchronized fun travelled(time: Long) { trip = time.coerceIn(0, LONGEST).let { minOf(trip ?: it, it) } }
    /** Another connection may be quicker or slower. */
    @Synchronized fun forgetTrips() { trip = null }

    fun now(): Long = if (isSameBoot) settings[AHEAD] + (trip ?: 0) / 2 + elapsed() else wall() + settings[SKEW]

    /** The phone's running time at that moment, for an alarm that a change of the clock does not move. */
    fun elapsedAt(at: Long): Long = at - now() + elapsed()

    /** Somebody, or the network, set the phone's clock. What it was wrong by before a restart no longer holds. */
    fun clockSet() { settings[SKEW] = if (isSameBoot) now() - wall() else 0 }

    private companion object {
        const val FRESH = 10 * 60_000L
        const val STEP = 2_000L
        const val LONGEST = 5_000L
        val AHEAD = setting("quiz.clock.ahead", 0L)
        val BOOT = setting("quiz.clock.boot", 0)
        val SKEW = setting("quiz.clock.skew", 0L)
    }
}
