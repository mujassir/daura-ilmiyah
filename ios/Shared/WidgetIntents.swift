import AppIntents
import Foundation
import WidgetKit

/// Ticks a prayer, or unticks it, from the Salah tracker widget. Runs in the widget, without opening the app.
struct TogglePrayerIntent: AppIntent {
    static let title: LocalizedStringResource = "Mark Prayer as Prayed"
    static let description = IntentDescription("Ticks off a prayer in Daura's prayer tracker.")
    static let isDiscoverable = false

    @Parameter(title: "Prayer") var prayer: String
    @Parameter(title: "Day") var day: Date

    init() {}

    init(prayer: PrayerKind, day: Date) {
        self.prayer = prayer.rawValue
        self.day = day
    }

    @MainActor
    func perform() async throws -> some IntentResult {
        guard let kind = PrayerKind(rawValue: prayer) else { return .result() }
        let log = PrayerLog.shared
        log.reload()
        log.toggle(kind, on: day)
        return .result()
    }
}

/// Plays or pauses the Qur'an from the widget. An audio intent, so iOS runs it in the app, where the player is.
struct PlayQuranIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Play or Pause the Qur'an"
    static let description = IntentDescription("Plays the Qur'an from where you stopped reading, or pauses it.")
    static let isDiscoverable = false

    init() {}

    @MainActor
    func perform() async throws -> some IntentResult {
        await QuranWidgetBridge.handler?()
        return .result()
    }
}

/// Set by the app at launch; the widget never runs the audio itself.
@MainActor
enum QuranWidgetBridge {
    static var handler: (@MainActor () async -> Void)?
}

/// The share icon of the verse and the hadith: opens the app on the share preview of what the widget shows. An intent and not a
/// link, because a small widget can only have one link, for all of it.
struct ShareDailyIntent: AppIntent {
    static let title: LocalizedStringResource = "Share from Widget"
    static let description = IntentDescription("Opens Daura to share the verse or the hadith of the day.")
    static let isDiscoverable = false
    static let openAppWhenRun = true

    @Parameter(title: "Hadith") var isHadith: Bool
    @Parameter(title: "Day") var day: Date

    init() {}

    init(isHadith: Bool, day: Date) {
        self.isHadith = isHadith
        self.day = day
    }

    @MainActor
    func perform() async throws -> some IntentResult {
        DailyShare.shared.asked = .init(isHadith: isHadith, day: day)
        return .result()
    }
}

/// What a widget asked the app to share, until the app shows it.
@MainActor @Observable
final class DailyShare {
    struct Request: Equatable {
        var isHadith: Bool
        var day: Date
    }

    static let shared = DailyShare()
    var asked: Request?
}
