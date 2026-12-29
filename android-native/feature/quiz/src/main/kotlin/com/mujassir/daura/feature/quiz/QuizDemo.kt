package com.mujassir.daura.feature.quiz

/**
 * The demo: three easy questions played on this phone alone, so that anyone can try the quiz at any time. It takes the
 * server's part and makes the [LiveState] of a round, by the phone's own running time. Nothing is sent, and nothing is kept.
 * The questions are common knowledge and none is from Learn Salah, so they give nothing of a real round away.
 */
internal data class QuizDemo(
    val state: LiveState, val startsAt: Long, /** For the order of the answers. */ val device: String,
    /** The answers given, by the number of the question. */
    val choices: Map<Int, String> = emptyMap(),
    /** How many of its moments are over: each question opens and closes, and then the demo ends. */
    private val done: Int = 0,
) {
    class Item(val text: QuizText, val options: List<QuizOption>, val correct: String)

    private fun opens(index: Int) = startsAt + index * (ANSWER + PAUSE)

    /** When the next thing happens. null after the end. */
    val wakes: Long? get() {
        val index = done / 2
        return if (index >= items.size) opens(index).takeIf { done == 2 * items.size } else opens(index) + if (done % 2 == 0) 0 else ANSWER
    }

    val isOver get() = state.stage == LiveState.Stage.Finished

    /** Does what is due by now. After a long time away that can be several things at once. */
    fun pass(now: Long): QuizDemo {
        var one = this
        while (true) {
            val time = one.wakes?.takeIf { now >= it } ?: return one
            val index = one.done / 2
            val next = when {
                index >= items.size -> one.state.copy(stage = LiveState.Stage.Finished)
                one.done % 2 == 0 -> items[index].let {
                    one.state.copy(stage = LiveState.Stage.Question, question = LiveQuestion(index, items.size, it.text, it.options.shuffledFor(device, ROUND, index), time, time + ANSWER))
                }
                else -> one.state.copy(question = one.state.question?.copy(isClosed = true, pauseUntil = time + PAUSE))
            }
            one = one.copy(state = next, done = one.done + 1)
        }
    }

    /** The first tap on an open question is final, as in a round. */
    fun choose(index: Int, option: String, now: Long): QuizDemo {
        val one = pass(now)
        val question = one.state.question?.takeIf {
            one.state.stage == LiveState.Stage.Question && it.index == index && it.choice == null && !it.isClosed && now < it.closesAt && it.options.any { each -> each.id == option }
        } ?: return one
        return one.copy(state = one.state.copy(question = question.copy(choice = option, isSent = true)), choices = one.choices + (index to option))
    }

    /** What the server would send after a round, without winners and without points that count for anything. */
    val results: QuizResults get() {
        val review = items.mapIndexed { index, it -> QuizResults.Reviewed(index, it.text, it.options, it.correct, choices[index]) }
        return QuizResults(ROUND, "Demo", startsAt, review.size, me = QuizResults.Mine(right = review.count { it.yourChoice == it.correct }, total = review.size), review = review, languages = LANGUAGES)
    }

    companion object {
        /** Only for the order of the answers. No round of the server has this id. */
        const val ROUND = "demo"
        /** The countdown before the first question. */
        const val LEAD = 5_000L
        const val ANSWER = 20_000L
        /** As long as the server's own, between two questions. */
        const val PAUSE = 2_000L
        val LANGUAGES = listOf("en", "ur", "roman")

        val items = listOf(
            item("How many prayers are obligatory each day?", "دن میں کتنی نمازیں فرض ہیں؟", "Din mein kitni namazein farz hain?", "c",
                Triple("Three", "تین", "Teen"), Triple("Four", "چار", "Chaar"), Triple("Five", "پانچ", "Paanch"), Triple("Six", "چھ", "Chhe")),
            item("Which prayer is prayed at dawn, before sunrise?", "طلوعِ آفتاب سے پہلے کون سی نماز پڑھی جاتی ہے؟", "Suraj nikalne se pehle kaun si namaz parhi jati hai?", "a",
                Triple("Fajr", "فجر", "Fajr"), Triple("Dhuhr", "ظہر", "Zuhr"), Triple("Asr", "عصر", "Asr"), Triple("Isha", "عشاء", "Isha")),
            item("How many rak’ahs are in the obligatory Maghrib prayer?", "مغرب کی فرض نماز میں کتنی رکعتیں ہیں؟", "Maghrib ki farz namaz mein kitni rak’atein hain?", "b",
                Triple("Two", "دو", "Do"), Triple("Three", "تین", "Teen"), Triple("Four", "چار", "Chaar"), Triple("Five", "پانچ", "Paanch")),
        )

        private fun item(en: String, ur: String, roman: String, correct: String, vararg options: Triple<String, String, String>) =
            Item(QuizText(en, ur, roman), options.mapIndexed { index, it -> QuizOption("${'a' + index}", QuizText(it.first, it.second, it.third)) }, correct)

        /** The first question opens on a full second, where the screens count from. */
        fun start(now: Long, device: String): QuizDemo {
            val startsAt = (now + LEAD + 999) / 1000 * 1000
            return QuizDemo(LiveState(ROUND, LiveState.Stage.Waiting, isConnected = true, startsAt = startsAt, total = items.size, languages = LANGUAGES), startsAt, device)
        }
    }
}
