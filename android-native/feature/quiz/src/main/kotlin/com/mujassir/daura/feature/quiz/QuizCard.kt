package com.mujassir.daura.feature.quiz

/** Where a round is by the server's time, also between two answers of the server. */
enum class QuizPhase { Open, Joining, Running, Finished, Cancelled }

fun QuizRound.phase(now: Long): QuizPhase = when {
    state == "cancelled" -> QuizPhase.Cancelled
    state == "finished" || now > startsAt + length + SLACK -> QuizPhase.Finished
    state == "running" || now >= startsAt -> QuizPhase.Running
    now >= joinOpensAt -> QuizPhase.Joining
    else -> QuizPhase.Open
}
/** A round ends a little after its last question. */
private const val SLACK = 60_000L

/** The round's question now, counted from 1, by its own times: this phone may not be connected. */
internal fun QuizRound.questionAt(now: Long): Int {
    if (length == 0L) return 1
    return ((current?.index ?: 0) + (now - (current?.opensAt ?: startsAt)).coerceAtLeast(0) / step).toInt().coerceIn(0, questions - 1) + 1
}
/** Until the last question is on. */
internal fun QuizRound.canJoinLate(now: Long) = current != null && questionAt(now) < questions

/** What the card on the Learn tab says, and what its button does. */
internal sealed interface QuizCard {
    val title: String
    /** The last results, for a small link. */
    val last: String?
    /** Before, not registered. */
    data class Register(override val title: String, val round: QuizRound, val canRegister: Boolean, override val last: String? = null) : QuizCard
    /** Before, on the admin's list and not registered: one tap registers, and never without it. */
    data class Invited(override val title: String, val round: QuizRound, val name: String, val email: String, override val last: String? = null) : QuizCard
    /** Before, registered. [chosen]: for the prize. [approving]: that comes by itself within a minute or so. */
    data class Registered(override val title: String, val round: QuizRound, val chosen: Boolean, override val last: String? = null, val approving: Boolean = false) : QuizCard
    data class Join(override val title: String, val round: QuizRound, val registered: Boolean) : QuizCard { override val last get() = null }
    data class Return(override val title: String, val round: QuizRound) : QuizCard { override val last get() = null }
    /** Running, and this phone can still join, for the questions after the one that is on. */
    data class Late(override val title: String, val round: QuizRound, val registered: Boolean) : QuizCard { override val last get() = null }
    /** This phone has no part in the round, and it is too late to join. [next]: usually not known yet. */
    data class Between(override val title: String, val why: Why, val next: QuizFollowing?, val registered: Boolean, override val last: String? = null) : QuizCard { enum class Why { Running, Cancelled } }
    /** No quiz is planned, or none that this phone knows of. */
    data class Unplanned(override val title: String, override val last: String? = null) : QuizCard
    /** News of the round [round]. [next]: when the next one is, while one can register for it. */
    data class Results(override val title: String, val round: String, val next: Long?) : QuizCard { override val last get() = null }

    companion object {
        /** [joined]: the round this phone has a key for. [seen]: the results opened last. [declined]: invitations answered with "Not this time". null: no card. */
        fun of(next: QuizNext?, joined: String?, seen: String, now: Long, declined: Set<String> = emptySet()): QuizCard? {
            if (next?.on != true) return null
            val title = next.title.ifBlank { TITLE }
            val me = next.me
            val mine = next.round?.let { me?.of(it.id) }
            val last = next.lastResults?.takeIf { next.maySee(it, joined) }
            val hasNews = next.hasNews(seen, now)
            val round = next.round ?: return if (last != null && hasNews) Results(title, last, null) else Unplanned(title, last)
            fun between(why: Between.Why) = Between(title, why, next.following, next.following?.let { me?.of(it.id) } != null, last)
            return when (round.phase(now)) {
                QuizPhase.Cancelled -> between(Between.Why.Cancelled)
                // The server has not been asked since the end.
                QuizPhase.Finished -> if (!next.maySee(round.id, joined)) Unplanned(title) else if (seen == round.id) Unplanned(title, round.id) else Results(title, round.id, null)
                QuizPhase.Running -> if (joined == round.id) Return(title, round) else if (round.canJoinLate(now)) Late(title, round, mine != null) else between(Between.Why.Running)
                QuizPhase.Joining -> Join(title, round, mine != null)
                QuizPhase.Open -> when {
                    mine != null -> Registered(title, round, mine.enrolled, last, next.isApproving(round.id, now))
                    me?.invited == true && now < round.registerClosesAt && round.id !in declined -> Invited(title, round, me.name, me.email, last)
                    last != null && hasNews -> Results(title, last, round.startsAt.takeIf { now < round.registerClosesAt })
                    else -> Register(title, round, now < round.registerClosesAt, last)
                }
            }
        }

        /** How long until the server is asked again while the app is open: at the moments the card changes, and for news now and then. */
        fun wait(next: QuizNext?, now: Long): Long {
            val round = next?.takeIf { it.on }?.round ?: return 15 * MINUTE
            return when (round.phase(now)) {
                QuizPhase.Open -> {
                    val usual = listOf(round.joinOpensAt, round.registerClosesAt).filter { it > now }.minOf { it - now }.coerceAtMost(15 * MINUTE)
                    // A prize place on its way: just after it is due, once more ten seconds later, and then as usual.
                    val place = next.approval(round.id)?.let { due -> listOf(due + 2_000, due + 12_000).firstOrNull { it > now } }
                    if (place == null) usual else minOf(usual, place - now)
                }
                QuizPhase.Joining -> (round.startsAt - now).coerceIn(500, 10_000)
                QuizPhase.Running -> 20_000
                QuizPhase.Finished, QuizPhase.Cancelled -> MINUTE
            }
        }
        private const val MINUTE = 60_000L
        const val TITLE = "Daura Live Quiz"
        const val PATIENCE = 15_000L
    }
}

/** The winners' names are for those who registered, or who played in that round. */
internal fun QuizNext.maySee(results: String, joined: String?) = me != null || joined == results

/** Results are news for a week, until this phone has opened them. */
internal fun QuizNext.hasNews(seen: String, now: Long) = lastResults != null && lastResults != seen && lastResultsStartsAt != null && now - lastResultsStartsAt < 7 * 24 * 3_600_000L
