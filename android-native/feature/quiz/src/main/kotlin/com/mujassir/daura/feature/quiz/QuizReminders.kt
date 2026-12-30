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

/** A round to be reminded of, as the server last had it. */
@Serializable
data class RemindedRound(
    val id: String, val title: String, val startsAt: Long, val joinOpensAt: Long,
    /** Somebody who only plays asked for it. The server does not know, so it is not in the player's own rounds. */
    val isAsked: Boolean = false,
    /** The reminders up to this time were shown, or are too old to be. */
    val shown: Long = 0,
) {
    /** The moments chosen, in order, by the server's time. */
    fun moments(choices: ReminderChoices): List<Long> = listOfNotNull(
        (startsAt - HOUR).takeIf { choices.hour }, (startsAt - 10 * MINUTE).takeIf { choices.ten }, joinOpensAt.takeIf { choices.joining },
    ).distinct().sorted()

    companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}

/** A prize place on its way: the server plans to enrol the player at [at]. */
@Serializable
data class AwaitedPlace(val id: String, val title: String, val startsAt: Long, val at: Long)

/**
 * The reminders of the player's next rounds. As with the Salah alert only the next one is ever planned, exactly where Android allows that,
 * and when it goes off the one after it is. They are counted by the server's time ([QuizClock]).
 */
@Singleton
class QuizReminders @Inject constructor(@ApplicationContext private val context: Context, private val settings: AppSettings, private val clock: QuizClock, @AppScope private val scope: CoroutineScope) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val lock = Mutex()

    private val _rounds = MutableStateFlow(runCatching { DauraJson.decodeFromString<List<RemindedRound>>(settings[ROUNDS]) }.getOrDefault(emptyList()))
    /** The soonest first. */
    val rounds: StateFlow<List<RemindedRound>> = _rounds
    private val _choices = MutableStateFlow(runCatching { DauraJson.decodeFromString<ReminderChoices>(settings[CHOICES]) }.getOrDefault(ReminderChoices()))
    val choices: StateFlow<ReminderChoices> = _choices

    private val _awaited = MutableStateFlow(runCatching { DauraJson.decodeFromString<List<AwaitedPlace>>(settings[AWAITED]) }.getOrDefault(emptyList()))
    /** For each, Android is asked to say a little after its time that it is worth a look. */
    internal val awaited: StateFlow<List<AwaitedPlace>> = _awaited
    /** Registered while Android did not allow notifications yet. */
    private var untold: MyRound? = null

    /** Android may show them: the permission (from Android 13), the app's switch and the channel's own. */
    val allowed: Boolean get() = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
        notifications.areNotificationsEnabled() && notifications.getNotificationChannel(channel(choices.value))?.importance != NotificationManager.IMPORTANCE_NONE
    val exact: Boolean get() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    /** The player chose, for every quiz. Without any moment there are no reminders. */
    suspend fun set(round: RemindedRound, choices: ReminderChoices) {
        lock.withLock {
            _choices.value = choices
            settings[CHOICES] = DauraJson.encodeToString(choices)
            keep(if (choices.any) _rounds.value.filter { it.id != round.id } + round else emptyList())
        }
        renew()
        mayShow()
    }

    /** Says that the player is registered, or in the prize round at once. It never asks: without the permission it waits for [mayShow]. */
    fun registered(round: MyRound, title: String) {
        untold = round.copy(title = title).takeIf { !allowed }
        if (untold == null) tell(round.id, if (round.enrolled) IN else "You’re enrolled", title, round.startsAt)
    }
    /** Android was asked, by whichever screen. */
    fun mayShow() { untold?.let { registered(it, it.title) } }

    /** What is said of a round apart from its reminders. Each takes the place of the one before. */
    private fun tell(round: String, title: String, quiz: String?, startsAt: Long) {
        if (!allowed) return
        makeChannels()
        val text = if (quiz == null) "See if your prize place is confirmed." else "$quiz: ${QuizTimes.of(context, clock).dayAndTime(startsAt)}."
        notifications.notify(
            round, NEWS,
            NotificationCompat.Builder(context, channel(choices.value)).setSmallIcon(R.drawable.ic_quiz_reminder).setColor(GREEN).setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true).setTimeoutAfter((startsAt - clock.now()).coerceAtLeast(RemindedRound.MINUTE))
                .setContentIntent(open()).build(),
        )
    }
    private fun open() = PendingIntent.getActivity(context, 0, Intent(Intent.ACTION_VIEW, Uri.parse(Links.to(Links.QUIZ))).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
    private fun await(places: List<AwaitedPlace>) {
        if (places == _awaited.value) return
        _awaited.value = places
        if (places.isEmpty()) settings.remove(AWAITED) else settings[AWAITED] = DauraJson.encodeToString(places)
    }

    /**
     * After every answer of the server: the rounds the player is registered for, and no others, whichever is next. They move
     * with their round and go when it does. Of a round that somebody asked for without registering, only `round` tells.
     */
    suspend fun follow(next: QuizNext?) {
        next ?: return
        val now = clock.now()
        fun name(title: String) = title.ifBlank { QuizCard.TITLE }
        val mine = next.me?.rounds.orEmpty().filter { it.startsAt > now }.map { RemindedRound(it.id, name(it.title), it.startsAt, it.joinOpensAt) }
        lock.withLock {
            val asked = _rounds.value.filter { old -> old.isAsked && mine.none { it.id == old.id } }.mapNotNull { old ->
                val target = next.target(old.id)
                when {
                    target != null -> old.copy(title = next.name, startsAt = target.startsAt, joinOpensAt = target.joinOpensAt).takeIf { target.id != next.round?.id || next.round.phase(now) <= QuizPhase.Joining }
                    // An earlier quiz came before it. Otherwise it would be the next one now, if it were still planned.
                    else -> old.takeIf { next.round != null && next.round.startsAt < it.startsAt }
                }
            }
            keep(if (next.on && _choices.value.any) mine + asked else emptyList())
            // Prize places on their way, whatever the reminders are.
            val places = if (!next.on) emptyList() else next.me?.rounds.orEmpty().filter { it.startsAt > now }.mapNotNull { round ->
                val due = next.approval(round.id) ?: return@mapNotNull null
                AwaitedPlace(round.id, name(round.title), round.startsAt, due).takeIf { due + NEWS_WAIT > now || it in _awaited.value }
            }
            for (old in _awaited.value) if (places.none { it.id == old.id }) {
                val round = next.me?.of(old.id)?.takeIf { next.on && it.startsAt > now }
                // The app has read that it is there: this takes the place of what was planned.
                if (round?.enrolled == true) tell(round.id, IN, name(round.title), round.startsAt)
                // Cancelled or deleted, by the player or the organiser.
                else if (round == null) notifications.cancel(old.id, NEWS)
            }
            await(places)
        }
        renew()
    }

    /** [id]: only those for that round. */
    suspend fun clear(id: String? = null) {
        lock.withLock {
            keep(if (id == null) emptyList() else _rounds.value.filter { it.id != id })
            await(if (id == null) emptyList() else _awaited.value.filter { it.id != id })
            untold = untold?.takeIf { id != null && it.id != id }
            for (shown in notifications.activeNotifications) if (shown.id == NEWS && (id == null || shown.tag == id)) notifications.cancel(shown.tag, NEWS)
        }
        renew()
    }

    private fun keep(rounds: List<RemindedRound>) {
        val before = _rounds.value.associateBy { it.id }
        val after = rounds.sortedBy { it.startsAt }.take(MOST).map { round ->
            val old = before[round.id]
            // Nothing is made up for that was over when they were set, or when the round moved.
            round.copy(shown = if (old != null && old.startsAt == round.startsAt && old.joinOpensAt == round.joinOpensAt) old.shown else clock.now())
        }
        // What shows is about another time now.
        for (old in before.values) if (after.none { it.id == old.id && it.startsAt == old.startsAt && it.joinOpensAt == old.joinOpensAt && it.title == old.title }) notifications.cancel(old.id, NOTIFICATION)
        store(after)
    }
    private fun store(rounds: List<RemindedRound>) {
        if (rounds == _rounds.value) return
        _rounds.value = rounds
        if (rounds.isEmpty()) settings.remove(ROUNDS) else settings[ROUNDS] = DauraJson.encodeToString(rounds)
    }

    /** Shows the reminders that are due, if there are any, and plans the next. */
    suspend fun renew() = lock.withLock {
        val now = clock.now()
        // Where Android is not exact, a little early is better than too late to join.
        val early = if (exact) 0 else EARLY
        store(
            _rounds.value.map { round ->
                val due = round.moments(choices.value).lastOrNull { it - early <= now && it > round.shown } ?: return@map round
                // Too late to join, it would only disappoint: the phone was off.
                if (now < round.startsAt) show(round, now)
                round.copy(shown = maxOf(now, due))
            },
        )
        // The app cannot look while it is closed, and an admin may have taken the player out: so it promises nothing.
        val due = _awaited.value.filter { it.at + NEWS_WAIT <= now }
        for (place in due) if (now < place.startsAt) tell(place.id, place.title, null, place.startsAt)
        await(_awaited.value - due.toSet())
        val next = (_rounds.value.mapNotNull { round -> round.moments(choices.value).firstOrNull { it > maxOf(now, round.shown) } } + _awaited.value.map { it.at + NEWS_WAIT }).minOrNull()
        if (next == null) alarms.cancel(intent()) else plan(next)
        if (_rounds.value.isEmpty()) runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK) } else watch()
    }

    /** The player is in: nothing is left to say of that round. */
    fun joined(round: String) = notifications.cancel(round, NOTIFICATION)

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
        val text = if (isOpen) "Join now, to play every question. It starts at ${times.time(round.startsAt)}."
            else "It starts at ${times.time(round.startsAt)}. Joining opens at ${times.time(round.joinOpensAt)}."
        notifications.notify(
            round.id, NOTIFICATION,
            NotificationCompat.Builder(context, channel(choices.value)).setSmallIcon(R.drawable.ic_quiz_reminder).setColor(GREEN).setCategory(NotificationCompat.CATEGORY_REMINDER)
                // The time that is left, not the time that was chosen: Android may have kept it for some minutes.
                .setContentTitle(if (isOpen) "${round.title}: joining is open" else "${round.title} starts ${times.within(round.startsAt - now)}")
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true).setTimeoutAfter(round.startsAt - now)
                .setContentIntent(open()).build(),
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
        internal const val NEWS = 7
        /** After the time, for the server to have done it. */
        internal const val NEWS_WAIT = 5_000L
        private const val IN = "You’re in the prize round"
        internal const val EARLY = 2 * RemindedRound.MINUTE
        private const val GREEN = 0xFF1F6438.toInt()
        private const val WORK = "quiz-reminders"
        /** More than the next two quizzes would only take up alarms. */
        private const val MOST = 2
        private val ROUNDS = setting("quiz.reminders.rounds", "[]")
        private val CHOICES = setting("quiz.reminders.choices", "{}")
        private val AWAITED = setting("quiz.places.awaited", "[]")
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
