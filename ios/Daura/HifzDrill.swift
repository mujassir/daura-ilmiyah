import AppIntents
import Foundation

// Hifz by ear, for the car: the reciter recites an ayah, then a silence for the listener to recite it from memory. Three times, then the
// next ayah. MushafAudio plays it. The app never listens.

/// What comes after what. No sound is in here, so that it can be tested.
struct HifzDrillPlan: Equatable {
    /// How often each ayah is recited, with a silence after each.
    static let repeats = 3

    /// The ayat to go through, as places in the mushaf's text, in order. Never empty.
    let verses: [Int]
    private(set) var place = 0
    /// Which time the ayah is recited, from 1.
    private(set) var round = 1
    /// The listener's turn.
    private(set) var silent = false

    /// Nil without any ayah.
    init?(verses: [Int]) {
        guard !verses.isEmpty else { return nil }
        self.verses = verses
    }

    var verse: Int { verses[place] }

    /// The recitation or the silence is over. After the last ayah comes the first again.
    mutating func advance() {
        guard silent else {
            silent = true
            return
        }
        silent = false
        if round < Self.repeats { round += 1 } else { next() }
    }

    mutating func next() { go(to: (place + 1) % verses.count) }

    /// Goes back to the start of this ayah, or to the one before when this one has only just begun. `playedFor`: seconds into the recitation.
    mutating func previous(playedFor seconds: Double) {
        let begun = silent || round > 1 || seconds > 2
        go(to: begun ? place : (place + verses.count - 1) % verses.count)
    }

    private mutating func go(to place: Int) {
        (self.place, round, silent) = (place, 1, false)
    }

    /// How long the listener has, in seconds: a fifth longer than the reciter took, and never under 4.
    static func silence(after seconds: Double) -> Double { max(4, seconds * 1.2) }

    /// The ayat ticked in Hifz practice, as it saves them ("3,4,5"). All when none is.
    static func ayat(ticked: String, of count: Int) -> [Int] {
        guard count > 0 else { return [] }
        let some = Set(ticked.split(separator: ",").compactMap { Int($0) }.filter((1...count).contains))
        return some.isEmpty ? Array(1...count) : some.sorted()
    }
}

/// A sound file with nothing to hear. A timer in its place would let iOS suspend the app while the listener recites.
enum SilentSound {
    private static let rate = 8000

    /// 16-bit mono.
    static func wav(seconds: Double) -> Data {
        let bytes = Int(seconds * Double(rate)) * 2
        var data = Data()
        func add(_ text: String) { data.append(contentsOf: text.utf8) }
        func add(_ value: Int, bytes: Int) { for index in 0..<bytes { data.append(UInt8((value >> (8 * index)) & 0xff)) } }
        add("RIFF"); add(36 + bytes, bytes: 4); add("WAVE")
        add("fmt "); add(16, bytes: 4); add(1, bytes: 2); add(1, bytes: 2); add(rate, bytes: 4); add(rate * 2, bytes: 4); add(2, bytes: 2); add(16, bytes: 2)
        add("data"); add(bytes, bytes: 4)
        data.append(Data(count: bytes))
        return data
    }

    /// Made when first needed. If it cannot be written it does not play, and the drill goes on without the silence.
    static func file(seconds: Double) -> URL {
        let tenths = Int((seconds * 10).rounded(.up))
        let url = FileManager.default.temporaryDirectory.appending(path: "silence-\(tenths).wav")
        if !FileManager.default.fileExists(atPath: url.path) { try? wav(seconds: Double(tenths) / 10).write(to: url, options: .atomic) }
        return url
    }
}

/// Starts the drill, for Siri and for the car.
@MainActor
enum HifzDrill {
    enum Failure: Error, CustomLocalizedStringResourceConvertible {
        case noText, noRecitation

        var localizedStringResource: LocalizedStringResource {
            switch self {
            case .noText: "The Qur'an could not be opened. Open Daura and try again."
            case .noRecitation: "The recitation could not load. Check your connection."
            }
        }
    }

    /// The surah of Hifz practice on the phone.
    static var practised: Int { min(max(1, UserDefaults.standard.integer(forKey: "recite.lastSurah")), 114) }

    /// Without a surah, the one of Hifz practice. The ayat are those ticked there for that surah.
    static func start(surah asked: Int? = nil) async throws {
        await MushafModel.shared.loadText()
        let surah = asked ?? practised
        guard let text = MushafModel.shared.text, let chapter = text.chapter(surah), let first = text.verseIndex(surah: surah, ayah: 1) else { throw Failure.noText }
        let ticked = UserDefaults.standard.string(forKey: "hifz.ayat.\(surah)") ?? ""
        guard let plan = HifzDrillPlan(verses: HifzDrillPlan.ayat(ticked: ticked, of: chapter.ayahs).map { first + $0 - 1 }) else { throw Failure.noText }
        await MushafAudio.shared.playHifz(plan, text: text)
        // Also when something else was asked for while it loaded: then there is no error.
        if MushafAudio.shared.error != nil { throw Failure.noRecitation }
    }
}

struct StartHifzIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Start Hifz"
    static let description = IntentDescription("Recites each ayah three times, with a silence after it for you to recite it from memory.")

    /// None: the surah of Hifz practice.
    @Parameter(title: "Surah") var surah: SurahEntity?

    static var parameterSummary: some ParameterSummary { Summary("Start Hifz of \(\.$surah)") }

    @MainActor
    func perform() async throws -> some IntentResult {
        try await HifzDrill.start(surah: surah?.id)
        return .result()
    }
}
