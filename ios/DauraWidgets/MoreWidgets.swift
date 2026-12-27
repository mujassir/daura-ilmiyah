import AppIntents
import SwiftUI
import WidgetKit

// MARK: - Qur'an player

struct QuranPlayerWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "QuranPlayer", provider: DauraProvider()) { entry in
            QuranPlayerView(entry: entry)
                .widgetURL(DauraLink.quran.url)
        }
        .configurationDisplayName("Qur'an")
        .description("Carry on reading, or listen from where you stopped.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

struct QuranPlayerView: View {
    var entry: DauraEntry
    @Environment(\.widgetFamily) private var family

    private var quran: WidgetSnapshot.Quran? { entry.snapshot?.quran }
    private var isOn: Bool { quran.map { $0.state != .idle } ?? false }

    var body: some View {
        Group {
            if let quran {
                if family == .systemSmall { small(quran) } else { medium(quran) }
            } else {
                OpenAppPrompt(symbol: "book.closed.fill")
            }
        }
        .widgetCard()
    }

    private func small(_ quran: WidgetSnapshot.Quran) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Image(systemName: isOn ? "waveform" : "book.closed.fill")
                    .font(.title3)
                    .foregroundStyle(WidgetPalette.green)
                Spacer()
                playButton(quran, size: 40)
            }
            Spacer(minLength: 0)
            Text(label(quran)).font(.caption.weight(.semibold)).foregroundStyle(WidgetPalette.green)
            Text(quran.playing ?? quran.place).font(.subheadline.weight(.semibold)).lineLimit(2)
            Text(quran.reciter).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
        }
    }

    private func medium(_ quran: WidgetSnapshot.Quran) -> some View {
        HStack(spacing: 14) {
            Image(systemName: isOn ? "waveform" : "book.closed.fill")
                .font(.system(size: 26, weight: .semibold))
                .foregroundStyle(WidgetPalette.green)
                .frame(width: 60, height: 60)
                .background(WidgetPalette.green.opacity(0.12), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            VStack(alignment: .leading, spacing: 3) {
                Text(label(quran)).font(.caption.weight(.semibold)).foregroundStyle(WidgetPalette.green)
                Text(quran.playing ?? quran.place).font(.headline).lineLimit(2)
                Label(quran.reciter, systemImage: "person.wave.2").font(.caption).foregroundStyle(.secondary).lineLimit(1)
            }
            Spacer(minLength: 0)
            playButton(quran, size: 50)
        }
    }

    private func label(_ quran: WidgetSnapshot.Quran) -> String {
        switch quran.state {
        case .playing, .loading: "Now Playing"
        case .paused: "Paused"
        case .idle: quran.reader
        }
    }

    /// Plays from where reading stopped, or pauses. iOS runs it in the app, which plays in the background.
    private func playButton(_ quran: WidgetSnapshot.Quran, size: CGFloat) -> some View {
        Button(intent: PlayQuranIntent()) {
            Image(systemName: quran.state == .playing || quran.state == .loading ? "pause.fill" : "play.fill")
                .font(.system(size: size * 0.38, weight: .semibold))
                .foregroundStyle(.white)
                .frame(width: size, height: size)
                .background(Circle().fill(WidgetPalette.green))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(quran.state == .playing ? "Pause" : "Play")
    }
}

// MARK: - Verse and hadith of the day

struct VerseWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "VerseOfTheDay", provider: DauraProvider()) { entry in
            DailyView(entry: entry, words: .init(entry.verse))
                .widgetURL(DauraLink.today.url)
        }
        .configurationDisplayName("Verse of the Day")
        .description("A new ayah each day, with its meaning.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge, .accessoryRectangular])
    }
}

struct HadithWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "HadithOfTheDay", provider: DauraProvider()) { entry in
            DailyView(entry: entry, words: .init(entry.hadith))
                .widgetURL(DauraLink.today.url)
        }
        .configurationDisplayName("Hadith of the Day")
        .description("A short, authentic hadith each day, with its meaning.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge, .accessoryRectangular])
    }
}

/// What the verse and the hadith have in common.
struct DailyWords {
    var isHadith: Bool
    var arabic: String
    var english: String
    var urdu: String
    var reference: String
    var urduReference: String

    init(_ verse: Verse) {
        (isHadith, arabic, english, urdu) = (false, verse.arabic, verse.english, verse.urdu)
        (reference, urduReference) = (verse.reference, verse.urduReference)
    }

    init(_ hadith: DailyHadith) {
        (isHadith, arabic, english, urdu) = (true, hadith.arabic, hadith.english, hadith.urdu)
        (reference, urduReference) = (hadith.reference, hadith.urduReference)
    }

    var title: String { isHadith ? "Hadith of the day" : "Verse of the day" }
}

struct DailyView: View {
    var entry: DauraEntry
    var words: DailyWords
    @Environment(\.widgetFamily) private var family

    /// The translation and the reference are in the app's supporting language.
    private var isUrdu: Bool { entry.snapshot?.language == "ur" }
    private var side: Alignment { isUrdu ? .trailing : .leading }

    /// Nastaliq, which iOS otherwise uses only if Urdu is among the iPhone's languages, looks smaller than Latin letters
    /// of the same size, so it has its own.
    private func meaning(urdu: CGFloat, english: Font) -> some View {
        Text(isUrdu ? words.urdu : words.english)
            .font(isUrdu ? .system(size: urdu) : english)
            .typesettingLanguage(.init(languageCode: .urdu), isEnabled: isUrdu)
    }

    private var reference: some View {
        Text(isUrdu ? words.urduReference : words.reference)
            .typesettingLanguage(.init(languageCode: .urdu), isEnabled: isUrdu)
    }

    @ScaledMetric(relativeTo: .subheadline) private var subheadline = 15.0
    @ScaledMetric(relativeTo: .title3) private var title3 = 20.0

    /// In the largest letters in which all of the words fit: none of an ayah or a hadith is ever cut off.
    private func fitted(@ViewBuilder _ content: @escaping (Double) -> some View) -> some View {
        ViewThatFits(in: .vertical) {
            ForEach([1, 0.93, 0.87, 0.8, 0.74, 0.68, 0.62, 0.55], id: \.self) { content($0).fixedSize(horizontal: false, vertical: true) }
        }
    }

    /// Opens the app on the share preview. It takes taps around it too, without taking room from the words.
    private var share: some View {
        Button(intent: ShareDailyIntent(isHadith: words.isHadith, day: entry.date)) {
            Image(systemName: "square.and.arrow.up")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(WidgetPalette.green)
                .padding(14)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .padding(-14)
        .accessibilityLabel(words.isHadith ? "Share hadith" : "Share verse")
    }

    var body: some View {
        Group {
            switch family {
            case .accessoryRectangular:
                VStack(alignment: side.horizontal, spacing: 1) {
                    meaning(urdu: 14, english: .caption).lineLimit(isUrdu ? 2 : 3)
                        .multilineTextAlignment(isUrdu ? .trailing : .leading)
                        .minimumScaleFactor(isUrdu ? 0.8 : 0.75)
                    reference.font(.caption2).foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, alignment: side)
            case .systemSmall:
                VStack(alignment: side.horizontal, spacing: 6) {
                    HStack {
                        if isUrdu { share; Spacer() }
                        Image(systemName: "quote.opening").foregroundStyle(WidgetPalette.gold)
                        if !isUrdu { Spacer(); share }
                    }
                    fitted { scale in
                        meaning(urdu: 18 * scale, english: .system(size: subheadline * scale, weight: .medium))
                            .multilineTextAlignment(isUrdu ? .trailing : .leading)
                    }
                    Spacer(minLength: 0)
                    reference.font(.caption2.weight(.semibold)).foregroundStyle(WidgetPalette.green)
                        .lineLimit(1).minimumScaleFactor(0.7)
                }
                .frame(maxWidth: .infinity, alignment: side)
            default:
                let isLarge = family == .systemLarge
                VStack(spacing: 0) {
                    HStack {
                        Text(words.title).font(.caption.weight(.semibold)).foregroundStyle(.secondary)
                        Spacer()
                        share
                    }
                    Spacer(minLength: 0)
                    fitted { scale in
                        VStack(spacing: isLarge ? 18 * scale : scale < 1 || isUrdu ? 4 : 8) {
                            Text(words.arabic)
                                .font(.system(size: (isLarge ? 34 : 24) * scale))
                                .environment(\.layoutDirection, .rightToLeft)
                                .foregroundStyle(WidgetPalette.green)
                                .padding(.top, 7) // its marks reach above the line
                            meaning(urdu: (isLarge ? 25 : 17) * scale, english: .system(size: (isLarge ? title3 : subheadline) * scale))
                            reference.font(.caption.weight(.semibold)).foregroundStyle(WidgetPalette.gold)
                        }
                        .multilineTextAlignment(.center)
                    }
                    Spacer(minLength: 0)
                }
            }
        }
        .widgetCard()
    }
}

// MARK: - Qibla

struct QiblaWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "Qibla", provider: DauraProvider()) { entry in
            QiblaAccessoryView(entry: entry)
                .widgetURL(DauraLink.qibla.url)
        }
        .configurationDisplayName("Qibla")
        .description("The direction of the Qibla from true north.")
        .supportedFamilies([.accessoryCircular, .accessoryInline])
    }
}

struct QiblaAccessoryView: View {
    var entry: DauraEntry
    @Environment(\.widgetFamily) private var family

    var body: some View {
        Group {
            if let place = entry.place {
                let degrees = Qibla.bearing(latitude: place.latitude, longitude: place.longitude)
                if family == .accessoryInline {
                    Label("Qibla \(Int(degrees.rounded()))° \(Qibla.compass(degrees))", systemImage: "location.north.line")
                } else {
                    ZStack {
                        AccessoryWidgetBackground()
                        VStack(spacing: 0) {
                            Text("N").font(.system(size: 8, weight: .bold)).foregroundStyle(.secondary)
                            Image(systemName: "location.north.fill")
                                .font(.system(size: 18, weight: .semibold))
                                .rotationEffect(.degrees(degrees))
                                .widgetAccentable()
                            Text("\(Int(degrees.rounded()))°").font(.system(size: 11, weight: .bold))
                        }
                    }
                    .accessibilityLabel("Qibla \(Int(degrees.rounded())) degrees from north")
                }
            } else {
                Image(systemName: "location.north.line")
            }
        }
        .widgetCard()
    }
}
