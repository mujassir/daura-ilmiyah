import AppIntents
import SwiftUI
import WidgetKit

// MARK: - Prayer times

struct PrayerTimesWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "PrayerTimes", provider: DauraProvider()) { entry in
            PrayerTimesView(entry: entry)
                .widgetURL(DauraLink.prayer.url)
        }
        .configurationDisplayName("Prayer Times")
        .description("The prayer now and next with the time left, both dates, and today's times.")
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
        VStack(alignment: .leading, spacing: 0) {
            Text(PrayerCalculator.hijri(entry.date)).font(.system(size: 13 * scale, weight: .semibold)).minimumScaleFactor(0.5)
            Text(shortDay).font(.system(size: 11 * scale, weight: .medium)).foregroundStyle(.white.opacity(0.75))
            Spacer(minLength: 2)
            VStack(alignment: .leading, spacing: 0) {
                heading("NEXT", scale)
                Text(to.kind.title).font(.system(size: 24 * scale, weight: .bold)).minimumScaleFactor(0.7)
                Text(to.date.shortTime).font(.system(size: 14 * scale, weight: .medium)).foregroundStyle(.white.opacity(0.85))
            }
            .accessibilityElement(children: .combine)
            Spacer(minLength: 4)
            bar(from, to)
            timeLeft(from.kind.title, from, to, 11 * scale).padding(.top, 4)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func medium(_ from: PrayerMoment, _ to: PrayerMoment, _ scale: Double) -> some View {
        VStack(spacing: 0) {
            header(10 * scale) {
                HStack(spacing: 6) {
                    Text(PrayerCalculator.hijri(entry.date)).font(.system(size: 13 * scale, weight: .semibold)).minimumScaleFactor(0.75)
                    Text(shortDay).font(.system(size: 12 * scale, weight: .medium)).foregroundStyle(.white.opacity(0.75)).minimumScaleFactor(0.75)
                }
            }
            Spacer(minLength: 2)
            nowAndNext(from, to, 20 * scale, scale)
            bar(from, to).padding(.top, 5)
            timeLeft("Time left", from, to, 11 * scale).padding(.top, 3)
            Spacer(minLength: 2)
            HStack(spacing: 0) {
                ForEach(entry.today) { prayer in
                    VStack(spacing: 1) {
                        Text(prayer.kind.title).font(.system(size: 11 * scale, weight: .semibold))
                        Text(prayer.date.formatted(.dateTime.hour(.defaultDigits(amPM: .omitted)).minute())).font(.system(size: 12 * scale).monospacedDigit())
                    }
                    .minimumScaleFactor(0.7)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 4)
                    .modifier(PrayerGround(isNext: prayer.date == to.date, isPast: prayer.date <= entry.date))
                }
            }
        }
    }

    private func large(_ from: PrayerMoment, _ to: PrayerMoment, _ scale: Double) -> some View {
        VStack(spacing: 0) {
            header(12 * scale) {
                VStack(alignment: .leading, spacing: 1) {
                    Text(PrayerCalculator.hijri(entry.date)).font(.system(size: 17 * scale, weight: .semibold)).minimumScaleFactor(0.75)
                    Text(entry.date.formatted(.dateTime.weekday(.wide).day().month(.wide).year()))
                        .font(.system(size: 13 * scale, weight: .medium)).foregroundStyle(.white.opacity(0.75)).minimumScaleFactor(0.75)
                }
            }
            Spacer(minLength: 6)
            nowAndNext(from, to, 24 * scale, scale)
            bar(from, to).padding(.top, 7)
            timeLeft("Time left", from, to, 12 * scale).padding(.top, 5)
            Spacer(minLength: 8)
            VStack(spacing: 1) {
                ForEach(entry.today) { prayer in
                    HStack(spacing: 10) {
                        Image(systemName: prayer.kind.symbol).foregroundStyle(WidgetPalette.goldOnGreen).frame(width: 22 * scale)
                        Text(prayer.kind.title).fontWeight(.semibold)
                        Spacer()
                        Text(prayer.date.shortTime).monospacedDigit()
                    }
                    .font(.system(size: 15 * scale))
                    .padding(.horizontal, 10)
                    .frame(minHeight: 26 * scale, maxHeight: 36 * scale)
                    .modifier(PrayerGround(isNext: prayer.date == to.date, isPast: prayer.date <= entry.date))
                }
            }
        }
    }

    private var shortDay: String { entry.date.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated)) }

    private func heading(_ text: String, _ scale: Double) -> some View {
        Text(text).font(.system(size: 10 * scale, weight: .bold)).tracking(1).foregroundStyle(WidgetPalette.goldOnGreen)
    }

    /// The dates, and the place where at least some of its name fits beside them.
    private func header(_ size: Double, @ViewBuilder _ dates: () -> some View) -> some View {
        let dates = dates()
        return ViewThatFits(in: .horizontal) {
            HStack(alignment: .top, spacing: 8) {
                dates.layoutPriority(1)
                placeName(size).frame(idealWidth: 50, maxWidth: .infinity, alignment: .trailing)
            }
            dates.frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private func placeName(_ size: Double) -> some View {
        // A clock, when the place is only known from the time zone.
        HStack(spacing: 3) {
            Image(systemName: entry.place?.isEstimate == true ? "clock" : "location.fill")
            Text(entry.place?.name ?? "")
        }
        .font(.system(size: size, weight: .medium))
        .foregroundStyle(.white.opacity(0.75))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Times for \(entry.place?.name ?? "")")
    }

    private func nowAndNext(_ from: PrayerMoment, _ to: PrayerMoment, _ size: Double, _ scale: Double) -> some View {
        ViewThatFits(in: .horizontal) {
            ForEach([1, 0.9, 0.8, 0.7, 0.6], id: \.self) { ends(from, to, size * $0, scale) }
        }
    }

    private func ends(_ from: PrayerMoment, _ to: PrayerMoment, _ size: Double, _ scale: Double) -> some View {
        func time(_ moment: PrayerMoment) -> some View {
            Text(moment.date.shortTime).font(.system(size: size * 0.6, weight: .medium)).foregroundStyle(.white.opacity(0.85))
        }
        return HStack(alignment: .bottom) {
            VStack(alignment: .leading, spacing: 0) {
                heading("NOW", scale)
                HStack(alignment: .firstTextBaseline, spacing: 6) { Text(from.kind.title).font(.system(size: size, weight: .bold)); time(from) }
            }
            .accessibilityElement(children: .combine)
            Spacer(minLength: 8)
            VStack(alignment: .trailing, spacing: 0) {
                heading("NEXT", scale)
                HStack(alignment: .firstTextBaseline, spacing: 6) { time(to); Text(to.kind.title).font(.system(size: size, weight: .bold)) }
            }
            .accessibilityElement(children: .combine)
        }
    }

    /// Filled up to now. iOS moves it, so it is right between the widget's updates too.
    private func bar(_ from: PrayerMoment, _ to: PrayerMoment) -> some View {
        ProgressView(timerInterval: from.date...max(from.date, to.date), countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }
            .progressViewStyle(.linear)
            .tint(WidgetPalette.goldOnGreen)
            // The Home Screen's own track can hardly be seen on the green.
            .background { Capsule().fill(.white.opacity(0.18)).frame(height: 4) }
            .scaleEffect(y: 1.6)
            .padding(.vertical, 1)
            .accessibilityLabel("Time between prayers")
    }

    private func timeLeft(_ title: String, _ from: PrayerMoment, _ to: PrayerMoment, _ size: Double) -> some View {
        HStack(spacing: 6) {
            Text(title).fixedSize()
            // A running time takes all the width it is given.
            Countdown(from: from.date, to: to.date).frame(maxWidth: .infinity, alignment: .trailing)
        }
        .font(.system(size: size, weight: .medium))
        .foregroundStyle(.white.opacity(0.85))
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

/// The next prayer on a lighter ground, and those that have passed paler.
private struct PrayerGround: ViewModifier {
    var isNext: Bool
    var isPast: Bool

    func body(content: Content) -> some View {
        content
            .background(isNext ? .white.opacity(0.2) : .clear, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            .opacity(isPast ? 0.65 : 1)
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
