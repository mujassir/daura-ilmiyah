import Foundation

/// The demo: three easy questions played on this device alone, so that anyone can try the quiz at any time.
/// It takes the server's part towards a `QuizPlay`, by the device's own steady counter. Nothing is sent, and nothing is kept.
/// The questions are common knowledge and none is from Learn Salah, so they give nothing of a real round away.
struct QuizDemo: Equatable {
    struct Item: Equatable {
        var text: QuizText
        var options: [QuizOption]
        var correct: String
    }

    /// Only for the order of the options. No round of the server has this id.
    static let round = "demo"
    /// The countdown before the first question.
    static let lead: Int64 = 5000
    static let answer: Int64 = 15_000
    /// As long as the server's own, between two questions.
    static let pause: Int64 = 2000

    static let items = [
        item("How many prayers are obligatory each day?", "دن میں کتنی نمازیں فرض ہیں؟", "Din mein kitni namazein farz hain?", right: "c",
             ("Three", "تین", "Teen"), ("Four", "چار", "Chaar"), ("Five", "پانچ", "Paanch"), ("Six", "چھ", "Chhe")),
        item("Which prayer is prayed at dawn, before sunrise?", "طلوعِ آفتاب سے پہلے کون سی نماز پڑھی جاتی ہے؟", "Suraj nikalne se pehle kaun si namaz parhi jati hai?", right: "a",
             ("Fajr", "فجر", "Fajr"), ("Dhuhr", "ظہر", "Zuhr"), ("Asr", "عصر", "Asr"), ("Isha", "عشاء", "Isha")),
        item("How many rak’ahs are in the obligatory Maghrib prayer?", "مغرب کی فرض نماز میں کتنی رکعتیں ہیں؟", "Maghrib ki farz namaz mein kitni rak’atein hain?", right: "b",
             ("Two", "دو", "Do"), ("Three", "تین", "Teen"), ("Four", "چار", "Chaar"), ("Five", "پانچ", "Paanch")),
    ]

    private static func item(_ en: String, _ ur: String, _ roman: String, right: String, _ options: (String, String, String)...) -> Item {
        Item(text: QuizText(en: en, ur: ur, roman: roman),
             options: zip(["a", "b", "c", "d"], options).map { QuizOption(id: $0, text: QuizText(en: $1.0, ur: $1.1, roman: $1.2)) }, correct: right)
    }

    private(set) var play = QuizPlay()
    let startsAt: Int64
    /// The answers given, by the number of the question.
    private(set) var choices: [Int: String] = [:]
    /// How many of its moments are over: each question opens and closes, and then the demo ends.
    private var done = 0

    init(now: Int64) {
        startsAt = now + Self.lead
        play.hear(.welcome(QuizWelcome(startsAt: startsAt, key: "", joined: nil, total: Self.items.count, languages: nil, me: .init(name: "", registered: false, enrolled: false))))
    }

    private func opens(_ index: Int) -> Int64 { startsAt + Int64(index) * (Self.answer + Self.pause) }

    /// When the next thing happens. nil after the end.
    var wakes: Int64? {
        let index = done / 2
        if index >= Self.items.count { return done == 2 * Self.items.count ? opens(index) : nil }
        return opens(index) + (done % 2 == 0 ? 0 : Self.answer)
    }

    /// Does what is due by now. After a long time away that can be several things at once.
    mutating func pass(now: Int64) {
        while let time = wakes, now >= time {
            let index = done / 2
            if index >= Self.items.count {
                play.hear(.finished)
            } else if done % 2 == 0 {
                let item = Self.items[index]
                play.hear(.question(QuizQuestion(index: index, total: Self.items.count, text: item.text, options: item.options, opensAt: time, closesAt: time + Self.answer)))
            } else {
                play.hear(.closed(QuizClosed(index: index, yourChoice: choices[index], until: opens(index + 1))))
            }
            done += 1
        }
    }

    /// The first tap on an open question is final, as in a round.
    mutating func tap(_ option: String, now: Int64) {
        pass(now: now)
        guard play.tap(option, now: now), let index = play.question?.index else { return }
        choices[index] = option
        play.hear(.accepted(index: index, choice: option))
    }

    /// What the server would send after a round, without winners and without points that count for anything.
    var results: QuizResults {
        let review = Self.items.enumerated().map { index, item in
            QuizResults.Review(index: index, text: item.text, options: item.options, correct: item.correct, yourChoice: choices[index], chapter: nil, lesson: nil)
        }
        let right = review.count { $0.yourChoice == $0.correct }
        return QuizResults(roundId: Self.round, title: "Demo", startsAt: startsAt, questions: review.count, prizePlayers: nil, languages: nil, winners: [],
                           me: .init(name: "", registered: false, enrolled: false, points: 0, right: right, total: review.count, averageMs: nil, place: nil), review: review)
    }
}
