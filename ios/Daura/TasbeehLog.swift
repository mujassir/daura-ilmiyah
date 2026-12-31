import Foundation
import Observation

/// A dhikr to tick off, with how often it is said.
struct Dhikr: Identifiable, Equatable {
    /// Kept with the ticks, so it never changes.
    let id: String
    let title: String
    let arabic: String
    let meaning: String
    let source: String
    /// How often it is said: after each salah, or in the day.
    let target: Int

    /// The same list is in the Android app (TasbeehLog.kt), and a test there compares them.
    static let all = [
        Dhikr(id: "subhanallah", title: "Subḥānallāh", arabic: "سُبْحَانَ اللَّهِ", meaning: "Glory be to Allah",
              source: "After salah · Muslim", target: 33),
        Dhikr(id: "alhamdulillah", title: "Alḥamdulillāh", arabic: "الْحَمْدُ لِلَّهِ", meaning: "All praise is for Allah",
              source: "After salah · Muslim", target: 33),
        Dhikr(id: "allahuakbar", title: "Allāhu akbar", arabic: "اللَّهُ أَكْبَرُ", meaning: "Allah is the Greatest",
              source: "After salah · Muslim", target: 34),
        Dhikr(id: "bihamdihi", title: "Subḥānallāhi wa biḥamdih", arabic: "سُبْحَانَ اللَّهِ وَبِحَمْدِهِ", meaning: "Glory be to Allah, and praise is His",
              source: "100 times a day · Bukhari, Muslim", target: 100),
        Dhikr(id: "tahlil", title: "Lā ilāha illallāh",
              arabic: "لَا إِلَهَ إِلَّا اللَّهُ وَحْدَهُ لَا شَرِيكَ لَهُ، لَهُ الْمُلْكُ وَلَهُ الْحَمْدُ، وَهُوَ عَلَى كُلِّ شَيْءٍ قَدِيرٌ",
              meaning: "There is no god but Allah alone, without partner; His is the dominion and His is the praise, and He has power over all things",
              source: "100 times a day · Bukhari, Muslim", target: 100),
        Dhikr(id: "istighfar", title: "Astaghfirullāh", arabic: "أَسْتَغْفِرُ اللَّهَ", meaning: "I ask Allah for forgiveness",
              source: "100 times a day · Muslim", target: 100),
    ]

    /// The three said one after the other after each salah. They share one tick for each salah.
    static let afterSalah = Array(all.prefix(3))
    /// Those said once in the day, each with a tick of its own. The longest is last.
    static let daily = ["bihamdihi", "istighfar", "tahlil"].compactMap { id in all.first { $0.id == id } }

    /// A long dhikr's opening words, where the whole of it has no room.
    var opening: String { arabic.components(separatedBy: " وَحْدَهُ").first ?? arabic }
}

/// The duas said every morning and every evening. Their words, meanings and sources are in Duas, in the set "Morning and evening".
enum Azkar: String, CaseIterable, Identifiable {
    case morning, evening

    var id: Self { self }
    var title: String { self == .morning ? "Morning azkar" : "Evening azkar" }
    /// Ids of the duas, until a person adds or removes some: `TasbeehLog.duas`. The screen puts the shortest first. The same lists are in the Android app (TasbeehLog.kt), and a test there compares them.
    var duas: [String] {
        switch self {
        case .morning: ["morning", "day-begins", "best-forgiveness", "protection", "health", "as-many-as-creation", "hundred-tasbih"]
        // Without "day-begins", whose words are for the morning, and "as-many-as-creation", which is only for the morning.
        case .evening: ["evening", "best-forgiveness", "protection", "health", "hundred-tasbih"]
        }
    }
    /// The set of Duas that they are all from, until others are added.
    static let set = "morning"
}

/// Which tasbeeh each person ticked off on each day. Kept on this device only and never synced.
@Observable
final class TasbeehLog {
    static let shared = TasbeehLog()
    /// How many days can be looked back on and ticked: two weeks, today among them.
    static let shownDays = 14
    /// The person when no child's view is open.
    static let myself = "myself"

    /// One thing to tick off.
    enum Item: Hashable {
        case salah(PrayerKind)
        case dhikr(Dhikr)
        /// A dua by its id. Many are said both in the morning and in the evening, each with a tick of its own.
        case azkar(Azkar, String)

        fileprivate var mark: String {
            switch self {
            case .salah(let kind): "salah.\(kind.rawValue)"
            case .dhikr(let dhikr): dhikr.id
            case .azkar(let azkar, let dua): "azkar.\(azkar.rawValue).\(dua)"
            }
        }

        static func == (one: Item, other: Item) -> Bool { one.mark == other.mark }
        func hash(into hasher: inout Hasher) { hasher.combine(mark) }
    }

    private static let key = "tasbeeh.ticks"
    /// Up to 1.1.9 each dhikr was counted: person, then day, then dhikr and its count.
    private static let countsKey = "tasbeeh.log"

    private static let listsKey = "tasbeeh.azkar"

    /// Person, then "morning" or "evening", then the ids of the duas they chose. Only lists that are not the app's own.
    private var lists: [String: [String: [String]]]
    /// Person, then day ("2026-12-20"), then what was ticked.
    private var people: [String: [String: [String]]]
    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private let calendar: Calendar

    init(defaults: UserDefaults = .standard, timeZone: TimeZone = .autoupdatingCurrent) {
        self.defaults = defaults
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        self.calendar = calendar
        lists = defaults.dictionary(forKey: Self.listsKey) as? [String: [String: [String]]] ?? [:]
        if let kept = defaults.dictionary(forKey: Self.key) as? [String: [String: [String]]] {
            people = kept
        } else {
            people = Self.ticks(from: defaults.dictionary(forKey: Self.countsKey) as? [String: [String: [String: Int]]] ?? [:])
            defaults.set(people, forKey: Self.key)
        }
    }

    /// The once-a-day dhikr that were counted in full become ticks. The counts after salah don't say which salah
    /// they were for, so they can't.
    private static func ticks(from counts: [String: [String: [String: Int]]]) -> [String: [String: [String]]] {
        counts.compactMapValues { days in
            let ticked = days.compactMapValues { counts in
                let full = Dhikr.daily.filter { counts[$0.id, default: 0] >= $0.target }.map(\.id)
                return full.isEmpty ? nil : full
            }
            return ticked.isEmpty ? nil : ticked
        }
    }

    // MARK: Ticking

    func isTicked(_ item: Item, by person: String, on day: Date) -> Bool {
        people[person]?[dayKey(day)]?.contains(item.mark) ?? false
    }

    func toggle(_ item: Item, by person: String, on day: Date) {
        let key = dayKey(day)
        var days = people[person] ?? [:]
        var marks = days[key] ?? []
        if let index = marks.firstIndex(of: item.mark) { marks.remove(at: index) } else { marks.append(item.mark) }
        days[key] = marks.isEmpty ? nil : marks
        people[person] = days.isEmpty ? nil : days
        defaults.set(people, forKey: Self.key)
    }

    /// After how many of the day's five salah the tasbeeh were said.
    func salahCount(by person: String, on day: Date) -> Int {
        PrayerKind.daily.filter { isTicked(.salah($0), by: person, on: day) }.count
    }

    func dailyCount(by person: String, on day: Date) -> Int {
        Dhikr.daily.filter { isTicked(.dhikr($0), by: person, on: day) }.count
    }

    /// How many of the morning's or the evening's duas were said, of those in the list now.
    func azkarCount(_ azkar: Azkar, by person: String, on day: Date) -> Int {
        duas(azkar, of: person).filter { isTicked(.azkar(azkar, $0), by: person, on: day) }.count
    }

    // MARK: The duas of the morning and the evening

    func duas(_ azkar: Azkar, of person: String) -> [String] { lists[person]?[azkar.rawValue] ?? azkar.duas }

    /// Adds a dua to a person's morning or evening, or removes it. Its ticks stay, and count again once it is back.
    func choose(_ dua: String, in azkar: Azkar, isIn: Bool, by person: String) {
        let others = duas(azkar, of: person).filter { $0 != dua }
        keep(isIn ? others + [dua] : others, azkar, person)
    }

    /// Back to the app's own list.
    func resetDuas(_ azkar: Azkar, of person: String) { keep(nil, azkar, person) }

    private func keep(_ duas: [String]?, _ azkar: Azkar, _ person: String) {
        var own = lists[person] ?? [:]
        own[azkar.rawValue] = duas.flatMap { Set($0) == Set(azkar.duas) ? nil : $0 }
        lists[person] = own.isEmpty ? nil : own
        defaults.set(lists, forKey: Self.listsKey)
    }

    /// Forgets a child who was removed, with their lists of duas and the counts from before there were ticks.
    func remove(_ person: String) {
        if lists[person] != nil {
            lists[person] = nil
            defaults.set(lists, forKey: Self.listsKey)
        }
        if people[person] != nil {
            people[person] = nil
            defaults.set(people, forKey: Self.key)
        }
        if var counts = defaults.dictionary(forKey: Self.countsKey), counts[person] != nil {
            counts[person] = nil
            defaults.set(counts, forKey: Self.countsKey)
        }
    }

    private func dayKey(_ day: Date) -> String {
        let parts = calendar.dateComponents([.year, .month, .day], from: day)
        return String(format: "%04d-%02d-%02d", parts.year ?? 0, parts.month ?? 0, parts.day ?? 0)
    }
}
