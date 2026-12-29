import Foundation

// Self Tazkiyah (issue #59): looking at oneself, repenting and building good habits. What is known about each practice comes with
// the app (Resources/tazkiyah.json, the same file for Android). What a person writes stays on this device: see TazkiyahStore.
// Nothing here judges a person. There is no score, and the matters of creed have nothing to tick.

struct TazkiyahBook: Decodable {
    struct Named: Decodable, Identifiable, Hashable {
        var id: String
        var name: DuaText
    }
    /// How grave a practice is, after the catalogue's own wording (`Entry.ruling`).
    struct Level: Decodable, Identifiable, Hashable {
        var id: String
        /// 5 is the gravest, 0 is not a sin.
        var rank: Int
        var name: DuaText
        var about: DuaText
    }
    struct Passage: Decodable, Hashable {
        var surah: Int
        var from: Int
        var to: Int
        var note: DuaText?
        var numbers: String { from == to ? "\(surah):\(from)" : "\(surah):\(from)–\(to)" }
    }
    struct Entry: Decodable, Identifiable, Hashable {
        /// Kept with what a person writes, so it must stay: "TZ-012".
        var id: String
        var category: String
        var level: String
        /// Whether one may ask oneself about it. Not for matters of creed, which are only to read.
        var assess: Bool
        /// Whether it takes something from another person, whose right is then to be restored.
        var rights: Bool
        var ar: String
        var title: DuaText
        /// The classification as the catalogue words it.
        var ruling: DuaText
        var question: DuaText
        var answer: DuaText
        /// What it does not mean, and its exceptions.
        var note: DuaText?
        var quran: [Passage]
        /// Book and number, as `HadithLibrary.find` takes them: "Muslim 2589".
        var hadith: [String]
        /// Why there is no hadith, where there is none.
        var hadithNote: DuaText?
        var habits: [String]
    }

    var version: String
    /// Whether a scholar has approved the texts. Until then every page says that they are a draft.
    var reviewed: Bool
    var review: DuaText
    var about: DuaText
    var restitution: DuaText
    var support: DuaText
    /// The entries that show `support` first.
    var supportFor: [String]
    var mercy: DuaText
    var tawbahQuran: [Passage]
    var categories: [Named]
    var levels: [Level]
    var steps: [Named]
    var habits: [Named]
    var prompts: [Named]
    var entries: [Entry]

    static let shared: TazkiyahBook = Bundle.main.decode("tazkiyah.json")

    func entry(_ id: String) -> Entry? { entries.first { $0.id == id } }
    func level(_ entry: Entry) -> Level? { levels.first { $0.id == entry.level } }
    func habit(_ id: String) -> Named? { habits.first { $0.id == id } }
    var assessed: [Entry] { entries.filter(\.assess) }
    /// The steps of repentance for an entry: restoring rights only where there may be some.
    func steps(for entry: Entry) -> [Named] { steps.filter { $0.id != "restore" || entry.rights } }

    /// Those with all the words, in any language, in a category and of a level where one is chosen.
    func find(_ query: String, category: String? = nil, level: String? = nil) -> [Entry] {
        let words = Self.plain(query).split(separator: " ")
        return entries.filter { entry in
            guard category == nil || entry.category == category, level == nil || entry.level == level else { return false }
            guard !words.isEmpty else { return true }
            let texts = [entry.title, entry.question, entry.answer].flatMap { [$0.en, $0.ro, $0.ur] } + [entry.ar]
            let text = Self.plain(texts.joined(separator: " "))
            return words.allSatisfy { text.contains($0) }
        }
    }

    private static func plain(_ text: String) -> String {
        text.replacingOccurrences(of: "’", with: "'").folding(options: [.caseInsensitive, .diacriticInsensitive], locale: Locale(identifier: "en"))
    }
}

/// A day on this device's calendar, written "2026-12-29". The order of the texts is that of the days.
enum TazkiyahDay {
    private static func calendar(_ zone: TimeZone) -> Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        return calendar
    }

    static func of(_ date: Date, in zone: TimeZone = .current) -> String {
        let parts = calendar(zone).dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", parts.year ?? 0, parts.month ?? 0, parts.day ?? 0)
    }

    /// Noon of the day, which no change of the clock moves to another.
    static func date(_ day: String, in zone: TimeZone = .current) -> Date? {
        let parts = day.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3 else { return nil }
        return calendar(zone).date(from: DateComponents(year: parts[0], month: parts[1], day: parts[2], hour: 12))
    }

    static func add(_ days: Int, to day: String, in zone: TimeZone = .current) -> String {
        guard let date = date(day, in: zone), let other = calendar(zone).date(byAdding: .day, value: days, to: date) else { return day }
        return of(other, in: zone)
    }
}

/// Everything a person wrote and ticked.
struct TazkiyahRecord: Codable, Equatable {
    enum Answer: String, Codable, CaseIterable { case applies, unsure, no, skip }
    /// Whether another person's right is involved.
    enum Right: String, Codable, CaseIterable { case yes, no, unsure }
    /// How a day went with something one is working on, in one's own words: not a judgement.
    enum Mark: String, Codable { case kept, slipped }

    struct Plan: Codable, Equatable {
        var started: String
        /// The ids of the steps of repentance that were taken.
        var steps: [String] = []
        var right: Right?
        var note = ""
        /// The good habit chosen in place of it.
        var habit: String?
        /// When to look at it again.
        var review: String?
        /// The days on which it was looked at again.
        var reviewed: [String] = []
        var days: [String: Mark] = [:]

        mutating func toggle(step: String) {
            if let index = steps.firstIndex(of: step) { steps.remove(at: index) } else { steps.append(step) }
        }

        func isDue(on day: String) -> Bool { review.map { $0 <= day } ?? false }
        /// How often each mark was set in the last days, today included.
        func count(_ mark: Mark, last days: Int, today: String) -> Int {
            let from = TazkiyahDay.add(1 - days, to: today)
            return self.days.filter { $0.key >= from && $0.key <= today && $0.value == mark }.count
        }
    }

    var answers: [String: Answer] = [:]
    var plans: [String: Plan] = [:]
    /// The good habits done on each day.
    var habits: [String: [String]] = [:]
    /// The answers of each day's review, by the id of the question.
    var reviews: [String: [String: String]] = [:]

    var isEmpty: Bool { self == TazkiyahRecord() }

    /// The first question without an answer.
    func next(in book: TazkiyahBook) -> TazkiyahBook.Entry? { book.assessed.first { answers[$0.id] == nil } }
    func answered(in book: TazkiyahBook) -> Int { book.assessed.filter { answers[$0.id] != nil }.count }

    /// What is being worked on: those to look at again first, then the latest.
    func working(in book: TazkiyahBook, today: String) -> [TazkiyahBook.Entry] {
        book.entries.filter { plans[$0.id] != nil }.sorted { one, other in
            let a = plans[one.id]!, b = plans[other.id]!
            if a.isDue(on: today) != b.isDue(on: today) { return a.isDue(on: today) }
            return (b.started, one.id) < (a.started, other.id)
        }
    }

    mutating func toggle(habit: String, on day: String) {
        var done = habits[day] ?? []
        if let index = done.firstIndex(of: habit) { done.remove(at: index) } else { done.append(habit) }
        habits[day] = done.isEmpty ? nil : done
    }

    /// Sets how a day went; the same again takes it back.
    mutating func mark(_ mark: Mark, for entry: String, on day: String) {
        guard var plan = plans[entry] else { return }
        plan.days[day] = plan.days[day] == mark ? nil : mark
        plans[entry] = plan
    }

    mutating func write(_ text: String, for prompt: String, on day: String) {
        var review = reviews[day] ?? [:]
        review[prompt] = text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : text
        reviews[day] = review.isEmpty ? nil : review
    }

    /// Looked at again on a day: the next time is chosen anew.
    mutating func look(at entry: String, on day: String, next: String?) {
        guard var plan = plans[entry] else { return }
        if plan.reviewed.last != day { plan.reviewed.append(day) }
        plan.review = next
        plans[entry] = plan
    }

    /// The soonest day from this one on, itself included, on which something is to be looked at again.
    func nextReview(from day: String) -> String? { reviews(from: day).first }
    /// The days still to come on which a plan is looked at again, the soonest first, each once.
    func reviews(from day: String) -> [String] { Set(plans.values.compactMap(\.review).filter { $0 >= day }).sorted() }

    /// All of it as a text to keep or print.
    func exported(from book: TazkiyahBook) -> String {
        var parts = ["Self Tazkiyah"]
        for entry in book.entries {
            guard answers[entry.id] != nil || plans[entry.id] != nil else { continue }
            var lines = [entry.title.en]
            if let answer = answers[entry.id] { lines.append("Answer: \(answer.title)") }
            if let plan = plans[entry.id] {
                lines.append("Working on it since \(plan.started)")
                let steps = book.steps.filter { plan.steps.contains($0.id) }.map(\.name.en)
                if !steps.isEmpty { lines.append("Steps taken: \(steps.joined(separator: "; "))") }
                if let right = plan.right { lines.append("Another person’s right: \(right.title)") }
                if let habit = plan.habit.flatMap(book.habit) { lines.append("Good habit instead: \(habit.name.en)") }
                if !plan.note.isEmpty { lines.append("Note: \(plan.note)") }
                for day in plan.days.keys.sorted() { lines.append("\(day): \(plan.days[day] == .kept ? "Kept away" : "Slipped")") }
                if !plan.reviewed.isEmpty { lines.append("Reviewed: \(plan.reviewed.joined(separator: ", "))") }
                if let review = plan.review { lines.append("Next review: \(review)") }
            }
            parts.append(lines.joined(separator: "\n"))
        }
        for day in habits.keys.sorted() {
            parts.append("Good deeds, \(day)\n" + (habits[day] ?? []).compactMap { book.habit($0)?.name.en }.joined(separator: "\n"))
        }
        for day in reviews.keys.sorted() {
            parts.append("Daily review, \(day)\n" + book.prompts.compactMap { prompt in reviews[day]?[prompt.id].map { "\(prompt.name.en)\n\($0)" } }.joined(separator: "\n"))
        }
        return parts.joined(separator: "\n\n") + "\n"
    }
}

extension TazkiyahRecord.Answer {
    var title: String {
        switch self {
        case .applies: "Applies to me"
        case .unsure: "Unsure"
        case .no: "Does not apply"
        case .skip: "Prefer not to answer"
        }
    }
}

extension TazkiyahRecord.Right {
    var title: String {
        switch self {
        case .yes: "Yes"
        case .no: "No"
        case .unsure: "Unsure"
        }
    }
}
