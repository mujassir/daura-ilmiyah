package com.mujassir.daura.feature.prayer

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
import android.text.format.DateFormat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mujassir.daura.core.data.AppStart
import com.mujassir.daura.core.data.db.AppScope
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.place.PlaceStore
import com.mujassir.daura.core.data.prayer.PrayerDay
import com.mujassir.daura.core.data.prayer.PrayerKind
import com.mujassir.daura.core.data.prayer.PrayerLog
import com.mujassir.daura.core.data.prayer.PrayerMoment
import com.mujassir.daura.core.data.prayer.PrayerTimes
import com.mujassir.daura.core.data.prayer.SalahAlertPlan
import com.mujassir.daura.core.data.prayer.SalahAlertPlan.Alert
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import com.mujassir.daura.core.data.settings.setting
import com.mujassir.daura.core.design.Links
import dagger.Binds
import dagger.Module
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Salah alert, for the whole phone: at each salah time, at its iqamah or at both, with a bar that fills between the two.
 * All of a salah is one notification that changes, so nothing is said twice. Only the next alert is ever planned; when it
 * goes off, the one after it is. So they never run out, and nothing old is left after a change of place, time or zone.
 */
@Singleton
class Reminders @Inject constructor(
    @ApplicationContext private val context: Context, private val settings: AppSettings, private val places: PlaceStore,
    private val people: People, private val log: PrayerLog, @AppScope private val scope: CoroutineScope,
) : AppStart {
    data class State(
        /** Turned on, and Android lets them show. */
        val on: Boolean = false,
        /** Turned on here, and off in the phone's settings. */
        val blocked: Boolean = false,
        /** They arrive in the right minute. Otherwise Android may keep them a few minutes. */
        val exact: Boolean = true,
    )

    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val lock = Mutex()
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private val _plan = MutableStateFlow(SalahAlertPlan.load(settings))
    val plan: StateFlow<SalahAlertPlan> = _plan
    /** The bar as it was drawn last, so that it is not sent again unchanged. */
    private var drawn = ""

    /** Android may show them: the permission (from Android 13), the app's switch and the channel's own. */
    val allowed: Boolean get() = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
        notifications.areNotificationsEnabled() && notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    val exact: Boolean get() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    override fun onAppStart() {
        scope.launch {
            refresh()
            if (settings[Settings.azan]) watch()
            // Also plans as the app starts.
            places.place.filterNotNull().collect { renew() }
        }
    }

    /** The phone's settings may have changed meanwhile. */
    override fun onForeground() {
        places.zoneChanged()
        scope.launch { refresh(); renew() }
    }

    fun refresh() {
        val wanted = settings[Settings.azan]
        _state.value = State(on = wanted && allowed, blocked = wanted && !allowed, exact = exact)
    }

    /** Ask for the permission first. */
    fun turn(on: Boolean) {
        // Before the switch changes, as what is not saved yet follows from it.
        plan.value.save(settings)
        settings[Settings.azan] = on
        scope.launch {
            if (on) { makeChannel(); watch() } else WorkManager.getInstance(context).cancelUniqueWork(WORK)
            refresh()
            renew()
        }
    }

    /** The first time it is turned on, the screen with the iqamah times opens by itself. */
    val isNew: Boolean get() = !settings[SEEN]
    fun seen() { settings[SEEN] = true }

    fun change(edit: (SalahAlertPlan) -> SalahAlertPlan) {
        val before = _plan.value
        val new = _plan.updateAndGet(edit)
        if (new == before) return
        // Asked for again, so it may come back.
        if (new.progress && !before.progress) settings.remove(GONE)
        new.save(settings)
        scope.launch { renew() }
    }

    /**
     * Shows the alert that is due, if there is one, keeps the bar up to date, and plans the next. Called when an alarm goes
     * off, and whenever the plan may be out of date.
     */
    suspend fun renew(now: Instant = Instant.now()) = lock.withLock {
        if (!settings[Settings.azan]) {
            alarms.cancel(intent())
            alarms.cancel(tick())
            settings.remove(DUE)
            clearBar()
            return@withLock
        }
        val plan = plan.value
        val prayers = PrayerTimes.reminders(now, places.current())
        val alerts = plan.alerts(prayers)
        val running = plan.running(prayers, now)
        val due = due(alerts, now)
        // The bar says itself that the salah came in.
        val announced = due != null && !due.isIqamah && due.salah == running?.at
        if (due != null && !announced && (due.isIqamah || plan.announcesSalah)) show(due, plan)
        if (running != null) bar(running, plan, now, loud = announced && plan.announcesSalah) else clearBar()

        val next = alerts.first { it.at > now }
        settings[DUE_KIND] = next.kind.key
        settings[DUE_SALAH] = next.salah.toEpochMilli()
        settings[DUE_IQAMAH] = next.isIqamah
        settings[DUE] = next.at.toEpochMilli()
        plan(next.at)
    }

    /** The planned alert, once its time has come; or a later one that came in too, if the phone was off or slept. */
    private fun due(alerts: List<Alert>, now: Instant): Alert? {
        val at = Instant.ofEpochMilli(settings[DUE])
        val kind = PrayerKind.of(settings[DUE_KIND])
        if (settings[DUE] == 0L || kind == null || at > now) return null
        // An update from a version without iqamah has only the time.
        val planned = Alert(at, kind, settings[DUE_SALAH].let { if (it == 0L) at else Instant.ofEpochMilli(it) }, settings[DUE_IQAMAH])
        val latest = alerts.lastOrNull { it.at > at && it.at <= now } ?: planned
        // After a long time switched off it is no longer "time for Fajr".
        return latest.takeIf { Duration.between(it.at, now) <= if (exact) GRACE else INEXACT_GRACE }
    }

    /** The person swiped the bar of this salah away, so it does not come back. */
    fun swiped(salah: Long) {
        settings[GONE] = salah
        alarms.cancel(tick())
    }

    /** "Prayed" on the notification. */
    suspend fun prayed(kind: PrayerKind, salah: Instant) {
        notifications.cancel(NOTIFICATION)
        if (!people.awaitLoaded() || people.now.isOn) return
        // The alert is up to a minute before the exact time, and a new day starts at Fajr.
        log.tick(people.now.person, kind, PrayerDay.at(salah.plusSeconds(60), places.current()).day)
    }

    @SuppressLint("MissingPermission") // The right to exact alarms can go between the question and the call.
    private fun plan(at: Instant) {
        val time = at.toEpochMilli()
        try {
            if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent())
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent())
        } catch (_: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent())
        }
    }

    /** Moves the bar on. It does not wake a sleeping phone: it goes off as soon as somebody looks at it. The countdown runs by itself. */
    @SuppressLint("MissingPermission")
    private fun planTick(at: Instant) {
        val time = at.toEpochMilli()
        try {
            if (exact) alarms.setExact(AlarmManager.RTC, time, tick()) else alarms.setWindow(AlarmManager.RTC, time, WINDOW, tick())
        } catch (_: SecurityException) {
            alarms.setWindow(AlarmManager.RTC, time, WINDOW, tick())
        }
    }

    private fun send(code: Int, action: String, edit: Intent.() -> Unit = {}) = PendingIntent.getBroadcast(
        context, code, Intent(context, ReminderReceiver::class.java).setAction(action).apply(edit), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    private fun intent() = send(0, ReminderReceiver.DUE)
    private fun tick() = send(0, ReminderReceiver.TICK)

    private fun makeChannel() = notifications.createNotificationChannel(
        NotificationChannel(CHANNEL, "Salah alert", NotificationManager.IMPORTANCE_HIGH).apply { description = "At the salah time, at iqamah or at both, and the bar between them" },
    )

    private fun notification() = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_prayer_reminder).setColor(GREEN)
        .setCategory(NotificationCompat.CATEGORY_REMINDER).setShowWhen(true).setContentIntent(
            PendingIntent.getActivity(
                context, 0, Intent(Intent.ACTION_VIEW, Uri.parse(Links.to("prayer"))).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE,
            ),
        )

    private fun time(at: Instant) = TimeFormat(context.resources.configuration.locales[0], DateFormat.is24HourFormat(context)).time(at)
    private fun iqamahOf(prayer: PrayerMoment, plan: SalahAlertPlan) = time(plan.iqamah(prayer))

    /** An alert in words. That of iqamah takes the place of the bar. */
    private suspend fun show(alert: Alert, plan: SalahAlertPlan) {
        if (!allowed) return
        makeChannel()
        val name = alert.kind.title
        val waits = plan.usesIqamah && plan.minutes(alert.kind) > 0
        val shown = notification().setWhen(alert.at.toEpochMilli()).setAutoCancel(true)
        if (alert.isIqamah) {
            shown.setContentTitle("$name iqamah").setContentText("It is time to pray $name.")
            // On a phone that is shared it cannot know who prayed.
            if (withTimeoutOrNull(PEOPLE_WAIT) { people.awaitLoaded() } == true && !people.now.isOn) shown.addAction(
                0, "Prayed", send(0, ReminderReceiver.PRAYED) { putExtra(ReminderReceiver.KIND, alert.kind.key).putExtra(ReminderReceiver.SALAH, alert.salah.toEpochMilli()) },
            )
        } else shown.setContentTitle(name).setContentText(
            "It is time for $name." + if (waits) " Iqamah is at ${iqamahOf(PrayerMoment(alert.kind, alert.salah), plan)}, in ${plan.minutes(alert.kind)} minutes." else "",
        )
        settings.remove(BAR)
        notifications.notify(NOTIFICATION, shown.build())
    }

    /**
     * The bar from the salah time to iqamah, with a countdown that Android runs. [loud]: it also announces the salah time.
     * Android takes it away when Daura is updated and when the phone restarts, and then it is shown again, without a sound.
     */
    private fun bar(prayer: PrayerMoment, plan: SalahAlertPlan, now: Instant, loud: Boolean) {
        val salah = prayer.at.toEpochMilli()
        if (!allowed || settings[GONE] == salah) return alarms.cancel(tick())
        val iqamah = plan.iqamah(prayer)
        val passed = Duration.between(prayer.at, now).toMinutes().toInt()
        prayer.at.plusSeconds((passed + 1) * 60L).let { if (it < iqamah) planTick(it) else alarms.cancel(tick()) }
        val look = "$salah $iqamah $passed"
        if (!loud && look == drawn && settings[BAR] == salah && notifications.activeNotifications.any { it.id == NOTIFICATION }) return
        makeChannel()
        val minutes = plan.minutes(prayer.kind)
        val shown = notification().setContentTitle(prayer.kind.title).setContentText("It is time for ${prayer.kind.title}. Iqamah is at ${iqamahOf(prayer, plan)}.")
            .setSubText("Until iqamah").setWhen(iqamah.toEpochMilli()).setUsesChronometer(true).setChronometerCountDown(true)
            .setSilent(!loud).setOnlyAlertOnce(!loud)
            .setDeleteIntent(send(0, ReminderReceiver.GONE) { putExtra(ReminderReceiver.SALAH, salah) })
        // Android 16 also shows it in the status bar and on top of the Lock Screen, for which it has to be ongoing. It can still be swiped away.
        if (Build.VERSION.SDK_INT >= 36) shown.setOngoing(true).setRequestPromotedOngoing(true).setStyle(
            NotificationCompat.ProgressStyle().setProgressSegments(listOf(NotificationCompat.ProgressStyle.Segment(minutes).setColor(GREEN))).setProgress(passed),
        ) else shown.setProgress(minutes, passed, false)
        settings[BAR] = salah
        drawn = look
        notifications.notify(NOTIFICATION, shown.build())
    }

    /** Iqamah has passed, or the bar is no longer wanted. */
    private fun clearBar() {
        alarms.cancel(tick())
        if (settings[BAR] == 0L) return
        settings.remove(BAR)
        notifications.cancel(NOTIFICATION)
    }

    /** Once a day, in case an alarm was lost: Android removes them when it takes back the right to exact ones. */
    private fun watch() {
        runCatching {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS).build(),
            )
        }.onFailure { Log.w("Daura", "The daily check of the reminders could not be planned", it) }
    }

    companion object {
        const val CHANNEL = "prayer"
        private const val GREEN = 0xFF1F6438.toInt()
        /** The shortest Android allows. */
        private const val WINDOW = 10 * 60_000L
        private const val PEOPLE_WAIT = 3_000L
        internal const val NOTIFICATION = 5
        private const val WORK = "prayer-reminders"
        private val GRACE = Duration.ofMinutes(10)
        private val INEXACT_GRACE = Duration.ofMinutes(30)
        /** The reminder planned now, so that one the phone delayed is neither lost nor shown twice. */
        private val DUE = setting("azan.due", 0L)
        private val DUE_KIND = setting("azan.dueKind", "")
        private val DUE_SALAH = setting("azan.dueSalah", 0L)
        private val DUE_IQAMAH = setting("azan.dueIqamah", false)
        private val SEEN = setting("salah-alert.seen", false)
        /** The salah time of the bar that shows now, and of the last one that was swiped away. */
        private val BAR = setting("salah-alert.bar", 0L)
        private val GONE = setting("salah-alert.gone", 0L)
    }
}

/** The alarms, the buttons of the notification, and everything that makes the plan out of date: a restart, an update, a new time, zone or alarm right. */
@AndroidEntryPoint
class ReminderReceiver : BroadcastReceiver() {
    @Inject lateinit var reminders: Reminders
    @Inject lateinit var places: PlaceStore
    @Inject @AppScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        scope.launch {
            try {
                val salah = intent.getLongExtra(SALAH, 0)
                when (intent.action) {
                    GONE -> reminders.swiped(salah)
                    PRAYED -> PrayerKind.of(intent.getStringExtra(KIND))?.let { reminders.prayed(it, Instant.ofEpochMilli(salah)) }
                    else -> {
                        places.zoneChanged()
                        reminders.refresh()
                        reminders.renew()
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val DUE = "com.mujassir.daura.PRAYER_DUE"
        const val TICK = "com.mujassir.daura.PRAYER_TICK"
        const val GONE = "com.mujassir.daura.PRAYER_BAR_GONE"
        const val PRAYED = "com.mujassir.daura.PRAYED"
        const val KIND = "kind"
        const val SALAH = "salah"
    }
}

class ReminderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Access { fun reminders(): Reminders }

    override suspend fun doWork(): Result {
        EntryPointAccessors.fromApplication(applicationContext, Access::class.java).reminders().renew()
        return Result.success()
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal interface PrayerModule {
    @Binds @IntoSet fun reminders(it: Reminders): AppStart
}
