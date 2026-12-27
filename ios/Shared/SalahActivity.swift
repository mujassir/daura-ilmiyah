import ActivityKit
import AppIntents
import Foundation

/// The Live Activity between a salah time and its iqamah: a bar that fills by itself.
struct SalahActivity: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var iqamah: Date
    }

    var prayer: String
    var start: Date
    /// Whether it announces the salah time itself, in place of the text alert.
    var announces = false

    var kind: PrayerKind { PrayerKind(rawValue: prayer) ?? .fajr }

    /// The day the prayer counts for. Isha can start after midnight, and still belongs to the day before.
    var day: Date {
        kind == .isha && Calendar.current.component(.hour, from: start) < 6 ? start.addingTimeInterval(-86_400) : start
    }
}

/// "Prayed" on the Live Activity: ticks the prayer and closes it. iOS runs it in the app, which may be in the background.
struct SalahPrayedIntent: LiveActivityIntent {
    static let title: LocalizedStringResource = "Prayed"
    static let description = IntentDescription("Ticks off the prayer in Daura's prayer tracker.")
    static let isDiscoverable = false

    @Parameter(title: "Prayer") var prayer: String
    @Parameter(title: "Start") var start: Date

    init() {}

    init(_ salah: SalahActivity) {
        prayer = salah.prayer
        start = salah.start
    }

    @MainActor
    func perform() async throws -> some IntentResult {
        let salah = SalahActivity(prayer: prayer, start: start)
        let log = PrayerLog.shared
        log.reload()
        if !log.isPrayed(salah.kind, on: salah.day) { log.toggle(salah.kind, on: salah.day) }
        for activity in Activity<SalahActivity>.activities where activity.attributes.prayer == prayer && abs(activity.attributes.start.timeIntervalSince(start)) < 1 {
            await activity.end(nil, dismissalPolicy: .immediate)
        }
        await SalahActivityBridge.renew?()
        return .result()
    }
}

/// Set by the app at launch, to plan the next ones.
@MainActor
enum SalahActivityBridge {
    static var renew: (@MainActor () async -> Void)?
}
