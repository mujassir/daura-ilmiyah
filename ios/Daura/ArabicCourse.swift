import Foundation

// Learn Arabic (issue #62): a course of four books. The text comes with the app, made from the website's course by
// tools/arabic_course.py. Only Foundation here, so that the scores and the order of lessons are easy to test.

/// The same words in Arabic, English and Urdu.
struct ArabicWords: Codable, Hashable {
    var ar: String?
    var en: String
    /// Urdu in Latin letters.
    var ur: String
    /// Urdu in its own letters, with the Arabic words in it as {words}. nil where it is not written yet.
    var urdu: String?
}

/// Words quoted from the Qur'an, from one word of an ayah to another. Each place is an ayah and a word in it, from 1.
struct ArabicQuote: Codable, Hashable {
    var s: Int
    var from: [Int]
    var to: [Int]
    var name: String

    var reference: String { from[0] == to[0] ? "\(name) \(s):\(from[0])" : "\(name) \(s):\(from[0])–\(to[0])" }
}

/// A line of a dialogue or text, or a word to learn.
struct ArabicLine: Codable, Hashable {
    enum Part: String, Codable { case male = "m", female = "f", everyone = "all" }

    /// Who says it, in Arabic. Words have none.
    var who: String?
    /// Whose part it is in a dialogue; nil for a text or an example, which nobody says.
    var part: Part?
    var ar: String
    /// How it is said, in Latin letters.
    var tr: String?
    var en: String
    var ur: String
    var urdu: String?
    /// quran, hadith or poem.
    var src: String?
    var audio: String?
    var quran: [ArabicQuote]?

    /// The same everywhere the line's sound is the same.
    var sound: String { audio ?? ar }
    var meaning: ArabicWords { ArabicWords(en: en, ur: ur, urdu: urdu) }
}

struct ArabicQuestion: Codable, Hashable {
    var q: ArabicWords
    /// In Arabic, or in English and Roman Urdu: "Fine / Theek".
    var options: [String]
    /// The options in Urdu's own letters; nil for those in Arabic or not written yet.
    var urduOptions: [String?]?
    var answer: Int

    func urdu(_ option: Int) -> String? { urduOptions.flatMap { $0.indices.contains(option) ? $0[option] : nil } }
    /// An option in English or in Roman Urdu only. One in Arabic, which has no Urdu, can have a stroke of its own and stays whole.
    func latin(_ option: Int, isUrdu: Bool) -> String {
        let whole = options[option], parts = whole.components(separatedBy: " / ")
        guard urdu(option) != nil, parts.count == 2 else { return whole }
        // Arabic with its meaning after it: "في الغُرْفَة (in the room / kamre mein)".
        if let open = parts[0].lastIndex(of: "("), !parts[0][open...].contains(")") {
            return isUrdu ? parts[0][...open] + parts[1] : parts[0] + ")"
        }
        return parts[isUrdu ? 1 : 0]
    }
}

struct ArabicLesson: Codable, Identifiable, Hashable {
    var n: Int
    var title: ArabicWords
    var intro: ArabicWords
    var dialogue: [ArabicLine]?
    var words: [ArabicLine]?
    var quiz: [ArabicQuestion]
    var id: Int { n }
}

/// A unit as the lists show it. Its lessons' text is in a file of its own.
struct ArabicUnit: Codable, Identifiable, Hashable {
    struct Listed: Codable, Identifiable, Hashable {
        var n: Int
        var title: ArabicWords
        var lines: Int
        var words: Int
        var questions: Int
        var id: Int { n }
    }

    var id: String
    var book: Int
    var unit: Int
    var title: ArabicWords
    /// The size of its clips.
    var bytes: Int
    var lessons: [Listed]
}

/// One lesson, or with lesson 0 a unit's test. Its key is the one the website uses.
struct ArabicPlace: Codable, Hashable, Identifiable {
    var unit: String
    var lesson: Int
    var isTest: Bool { lesson == 0 }
    var key: String { "\(unit)-\(isTest ? "test" : String(lesson))" }
    var id: String { key }
}

/// A link to a lesson's dialogue. It opens the app on either kind of phone, or a page about it without the app.
extension ArabicPlace {
    // The same as the Android app's. The website and both apps must agree on it, and links already sent must go on working.
    private static let page = "https://mujassir.com/daura-ilmiyah/arabic"
    var link: String { "\(Self.page)/?lesson=\(key)" }

    /// Whether a link is about Learn Arabic: one that was shared, or the page's own `daura://arabic`.
    static func isLink(_ url: URL) -> Bool {
        var start = String(url.absoluteString.prefix { $0 != "?" && $0 != "#" })
        while start.hasSuffix("/") { start.removeLast() }
        return start == page || start == "daura://arabic"
    }

    /// The lesson a link is for, if the course has it.
    init?(link url: URL) {
        guard Self.isLink(url),
              let key = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first(where: { $0.name == "lesson" })?.value,
              let found = key.wholeMatch(of: /(b[0-9]{1,2}u[0-9]{1,3})-([1-9][0-9]{0,2})/), let lesson = Int(found.2) else { return nil }
        self.init(unit: String(found.1), lesson: lesson)
        guard ArabicCourse.unit(unit)?.lessons.contains(where: { $0.n == lesson }) == true else { return nil }
    }
}

enum ArabicCourse {
    static let books = 1...4
    static let bookNames = ["الكِتابُ الأَوَّل", "الكِتابُ الثّاني", "الكِتابُ الثّالِث", "الكِتابُ الرّابِع"]
    static func bookName(_ book: Int) -> String { bookNames[min(max(book, 1), 4) - 1] }

    static let folder = Bundle.main.resourceURL!.appendingPathComponent("arabic", isDirectory: true)
    static let units: [ArabicUnit] = load("index") ?? []

    static func units(in book: Int) -> [ArabicUnit] { units.filter { $0.book == book } }
    static func unit(_ id: String) -> ArabicUnit? { units.first { $0.id == id } }

    private struct Whole: Codable { var lessons: [ArabicLesson] }
    static func lessons(_ unit: String) -> [ArabicLesson] { (load(unit) as Whole?)?.lessons ?? [] }

    private static func load<T: Decodable>(_ name: String) -> T? {
        (try? Data(contentsOf: folder.appendingPathComponent("\(name).json"))).flatMap { try? JSONDecoder().decode(T.self, from: $0) }
    }

    /// What comes after a lesson: the next one, after the last the unit's test, and after that the next unit.
    static func next(after place: ArabicPlace, in units: [ArabicUnit] = units) -> ArabicPlace? {
        guard let index = units.firstIndex(where: { $0.id == place.unit }) else { return nil }
        if place.isTest {
            guard index + 1 < units.count, let first = units[index + 1].lessons.first else { return nil }
            return ArabicPlace(unit: units[index + 1].id, lesson: first.n)
        }
        let after = units[index].lessons.first { $0.n > place.lesson }
        return ArabicPlace(unit: place.unit, lesson: after?.n ?? 0)
    }

    /// The questions of a quiz: a lesson's own, or ten from the whole unit.
    static func questions(_ lessons: [ArabicLesson], for place: ArabicPlace) -> [ArabicQuestion] {
        place.isTest ? Array(lessons.flatMap(\.quiz).shuffled().prefix(10))
            : (lessons.first { $0.n == place.lesson }?.quiz ?? []).shuffled()
    }
}

/// Scores as on the website: whole percents, the best one kept.
enum ArabicScore {
    static let enough = 60
    static func percent(right: Int, of total: Int) -> Int { total > 0 ? Int((Double(right) / Double(total) * 100).rounded()) : 0 }
    static func stars(_ percent: Int?) -> Int { percent.map { $0 >= 90 ? 3 : $0 >= enough ? 2 : 1 } ?? 0 }
}

/// What a person has done in the course.
struct ArabicProgress: Codable, Equatable {
    /// The best score of each lesson and test, by its key.
    var scores: [String: Int] = [:]
    /// The days a quiz was finished, as 2026-12-23.
    var days: Set<String> = []
    /// The lesson opened last.
    var last: ArabicPlace?
    var opened = false

    mutating func record(_ percent: Int, for place: ArabicPlace, on date: Date = Date(), calendar: Calendar = .current) {
        scores[place.key] = max(scores[place.key] ?? 0, min(100, max(0, percent)))
        days.insert(Self.day(date, calendar))
    }

    func score(_ place: ArabicPlace) -> Int? { scores[place.key] }
    func isDone(_ place: ArabicPlace) -> Bool { (score(place) ?? 0) >= ArabicScore.enough }

    func done(_ unit: ArabicUnit) -> Int { unit.lessons.count { isDone(ArabicPlace(unit: unit.id, lesson: $0.n)) } }
    func share(_ units: [ArabicUnit]) -> Double {
        let total = units.reduce(0) { $0 + $1.lessons.count }
        return total > 0 ? Double(units.reduce(0) { $0 + done($1) }) / Double(total) : 0
    }

    /// The words of the lessons done.
    func words(_ units: [ArabicUnit]) -> Int {
        units.reduce(0) { sum, unit in
            sum + unit.lessons.filter { isDone(ArabicPlace(unit: unit.id, lesson: $0.n)) }.reduce(0) { $0 + $1.words }
        }
    }

    var stars: Int { scores.values.reduce(0) { $0 + ArabicScore.stars($1) } }

    /// The first lesson of a unit not done yet; the first one once all are.
    func next(in unit: ArabicUnit) -> ArabicPlace {
        let lesson = unit.lessons.first { !isDone(ArabicPlace(unit: unit.id, lesson: $0.n)) } ?? unit.lessons[0]
        return ArabicPlace(unit: unit.id, lesson: lesson.n)
    }

    /// Where to go on: the lesson opened last, or what follows it once that is done.
    func resume(in units: [ArabicUnit]) -> ArabicPlace? {
        guard let last, units.contains(where: { $0.id == last.unit }) else {
            return units.first.flatMap { unit in unit.lessons.first.map { ArabicPlace(unit: unit.id, lesson: $0.n) } }
        }
        return isDone(last) ? ArabicCourse.next(after: last, in: units) ?? last : last
    }

    /// Days in a row up to today. Yesterday's streak still stands until today is over.
    func streak(on date: Date = Date(), calendar: Calendar = .current) -> Int {
        var day = date, count = 0
        if !days.contains(Self.day(day, calendar)) { day = calendar.date(byAdding: .day, value: -1, to: day)! }
        while days.contains(Self.day(day, calendar)) {
            count += 1
            day = calendar.date(byAdding: .day, value: -1, to: day)!
        }
        return count
    }

    static func day(_ date: Date, _ calendar: Calendar) -> String {
        // The same names whatever calendar the device shows.
        var gregorian = Calendar(identifier: .gregorian)
        gregorian.timeZone = calendar.timeZone
        let parts = gregorian.dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", parts.year!, parts.month!, parts.day!)
    }
}

/// Finds words and lessons whatever the vowel marks, the spelling of alef, or the dots under Latin letters.
enum ArabicSearch {
    struct Hit: Identifiable, Hashable {
        enum Kind: String { case unit = "Unit", lesson = "Lesson", word = "Word", line = "Sentence" }
        var id: Int
        var kind: Kind
        var place: ArabicPlace
        var ar: String
        var words: ArabicWords
        var text: String
    }

    static func plain(_ text: String) -> String {
        let folded = text.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: Locale(identifier: "en"))
        var result = String.UnicodeScalarView()
        for scalar in folded.unicodeScalars {
            switch scalar.value {
            case 0x64B...0x65F, 0x670, 0x640, 0x27, 0x2BE, 0x2BF, 0x2018, 0x2019: continue
            case 0x622, 0x623, 0x625, 0x671: result.append("ا")
            case 0x649: result.append("ي")
            case 0x629: result.append("ه")
            default: result.append(scalar)
            }
        }
        return String(result)
    }

    /// The whole course, once: a fraction of a second, away from the main thread.
    static func index() -> [Hit] {
        var hits: [Hit] = []
        func add(_ kind: Hit.Kind, _ place: ArabicPlace, _ ar: String, _ words: ArabicWords, _ tr: String = "") {
            hits.append(Hit(id: hits.count, kind: kind, place: place, ar: ar, words: words, text: plain("\(ar) | \(words.en) | \(words.ur) | \(tr) | \(words.urdu ?? "")")))
        }
        for unit in ArabicCourse.units {
            add(.unit, ArabicPlace(unit: unit.id, lesson: unit.lessons.first?.n ?? 1), unit.title.ar ?? "", unit.title)
            for lesson in ArabicCourse.lessons(unit.id) {
                let place = ArabicPlace(unit: unit.id, lesson: lesson.n)
                add(.lesson, place, lesson.title.ar ?? "", lesson.title)
                for word in lesson.words ?? [] { add(.word, place, word.ar, word.meaning, word.tr ?? "") }
                for line in lesson.dialogue ?? [] { add(.line, place, line.ar, line.meaning, line.tr ?? "") }
            }
        }
        return hits
    }

    static func find(_ query: String, in index: [Hit], limit: Int = 80) -> [Hit] {
        let wanted = plain(query.trimmingCharacters(in: .whitespacesAndNewlines))
        guard !wanted.isEmpty else { return [] }
        var seen: Set<String> = [], found: [Hit] = []
        for hit in index where hit.text.contains(wanted) && seen.insert(hit.ar + hit.place.key).inserted {
            found.append(hit)
            if found.count == limit { break }
        }
        return found
    }
}

// MARK: - Practising a dialogue

/// What one person says in a dialogue: the male or the female part, or speakers by name if all are men or all are women.
struct ArabicSide: Hashable {
    let part: ArabicLine.Part
    /// Only if the part alone does not tell them apart. One partner can have several, if there are more than two speakers.
    var names: [String] = []
    /// Of two partners by name, the one who does not begin: shown in the other colour.
    var isSecond = false

    /// What both say together, or everything when someone practises alone.
    static let everyone = ArabicSide(part: .everyone)

    var who: String? { names.isEmpty ? nil : names.joined(separator: "، ") }

    func says(_ line: ArabicLine) -> Bool {
        line.part == .everyone || (line.part == part && (names.isEmpty || line.who.map(names.contains) == true))
    }

    /// The two sides of a dialogue: male and female, or else its speakers by name, shared out between two. None if only one speaks.
    static func both(_ lines: [ArabicLine]) -> [ArabicSide] {
        let people = lines.filter { $0.part == .male || $0.part == .female }
        let parts = Set(people.compactMap(\.part))
        if parts.count == 2 { return [ArabicSide(part: .male), ArabicSide(part: .female)] }
        let turns = people.compactMap(\.who)
        var names: [String] = []
        for who in turns where !names.contains(who) { names.append(who) }
        guard let part = parts.first, (2...10).contains(names.count) else { return [] }
        // Of all the ways to share them out, the one where the partners answer each other most, and then the most even one.
        // The first speaker is always on the first side; a bit says who is on the second.
        let order = turns.map { names.firstIndex(of: $0)! }
        func cost(_ second: Int) -> (Int, Int) {
            let isSecond = order.map { second >> $0 & 1 == 1 }
            let repeats = zip(isSecond, isSecond.dropFirst()).filter { $0 == $1 }.count
            return (repeats, abs(isSecond.count - 2 * isSecond.filter { $0 }.count))
        }
        let best = stride(from: 2, to: 1 << names.count, by: 2).min { cost($0) < cost($1) }!
        func side(_ isSecond: Bool) -> ArabicSide {
            ArabicSide(part: part, names: names.indices.filter { (best >> $0 & 1 == 1) == isSecond }.map { names[$0] }, isSecond: isSecond)
        }
        return [side(false), side(true)]
    }

    /// What one person can take while the app says the rest: a side, or any speaker of a side with several, in the colour of that side.
    static func alone(_ lines: [ArabicLine]) -> [ArabicSide] {
        let sides = both(lines)
        guard sides.contains(where: { $0.names.count > 1 }) else { return sides }
        var all: [ArabicSide] = []
        for line in lines {
            guard let who = line.who, let side = sides.first(where: { $0.names.contains(who) }), !all.contains(where: { $0.names == [who] }) else { continue }
            all.append(ArabicSide(part: side.part, names: [who], isSecond: side.isSecond))
        }
        return all
    }
}

/// Who says which line when a dialogue is practised.
enum ArabicRoles: Hashable {
    /// One person says every line.
    case myself
    /// One person takes a side, and the app says the rest.
    case side(ArabicSide)
    /// Two people, each with a side.
    case partners

    /// Who says a line: one of the two `sides`, everyone, or nil for the app.
    func speaker(_ line: ArabicLine, of sides: [ArabicSide]) -> ArabicSide? {
        switch self {
        case .myself: .everyone
        case .side(let mine): mine.says(line) ? mine : nil
        case .partners: line.part == .everyone ? .everyone : sides.first { $0.says(line) }
        }
    }
}
