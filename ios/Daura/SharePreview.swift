import Photos
import PhotosUI
import SwiftUI

// Share for an ayah, a hadith or a dua: a preview of the picture card it is sent as, with its choices (docs/share-preview.md).
// The photos behind them are in SharePhoto.swift.

// MARK: - What is shared

/// An ayah, a hadith or a dua, as the card and the text show it.
struct SharePiece: Identifiable {

    /// A part said by itself; most have one.
    struct Part {
        var who: DuaText?
        var times: String?
        var arabic: String
        var pronunciation: String?
        var meaning = DuaText(en: "", ro: "", ur: "")
    }

    let id = UUID()
    var title: DuaText?
    var parts: [Part]
    var source: DuaText
    /// "Sahih", and who said so.
    var grade: DuaText?
    var gradeBy: DuaText?
    var strength: FullHadith.Strength?
    /// Its place in the Qur'an, for a whole ayah: it has the translations of the reader.
    var verse: Int?
    /// Where its words are in the Qur'an, for a dua from it.
    var quran: ArabicQuote?

    /// The languages there is a meaning in.
    var languages: [DuaMeaning] {
        [.english, .roman, .urdu].filter { language in parts.contains { !language.of($0.meaning).isEmpty } }
    }
    var hasPronunciation: Bool { parts.contains { $0.pronunciation?.isEmpty == false } }
}

extension SharePiece {
    /// A whole ayah, by its place in the Qur'an.
    static func ayah(_ verse: Int, text: MushafText) -> SharePiece {
        let chapter = text.chapter(text.verseSurah[verse]), place = "\(text.verseSurah[verse]):\(text.verseAyah[verse])"
        let name = "\(chapter?.name ?? "Surah") \(place)"
        return SharePiece(parts: [Part(arabic: "")],
                          source: DuaText(en: name, ro: name, ur: "\(chapter?.urdu ?? "سورۃ") \u{2068}\(place)\u{2069}"), verse: verse)
    }

    /// The verse of the day, often a part of its ayah, with the translations it comes with.
    static func daily(_ verse: Verse) -> SharePiece {
        SharePiece(parts: [Part(arabic: verse.arabic, meaning: DuaText(en: verse.english, ro: "", ur: verse.urdu))],
                   source: DuaText(en: verse.reference, ro: verse.reference, ur: verse.urduReference))
    }

    /// The hadith of the day, with its title and grade as in Learn.
    static func daily(_ hadith: DailyHadith) -> SharePiece? { DuaLibrary.daily(hadith).map(learn) }

    static func hadith(_ entry: HadithEntry) -> SharePiece {
        let hadith = entry.hadith, first = hadith.g?.first { $0.count > 1 }
        // The grade the app shows beside the hadith, or else the first scholar's own words.
        let grade = hadith.k?.name ?? first?[1]
        return SharePiece(parts: [Part(arabic: hadith.ar, meaning: DuaText(en: hadith.en, ro: "", ur: hadith.ur ?? ""))],
                          source: DuaText(en: entry.name, ro: entry.name, ur: "\(entry.book.ur) \u{2068}\(hadith.n)\u{2069}"),
                          grade: grade.map { DuaText(en: $0, ro: $0, ur: $0) },
                          gradeBy: first.map { DuaText(en: "\($0[1]), by \($0[0])", ro: "\($0[1]), by \($0[0])", ur: "\($0[1]), by \($0[0])") },
                          strength: hadith.k)
    }

    /// From Learn Duas, or the hadith of Learn.
    static func learn(_ dua: LearnDua) -> SharePiece {
        func by(_ grades: [[String]]) -> String { grades.map { "\($0[0]): \($0[1])" }.joined(separator: " · ") }
        return SharePiece(title: dua.title,
                          parts: dua.lines.map { Part(who: $0.who, times: $0.times.map { "\($0) times" }, arabic: $0.ar, pronunciation: $0.tr, meaning: $0.meaning) },
                          source: DuaText(en: dua.source.joined(separator: ", "), ro: dua.source.joined(separator: ", "), ur: dua.sourceUr.joined(separator: "، ")),
                          gradeBy: dua.grades.isEmpty ? nil : DuaText(en: by(dua.grades), ro: by(dua.gradesRo), ur: by(dua.gradesUr)),
                          quran: dua.quran)
    }

    static func dua(_ dua: Dua) -> SharePiece {
        func same(_ text: String) -> DuaText { DuaText(en: text, ro: "", ur: "") }
        return SharePiece(title: same(dua.title),
                          parts: [Part(times: dua.times, arabic: dua.arabic, pronunciation: dua.translit, meaning: same(dua.meaning))],
                          source: same(dua.source))
    }
}

// MARK: - The look

enum ShareShape: String, CaseIterable, Identifiable, Codable {
    case vertical, portrait, square, horizontal
    var id: String { rawValue }
    var name: String {
        switch self {
        case .vertical: "Vertical"
        case .portrait: "Portrait"
        case .square: "Square"
        case .horizontal: "Horizontal"
        }
    }
    var ratio: String {
        switch self {
        case .vertical: "9:16"
        case .portrait: "4:5"
        case .square: "1:1"
        case .horizontal: "16:9"
        }
    }
    /// In points; the picture has three times as many pixels.
    var size: CGSize {
        switch self {
        case .vertical: CGSize(width: 360, height: 640)
        case .portrait: CGSize(width: 360, height: 450)
        case .square: CGSize(width: 360, height: 360)
        case .horizontal: CGSize(width: 640, height: 360)
        }
    }
    /// How small the text may become. A horizontal picture is shown smaller on a phone.
    var smallest: Double { self == .horizontal ? 0.8 : 0.62 }
}

enum ShareStyle: String, CaseIterable, Identifiable, Codable {
    case photo, panel, page, plain
    var id: String { rawValue }
    var name: String {
        switch self {
        case .photo: "Full Photo"
        case .panel: "Panel"
        case .page: "Page"
        case .plain: "Plain"
        }
    }
}

enum ShareBackground: String, CaseIterable, Identifiable, Codable {
    case green, cream, dark
    var id: String { rawValue }
    var name: String { rawValue.capitalized }
    var isLight: Bool { self == .cream }
    // Fixed colours, as a picture has no dark mode.
    var color: Color {
        switch self {
        case .green: Palette.greenDeep
        case .cream: Color(red: 0.965, green: 0.941, blue: 0.878)
        case .dark: Color(red: 0.075, green: 0.082, blue: 0.098)
        }
    }
    var accent: Color { Self.accent(isLight: isLight) }

    static func accent(isLight: Bool) -> Color { isLight ? Color(red: 0.514, green: 0.365, blue: 0.094) : Palette.goldOnGreen }
    /// The text colours that can be read on a light or a dark ground.
    static func inks(isLight: Bool) -> [(name: String, color: Color)] {
        let accent = accent(isLight: isLight)
        return isLight ? [("Dark", Color(red: 0.137, green: 0.161, blue: 0.188)), ("Green", Color(red: 0.122, green: 0.392, blue: 0.220)), ("Brown", accent)]
            : [("White", .white), ("Cream", Color(red: 0.965, green: 0.941, blue: 0.878)), ("Gold", accent)]
    }
}

/// The choices of the preview, kept for the next share.
struct ShareLook: Codable, Equatable {
    /// A part of the day has its own photo to start with.
    enum PartOfDay: String, Codable {
        case morning, day, evening, night

        init(hour: Int) {
            switch hour {
            case 5..<11: self = .morning
            case 11..<16: self = .day
            case 16..<20: self = .evening
            default: self = .night
            }
        }

        var photoID: String {
            switch self {
            case .morning: "sunrise"
            case .day: "sea"
            case .evening: "sunset"
            case .night: "night"
            }
        }
    }

    /// nil until one is chosen.
    private var chosenStyle: ShareStyle?
    var shape = ShareShape.vertical
    /// By its id: the last one chosen, also while a plain card is shown.
    var photoID = "sunrise"
    /// When that was; nil before the first share.
    private var partOfDay: PartOfDay?
    /// From 0, just dark enough to read the text, to 1.
    var shade = 0.0
    var blur = 0.0
    /// Of a plain card.
    var background = ShareBackground.green
    var pattern = false
    /// Its place among the inks.
    var ink = 0
    var centred = true
    var arabicSize = 1.0
    var meaningSize = 1.0
    /// nil for the app's own Arabic font.
    var arabicFont: String?
    var showsMeaning = true
    var showsPronunciation = false
    /// nil until one is chosen here: a translation or a language other than the supporting one's.
    private var translation: Int?
    private var language: String?
    /// The supporting language they were chosen with. With another one they no longer count.
    private var chosenWith: String?
    // Of a video. Both can be missing, as in a look that was kept before there were any.
    /// nil: the reciter chosen in the app.
    var reciter: Int?
    private var marks: Bool?

    private static let key = "share.look"

    static var saved: ShareLook {
        UserDefaults.standard.data(forKey: key).flatMap { try? JSONDecoder().decode(ShareLook.self, from: $0) } ?? ShareLook()
    }

    func save() {
        if let data = try? JSONEncoder().encode(self) { UserDefaults.standard.set(data, forKey: Self.key) }
    }

    /// The photo of the last share stays in the same part of the day. At another time, and the first time, it is that time's.
    mutating func open(hour: Int) {
        let now = PartOfDay(hour: hour)
        if partOfDay != now { photoID = now.photoID }
        partOfDay = now
    }

    /// An ayah's translation: in the supporting language, and the reader's own one where that is in it.
    func translation(_ support: SupportLanguage, reader: Int) -> QuranTranslation? {
        if chosenWith == support.rawValue, let translation, let chosen = QuranTranslation.find(translation) { return chosen }
        if let own = QuranTranslation.find(reader), own.code == support.rawValue { return own }
        return QuranTranslation.languages.flatMap(\.translations).first { $0.code == support.rawValue }
    }

    /// The meaning of a hadith, a dua or the verse of the day.
    func language(_ support: SupportLanguage) -> DuaMeaning {
        if chosenWith == support.rawValue, let language, let chosen = DuaMeaning(rawValue: language) { return chosen }
        return support == .urdu ? .urdu : .english
    }

    mutating func choose(translation id: Int, _ support: SupportLanguage) { keep(support); translation = id }
    mutating func choose(language meaning: DuaMeaning, _ support: SupportLanguage) { keep(support); language = meaning.rawValue }

    private mutating func keep(_ support: SupportLanguage) {
        if chosenWith != support.rawValue { translation = nil; language = nil }
        chosenWith = support.rawValue
    }

    var face: ArabicFont { .resolve(arabicFont ?? UserDefaults.standard.string(forKey: ArabicFont.storageKey) ?? "") }

    var style: ShareStyle {
        get { chosenStyle ?? .photo }
        set { chosenStyle = newValue }
    }
    /// The word being recited has another colour.
    var marksWords: Bool {
        get { marks ?? true }
        set { marks = newValue }
    }
    var photo: SharePhoto? { SharePhoto.find(photoID) ?? SharePhoto.library.first }

    /// The ground the text is on.
    var isLight: Bool {
        switch style {
        case .photo: false
        case .panel, .page: true
        case .plain: background.isLight
        }
    }
    var accent: Color { ShareBackground.accent(isLight: isLight) }
    var inks: [(name: String, color: Color)] { ShareBackground.inks(isLight: isLight) }
    var inkColor: Color { inks[min(max(ink, 0), inks.count - 1)].color }
    /// Of the word being recited: the accent, which is the last ink, or the first where the text has that one.
    var markColor: Color { ink >= inks.count - 1 ? inks[0].color : accent }

    /// The photo's share of a card with a panel: beside it in a horizontal one, else above it, where it takes the room the words leave.
    var isSideBySide: Bool { style == .panel && shape == .horizontal }
    static let sidePhoto: CGFloat = 230
    /// Around the page, over the photo.
    static let pageMargin: CGFloat = 24
    var wordsWidth: CGFloat {
        switch style {
        case .photo, .plain: shape.size.width
        case .panel: isSideBySide ? shape.size.width - Self.sidePhoto : shape.size.width
        case .page: shape.size.width - Self.pageMargin * 2
        }
    }
}

// MARK: - The card

/// Everything on the card, ready to be drawn.
struct ShareCardContent: Equatable {
    struct Part: Equatable {
        var heading: String?
        var arabic: String
        /// The same in the King Fahd Complex's spelling, which the Madinah font is made for and which no other font can draw.
        var hafs: String?
        var pronunciation: String?
        var meaning: String?
    }
    var title: String?
    var parts: [Part]
    var source: String
    var grade: String?
    var strength: FullHadith.Strength?
    /// The scholar who graded it, or the reciter of a video.
    var credits: [String]
    /// The meaning's language: its code, for the lettering and the direction.
    var code: String
    /// The title, the source and the headings are in Urdu.
    var isUrdu: Bool

    /// The same as text, for sharing it without a picture.
    var plain: String {
        let words = parts.map { [$0.heading, $0.arabic, $0.pronunciation, $0.meaning].compactMap(\.self).filter { !$0.isEmpty }.joined(separator: "\n\n") }
        let grade = grade.map { " (\($0))" } ?? ""
        return ([title].compactMap(\.self) + words + [(["— \(source)\(grade)"] + credits).joined(separator: "\n")]).joined(separator: "\n\n")
    }
}

/// How the words fit on the card.
struct ShareFit: Equatable {
    var scale: Double
    /// Of the words, in points.
    var height: CGFloat
}

struct ShareCard: View {
    let content: ShareCardContent
    let look: ShareLook
    let fit: ShareFit
    /// Letters of the Arabic in another colour, counted in unicode scalars: the word being recited.
    var marked: Range<Int>?

    private var size: CGSize { look.shape.size }
    private var words: some View { ShareCardWords(content: content, look: look, scale: fit.scale, marked: marked) }

    var body: some View {
        // In overlays, so that nothing on the card can make it larger.
        Color.black
            .frame(width: size.width, height: size.height)
            .overlay {
                switch look.style {
                case .photo: photo
                case .panel: panel
                case .page: page
                case .plain: plain
                }
            }
            .clipped()
            // A picture is the same whatever the device is set to.
            .environment(\.colorScheme, .light)
            .environment(\.dynamicTypeSize, .large)
            .environment(\.layoutDirection, .leftToRight)
    }

    private var plain: some View {
        look.background.color
            .overlay {
                if look.pattern {
                    GeometricPattern().stroke(look.accent.opacity(0.13), lineWidth: 1)
                        .frame(width: size.width * 1.35, height: size.width * 1.35)
                }
            }
            .overlay { RoundedRectangle(cornerRadius: 10, style: .continuous).strokeBorder(look.accent.opacity(0.65), lineWidth: 1).padding(12) }
            .overlay { words }
    }

    /// The text over the upper part, and the shade no darker or longer than it needs.
    @ViewBuilder private var photo: some View {
        if let photo = look.photo {
            let light = photo.light(in: size, subject: Self.photoSubject)
            let top = Self.photoTop(look.shape), end = top + fit.height
            let upper = Self.stronger(light.shade(from: top - 10, to: end + 10), by: look.shade)
            let rest = min(upper, 0.12 + look.shade * 0.3)
            // Down to the words' end it is even; then it fades, as far as there is room.
            let solid = min((end + 10) / size.height, 1), faded = min(solid + 0.16, 1)
            SharePhotoFill(photo: photo, size: size, subject: Self.photoSubject, blur: look.blur)
                .overlay {
                    LinearGradient(stops: [.init(color: .black.opacity(upper), location: 0), .init(color: .black.opacity(upper), location: solid),
                                           .init(color: .black.opacity(rest), location: faded), .init(color: .black.opacity(rest), location: 1)],
                                   startPoint: .top, endPoint: .bottom)
                }
                .overlay(alignment: .top) { words.padding(.top, top) }
        }
    }

    private static func stronger(_ shade: Double, by more: Double) -> Double { shade + max(0.9 - shade, 0) * more }

    @ViewBuilder private var panel: some View {
        let paper = ShareBackground.cream.color
        if let photo = look.photo {
            if look.isSideBySide {
                HStack(spacing: 0) {
                    SharePhotoFill(photo: photo, size: CGSize(width: ShareLook.sidePhoto, height: size.height), subject: 0.6)
                    look.accent.frame(width: 2)
                    paper.overlay { words }
                }
            } else {
                let height = max(size.height - fit.height - Self.around(look), Self.leastPhoto(look.shape))
                VStack(spacing: 0) {
                    SharePhotoFill(photo: photo, size: CGSize(width: size.width, height: height), subject: 0.6)
                    look.accent.frame(height: 2)
                    paper.overlay { words }
                }
            }
        }
    }

    @ViewBuilder private var page: some View {
        if let photo = look.photo {
            SharePhotoFill(photo: photo, size: size, subject: Self.photoSubject, blur: look.blur)
                .overlay {
                    words.padding(.vertical, 28).background {
                        RoundedRectangle(cornerRadius: 14, style: .continuous).fill(.white)
                            .overlay { RoundedRectangle(cornerRadius: 9, style: .continuous).strokeBorder(look.accent.opacity(0.7), lineWidth: 1).padding(7) }
                            .shadow(color: .black.opacity(0.3), radius: 10, y: 3)
                    }
                }
        }
    }

    // MARK: Room

    /// How far down the photo's subject is, below the text.
    private static let photoSubject = 0.75
    /// Between the text and the edge.
    private static let margin: CGFloat = 30
    private static func photoTop(_ shape: ShareShape) -> CGFloat { shape == .vertical ? 56 : margin }
    private static func leastPhoto(_ shape: ShareShape) -> CGFloat { shape.size.height * (shape == .vertical ? 0.24 : 0.2) }
    /// All that is above and below the words, without the photo of a panel.
    private static func around(_ look: ShareLook) -> CGFloat {
        switch look.style {
        case .plain: margin * 2
        case .photo: photoTop(look.shape) + margin
        case .panel: 26 * 2 + 2
        case .page: ShareLook.pageMargin * 2 + 28 * 2
        }
    }

    /// The largest scale at which all the words are on the card; nil where they would be too small to read.
    @MainActor static func fit(_ content: ShareCardContent, _ look: ShareLook) -> ShareFit? {
        let room = look.shape.size.height - around(look) - (look.style == .panel && !look.isSideBySide ? leastPhoto(look.shape) : 0)
        func measure(_ scale: Double) -> ShareFit? {
            var height = CGFloat.infinity
            ImageRenderer(content: ShareCardWords(content: content, look: look, scale: scale).environment(\.dynamicTypeSize, .large)).render { size, _ in height = size.height }
            return height <= room ? ShareFit(scale: scale, height: height) : nil
        }
        // Over a photo, or with one above, short words leave some of it to see.
        var low = look.shape.smallest, high = look.style == .plain || look.isSideBySide ? 1.5 : 1.2
        guard var best = measure(low) else { return nil }
        if let largest = measure(high) { return largest }
        for _ in 0..<5 {
            let middle = (low + high) / 2
            if let fit = measure(middle) { low = middle; best = fit } else { high = middle }
        }
        return best
    }

    @MainActor static func picture(_ content: ShareCardContent, _ look: ShareLook, fit: ShareFit) -> UIImage? {
        let renderer = ImageRenderer(content: ShareCard(content: content, look: look, fit: fit))
        renderer.scale = 3
        renderer.isOpaque = true
        return renderer.uiImage
    }
}

/// The words of a card, as high as they need to be.
private struct ShareCardWords: View {
    let content: ShareCardContent
    let look: ShareLook
    let scale: Double
    var marked: Range<Int>?

    private var isRight: Bool { ["ur", "fa", "ps", "sd"].contains(content.code) }

    var body: some View {
        VStack(alignment: look.centred ? .center : content.isUrdu ? .trailing : .leading, spacing: 12 * scale) {
            if let title = content.title { label(title, size: 14, weight: .semibold).foregroundStyle(look.accent) }
            ForEach(Array(content.parts.enumerated()), id: \.offset) { _, part in words(part) }
            VStack(alignment: look.centred ? .center : content.isUrdu ? .trailing : .leading, spacing: 4 * scale) {
                HStack(spacing: 8 * scale) {
                    label(content.source, size: 13, weight: .semibold).foregroundStyle(look.accent)
                    if let grade = content.grade {
                        Text(grade).font(.system(size: 11 * scale, weight: .semibold)).foregroundStyle(.white)
                            .padding(.horizontal, 8 * scale).padding(.vertical, 3 * scale)
                            .background(tint, in: Capsule())
                    }
                }
                ForEach(content.credits, id: \.self) { credit in
                    Text(credit).font(.system(size: 10 * scale)).foregroundStyle(look.inkColor.opacity(0.75))
                        .multilineTextAlignment(look.centred ? .center : .leading)
                }
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(.horizontal, look.style == .page || look.isSideBySide ? 24 : 32)
        .frame(width: look.wordsWidth)
    }

    /// Dark enough for white letters on every background.
    private var tint: Color {
        switch content.strength {
        case .weak: Color(red: 0.70, green: 0.33, blue: 0.0)
        case .fabricated: Color(red: 0.72, green: 0.11, blue: 0.11)
        case .hasan: Color(red: 0.514, green: 0.365, blue: 0.094)
        case .sahih: Color(red: 0.122, green: 0.45, blue: 0.24)
        case nil: Color(white: 0.35)
        }
    }

    @ViewBuilder private func words(_ part: ShareCardContent.Part) -> some View {
        if let heading = part.heading { label(heading, size: 12, weight: .medium).foregroundStyle(look.accent) }
        if !part.arabic.isEmpty {
            let size = 29 * scale * look.arabicSize
            Text(arabic(part, size: size))
                .lineSpacing(size * look.face.lineSpacing)
                .foregroundStyle(look.inkColor)
                .multilineTextAlignment(look.centred ? .center : .leading)
                .frame(maxWidth: .infinity, alignment: look.centred ? .center : .leading)
                .environment(\.layoutDirection, .rightToLeft)
        }
        if let pronunciation = part.pronunciation {
            Text(pronunciation).font(.system(size: 13 * scale * look.meaningSize).italic())
                .foregroundStyle(look.inkColor.opacity(0.85)).multilineTextAlignment(look.centred ? .center : .leading)
                .frame(maxWidth: .infinity, alignment: look.centred ? .center : .leading)
        }
        if let meaning = part.meaning {
            if !part.arabic.isEmpty { Capsule().fill(look.accent).frame(width: 40 * scale, height: 1.5) }
            Group {
                if content.code == "ur" {
                    UrduText(meaning, size: .fixed(18 * scale * look.meaningSize)).lineSpacing(7 * scale * look.meaningSize)
                } else {
                    let size = 15.5 * scale * look.meaningSize
                    Text(plain(meaning, size: size)).font(.system(size: size)).lineSpacing(3 * scale)
                        .typesettingLanguage(.init(identifier: content.code))
                }
            }
            .foregroundStyle(look.inkColor)
            .multilineTextAlignment(look.centred ? .center : .leading)
            .frame(maxWidth: .infinity, alignment: look.centred ? .center : .leading)
            .environment(\.layoutDirection, isRight ? .rightToLeft : .leftToRight)
        }
    }

    private func arabic(_ part: ShareCardContent.Part, size: CGFloat) -> AttributedString {
        var text = part.hafs.map { AttributedString($0) } ?? look.face.styled(part.arabic, size: size)
        if part.hafs != nil { text.font = look.face.font(size: size) }
        let letters = text.unicodeScalars
        if let marked, !marked.isEmpty, let start = letters.index(letters.startIndex, offsetBy: marked.lowerBound, limitedBy: letters.endIndex),
           let end = letters.index(start, offsetBy: marked.count, limitedBy: letters.endIndex) {
            text[start..<end].foregroundColor = look.markColor
        }
        return text
    }

    /// At full size the sign ﷺ reaches into the lines around it.
    private func plain(_ text: String, size: CGFloat) -> AttributedString {
        var result = AttributedString(text)
        for index in result.characters.indices where result.characters[index] == "ﷺ" {
            result[index..<result.characters.index(after: index)].font = .system(size: size * 0.7)
        }
        return result
    }

    @ViewBuilder private func label(_ text: String, size: CGFloat, weight: Font.Weight) -> some View {
        if content.isUrdu {
            UrduText(text, size: .fixed((size + 2) * scale)).multilineTextAlignment(.center).environment(\.layoutDirection, .rightToLeft)
        } else {
            Text(text).font(.system(size: size * scale, weight: weight)).multilineTextAlignment(look.centred ? .center : .leading)
        }
    }
}

// MARK: - The preview

extension View {
    /// Opens the preview for what is set here.
    func sharePreview(_ piece: Binding<SharePiece?>) -> some View {
        // On an iPad a page, large enough to see the card well.
        sheet(item: piece) { SharePreview(piece: $0).presentationSizing(.page) }
    }
}

struct SharePreview: View {
    let piece: SharePiece

    private enum Tab: String, CaseIterable { case background = "Background", translation = "Translation", text = "Text", layout = "Layout" }

    @State private var look: ShareLook
    @State private var tab = Tab.background
    // Of the ayah and those after it that a video can have, by their place in the Qur'an:
    /// the words for the fonts other than Indo-Pak,
    @State private var uthmani: [Int: SpelledAyah] = [:]
    /// for the Madinah font,
    @State private var hafs: [Int: SpelledAyah] = [:]
    /// and the translations, once they are here.
    @State private var translated: [Int: String] = [:]
    @State private var isFailed = false
    @State private var attempt = 0
    /// How large the words are on the card; nil where they do not fit.
    @State private var fitted: ShareFit? = ShareFit(scale: 1, height: 200)
    @State private var sharing: [Any] = []
    @State private var done: String?
    @State private var problem: Problem?
    @State private var film = ShareFilm()
    @State private var isChoosingReciter = false
    @State private var isChoosingTranslator = false
    @AppStorage("quran.translation") private var appTranslation = 20
    @AppStorage(SupportLanguage.key) private var support = SupportLanguage.english
    @Environment(\.dismiss) private var dismiss
    /// Which backgrounds are open to choose from.
    @State private var group: Group
    @State private var own = SharePhoto.own
    @State private var picked: PhotosPickerItem?
    @State private var isPicking = false
    /// There is room for the options beside the card.
    @State private var isWide = false

    private enum Group: String, CaseIterable { case all = "All", sky = "Sky", nature = "Nature", plain = "Plain" }

    init(piece: SharePiece) {
        self.piece = piece
        var look = ShareLook.saved
        look.open(hour: Calendar.current.component(.hour, from: .now))
        _look = State(initialValue: look)
        _group = State(initialValue: look.style == .plain ? .plain : .all)
    }

    private enum Problem: Identifiable {
        case picture, photos, save, own, video, saveVideo
        var id: Self { self }
    }

    // MARK: What is on the card

    private var translation: QuranTranslation? { look.translation(support, reader: appTranslation) }

    private var language: DuaMeaning {
        let wanted = look.language(support)
        return piece.languages.contains(wanted) ? wanted : piece.languages.first ?? .english
    }

    private var reciter: MushafReciter { .find(look.reciter ?? MushafAudio.shared.reciterID) }

    /// The ayat on the cards: one, or those of the video.
    private var verses: [Int] { piece.verse.map { first in (0..<(film.isOn ? film.count : 1)).map { first + $0 } } ?? [] }

    private func arabic(_ verse: Int) -> SpelledAyah? {
        guard look.face == .indopak, let text = MushafModel.shared.text else { return uthmani[verse] }
        // Without the ayah-end sign, which is the last word, and any other sign of the font's own.
        return SpelledAyah(text.verseWords(verse).dropLast().map { word in
            String(String.UnicodeScalarView(word.unicodeScalars.filter { !(0xE000...0xF8FF).contains($0.value) })).trimmingCharacters(in: .whitespaces)
        })
    }

    private var content: ShareCardContent { content(piece.verse) }

    /// What is drawn: a card for each ayah, or one for a dua, with the reciter's name on those of a video.
    private var cards: [ShareCardContent] {
        guard film.isOn else { return [content] }
        return (verses.isEmpty ? [piece.verse] : verses.map(Optional.some)).map { verse in
            var card = content(verse)
            card.credits.append(card.isUrdu ? "تلاوت: \(reciter.arabic)" : "Recited by \(reciter.name)")
            return card
        }
    }

    /// To share without a picture.
    private var plain: String { film.isOn && !verses.isEmpty ? verses.map { content($0).plain }.joined(separator: "\n\n") : content.plain }

    private func content(_ verse: Int?) -> ShareCardContent {
        let isAyah = verse != nil
        var source = piece.source
        if let verse, verse != piece.verse, let text = MushafModel.shared.text { source = SharePiece.ayah(verse, text: text).source }
        let words = verse.map { arabic($0)?.text ?? "" }
        let isUrdu = isAyah ? look.showsMeaning && translation?.code == "ur" : look.showsMeaning && language == .urdu
        let labels: DuaMeaning = isUrdu ? .urdu : language == .urdu ? .english : language
        var credits: [String] = []
        if let by = piece.gradeBy { credits.append(labels.of(by)) }
        let parts = piece.parts.map { part in
            var meaning: String?
            if look.showsMeaning {
                if let verse { meaning = translated[verse] } else { meaning = language.of(part.meaning) }
            }
            let heading = [part.who.map(labels.of), part.times].compactMap(\.self).joined(separator: " · ")
            return ShareCardContent.Part(heading: heading.isEmpty ? nil : heading, arabic: words ?? part.arabic, hafs: needsHafs ? verse.flatMap { hafs[$0]?.text } : nil,
                                         pronunciation: look.showsPronunciation ? part.pronunciation : nil,
                                         meaning: meaning?.isEmpty == false ? meaning : nil)
        }
        return ShareCardContent(title: piece.title.map(labels.of), parts: parts, source: labels.of(source),
                                grade: piece.grade.map(labels.of), strength: piece.strength, credits: credits,
                                code: isAyah ? translation?.code ?? "en" : language == .urdu ? "ur" : "en", isUrdu: isUrdu)
    }

    /// Nothing is sent before all that was asked for is on it.
    private var isReady: Bool {
        verses.allSatisfy { verse in
            arabic(verse)?.text.isEmpty == false && (!look.showsMeaning || translated[verse] != nil) && (!needsHafs || hafs[verse] != nil)
        }
    }

    private var needsHafs: Bool { piece.verse != nil && look.face == .madinah }

    // MARK: The screen

    var body: some View {
        NavigationStack {
            // The same views in both, so that nothing starts again when an iPad is turned.
            let layout = isWide ? AnyLayout(HStackLayout(spacing: 24)) : AnyLayout(VStackLayout(spacing: 12))
            layout {
                VStack(spacing: 12) {
                    card
                    if film.isOn { voice }
                    notice
                }
                VStack(spacing: 12) {
                    Picker("Options", selection: $tab) { ForEach(Tab.allCases, id: \.self) { Text($0.rawValue) } }
                        .pickerStyle(.segmented)
                    ScrollView { options.padding(.vertical, 4).frame(maxWidth: .infinity) }
                        .scrollBounceBehavior(.basedOnSize)
                        .scrollIndicatorsFlash(trigger: tab) // there may be more below
                        .frame(height: isWide ? nil : 218)
                    actions
                }
                .frame(width: isWide ? 380 : nil)
            }
            .padding(.horizontal, isWide ? 24 : 16)
            .padding(.bottom, isWide ? 20 : 8)
            .frame(maxWidth: isWide ? .infinity : 620)
            .frame(maxWidth: .infinity)
            .onGeometryChange(for: Bool.self) { $0.size.width >= 700 && $0.size.width > $0.size.height } action: { isWide = $0 }
            .background(Palette.canvas.ignoresSafeArea())
            .navigationTitle("Preview")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                if piece.isRecited {
                    ToolbarItem(placement: .principal) {
                        Picker("Make a", selection: $film.isOn) { Text("Picture").tag(false); Text("Video").tag(true) }
                            .pickerStyle(.segmented).frame(width: 170)
                    }
                }
            }
        }
        .tint(Palette.green)
        .presentationDragIndicator(.hidden)
        .task(id: "\(translation?.id ?? 0)-\(look.showsMeaning)-\(needsHafs)-\(attempt)") { await load() }
        .onAppear { look.save(); fit() }
        .onDisappear { film.close() }
        .onChange(of: look) { film.stop(); look.save(); fit() }
        .onChange(of: film.isOn ? film.count : 0) { fit() }
        .photosPicker(isPresented: $isPicking, selection: $picked, matching: .images)
        .onChange(of: picked) { if let picked { Task { await keep(picked) } } }
        .onChange(of: content.plain) { fit() }
        .onChange(of: isReady) { fit() }
        .sheet(isPresented: Binding(get: { !sharing.isEmpty }, set: { if !$0 { sharing = [] } })) { ShareSheet(items: sharing).ignoresSafeArea() }
        .alert(item: $problem) { problem in
            switch problem {
            case .photos:
                Alert(title: Text("Daura may not add to Photos"), message: Text("Allow it in Settings, or use Share and Copy."),
                      primaryButton: .default(Text("Open Settings")) { if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) } },
                      secondaryButton: .cancel())
            case .picture: Alert(title: Text("Could not make the picture"), message: Text("Please try again."))
            case .own: Alert(title: Text("Could not open that photo"), message: Text("Please try another one."))
            case .save: Alert(title: Text("Could not save the picture"), message: Text("Please try again."))
            case .video: Alert(title: Text("Could not make the video"), message: Text("Check your connection, or choose another reciter, then try again."))
            case .saveVideo: Alert(title: Text("Could not save the video"), message: Text("Check that there is room on this \(Device.name), then try again."))
            }
        }
        .sensoryFeedback(.success, trigger: done) { _, new in new != nil }
    }

    private var canSend: Bool { isReady && fitted != nil && (!film.isOn || film.recitation != nil) }
    private var isWaiting: Bool { !isReady && !isFailed || film.isOn && film.recitation == nil && !film.isFailed }

    private var card: some View {
        GeometryReader { room in
            let size = look.shape.size, fit = min(room.size.width / size.width, room.size.height / size.height)
            ShareCard(content: cards.first ?? content, look: look, fit: fitted ?? ShareFit(scale: look.shape.smallest, height: size.height))
                .scaleEffect(fit)
                .frame(width: size.width * fit, height: size.height * fit)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                .shadow(color: .black.opacity(0.18), radius: 10, y: 4)
                .overlay { if isWaiting { ProgressView().controlSize(.large).tint(look.inkColor) } }
                .opacity(fitted == nil ? 0.35 : 1)
                .allowsHitTesting(false)
                .accessibilityHidden(true)
                // Its own element, as a photo is larger than the card it is cut to.
                .overlay { Color.clear.accessibilityElement().accessibilityLabel("\(film.isOn ? "Video" : "Picture") card: \(plain)").accessibilityAddTraits(.isImage) }
                .overlay {
                    if let player = film.player {
                        ShareFilmView(player: player)
                            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                            .contentShape(Rectangle())
                            .onTapGesture { film.toggle() }
                            .accessibilityElement().accessibilityLabel("Video").accessibilityHint("Pauses, and goes on").accessibilityAddTraits(.isButton)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .padding(.top, 8)
    }

    /// Under the card of a video: play it, whose voice it has, and how many ayat.
    @ViewBuilder private var voice: some View {
        HStack(spacing: 8) {
            if let progress = film.progress {
                Button { film.stop() } label: {
                    Image(systemName: "xmark").font(.footnote.weight(.bold)).frame(width: 44, height: 44)
                        .background { Circle().stroke(Palette.line, lineWidth: 4).padding(2) }
                        .overlay { Circle().trim(from: 0, to: progress).stroke(Palette.green, style: StrokeStyle(lineWidth: 4, lineCap: .round)).rotationEffect(.degrees(-90)).padding(2) }
                        .contentShape(Circle())
                }
                .buttonStyle(.plain).foregroundStyle(Palette.green)
                .accessibilityLabel("Stop Making the Video")
                Text("Making the video… \(progress.formatted(.percent.precision(.fractionLength(0))))").font(.subheadline.monospacedDigit()).foregroundStyle(Palette.muted)
                Spacer(minLength: 0)
            } else {
                let isPlaying = film.player != nil
                Button { if isPlaying { film.stop() } else { make { film.play($0) } } } label: {
                    Image(systemName: isPlaying ? "stop.fill" : "play.fill").foregroundStyle(.white).frame(width: 44, height: 44)
                        .background(Palette.green, in: Circle()).contentShape(Circle())
                }
                .buttonStyle(.plain)
                .disabled(!isPlaying && !canSend).opacity(isPlaying || canSend ? 1 : 0.4)
                .accessibilityLabel(isPlaying ? "Stop" : "Play the Video")
                Button { isChoosingReciter = true } label: {
                    person(reciter.name) { ReciterAvatar(reciter: reciter, size: 38) } detail: {
                        // Beside the number of ayat there is only room for one of the names.
                        if film.most == 1 { Text(reciter.arabic).arabicFont(size: 14, relativeTo: .caption) }
                        if reciter.style != "Murattal" { Text(reciter.style).font(.caption2.weight(.semibold)).foregroundStyle(Palette.goldDeep).fixedSize() }
                    }
                }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Reciter: \(reciter.name), \(reciter.style)")
                if film.most > 1 {
                    Menu {
                        Picker("Ayat", selection: Binding(get: { film.count }, set: { film.wanted = $0 })) { ForEach(1...film.most, id: \.self) { Text(ayat($0)).tag($0) } }
                    } label: { choice(ayat(film.count)).frame(width: 104) }
                }
            }
        }
        .task(id: "\(reciter.id)-\(attempt)") {
            await MushafModel.shared.loadText() // a dua is also opened where no mushaf was
            if let text = MushafModel.shared.text { await film.listen(piece, reciter: reciter.id, text: text) }
        }
        .sheet(isPresented: $isChoosingReciter) { ReciterPickerSheet(selection: Binding(get: { reciter.id }, set: { look.reciter = $0 })) }
    }

    private func ayat(_ count: Int) -> String { count == 1 ? "1 ayah" : "\(count) ayat" }

    /// Whose voice or words they are, as in the bar under the mushaf. Opens the same list as there.
    private func person(_ name: String, @ViewBuilder avatar: () -> some View, @ViewBuilder detail: () -> some View) -> some View {
        HStack(spacing: 10) {
            avatar()
            VStack(alignment: .leading, spacing: 0) {
                Text(name).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.ink).lineLimit(2).minimumScaleFactor(0.75).multilineTextAlignment(.leading)
                HStack(spacing: 6) { detail() }.foregroundStyle(Palette.muted).lineLimit(1)
            }
            Spacer(minLength: 0)
            Image(systemName: "chevron.up.chevron.down").font(.caption2).foregroundStyle(Palette.muted)
        }
        .padding(.leading, 8).padding(.trailing, 12).padding(.vertical, 5).frame(minHeight: 50)
        .background(Palette.card, in: RoundedRectangle(cornerRadius: 12))
        .contentShape(Rectangle())
    }

    private func choice(_ title: String) -> some View {
        HStack(spacing: 6) {
            Text(title).lineLimit(1).minimumScaleFactor(0.75)
            Spacer(minLength: 0)
            Image(systemName: "chevron.up.chevron.down").font(.caption2).foregroundStyle(Palette.muted)
        }
        .font(.subheadline).foregroundStyle(Palette.green)
        .padding(.horizontal, 12).frame(minHeight: 44)
        .background(Palette.card, in: RoundedRectangle(cornerRadius: 12))
        .contentShape(Rectangle())
    }

    @ViewBuilder private var notice: some View {
        if film.isOn, film.isFailed {
            HStack {
                Text(film.isMissing ? "This reciter’s recording cannot be cut to these words. Choose another reciter." : "This recitation needs the internet. Try again, or choose another reciter.")
                Spacer()
                if !film.isMissing { Button("Try Again") { attempt += 1 }.fontWeight(.semibold) }
            }
            .font(.footnote).foregroundStyle(Palette.muted)
        } else if isFailed, !isReady {
            HStack {
                Text(needsHafs && !verses.allSatisfy { hafs[$0] != nil } ? "The Madinah font needs the internet the first time." : "This translation needs the internet the first time.")
                Spacer()
                Button("Try Again") { attempt += 1 }.fontWeight(.semibold)
            }
            .font(.footnote).foregroundStyle(Palette.muted)
        } else if fitted == nil {
            Text("Too long for this \(film.isOn ? "video" : "picture"). \(ways), or use Share Text.")
                .font(.footnote).foregroundStyle(Palette.muted).multilineTextAlignment(.center)
        }
    }

    /// What would still make room.
    private var ways: String {
        var ways: [String] = []
        if film.isOn, film.count > 1 { ways.append("fewer ayat") }
        if look.shape != .vertical { ways.append("Vertical") }
        if look.style != .plain { ways.append("the Plain style") }
        ways.append("smaller Arabic")
        if look.showsMeaning { ways.append("no translation") }
        return "Try " + ways.formatted(.list(type: .or).locale(Locale(identifier: "en_GB")))
    }

    // MARK: Options

    @ViewBuilder private var options: some View {
        switch tab {
        case .background: background
        case .translation: meaning
        case .text: text
        case .layout: layout
        }
    }

    private var layout: some View {
        VStack(spacing: 14) {
            HStack(alignment: .bottom, spacing: 10) {
                ForEach(ShareShape.allCases) { shape in
                    let isOn = look.shape == shape
                    Button { look.shape = shape } label: {
                        VStack(spacing: 6) {
                            RoundedRectangle(cornerRadius: 5).strokeBorder(isOn ? Palette.green : Palette.muted, lineWidth: isOn ? 2.5 : 1.5)
                                .frame(width: shape.size.width * 0.085, height: shape.size.height * 0.085).frame(height: 56)
                            Text(shape.name).font(.footnote.weight(isOn ? .semibold : .regular)).lineLimit(1).minimumScaleFactor(0.7)
                            Text(shape.ratio).font(.caption2).foregroundStyle(Palette.muted)
                        }
                        .foregroundStyle(Palette.ink)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 10)
                        .background(Palette.card, in: RoundedRectangle(cornerRadius: 14))
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(isOn ? .isSelected : [])
                }
            }
            row("Style") {
                Picker("Style", selection: Binding(get: { look.style }, set: { use($0) })) { ForEach(ShareStyle.allCases) { Text($0.name).tag($0) } }
            }
        }
    }

    private var background: some View {
        VStack(spacing: 10) {
            HStack(spacing: 8) {
                ForEach(Group.allCases, id: \.self) { one in
                    Button(one.rawValue) { group = one }
                        .font(.footnote.weight(group == one ? .semibold : .regular))
                        .foregroundStyle(group == one ? Color.white : Palette.ink)
                        .frame(maxWidth: .infinity, minHeight: 34)
                        .background(group == one ? Palette.greenDeep : Palette.card, in: Capsule())
                        .contentShape(Capsule())
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(group == one ? .isSelected : [])
                }
            }
            if group == .plain {
                HStack(spacing: 10) {
                    ForEach(ShareBackground.allCases) { background in
                        tile(background.name, isOn: look.style == .plain && look.background == background) {
                            look.background = background
                            look.style = .plain
                        } picture: { background.color }
                    }
                }
                if look.style == .plain { Toggle("Pattern", isOn: $look.pattern).optionRow() }
            } else {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        yours.frame(width: 76)
                        ForEach(photos) { photo in
                            tile(photo.name, isOn: look.style != .plain && look.photo == photo) { use(photo) } picture: { thumbnail(photo) }.frame(width: 76)
                        }
                    }
                }
                if look.style == .photo { slider("Shade", $look.shade, in: 0...1, step: 0.1) }
                if look.style == .photo || look.style == .page { slider("Blur", $look.blur, in: 0...12, step: 1) }
            }
        }
    }

    private var photos: [SharePhoto] { SharePhoto.library.filter { group == .all || $0.group?.rawValue == group.rawValue.lowercased() } }

    /// The user's own photo. Tapping it again picks another.
    private var yours: some View {
        let isOn = look.style != .plain && own != nil && look.photo == own
        return tile("Your Photo", isOn: isOn) {
            if let own, !isOn { use(own) } else { isPicking = true }
        } picture: {
            if let own { thumbnail(own) } else {
                Palette.card.overlay { Image(systemName: "photo.badge.plus").font(.title3).foregroundStyle(Palette.green) }
            }
        }
        .contextMenu {
            if own != nil {
                Button("Choose Another", systemImage: "photo.on.rectangle") { isPicking = true }
                Button("Remove", systemImage: "trash", role: .destructive) {
                    SharePhoto.removeOwn()
                    if look.photoID == own?.id { look.photoID = SharePhoto.library.first?.id ?? "" }
                    own = nil
                }
            }
        }
    }

    private func thumbnail(_ photo: SharePhoto) -> some View {
        Color.clear.overlay { if let picture = photo.thumbnail { Image(uiImage: picture).resizable().scaledToFill() } }
    }

    private func tile(_ name: String, isOn: Bool, choose: @escaping () -> Void, @ViewBuilder picture: () -> some View) -> some View {
        Button(action: choose) {
            VStack(spacing: 5) {
                picture()
                    .frame(maxWidth: .infinity).frame(height: 72)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    .overlay { RoundedRectangle(cornerRadius: 12).strokeBorder(isOn ? Palette.green : Palette.line, lineWidth: isOn ? 3 : 1) }
                    .overlay(alignment: .topTrailing) {
                        if isOn { Image(systemName: "checkmark.circle.fill").symbolRenderingMode(.palette).foregroundStyle(.white, Palette.green).padding(6) }
                    }
                Text(name).font(.caption.weight(isOn ? .semibold : .regular)).foregroundStyle(Palette.ink).lineLimit(1).minimumScaleFactor(0.8)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(name)
        .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
    }

    private var text: some View {
        VStack(spacing: 8) {
            size("Arabic", $look.arabicSize)
            size("Translation", $look.meaningSize)
            faces
            row("Colour") {
                Picker("Colour", selection: Binding(get: { min(look.ink, look.inks.count - 1) }, set: { look.ink = $0 })) {
                    ForEach(look.inks.indices, id: \.self) { Text(look.inks[$0].name).tag($0) }
                }
            }
            Toggle("Centred", isOn: $look.centred).optionRow()
            if film.isOn { Toggle("Mark Each Word", isOn: $look.marksWords).optionRow() }
        }
    }

    /// The Arabic fonts, each with its name under a word in it.
    private var faces: some View {
        ScrollViewReader { row in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 10) {
                    ForEach(ArabicFont.available) { face in
                        tile(face.title, isOn: look.face == face) { look.arabicFont = face.rawValue } picture: {
                            Palette.card.overlay {
                                Text(face.bismillah.split(separator: " ").prefix(2).joined(separator: " ")).font(face.font(size: 24)).foregroundStyle(Palette.ink)
                                    .lineLimit(1).minimumScaleFactor(0.6).padding(.horizontal, 8)
                                    .environment(\.layoutDirection, .rightToLeft)
                            }
                        }
                        .frame(width: 112)
                        .id(face)
                    }
                }
            }
            .onAppear { row.scrollTo(look.face, anchor: .center) }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Arabic font")
    }

    private var meaning: some View {
        VStack(spacing: 8) {
            Toggle("Translation", isOn: $look.showsMeaning).optionRow()
            if look.showsMeaning {
                if piece.verse != nil {
                    if let translation {
                        Button { isChoosingTranslator = true } label: {
                            person(translation.translator) { TranslatorAvatar(translation: translation, size: 38) } detail: {
                                Text(translation.language).font(.caption).fixedSize()
                                if let native = translation.nativeTranslator { Text(native).font(.caption).typesettingLanguage(.init(identifier: translation.code)) }
                            }
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Translator: \(translation.translator), \(translation.language)")
                        .sheet(isPresented: $isChoosingTranslator) {
                            TranslationPickerSheet(selection: translation.id) { look.choose(translation: $0, support) }
                        }
                    }
                } else if piece.languages.count > 1 {
                    row("Language") {
                        Picker("Language", selection: Binding(get: { language }, set: { look.choose(language: $0, support) })) {
                            ForEach(piece.languages, id: \.self) { Text($0.name).tag($0) }
                        }
                    }
                }
            }
            if piece.hasPronunciation { Toggle("Pronunciation", isOn: $look.showsPronunciation).optionRow() }
        }
    }

    private func size(_ title: String, _ value: Binding<Double>) -> some View {
        HStack(spacing: 12) {
            Text(title).frame(width: 92, alignment: .leading)
            Slider(value: value, in: 0.6...1.6, step: 0.1) { Text("\(title) size") }
        }
        .optionRow()
    }

    private func slider(_ title: String, _ value: Binding<Double>, in range: ClosedRange<Double>, step: Double) -> some View {
        HStack(spacing: 12) {
            Text(title).frame(width: 60, alignment: .leading)
            Slider(value: value, in: range, step: step) { Text(title) }
        }
        .optionRow()
    }

    private func row(_ title: String, @ViewBuilder _ picker: () -> some View) -> some View {
        HStack { Text(title); Spacer(); picker().labelsHidden().fixedSize() }.optionRow()
    }

    private var actions: some View {
        HStack(spacing: 8) {
            action("Share", "square.and.arrow.up", perform: share).buttonStyle(.borderedProminent).disabled(!canSend)
            action(done == "save" ? "Saved" : "Save to Photos", done == "save" ? "checkmark" : "square.and.arrow.down") { if film.isOn { make(save) } else { Task { await savePicture() } } }.disabled(!canSend)
            action("Share Text", "text.alignleft") { film.stop(); sharing = [plain] }.disabled(!isReady)
        }
        .buttonStyle(.bordered)
        .buttonBorderShape(.roundedRectangle(radius: 14))
    }

    private func action(_ title: String, _ symbol: String, perform: @escaping () -> Void) -> some View {
        Button(action: perform) {
            VStack(spacing: 4) {
                Image(systemName: symbol).font(.body.weight(.medium)).frame(height: 20)
                Text(title).font(.footnote).lineLimit(1).minimumScaleFactor(0.7)
            }
            .frame(maxWidth: .infinity, minHeight: 50)
        }
    }

    // MARK: Backgrounds

    private func use(_ style: ShareStyle) {
        look.style = style
        group = style == .plain ? .plain : group == .plain ? .all : group
    }

    private func use(_ photo: SharePhoto) {
        look.photoID = photo.id
        if look.style == .plain { look.style = .photo }
    }

    private func keep(_ item: PhotosPickerItem) async {
        picked = nil // so that the same one can be picked again
        guard let data = try? await item.loadTransferable(type: Data.self),
              let photo = await Task.detached(operation: { SharePhoto.keep(data) }).value else { problem = .own; return }
        own = photo
        use(photo)
    }

    // MARK: Doing it

    private func fit() {
        done = nil
        guard isReady else { return }
        let fits = cards.map { ShareCard.fit($0, look) }
        // Those that follow must have room too.
        fitted = fits.contains(nil) ? nil : fits.first ?? nil
    }

    private func load() async {
        guard let verse = piece.verse else { return }
        guard let text = MushafModel.shared.text else { return }
        // The ayah, and as many after it in the surah as a video may have.
        let surah = text.verseSurah[verse], ayah = text.verseAyah[verse], last = ayah + ShareVideoPlan.mostAyat - 1
        func place(_ one: FlowingVerse) -> Int? { (ayah...last).contains(one.ayah) ? verse + one.ayah - ayah : nil }
        if uthmani.isEmpty {
            for one in await FlowingStore.builtIn(surah) { if let place = place(one) { uthmani[place] = SpelledAyah(one.words) } }
        }
        isFailed = false
        if look.showsMeaning { translated = [:] }
        guard look.showsMeaning || (needsHafs && hafs[verse] == nil) else { return }
        // Without the translation any will do, for the words that come with it.
        let id = look.showsMeaning ? translation?.id ?? appTranslation : appTranslation
        var all = await FlowingStore.kept(surah, translation: id)
        if all == nil { all = try? await FlowingStore.fetch(surah, translation: id) }
        guard !Task.isCancelled else { return }
        for one in all ?? [] {
            guard let place = place(one) else { continue }
            // The last one is the ayah's number. Without it they are not in this spelling. The star of a new quarter is the page's, not the ayah's.
            if one.hafs.count == one.words.count + 1 {
                hafs[place] = SpelledAyah(one.hafs.dropLast().map { $0.replacingOccurrences(of: "\u{06DE}", with: "").trimmingCharacters(in: .whitespacesAndNewlines.union(.init(charactersIn: "\u{A0}"))) })
            }
            if look.showsMeaning, !one.translation.isEmpty { translated[place] = one.translation }
        }
        isFailed = !isReady
    }

    private func picture() -> UIImage? {
        guard let fitted, let picture = ShareCard.picture(content, look, fit: fitted) else {
            problem = .picture
            return nil
        }
        return picture
    }

    /// Makes the video of exactly what is chosen now, unless it is there already.
    private func make(_ then: @escaping @MainActor (URL) async -> Void) {
        guard let text = MushafModel.shared.text else { return }
        let cards = cards
        let letters = piece.quran != nil ? cards.map { content in
            // Written as in the Indo-Pak mushaf, whichever font it has.
            let words = SpelledAyah((content.parts.first?.arabic ?? "").components(separatedBy: " ")).words
            return ShareVideoMaker.Card(content: content) { words.indices.contains($0 - 1) ? words[$0 - 1] : nil }
        } : zip(verses, cards).map { verse, content in
            let words = needsHafs ? hafs[verse] : arabic(verse)
            let spelling: SpelledAyah.Spelling = needsHafs ? .madinah : look.face == .indopak ? .indopak : .uthmani
            return ShareVideoMaker.Card(content: content) { words?.letters($0, spelling, surah: text.verseSurah[verse], ayah: text.verseAyah[verse]) }
        }
        film.make(.init(cards: cards, look: look, reciter: reciter.id), of: piece, text: text, cards: letters, then: then) { problem = .video }
    }

    private func share() {
        if film.isOn { return make { film.sent(); sharing = [$0] } }
        guard let data = picture()?.pngData() else { return }
        // A file, so that it has a name and its full size wherever it goes.
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("Daura.png")
        do {
            try data.write(to: url, options: .atomic)
            sharing = [url]
        } catch { problem = .picture }
    }

    private func savePicture() async {
        let status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        guard status == .authorized || status == .limited else { problem = .photos; return }
        guard let data = picture()?.pngData() else { return }
        do {
            try await Self.add(data)
            done = "save"
        } catch { problem = .save }
    }

    private func save(_ video: URL) async {
        let status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        guard status == .authorized || status == .limited else { problem = .photos; return }
        do {
            try await Self.add(video)
            done = "save"
        } catch { problem = .saveVideo }
    }

    /// Photos does its work away from the main thread.
    private nonisolated static func add(_ data: Data) async throws {
        try await PHPhotoLibrary.shared().performChanges {
            PHAssetCreationRequest.forAsset().addResource(with: .photo, data: data, options: nil)
        }
    }

    private nonisolated static func add(_ video: URL) async throws {
        try await PHPhotoLibrary.shared().performChanges {
            PHAssetCreationRequest.forAsset().addResource(with: .video, fileURL: video, options: nil)
        }
    }
}

private extension DuaMeaning {
    var name: String {
        switch self {
        case .english: "English"
        case .roman: "Roman Urdu"
        case .urdu: "Urdu (اردو)"
        }
    }
}

private extension View {
    func optionRow() -> some View {
        font(.subheadline).foregroundStyle(Palette.ink)
            .padding(.horizontal, 14).frame(minHeight: 46)
            .background(Palette.card, in: RoundedRectangle(cornerRadius: 12))
    }
}
