package com.mujassir.daura.feature.practice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.mujassir.daura.core.audio.DrillEar
import com.mujassir.daura.core.audio.HifzDrillPlan
import com.mujassir.daura.core.audio.HifzDrills
import com.mujassir.daura.core.audio.mic.ReciteSession
import com.mujassir.daura.core.data.db.AppScope
import com.mujassir.daura.core.data.lessons.QuranPractice
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.reciteengine.Follower
import com.mujassir.daura.recitemodel.RecitationChecker
import com.mujassir.daura.recitemodel.ReciteModel
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Hears the listener in the silences of a Hifz drill, on the phone's own microphone and never the car's. What it hears is only
 * written down ([DrillLog]). The microphone stays open for the whole drill, as Android opens none for an app that is not on the
 * screen; what it hears while the reciter recites is thrown away. Everything on the main thread.
 */
@Singleton
class DrillEars @Inject constructor(
    @ApplicationContext private val context: Context, private val session: ReciteSession, private val checker: RecitationChecker, private val model: ReciteModel,
    private val settings: AppSettings, private val log: DrillLog, @AppScope private val app: CoroutineScope,
) : DrillEar {
    private var isOpen = false
    private var turn: Job? = null
    /** An app that may not listen gets silence, and no error: not one sample differs from zero. */
    override var isHearing = false
        private set

    /** Everything was allowed and downloaded on the phone: nobody can answer a question while driving. */
    val isReady get() = model.state.value.ready && session.isAllowed

    override fun begin(drill: HifzDrillPlan) = log.begin(drill)

    override suspend fun open() {
        if (isOpen || !settings[HifzDrills.listens] || !isReady) return
        if (!DrillListening.start(context)) return
        try {
            session.keeps = false
            session.start(besidePlayer = true)
            isOpen = true
        } catch (reason: CancellationException) {
            close()
            throw reason
        } catch (_: IOException) { close() }
    }

    override fun listen(drill: HifzDrillPlan, again: Boolean) {
        rest()
        if (!isOpen) return
        if (!again) log.nextTurn()
        turn = app.launch(Dispatchers.Main) {
            try {
                val sounds = checker.surah(drill.surah).only(listOf(drill.ayah))
                val id = checker.begin(sounds, keepGoing = true)
                // The reciter's last word may still be on its way out of the car's speakers.
                delay(600)
                session.forget()
                val checks = Checks(CheckMode.of(settings[PracticeSettings.mode(QuranPractice.Hifz)]), settings)
                while (true) {
                    val piece = session.take()
                    if (piece == null) { delay(50); continue }
                    isHearing = piece.any { it.toInt() != 0 }
                    val answer = checker.feed(piece, id) ?: return@launch
                    if (answer.words.isNotEmpty()) log.heard(answer.words.associate { it.index to checks.judge(it).level }, sounds.ayat.first().size, drill)
                    if (answer.state == Follower.State.Finished) return@launch
                }
            } catch (reason: CancellationException) {
                throw reason
            } catch (_: Exception) {} // the drill goes on without it
        }
    }

    override fun rest() { turn?.cancel(); turn = null }

    override fun close() {
        rest()
        isOpen = false
        isHearing = false
        session.stop()
        DrillListening.stop(context)
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal interface DrillModule { @Binds fun ear(ears: DrillEars): DrillEar }

/**
 * Lets the microphone go on with the phone locked, and says so in a notification. Android starts it only while the app is on the
 * phone's screen: a drill that the car starts by itself goes on without listening.
 */
class DrillListening : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val began = try {
            ServiceCompat.startForeground(this, NOTICE, notice(), if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
            true
        } catch (_: SecurityException) { false } catch (_: IllegalStateException) { false }
        if (!began) stopSelf()
        asked?.complete(began)
        return START_NOT_STICKY
    }

    private fun notice(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Hifz in the car", NotificationManager.IMPORTANCE_LOW))
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_hifz_listening).setContentTitle("Listening to your turns")
            .setContentText("Hifz in the Car is on. Your voice is not kept.").setContentIntent(open).setOngoing(true).build()
    }

    companion object {
        private const val CHANNEL = "hifz-car"
        private const val NOTICE = 4200
        private var asked: CompletableDeferred<Boolean>? = null

        /** false: Android does not allow it now. Not as a foreground service from the start: one that may not begin would end the app. */
        internal suspend fun start(context: Context): Boolean {
            val answer = CompletableDeferred<Boolean>().also { asked = it }
            try { context.startService(Intent(context, DrillListening::class.java)) } catch (_: IllegalStateException) { return false } catch (_: SecurityException) { return false }
            return withTimeoutOrNull(3_000) { answer.await() } ?: false.also { stop(context) }
        }

        internal fun stop(context: Context) { context.stopService(Intent(context, DrillListening::class.java)) }
    }
}
