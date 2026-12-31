package com.mujassir.daura.feature.quiz

import android.content.Context
import android.util.Log
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.data.AppStart
import com.mujassir.daura.core.data.db.AppScope
import com.mujassir.daura.core.data.family.EncryptedVault
import com.mujassir.daura.core.data.family.KeyVault
import com.mujassir.daura.core.data.json.DauraJson
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import com.mujassir.daura.core.data.settings.setting
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/** Keeps who the player is, encrypted and out of backups. */
class QuizVault(vault: KeyVault) : KeyVault by vault {
    @Inject constructor(@ApplicationContext context: Context) : this(EncryptedVault(context, "quiz-key", "daura-quiz"))
}

/** What this phone knows about its player and the next round. */
@Serializable
data class QuizState(
    /** This phone in the quiz, and nowhere else. */
    val device: String = "",
    /** Of a player who has confirmed an email. */
    val token: String? = null,
    /** The name used last. */
    val name: String = "",
    /** The quizzes someone enrolled for with a name only, and that name, by id. */
    val named: Map<String, String> = emptyMap(),
    /** What the server still has to hear of them, by id: the name, or nothing for one that was deleted. */
    val unsent: Map<String, String> = emptyMap(),
    /** The round joined last, and the key to come back to it and to see its results. */
    val joined: String? = null, val key: String? = null,
    /** The server's last answer. null: it was never reached. */
    val next: QuizNext? = null,
    /** Those this phone has seen. They open without a connection, also after the server has deleted those of people who just played. */
    val certificates: List<KeptCertificate> = emptyList(),
    /** The quizzes this player took part in, the latest first. */
    val played: List<KeptQuiz> = emptyList(),
) {
    fun certificate(round: String) = certificates.firstOrNull { it.certificate.roundId == round }?.certificate
    fun keyOf(round: String) = key.takeIf { joined == round }
}

/** The next round and the player, kept across restarts. */
@Singleton
class Quiz @Inject constructor(
    private val api: QuizApi, private val vault: QuizVault, private val settings: AppSettings, private val people: People, private val reminders: QuizReminders, val clock: QuizClock, @AppScope private val scope: CoroutineScope, private val files: ResultFiles,
) : AppStart {
    private val _state = MutableStateFlow(QuizState())
    val state: StateFlow<QuizState> = _state
    val now get() = _state.value
    /** The quiz is for grown-ups: not in a child's profile, nor on a child's own device. */
    val isHidden: Flow<Boolean> = combine(people.ready, people.who) { ready, who -> !ready || who.isChildView }.distinctUntilChanged()
    val seen: Flow<String> = settings.flow(SEEN)
    val seenNow get() = settings[SEEN]

    /** For the language of the questions. It is the quiz's own: Learn Salah's does not change with it. */
    val wishNow get() = LanguageWish(
        settings[LANGUAGE].takeIf { it.isNotEmpty() }?.let(SalahLanguage::of), SalahLanguage.of(settings[Settings.salahLanguage]).takeIf { settings.has(Settings.salahLanguage) }, Locale.getDefault().language == "ur",
    )
    val wish: Flow<LanguageWish> = combine(settings.flow(LANGUAGE), settings.flow(Settings.salahLanguage)) { _, _ -> wishNow }.distinctUntilChanged()
    fun speak(language: SalahLanguage) { settings[LANGUAGE] = language.key }
    /** Whoever goes on with the language that was selected at first has chosen it too. An earlier choice stays for later quizzes. */
    fun agree(allowed: List<SalahLanguage>) { if (allowed.size > 1 && wishNow.chosen == null) speak(wishNow.of(allowed)) }
    /** Once for each round: that the player's language is not in it. */
    fun isToTell(round: String) = settings[TOLD] != round
    fun told(round: String) { settings[TOLD] = round }

    /** Invitations answered with "Not this time", on this phone only. */
    val declinedNow get() = settings[DECLINED].split(',').filter { it.isNotEmpty() }.toSet()
    val declined: Flow<Set<String>> = settings.flow(DECLINED).map { declinedNow }.distinctUntilChanged()
    fun decline(round: String) { settings[DECLINED] = ((declinedNow - round).toList().takeLast(9) + round).joinToString(",") }
    /** true once: Android is asked for notifications after an invitation is confirmed, and never again from there. */
    fun asksToNotify() = (settings[ASKED].isEmpty()).also { settings[ASKED] = "1" }

    private val loaded = CompletableDeferred<Unit>()
    private val lock = Mutex()
    /** One word about [QuizState.named] after the other, so that an earlier one never arrives after a later one. */
    private val telling = Mutex()
    private var following: Job? = null
    private val registrations = MutableStateFlow(0)
    /** Goes up with every registration and cancellation: an answer asked for before one knows nothing of it. */
    private var changes = 0

    override fun onAppStart() {
        scope.launch { load() }
        scope.launch {
            // A phone that becomes a child's own has no part in the quiz any more.
            people.who.map { it.isPaired }.distinctUntilChanged().collect { if (it) reminders.clear() }
        }
    }

    override fun onForeground() {
        following?.cancel()
        following = scope.launch {
            if (!people.awaitLoaded()) return@launch
            isHidden.collect { hidden -> refreshing?.cancel(); refreshing = if (hidden) null else launch { follow() } }
        }
    }
    private var refreshing: Job? = null

    override fun onBackground() { following?.cancel() }

    private suspend fun follow() {
        var asks = true
        while (true) {
            val worked = !asks || runCatching { refresh() }.isSuccess
            val before = registrations.value
            // Not every phone in the same moment. After registering, the time to ask is another: a prize place may be on its way.
            asks = withTimeoutOrNull(if (worked) QuizCard.wait(now.next, clock.now()) + Random.nextLong(1_500) else 30_000) { registrations.first { it != before } } == null
        }
    }

    internal suspend fun load() = lock.withLock {
        if (loaded.isCompleted) return@withLock
        val kept = vault.read()?.let { runCatching { DauraJson.decodeFromString<QuizState>(it) }.getOrNull() }
        _state.value = kept ?: QuizState(device = UUID.randomUUID().toString())
        if (kept == null) save()
        loaded.complete(Unit)
    }

    private fun keep(edit: (QuizState) -> QuizState) { val before = now; if (_state.updateAndGet(edit) != before) save() }
    private fun save() { runCatching { vault.write(DauraJson.encodeToString(now)) }.onFailure { Log.w("Daura", "The quiz could not be kept", it) } }

    /** Asks the server for the next round. Throws [QuizError]. */
    suspend fun refresh() {
        load()
        val token = now.token
        val before = lock.withLock { changes }
        val next = api.next(token)
        lock.withLock {
            // Somebody new has no use for the results of a round before their time.
            if (!settings.has(SEEN)) settings[SEEN] = next.lastResults.orEmpty()
            keep { state ->
                // Signed up or out while the question was on its way.
                if (state.token != token || changes != before) state.copy(next = next.copy(me = state.next?.me))
                // The server no longer knows the player. While the quiz is off it may say nothing about anybody.
                else state.copy(next = next.withRounds(state.next?.me, clock.now()), token = token.takeIf { next.me != null || !next.on })
            }
        }
        reminders.follow(now.next)
        sendUnsent()
    }

    suspend fun sendCode(email: String) { load(); api.sendCode(email.trim(), now.device) }

    /** The first time, with the code from the email. */
    suspend fun register(round: String, name: String, email: String, code: String) =
        registered(round, name, api.register(null, RegisterRequest(round, name.trim(), email.trim(), code, now.device, PLATFORM)))

    /** Once more, for another round or with another name: the email is confirmed already. */
    suspend fun registerAgain(round: String, name: String) = known { token -> registered(round, name, api.register(token, RegisterRequest(round, name.trim(), device = now.device, platform = PLATFORM))) }

    private suspend fun registered(round: String, name: String, answer: RegisterAnswer) {
        val isNew = now.next?.me?.of(round) == null
        lock.withLock { changes++; keep { it.copy(token = answer.token ?: it.token, name = answer.me?.name ?: name.trim(), next = it.next?.answered(round, true, answer.me)) } }
        reminders.follow(now.next)
        registrations.value++
        // Not for a new name alone.
        // Someone on the list hears once, of the prize place, and not of both.
        if (isNew) now.next?.takeIf { it.approval(round) == null }?.let { next -> next.me?.of(round)?.let { reminders.registered(it, it.title.ifBlank { next.name }) } }
    }

    suspend fun cancel(round: String) = known { token ->
        val answer = api.register(token, RegisterRequest(round, cancel = true))
        lock.withLock { changes++; keep { it.copy(next = it.next?.answered(round, false, answer.me)) } }
        reminders.clear(round)
        reminders.follow(now.next)
    }

    /** Deletes the player on the server, and here. */
    suspend fun delete() {
        now.token?.let { token -> try { api.delete(token) } catch (error: QuizError) { if (!error.isUnknownPlayer) throw error } }
        forget()
        now.played.filter { it.isOfEmail }.forEach { files.remove(it.quiz.roundId) }
        lock.withLock { keep { it.copy(name = "", played = it.played.filter { one -> !one.isOfEmail }, named = emptyMap(), unsent = it.unsent + it.named.mapValues { "" }, certificates = it.certificates.filter { one -> one.key != null }) } }
        reminders.clear()
        sendUnsent()
    }

    private suspend fun <T> known(work: suspend (String) -> T): T = try {
        work(now.token ?: throw QuizError(401, "unauthorized", "Enroll with your email again."))
    } catch (error: QuizError) {
        if (error.isUnknownPlayer) forget()
        throw error
    }
    internal suspend fun forget() = lock.withLock { keep { it.copy(token = null, next = it.next?.copy(me = null)) } }

    suspend fun results(round: String): QuizResults {
        load()
        val kept = files.read(round)
        // Without a connection, or once the server has deleted this player's part, the kept ones are shown.
        val asked = try { askResults(round) } catch (error: QuizError) { if (kept == null || error.code == "not_ready") throw error; return kept }
        // The server deletes the answers after 30 days.
        val results = if (asked.review.isEmpty() && kept != null) asked.copy(review = kept.review) else asked
        results.played?.let { quiz ->
            lock.withLock { keep { it.copy(played = it.played.with(quiz, it.token != null && results.me?.registered == true)) } }
            files.write(results)
        }
        return results
    }

    private suspend fun askResults(round: String): QuizResults {
        now.keyOf(round)?.let { key ->
            // A key the server no longer knows opens nothing, but the player's token may.
            try { return api.results(round, key).also { keepCertificate(it, key) } } catch (error: QuizError) { if (!error.isUnknownPlayer) throw error }
            lostKey()
        }
        return api.results(round, now.token).also { keepCertificate(it, null) }
    }

    /** The quizzes of the confirmed email, and the one played last on this phone, with their certificates. */
    suspend fun refreshPlayed() {
        load()
        now.token?.let { token ->
            val list = try { api.quizzes(token).quizzes } catch (_: QuizError) { return@let }
            lock.withLock { keep { if (it.token == token) it.copy(played = it.played.withPlayed(list)) else it } }
        }
        // Played before this list was there, or never looked at.
        now.joined?.takeIf { round -> now.played.none { it.quiz.roundId == round } }?.let { try { results(it) } catch (_: QuizError) {} }
        // While the server still has the answers.
        for ((quiz) in now.played) if (clock.now() - quiz.startsAt < 30 * 86_400_000L && !files.has(quiz.roundId)) try { results(quiz.roundId) } catch (_: QuizError) {}
        refreshCertificates()
    }

    // Certificates

    private suspend fun keepCertificate(results: QuizResults, key: String?) = lock.withLock {
        // Of the email if this player has one here, whichever key was asked with.
        keep { it.copy(certificates = it.certificates.with(results.roundId, results.certificate, key.takeIf { _ -> it.token == null || results.me?.registered != true })) }
    }

    suspend fun sendCertificateCode(email: String) { load(); api.sendCertificateCode(email.trim(), now.device) }

    suspend fun signIn(email: String, code: String) {
        val answer = api.signIn(SignInRequest(email.trim(), code))
        lock.withLock { changes++; keep { it.copy(token = answer.token, name = answer.name.ifBlank { it.name }) } }
        refreshPlayed()
        try { refresh() } catch (_: QuizError) {}
    }

    /** Those of the confirmed email, and of the quizzes this phone played with a name only. Without a connection the kept ones stay. */
    suspend fun refreshCertificates() {
        load()
        now.token?.let { token ->
            val list = try { api.certificates(token).certificates } catch (_: QuizError) { return@let }
            lock.withLock { keep { if (it.token == token) it.copy(certificates = it.certificates.withEmail(list)) else it } }
        }
        for ((certificate, key) in now.certificates) {
            if (key == null) continue
            val results = try { api.results(certificate.roundId, key) } catch (_: QuizError) { continue }
            lock.withLock { keep { it.copy(certificates = it.certificates.with(certificate.roundId, results.certificate, key)) } }
        }
    }

    /** Once: after that the name is fixed. */
    suspend fun nameCertificate(round: String, name: String) {
        val key = now.certificates.firstOrNull { it.certificate.roundId == round }?.key
        try {
            val answer = api.nameCertificate(round, name.trim(), key ?: now.token)
            lock.withLock { keep { it.copy(certificates = it.certificates.with(round, answer.certificate, key)) } }
        } catch (error: QuizError) {
            // An admin was faster: show what it says now.
            if (error.code == "fixed") refreshCertificates()
            throw error
        }
    }

    fun sawResults(round: String) { settings[SEEN] = round }

    suspend fun report(round: String, name: String) = api.report(round, name, now.device)

    /** Enrolls with a name only, to just play. Fails only for a name the server refuses; without a connection it hears of it later. Those of quizzes that are over are not kept. */
    suspend fun enroll(round: String, name: String) {
        load()
        telling.withLock {
            val isLeft = try { api.named(NamedRequest(round, now.device, name.trim(), PLATFORM)); false } catch (error: QuizError) { if (error.code == "bad_name") throw error; error.isPassing }
            lock.withLock {
                keep { state ->
                    state.copy(
                        name = name.trim(), named = state.named.filterKeys { it == state.next?.round?.id || it == state.next?.following?.id } + (round to name.trim()),
                        unsent = if (isLeft) state.unsent + (round to name.trim()) else state.unsent - round,
                    )
                }
            }
        }
    }

    /** Takes back an enrollment with a name only, and its reminders. */
    suspend fun deleteNamed(round: String) {
        load()
        lock.withLock {
            keep { state ->
                val named = state.named.filterKeys { it != round && (it == state.next?.round?.id || it == state.next?.following?.id) }
                // The name stays only where it is also that of a confirmed email, or of the other quiz.
                state.copy(name = if (state.token == null && named.isEmpty()) "" else state.name, named = named, unsent = state.unsent + (round to ""))
            }
        }
        reminders.clear(round)
        sendUnsent()
    }

    private suspend fun sendUnsent() = telling.withLock {
        for ((round, name) in now.unsent) {
            try { api.named(if (name.isEmpty()) NamedRequest(round, now.device, cancel = true) else NamedRequest(round, now.device, name, PLATFORM)) } catch (error: QuizError) { if (error.isPassing) continue }
            // Deleted meanwhile, that is still to be said.
            lock.withLock { keep { if (it.unsent[round] == name) it.copy(unsent = it.unsent - round) else it } }
        }
    }

    // For the live round.
    internal suspend fun named(name: String) { load(); lock.withLock { keep { it.copy(name = name.trim()) } } }
    internal suspend fun joined(round: String, key: String) = lock.withLock { keep { it.copy(joined = round, key = key) } }
    internal suspend fun lostKey() = lock.withLock { keep { it.copy(joined = null, key = null) } }

    companion object {
        internal const val PLATFORM = "android"
        private val SEEN = setting("quiz.results.seen", "")
        private val LANGUAGE = setting("quiz.language", "")
        private val TOLD = setting("quiz.language.told", "")
        private val DECLINED = setting("quiz.declined", "")
        private val ASKED = setting("quiz.notifications.asked", "")
    }
}
