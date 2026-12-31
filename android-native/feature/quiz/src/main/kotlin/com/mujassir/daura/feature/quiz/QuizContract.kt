package com.mujassir.daura.feature.quiz

import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.data.json.DauraJson
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive

// What the quiz server and the app say to each other (`web-admin/API.md`, version 14). Times are the server's, in
// milliseconds since 1970. Fields and messages this version does not know are ignored.

@Serializable
data class QuizText(val en: String = "", val ur: String = "", val roman: String = "") {
    private fun own(language: SalahLanguage) = when (language) { SalahLanguage.English -> en; SalahLanguage.Urdu -> ur; SalahLanguage.Roman -> roman }
    /** The language it can be shown in: the one asked for, or English, or whichever it has. */
    fun shownIn(language: SalahLanguage) = listOf(language, SalahLanguage.English, SalahLanguage.Urdu, SalahLanguage.Roman).firstOrNull { own(it).isNotBlank() } ?: language
    operator fun get(language: SalahLanguage) = own(shownIn(language))
}

/** The answer of `GET /v1/next`. */
@Serializable
data class QuizNext(
    val serverTime: Long, val on: Boolean = false, val title: String = "", val rules: QuizText? = null, val round: QuizRound? = null, val following: QuizFollowing? = null,
    val lastResults: String? = null, val lastResultsStartsAt: Long? = null, val me: QuizMe? = null,
)
/** A server before version 9 speaks only of the round that is next. What was known of other quizzes, from [before], stays until they start. */
internal fun QuizNext.withRounds(before: QuizMe?, now: Long): QuizNext {
    val me = me?.takeIf { it.rounds == null } ?: return this
    val others = before?.rounds.orEmpty().filter { it.id != round?.id && it.id != following?.id && it.startsAt > now }
    val next = round?.takeIf { me.registered && it.state != "cancelled" }?.let { MyRound(it.id, title, it.startsAt, it.joinOpensAt, me.enrolled) }
    val later = following?.takeIf { me.followingRegistered }?.let { target(it.id) }?.let { MyRound(it.id, title, it.startsAt, it.joinOpensAt) }
    return copy(me = me.copy(rounds = (others + listOfNotNull(next, later)).sortedBy { it.startsAt }))
}

/** After registering for the quiz [id], or cancelling. From a server before version 9 the answer may be about another round, so only its name and email count. */
internal fun QuizNext.answered(id: String, isRegistered: Boolean, answer: QuizMe?): QuizNext {
    if (answer == null || answer.rounds != null) return copy(me = answer ?: me)
    val old = me?.of(id)
    val new = if (isRegistered) old ?: target(id)?.let { MyRound(it.id, title, it.startsAt, it.joinOpensAt) } else null
    return copy(me = answer.copy(rounds = (me?.rounds.orEmpty().filter { it.id != id } + listOfNotNull(new)).sortedBy { it.startsAt }))
}

/** The next quiz the player is registered for after the one that is shown, if the player is not registered for that. */
internal val QuizNext.alsoRegistered: MyRound? get() {
    val round = round ?: return null
    return me?.takeIf { it.of(round.id) == null }?.rounds?.filter { it.startsAt > round.startsAt && it.id != following?.id }?.minByOrNull { it.startsAt }
}

@Serializable
data class QuizRound(
    val id: String, val startsAt: Long, val joinOpensAt: Long, val registerClosesAt: Long, val state: String = "open", val questions: Int = 0, val answerSeconds: Int = 0,
    val points: Int = 0, val joined: Int = 0, val languages: List<String> = emptyList(),
    /** The question that is on; before the start the first one. A server before version 13 does not say, and lets nobody join after the start. */
    val current: Current? = null,
) {
    /** [index] counts from 0. */
    @Serializable data class Current(val index: Int, val opensAt: Long)
    /** About how long a question takes with the pause after it. Only for the card and the calendar: a live round goes by what the server says. */
    val step: Long get() = answerSeconds * 1000L + 2_000
    /** About how long the questions take, from the start. */
    val length: Long get() = questions * step
}

@Serializable data class QuizFollowing(val id: String, val startsAt: Long, val languages: List<String> = emptyList())
/** [rounds]: every quiz the player is registered for that is still to end. Nothing else says so, as another quiz can become the next one at any time. */
@Serializable data class QuizMe(
    val name: String, val email: String = "", val rounds: List<MyRound>? = null,
    // From a server before version 9, which has no [rounds]. See [QuizNext.withRounds].
    val registered: Boolean = false, val enrolled: Boolean = false, val followingRegistered: Boolean = false,
    /** An admin put this email on the list of those who are in the prize round by themselves. It registers nobody. */
    val invited: Boolean = false,
    /** For the next quiz: when the server plans to enrol the player. */
    val approvesAt: Long? = null,
) { fun of(round: String) = rounds?.firstOrNull { it.id == round } }
@Serializable data class MyRound(val id: String, val title: String = "", val startsAt: Long, val joinOpensAt: Long, val enrolled: Boolean = false, val approvesAt: Long? = null)

/** When the prize place of a registered player is due for the quiz [id]. A plan, not a promise: only `enrolled` says that they are in. */
internal fun QuizNext.approval(id: String): Long? {
    val mine = me?.of(id)?.takeIf { !it.enrolled } ?: return null
    return mine.approvesAt ?: me.approvesAt.takeIf { id == round?.id }
}
/**
 * The place is still on its way: a little after it is due, and as long as the server was not asked since then. A phone
 * without a connection knows nothing new, and the place has probably come. Once the server was asked after that time, its answer counts.
 */
internal fun QuizNext.isApproving(id: String, now: Long) = approval(id)?.let { now < it + QuizCard.PATIENCE || serverTime < it } == true

@Serializable internal data class CodeRequest(val email: String, val device: String, /** `certificates`: to sign in, and not to enroll. */ @kotlinx.serialization.SerialName("for") val purpose: String? = null)
/** Without email and code from somebody who has registered before; only [roundId] and [cancel] to take it back. */
@Serializable internal data class RegisterRequest(
    val roundId: String, val name: String? = null, val email: String? = null, val code: String? = null, val device: String? = null, val platform: String? = null, val cancel: Boolean? = null,
)
/** Enrolled with a name only; with [cancel], taken back. */
@Serializable internal data class NamedRequest(val roundId: String, val device: String, val name: String? = null, val platform: String? = null, val cancel: Boolean? = null)
@Serializable internal data class RegisterAnswer(val token: String? = null, val me: QuizMe? = null)
@Serializable internal data class ReportRequest(val roundId: String, val name: String, val device: String)

/** The answer of `GET /v1/rounds/{id}/results`. */
@Serializable
data class QuizResults(
    val roundId: String, val title: String = "", val startsAt: Long = 0, val questions: Int = 0, val winners: List<Winner> = emptyList(), val me: Mine? = null, val review: List<Reviewed> = emptyList(),
    /** How many played for the prize, where the server says so. */
    val prizePlayers: Int? = null, val languages: List<String> = emptyList(),
    /** Missing from an older server, and null for someone without one. */
    val certificate: Certificate? = null,
) {
    /** The questions this phone gave no answer to in time. */
    val missed: Int get() = review.count { it.yourChoice == null }

    /** [prize] false: not in the prize round, and only shown because fewer than three prize players had a point. An older server says nothing. */
    @Serializable data class Winner(val place: Int, val name: String, val points: Int, val prize: Boolean = true)
    @Serializable data class Mine(val name: String = "", val registered: Boolean = false, val enrolled: Boolean = false, val points: Int = 0, val right: Int = 0, val total: Int = 0, val averageMs: Long? = null, val place: Int? = null, /** The position of the first question they got: more than 0 after joining late. [total] counts from there. */ val first: Int = 0) {
        val lateness: String? get() = if (first > 0) "You joined at question ${first + 1}" else null
    }
    @Serializable data class Reviewed(val index: Int, val text: QuizText, val options: List<QuizOption>, val correct: String, val yourChoice: String? = null, val chapter: Int = 0, val lesson: String? = null)
}

@Serializable data class QuizOption(val id: String, val text: QuizText)

/** What the server says during a round. */
internal sealed interface LiveMessage {
    @Serializable data class Welcome(val serverTime: Long, val startsAt: Long, val key: String, val joined: Int = 0, val total: Int = 0, val languages: List<String> = emptyList(), val me: Player? = null, /** The position of this player's first question, more than 0 after joining late, and when it opens, until it has. */ val first: Int = 0, val firstOpensAt: Long? = null) : LiveMessage
    @Serializable data class Player(val name: String = "", val registered: Boolean = false, val enrolled: Boolean = false)
    @Serializable data class Count(val joined: Int) : LiveMessage
    @Serializable data class Question(
        val serverTime: Long, val index: Int, val total: Int, val text: QuizText, val options: List<QuizOption>, val opensAt: Long, val closesAt: Long, val yourChoice: String? = null,
    ) : LiveMessage
    /** The coming question, for this phone to keep to itself until [Question.opensAt]. */
    data class Next(val question: Question) : LiveMessage
    @Serializable data class Accepted(val index: Int, val choice: String) : LiveMessage
    @Serializable data class Late(val index: Int) : LiveMessage
    /** Nobody can answer any more. Nothing in a round tells what was right. [until]: when the next question comes. */
    @Serializable data class Closed(val serverTime: Long, val index: Int, val yourChoice: String? = null, val until: Long = 0) : LiveMessage
    @Serializable data class Finished(val roundId: String? = null) : LiveMessage
    data object Cancelled : LiveMessage
    @Serializable data class Error(val code: String, val message: String = "") : LiveMessage

    companion object {
        /** null for `pong`, for what a newer server says, and for anything that is not as agreed. */
        fun of(text: String): LiveMessage? = runCatching {
            val json = DauraJson.parseToJsonElement(text) as? JsonObject ?: return null
            when (json["type"]?.jsonPrimitive?.contentOrNull) {
                "welcome" -> DauraJson.decodeFromJsonElement<Welcome>(json)
                "count" -> DauraJson.decodeFromJsonElement<Count>(json)
                "question" -> DauraJson.decodeFromJsonElement<Question>(json)
                "next" -> Next(DauraJson.decodeFromJsonElement<Question>(json).copy(yourChoice = null))
                "accepted" -> DauraJson.decodeFromJsonElement<Accepted>(json)
                "late" -> DauraJson.decodeFromJsonElement<Late>(json)
                "closed" -> DauraJson.decodeFromJsonElement<Closed>(json)
                "finished" -> DauraJson.decodeFromJsonElement<Finished>(json)
                "cancelled" -> Cancelled
                "error" -> DauraJson.decodeFromJsonElement<Error>(json)
                else -> null
            }
        }.getOrNull()
    }
}

@Serializable internal data class JoinRequest(val type: String, val device: String, val platform: String, val token: String? = null, val name: String? = null, val key: String? = null)
@Serializable internal data class AnswerRequest(val type: String, val index: Int, val choice: String)

/** The options in this phone's own order. Always the same for a question, so that it survives a restart and the review shows it again. */
fun List<QuizOption>.shuffledFor(device: String, round: String, index: Int): List<QuizOption> {
    val seed = "$device/$round/$index".fold(1125899906842597L) { hash, letter -> 31 * hash + letter.code }
    return sortedBy { it.id }.shuffled(Random(seed))
}
