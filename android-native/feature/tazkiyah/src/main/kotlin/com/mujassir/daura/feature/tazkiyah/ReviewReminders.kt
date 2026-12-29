package com.mujassir.daura.feature.tazkiyah

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.mujassir.daura.core.data.AppStart
import com.mujassir.daura.core.data.db.AppScope
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.setting
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The reminders: one that comes back each day or week, and one on the day of the next review. Neither says what it is about.
 * Only the next is ever planned, as with the Salah alert. A few minutes late do no harm, so no exact alarm is asked for.
 */
@Singleton
class ReviewReminders @Inject constructor(
    @ApplicationContext private val context: Context, private val settings: AppSettings, private val store: TazkiyahStore, @AppScope private val scope: CoroutineScope,
) : AppStart {
    enum class Often(val title: String) { Off("Off"), Daily("Every day"), Weekly("Every Friday") }
    data class Choice(val often: Often = Often.Off, /** Minutes after midnight. */ val time: Int = 21 * 60)

    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val lock = Mutex()
    private val _choice = MutableStateFlow(Choice(Often.entries.firstOrNull { it.name == settings[OFTEN] } ?: Often.Off, settings[TIME]))
    val choice: StateFlow<Choice> = _choice

    /** Android may show them: the permission (from Android 13), the app's switch and the channel's own. */
    val allowed: Boolean get() = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
        notifications.areNotificationsEnabled() && notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    override fun onAppStart() {
        scope.launch {
            // Whoever never used it has nothing to plan, and the file stays closed.
            if (choice.value.often != Often.Off || settings[DUE] != 0L) renew()
            store.state.filter { it.isOpen }.map { it.record.plans.values.mapNotNull { plan -> plan.review }.sorted() }.distinctUntilChanged().drop(1).collect { renew() }
        }
    }

    fun choose(choice: Choice) {
        _choice.value = choice
        settings[OFTEN] = choice.often.name
        settings[TIME] = choice.time
        scope.launch { renew() }
    }

    /** Shows the reminder that is due, if there is one, and plans the next. */
    suspend fun renew(now: ZonedDateTime = ZonedDateTime.now()): Unit = lock.withLock {
        store.open()
        val due = settings[DUE]
        // After a long time switched off it is no longer worth it: the page itself says what is due.
        if (due != 0L && due <= now.toInstant().toEpochMilli() && now.toInstant().toEpochMilli() - due < LATE) show()
        val next = next(choice.value, store.state.value.record, now)
        if (next == null) { settings.remove(DUE); alarms.cancel(intent()); return@withLock }
        settings[DUE] = next.toInstant().toEpochMilli()
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), intent())
    }

    private fun intent() = PendingIntent.getBroadcast(context, 0, Intent(context, ReviewReceiver::class.java).setAction(ReviewReceiver.DUE), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun show() {
        if (!allowed) return
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Review", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "At the time you chose" })
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE) }
        notifications.notify(
            NOTIFICATION,
            NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_review_reminder).setColor(0xFF1F6438.toInt()).setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentTitle(TITLE).setContentText(TEXT).setAutoCancel(true).setContentIntent(open).build(),
        )
    }

    /** Everything written was deleted, and the reminder with it. */
    suspend fun clear() {
        choose(Choice())
        notifications.cancel(NOTIFICATION)
        renew()
    }

    companion object {
        const val TITLE = "Daura"
        const val TEXT = "Time for your review."
        const val CHANNEL = "review"
        internal const val NOTIFICATION = 5900
        private const val LATE = 12 * 60 * 60 * 1000L
        private val OFTEN = setting("tazkiyah.reminder", Often.Off.name)
        private val TIME = setting("tazkiyah.reminder.time", Choice().time)
        private val DUE = setting("tazkiyah.reminder.due", 0L)

        /** The next moment to remind at, after [now]. */
        fun next(choice: Choice, record: TazkiyahRecord, now: ZonedDateTime): ZonedDateTime? {
            val time = LocalTime.of(choice.time / 60, choice.time % 60)
            val first = now.toLocalDate().let { if (it.atTime(time).atZone(now.zone) > now) it else it.plusDays(1) }
            val regular = when (choice.often) {
                Often.Off -> null
                Often.Daily -> first
                Often.Weekly -> first.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY))
            }
            return listOfNotNull(regular, record.nextReview(first)).minOrNull()?.atTime(time)?.atZone(now.zone)
        }
    }
}

/** The time of a reminder has come, or Android dropped the plan: after a restart, an update, or a change of the clock. */
@AndroidEntryPoint
class ReviewReceiver : BroadcastReceiver() {
    @Inject lateinit var reminders: ReviewReminders
    @Inject @AppScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        scope.launch { try { reminders.renew() } finally { pending.finish() } }
    }

    companion object { const val DUE = "com.mujassir.daura.REVIEW_DUE" }
}

@Module
@InstallIn(SingletonComponent::class)
internal interface TazkiyahModule {
    @Binds @IntoSet fun store(it: TazkiyahStore): AppStart
    @Binds @IntoSet fun reminders(it: ReviewReminders): AppStart
}
