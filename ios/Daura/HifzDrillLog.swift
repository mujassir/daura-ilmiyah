import Foundation
import Observation
import ReciteEngine

/// One Hifz drill, and how each word went on the listener's turns.
struct HifzDrillRecord: Codable, Identifiable, Equatable {
    struct Turn: Codable, Equatable {
        let ayah: Int
        /// Which time, from 1.
        let round: Int
        /// How many words the ayah has.
        let count: Int
        /// The words heard or left out, by their place in the ayah. A word that is not here was not reached in time.
        var levels: [Int: String]

        var marks: [Int: Follower.Level] { levels.compactMapValues(Follower.Level.init) }
    }

    var id = UUID()
    var date = Date()
    let surah: Int
    let times: Int
    var turns: [Turn] = []

    var ayat: [Int] { Set(turns.map(\.ayah)).sorted() }

    private var marks: [Follower.Level] { turns.flatMap { $0.marks.values } }
    func count(_ level: Follower.Level) -> Int { marks.count { $0 == level } }

    /// The share of the words that were right, nearly right counting as half.
    var score: Double {
        let marks = marks
        guard !marks.isEmpty else { return 0 }
        return marks.reduce(0) { $0 + ($1.isCorrect ? 1 : $1 == .maybe ? 0.5 : 0) } / Double(marks.count)
    }

    /// Adds what was heard. The same turn goes on after a pause.
    mutating func add(_ heard: [Int: Follower.Level], of count: Int, ayah: Int, round: Int, sameTurn: Bool) {
        if !sameTurn || turns.last?.ayah != ayah || turns.last?.round != round {
            turns.append(Turn(ayah: ayah, round: round, count: count, levels: [:]))
        }
        turns[turns.count - 1].levels.merge(heard.mapValues(\.rawValue)) { $1 }
    }
}

/// The Hifz drills done so far, newest first, on this iPhone only. The voice itself is not kept.
@Observable @MainActor
final class HifzDrillLog {
    static let shared = HifzDrillLog(file: FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        .appendingPathComponent("hifz-drills.json"))
    private static let most = 100

    private(set) var records: [HifzDrillRecord] = []
    @ObservationIgnored private let file: URL
    /// The drill that is going on. It is written down once something was heard.
    @ObservationIgnored private var now: HifzDrillRecord?
    @ObservationIgnored private var lastTurn = 0
    @ObservationIgnored private var turn = 0

    init(file: URL) {
        self.file = file
        if let data = try? Data(contentsOf: file) { records = (try? JSONDecoder().decode([HifzDrillRecord].self, from: data)) ?? [] }
    }

    func begin(_ drill: HifzDrillPlan) {
        now = HifzDrillRecord(surah: drill.surah, times: drill.times)
        nextTurn()
    }

    /// The reciter recited: what is heard from now on is another turn, even at the same ayah.
    func nextTurn() { turn += 1 }

    func heard(_ levels: [Int: Follower.Level], of count: Int, in drill: HifzDrillPlan) {
        guard var record = now, record.surah == drill.surah else { return }
        record.add(levels, of: count, ayah: drill.ayah, round: drill.round, sameTurn: lastTurn == turn)
        lastTurn = turn
        now = record
        if records.first?.id == record.id { records[0] = record } else { records.insert(record, at: 0) }
        records = Array(records.prefix(Self.most))
        save()
    }

    func delete(_ id: UUID) {
        records.removeAll { $0.id == id }
        if now?.id == id { now?.turns = [] }
        save()
    }

    private func save() {
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        // Also while the phone is locked in a pocket.
        try? JSONEncoder().encode(records).write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }
}
