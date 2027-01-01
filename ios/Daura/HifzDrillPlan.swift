import Foundation

/// The order of a Hifz drill, without any sound: an ayah, a silence to recite it from memory, both some times over, then the
/// next ayah. After the last one it starts again from the first.
struct HifzDrillPlan: Equatable {
    static let standardTimes = 3
    /// How often each ayah is recited, with a silence after each time.
    let times: Int

    let surah: Int
    /// The ayat to go through, in order. Never empty.
    let ayat: [Int]
    private var place = 0
    /// Which time the ayah is being recited, from 1.
    private(set) var round = 1
    /// The silence, when it is the listener's turn.
    private(set) var isTurn = false

    var ayah: Int { ayat[place] }

    /// `count`: how many ayat the surah has. `chosen`: those ticked in Hifz practice, or none for all of them.
    /// `kept`: where an earlier drill stopped; it goes on from there when it had the same ayat.
    init(surah: Int, count: Int, chosen: [Int] = [], times: Int = standardTimes, kept: String? = nil) {
        let all = 1...max(1, count)
        let some = Set(chosen.filter(all.contains)).sorted()
        self.surah = surah
        self.times = max(1, times)
        ayat = some.isEmpty ? Array(all) : some
        if let kept, let ayah = kept.split(separator: ":").last.flatMap({ Int($0) }), let found = ayat.firstIndex(of: ayah) {
            place = found
            if self.kept != kept { place = 0 }
        }
    }

    /// What to remember to go on from this ayah another time.
    var kept: String { "\(surah):\(ayat.map(String.init).joined(separator: ",")):\(ayah)" }

    /// From the ayah to its silence, and from the silence to what is recited next.
    mutating func advance() {
        if !isTurn {
            isTurn = true
        } else if round < times {
            (round, isTurn) = (round + 1, false)
        } else {
            next()
        }
    }

    mutating func next() { go(to: (place + 1) % ayat.count) }

    /// At the first ayah it starts that one again.
    mutating func previous() { go(to: max(0, place - 1)) }

    private mutating func go(to place: Int) { (self.place, round, isTurn) = (place, 1, false) }

    /// How long the silence is, in seconds: a fifth longer than the ayah, as remembering takes time.
    static func silence(after ayah: Double) -> Double { max(4, ayah * 1.2) }

    /// What the car and the lock screen show.
    func title(surahName: String) -> String { "Hifz · \(surahName) · Ayah \(ayah)" }

    /// Under it: the reciter while they recite, then whose turn it is, and whether the microphone hears it.
    func subtitle(reciter: String, listening: Bool = false) -> String {
        isTurn ? "Your turn · \(round) of \(times)\(listening ? " · Listening" : "")" : reciter
    }
}
