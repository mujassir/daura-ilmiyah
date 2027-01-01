import AppIntents
import SwiftUI
import WidgetKit

// What Siri, Spotlight, the Shortcuts app and the Action button can ask of Daura. The phrases are at the end.

// MARK: - Prayers by name

/// A time of the day to ask about: the five prayers and sunrise.
enum PrayerChoice: String, AppEnum {
    case fajr, sunrise, dhuhr, asr, maghrib, isha

    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Prayer"
    static let caseDisplayRepresentations: [PrayerChoice: DisplayRepresentation] = [
        .fajr: DisplayRepresentation(title: "Fajr", synonyms: ["Fajar", "Subh"]),
        .sunrise: DisplayRepresentation(title: "Sunrise", synonyms: ["Shuruq", "Ishraq"]),
        .dhuhr: DisplayRepresentation(title: "Dhuhr", synonyms: ["Zuhr", "Zohar", "Duhr"]),
        .asr: DisplayRepresentation(title: "Asr", synonyms: ["Asar"]),
        .maghrib: DisplayRepresentation(title: "Maghrib", synonyms: ["Magrib"]),
        .isha: DisplayRepresentation(title: "Isha", synonyms: ["Esha", "Isha'a"]),
    ]

    var kind: PrayerKind { PrayerKind(rawValue: rawValue) ?? .fajr }
}

/// A prayer to mark as prayed: sunrise is not one.
enum DailyPrayerChoice: String, AppEnum {
    case fajr, dhuhr, asr, maghrib, isha

    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Daily Prayer"
    static let caseDisplayRepresentations: [DailyPrayerChoice: DisplayRepresentation] = [
        .fajr: DisplayRepresentation(title: "Fajr", synonyms: ["Fajar", "Subh"]),
        .dhuhr: DisplayRepresentation(title: "Dhuhr", synonyms: ["Zuhr", "Zohar", "Duhr"]),
        .asr: DisplayRepresentation(title: "Asr", synonyms: ["Asar"]),
        .maghrib: DisplayRepresentation(title: "Maghrib", synonyms: ["Magrib"]),
        .isha: DisplayRepresentation(title: "Isha", synonyms: ["Esha", "Isha'a"]),
    ]

    var kind: PrayerKind { PrayerKind(rawValue: rawValue) ?? .fajr }
}

/// What is said about the prayer times. Apart from the intents, so that it can be tested with a place and a time.
struct PrayerAnswers {
    var latitude: Double
    var longitude: Double
    var place: String
    var now: Date
    var timeZone: TimeZone = .current

    static let noPlace = "Daura does not know where you are yet. Open Daura once, so that it can work out your prayer times."

    /// From the place the app found last, which the widgets use too.
    static func here(now: Date = Date()) -> PrayerAnswers? {
        SharedStore.snapshot.map { PrayerAnswers(latitude: $0.place.latitude, longitude: $0.place.longitude, place: $0.place.name, now: now) }
    }

    /// The six times of the calendar day.
    var today: [PrayerMoment] { PrayerCalculator.times(latitude: latitude, longitude: longitude, on: now, timeZone: timeZone) }

    private var around: [PrayerMoment] { PrayerCalculator.around(now, latitude: latitude, longitude: longitude, timeZone: timeZone) }

    var next: PrayerMoment { PrayerCalculator.next(after: now, latitude: latitude, longitude: longitude, timeZone: timeZone) }

    /// The prayer whose time it is. Nil between sunrise and Dhuhr, when it is nobody's.
    var current: PrayerKind? {
        guard let kind = around.last(where: { $0.date <= now })?.kind, kind != .sunrise else { return nil }
        return kind
    }

    func clock(_ date: Date) -> String {
        var style = Date.FormatStyle(date: .omitted, time: .shortened)
        style.timeZone = timeZone
        return date.formatted(style)
    }

    /// "1 hour 10 minutes", going up to the whole minute, as a clock is read.
    static func length(_ seconds: TimeInterval) -> String {
        let minutes = max(1, Int((seconds / 60).rounded(.up)))
        let hours = minutes / 60, rest = minutes % 60
        let parts = [hours > 0 ? "\(hours) hour\(hours == 1 ? "" : "s")" : nil, rest > 0 ? "\(rest) minute\(rest == 1 ? "" : "s")" : nil]
        return parts.compactMap { $0 }.joined(separator: " ")
    }

    /// What ends a prayer's time. Isha has no one end that all agree on, so none is said.
    static func end(of kind: PrayerKind) -> PrayerKind? {
        switch kind {
        case .fajr: .sunrise
        case .dhuhr: .asr
        case .asr: .maghrib
        case .maghrib: .isha
        case .sunrise, .isha: nil
        }
    }

    var nextAnswer: String {
        let next = next
        return "\(next.kind.title) is at \(clock(next.date)), in \(Self.length(next.date.timeIntervalSince(now)))."
    }

    func answer(for kind: PrayerKind) -> String {
        let today = today
        guard let moment = today.first(where: { $0.kind == kind }) else { return Self.noPlace }
        let end = Self.end(of: kind).flatMap { end in today.first { $0.kind == end } }
        if moment.date > now {
            return "\(kind.title) is at \(clock(moment.date))" + (end.map { " and ends at \(clock($0.date))." } ?? ".")
        }
        if let end, end.date > now { return "\(kind.title) started at \(clock(moment.date)) and ends at \(clock(end.date))." }
        let tomorrow = around.first { $0.kind == kind && $0.date > now }
        return "\(kind.title) was at \(clock(moment.date)) today." + (tomorrow.map { " Tomorrow it is at \(clock($0.date))." } ?? "")
    }

    var todayAnswer: String {
        let times = today.map { "\($0.kind.title) \(clock($0.date))" }.joined(separator: ", ")
        return "Today's prayer times\(place.isEmpty ? "" : " in \(place)"): \(times). Next is \(next.kind.title)."
    }
}

// MARK: - Prayer times

struct NextPrayerIntent: AppIntent {
    static let title: LocalizedStringResource = "Next Prayer"
    static let description = IntentDescription("Says which prayer is next, and how long until it.")

    func perform() async throws -> some IntentResult & ProvidesDialog {
        .result(dialog: IntentDialog(stringLiteral: PrayerAnswers.here()?.nextAnswer ?? PrayerAnswers.noPlace))
    }
}

struct PrayerTimeIntent: AppIntent {
    static let title: LocalizedStringResource = "Time of a Prayer"
    static let description = IntentDescription("Says when a prayer starts today, and when its time ends.")

    @Parameter(title: "Prayer") var prayer: PrayerChoice

    static var parameterSummary: some ParameterSummary { Summary("When is \(\.$prayer)") }

    func perform() async throws -> some IntentResult & ProvidesDialog {
        .result(dialog: IntentDialog(stringLiteral: PrayerAnswers.here()?.answer(for: prayer.kind) ?? PrayerAnswers.noPlace))
    }
}

struct PrayerTimesIntent: AppIntent {
    static let title: LocalizedStringResource = "Today's Prayer Times"
    static let description = IntentDescription("Shows today's prayer times.")

    func perform() async throws -> some IntentResult & ProvidesDialog & ShowsSnippetView {
        guard let answers = PrayerAnswers.here() else {
            return .result(dialog: IntentDialog(stringLiteral: PrayerAnswers.noPlace), view: PrayerTimesCard(rows: [], next: nil))
        }
        let rows = answers.today.map { PrayerTimesCard.Row(kind: $0.kind, time: answers.clock($0.date)) }
        return .result(dialog: IntentDialog(stringLiteral: answers.todayAnswer), view: PrayerTimesCard(rows: rows, next: answers.next.kind))
    }
}

/// Today's times, under what Siri says.
private struct PrayerTimesCard: View {
    struct Row: Identifiable {
        var kind: PrayerKind
        var time: String
        var id: String { kind.rawValue }
    }

    var rows: [Row]
    var next: PrayerKind?

    var body: some View {
        VStack(spacing: 8) {
            ForEach(rows) { row in
                HStack {
                    Label(row.kind.title, systemImage: row.kind.symbol)
                    Spacer()
                    Text(row.time).monospacedDigit()
                }
                .fontWeight(row.kind == next ? .semibold : .regular)
                .foregroundStyle(row.kind == next ? Color.accentColor : Color.primary)
            }
        }
        .padding()
    }
}

// MARK: - Marking a prayer

/// Marks a prayer as prayed, as a tick in the tracker does. Said twice, it stays marked: nobody says it to undo it.
@MainActor
enum PrayerMarking {
    static func mark(_ kind: PrayerKind?, now: Date = Date()) -> String {
        guard let answers = PrayerAnswers.here(now: now) else { return PrayerAnswers.noPlace }
        guard let kind = kind ?? answers.current else { return "It is not the time of a prayer now. Say which prayer you prayed." }
        let log = PrayerLog.shared
        log.reload()
        let fajr = answers.today.first { $0.kind == .fajr }?.date ?? now
        let day = log.prayerDay(at: now, fajr: fajr)
        // Until Fajr the day is still yesterday's, and so are its times.
        let times = PrayerCalculator.times(latitude: answers.latitude, longitude: answers.longitude, on: day)
        if let starts = times.first(where: { $0.kind == kind })?.date, starts > now { return "\(kind.title) has not started yet." }
        let was = log.isPrayed(kind, on: day)
        if !was {
            log.toggle(kind, on: day)
            WidgetCenter.shared.reloadAllTimelines()
        }
        return "\(kind.title) \(was ? "was already marked" : "marked as prayed"). \(log.count(on: day)) of \(PrayerKind.daily.count) today."
    }
}

/// Without a prayer it is the one whose time it is, for "I prayed in Daura".
struct MarkPrayerIntent: AppIntent {
    static let title: LocalizedStringResource = "Mark a Prayer as Prayed"
    static let description = IntentDescription("Ticks off a prayer in Daura's prayer tracker.")

    @Parameter(title: "Prayer") var prayer: DailyPrayerChoice?

    static var parameterSummary: some ParameterSummary { Summary("Mark \(\.$prayer) as prayed") }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        .result(dialog: IntentDialog(stringLiteral: PrayerMarking.mark(prayer?.kind)))
    }
}

/// For shortcuts already made with it: Siri's phrases use `MarkPrayerIntent`.
struct MarkCurrentPrayerIntent: AppIntent {
    static let title: LocalizedStringResource = "Mark This Prayer as Prayed"
    static let description = IntentDescription("Ticks off the prayer whose time it is now.")

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        .result(dialog: IntentDialog(stringLiteral: PrayerMarking.mark(nil)))
    }
}

// MARK: - Surahs by name

struct SurahEntity: AppEntity {
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Surah"
    static let defaultQuery = SurahQuery()

    var id: Int
    var name: String
    var meaning = ""

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: "\(name)", subtitle: "Surah \(id)", synonyms: Self.synonyms(id, name, meaning: meaning).map { "\($0)" })
    }

    /// The name as people say it: "Al-Baqarah" is also "Baqarah" and "Surah Baqarah", and "Ya-Sin" is "Ya Sin" and "Yasin".
    static func otherNames(_ name: String) -> [String] {
        let parts = name.split(separator: "-").map(String.init)
        let articles: Set<String> = ["Al", "An", "Ar", "As", "Ash", "At", "Ath", "Ad", "Adh", "Az"]
        var names = [parts.joined(separator: " ")]
        if parts.count > 1, articles.contains(parts[0]) {
            names.append(parts.dropFirst().joined(separator: " "))
        } else if parts.count > 1 {
            names.append(parts.joined())
        }
        names += names.map { "Surah \($0)" }
        return names.filter { $0 != name }
    }

    /// All that Siri may hear for it: "Surah 67", which works where a name does not, the name's spellings, the other
    /// names in use, and the English meaning.
    static func synonyms(_ id: Int, _ name: String, meaning: String = "") -> [String] {
        let others = SurahSearch.latinNames(id).flatMap { [$0] + otherNames($0) }
        var seen: Set<String> = [name]
        return (["Surah \(id)", "Surah number \(id)"] + otherNames(name) + others + [meaning]).filter { !$0.isEmpty && seen.insert($0).inserted }
    }
}

struct SurahQuery: EntityStringQuery {
    @MainActor private func all() async -> [SurahEntity] {
        await MushafModel.shared.loadText()
        return MushafModel.shared.text?.chapters.map { SurahEntity(id: $0.id, name: $0.name, meaning: $0.meaning) } ?? []
    }

    func entities(for identifiers: [Int]) async throws -> [SurahEntity] {
        let all = await all()
        return identifiers.compactMap { id in all.first { $0.id == id } }
    }

    /// However the name is spelled, as the app's own search finds it.
    @MainActor func entities(matching string: String) async throws -> [SurahEntity] {
        let all = await all()
        let found = SurahSearch.shared?.find(string) ?? []
        return found.compactMap { id in all.first { $0.id == id } }
    }

    func suggestedEntities() async throws -> [SurahEntity] { await all() }
}

// MARK: - The Qur'an

struct PlaySurahIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Play a Surah"
    static let description = IntentDescription("Plays the recitation of a surah.")

    @Parameter(title: "Surah") var surah: SurahEntity

    static var parameterSummary: some ParameterSummary { Summary("Play \(\.$surah)") }

    @MainActor
    func perform() async throws -> some IntentResult {
        await MushafModel.shared.loadText()
        guard let text = MushafModel.shared.text, let chapter = text.chapter(surah.id),
              let first = text.verseIndex(surah: surah.id, ayah: 1) else { return .result() }
        await MushafAudio.shared.play(fromVerse: first, through: first + chapter.ayahs - 1, text: text)
        WidgetSync.refresh()
        return .result()
    }
}

/// "Hey Siri, Hifz in Daura": the drill for the car (`HifzDrill`). It does not open the app.
struct StartHifzIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Start Hifz"
    static let description = IntentDescription("Recites each ayah of your Hifz practice, with a silence after it for you to recite it from memory.")

    @Parameter(title: "Surah") var surah: SurahEntity?

    static var parameterSummary: some ParameterSummary { Summary("Start Hifz of \(\.$surah)") }

    @MainActor
    func perform() async throws -> some IntentResult {
        try await HifzDrill.start(surah: surah?.id)
        return .result()
    }
}

struct OpenSurahIntent: AppIntent {
    static let title: LocalizedStringResource = "Open a Surah"
    static let description = IntentDescription("Opens the Qur'an at a surah.")
    static let openAppWhenRun = true

    @Parameter(title: "Surah") var surah: SurahEntity

    static var parameterSummary: some ParameterSummary { Summary("Open \(\.$surah)") }

    @MainActor
    func perform() async throws -> some IntentResult {
        SiriRoute.shared.surah = surah.id
        return .result()
    }
}

struct ContinueReadingIntent: AppIntent {
    static let title: LocalizedStringResource = "Continue Reading the Qur'an"
    static let description = IntentDescription("Opens the Qur'an where you stopped reading.")
    static let openAppWhenRun = true

    @MainActor
    func perform() async throws -> some IntentResult {
        SiriRoute.shared.continues += 1
        return .result()
    }
}

/// Where Siri asked the app to go, until the app has gone there.
@MainActor @Observable
final class SiriRoute {
    static let shared = SiriRoute()
    /// A surah to open in the Qur'an tab.
    var surah: Int?
    /// Goes up when reading is to go on where it stopped.
    var continues = 0
}

// MARK: - Verse and hadith of the day

/// What each day brings: a verse of the Qur'an and a hadith.
enum DailyChoice: String, AppEnum {
    case verse, hadith

    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Verse or Hadith"
    static let caseDisplayRepresentations: [DailyChoice: DisplayRepresentation] = [
        .verse: DisplayRepresentation(title: "Verse", synonyms: ["Ayah", "Ayat"]),
        .hadith: DisplayRepresentation(title: "Hadith", synonyms: ["Hadees"]),
    ]
}

struct DailyReadingIntent: AppIntent {
    static let title: LocalizedStringResource = "Verse or Hadith of the Day"
    static let description = IntentDescription("Reads today's verse of the Qur'an, or today's hadith.")

    @Parameter(title: "Verse or Hadith") var what: DailyChoice

    static var parameterSummary: some ParameterSummary { Summary("\(\.$what) of the day") }

    func perform() async throws -> some IntentResult & ProvidesDialog & ShowsSnippetView {
        // Siri reads the meaning; the Arabic is shown, because Siri cannot recite it.
        switch what {
        case .verse:
            let verse = dailyVerse(on: Date())
            return .result(dialog: IntentDialog(stringLiteral: "\(verse.english) \(verse.reference)."),
                           view: DailyCard(arabic: verse.arabic, meaning: verse.english, reference: verse.reference))
        case .hadith:
            let hadith = DailyHadith.on(Date())
            return .result(dialog: IntentDialog(stringLiteral: "\(hadith.english) \(hadith.reference.replacingOccurrences(of: " · ", with: ", "))."),
                           view: DailyCard(arabic: hadith.arabic, meaning: hadith.english, reference: hadith.reference))
        }
    }
}

private struct DailyCard: View {
    var arabic: String
    var meaning: String
    var reference: String

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(arabic).font(.title3).frame(maxWidth: .infinity, alignment: .trailing).multilineTextAlignment(.trailing)
            Text(meaning).font(.body)
            Text(reference).font(.caption).foregroundStyle(.secondary)
        }
        .padding()
    }
}

// MARK: - The phrases

/// What can be said to Siri without setting anything up. iOS allows ten of these, and counts a phrase with a prayer
/// or a surah in it once for each one, up to a thousand in all: so the surahs have few phrases and the prayers many.
/// There are ten, with seven phrases for the surahs, which makes about 920.
struct DauraShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: NextPrayerIntent(), phrases: [
            "Next prayer in \(.applicationName)",
            "What is the next prayer in \(.applicationName)",
            "What's the next salah in \(.applicationName)",
            "When is the next prayer in \(.applicationName)",
            "What is the time for the next prayer in \(.applicationName)",
            "How long until the next prayer in \(.applicationName)",
            "How much time is left for prayer in \(.applicationName)",
            "Time left for salah in \(.applicationName)",
            "\(.applicationName) next namaz",
            "Agli namaz kab hai in \(.applicationName)",
        ], shortTitle: "Next Prayer", systemImageName: "clock")

        AppShortcut(intent: PrayerTimeIntent(), phrases: [
            "What is the time for \(\.$prayer) in \(.applicationName)",
            "What's the \(\.$prayer) time in \(.applicationName)",
            "When is \(\.$prayer) in \(.applicationName)",
            "What time is \(\.$prayer) in \(.applicationName)",
            "When does \(\.$prayer) start in \(.applicationName)",
            "When does \(\.$prayer) end in \(.applicationName)",
            "\(\.$prayer) time in \(.applicationName)",
            "\(.applicationName) \(\.$prayer) time",
            "Ask \(.applicationName) when \(\.$prayer) is",
            "\(\.$prayer) ka waqt in \(.applicationName)",
        ], shortTitle: "Time of a Prayer", systemImageName: "sun.max")

        AppShortcut(intent: PrayerTimesIntent(), phrases: [
            "Prayer times in \(.applicationName)",
            "What are the prayer times in \(.applicationName)",
            "What are today's prayer times in \(.applicationName)",
            "Today's salah times in \(.applicationName)",
            "Namaz times in \(.applicationName)",
            "Show prayer times in \(.applicationName)",
            "Salah timetable in \(.applicationName)",
            "Aaj ki namaz ke auqat in \(.applicationName)",
        ], shortTitle: "Prayer Times", systemImageName: "list.bullet.clipboard")

        AppShortcut(intent: MarkPrayerIntent(), phrases: [
            "Mark \(\.$prayer) as prayed in \(.applicationName)",
            "I prayed \(\.$prayer) in \(.applicationName)",
            "Log \(\.$prayer) in \(.applicationName)",
            "Tick \(\.$prayer) in \(.applicationName)",
            "I prayed in \(.applicationName)",
            "Mark my prayer in \(.applicationName)",
            "Log my salah in \(.applicationName)",
        ], shortTitle: "Mark a Prayer", systemImageName: "checkmark.circle")

        AppShortcut(intent: PlayQuranIntent(), phrases: [
            "Play Qur'an in \(.applicationName)",
            "Play the Qur'an with \(.applicationName)",
            "Resume Qur'an in \(.applicationName)",
            "Pause Qur'an in \(.applicationName)",
        ], shortTitle: "Play or Pause", systemImageName: "playpause")

        AppShortcut(intent: PlaySurahIntent(), phrases: [
            "Play \(\.$surah) in \(.applicationName)",
            "Recite \(\.$surah) in \(.applicationName)",
            "Listen to \(\.$surah) in \(.applicationName)",
        ], shortTitle: "Play a Surah", systemImageName: "play.circle")

        AppShortcut(intent: StartHifzIntent(), phrases: [
            "Hifz in \(.applicationName)",
            "Start Hifz in \(.applicationName)",
            "Practise Hifz in \(.applicationName)",
            "Practice Hifz in \(.applicationName)",
            "\(.applicationName) Hifz",
            "Practise \(\.$surah) in \(.applicationName)",
            "Practice \(\.$surah) in \(.applicationName)",
        ], shortTitle: "Hifz", systemImageName: "repeat")

        AppShortcut(intent: ContinueReadingIntent(), phrases: [
            "Continue reading in \(.applicationName)",
            "Continue my Qur'an in \(.applicationName)",
            "Open my Qur'an in \(.applicationName)",
            "Resume reading in \(.applicationName)",
            "Where was I in \(.applicationName)",
        ], shortTitle: "Continue Reading", systemImageName: "book")

        AppShortcut(intent: OpenSurahIntent(), phrases: [
            "Open \(\.$surah) in \(.applicationName)",
            "Read \(\.$surah) in \(.applicationName)",
        ], shortTitle: "Open a Surah", systemImageName: "book.pages")

        AppShortcut(intent: DailyReadingIntent(), phrases: [
            "\(\.$what) of the day in \(.applicationName)",
            "Today's \(\.$what) from \(.applicationName)",
            "\(.applicationName) \(\.$what) of the day",
            "Read me today's \(\.$what) in \(.applicationName)",
        ], shortTitle: "Verse or Hadith of the Day", systemImageName: "text.quote")
    }
}
