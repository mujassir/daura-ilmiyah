import SwiftUI
import WidgetKit

@main
struct DauraWidgets: WidgetBundle {
    var body: some Widget {
        PrayerTimesWidget()
        SalahTrackerWidget()
        QuranPlayerWidget()
        VerseWidget()
        HadithWidget()
        QiblaWidget()
        SalahActivityWidget()
        ScanQuranPageControl()
    }
}

// MARK: - Timeline

/// Everything a widget shows at one moment. Worked out from the app's snapshot, the prayer log and the clock.
struct DauraEntry: TimelineEntry {
    var date: Date
    var snapshot: WidgetSnapshot?
    /// The prayer day being tracked: until Fajr, still yesterday.
    var prayerDay: Date
    var isLastNight: Bool
    /// The five daily prayers of the prayer day, with sunrise left out.
    var prayers: [PrayerMoment]
    var next: PrayerMoment?
    /// The time that is now and the one after it. Sunrise counts here, because Fajr ends with it, as on the Today tab.
    var span: (from: PrayerMoment, to: PrayerMoment)?
    /// The five daily prayers of the calendar day.
    var today: [PrayerMoment] = []
    var prayed: Set<PrayerKind>
    var streak: Int
    var excused: Bool

    var count: Int { prayed.count }
    var place: WidgetSnapshot.Place? { snapshot?.place }
    var verse: Verse { dailyVerse(on: date) }
    var hadith: DailyHadith { .on(date) }

    /// The three daily prayers of the list: neither the one that is now nor the next. Beside sunrise there are four, and the
    /// one farthest from now is left out.
    var others: [PrayerMoment] {
        guard let span else { return [] }
        let left: PrayerKind? = span.to.kind == .sunrise ? .isha : span.from.kind == .sunrise ? .fajr : nil
        return today.filter { ![span.from.kind, span.to.kind, left].contains($0.kind) }
    }

    func hasOpened(_ kind: PrayerKind) -> Bool {
        (prayers.first { $0.kind == kind }?.date ?? date) <= date
    }

    static func make(at now: Date, snapshot: WidgetSnapshot?, log: PrayerLog) -> DauraEntry {
        guard let place = snapshot?.place else {
            return DauraEntry(date: now, snapshot: nil, prayerDay: now, isLastNight: false, prayers: [], next: nil,
                              prayed: [], streak: 0, excused: false)
        }
        func times(_ day: Date) -> [PrayerMoment] {
            PrayerCalculator.times(latitude: place.latitude, longitude: place.longitude, on: day)
                .filter { $0.kind != .sunrise }
        }
        let today = times(now)
        let fajr = today.first { $0.kind == .fajr }?.date ?? now
        let day = log.prayerDay(at: now, fajr: fajr)
        let isLastNight = now < fajr
        let prayers = isLastNight ? times(day) : today
        let around = PrayerCalculator.around(now, latitude: place.latitude, longitude: place.longitude)
        let after = around.firstIndex { $0.date > now }
        let span = after.flatMap { $0 > 0 ? (from: around[$0 - 1], to: around[$0]) : nil }
        return DauraEntry(
            date: now,
            snapshot: snapshot,
            prayerDay: day,
            isLastNight: isLastNight,
            prayers: prayers,
            next: PrayerCalculator.next(after: now, latitude: place.latitude, longitude: place.longitude),
            span: span,
            // Isha can fall after midnight and still belongs to the day before.
            today: span?.to.kind == .isha && !today.contains { $0.date == span?.to.date }
                ? times(Calendar.current.date(byAdding: .day, value: -1, to: now) ?? now) : today,
            prayed: Set(PrayerKind.daily.filter { log.isPrayed($0, on: day) }),
            streak: log.streak(today: day),
            excused: log.isExcused(day)
        )
    }

    /// For the widget gallery and placeholders: a plausible afternoon in Lahore.
    static var preview: DauraEntry {
        let snapshot = WidgetSnapshot(
            place: .init(latitude: 31.55, longitude: 74.34, name: "Lahore", isEstimate: false),
            quran: .init(reader: "15-line Mushaf", place: "Page 293 · Al-Kahf 18:10", reciter: "Mishary Rashid Alafasy",
                         state: .idle, playing: nil)
        )
        var entry = make(at: .now, snapshot: snapshot, log: PrayerLog(defaults: UserDefaults(suiteName: "preview") ?? .standard))
        entry.prayed = [.fajr, .dhuhr]
        entry.streak = 6
        return entry
    }
}

struct DauraProvider: TimelineProvider {
    /// With an entry every few minutes, for a mark that moves along a bar: iOS moves only its own bars by itself.
    var movesAlong = false

    func placeholder(in context: Context) -> DauraEntry { .preview }

    func getSnapshot(in context: Context, completion: @escaping (DauraEntry) -> Void) {
        let snapshot = SharedStore.snapshot
        completion(context.isPreview && snapshot == nil ? .preview : entry(at: .now, snapshot))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<DauraEntry>) -> Void) {
        let now = Date()
        let snapshot = SharedStore.snapshot
        // A new entry at every prayer time over the next day, and at midnight for the verse and the hadith.
        var moments = [now]
        if let place = snapshot?.place {
            for offset in 0...1 {
                let day = Calendar.current.date(byAdding: .day, value: offset, to: now) ?? now
                moments += PrayerCalculator.times(latitude: place.latitude, longitude: place.longitude, on: day)
                    .map(\.date).filter { $0 > now }
            }
        }
        let midnight = Calendar.current.startOfDay(for: now.addingTimeInterval(86_400))
        moments.append(midnight)
        let horizon = now.addingTimeInterval(86_400)
        let refresh = now.addingTimeInterval(6 * 3600)
        if movesAlong, snapshot != nil {
            moments += stride(from: 300.0, through: 6 * 3600, by: 300).map(now.addingTimeInterval)
        }
        let log = PrayerLog.shared
        log.reload()
        let entries = Set(moments.filter { $0 <= horizon }).sorted().map { DauraEntry.make(at: $0, snapshot: snapshot, log: log) }
        completion(Timeline(entries: entries, policy: movesAlong ? .after(refresh) : .atEnd))
    }

    private func entry(at date: Date, _ snapshot: WidgetSnapshot?) -> DauraEntry {
        let log = PrayerLog.shared
        log.reload()
        return .make(at: date, snapshot: snapshot, log: log)
    }
}

// MARK: - Look

enum WidgetPalette {
    static let green = Color(UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(red: 0.408, green: 0.741, blue: 0.518, alpha: 1)
        : UIColor(red: 0.122, green: 0.392, blue: 0.220, alpha: 1) })
    static let greenDeep = Color(red: 0.075, green: 0.235, blue: 0.161)
    static let gold = Color(UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(red: 0.851, green: 0.682, blue: 0.333, alpha: 1)
        : UIColor(red: 0.635, green: 0.463, blue: 0.110, alpha: 1) })
    /// Gold that reads on the green card and on the black of the Dynamic Island, in light mode too.
    static let goldOnGreen = Color(red: 0.894, green: 0.749, blue: 0.443)
    static let paper = Color(UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(red: 0.11, green: 0.11, blue: 0.118, alpha: 1)
        : UIColor(red: 0.992, green: 0.984, blue: 0.965, alpha: 1) })
}

/// Shown until the app has been opened once and found where you are.
struct OpenAppPrompt: View {
    var symbol = "moon.stars.fill"
    var body: some View {
        VStack(spacing: 6) {
            Image(systemName: symbol).font(.title2).foregroundStyle(WidgetPalette.green)
            Text("Open Daura to set up").font(.caption.weight(.medium)).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

extension View {
    func widgetCard() -> some View {
        containerBackground(for: .widget) { WidgetPalette.paper }
    }

    /// The green of the prayer card on the Today tab, the same in light and dark.
    func greenCard() -> some View {
        foregroundStyle(.white)
            .environment(\.colorScheme, .dark)
            .containerBackground(for: .widget) {
                LinearGradient(colors: [Color(red: 0.137, green: 0.353, blue: 0.247), WidgetPalette.greenDeep],
                               startPoint: .topLeading, endPoint: .bottomTrailing)
                    .overlay {
                        GeometricPattern()
                            .stroke(.white.opacity(0.07), lineWidth: 1)
                            .frame(width: 220, height: 220)
                            .offset(x: 120, y: -40)
                    }
            }
    }
}
