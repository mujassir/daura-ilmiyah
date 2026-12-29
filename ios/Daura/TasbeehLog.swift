import Foundation
import Observation

/// Something to count: a dhikr with a target, or the free counter without one.
struct Dhikr: Identifiable, Equatable {
    /// Kept with the counts, so it never changes.
    let id: String
    let title: String
    var arabic = ""
    var meaning = ""
    var source = ""
    /// How often it is said in one round; nil for the free counter.
    var target: Int?
    /// The dhikr that comes after a full round, for those said one after the other after salah.
    var next: String?

    static let free = Dhikr(id: "free", title: "Free Counter")

    /// In the order they are shown. The same list is in the Android app (Tasbeeh.kt).
    static let all = [
        Dhikr(id: "subhanallah", title: "Subḥānallāh", arabic: "سُبْحَانَ اللَّهِ", meaning: "Glory be to Allah",
              source: "After salah · Muslim", target: 33, next: "alhamdulillah"),
        Dhikr(id: "alhamdulillah", title: "Alḥamdulillāh", arabic: "الْحَمْدُ لِلَّهِ", meaning: "All praise is for Allah",
              source: "After salah · Muslim", target: 33, next: "allahuakbar"),
        Dhikr(id: "allahuakbar", title: "Allāhu akbar", arabic: "اللَّهُ أَكْبَرُ", meaning: "Allah is the Greatest",
              source: "After salah · Muslim", target: 34, next: "subhanallah"),
        Dhikr(id: "bihamdihi", title: "Subḥānallāhi wa biḥamdih", arabic: "سُبْحَانَ اللَّهِ وَبِحَمْدِهِ", meaning: "Glory be to Allah, and praise is His",
              source: "100 times a day · Bukhari, Muslim", target: 100),
        Dhikr(id: "tahlil", title: "Lā ilāha illallāh",
              arabic: "لَا إِلَهَ إِلَّا اللَّهُ وَحْدَهُ لَا شَرِيكَ لَهُ، لَهُ الْمُلْكُ وَلَهُ الْحَمْدُ، وَهُوَ عَلَى كُلِّ شَيْءٍ قَدِيرٌ",
              meaning: "There is no god but Allah alone, without partner; His is the dominion and His is the praise, and He has power over all things",
              source: "100 times a day · Bukhari, Muslim", target: 100),
        Dhikr(id: "istighfar", title: "Astaghfirullāh", arabic: "أَسْتَغْفِرُ اللَّهَ", meaning: "I ask Allah for forgiveness",
              source: "100 times a day · Muslim", target: 100),
        free,
    ]

    static func find(_ id: String?) -> Dhikr { all.first { $0.id == id } ?? all[0] }

    /// What the ring shows after `total` in the day: a full round starts again from 0.
    func inRound(_ total: Int) -> Int { target.map { total % $0 } ?? total }

    /// The full rounds in `total`.
    func rounds(_ total: Int) -> Int { target.map { total / $0 } ?? 0 }
}

/// How often each person said each dhikr on each day. Kept on this device only and never synced.
@Observable
final class TasbeehLog {
    static let shared = TasbeehLog()
    /// How many days the history shows.
    static let shownDays = 14
    /// The person when no child's view is open.
    static let myself = "myself"

    private static let key = "tasbeeh.log"
    private static let chosenKey = "tasbeeh.chosen"

    /// Person, then day ("2026-12-20"), then dhikr.
    private var people: [String: [String: [String: Int]]]
    /// The dhikr each person counted last.
    private var chosen: [String: String]
    /// The dhikr counted last since the app opened, for undo. Choosing another forgets it.
    private var last: [String: String] = [:]
    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private let calendar: Calendar

    init(defaults: UserDefaults = .standard, timeZone: TimeZone = .autoupdatingCurrent) {
        self.defaults = defaults
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        self.calendar = calendar
        people = defaults.dictionary(forKey: Self.key) as? [String: [String: [String: Int]]] ?? [:]
        chosen = defaults.dictionary(forKey: Self.chosenKey) as? [String: String] ?? [:]
    }

    // MARK: Reading

    func count(_ dhikr: Dhikr, of person: String, on day: Date) -> Int {
        people[person]?[dayKey(day)]?[dhikr.id] ?? 0
    }

    func total(of person: String, on day: Date) -> Int {
        people[person]?[dayKey(day)]?.values.reduce(0, +) ?? 0
    }

    func chosen(by person: String) -> Dhikr { Dhikr.find(chosen[person]) }

    // MARK: Counting

    /// Counts one of the chosen dhikr. After a full round, those said after salah go on to the next one.
    func add(by person: String, on day: Date) {
        let dhikr = chosen(by: person)
        change(dhikr, of: person, on: day) { $0 + 1 }
        if let next = dhikr.next, dhikr.inRound(count(dhikr, of: person, on: day)) == 0 { keepChosen(next, by: person) }
        last[person] = dhikr.id
    }

    /// Takes the last count back, and goes back to its dhikr if that round was full.
    func undo(by person: String, on day: Date) {
        let dhikr = Dhikr.find(last[person] ?? chosen[person])
        change(dhikr, of: person, on: day) { max(0, $0 - 1) }
        keepChosen(dhikr.id, by: person)
    }

    /// Whether `undo` has something to take back.
    func canUndo(by person: String, on day: Date) -> Bool {
        count(Dhikr.find(last[person] ?? chosen[person]), of: person, on: day) > 0
    }

    /// Clears the chosen dhikr's count of the day.
    func reset(by person: String, on day: Date) {
        change(chosen(by: person), of: person, on: day) { _ in 0 }
        last[person] = nil
    }

    func choose(_ dhikr: Dhikr, by person: String) {
        last[person] = nil
        keepChosen(dhikr.id, by: person)
    }

    private func keepChosen(_ id: String, by person: String) {
        guard chosen[person] != id else { return }
        chosen[person] = id
        defaults.set(chosen, forKey: Self.chosenKey)
    }

    /// Forgets a child who was removed.
    func remove(_ person: String) {
        guard people[person] != nil || chosen[person] != nil else { return }
        people[person] = nil
        chosen[person] = nil
        last[person] = nil
        defaults.set(people, forKey: Self.key)
        defaults.set(chosen, forKey: Self.chosenKey)
    }

    // MARK: Storage

    private func change(_ dhikr: Dhikr, of person: String, on day: Date, _ edit: (Int) -> Int) {
        let key = dayKey(day)
        var counts = people[person]?[key] ?? [:]
        let now = edit(counts[dhikr.id] ?? 0)
        counts[dhikr.id] = now > 0 ? now : nil
        var days = people[person] ?? [:]
        days[key] = counts.isEmpty ? nil : counts
        people[person] = days.isEmpty ? nil : days
        defaults.set(people, forKey: Self.key)
    }

    private func dayKey(_ day: Date) -> String {
        let parts = calendar.dateComponents([.year, .month, .day], from: day)
        return String(format: "%04d-%02d-%02d", parts.year ?? 0, parts.month ?? 0, parts.day ?? 0)
    }
}
