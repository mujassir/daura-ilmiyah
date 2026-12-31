package com.mujassir.daura.feature.quiz

import android.content.Context
import com.mujassir.daura.core.data.json.DauraJson
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** A quiz someone took part in: one of `GET /v1/quizzes`, or played on this phone. */
@Serializable
data class PlayedQuiz(val roundId: String, val title: String = "", val startsAt: Long = 0, val points: Int = 0, val right: Int = 0, val total: Int = 0, val place: Int? = null) {
    /** 18 of 25 right · 2nd place */
    internal val score get() = listOfNotNull("$right of $total right", place?.takeIf { points > 0 }?.let { "${ordinal(it)} place" }).joinToString(" · ")
}
@Serializable internal data class PlayedQuizzes(val quizzes: List<PlayedQuiz> = emptyList())

/** Nothing for someone who did not play. */
internal val QuizResults.played get() = me?.let { PlayedQuiz(roundId, title, startsAt, it.points, it.right, it.total, it.place) }

/** The quiz to show first: the last one whose results may be seen, or the last one played. No score for someone who did not play it. */
internal data class LatestQuiz(val roundId: String, val startsAt: Long, val score: String? = null) {
    companion object {
        fun of(last: LatestQuiz?, played: List<PlayedQuiz>): LatestQuiz? {
            val mine = played.find { it.roundId == last?.roundId } ?: played.firstOrNull()?.takeIf { it.startsAt > (last?.startsAt ?: 0) }
            return mine?.let { LatestQuiz(it.roundId, it.startsAt, it.score) } ?: last
        }
    }
}

/** Kept on the phone. The server knows only the quizzes of a confirmed email. */
@Serializable data class KeptQuiz(val quiz: PlayedQuiz, val isOfEmail: Boolean)

internal fun List<KeptQuiz>.with(quiz: PlayedQuiz, isOfEmail: Boolean) = (filter { it.quiz.roundId != quiz.roundId } + KeptQuiz(quiz, isOfEmail)).sortedByDescending { it.quiz.startsAt }
/** [list]: all of the confirmed email. */
internal fun List<KeptQuiz>.withPlayed(list: List<PlayedQuiz>) = list.fold(filter { !it.isOfEmail }) { all, quiz -> all.with(quiz, true) }

/** The results this phone has shown, one file for each quiz, out of backups. They open without a connection, and keep the answers, which the server deletes after 30 days. */
class ResultFiles(private val folder: File) {
    @Inject constructor(@ApplicationContext context: Context) : this(File(context.noBackupFilesDir, "quiz-results"))

    private fun file(round: String) = File(folder, round.filter { it.isLetterOrDigit() || it == '-' } + ".json")
    suspend fun read(round: String): QuizResults? = withContext(Dispatchers.IO) { runCatching { DauraJson.decodeFromString<QuizResults>(file(round).readText()) }.getOrNull() }
    suspend fun has(round: String) = withContext(Dispatchers.IO) { file(round).exists() }
    suspend fun write(results: QuizResults) = withContext(Dispatchers.IO) {
        runCatching {
            folder.mkdirs()
            val part = File(folder, "${file(results.roundId).name}.part")
            part.writeText(DauraJson.encodeToString(results))
            part.renameTo(file(results.roundId))
        }
        Unit
    }
    suspend fun remove(round: String) { withContext(Dispatchers.IO) { file(round).delete() } }
}
