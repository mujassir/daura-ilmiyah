import CoreText
import SwiftUI

// The sign that ends a ruku, as Indo-Pak mushafs have it: an ع with the ruku's number in its surah above it, how many ayat
// it has inside, and its number in its parah below. In the mushafs it is in the left margin, and in the surahs, smaller,
// above the circle of the ruku's last ayah.

struct Ruku: Hashable, Sendable {
    let inSurah: Int
    let ayat: Int
    let inParah: Int

    var label: String { "End of ruku \(inSurah), \(ayat) \(ayat == 1 ? "ayah" : "ayat"), ruku \(inParah) of the parah" }

    /// The signs of the Indo-Pak text that have the small ع of a ruku: a mark of its own, or drawn as one with a sajdah
    /// or a pause. There are 558.
    static func ends(_ sign: String) -> Bool {
        sign.unicodeScalars.contains { $0.value == letter } || hasOwnLetter(sign)
    }
    /// The font draws the ع as one with the rest of the sign, and it cannot be taken away. There are six.
    static func hasOwnLetter(_ sign: String) -> Bool { sign.unicodeScalars.contains { drawnWithOthers.contains($0.value) } }
    /// The sign without the font's small black ع.
    static func withoutLetter(_ sign: String) -> String { String(String.UnicodeScalarView(sign.unicodeScalars.filter { $0.value != letter })) }
    static let letter: UInt32 = 0x06E0
    private static let drawnWithOthers: Set<UInt32> = [0xF63C, 0xF683, 0xF688, 0xF68A, 0xF68C, 0xF68E]
}

/// The sign, as large as the frame it is given.
struct RukuSign: Shape {
    let ruku: Ruku
    /// Its width for a height of 1.
    static let aspect: CGFloat = 0.4

    /// The letter is not turned over in Arabic text.
    var layoutDirectionBehavior: LayoutDirectionBehavior { .fixed }

    nonisolated func path(in rect: CGRect) -> Path {
        let height = min(rect.height, rect.width / Self.aspect)
        var path = Path()
        func add(_ text: String, size: CGFloat, x: CGFloat = 0, y: CGFloat) {
            let letters = Self.outline(text)
            let box = letters.boundingRect
            path.addPath(letters, transform: CGAffineTransform(translationX: rect.midX + x * height, y: rect.midY + y * height)
                .scaledBy(x: size * height, y: -size * height).translatedBy(x: -box.midX, y: -box.midY))
        }
        add("ع", size: 0.68, y: 0)
        add(Self.digits(ruku.inSurah), size: 0.42, y: -0.4)
        add(Self.digits(ruku.ayat), size: 0.32, x: 0.075, y: 0.075)
        add(Self.digits(ruku.inParah), size: 0.42, y: 0.4)
        return path
    }

    private nonisolated static func digits(_ number: Int) -> String {
        String(String.UnicodeScalarView("\(number)".unicodeScalars.map { Unicode.Scalar($0.value - 0x30 + 0x06F0)! }))
    }

    /// The letters in the Indo-Pak font at size 1, standing on y = 0 with y upwards.
    private nonisolated static func outline(_ text: String) -> Path {
        let line = CTLineCreateWithAttributedString(NSAttributedString(string: text, attributes: [.font: ArabicFont.indopak.uiFont(size: 100)]))
        let path = CGMutablePath()
        for run in CTLineGetGlyphRuns(line) as! [CTRun] {
            let font = (CTRunGetAttributes(run) as NSDictionary)[kCTFontAttributeName] as! CTFont
            let count = CTRunGetGlyphCount(run)
            var glyphs = [CGGlyph](repeating: 0, count: count), places = [CGPoint](repeating: .zero, count: count)
            CTRunGetGlyphs(run, CFRange(), &glyphs)
            CTRunGetPositions(run, CFRange(), &places)
            for (glyph, place) in zip(glyphs, places) {
                if let letter = CTFontCreatePathForGlyph(font, glyph, nil) { path.addPath(letter, transform: .init(translationX: place.x, y: place.y)) }
            }
        }
        return Path(path).applying(.init(scaleX: 0.01, y: 0.01))
    }

    // MARK: At the height of the ayah's circle

    /// How far the middle of an ayah's sign is above the line its letters stand on.
    static func middle(of sign: String, in font: UIFont) -> CGFloat {
        CTLineGetImageBounds(CTLineCreateWithAttributedString(NSAttributedString(string: sign, attributes: [.font: font])), nil).midY
    }

    /// The same for the circle of the Indo-Pak font, without the marks above and below it.
    static func indoPakMiddle(_ size: CGFloat) -> CGFloat { middle(of: "\u{06DF}\u{F500}", in: ArabicFont.indopak.uiFont(size: size)) }

    /// How far below the middle of a line of text the middle of its ayah's sign is.
    static func drop(middle: CGFloat, in font: UIFont) -> CGFloat { (font.ascender + font.descender) / 2 - middle }
}

/// Where a ruku's sign stands in a surah: above the sign of its last ayah, and above a pause mark that is there.
struct RukuLetter: Equatable {
    let ruku: Ruku
    /// Of the text.
    let size: CGFloat
    /// The middle of the ayah's circle, from the left end of the sign.
    let x: CGFloat
    /// The top of the sign, above the line the letters stand on.
    let top: CGFloat

    /// nil: the sign has an ع of its own. `sign` is without the font's small ع.
    init?(_ ruku: Ruku, over sign: String, in font: UIFont, isIndoPak: Bool, size: CGFloat) {
        guard !isIndoPak || !Ruku.hasOwnLetter(sign) else { return nil }
        func bounds(_ text: String) -> CGRect {
            CTLineGetImageBounds(CTLineCreateWithAttributedString(NSAttributedString(string: MushafFont.fromTheRight(text), attributes: [.font: font])), nil)
        }
        let whole = bounds(sign)
        self.ruku = ruku
        self.size = size
        // The marks above and below the Indo-Pak circle are not all as wide.
        x = isIndoPak ? bounds("\u{06DF}\u{F500}").midX : whole.midX
        top = whole.maxY
    }

    /// `left` is the sign's left end, and `baseline` the line the letters stand on.
    func path(left: CGFloat, baseline: CGFloat) -> Path {
        let height = size * 0.9, width = height * RukuSign.aspect
        let sign = RukuSign(ruku: ruku).path(in: CGRect(x: left + x - width / 2, y: 0, width: width, height: height))
        return sign.offsetBy(dx: 0, dy: baseline - top - size * 0.05 - sign.boundingRect.maxY)
    }
}

/// Draws a path where it is, in Arabic text too.
struct RukuLetterShape: Shape {
    let letter: @Sendable (CGRect) -> Path
    var layoutDirectionBehavior: LayoutDirectionBehavior { .fixed }
    nonisolated func path(in rect: CGRect) -> Path { letter(rect) }
}

extension View {
    /// A ruku's sign above the last sign of a text, whose lines are drawn `tighter` than they are laid out.
    func rukuLetter(_ letter: RukuLetter?, tighter: CGFloat = 0) -> some View {
        overlayPreferenceValue(Text.LayoutKey.self) { texts in
            if let letter, let text = texts.first, let line = text.layout.last {
                GeometryReader { geo in
                    let origin = geo[text.origin], bounds = line.typographicBounds
                    let left = origin.x + bounds.rect.minX, baseline = origin.y + bounds.origin.y - tighter * CGFloat(text.layout.count - 1)
                    let path = letter.path(left: left, baseline: baseline)
                    RukuLetterShape { _ in path }.fill(Palette.goldDeep)
                }
                .allowsHitTesting(false)
                .accessibilityHidden(true)
            }
        }
    }
}
