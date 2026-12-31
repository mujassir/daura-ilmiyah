import CryptoKit
import Foundation

// Daura Live Quiz without its screens: what the server says (the contract is web-admin/API.md, with the decisions beside it),
// the server's time, the card's states and the plan of the reminders. Foundation only, so that DauraTests can check it.

// MARK: - What the server says

/// A text in the three languages of Learn Salah.
struct QuizText: Codable, Hashable {
    var en: String
    var ur: String
    var roman: String

    init(en: String, ur: String = "", roman: String = "") { (self.en, self.ur, self.roman) = (en, ur, roman) }

    init(from decoder: Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        en = try values.decodeIfPresent(String.self, forKey: .en) ?? ""
        ur = try values.decodeIfPresent(String.self, forKey: .ur) ?? ""
        roman = try values.decodeIfPresent(String.self, forKey: .roman) ?? ""
    }

    /// In this language, or in the first one the text has: a round holds only the languages allowed in it.
    func shown(_ language: SalahLanguage) -> (text: String, isUrdu: Bool) {
        for one in [language, .english, .urdu, .roman] {
            let text = switch one {
            case .english: en
            case .urdu: ur
            case .roman: roman
            }
            if !text.isEmpty { return (text, one == .urdu) }
        }
        return ("", false)
    }

    subscript(language: SalahLanguage) -> String { shown(language).text }
}

/// The languages an admin allows in a round, as the server writes them.
enum QuizLanguages {
    static func read(_ codes: [String]?) -> [SalahLanguage] {
        let known = (codes ?? []).compactMap { code -> SalahLanguage? in
            switch code {
            case "en": .english
            case "ur": .urdu
            case "roman": .roman
            default: nil
            }
        }
        return known.isEmpty ? [.english, .urdu, .roman] : known
    }

    /// The one selected at first: chosen in an earlier quiz, else that of Learn Salah, else Urdu on a phone in Urdu, else English, else the first allowed.
    static func pick(quiz: SalahLanguage?, learn: SalahLanguage?, isPhoneUrdu: Bool, from allowed: [SalahLanguage]) -> SalahLanguage {
        [quiz, learn, isPhoneUrdu ? .urdu : nil, .english].compactMap { $0 }.first(where: allowed.contains) ?? allowed.first ?? .english
    }

    static func name(_ language: SalahLanguage) -> String { language == .urdu ? "Urdu" : language.name }
}

struct QuizOption: Codable, Hashable, Identifiable {
    var id: String
    var text: QuizText
}

/// `GET /v1/next`
struct QuizNext: Codable, Equatable {
    struct Round: Codable, Equatable {
        enum State: String, Codable { case open, joining, running, finished, cancelled, unknown
            init(from decoder: Decoder) throws { self = try State(rawValue: decoder.singleValueContainer().decode(String.self)) ?? .unknown }
        }

        var id: String
        var startsAt: Int64
        var joinOpensAt: Int64
        var registerClosesAt: Int64
        var state: State
        var questions: Int
        var answerSeconds: Double
        var points: Int
        var joined: Int?
        var languages: [String]?
        /// The question that is on, counted from 0, and when it opened. Before the start it is the first one.
        struct Current: Codable, Equatable { var index: Int; var opensAt: Int64 }
        /// Missing from an older server, which lets nobody join after the start.
        var current: Current?

        /// The question that is on at this time, counted from 1.
        func question(at now: Int64) -> Int {
            let (index, opened) = current.map { ($0.index, $0.opensAt) } ?? (0, startsAt)
            return min(max(1, index + Int(max(0, now - opened) / max(1, each)) + 1), max(1, questions))
        }

        /// The pause after each question is fixed. Only the card and the calendar reckon with it: a round goes by what the server says.
        static let pause: Int64 = 2000
        /// How long a question and its pause take.
        var each: Int64 { Int64(answerSeconds * 1000) + Self.pause }
        /// When the round is over, if nothing delays it.
        var endsAt: Int64 { startsAt + Int64(questions) * each }
        /// The next round is told with its start only: joining opens as long before it as before this one.
        func opening(of start: Int64) -> Int64 { start - (startsAt - joinOpensAt) }
    }

    struct Following: Codable, Equatable {
        var id: String
        var startsAt: Int64
        var languages: [String]?
    }

    struct Me: Codable, Equatable {
        /// A quiz this player is registered for.
        struct Entry: Codable, Equatable {
            var id: String
            var title: String?
            var startsAt: Int64
            var joinOpensAt: Int64
            var enrolled: Bool?
            /// See `Me.approvesAt`.
            var approvesAt: Int64?
        }

        var name: String
        var email: String?
        var registered: Bool
        var enrolled: Bool
        var followingRegistered: Bool?
        /// All of them that are still to come, the soonest first.
        var rounds: [Entry]?
        /// An admin has put this player's email on the list of those who get a prize place without waiting.
        var invited: Bool?
        /// Registered for `round`, and to get the prize place at this time.
        var approvesAt: Int64?
    }

    /// The quiz the player is invited to: one tap registers them.
    func invitation(_ now: Int64) -> QuizTarget? {
        guard on, let me, me.invited == true, !me.registered, let round, round.state == .open, now < round.registerClosesAt else { return nil }
        return target
    }

    /// When the player gets the prize place in a quiz they are registered for, if it comes by itself and is not there yet.
    func approval(of id: String) -> Int64? {
        guard on, let me else { return nil }
        if let entry = me.rounds?.first(where: { $0.id == id }) { return entry.enrolled == true ? nil : entry.approvesAt ?? (id == round?.id && !me.enrolled ? me.approvesAt : nil) }
        return id == round?.id && me.registered && !me.enrolled ? me.approvesAt : nil
    }

    /// The prize place is on its way: a little longer than planned, or, offline, until the service has been asked after it was due.
    func isApproving(_ id: String, now: Int64) -> Bool { approval(of: id).map { now < $0 + QuizNews.patience || serverTime < $0 } ?? false }

    /// Whether the player is registered for it, and has the prize place.
    func isRegistered(for id: String) -> Bool {
        guard on, let me else { return false }
        return id == round?.id && me.registered || me.rounds?.contains { $0.id == id } ?? false
    }
    func isEnrolled(in id: String) -> Bool {
        guard on, let me else { return false }
        return id == round?.id && me.enrolled || me.rounds?.contains { $0.id == id && $0.enrolled == true } ?? false
    }

    /// A later quiz the player is registered for, while the card is about one they are not registered for.
    var alsoRegistered: Me.Entry? {
        guard on, let round, let me, let rounds = me.rounds else { return nil }
        // With a cancelled one, the card tells of the following one itself.
        if round.state == .cancelled { return rounds.first { $0.id != round.id && $0.id != following?.id } }
        return me.registered ? nil : rounds.first { $0.id != round.id && $0.startsAt > round.startsAt }
    }

    var serverTime: Int64
    var on: Bool
    var title: String
    var rules: QuizText?
    var round: Round?
    var following: Following?
    var lastResults: String?
    /// When the round of the last results was.
    var lastResultsStartsAt: Int64?
    var me: Me?
}

/// `POST /v1/register`
struct QuizRegistered: Decodable {
    var token: String?
    var me: QuizNext.Me?
}

/// `GET /v1/rounds/{id}/results`
struct QuizResults: Codable, Equatable {
    struct Winner: Codable, Hashable {
        var place: Int; var name: String; var points: Int
        /// False: not in the prize round, and only shown because fewer than three prize players had a point. An older server says nothing.
        var prize: Bool?
        var isPrize: Bool { prize ?? true }
    }
    struct Me: Codable, Equatable {
        var name: String
        var registered: Bool
        var enrolled: Bool
        var points: Int
        var right: Int
        var total: Int
        var averageMs: Double?
        var place: Int?
        /// The position of the first question they got: 0, or more for someone who joined late. `total` counts from there.
        var first: Int?
    }
    struct Review: Codable, Equatable, Identifiable {
        var index: Int
        var text: QuizText
        var options: [QuizOption]
        var correct: String
        var yourChoice: String?
        var chapter: Int?
        var lesson: String?
        var id: Int { index }
    }

    var roundId: String
    var title: String
    var startsAt: Int64
    var questions: Int
    /// How many enrolled players took part.
    var prizePlayers: Int?
    var languages: [String]?
    var winners: [Winner]
    var me: Me?
    var review: [Review]
    /// Missing from an older server, and null for someone without one.
    var certificate: QuizCertificate?

    /// Questions this player gave no answer to in time.
    var missed: Int { review.count { $0.yourChoice == nil } }
    var wrong: Int { max(0, (me?.total ?? 0) - (me?.right ?? 0) - missed) }
    /// The place to tell of. Nobody wins without a right answer, though the server counts places for them too.
    var place: Int? { me.flatMap { $0.points > 0 ? $0.place : nil } }
    /// For someone who joined late.
    var lateness: String? { me?.first.flatMap { $0 > 0 ? "You joined at question \($0 + 1)" : nil } }
    /// Instead of the winners, when there are none.
    var nobody: String { (prizePlayers ?? 0) > 0 ? "Nobody won this time: no prize player had a right answer." : "There were no prize players in this quiz." }
}

// MARK: - The live round

struct QuizQuestion: Decodable, Equatable {
    var index: Int
    var total: Int
    var text: QuizText
    var options: [QuizOption]
    var opensAt: Int64
    var closesAt: Int64
    var yourChoice: String?
}

/// The time of a question is over. Which answer was right comes only with the results.
struct QuizClosed: Decodable, Equatable {
    var index: Int
    var yourChoice: String?
    /// When the next question opens, or the round finishes.
    var until: Int64
}

struct QuizWelcome: Decodable, Equatable {
    struct Me: Decodable, Equatable { var name: String; var registered: Bool; var enrolled: Bool }
    var startsAt: Int64
    var key: String
    var joined: Int?
    var total: Int
    var languages: [String]?
    var me: Me
    /// The position of this player's first question: more than 0 for someone who joined late.
    var first: Int?
    /// When that opens, until it has.
    var firstOpensAt: Int64?

    var opensAt: Int64 { firstOpensAt ?? startsAt }
    /// What someone who joined late plays: "7 to 15".
    var lateWords: String? {
        guard let first, first > 0, first < total else { return nil }
        let left = total - first
        return left == 1 ? "You joined late, so you play the last question" : "You joined late, so you play the \(left) questions that are left: \(first + 1) to \(total)"
    }
}

enum QuizMessage: Equatable {
    case welcome(QuizWelcome)
    case count(Int)
    case question(QuizQuestion)
    /// The coming one, ahead of its time.
    case next(QuizQuestion)
    case accepted(index: Int, choice: String)
    case late(index: Int)
    case closed(QuizClosed)
    case finished
    case cancelled
    case error(code: String, message: String)

    private struct Head: Decodable {
        var type: String
        var serverTime: Int64?
        var joined: Int?
        var index: Int?
        var choice: String?
        var code: String?
        var message: String?
    }

    /// nil for a type this version does not know, and for text that is not a message, such as the `pong`.
    static func read(_ text: String) -> (message: QuizMessage, serverTime: Int64?)? {
        let data = Data(text.utf8), decoder = JSONDecoder()
        guard let head = try? decoder.decode(Head.self, from: data) else { return nil }
        func body<T: Decodable>(_ type: T.Type) -> T? { try? decoder.decode(type, from: data) }
        let message: QuizMessage? = switch head.type {
        case "welcome": body(QuizWelcome.self).map(QuizMessage.welcome)
        case "count": head.joined.map(QuizMessage.count)
        case "question": body(QuizQuestion.self).map(QuizMessage.question)
        case "next": body(QuizQuestion.self).map(QuizMessage.next)
        case "accepted": if let index = head.index, let choice = head.choice { .accepted(index: index, choice: choice) } else { nil }
        case "late": head.index.map(QuizMessage.late)
        case "closed": body(QuizClosed.self).map(QuizMessage.closed)
        case "finished": .finished
        case "cancelled": .cancelled
        case "error": .error(code: head.code ?? "", message: head.message ?? "")
        default: nil
        }
        return message.map { ($0, head.serverTime) }
    }
}

/// The order of the options on this device. Worked out, not drawn, so that it is the same after a reconnect, after the
/// app was closed, and in the review.
enum QuizShuffle {
    static func order(_ options: [QuizOption], device: String, round: String, index: Int) -> [QuizOption] {
        func rank(_ option: QuizOption) -> String {
            SHA256.hash(data: Data("\(device)|\(round)|\(index)|\(option.id)".utf8)).map { String(format: "%02x", $0) }.joined()
        }
        return options.map { (rank($0), $0) }.sorted { $0.0 < $1.0 }.map(\.1)
    }
}

// MARK: - Time

/// The server's time, carried on by the device's own steady counter. Changing the device's clock does not move it.
struct QuizClock: Equatable {
    /// Milliseconds since the device started, also while it sleeps.
    static func ticks() -> Int64 { Int64(clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW) / 1_000_000) }

    /// The server's time minus the counter, as if messages took no time: it can only be too low.
    private var heard: Int64?
    /// The quickest way there and back.
    private var trip: Int64?

    /// The server's time minus the counter.
    var offset: Int64? { heard.map { $0 + (trip ?? 0) / 2 } }

    /// An answer to a request: the server wrote its time somewhere between the two.
    mutating func set(_ serverTime: Int64, sent: Int64, received: Int64) { (heard, trip) = (serverTime - received, received - sent) }

    /// A message the server sent by itself can only arrive late, so of several the one that took the least time is right.
    mutating func hear(_ serverTime: Int64, received: Int64) { heard = max(heard ?? .min, serverTime - received) }

    /// A `ping` and its `pong`. Shorter than a request, which may have had to connect first.
    mutating func hear(trip new: Int64) { trip = min(trip ?? new, new) }

    func now(ticks: Int64 = QuizClock.ticks()) -> Int64? { offset.map { $0 + ticks } }

    /// Whole seconds left, counting the one that has begun: 0 only when the time is over.
    static func seconds(until end: Int64, now: Int64) -> Int { Int(max(0, (end - now + 999) / 1000)) }

    /// How much of a stretch of time is left, from 1 to 0.
    static func share(from start: Int64, to end: Int64, now: Int64) -> Double {
        end > start ? min(1, max(0, Double(end - now) / Double(end - start))) : 0
    }

    /// 0:42
    static func text(_ seconds: Int) -> String { String(format: "%d:%02d", seconds / 60, seconds % 60) }

    /// "42 seconds", as VoiceOver should say it.
    static func spoken(_ seconds: Int) -> String {
        let minutes = seconds / 60, rest = seconds % 60
        return [minutes > 0 ? "\(minutes) minute\(minutes == 1 ? "" : "s")" : nil, rest > 0 || minutes == 0 ? "\(rest) second\(rest == 1 ? "" : "s")" : nil]
            .compactMap { $0 }.joined(separator: " ")
    }
}

/// Dates as the quiz says them, in the player's own time zone.
enum QuizDate {
    private static func written(_ time: Int64, _ format: String, _ zone: TimeZone) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_GB") // the app's own language, not the device's
        formatter.timeZone = zone
        formatter.dateFormat = format
        return formatter.string(from: date(time))
    }

    static func date(_ time: Int64) -> Date { Date(timeIntervalSince1970: Double(time) / 1000) }
    static func weekday(_ time: Int64, zone: TimeZone = .current) -> String { written(time, "EEEE", zone) }
    /// Friday 8 January
    static func day(_ time: Int64, zone: TimeZone = .current) -> String { written(time, "EEEE d MMMM", zone) }
    /// 9:00 PM, or 21:00 on a device that shows 24 hours.
    static func clock(_ time: Int64, zone: TimeZone = .current) -> String {
        var style = Date.FormatStyle(date: .omitted, time: .shortened)
        style.timeZone = zone
        return date(time).formatted(style)
    }
    /// Friday 8 January, 9:00 PM
    static func full(_ time: Int64) -> String { "\(day(time)), \(clock(time))" }
    /// Friday at 8:59 PM
    static func short(_ time: Int64) -> String { "\(weekday(time)) at \(clock(time))" }

    // A quiz still to come is "Today" or "Tomorrow" on those two days, by the player's own calendar, and its date before that.
    // Not for what is read later: results, the PDF, notifications and emails keep the date.

    /// "Today" or "Tomorrow", or nil for any other day.
    static func near(_ time: Int64, now: Int64, zone: TimeZone = .current) -> String? {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        switch calendar.dateComponents([.day], from: calendar.startOfDay(for: date(now)), to: calendar.startOfDay(for: date(time))).day {
        case 0: return "Today"
        case 1: return "Tomorrow"
        default: return nil
        }
    }
    /// Today, or Friday 8 January. `inSentence`: today.
    static func comingDay(_ time: Int64, now: Int64, inSentence: Bool = false, zone: TimeZone = .current) -> String {
        near(time, now: now, zone: zone).map { inSentence ? $0.lowercased() : $0 } ?? day(time, zone: zone)
    }
    /// Today, 9:00 PM, or Friday 8 January, 9:00 PM
    static func coming(_ time: Int64, now: Int64, inSentence: Bool = false, zone: TimeZone = .current) -> String {
        "\(comingDay(time, now: now, inSentence: inSentence, zone: zone)), \(clock(time, zone: zone))"
    }
    /// After "Join": today at 8:59 PM, or on Friday at 8:59 PM
    static func comingShort(_ time: Int64, now: Int64, zone: TimeZone = .current) -> String {
        "\(comingOn(time, now: now, zone: zone)) at \(clock(time, zone: zone))"
    }
    /// After a time: today, or on Friday
    static func comingOn(_ time: Int64, now: Int64, zone: TimeZone = .current) -> String {
        near(time, now: now, zone: zone)?.lowercased() ?? "on \(weekday(time, zone: zone))"
    }

    /// 2 days, 5 hours, 12 minutes: the largest unit that fits.
    static func wait(until time: Int64, now: Int64) -> String {
        let minutes = max(1, Int((time - now + 59_999) / 60_000))
        func say(_ count: Int, _ unit: String) -> String { "\(count) \(unit)\(count == 1 ? "" : "s")" }
        if minutes >= 24 * 60 { return say(Int((Double(minutes) / 1440).rounded()), "day") }
        if minutes >= 60 { return say(Int((Double(minutes) / 60).rounded()), "hour") }
        return say(minutes, "minute")
    }
}

func quizOrdinal(_ number: Int) -> String {
    let ending = (11...13).contains(number % 100) ? "th" : [1: "st", 2: "nd", 3: "rd"][number % 10] ?? "th"
    return "\(number)\(ending)"
}

// MARK: - The card

/// A round someone can register for or be reminded of.
struct QuizTarget: Hashable {
    var id: String
    var startsAt: Int64
    var joinOpensAt: Int64
    var registerClosesAt: Int64
    var languages: [String]?
}

extension QuizNext {
    var target: QuizTarget? {
        round.map { QuizTarget(id: $0.id, startsAt: $0.startsAt, joinOpensAt: $0.joinOpensAt, registerClosesAt: $0.registerClosesAt, languages: $0.languages) }
    }

    var followingTarget: QuizTarget? {
        guard let round, let following else { return nil }
        return QuizTarget(id: following.id, startsAt: following.startsAt, joinOpensAt: round.opening(of: following.startsAt),
                          registerClosesAt: following.startsAt - (round.startsAt - round.registerClosesAt), languages: following.languages)
    }
}

/// What this device remembers that the card depends on.
struct QuizMemory: Equatable {
    /// Rounds this device joined.
    var joined: Set<String> = []
    /// The last results opened here.
    var seen: String?
    /// The question on the screen, counted from 1, when the live connection knows it.
    var question: Int?
}

/// The card at each moment, and with it what the quiz opens with.
enum QuizMoment: Equatable {
    case hidden
    /// On, and no quiz planned.
    case unplanned
    /// Before, not registered.
    case open(QuizTarget)
    /// Before, registered: waiting for the prize list, or chosen.
    case registered(QuizTarget, enrolled: Bool)
    /// The last minute.
    case joining(QuizTarget, registered: Bool, joined: Int)
    /// Running, and this device joined.
    case playing(round: String, question: Int, total: Int)
    /// Running, and this device can still join, for the questions after this one.
    case late(QuizTarget, registered: Bool, question: Int, total: Int)
    /// Running, and this device did not join. It is too late for that now.
    case missed(next: QuizTarget?, registered: Bool)
    /// Over not long ago, and its results not opened here yet.
    case finished(results: String, next: QuizTarget?)
    case cancelled(next: QuizTarget?, registered: Bool)

    /// How long after a round its winners are news. Later the results are a link on the card.
    private static let news: Int64 = 7 * 24 * 3600 * 1000
    /// A round may end a little later than planned.
    private static let slack: Int64 = 60_000

    static func at(_ now: Int64, next: QuizNext?, memory: QuizMemory) -> QuizMoment {
        guard let next, next.on else { return .hidden }
        var target = next.target, isRegistered = next.me?.registered ?? false, isEnrolled = next.me?.enrolled ?? false
        if let round = next.round, let coming = target {
            // The one after it is told only beside a cancelled one; else the player's own list may have a later one.
            let later = next.following == nil ? next.me?.rounds?.first { $0.id != round.id && $0.startsAt > round.startsAt } : nil
            let after = next.followingTarget ?? later.map { QuizTarget(id: $0.id, startsAt: $0.startsAt, joinOpensAt: $0.joinOpensAt, registerClosesAt: $0.joinOpensAt) }
            let isAfterRegistered = later != nil || next.me?.followingRegistered ?? false
            if round.state == .cancelled { return .cancelled(next: after, registered: isAfterRegistered) }
            if round.state == .finished || now >= round.endsAt + slack {
                (target, isRegistered, isEnrolled) = (after, isAfterRegistered, false)
            } else if now >= round.startsAt || round.state == .running {
                let number = round.question(at: now)
                guard memory.joined.contains(round.id) else {
                    if round.current != nil, number < round.questions { return .late(coming, registered: isRegistered, question: number, total: round.questions) }
                    return .missed(next: after, registered: isAfterRegistered)
                }
                return .playing(round: round.id, question: min(max(1, memory.question ?? number), round.questions), total: round.questions)
            } else if now >= round.joinOpensAt {
                return .joining(coming, registered: isRegistered, joined: round.joined ?? 0)
            }
        }
        if let target, isRegistered { return .registered(target, enrolled: isEnrolled) }
        if let last = results(now, next, memory), last.id != memory.seen, now - last.startsAt < news { return .finished(results: last.id, next: target) }
        return target.map(QuizMoment.open) ?? .unplanned
    }

    /// The last results, if this device may see them: the server shows them to a registered player, and to someone who joined that round.
    static func results(_ now: Int64, _ next: QuizNext, _ memory: QuizMemory) -> (id: String, startsAt: Int64)? {
        last(now, next).flatMap { next.me != nil || memory.joined.contains($0.id) ? $0 : nil }
    }

    /// The last round that is over: as the server told, or the one that ended since it was asked.
    static func last(_ now: Int64, _ next: QuizNext) -> (id: String, startsAt: Int64)? {
        if let round = next.round, round.state == .finished || round.state != .cancelled && now >= round.endsAt + slack { return (round.id, round.startsAt) }
        return next.lastResults.map { ($0, next.lastResultsStartsAt ?? 0) }
    }

    /// When the card changes by itself next, so that the server is asked then.
    static func change(after now: Int64, next: QuizNext?) -> Int64? {
        guard let next, next.on, let round = next.round else { return nil }
        return [round.registerClosesAt, round.joinOpensAt, round.startsAt, round.endsAt, round.endsAt + slack].filter { $0 > now }.min()
    }
}

// MARK: - Reminders

/// When to be reminded, as chosen by the player and kept for the next round.
struct QuizReminderChoice: Codable, Equatable {
    var hour = false
    var tenMinutes = true
    var joining = true
    var sound = true
    /// Only for someone who just plays. The server lists the quizzes of registered players alone, so this device remembers the quiz itself.
    var play: Play?

    struct Play: Codable, Equatable {
        var title: String
        var startsAt: Int64
        var joinOpensAt: Int64
    }
}

struct QuizReminder: Equatable, Identifiable {
    enum Kind: String, CaseIterable {
        case hour, tenMinutes, joining
        var title: String {
            switch self {
            case .hour: "1 hour before"
            case .tenMinutes: "10 minutes before"
            case .joining: "When joining opens"
            }
        }
        func time(_ round: QuizTarget) -> Int64 {
            switch self {
            case .hour: round.startsAt - 3_600_000
            case .tenMinutes: round.startsAt - 600_000
            case .joining: round.joinOpensAt
            }
        }
    }

    /// Reminders are kept for so many quizzes, the soonest ones.
    static let quizzes = 2
    /// iOS keeps the 64 soonest notifications of an app. `SalahAlertPlan.most` leaves these free, one for each kind and quiz.
    static let most = Kind.allCases.count * quizzes
    static let prefix = "quiz-"

    /// The id of the quiz.
    var round: String
    var sound = true
    var kind: Kind
    var time: Int64
    var title: String
    var body: String
    var id: String { "\(Self.prefix)\(kind.rawValue)-\(round)" }

    /// The reminders still to come for a round, soonest first.
    static func plan(_ choice: QuizReminderChoice, for round: QuizTarget, title: String, now: Int64) -> [QuizReminder] {
        let start = QuizDate.clock(round.startsAt), opens = QuizDate.clock(round.joinOpensAt)
        return Kind.allCases.compactMap { kind -> QuizReminder? in
            let time = kind.time(round)
            let isOn = switch kind {
            case .hour: choice.hour
            // Joining may be set to open just as early; then one of the two is enough.
            case .tenMinutes: choice.tenMinutes && !(choice.joining && time == round.joinOpensAt)
            case .joining: choice.joining
            }
            guard isOn, time > now else { return nil }
            let body = switch kind {
            case .hour: "Starts in 1 hour, at \(start). Joining opens at \(opens)."
            case .tenMinutes: "Starts in 10 minutes, at \(start). Be there to play every question."
            case .joining: "Joining is open. The quiz starts at \(start)."
            }
            return QuizReminder(round: round.id, sound: choice.sound, kind: kind, time: time, title: title, body: body)
        }
        .sorted { $0.time < $1.time }
    }

    /// Quizzes chosen here that this answer says nothing about, so their reminders stay as they are: an older server lists no quizzes of the player.
    static func untold(_ chosen: [String: QuizReminderChoice], in next: QuizNext) -> Set<String> {
        guard next.on, let me = next.me, me.rounds == nil else { return [] }
        return Set(chosen.filter { $0.value.play == nil }.keys).subtracting([next.round?.id, next.following?.id].compactMap { $0 })
    }

    /// A quiz chosen just to play that is not told of now, because an earlier one stands before it. `round` is the earliest that is not over,
    /// so without an earlier one this quiz is cancelled or removed.
    private static func waits(_ id: String, _ play: QuizReminderChoice.Play, in next: QuizNext) -> Bool {
        guard id != next.round?.id, id != next.following?.id, !(next.me?.rounds ?? []).contains(where: { $0.id == id }) else { return false }
        let isGone = next.round.map { $0.state == .cancelled || $0.state == .finished } ?? true
        return (isGone ? next.following?.startsAt : next.round?.startsAt).map { $0 <= play.startsAt } ?? false
    }

    /// The choices with what the server now says of the quizzes: a new time or name, and no longer just to play once registered.
    static func updated(_ chosen: [String: QuizReminderChoice], by next: QuizNext) -> [String: QuizReminderChoice] {
        var new = chosen
        for id in chosen.keys where chosen[id]?.play != nil {
            if (next.me?.rounds ?? []).contains(where: { $0.id == id }) { new[id]?.play = nil } else if let shown = [next.target, next.followingTarget].compactMap({ $0 }).first(where: { $0.id == id }) {
                new[id]?.play = .init(title: next.title, startsAt: shown.startsAt, joinOpensAt: shown.joinOpensAt)
            }
        }
        return new
    }

    /// Every reminder to have waiting now, for the quizzes chosen on this device, as the server has them: moved with a quiz, and gone when it is over,
    /// cancelled, removed or turned off.
    static func plan(_ chosen: [String: QuizReminderChoice], in next: QuizNext, now: Int64) -> [QuizReminder] {
        guard next.on else { return [] }
        var quizzes = (next.me?.rounds ?? []).map { (target: QuizTarget(id: $0.id, startsAt: $0.startsAt, joinOpensAt: $0.joinOpensAt, registerClosesAt: $0.joinOpensAt), title: $0.title ?? next.title) }
        // Someone who only plays is in no list: their reminder goes by the quiz on the card.
        var shown = [next.followingTarget]
        if let round = next.round, round.state != .cancelled, round.state != .finished { shown.append(next.target) }
        for target in shown.compactMap({ $0 }) where !quizzes.contains(where: { $0.target.id == target.id }) { quizzes.append((target, next.title)) }
        for (id, choice) in chosen { if let play = choice.play, waits(id, play, in: next) {
            quizzes.append((QuizTarget(id: id, startsAt: play.startsAt, joinOpensAt: play.joinOpensAt, registerClosesAt: play.joinOpensAt), play.title))
        } }
        return quizzes.filter { chosen[$0.target.id] != nil && $0.target.startsAt > now }
            .sorted { $0.target.startsAt < $1.target.startsAt }.prefix(Self.quizzes)
            .flatMap { plan(chosen[$0.target.id]!, for: $0.target, title: $0.title, now: now) }
    }
}

// MARK: - Names

/// What is told besides the reminders, if the person allows notifications.
struct QuizNews: Equatable {
    static let prefix = QuizReminder.prefix + "news-"
    /// After the time, for the server to have done it.
    static let wait: Int64 = 5000
    /// So long the prize place is on its way. After that it is told as for everyone.
    static let patience: Int64 = 15_000

    var id: String
    var title: String
    var body: String
    /// nil: now.
    var time: Int64?

    static func registered(_ round: String, title: String, startsAt: Int64) -> QuizNews {
        QuizNews(id: prefix + "registered-" + round, title: "You’re enrolled", body: "\(title): \(QuizDate.full(startsAt)).")
    }
    static func enrolled(_ round: String, title: String, startsAt: Int64) -> QuizNews {
        QuizNews(id: prefix + "enrolled-" + round, title: "You’re in the prize round", body: "\(title): \(QuizDate.full(startsAt)).")
    }
    /// What is told right after enrolling. Someone whose prize place is on its way is told once only, when it is due.
    static func enrolling(_ round: QuizTarget, title: String, in next: QuizNext) -> QuizNews? {
        if next.isEnrolled(in: round.id) { return enrolled(round.id, title: title, startsAt: round.startsAt) }
        return next.approval(of: round.id) == nil ? registered(round.id, title: title, startsAt: round.startsAt) : nil
    }
    /// Planned ahead, when nobody can know yet whether an admin changes it: so it does not promise the place.
    static func approval(_ round: String, title: String, at time: Int64) -> QuizNews {
        QuizNews(id: approvalID(round), title: title, body: "See if your prize place is confirmed.", time: time + wait)
    }
    static func approvalID(_ round: String) -> String { prefix + "approval-" + round }

    /// Those to have waiting, as the server has the quizzes now: one for each prize place on its way.
    static func plan(_ next: QuizNext, now: Int64) -> [QuizNews] {
        let own = (next.me?.rounds ?? []).map { ($0.id, $0.title ?? next.title) }
        var quizzes = own
        if let round = next.round, !own.contains(where: { $0.0 == round.id }) { quizzes.append((round.id, next.title)) }
        return quizzes.compactMap { id, title in
            if id == next.round?.id, next.round?.state == .cancelled || next.round?.state == .finished { return nil }
            return next.approval(of: id).flatMap { $0 + wait > now ? approval(id, title: title, at: $0) : nil }
        }
    }
}

enum QuizName {
    static let longest = 20
    /// Only what saves a useless request: the server decides about the rest.
    static func isPossible(_ name: String) -> Bool { (1...longest).contains(name.trimmingCharacters(in: .whitespacesAndNewlines).count) }

    /// What to fill in from the name on someone's account: the first name alone, as other players see it.
    static func first(of name: String?) -> String {
        let first = (name ?? "").split(whereSeparator: \.isWhitespace).first.map(String.init) ?? ""
        return isPossible(first) ? first : ""
    }

    /// The email on someone's account. Not the address Apple makes to hide it: the organiser would not know who it is.
    static func email(_ email: String?) -> String {
        guard let email, email.contains("@"), !email.lowercased().hasSuffix("@privaterelay.appleid.com") else { return "" }
        return email
    }
}

enum QuizLink {
    static let url = URL(string: "daura://quiz")!
    static func isLink(_ url: URL) -> Bool { url.scheme == "daura" && url.host() == "quiz" }
}
