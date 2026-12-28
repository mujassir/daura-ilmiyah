package com.mujassir.daura.feature.practice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.audio.Praise
import com.mujassir.daura.core.data.lessons.QuranAttempt
import com.mujassir.daura.core.data.lessons.QuranLessonPlan
import com.mujassir.daura.core.data.lessons.QuranPractice
import com.mujassir.daura.core.data.lessons.day
import java.time.LocalDate

/** What to say about an attempt of a lesson, once it is kept in [lesson]. [lessons]: all of them, for the days in a row. */
internal fun lessonPraise(lesson: QuranLessonPlan, attempt: QuranAttempt, lessons: List<QuranLessonPlan>, hints: Int = 0, today: LocalDate = LocalDate.now()): Praise.Kind {
    val earlier = lesson.attempts.takeWhile { it.id != attempt.id }.lastOrNull()
    val days = lessons.filter { it.quiz == null && it.practice == lesson.practice && it.childID == lesson.childID }.flatMap { it.attempts }.map { it.date.day() }
    val whole = lesson.complete(attempt)
    return Praise.kind(
        whole.score, lesson.minimum, earlier?.let { lesson.complete(it).score }, fromMemory = lesson.practice == QuranPractice.Hifz && lesson.setup.shown == 0,
        hints = hints, words = whole.words, days = if (days.count { it == today } == 1) inARow(days.toSet(), today) else 0,
    )
}

/** Days with practice that follow each other, up to [today]. */
internal fun inARow(days: Set<LocalDate>, today: LocalDate): Int = generateSequence(today) { it.minusDays(1) }.takeWhile { it in days }.count()

/**
 * What to say about a finished round of free Nazra, which began with the try at [from]: each ayah by its last recitation, against the one
 * before this round, or else the first of it. null: nothing was recited.
 */
internal fun roundPraise(tries: List<Try>, from: Int, plan: List<Int>): Praise.Kind? {
    var words = 0
    var now = 0
    var before = 0
    var isAgain = false
    for (ayah in plan) {
        val round = tries.drop(from).filter { it.ayah == ayah }
        val last = round.lastOrNull() ?: continue
        val earlier = tries.take(from).lastOrNull { it.ayah == ayah } ?: round.first()
        words += last.marks.size
        now += last.correct
        before += earlier.correct
        if (earlier.id != last.id) isAgain = true
    }
    return if (words == 0) null else Praise.kind(now.toDouble() / words, before = if (isAgain) before.toDouble() / words else null)
}

/** For the speaker button of a report; null when nothing was said, or the voice feedback is off. */
@Composable
internal fun hearAgain(praise: Praise, line: Praise.Line?): (() -> Unit)? {
    val choice by praise.choice.collectAsStateWithLifecycle(praise.now)
    return if (line == null || !choice.isOn) null else ({ praise.replay(line) })
}
