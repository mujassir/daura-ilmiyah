package com.mujassir.daura.feature.tazkiyah

import java.time.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Everything a person wrote and ticked. Days are written "2026-12-29", so the order of the texts is that of the days. */
@Serializable
data class TazkiyahRecord(
    val answers: Map<String, Answer> = emptyMap(),
    val plans: Map<String, Plan> = emptyMap(),
    /** The good habits done on each day. */
    val habits: Map<String, List<String>> = emptyMap(),
    /** The answers of each day's review, by the id of the question. */
    val reviews: Map<String, Map<String, String>> = emptyMap(),
) {
    @Serializable
    enum class Answer(val title: String) {
        @SerialName("applies") Applies("Applies to me"), @SerialName("unsure") Unsure("Unsure"),
        @SerialName("no") No("Does not apply"), @SerialName("skip") Skip("Prefer not to answer"),
    }
    /** Whether another person's right is involved. */
    @Serializable
    enum class Right(val title: String) { @SerialName("yes") Yes("Yes"), @SerialName("no") No("No"), @SerialName("unsure") Unsure("Unsure") }
    /** How a day went with something one is working on, in one's own words: not a judgement. */
    @Serializable
    enum class Mark { @SerialName("kept") Kept, @SerialName("slipped") Slipped }

    @Serializable
    data class Plan(
        val started: String,
        /** The ids of the steps of repentance that were taken. */
        val steps: List<String> = emptyList(),
        val right: Right? = null,
        val note: String = "",
        /** The good habit chosen in place of it. */
        val habit: String? = null,
        /** When to look at it again. */
        val review: String? = null,
        /** The days on which it was looked at again. */
        val reviewed: List<String> = emptyList(),
        val days: Map<String, Mark> = emptyMap(),
    ) {
        fun isDue(day: LocalDate) = review != null && review <= day.toString()
        fun toggled(step: String) = copy(steps = if (step in steps) steps - step else steps + step)
        /** How often a mark was set in the last days, today included. */
        fun count(mark: Mark, last: Long, today: LocalDate) = (0 until last).count { days[today.minusDays(it).toString()] == mark }
    }

    val isEmpty get() = this == TazkiyahRecord()

    /** The first question without an answer. */
    fun next(book: TazkiyahBook) = book.assessed.firstOrNull { it.id !in answers }
    fun answered(book: TazkiyahBook) = book.assessed.count { it.id in answers }

    /** What is being worked on: those to look at again first, then the latest. */
    fun working(book: TazkiyahBook, today: LocalDate) = book.entries.filter { it.id in plans }
        .sortedWith(compareByDescending<TazkiyahBook.Entry> { plans.getValue(it.id).isDue(today) }.thenByDescending { plans.getValue(it.id).started }.thenBy { it.id })

    /** null takes the answer back. */
    fun answer(entry: String, answer: Answer?) = copy(answers = if (answer == null) answers - entry else answers + (entry to answer))
    fun start(entry: String, day: LocalDate) = if (entry in plans) this else copy(plans = plans + (entry to Plan(day.toString())))
    fun remove(entry: String) = copy(plans = plans - entry)
    fun edit(entry: String, change: (Plan) -> Plan) = plans[entry]?.let { copy(plans = plans + (entry to change(it))) } ?: this

    /** Sets how a day went; the same again takes it back. */
    fun mark(entry: String, mark: Mark, day: LocalDate) = edit(entry) { plan ->
        val key = day.toString()
        plan.copy(days = if (plan.days[key] == mark) plan.days - key else plan.days + (key to mark))
    }

    fun toggle(habit: String, day: LocalDate): TazkiyahRecord {
        val key = day.toString()
        val done = habits[key].orEmpty().let { if (habit in it) it - habit else it + habit }
        return copy(habits = if (done.isEmpty()) habits - key else habits + (key to done))
    }

    fun write(prompt: String, text: String, day: LocalDate): TazkiyahRecord {
        val key = day.toString()
        val review = reviews[key].orEmpty().let { if (text.isBlank()) it - prompt else it + (prompt to text) }
        return copy(reviews = if (review.isEmpty()) reviews - key else reviews + (key to review))
    }

    /** Chooses the next day of a plan. For one that was due this counts as having looked at it. */
    fun lookAgain(entry: String, next: LocalDate?, today: LocalDate) = edit(entry) { plan ->
        val day = today.toString()
        plan.copy(review = next?.toString(), reviewed = if (plan.isDue(today) && plan.reviewed.lastOrNull() != day) plan.reviewed + day else plan.reviewed)
    }

    /** The soonest day from [day] on, itself included, on which something is to be looked at again. */
    fun nextReview(day: LocalDate): LocalDate? = plans.values.mapNotNull { it.review }.filter { it >= day.toString() }.minOrNull()?.let(LocalDate::parse)

    /** All of it as a text to keep or print. */
    fun exported(book: TazkiyahBook): String = buildList {
        add("Self Tazkiyah")
        for (entry in book.entries) {
            val answer = answers[entry.id]
            val plan = plans[entry.id]
            if (answer == null && plan == null) continue
            add(buildList {
                add(entry.title.en)
                if (answer != null) add("Answer: ${answer.title}")
                if (plan == null) return@buildList
                add("Working on it since ${plan.started}")
                val steps = book.steps.filter { it.id in plan.steps }
                if (steps.isNotEmpty()) add("Steps taken: ${steps.joinToString("; ") { it.name.en }}")
                if (plan.right != null) add("Another person’s right: ${plan.right.title}")
                plan.habit?.let(book::habit)?.let { add("Good habit instead: ${it.name.en}") }
                if (plan.note.isNotEmpty()) add("Note: ${plan.note}")
                for ((day, mark) in plan.days.toSortedMap()) add("$day: ${if (mark == Mark.Kept) "Kept away" else "Slipped"}")
                if (plan.reviewed.isNotEmpty()) add("Reviewed: ${plan.reviewed.joinToString()}")
                if (plan.review != null) add("Next review: ${plan.review}")
            }.joinToString("\n"))
        }
        for ((day, done) in habits.toSortedMap()) add("Good deeds, $day\n" + done.mapNotNull { book.habit(it)?.name?.en }.joinToString("\n"))
        for ((day, review) in reviews.toSortedMap()) add("Daily review, $day\n" + book.prompts.mapNotNull { prompt -> review[prompt.id]?.let { "${prompt.name.en}\n$it" } }.joinToString("\n"))
    }.joinToString("\n\n") + "\n"
}
