import AVFoundation
import SwiftUI

/// A few kind words, spoken when a Nazra or Hifz practice ends, before its report. The clips come with the app, so they work offline
/// (made by tools/praise_voices.py). They never play over the Qur'an: a recitation or the microphone ends them.
@MainActor
final class Praise {
    static let shared = Praise()

    static let onKey = "praise.on", voiceKey = "praise.voice", languageKey = "praise.language"

    /// What is said. Each has three ways of saying it.
    enum Kind: String { case perfect, memory, better, great, hints, streak, passed, again, early }

    enum Voice: String, CaseIterable, Identifiable {
        case man, woman
        var id: String { rawValue }
        var title: String { self == .man ? "Man" : "Woman" }
        static var current: Voice { UserDefaults.standard.string(forKey: Praise.voiceKey).flatMap(Self.init) ?? .man }
    }

    enum Language: String, CaseIterable, Identifiable {
        case english = "en", urdu = "ur", arabic = "ar"
        var id: String { rawValue }
        var title: String {
            switch self {
            case .english: "English"
            case .urdu: "Urdu (اردو)"
            case .arabic: "Arabic (العربية)"
            }
        }
        /// The one chosen, or else the app's supporting language.
        static func resolve(_ chosen: String, support: SupportLanguage) -> Language { Language(rawValue: chosen) ?? Language(rawValue: support.rawValue) ?? .english }
        static var current: Language { resolve(UserDefaults.standard.string(forKey: Praise.languageKey) ?? "", support: .current) }
    }

    /// One way of saying something, kept with its report to hear it again.
    struct Line: Equatable { let kind: Kind, number: Int }

    static var isOn: Bool { UserDefaults.standard.object(forKey: onKey) as? Bool ?? true }

    // MARK: What to say

    /// How a practice went. Scores are from 0 to 1.
    struct Result {
        var score: Double
        /// The score that passes.
        var minimum = 0.6
        /// The score the time before, if there was one.
        var before: Double?
        /// Hifz with its words hidden.
        var fromMemory = false
        var hints = 0
        var words = 0
        /// Days in a row with practice, when this is the first of today.
        var days = 0
    }

    /// All correct comes first, then doing better than before, then the score.
    nonisolated static func kind(_ result: Result) -> Kind {
        if result.score >= 0.9999 { return result.fromMemory && result.hints == 0 ? .memory : .perfect }
        if let before = result.before, result.score > before + 0.02 { return .better }
        if result.score >= 0.9 { return .great }
        if result.hints >= 2, result.hints * 10 >= result.words { return .hints }
        if result.score >= result.minimum - 0.0001 { return result.days >= 2 ? .streak : .passed }
        return .again
    }

    /// For a lesson, once the attempt is kept.
    static func kind(_ attempt: QuranAttempt, in lesson: QuranLessonPlan, hints: Int = 0) -> Kind {
        let store = QuranLessonStore.shared, whole = lesson.complete(attempt)
        let earlier = lesson.attempts.prefix { $0.id != attempt.id }.last
        let today = store.lessons(lesson.practice, of: lesson.childID).flatMap(\.attempts).count { Calendar.current.isDateInToday($0.date) }
        return kind(Result(score: whole.score, minimum: lesson.minimum, before: earlier.map { lesson.complete($0).score },
                           fromMemory: lesson.practice == .hifz && lesson.setup.shown == 0, hints: hints,
                           words: whole.ayat.reduce(0) { $0 + $1.levels.count },
                           days: today == 1 ? store.progress(lesson.practice, of: lesson.childID).streak : 0))
    }

    // MARK: Saying it

    private var player: AVAudioPlayer?
    private var task: Task<Void, Never>?
    private var last: [Kind: Int] = [:]

    /// Says it a moment after the practice ends, once. The phone's silent switch is respected. Returns the line, for its report.
    @discardableResult
    func say(_ kind: Kind) -> Line {
        let before = last[kind] ?? 0 // not the same words twice running
        let number: Int = [1, 2, 3].filter { $0 != before }.randomElement() ?? 1
        last[kind] = number
        let line = Line(kind: kind, number: number)
        stop()
        guard Self.isOn else { return line }
        task = Task {
            try? await Task.sleep(for: .milliseconds(600))
            guard !Task.isCancelled, ![.playing, .loading].contains(MushafAudio.shared.state) else { return }
            play(line, as: .current, in: .current, category: .ambient)
        }
        return line
    }

    /// Asked for with a tap: heard with the silent switch on too.
    func replay(_ line: Line) {
        MushafAudio.shared.pause()
        play(line, as: .current, in: .current, category: .playback)
    }

    /// How a voice sounds, in Settings.
    func sample(_ voice: Voice, in language: Language) {
        MushafAudio.shared.pause()
        play(Line(kind: .great, number: 1), as: voice, in: language, category: .playback)
    }

    func stop() {
        task?.cancel()
        task = nil
        player?.stop()
        player = nil
    }

    private func play(_ line: Line, as voice: Voice, in language: Language, category: AVAudioSession.Category) {
        stop()
        let name = "\(line.kind.rawValue)-\(line.number)-\(language.rawValue)-\(voice.rawValue)"
        guard let file = Bundle.main.url(forResource: name, withExtension: "mp3", subdirectory: "praise"),
              let player = try? AVAudioPlayer(contentsOf: file) else { return }
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(category, mode: .default)
        try? session.setActive(true)
        self.player = player
        player.play()
    }
}

/// The voice feedback in Settings: on or off, whose voice, and in which language. Tapping a voice plays it.
struct PraiseSettings: View {
    @AppStorage(Praise.onKey) private var on = true
    @AppStorage(Praise.voiceKey) private var voice = Praise.Voice.man
    /// Empty while it follows the app's supporting language.
    @AppStorage(Praise.languageKey) private var chosen = ""
    @AppStorage(SupportLanguage.key) private var support = SupportLanguage.english

    private var language: Praise.Language { .resolve(chosen, support: support) }

    var body: some View {
        Section {
            Toggle(isOn: $on) {
                Label { Text("Voice Feedback").foregroundStyle(Palette.ink) } icon: { Image(systemName: "waveform") }
            }
            .tint(Palette.green)
            .onChange(of: on) { if !on { Praise.shared.stop() } }
            if on {
                HStack(spacing: 8) {
                    Text("Voice").foregroundStyle(Palette.ink)
                    Spacer(minLength: 8)
                    ForEach(Praise.Voice.allCases) { option in button(option) }
                }
                .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] } // not from the text in the buttons
                Picker("Language", selection: Binding(get: { language }, set: { new in
                    // The supporting language again: follow it from now on.
                    chosen = new.rawValue == support.rawValue ? "" : new.rawValue
                    Praise.shared.sample(voice, in: new)
                })) {
                    ForEach(Praise.Language.allCases) { Text($0.title).tag($0) }
                }
            }
        } footer: {
            Text("A few kind words when a Nazra or Hifz practice ends. Tap a voice to hear it.")
        }
        .onDisappear { Praise.shared.stop() }
    }

    private func button(_ option: Praise.Voice) -> some View {
        let picked = option == voice
        return Button {
            voice = option
            Praise.shared.sample(option, in: language)
        } label: {
            Label(option.title, systemImage: "speaker.wave.2.fill")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(picked ? .white : Palette.green)
                .padding(.horizontal, 14)
                .frame(minHeight: 40)
                .background(picked ? Palette.green : Palette.green.opacity(0.12), in: Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(option.title)’s voice")
        .accessibilityHint("Plays a sample")
        .accessibilityAddTraits(picked ? .isSelected : [])
    }
}
