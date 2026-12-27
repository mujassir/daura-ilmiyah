import AppIntents
import SwiftUI
import WidgetKit

// MARK: - Prayer times

struct PrayerTimesWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "PrayerTimes", provider: DauraProvider(movesAlong: true)) { entry in
            PrayerTimesView(entry: entry)
                .widgetURL(DauraLink.prayer.url)
        }
        .configurationDisplayName("Prayer Times")
        .description("The prayer now and next with the time left, both dates, and the other prayers.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge, .accessoryCircular, .accessoryRectangular, .accessoryInline])
    }
}

struct PrayerTimesView: View {
    var entry: DauraEntry
    @Environment(\.widgetFamily) private var family
    /// The phone's text size, as far as a widget has room for it.
    @ScaledMetric private var textSize = 1.0

    var body: some View {
        if family.isAccessory {
            Group {
                if let next = entry.next {
                    switch family {
                    case .accessoryCircular: circular(next)
                    case .accessoryRectangular: rectangular(next)
                    default: Label("\(next.kind.title) \(next.date.shortTime)", systemImage: next.kind.symbol)
                    }
                } else {
                    Image(systemName: "moon.stars.fill")
                }
            }
            .widgetCard()
        } else if let span = entry.span {
            fitted { scale in
                switch family {
                case .systemMedium: medium(span.from, span.to, scale)
                case .systemLarge: large(span.from, span.to, scale)
                default: small(span.from, span.to, scale)
                }
            }
            .lineLimit(1)
            .greenCard()
        } else {
            OpenAppPrompt().widgetCard()
        }
    }

    // MARK: Home Screen: the prayer card of the Today tab

    /// In the largest letters in which every line fits.
    private func fitted(@ViewBuilder _ content: @escaping (Double) -> some View) -> some View {
        let largest = min(textSize, 1.35)
        return ViewThatFits(in: .vertical) {
            ForEach([largest] + [1.2, 1.1, 1, 0.93, 0.87, 0.8, 0.74, 0.68].filter { $0 < largest }, id: \.self) { content($0) }
        }
    }

    private func small(_ from: PrayerMoment, _ to: PrayerMoment, _ scale: Double) -> some View {
        VStack(spacing: 0) {
            dates(12 * scale)
            Spacer(minLength: 2)
            HStack(spacing: 6) {
                name(from.kind, 15 * scale)
                Spacer(minLength: 0)
                name(to.kind, 15 * scale)
            }
            Spacer(minLength: 2)
            timeLeft(from, to, 22 * scale)
            Spacer(minLength: 4)
            bar(from, to)
            times(from, to, 10.5 * scale).padding(.top, 2)
        }
    }

    private func medium(_ from: PrayerMoment, _ to: PrayerMoment, _ scale: Double) -> some View {
        VStack(spacing: 0) {
            dates(12 * scale)
            Spacer(minLength: 2)
            ends(from, to, 20 * scale, 22 * scale)
            Spacer(minLength: 2)
            bar(from, to)
            times(from, to, 12 * scale).padding(.top, 1)
            Spacer(minLength: 3)
            HStack(spacing: 7) {
                ForEach(entry.others) { prayer in
                    HStack(spacing: 4) {
                        Text(prayer.kind.title).foregroundStyle(soft)
                        Text(clock(prayer.date)).fontWeight(.medium).monospacedDigit()
                    }
                    .font(.system(size: 12 * scale))
                    .minimumScaleFactor(0.7)
                    .padding(.horizontal, 4)
                    .padding(.vertical, 5)
                    .frame(maxWidth: .infinity)
                    .modifier(PrayerBox())
                }
            }
        }
    }

    private func large(_ from: PrayerMoment, _ to: PrayerMoment, _ scale: Double) -> some View {
        VStack(spacing: 0) {
            dates(15 * scale)
            Spacer(minLength: 6)
            ends(from, to, 24 * scale, 28 * scale)
            Spacer(minLength: 6)
            bar(from, to)
            times(from, to, 14 * scale).padding(.top, 3)
            Spacer(minLength: 8)
            VStack(spacing: 7) {
                ForEach(entry.others) { prayer in
                    HStack(spacing: 10) {
                        Image(systemName: prayer.kind.symbol).foregroundStyle(WidgetPalette.goldOnGreen).frame(width: 22 * scale)
                        Text(prayer.kind.title).fontWeight(.medium)
                        if isUrdu { urdu(prayer.kind.urdu, 15 * scale).foregroundStyle(soft) }
                        Spacer()
                        Text(prayer.date.shortTime).fontWeight(.medium).monospacedDigit()
                    }
                    .font(.system(size: 16 * scale))
                    .padding(.horizontal, 12)
                    .frame(height: 40 * scale)
                    .modifier(PrayerBox())
                }
            }
        }
    }

    // MARK: Its parts

    /// The names and the Hijri date are in the app's supporting language too.
    private var isUrdu: Bool { entry.snapshot?.language == "ur" }
    private var soft: Color { .white.opacity(0.8) }

    /// Without AM and PM, which there is no room for and which these prayers do not need.
    private func clock(_ date: Date) -> String { date.formatted(.dateTime.hour(.defaultDigits(amPM: .omitted)).minute()) }

    /// Such as "Mon, 28 Dec", in this order everywhere.
    private static let day: DateFormatter = {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.dateFormat = "EEE, d MMM"
        return format
    }()

    /// A line of Nastaliq, which is drawn far above and below the letters: it takes only the room that they need.
    private func urdu(_ text: String, _ size: Double) -> some View {
        Text(text)
            .font(.system(size: size))
            .typesettingLanguage(.init(languageCode: .urdu))
            .fixedSize()
            .frame(height: size * 1.45)
    }

    private func dates(_ size: Double) -> some View {
        HStack(spacing: 6) {
            Text(Self.day.string(from: entry.date)).foregroundStyle(.white.opacity(0.9)).minimumScaleFactor(0.7)
            Group {
                // The marks keep the brackets and the number in the order of Urdu, and one space of Nastaliq is too narrow.
                if isUrdu { urdu("\u{2067}(\(PrayerCalculator.hijriDayInUrdu(entry.date).replacingOccurrences(of: " ", with: "\u{A0}\u{A0}")))\u{2069}", size * 1.15) }
                else { Text("(\(PrayerCalculator.hijriDay(entry.date)))").minimumScaleFactor(0.7) }
            }
            .foregroundStyle(WidgetPalette.goldOnGreen)
        }
        .font(.system(size: size, weight: .medium))
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .combine)
    }

    /// A prayer's name, and centred under it the one in the supporting language.
    private func name(_ kind: PrayerKind, _ size: Double) -> some View {
        VStack(spacing: 0) {
            Text(kind.title).font(.system(size: size, weight: .medium)).minimumScaleFactor(0.6)
            if isUrdu { urdu(kind.urdu, size * 0.8).foregroundStyle(soft) }
        }
        .accessibilityElement(children: .combine)
    }

    private func ends(_ from: PrayerMoment, _ to: PrayerMoment, _ size: Double, _ left: Double) -> some View {
        HStack(spacing: 4) {
            name(from.kind, size).frame(maxWidth: .infinity, alignment: .leading)
            // A running time takes all the width it is given.
            timeLeft(from, to, left).frame(width: left * 4.6)
            name(to.kind, size).frame(maxWidth: .infinity, alignment: .trailing)
        }
    }

    private func timeLeft(_ from: PrayerMoment, _ to: PrayerMoment, _ size: Double) -> some View {
        Text(timerInterval: from.date...max(from.date, to.date), countsDown: true)
            .font(.system(size: size, weight: .medium).monospacedDigit())
            .multilineTextAlignment(.center)
            .minimumScaleFactor(0.7)
            .foregroundStyle(WidgetPalette.goldOnGreen)
            .accessibilityLabel("Time left")
    }

    private func times(_ from: PrayerMoment, _ to: PrayerMoment, _ size: Double) -> some View {
        HStack {
            Text(from.date.shortTime)
            Spacer(minLength: 4)
            Text(to.date.shortTime)
        }
        .font(.system(size: size).monospacedDigit())
        .minimumScaleFactor(0.7)
        .foregroundStyle(soft)
    }

    /// Filled up to now, with a circle there.
    private func bar(_ from: PrayerMoment, _ to: PrayerMoment) -> some View {
        let part = min(1, max(0, entry.date.timeIntervalSince(from.date) / max(1, to.date.timeIntervalSince(from.date))))
        return GeometryReader { room in
            let x = 6.5 + (room.size.width - 13) * part
            ZStack(alignment: .leading) {
                Capsule().fill(.white.opacity(0.2)).frame(height: 5)
                Capsule().fill(WidgetPalette.goldOnGreen).frame(width: x, height: 5)
                Circle().fill(.white).frame(width: 13, height: 13).offset(x: x - 6.5)
            }
        }
        .frame(height: 13)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Time between prayers")
        .accessibilityValue(part.formatted(.percent.precision(.fractionLength(0))))
    }

    // MARK: Lock Screen

    private func circular(_ next: PrayerMoment) -> some View {
        ZStack {
            AccessoryWidgetBackground()
            VStack(spacing: 1) {
                Image(systemName: next.kind.symbol).font(.caption)
                Text(next.kind.title).font(.system(size: 11, weight: .semibold)).lineLimit(1).minimumScaleFactor(0.7)
                Text(next.date.formatted(.dateTime.hour(.defaultDigits(amPM: .omitted)).minute()))
                    .font(.system(size: 12, weight: .bold))
            }
        }
    }

    private func rectangular(_ next: PrayerMoment) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            Label(next.kind.title, systemImage: next.kind.symbol).font(.headline).widgetAccentable()
            Text(next.date.shortTime).font(.body.weight(.medium))
            Text(next.date, style: .relative).font(.caption).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// The soft ground of a prayer in the list.
private struct PrayerBox: ViewModifier {
    func body(content: Content) -> some View {
        content
            .background(.white.opacity(0.1), in: RoundedRectangle(cornerRadius: 9, style: .continuous))
            .accessibilityElement(children: .combine)
    }
}

// MARK: - Salah tracker

struct SalahTrackerWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "SalahTracker", provider: DauraProvider()) { entry in
            SalahTrackerView(entry: entry)
                .widgetURL(DauraLink.tracker.url)
        }
        .configurationDisplayName("Salah Tracker")
        .description("Tick off today's prayers and keep your streak.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge, .accessoryCircular, .accessoryRectangular])
    }
}

struct SalahTrackerView: View {
    var entry: DauraEntry
    @Environment(\.widgetFamily) private var family

    var body: some View {
        Group {
            if entry.place == nil {
                if family.isAccessory { Image(systemName: "checkmark.circle") } else { OpenAppPrompt(symbol: "checkmark.circle.fill") }
            } else {
                switch family {
                case .accessoryCircular:
                    Gauge(value: Double(entry.count), in: 0...5) {
                        Image(systemName: "checkmark")
                    } currentValueLabel: {
                        Text("\(entry.count)/5")
                    }
                    .gaugeStyle(.accessoryCircularCapacity)
                case .accessoryRectangular:
                    VStack(alignment: .leading, spacing: 2) {
                        Text(status).font(.headline).widgetAccentable()
                        HStack(spacing: 3) {
                            ForEach(PrayerKind.daily) { kind in
                                Image(systemName: entry.prayed.contains(kind) ? "checkmark.circle.fill" : "circle")
                            }
                        }
                        if entry.streak > 0 { Text(streakText).font(.caption) }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                case .systemSmall: small
                case .systemLarge: large
                default: medium
                }
            }
        }
        .widgetCard()
    }

    private var status: String {
        entry.excused ? "Excused today" : entry.count == 5 ? "All five prayed" : "\(entry.count) of 5 prayed"
    }

    private var streakText: String { "\(entry.streak) \(entry.streak == 1 ? "day" : "days") streak" }

    private var small: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Prayer tracker").font(.caption.weight(.semibold)).foregroundStyle(.secondary)
            ZStack {
                Circle().stroke(WidgetPalette.green.opacity(0.15), lineWidth: 9)
                Circle()
                    .trim(from: 0, to: Double(entry.count) / 5)
                    .stroke(WidgetPalette.green, style: StrokeStyle(lineWidth: 9, lineCap: .round))
                    .rotationEffect(.degrees(-90))
                VStack(spacing: 0) {
                    Text("\(entry.count)").font(.title.weight(.bold)).foregroundStyle(WidgetPalette.green)
                    Text("of 5").font(.caption2).foregroundStyle(.secondary)
                }
            }
            .frame(maxWidth: .infinity)
            streak
        }
    }

    private var medium: some View {
        VStack(spacing: 10) {
            header
            HStack(spacing: 0) {
                ForEach(PrayerKind.daily) { kind in
                    tick(kind, size: 40).frame(maxWidth: .infinity)
                }
            }
        }
    }

    private var large: some View {
        VStack(spacing: 10) {
            header
            ForEach(entry.prayers) { prayer in
                HStack(spacing: 12) {
                    tick(prayer.kind, size: 38, showsTitle: false)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(prayer.kind.title).font(.headline)
                        Text(prayer.kind.arabic).font(.caption).foregroundStyle(.secondary)
                    }
                    Spacer()
                    Text(prayer.date.shortTime).font(.subheadline.weight(.medium)).monospacedDigit()
                        .foregroundStyle(entry.hasOpened(prayer.kind) ? .primary : .secondary)
                }
            }
            Spacer(minLength: 0)
        }
    }

    private var header: some View {
        HStack {
            VStack(alignment: .leading, spacing: 1) {
                Text(status).font(.headline)
                if entry.isLastNight {
                    Text("Yesterday's prayers, until Fajr").font(.caption2).foregroundStyle(.secondary)
                }
            }
            Spacer()
            streak
        }
    }

    @ViewBuilder
    private var streak: some View {
        if entry.streak > 0 {
            Label(streakText, systemImage: "flame.fill")
                .font(.caption.weight(.semibold))
                .foregroundStyle(WidgetPalette.gold)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
        }
    }

    /// A prayer's tick. Tapping it ticks the prayer without opening the app; it can't be ticked before its time.
    private func tick(_ kind: PrayerKind, size: CGFloat, showsTitle: Bool = true) -> some View {
        let prayed = entry.prayed.contains(kind)
        let open = entry.hasOpened(kind) || prayed
        return Button(intent: TogglePrayerIntent(prayer: kind, day: entry.prayerDay)) {
            VStack(spacing: 4) {
                ZStack {
                    Circle().fill(prayed ? WidgetPalette.green : WidgetPalette.green.opacity(0.12))
                    Image(systemName: prayed ? "checkmark" : kind.symbol)
                        .font(.system(size: size * 0.38, weight: prayed ? .bold : .medium))
                        .foregroundStyle(prayed ? .white : WidgetPalette.green)
                }
                .frame(width: size, height: size)
                if showsTitle {
                    Text(kind.title).font(.caption2.weight(.medium)).lineLimit(1).minimumScaleFactor(0.8)
                }
            }
            .opacity(open ? 1 : 0.35)
        }
        .buttonStyle(.plain)
        .disabled(!open)
        .accessibilityLabel(kind.title)
        .accessibilityValue(prayed ? "Prayed" : open ? "Not ticked" : "Not time yet")
    }
}

extension WidgetFamily {
    var isAccessory: Bool {
        self == .accessoryCircular || self == .accessoryRectangular || self == .accessoryInline
    }
}

#Preview("Tracker", as: .systemMedium) {
    SalahTrackerWidget()
} timeline: {
    DauraEntry.preview
}
