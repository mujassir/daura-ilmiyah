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

/** What the card in Learn Salah says, and what its button does. */
internal sealed interface QuizCard {
    val title: String
    /** Before, not registered. */
    data class Register(override val title: String, val round: QuizRound, val canRegister: Boolean) : QuizCard
    /** Before, registered. [chosen]: for the prize. */
    data class Registered(override val title: String, val round: QuizRound, val chosen: Boolean) : QuizCard
    data class Join(override val title: String, val round: QuizRound, val registered: Boolean) : QuizCard
    data class Return(override val title: String, val round: QuizRound) : QuizCard
    /** This phone has no part in the round. */
    data class Between(override val title: String, val why: Why, val next: QuizFollowing?, val registered: Boolean) : QuizCard { enum class Why { Running, Finished, Cancelled } }
    data class Results(override val title: String, val round: String, val next: Long?) : QuizCard

    companion object {
        /** [joined]: the round this phone has a key for. [seen]: the results opened last. null: no card. */
        fun of(next: QuizNext?, joined: String?, seen: String, now: Long): QuizCard? {
            val round = next?.takeIf { it.on }?.round ?: return null
            val me = next.me
            val title = next.title.ifBlank { TITLE }
            fun between(why: Between.Why) = Between(title, why, next.following, me?.followingRegistered == true)
            return when (round.phase(now)) {
                QuizPhase.Cancelled -> between(Between.Why.Cancelled)
                QuizPhase.Finished -> if (seen == round.id) between(Between.Why.Finished) else Results(title, round.id, next.following?.startsAt)
                QuizPhase.Running -> if (joined == round.id) Return(title, round) else between(Between.Why.Running)
                QuizPhase.Joining -> Join(title, round, me?.registered == true)
                QuizPhase.Open -> when {
                    next.lastResults != null && next.lastResults != seen -> Results(title, next.lastResults, round.startsAt)
                    me?.registered == true -> Registered(title, round, me.enrolled)
                    else -> Register(title, round, now < round.registerClosesAt)
                }
            }
        }

        /** How long until the server is asked again while the app is open: at the moments the card changes, and for news now and then. */
        fun wait(next: QuizNext?, now: Long): Long {
            val round = next?.takeIf { it.on }?.round ?: return 15 * MINUTE
            return when (round.phase(now)) {
                QuizPhase.Open -> listOf(round.joinOpensAt, round.registerClosesAt).filter { it > now }.minOf { it - now }.coerceAtMost(15 * MINUTE)
                QuizPhase.Joining -> (round.startsAt - now).coerceIn(500, 10_000)
                QuizPhase.Running -> 20_000
                QuizPhase.Finished, QuizPhase.Cancelled -> MINUTE
            }
        }
        private const val MINUTE = 60_000L
        const val TITLE = "Daura Live Quiz"
    }
}
