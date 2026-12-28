package com.mujassir.daura.feature.quiz

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mujassir.daura.core.data.db.AppScope
import com.mujassir.daura.core.data.json.DauraJson
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.setting
import com.mujassir.daura.core.design.Links
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/** What the player wants to be reminded of. */
@Serializable
data class ReminderChoices(val hour: Boolean = false, val ten: Boolean = true, val joining: Boolean = true, val sound: Boolean = true) {
    val any get() = hour || ten || joining
}

/** The round that the reminders are for, as the server last had it. */
@Serializable
data class RemindedRound(val id: String, val title: String, val startsAt: Long, val joinOpensAt: Long) {
    /** The moments chosen, in order, by the server's time. */
    fun moments(choices: ReminderChoices): List<Long> = listOfNotNull(
        (startsAt - HOUR).takeIf { choices.hour }, (startsAt - 10 * MINUTE).takeIf { choices.ten }, joinOpensAt.takeIf { choices.joining },
    ).distinct().sorted()

    companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}

/**
 * The reminders of one round. As with the Salah alert only the next one is ever planned, exactly where Android allows that,
 * and when it goes off the one after it is. They are counted by the server's time ([QuizClock]).
 */
@Singleton
class QuizReminders @Inject constructor(@ApplicationContext private val context: Context, private val settings: AppSettings, private val clock: QuizClock, @AppScope private val scope: CoroutineScope) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val lock = Mutex()

    private val _round = MutableStateFlow(settings[ROUND].takeIf { it.isNotEmpty() }?.let { runCatching { DauraJson.decodeFromString<RemindedRound>(it) }.getOrNull() })
    /** null: there are none. */
    val round: StateFlow<RemindedRound?> = _round
    private val _choices = MutableStateFlow(runCatching { DauraJson.decodeFromString<ReminderChoices>(settings[CHOICES]) }.getOrDefault(ReminderChoices()))
    val choices: StateFlow<ReminderChoices> = _choices

    /** Android may show them: the permission (from Android 13), the app's switch and the channel's own. */
    val allowed: Boolean get() = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
        notifications.areNotificationsEnabled() && notifications.getNotificationChannel(channel(choices.value))?.importance != NotificationManager.IMPORTANCE_NONE
    val exact: Boolean get() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    /** The player chose. Without any moment there are no reminders for the round. */
    suspend fun set(round: RemindedRound, choices: ReminderChoices) {
        lock.withLock {
            _choices.value = choices
            settings[CHOICES] = DauraJson.encodeToString(choices)
            keep(round.takeIf { choices.any })
        }
        renew()
    }

    /**
     * After every answer of the server: they move with their round, go when it is over, cancelled or the quiz is off, and
     * start for a new round by themselves if the player is registered for it.
     */
    suspend fun follow(next: QuizNext?) {
        next ?: return
        val now = clock.now()
        val round = next.round?.takeIf { next.on && it.phase(now) <= QuizPhase.Joining }?.let { RemindedRound(it.id, next.title.ifBlank { QuizCard.TITLE }, it.startsAt, it.joinOpensAt) }
        val following = next.following?.takeIf { next.on }?.let { RemindedRound(it.id, next.title.ifBlank { QuizCard.TITLE }, it.startsAt, it.startsAt - (next.round?.let { round -> round.startsAt - round.joinOpensAt } ?: RemindedRound.MINUTE)) }
        lock.withLock {
            val old = _round.value
            keep(
                when {
                    old != null && old.id == round?.id -> round
                    old != null && old.id == following?.id -> following
                    // The last choice was none at all.
                    !choices.value.any -> null
                    round != null && next.me?.registered == true -> round
                    following != null && next.me?.followingRegistered == true -> following
                    else -> null
                },
            )
        }
        renew()
    }

    /** [id]: only if they are for that round. */
    suspend fun clear(id: String? = null) {
        lock.withLock { if (id == null || _round.value?.id == id) keep(null) }
        renew()
    }

    private fun keep(round: RemindedRound?) {
        val old = _round.value
        if (round == old) return
        _round.value = round
        if (round == null) { settings.remove(ROUND); settings.remove(SHOWN) } else {
            settings[ROUND] = DauraJson.encodeToString(round)
            // Nothing is made up for that was over when they were set, or when the round moved.
            if (round.id != old?.id || round.startsAt != old.startsAt || round.joinOpensAt != old.joinOpensAt) settings[SHOWN] = clock.now()
        }
        // What shows is about another time now.
        if (old != null) notifications.cancel(NOTIFICATION)
    }

    /** Shows the reminder that is due, if there is one, and plans the next. */
    suspend fun renew() = lock.withLock {
        val now = clock.now()
        val round = _round.value
        val moments = round?.moments(choices.value).orEmpty()
        // Where Android is not exact, a little early is better than too late to join.
        val early = if (exact) 0 else EARLY
        val due = moments.lastOrNull { it - early <= now && it > settings[SHOWN] }
        if (round != null && due != null) {
            settings[SHOWN] = maxOf(now, due)
            // Too late to join, it would only disappoint: the phone was off.
            if (now < round.startsAt) show(round, now)
        }
        val next = moments.firstOrNull { it > maxOf(now, due ?: 0) }
        if (next == null) alarms.cancel(intent()) else plan(next)
        if (round == null) runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK) } else watch()
    }

    /** The player is in: nothing is left to say. */
    fun joined() = notifications.cancel(NOTIFICATION)

    @SuppressLint("MissingPermission") // The right to exact alarms can go between the question and the call.
    private fun plan(at: Long) {
        try {
            if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, clock.elapsedAt(at), intent()) else approach(at)
        } catch (_: SecurityException) {
            approach(at)
        }
    }

    /**
     * Android may keep such an alarm for three quarters of the time until it, at most an hour: ten minutes before the start
     * could be long after it. So the app is woken so early that it is in time even then, and plans again from there.
     */
    private fun approach(at: Long) {
        val left = at - clock.now()
        alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, clock.elapsedAt(at - minOf(left * 3 / 7, RemindedRound.HOUR)), intent())
    }

    private fun intent() = PendingIntent.getBroadcast(context, 0, Intent(context, QuizAlarmReceiver::class.java).setAction(QuizAlarmReceiver.DUE), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun channel(choices: ReminderChoices) = if (choices.sound) CHANNEL else SILENT
    private fun makeChannels() = notifications.createNotificationChannels(
        listOf(
            NotificationChannel(CHANNEL, "Live quiz", NotificationManager.IMPORTANCE_HIGH).apply { description = "Before the live quiz starts" },
            NotificationChannel(SILENT, "Live quiz, silent", NotificationManager.IMPORTANCE_LOW).apply { description = "The same without a sound" },
        ),
    )

    private fun show(round: RemindedRound, now: Long) {
        if (!allowed) return
        makeChannels()
        val times = QuizTimes.of(context, clock)
        val isOpen = now >= round.joinOpensAt
        val text = if (isOpen) "Join now. Nobody can join after it starts at ${times.time(round.startsAt)}."
            else "It starts at ${times.time(round.startsAt)}. Joining opens at ${times.time(round.joinOpensAt)}."
        notifications.notify(
            NOTIFICATION,
            NotificationCompat.Builder(context, channel(choices.value)).setSmallIcon(R.drawable.ic_quiz_reminder).setColor(GREEN).setCategory(NotificationCompat.CATEGORY_REMINDER)
                // The time that is left, not the time that was chosen: Android may have kept it for some minutes.
                .setContentTitle(if (isOpen) "${round.title}: joining is open" else "${round.title} starts ${times.within(round.startsAt - now)}")
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true).setTimeoutAfter(round.startsAt - now)
                .setContentIntent(PendingIntent.getActivity(context, 0, Intent(Intent.ACTION_VIEW, Uri.parse(Links.to(Links.QUIZ))).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE))
                .build(),
        )
    }

    /** Once a day: in case an alarm was lost, as Android removes them with the right to exact ones, or the round has moved. */
    private fun watch() {
        runCatching {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<QuizWorker>(1, TimeUnit.DAYS).build())
        }.onFailure { Log.w("Daura", "The daily check of the quiz could not be planned", it) }
    }

    companion object {
        const val CHANNEL = "quiz"
        const val SILENT = "quiz-silent"
        internal const val NOTIFICATION = 6
        internal const val EARLY = 2 * RemindedRound.MINUTE
        private const val GREEN = 0xFF1F6438.toInt()
        private const val WORK = "quiz-reminders"
        private val ROUND = setting("quiz.reminders.round", "")
        private val CHOICES = setting("quiz.reminders.choices", "{}")
        /** Those up to this time were shown, or are too old to be. */
        private val SHOWN = setting("quiz.reminders.shown", 0L)
    }
}

/** The alarm, and everything that makes the plan out of date: a restart, an update, a new time, zone or alarm right. */
@AndroidEntryPoint
class QuizAlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var reminders: QuizReminders
    @Inject lateinit var clock: QuizClock
    @Inject @AppScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        scope.launch {
            try {
                if (intent.action == Intent.ACTION_TIME_CHANGED) clock.clockSet()
                reminders.renew()
            } finally {
                pending.finish()
            }
        }
    }

    companion object { const val DUE = "com.mujassir.daura.QUIZ_DUE" }
}

class QuizWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Access {
        fun liveQuiz(): Quiz
        fun quizReminders(): QuizReminders
    }

    override suspend fun doWork(): Result {
        val access = EntryPointAccessors.fromApplication(applicationContext, Access::class.java)
        // Moves them if the round has moved. Without a connection they stay as they are.
        runCatching { access.liveQuiz().refresh() }
        access.quizReminders().renew()
        return Result.success()
    }
}
