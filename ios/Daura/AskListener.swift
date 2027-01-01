import AVFoundation
import Speech
import SwiftUI

/// What a recogniser made of the sound, and how sure it is, from 0 to 1.
struct Heard: Equatable {
    var text = ""
    var confidence = 0.0

    var isEmpty: Bool { text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
}

/// Turns a spoken question, or a recited ayah, into words for the search.
///
/// No recogniser of Apple's finds out which language is spoken: each is made for one. So for Auto the same sound goes to one
/// for each language, and the one that is surest of what it heard is right. The others hear nonsense and say so.
@Observable @MainActor
final class AskListener {
    enum Language: String, CaseIterable, Identifiable {
        case english, urdu, arabic
        var id: String { rawValue }
        /// On its button, in its own letters.
        var ownName: String { self == .english ? "English" : self == .urdu ? "اردو" : "العربية" }
        var name: String { self == .english ? "English" : self == .urdu ? "Urdu" : "Arabic" }
        var locale: Locale { Locale(identifier: self == .english ? "en-US" : self == .urdu ? "ur-IN" : "ar-SA") }
    }

    /// `heard` is after the mic was let go, while the last words are still coming.
    enum Phase { case idle, listening, heard }

    private(set) var phase = Phase.idle
    /// The words so far.
    private(set) var text = ""
    /// The language the words are in. In Auto, nil until it is known.
    private(set) var language: Language?
    /// How loud it is, the newest last, each from 0 to 1.
    private(set) var levels = [Double](repeating: 0, count: AskListener.bars)
    /// Nobody spoke, or nothing could be made out.
    private(set) var heardNothing = false
    /// The mic was let go before it gave any sound.
    private(set) var wasTooSoon = false
    var error: String?
    /// The languages this device can write down.
    private(set) var languages: [Language] = [.english, .arabic]

    static let bars = 13
    /// Apple's recognition takes about a minute at most. Then the question is taken as it is.
    private static let longest = 58.0
    /// How long to wait, after the mic is let go, for a recogniser that is still getting ready.
    private static let patience = 6.0

    /// After the mic is let go: how long to wait for the last words, and for the first ones when there are none yet.
    private static let wordWait = 1.5, quietWait = 1.0
    /// A recogniser of another language than the one spoken was below 0.5 in tests.
    private static let sure = 0.75

    /// What was said, in the language it was heard in, and what the recognisers of the others made of it.
    struct Spoken: Equatable {
        var text: String
        var language: Language
        var others: [Language: String]
        /// The language was found out, not chosen.
        var wasFound: Bool
    }

    var isOn: Bool { phase != .idle }

    /// The microphone gives sound. It takes a moment to turn on.
    private(set) var isHearing = false

    @ObservationIgnored private let microphone = AskMicrophone()
    @ObservationIgnored private var ears: [Language: any AskEar] = [:]
    @ObservationIgnored private var sofar: [Language: Heard] = [:]
    @ObservationIgnored private var task: Task<Void, Never>?
    @ObservationIgnored private var gate = SoundGate()
    @ObservationIgnored private var isReady = false
    /// Goes up with each start and stop, so that what comes late from an earlier one is not used.
    @ObservationIgnored private var turn = 0
    @ObservationIgnored private var onQuestion: (Spoken) -> Void = { _ in }

    /// Urdu needs Apple's newer speech recognition, from iOS 26 and on some devices only.
    func findLanguages() async {
        if #available(iOS 26.0, *), SpeechTranscriber.isAvailable, await SpeechTranscriber.supportedLocale(equivalentTo: Language.urdu.locale) != nil {
            languages = [.english, .urdu, .arabic]
        }
    }

    /// Both were allowed before, so listening can start under the finger.
    static var isAllowed: Bool { SFSpeechRecognizer.authorizationStatus() == .authorized && AVAudioApplication.shared.recordPermission == .granted }

    /// Asks for the microphone and speech recognition. iOS asks over the screen, so the finger has to come off the mic.
    func askLeave() async -> Bool {
        if await SpeechListener().request() { return true }
        error = "To ask by voice, allow the microphone and speech recognition for Daura in the Settings app."
        return false
    }

    /// When Search opens: what the first hold would otherwise wait for.
    func warmUp() {
        guard Self.isAllowed else { return }
        Task.detached(priority: .utility) {
            _ = SFSpeechRecognizer(locale: Language.arabic.locale)?.supportsOnDeviceRecognition
            _ = AskRomanUrdu.heard("walidain")
            if #available(iOS 26.0, *) { _ = await SpeechTranscriber.installedLocales }
        }
    }

    /// Gets a language that was just chosen, so that it is there when the mic is held.
    func prepare(_ language: Language) {
        guard language == .urdu, #available(iOS 26.0, *) else { return }
        Task {
            guard let locale = await SpeechTranscriber.supportedLocale(equivalentTo: language.locale) else { return }
            await NewEar.make(locale, fetches: true, waits: false)?.cancel()
        }
    }

    /// Listens in one language, or in all of them for nil, until `finish`, which gives the words to `onQuestion`, or `stop`.
    /// The microphone is on at once. What is said before the recognisers are ready is kept for them.
    func start(_ chosen: Language?, onQuestion: @escaping (Spoken) -> Void) {
        stop()
        turn += 1
        let turn = turn, gate = SoundGate()
        self.gate = gate
        self.onQuestion = onQuestion
        (error, heardNothing, wasTooSoon, isReady) = (nil, false, false, false)
        (text, language, sofar) = ("", chosen, [:])
        levels = Array(repeating: 0, count: Self.bars)
        isHearing = false
        phase = .listening
        microphone.start { [weak self] buffer in
            gate.hear(buffer)
            let level = Self.loudness(buffer)
            DispatchQueue.main.async {
                guard let self, turn == self.turn, self.phase == .listening else { return }
                if !self.isHearing { self.isHearing = true }
                self.levels = self.levels.dropFirst() + [level]
            }
        } failed: { [weak self] in
            guard let self, turn == self.turn else { return }
            self.stop()
            self.error = "The microphone could not start."
        }
        task = Task { [weak self] in
            try? await Task.sleep(for: .seconds(Self.longest))
            if let self, !Task.isCancelled, turn == self.turn { self.finish() }
        }
        Task { await openEars(chosen, gate: gate, turn: turn) }
    }

    private func openEars(_ chosen: Language?, gate: SoundGate, turn: Int) async {
        let readsUrdu = SupportLanguage.current == .urdu
        // All at once: one after another, the last would hold up the others.
        let making = (chosen.map { [$0] } ?? languages).map { one in
            (one, Task.detached(priority: .userInitiated) { await Self.ear(for: one, alone: chosen != nil, readsUrdu: readsUrdu) })
        }
        var ears: [Language: any AskEar] = [:]
        for (one, ear) in making { ears[one] = await ear.value }
        guard turn == self.turn else { return ears.values.forEach { $0.cancel() } }
        guard !ears.isEmpty else {
            stop()
            error = "\(chosen?.name ?? "Speech") could not be heard on this \(Device.name). You can type your question."
            return
        }
        self.ears = ears
        for (one, ear) in ears {
            ear.onWords = { [weak self] heard in
                guard let self, turn == self.turn, self.phase == .listening else { return }
                self.hear(heard, in: one)
            }
        }
        gate.open(to: Array(ears.values))
        isReady = true
    }

    /// Apple writes Urdu in Latin letters. It is shown, and searched for, in Urdu.
    nonisolated static func written(_ heard: Heard, in language: Language) -> Heard {
        language == .urdu ? Heard(text: AskRomanUrdu.heard(heard.text), confidence: heard.confidence) : heard
    }

    private func hear(_ heard: Heard, in one: Language) {
        let heard = Self.written(heard, in: one)
        guard !heard.isEmpty, sofar[one]?.text != heard.text else { return }
        sofar[one] = heard
        // How sure each is comes at the end only. Until then, the words that look most like a question for Daura.
        text = (language.flatMap { sofar[$0] } ?? Self.likeliest(sofar).flatMap { sofar[$0] } ?? heard).text
    }

    /// The mic was let go: waits for the last words, finds the language, and gives the question.
    func finish() {
        guard phase == .listening else { return }
        guard gate.hasSound else {
            stop()
            wasTooSoon = true
            return
        }
        phase = .heard
        microphone.stop()
        levels = Array(repeating: 0, count: Self.bars)
        task?.cancel()
        let turn = turn, chosen = language
        task = Task {
            let limit = Date().addingTimeInterval(Self.patience)
            while !isReady, Date() < limit {
                try? await Task.sleep(for: .milliseconds(50))
                guard turn == self.turn else { return }
            }
            guard isReady else {
                stop()
                error = "\(chosen?.name ?? "Speech") is still being got ready on this \(Device.name). Please try again in a moment."
                return
            }
            await lastWords(turn: turn)
            guard turn == self.turn else { return }
            guard let found = chosen.flatMap({ sofar[$0] == nil ? nil : $0 }) ?? Self.best(sofar), let heard = sofar[found] else {
                stop()
                heardNothing = true
                return
            }
            let others = sofar.filter { $0.key != found && !$0.value.isEmpty }.mapValues(\.text)
            let give = onQuestion
            stop()
            give(Spoken(text: heard.text, language: found, others: others, wasFound: chosen == nil))
        }
    }

    /// The recognisers finish at the same time. One that is sure settles it, and none is waited for long: the words so far
    /// are there already.
    private func lastWords(turn: Int) async {
        var left = Set(ears.keys)
        var isSure = false
        for (one, ear) in ears {
            Task {
                let heard = Self.written(await ear.finish(), in: one)
                guard turn == self.turn else { return }
                left.remove(one)
                if !heard.isEmpty { sofar[one] = heard }
                if heard.confidence >= Self.sure { isSure = true }
            }
        }
        let start = Date()
        var sureSince: Date?
        while !left.isEmpty, turn == self.turn, Date().timeIntervalSince(start) < (sofar.isEmpty ? Self.quietWait : Self.wordWait) {
            if isSure, sureSince == nil { sureSince = Date() }
            // A moment for another that may be surer still.
            if let sureSince, Date().timeIntervalSince(sureSince) > 0.25 { break }
            try? await Task.sleep(for: .milliseconds(30))
        }
    }

    func stop() {
        turn += 1
        task?.cancel()
        task = nil
        guard isOn else { return }
        phase = .idle
        microphone.stop()
        ears.values.forEach { $0.cancel() }
        ears = [:]
    }

    /// Search is left, or iOS took the sound away.
    func close() {
        stop()
        microphone.close()
    }

    /// Before a new search by typing, so that an old "Nothing was heard" is not shown again.
    func forget() { (heardNothing, wasTooSoon) = (false, false) }

    // MARK: Which language

    /// The language whose recogniser is surest. Words that belong to it settle it when two are about as sure.
    nonisolated static func best(_ heard: [Language: Heard]) -> Language? {
        let heard = heard.filter { !$0.value.isEmpty }
        func score(_ one: Language) -> Double { heard[one].map { $0.confidence + 0.25 * familiar($0.text, in: one) } ?? 0 }
        guard let best = Language.allCases.filter({ heard[$0] != nil }).max(by: { score($0) < score($1) }), let words = heard[best] else { return nil }
        // When the recogniser of the language spoken did not work, what the others made of it is nonsense. Right ones were
        // 0.8 and more in tests, and wrong ones below 0.5. Without a network there may be no number, only the words.
        return words.confidence > 0 ? (score(best) >= 0.4 ? best : nil) : (familiar(words.text, in: best) >= 0.3 ? best : nil)
    }

    /// The best guess from the words alone; nil when they say nothing.
    nonisolated static func likeliest(_ heard: [Language: Heard]) -> Language? {
        let shares = heard.mapValues(\.text).map { (one: $0.key, share: familiar($0.value, in: $0.key)) }
        return shares.filter { $0.share > 0 }.max { $0.share < $1.share }?.one
    }

    /// The share of the words that are common in questions, from 0 to 1.
    nonisolated static func familiar(_ text: String, in language: Language) -> Double {
        let words = AskLibrary.words(text)
        guard !words.isEmpty, let common = common[language] else { return 0 }
        return Double(words.filter(common.contains).count) / Double(words.count)
    }

    nonisolated private static let common: [Language: Set<String>] = [
        .english: """
            the a an of to in on is are what where when how does do say says about show me open find tell quran surah ayah ayat verse \
            verses hadith dua prayer times patience parents for and with my
            """,
        .urdu: "کے کی کا کو میں ہے ہیں کیا کہاں کیسے کون سے پر اور بارے آیات آیت حدیث احادیث دعا نماز سورہ سورۃ قرآن اوقات دکھاؤ دکھائیں کھولو کھولیں والدین صبر",
        .arabic: "في عن من ما ماذا اين كيف على الى هل هو هي ان الله الصبر الوالدين ايات اية حديث احاديث دعاء الصلاة سورة القرآن اوقات افتح الذين انا قل",
    ].mapValues { Set(AskLibrary.words($0)) }

    // MARK: Sound

    /// From 0 to 1, for the moving bars.
    nonisolated static func loudness(_ buffer: AVAudioPCMBuffer) -> Double {
        guard let samples = buffer.floatChannelData?[0], buffer.frameLength > 0 else { return 0 }
        var sum: Float = 0
        for at in 0..<Int(buffer.frameLength) { sum += samples[at] * samples[at] }
        let decibels = 10 * log10(Double(sum) / Double(buffer.frameLength) + 1e-9)
        return min(max((decibels + 50) / 40, 0), 1)
    }

    /// The best recogniser the device has for a language. `alone` is when it was chosen: only then is one downloaded and waited for.
    ///
    /// Not on the main thread: making one takes long enough to hold up the screen.
    nonisolated private static func ear(for language: Language, alone: Bool, readsUrdu: Bool) async -> (any AskEar)? {
        if #available(iOS 26.0, *), language != .arabic, SpeechTranscriber.isAvailable,
           let locale = await SpeechTranscriber.supportedLocale(equivalentTo: language.locale) {
            // Someone who reads Urdu in the app gets it for the next time too, without choosing it first.
            let fetches = language == .urdu && (alone || readsUrdu)
            if let ear = await NewEar.make(locale, fetches: fetches, waits: alone) { return ear }
        }
        return language == .urdu ? nil : OldEar(locale: language.locale)
    }
}

/// The microphone, turned on and off away from the main thread, which would stand still meanwhile. One thing at a time, in order.
final class AskMicrophone: @unchecked Sendable {
    private let queue = DispatchQueue(label: "ask.microphone", qos: .userInteractive)
    private let microphone = Microphone()
    /// The audio session is on. It stays on for a moment after a question, so that the next one starts sooner.
    private var isReady = false
    private var uses = 0
    private static let rest = 5.0

    /// `onSound` is called on an audio thread, and `failed` on the main one.
    func start(onSound: @escaping (AVAudioPCMBuffer) -> Void, failed: @escaping @MainActor () -> Void) {
        queue.async { [self] in
            uses += 1
            do {
                if !isReady {
                    let session = AVAudioSession.sharedInstance()
                    try session.setCategory(.record, mode: .measurement, options: .duckOthers)
                    try? session.setAllowHapticsAndSystemSoundsDuringRecording(true)
                    try session.setActive(true, options: .notifyOthersOnDeactivation)
                    isReady = true
                }
                try microphone.start(bufferSize: 1024) { buffer, _ in onSound(buffer) }
            } catch {
                microphone.stop()
                endSession()
                DispatchQueue.main.async { failed() }
            }
        }
    }

    func stop() {
        queue.async { [self] in
            microphone.stop()
            let use = uses
            queue.asyncAfter(deadline: .now() + Self.rest) { [self] in if use == uses { endSession() } }
        }
    }

    /// Search is left: other sound of the app may start now, and must not be cut off later.
    func close() {
        queue.async { [self] in
            uses += 1
            microphone.stop()
            endSession()
        }
    }

    private func endSession() {
        guard isReady else { return }
        isReady = false
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }
}

/// Between the microphone and the recognisers. They take a moment to get ready, and people speak as soon as the mic is held:
/// that sound waits here and goes to them first.
final class SoundGate: @unchecked Sendable {
    private let lock = NSLock()
    private var waiting: [AVAudioPCMBuffer] = []
    private var ears: [any AskEar]?
    private var hasHeard = false

    var hasSound: Bool { lock.withLock { hasHeard } }

    /// On the microphone's thread.
    func hear(_ sound: AVAudioPCMBuffer) {
        lock.withLock {
            hasHeard = true
            if let ears {
                for ear in ears { ear.listen(to: sound) }
            } else if let copy = sound.copy() as? AVAudioPCMBuffer {
                waiting.append(copy)
            }
        }
    }

    func open(to ears: [any AskEar]) {
        lock.withLock {
            for sound in waiting { for ear in ears { ear.listen(to: sound) } }
            waiting = []
            self.ears = ears
        }
    }
}

/// One recogniser, for one language, hearing the same sound as the others.
protocol AskEar: AnyObject {
    /// The words so far, on the main thread.
    @MainActor var onWords: (Heard) -> Void { get set }
    /// Through the gate, one sound at a time.
    func listen(to sound: AVAudioPCMBuffer)
    /// No more sound: the last words, and how sure it is of them.
    @MainActor func finish() async -> Heard
    @MainActor func cancel()
}

/// Apple's first speech recognition. For Arabic on every device, and for English where there is no newer one.
final class OldEar: AskEar {
    @MainActor var onWords: (Heard) -> Void = { _ in }
    private let recognizer: SFSpeechRecognizer
    private let request = SFSpeechAudioBufferRecognitionRequest()
    private var task: SFSpeechRecognitionTask?
    @MainActor private var heard = Heard()
    @MainActor private var isDone = false

    init?(locale: Locale) {
        guard let recognizer = SFSpeechRecognizer(locale: locale), recognizer.isAvailable else { return nil }
        self.recognizer = recognizer
        request.shouldReportPartialResults = true
        request.taskHint = .search
        request.requiresOnDeviceRecognition = recognizer.supportsOnDeviceRecognition
        task = recognizer.recognitionTask(with: request) { [weak self] result, error in
            let words = result.map { result in
                let parts = result.bestTranscription.segments
                // Arabic comes with an invisible mark for its direction.
                return Heard(text: result.bestTranscription.formattedString.replacingOccurrences(of: "\u{200F}", with: ""),
                             confidence: parts.isEmpty ? 0 : parts.reduce(0) { $0 + Double($1.confidence) } / Double(parts.count))
            }
            let over = error != nil || result?.isFinal == true
            DispatchQueue.main.async {
                guard let self else { return }
                if let words, !words.isEmpty {
                    self.heard = words
                    self.onWords(words)
                }
                if over { self.isDone = true }
            }
        }
    }

    func listen(to sound: AVAudioPCMBuffer) { request.append(sound) }

    @MainActor func finish() async -> Heard {
        request.endAudio()
        // The last result, with how sure it is, follows shortly. Without a network it may not come.
        for _ in 0..<30 where !isDone { try? await Task.sleep(for: .milliseconds(50)) }
        return heard
    }

    @MainActor func cancel() {
        request.endAudio()
        task?.cancel()
    }
}

/// Apple's speech recognition from iOS 26, which works on the device.
@available(iOS 26.0, *)
private final class NewEar: AskEar {
    @MainActor var onWords: (Heard) -> Void = { _ in }
    private let analyzer: SpeechAnalyzer
    private let format: AVAudioFormat
    private let feed: AsyncStream<AnalyzerInput>.Continuation
    /// Made for the first sound, and used in `listen` only.
    private var converter: AVAudioConverter?
    private var reading: Task<Void, Never>?
    @MainActor private var settled = "", unsettled = ""
    @MainActor private var sure: [Double] = []
    @MainActor private var isDone = false

    @MainActor private var heard: Heard {
        Heard(text: (settled + unsettled).trimmingCharacters(in: .whitespaces), confidence: sure.isEmpty ? 0 : sure.reduce(0, +) / Double(sure.count))
    }

    /// nil when the language is not on the device. `fetches` asks iOS to download it, and `waits` until it is there.
    static func make(_ locale: Locale, fetches: Bool, waits: Bool) async -> NewEar? {
        let transcriber = SpeechTranscriber(locale: locale, transcriptionOptions: [], reportingOptions: [.volatileResults, .fastResults],
                                            attributeOptions: [.transcriptionConfidence])
        do {
            let isHere = await SpeechTranscriber.installedLocales.contains { $0.identifier(.bcp47) == locale.identifier(.bcp47) }
            if !isHere {
                guard fetches else { return nil }
                guard let download = try await AssetInventory.assetInstallationRequest(supporting: [transcriber]) else { return nil }
                guard waits else {
                    Task { try? await download.downloadAndInstall() }
                    return nil
                }
                try await download.downloadAndInstall()
            }
            guard let format = await SpeechAnalyzer.bestAvailableAudioFormat(compatibleWith: [transcriber]) else { return nil }
            let (sound, feed) = AsyncStream<AnalyzerInput>.makeStream()
            let analyzer = SpeechAnalyzer(modules: [transcriber])
            try await analyzer.start(inputSequence: sound)
            return await NewEar(analyzer, transcriber, format, feed)
        } catch { return nil }
    }

    @MainActor private init(_ analyzer: SpeechAnalyzer, _ transcriber: SpeechTranscriber, _ format: AVAudioFormat, _ feed: AsyncStream<AnalyzerInput>.Continuation) {
        (self.analyzer, self.format, self.feed) = (analyzer, format, feed)
        reading = Task { @MainActor [weak self] in
            do {
                for try await result in transcriber.results {
                    guard let self else { return }
                    let words = String(result.text.characters)
                    if result.isFinal {
                        self.settled += words
                        self.unsettled = ""
                        self.sure += result.text.runs.compactMap(\.transcriptionConfidence)
                    } else {
                        self.unsettled = words
                    }
                    self.onWords(self.heard)
                }
            } catch {}
            self?.isDone = true
        }
    }

    func listen(to sound: AVAudioPCMBuffer) {
        if converter == nil { converter = AVAudioConverter(from: sound.format, to: format) }
        guard let converter, let out = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(Double(sound.frameLength) * format.sampleRate / sound.format.sampleRate) + 32) else { return }
        var given = false
        converter.convert(to: out, error: nil) { _, status in
            status.pointee = given ? .noDataNow : .haveData
            defer { given = true }
            return given ? nil : sound
        }
        if out.frameLength > 0 { feed.yield(AnalyzerInput(buffer: out)) }
    }

    @MainActor func finish() async -> Heard {
        feed.finish()
        let analyzer = analyzer
        Task { try? await analyzer.finalizeAndFinishThroughEndOfInput() }
        for _ in 0..<40 where !isDone { try? await Task.sleep(for: .milliseconds(50)) }
        return heard
    }

    @MainActor func cancel() {
        feed.finish()
        reading?.cancel()
        let analyzer = analyzer
        Task { await analyzer.cancelAndFinishNow() }
    }
}
