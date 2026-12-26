import Photos
import SwiftUI

// Share for an ayah, a hadith or a dua: a preview of the picture card it is sent as, with its choices (docs/share-preview.md).
// For now the cards are plain ones. The photos, and the styles made for them, come later.

// MARK: - What is shared

/// An ayah, a hadith or a dua, as the card and the text show it.
struct SharePiece: Identifiable {
    enum Kind: String { case ayah, hadith, dua }

    /// A part said by itself; most have one.
    struct Part {
        var who: DuaText?
        var times: String?
        var arabic: String
        var pronunciation: String?
        var meaning = DuaText(en: "", ro: "", ur: "")
    }

    let id = UUID()
    let kind: Kind
    var title: DuaText?
    var parts: [Part]
    var source: DuaText
    /// "Sahih", and who said so.
    var grade: DuaText?
    var gradeBy: DuaText?
    var strength: FullHadith.Strength?
    /// Its place in the Qur'an, for a whole ayah: its translations are the reader's.
    var verse: Int?
    /// The meaning it is read with in the app.
    var language: DuaMeaning = .standard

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
        return SharePiece(kind: .ayah, parts: [Part(arabic: "")],
                          source: DuaText(en: name, ro: name, ur: "\(chapter?.urdu ?? "سورۃ") \u{2068}\(place)\u{2069}"), verse: verse)
    }

    /// The verse of the day, often a part of its ayah, with the translations it comes with.
    static func daily(_ verse: Verse) -> SharePiece {
        SharePiece(kind: .ayah, parts: [Part(arabic: verse.arabic, meaning: DuaText(en: verse.english, ro: "", ur: verse.urdu))],
                   source: DuaText(en: verse.reference, ro: verse.reference, ur: verse.urduReference))
    }

    static func hadith(_ entry: HadithEntry, meaning: DuaMeaning) -> SharePiece {
        let hadith = entry.hadith, first = hadith.g?.first { $0.count > 1 }
        // The grade the app shows beside the hadith, or else the first scholar's own words.
        let grade = hadith.k?.name ?? first?[1]
        return SharePiece(kind: .hadith, parts: [Part(arabic: hadith.ar, meaning: DuaText(en: hadith.en, ro: "", ur: hadith.ur ?? ""))],
                          source: DuaText(en: entry.name, ro: entry.name, ur: "\(entry.book.ur) \u{2068}\(hadith.n)\u{2069}"),
                          grade: grade.map { DuaText(en: $0, ro: $0, ur: $0) },
                          gradeBy: first.map { DuaText(en: "\($0[1]), by \($0[0])", ro: "\($0[1]), by \($0[0])", ur: "\($0[1]), by \($0[0])") },
                          strength: hadith.k, language: meaning)
    }

    /// From Learn Duas, or the hadith of Learn.
    static func learn(_ dua: LearnDua, book: LearnBook, meaning: DuaMeaning) -> SharePiece {
        func by(_ grades: [[String]]) -> String { grades.map { "\($0[0]): \($0[1])" }.joined(separator: " · ") }
        return SharePiece(kind: book == .duas ? .dua : .hadith, title: dua.title,
                          parts: dua.lines.map { Part(who: $0.who, times: $0.times.map { "\($0) times" }, arabic: $0.ar, pronunciation: $0.tr, meaning: $0.meaning) },
                          source: DuaText(en: dua.source.joined(separator: ", "), ro: dua.source.joined(separator: ", "), ur: dua.sourceUr.joined(separator: "، ")),
                          gradeBy: dua.grades.isEmpty ? nil : DuaText(en: by(dua.grades), ro: by(dua.gradesRo), ur: by(dua.gradesUr)),
                          language: meaning)
    }

    static func dua(_ dua: Dua) -> SharePiece {
        func same(_ text: String) -> DuaText { DuaText(en: text, ro: "", ur: "") }
        return SharePiece(kind: .dua, title: same(dua.title),
                          parts: [Part(times: dua.times, arabic: dua.arabic, pronunciation: dua.translit, meaning: same(dua.meaning))],
                          source: same(dua.source), language: .english)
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
    var accent: Color { isLight ? Color(red: 0.514, green: 0.365, blue: 0.094) : Palette.goldOnGreen }
    /// The text colours that can be read on it.
    var inks: [(name: String, color: Color)] {
        isLight ? [("Dark", Color(red: 0.137, green: 0.161, blue: 0.188)), ("Green", Color(red: 0.122, green: 0.392, blue: 0.220)), ("Brown", accent)]
            : [("White", .white), ("Cream", Color(red: 0.965, green: 0.941, blue: 0.878)), ("Gold", accent)]
    }
}

enum ShareLettering: String, CaseIterable, Identifiable, Codable {
    case standard, serif, rounded
    var id: String { rawValue }
    var name: String { rawValue.capitalized }
    var design: Font.Design {
        switch self {
        case .standard: .default
        case .serif: .serif
        case .rounded: .rounded
        }
    }
}

/// The choices of the preview, kept for the next share.
struct ShareLook: Codable, Equatable {
    var shape = ShareShape.vertical
    var background = ShareBackground.green
    var pattern = false
    /// Its place among the background's inks.
    var ink = 0
    var centred = true
    var arabicSize = 1.0
    var meaningSize = 1.0
    /// nil for the app's own Arabic font.
    var arabicFont: String?
    var lettering = ShareLettering.standard
    var showsMeaning = true
    var showsPronunciation = false
    var showsMark = true
    /// nil until one is chosen here: the translation or the language the app is read with.
    var translation: Int?
    var language: String?

    private static let key = "share.look"

    static var saved: ShareLook {
        UserDefaults.standard.data(forKey: key).flatMap { try? JSONDecoder().decode(ShareLook.self, from: $0) } ?? ShareLook()
    }

    func save() {
        if let data = try? JSONEncoder().encode(self) { UserDefaults.standard.set(data, forKey: Self.key) }
    }

    var face: ArabicFont { .resolve(arabicFont ?? UserDefaults.standard.string(forKey: ArabicFont.storageKey) ?? "") }
    var inkColor: Color { background.inks[min(max(ink, 0), background.inks.count - 1)].color }
}

// MARK: - The card

/// Everything on the card, ready to be drawn.
struct ShareCardContent {
    struct Part {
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
    /// The scholar who graded it, and the translator.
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

struct ShareCard: View {
    let content: ShareCardContent
    let look: ShareLook
    let scale: Double

    var body: some View {
        // In overlays, so that nothing on the card can make it larger.
        look.background.color
            .frame(width: look.shape.size.width, height: look.shape.size.height)
            .overlay {
                if look.pattern {
                    GeometricPattern().stroke(look.background.accent.opacity(0.13), lineWidth: 1)
                        .frame(width: look.shape.size.width * 1.35, height: look.shape.size.width * 1.35)
                }
            }
            .overlay { RoundedRectangle(cornerRadius: 10, style: .continuous).strokeBorder(look.background.accent.opacity(0.65), lineWidth: 1).padding(12) }
            .overlay {
                ShareCardWords(content: content, look: look, scale: scale)
                    .padding(.bottom, look.showsMark ? Self.markRoom - Self.margin : 0)
            }
            .overlay(alignment: .bottom) {
                if look.showsMark {
                    HStack(spacing: 6) {
                        Image("Logo").resizable().frame(width: 20, height: 20).clipShape(RoundedRectangle(cornerRadius: 5))
                        Text(verbatim: "Daura").font(.system(size: 12, weight: .semibold))
                    }
                    .foregroundStyle(look.inkColor.opacity(0.9))
                    .padding(.bottom, 24)
                }
            }
        .clipped()
        // A picture is the same whatever the device is set to.
        .environment(\.colorScheme, .light)
        .environment(\.dynamicTypeSize, .large)
        .environment(\.layoutDirection, .leftToRight)
    }

    /// Between the text and the edge.
    private static let margin: CGFloat = 30
    /// At the foot, with Daura's mark.
    private static let markRoom: CGFloat = 62

    /// The largest scale at which all the words are on the card; nil where they would be too small to read.
    @MainActor static func scale(_ content: ShareCardContent, _ look: ShareLook) -> Double? {
        let room = look.shape.size.height - margin - (look.showsMark ? markRoom : margin)
        func fits(_ scale: Double) -> Bool {
            var height = CGFloat.infinity
            ImageRenderer(content: ShareCardWords(content: content, look: look, scale: scale).environment(\.dynamicTypeSize, .large)).render { size, _ in height = size.height }
            return height <= room
        }
        var low = look.shape.smallest, high = 1.5
        guard fits(low) else { return nil }
        if fits(high) { return high }
        for _ in 0..<5 {
            let middle = (low + high) / 2
            if fits(middle) { low = middle } else { high = middle }
        }
        return low
    }

    @MainActor static func picture(_ content: ShareCardContent, _ look: ShareLook, scale: Double) -> UIImage? {
        let renderer = ImageRenderer(content: ShareCard(content: content, look: look, scale: scale))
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

    private var isRight: Bool { ["ur", "fa", "ps", "sd"].contains(content.code) }

    var body: some View {
        VStack(alignment: look.centred ? .center : content.isUrdu ? .trailing : .leading, spacing: 12 * scale) {
            if let title = content.title { label(title, size: 14, weight: .semibold).foregroundStyle(look.background.accent) }
            ForEach(Array(content.parts.enumerated()), id: \.offset) { _, part in words(part) }
            VStack(alignment: look.centred ? .center : content.isUrdu ? .trailing : .leading, spacing: 4 * scale) {
                HStack(spacing: 8 * scale) {
                    label(content.source, size: 13, weight: .semibold).foregroundStyle(look.background.accent)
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
        .padding(.horizontal, 32)
        .frame(width: look.shape.size.width)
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
        if let heading = part.heading { label(heading, size: 12, weight: .medium).foregroundStyle(look.background.accent) }
        if !part.arabic.isEmpty {
            let size = 29 * scale * look.arabicSize
            Group {
                if let hafs = part.hafs { Text(hafs).font(look.face.font(size: size)) } else { Text(look.face.styled(part.arabic, size: size)) }
            }
                .lineSpacing(size * look.face.lineSpacing)
                .foregroundStyle(look.inkColor)
                .multilineTextAlignment(look.centred ? .center : .leading)
                .frame(maxWidth: .infinity, alignment: look.centred ? .center : .leading)
                .environment(\.layoutDirection, .rightToLeft)
        }
        if let pronunciation = part.pronunciation {
            Text(pronunciation).font(.system(size: 13 * scale * look.meaningSize, design: look.lettering.design).italic())
                .foregroundStyle(look.inkColor.opacity(0.85)).multilineTextAlignment(look.centred ? .center : .leading)
                .frame(maxWidth: .infinity, alignment: look.centred ? .center : .leading)
        }
        if let meaning = part.meaning {
            if !part.arabic.isEmpty { Capsule().fill(look.background.accent).frame(width: 40 * scale, height: 1.5) }
            Group {
                if content.code == "ur" {
                    UrduText(meaning, size: .fixed(18 * scale * look.meaningSize)).lineSpacing(7 * scale * look.meaningSize)
                } else {
                    let size = 15.5 * scale * look.meaningSize
                    Text(plain(meaning, size: size)).font(.system(size: size, design: look.lettering.design)).lineSpacing(3 * scale)
                        .typesettingLanguage(.init(identifier: content.code))
                }
            }
            .foregroundStyle(look.inkColor)
            .multilineTextAlignment(look.centred ? .center : .leading)
            .frame(maxWidth: .infinity, alignment: look.centred ? .center : .leading)
            .environment(\.layoutDirection, isRight ? .rightToLeft : .leftToRight)
        }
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
        sheet(item: piece) { SharePreview(piece: $0) }
    }
}

struct SharePreview: View {
    let piece: SharePiece

    private enum Tab: String, CaseIterable { case layout = "Layout", background = "Background", text = "Text", translation = "Translation" }

    @State private var look = ShareLook.saved
    @State private var tab = Tab.layout
    /// The ayah's words for the fonts other than Indo-Pak.
    @State private var uthmani: String?
    /// And for the Madinah font.
    @State private var hafs: String?
    /// The ayah's translation, once it is here.
    @State private var translated: String?
    @State private var isFailed = false
    @State private var attempt = 0
    /// How large the words are on the card; nil where they do not fit.
    @State private var scale: Double? = 1
    @State private var sharing: [Any] = []
    @State private var done: String?
    @State private var problem: Problem?
    @AppStorage("quran.translation") private var appTranslation = 20
    @Environment(\.dismiss) private var dismiss

    private enum Problem: Identifiable {
        case picture, photos, save
        var id: Self { self }
    }

    // MARK: What is on the card

    private var translation: QuranTranslation? { .find(look.translation ?? appTranslation) }

    private var language: DuaMeaning {
        let wanted = look.language.flatMap(DuaMeaning.init) ?? piece.language
        return piece.languages.contains(wanted) ? wanted : piece.languages.first ?? .english
    }

    private var arabic: String? {
        guard let verse = piece.verse else { return nil }
        guard look.face == .indopak, let text = MushafModel.shared.text else { return uthmani ?? "" }
        // Without the ayah-end sign, which is the last word, and any other sign of the font's own.
        return String(String.UnicodeScalarView(text.verseWords(verse).dropLast().joined(separator: " ").unicodeScalars.filter { !(0xE000...0xF8FF).contains($0.value) }))
            .trimmingCharacters(in: .whitespaces)
    }

    private var content: ShareCardContent {
        let isAyah = piece.verse != nil
        let isUrdu = isAyah ? look.showsMeaning && translation?.code == "ur" : look.showsMeaning && language == .urdu
        let labels: DuaMeaning = isUrdu ? .urdu : language == .urdu ? .english : language
        var credits: [String] = []
        if let by = piece.gradeBy { credits.append(labels.of(by)) }
        if look.showsMeaning {
            if isAyah { if let translation { credits.append("Translation: \(translation.translator)") } }
            else if piece.kind == .ayah, language == .urdu { credits.append("Translation: Muhammad Junagarhi") }
        }
        let parts = piece.parts.map { part in
            var meaning: String?
            if look.showsMeaning {
                if isAyah { meaning = translated } else { meaning = language.of(part.meaning) }
            }
            let heading = [part.who.map(labels.of), part.times].compactMap(\.self).joined(separator: " · ")
            return ShareCardContent.Part(heading: heading.isEmpty ? nil : heading, arabic: arabic ?? part.arabic, hafs: needsHafs ? hafs : nil,
                                         pronunciation: look.showsPronunciation ? part.pronunciation : nil,
                                         meaning: meaning?.isEmpty == false ? meaning : nil)
        }
        return ShareCardContent(title: piece.title.map(labels.of), parts: parts, source: labels.of(piece.source),
                                grade: piece.grade.map(labels.of), strength: piece.strength, credits: credits,
                                code: isAyah ? translation?.code ?? "en" : language == .urdu ? "ur" : "en", isUrdu: isUrdu)
    }

    /// Nothing is sent before all that was asked for is on it.
    private var isReady: Bool {
        guard piece.verse != nil else { return true }
        if arabic?.isEmpty != false { return false }
        return (!look.showsMeaning || translated != nil) && (!needsHafs || hafs != nil)
    }

    private var needsHafs: Bool { piece.verse != nil && look.face == .madinah }

    // MARK: The screen

    var body: some View {
        NavigationStack {
            VStack(spacing: 12) {
                card
                notice
                Picker("Options", selection: $tab) { ForEach(Tab.allCases, id: \.self) { Text($0.rawValue) } }
                    .pickerStyle(.segmented)
                ScrollView { options.padding(.vertical, 4).frame(maxWidth: .infinity) }
                    .scrollBounceBehavior(.basedOnSize)
                    .scrollIndicatorsFlash(trigger: tab) // there may be more below
                    .frame(height: 218)
                actions
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 8)
            .frame(maxWidth: 620)
            .frame(maxWidth: .infinity)
            .background(Palette.canvas.ignoresSafeArea())
            .navigationTitle("Preview")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Share", action: share).fontWeight(.semibold).disabled(!canSend) }
            }
        }
        .tint(Palette.green)
        .presentationDragIndicator(.hidden)
        .task(id: "\(translation?.id ?? 0)-\(look.showsMeaning)-\(needsHafs)-\(attempt)") { await load() }
        .onAppear(perform: fit)
        .onChange(of: look) { look.save(); fit() }
        .onChange(of: content.plain) { fit() }
        .onChange(of: isReady) { fit() }
        .sheet(isPresented: Binding(get: { !sharing.isEmpty }, set: { if !$0 { sharing = [] } })) { ShareSheet(items: sharing).ignoresSafeArea() }
        .alert(item: $problem) { problem in
            switch problem {
            case .photos:
                Alert(title: Text("Daura may not add to Photos"), message: Text("Allow it in Settings, or use Copy Picture."),
                      primaryButton: .default(Text("Open Settings")) { if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) } },
                      secondaryButton: .cancel())
            case .picture: Alert(title: Text("Could not make the picture"), message: Text("Please try again."))
            case .save: Alert(title: Text("Could not save the picture"), message: Text("Please try again."))
            }
        }
        .sensoryFeedback(.success, trigger: done) { _, new in new != nil }
    }

    private var canSend: Bool { isReady && scale != nil }

    private var card: some View {
        GeometryReader { room in
            let size = look.shape.size, fit = min(room.size.width / size.width, room.size.height / size.height)
            ShareCard(content: content, look: look, scale: scale ?? look.shape.smallest)
                .scaleEffect(fit)
                .frame(width: size.width * fit, height: size.height * fit)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                .shadow(color: .black.opacity(0.18), radius: 10, y: 4)
                .overlay { if !isReady, !isFailed { ProgressView().controlSize(.large).tint(look.inkColor) } }
                .opacity(scale == nil ? 0.35 : 1)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("Picture card: \(content.plain)")
        }
        .padding(.top, 8)
    }

    @ViewBuilder private var notice: some View {
        if isFailed, !isReady {
            HStack {
                Text(needsHafs && hafs == nil ? "The Madinah font needs the internet the first time." : "This translation needs the internet the first time.")
                Spacer()
                Button("Try Again") { attempt += 1 }.fontWeight(.semibold)
            }
            .font(.footnote).foregroundStyle(Palette.muted)
        } else if scale == nil {
            Text("Too long for this picture. \(ways), or use Share Text.")
                .font(.footnote).foregroundStyle(Palette.muted).multilineTextAlignment(.center)
        }
    }

    /// What would still make room.
    private var ways: String {
        var ways: [String] = []
        if look.shape != .vertical { ways.append("Vertical") }
        ways.append("smaller Arabic")
        if look.showsMeaning { ways.append("no translation") }
        return "Try " + ways.formatted(.list(type: .or).locale(Locale(identifier: "en_GB")))
    }

    // MARK: Options

    @ViewBuilder private var options: some View {
        switch tab {
        case .layout: layout
        case .background: background
        case .text: text
        case .translation: meaning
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
            Toggle("Daura’s name at the foot", isOn: $look.showsMark).optionRow()
        }
    }

    private var background: some View {
        VStack(spacing: 14) {
            HStack(spacing: 10) {
                ForEach(ShareBackground.allCases) { background in
                    let isOn = look.background == background
                    Button { look.background = background } label: {
                        VStack(spacing: 6) {
                            RoundedRectangle(cornerRadius: 12).fill(background.color)
                                .overlay { RoundedRectangle(cornerRadius: 12).strokeBorder(isOn ? Palette.green : Palette.line, lineWidth: isOn ? 3 : 1) }
                                .overlay { if isOn { Image(systemName: "checkmark").fontWeight(.bold).foregroundStyle(background.accent) } }
                                .frame(height: 72)
                            Text(background.name).font(.footnote.weight(isOn ? .semibold : .regular)).foregroundStyle(Palette.ink)
                        }
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(isOn ? .isSelected : [])
                }
            }
            Toggle("Pattern", isOn: $look.pattern).optionRow()
        }
    }

    private var text: some View {
        VStack(spacing: 8) {
            size("Arabic", $look.arabicSize)
            size("Translation", $look.meaningSize)
            row("Arabic font") {
                Picker("Arabic font", selection: Binding(get: { look.face }, set: { look.arabicFont = $0.rawValue })) {
                    ForEach(ArabicFont.available) { Text($0.title).tag($0) }
                }
            }
            row("Translation font") {
                Picker("Translation font", selection: $look.lettering) { ForEach(ShareLettering.allCases) { Text($0.name).tag($0) } }
            }
            row("Colour") {
                Picker("Colour", selection: Binding(get: { min(look.ink, look.background.inks.count - 1) }, set: { look.ink = $0 })) {
                    ForEach(look.background.inks.indices, id: \.self) { Text(look.background.inks[$0].name).tag($0) }
                }
            }
            Toggle("Centred", isOn: $look.centred).optionRow()
        }
    }

    private var meaning: some View {
        VStack(spacing: 8) {
            Toggle("Translation", isOn: $look.showsMeaning).optionRow()
            if look.showsMeaning {
                if piece.verse != nil {
                    row("Translator") {
                        Picker("Translator", selection: Binding(get: { look.translation ?? appTranslation }, set: { look.translation = $0 })) {
                            ForEach(QuranTranslation.languages) { language in
                                Section(language.name) { ForEach(language.translations) { Text($0.translator).tag($0.id) } }
                            }
                        }
                    }
                } else if piece.languages.count > 1 {
                    row("Language") {
                        Picker("Language", selection: Binding(get: { language }, set: { look.language = $0.rawValue })) {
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

    private func row(_ title: String, @ViewBuilder _ picker: () -> some View) -> some View {
        HStack { Text(title); Spacer(); picker().labelsHidden().fixedSize() }.optionRow()
    }

    private var actions: some View {
        HStack(spacing: 8) {
            action(done == "save" ? "Saved" : "Save to Photos", done == "save" ? "checkmark" : "square.and.arrow.down") { Task { await savePicture() } }.disabled(!canSend)
            action(done == "copy" ? "Copied" : "Copy Picture", done == "copy" ? "checkmark" : "doc.on.doc", perform: copyPicture).disabled(!canSend)
            action("Share Text", "text.alignleft") { sharing = [content.plain] }.disabled(!isReady)
        }
    }

    private func action(_ title: String, _ symbol: String, perform: @escaping () -> Void) -> some View {
        Button(action: perform) {
            VStack(spacing: 4) {
                Image(systemName: symbol).font(.body.weight(.medium)).frame(height: 20)
                Text(title).font(.footnote).lineLimit(1).minimumScaleFactor(0.7)
            }
            .frame(maxWidth: .infinity, minHeight: 50)
        }
        .buttonStyle(.bordered)
        .buttonBorderShape(.roundedRectangle(radius: 14))
    }

    // MARK: Doing it

    private func fit() {
        done = nil
        guard isReady else { return }
        scale = ShareCard.scale(content, look)
    }

    private func load() async {
        guard let verse = piece.verse else { return }
        guard let text = MushafModel.shared.text else { return }
        let surah = text.verseSurah[verse], ayah = text.verseAyah[verse]
        if uthmani == nil { uthmani = await FlowingStore.builtIn(surah).first { $0.ayah == ayah }?.arabic }
        isFailed = false
        if look.showsMeaning { translated = nil }
        guard look.showsMeaning || (needsHafs && hafs == nil) else { return }
        // Without the translation any will do, for the words that come with it.
        let id = look.showsMeaning ? translation?.id ?? appTranslation : appTranslation
        var verses = await FlowingStore.kept(surah, translation: id)
        if verses == nil { verses = try? await FlowingStore.fetch(surah, translation: id) }
        guard !Task.isCancelled else { return }
        let found = verses?.first { $0.ayah == ayah }
        // The last one is the ayah's number. Without it they are not in this spelling. The star of a new quarter is the page's, not the ayah's.
        if let found, found.hafs.count == found.words.count + 1 { hafs = found.hafs.dropLast().joined(separator: " ").replacingOccurrences(of: "\u{06DE}", with: "").trimmingCharacters(in: .whitespacesAndNewlines.union(.init(charactersIn: "\u{A0}"))) }
        if look.showsMeaning, let words = found?.translation, !words.isEmpty { translated = words }
        isFailed = !isReady
    }

    private func picture() -> UIImage? {
        guard let scale, let picture = ShareCard.picture(content, look, scale: scale) else {
            problem = .picture
            return nil
        }
        return picture
    }

    private func share() {
        guard let data = picture()?.pngData() else { return }
        // A file, so that it has a name and its full size wherever it goes.
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("Daura.png")
        do {
            try data.write(to: url, options: .atomic)
            sharing = [url]
        } catch { problem = .picture }
    }

    private func copyPicture() {
        guard let picture = picture() else { return }
        UIPasteboard.general.image = picture
        done = "copy"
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

    /// Photos does its work away from the main thread.
    private nonisolated static func add(_ data: Data) async throws {
        try await PHPhotoLibrary.shared().performChanges {
            PHAssetCreationRequest.forAsset().addResource(with: .photo, data: data, options: nil)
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
