import CryptoKit
import SwiftUI
import XCTest
@testable import Daura

/// The video of an ayah: which part of the recording it has, and when each card and each word shows.
final class ShareVideoTests: XCTestCase {
    /// A frame of 128 kbit/s and 44.1 kHz, in milliseconds.
    private let frame = 1152 / 44.1

    /// Frames of 128 kbit/s, or of 64 in the first half and 192 in the second, after a frame with a table. Each has its number in it.
    private func mp3(variable: Bool, frames: Int = 20_000) -> [UInt8] {
        let rates = [5: 64, 9: 128, 11: 192]
        func header(_ rate: Int, _ padded: Bool) -> [UInt8] { [0xFF, 0xFB, UInt8(rate << 4 | (padded ? 2 : 0)), 0] }
        var out = header(9, false) + [UInt8](repeating: 0, count: 413)
        out.replaceSubrange(36..<40, with: Array((variable ? "Xing" : "Info").utf8))
        var debt = 0.0
        for number in 0..<frames {
            let rate = !variable ? 9 : number < frames / 2 ? 5 : 11, size = 144_000 * rates[rate]!
            debt += Double(size % 44_100) / 44_100
            let padded = debt >= 1
            if padded { debt -= 1 }
            var bytes = header(rate, padded) + [UInt8](repeating: 0, count: size / 44_100 + (padded ? 1 : 0) - 4)
            for at in 0..<4 { bytes[40 + at] = UInt8(number >> (at * 7) & 0x7F) }
            out += bytes
        }
        return out
    }

    private func cut(_ file: [UInt8], _ from: Double, _ to: Double) async throws -> (part: MP3Part, asked: Int)? {
        var asked = 0
        let part = try await MP3Part.cut(from: from, to: to) { at, count in
            asked += count
            return Array(file[min(at, file.count)..<min(at + count, file.count)])
        }
        return part.map { ($0, asked) }
    }

    private func number(_ bytes: [UInt8]) -> Int { (0..<4).reduce(0) { $0 | Int(bytes[40 + $1]) << ($1 * 7) } }

    func testAPartOfALongRecordingBeginsAtTheFrameItSays() async throws {
        let file = mp3(variable: false)
        // A picture, longer than the first bytes that are read.
        let tag = Array("ID3".utf8) + [4, 0, 0, 0, 0, 40, 0] + [UInt8](repeating: 0, count: 40 * 128)
        for whole in [file, tag + file] {
            for from in [0.0, 5000, 321_987] {
                let found = try await cut(whole, from, from + 20_000)
                let (part, asked) = try XCTUnwrap(found)
                XCTAssertEqual(part.start, Double(number(part.bytes)) * frame, accuracy: frame)
                XCTAssertTrue(from == 0 || part.start < from - 200, "What comes before a frame is there too")
                XCTAssertGreaterThanOrEqual(part.start + Double(part.bytes.count) / 16, from + 20_000, "It is whole")
                XCTAssertLessThan(asked, 360_000, "Only the part is asked for")
            }
        }
    }

    func testTheEndOfTheFileWithATagAfterIt() async throws {
        let file = mp3(variable: false, frames: 1000) + Array("TAG".utf8) + [UInt8](repeating: 0, count: 125)
        let found = try await cut(file, 24_000, 1000 * frame)
        let part = try XCTUnwrap(found).part
        XCTAssertEqual(part.start + Double(part.bytes.count) / 16, 1000 * frame, accuracy: frame)
    }

    func testARecordingWhoseBitRateChangesIsNotGuessedAt() async throws {
        let file = mp3(variable: true)
        let tabled = try await cut(file, 200_000, 210_000)
        XCTAssertNil(tabled)
        // The same without the table that tells.
        let bare = try await cut(Array(file.dropFirst(417)), 260_000, 262_500)
        XCTAssertNil(bare)
        let page = try await cut(Array("<html>".utf8) + [UInt8](repeating: 0, count: 5000), 0, 1000)
        XCTAssertNil(page)
    }

    private typealias Verse = SurahRecitation.Verse
    private typealias Word = SurahRecitation.Word
    private let ikhlas = [
        Verse(verse: 0, from: 9540, to: 12_220, end: 12_220, words: [Word(position: 1, from: 9500, to: 9880), Word(position: 4, from: 11_220, to: 12_220)]),
        Verse(verse: 1, from: 12_410, to: 15_080, end: 15_080, words: [Word(position: 1, from: 12_100, to: 13_880), Word(position: 2, from: 13_880, to: 15_080)]),
        Verse(verse: 2, from: 15_080, to: 18_450, end: 18_450, words: []),
        Verse(verse: 3, from: 19_150, to: 59_500, end: 59_500, words: []),
    ]

    func testAyatAreTakenWholeAndNothingOfTheOnesBesideThem() throws {
        func times(_ verse: Int, _ count: Int) -> [Double]? { RecitationPassage(ikhlas, verse: verse, count: count).map { [$0.from, $0.to] } }
        XCTAssertEqual(times(0, 1), [9500, 12_410], "From its first word, up to the next ayah")
        XCTAssertEqual(times(1, 1), [12_220, 15_080], "Not from before the ayah before is over")
        XCTAssertEqual(times(1, 2), [12_220, 18_850], "The last word rings on where there is room")
        XCTAssertNil(times(2, 3), "Not past the end of the surah")
        XCTAssertNil(times(9, 1))
        func most(_ verse: Int, _ seconds: Double) -> Int { RecitationPassage.most(ikhlas, verse: verse, limit: 10, seconds: seconds) }
        XCTAssertEqual(most(0, 60), 4)
        XCTAssertEqual(most(0, 20), 3)
        XCTAssertEqual(most(3, 20), 1, "One is never too long")
        // A teacher's pause for the student is left out.
        XCTAssertEqual(RecitationPassage([Verse(verse: 0, from: 0, to: 9000, end: 4900, words: [])], verse: 0, count: 1)?.to, 4900)
    }

    func testADuaIsOnlyItsOwnWordsCountedThroughItsAyat() throws {
        // As Yunus 10:85-86, from the fifth word to the fifth.
        func words(_ all: [(Int, Double, Double)]) -> [Word] { all.map { Word(position: $0.0, from: $0.1, to: $0.2) } }
        let yunus = [
            Verse(verse: 0, from: 0, to: 9000, end: 9000, words: words([(1, 0, 500), (4, 1500, 2000), (5, 2000, 3000), (6, 3000, 4000), (5, 4000, 5000), (10, 8000, 8900)])),
            Verse(verse: 1, from: 9000, to: 14_000, end: 14_000, words: words([(1, 9100, 10_000), (4, 11_000, 12_000), (5, 12_000, 13_800)])),
        ]
        let dua = try XCTUnwrap(RecitationPassage(yunus, ayat: [(0, 10), (1, 5)], from: 5, to: 5))
        XCTAssertEqual([dua.from, dua.to], [2000, 14_000], "Its last word rings on, up to the end of the ayah")
        XCTAssertEqual(dua.verses.count, 1)
        XCTAssertEqual(dua.verses[0].words.map(\.position), [1, 2, 1, 6, 7, 10, 11])
        let short = try XCTUnwrap(RecitationPassage(yunus, ayat: [(0, 10)], from: 5, to: 6))
        XCTAssertEqual([short.from, short.to], [2000, 4000], "Nothing of the words after it")
        XCTAssertNil(RecitationPassage(yunus, ayat: [(0, 10), (1, 5)], from: 3, to: 5), "Its times do not have the word")
        XCTAssertNil(RecitationPassage(ikhlas, ayat: [(8, 10)], from: 1, to: 2), "Nor the ayah")
    }

    @MainActor func testTheRecitersWordsAreThoseOfEachDuaFromTheQuran() async throws {
        await MushafModel.shared.loadText()
        let text = try XCTUnwrap(MushafModel.shared.text)
        let url = try XCTUnwrap(Bundle.main.url(forResource: "learn-duas", withExtension: "json"))
        let duas = try JSONDecoder().decode(DuaLibrary.self, from: Data(contentsOf: url)).duas.filter { $0.quran != nil }
        XCTAssertEqual(duas.count, 54)
        for dua in duas {
            let quote = try XCTUnwrap(dua.quran), line = try XCTUnwrap(dua.lines.first)
            XCTAssertEqual(dua.lines.count, 1)
            var at = 0.0
            let verses = try (quote.from[0]...quote.to[0]).map { ayah in
                let verse = try XCTUnwrap(text.verseIndex(surah: quote.s, ayah: ayah)), from = at
                let words = (1..<text.verseWords(verse).count).map { Word(position: $0, from: from + Double($0) * 1000, to: from + Double($0) * 1000 + 1000) }
                at += 200_000
                return Verse(verse: verse, from: from, to: at, end: at, words: words)
            }
            let piece = SharePiece.learn(dua), drawn = SpelledAyah(line.ar.components(separatedBy: " "))
            XCTAssertTrue(piece.isRecited)
            XCTAssertEqual(drawn.text, line.ar, "The letters are counted in what is drawn")
            let passage = try XCTUnwrap(piece.passage(SurahRecitation(url: url, verses: verses), count: 1, text: text))
            XCTAssertEqual(passage.verses[0].words.map(\.position), Array(1...drawn.words.count), dua.id)
        }
    }

    func testTheCardsAndTheMarksKeepTheRecitationsOwnTime() throws {
        func words(_ all: (Int, Double)...) -> [Word] { all.map { Word(position: $0.0, from: $0.1, to: $0.1 + 400) } }
        let passage = try XCTUnwrap(RecitationPassage([
            Verse(verse: 5, from: 9540, to: 12_000, end: 12_000, words: words((1, 9500), (2, 10_000), (2, 10_500), (1, 11_000))), // some said again
            Verse(verse: 6, from: 12_500, to: 15_000, end: 15_000, words: []), // no times
            Verse(verse: 7, from: 15_000, to: 19_600, end: 19_600, words: words((1, 14_990), (2, 17_000))),
        ], verse: 5, count: 3))
        let plan = ShareVideoPlan(passage)
        XCTAssertEqual(plan.seconds, 0.3 + 10.5 + 0.7, accuracy: 1e-9)
        XCTAssertEqual(plan.pages.map(\.seconds).reduce(0, +), plan.seconds, accuracy: 1e-9)
        XCTAssertEqual(plan.pages[0].seconds, 0.3 + 3, accuracy: 1e-9, "The first card stays until the second ayah begins")
        func marks(_ page: Int) -> [[Int]] { plan.pages[page].words.map { [Int(($0.from * 1000).rounded()), $0.word] } }
        XCTAssertEqual(marks(0), [[300, 1], [800, 2], [1800, 1]])
        XCTAssertEqual(marks(1), [])
        XCTAssertEqual(marks(2), [[0, 1], [2000, 2], [5000, 0]], "None is marked once it is over")
    }

    func testTheMinuteOfAVideoCountsTheTranslationToo() {
        let passages = (1...4).compactMap { RecitationPassage(ikhlas, verse: 0, count: $0) }
        XCTAssertEqual(passages.count, 4)
        func most(_ meanings: [Double]?) -> Int { ShareVideoPlan.most(passages, meanings: meanings) }
        XCTAssertEqual(most(nil), 4)
        XCTAssertEqual(most([1, 1, 1, 1]), 4)
        XCTAssertEqual(most([4, 4, 4, 4]), 3, "The recitation alone would have had room")
        XCTAssertEqual(most([20, 20, 20, 20]), 2)
        XCTAssertEqual(most([90, 4, 4, 4]), 1, "One is never too long")
        XCTAssertEqual(most([4, 4]), 2, "Not past a translation whose length is not known")
        XCTAssertEqual(most([]), 1)
    }

    func testATranslationReadAloudComesAfterItsAyah() throws {
        let passage = try XCTUnwrap(RecitationPassage(ikhlas, verse: 0, count: 2))
        XCTAssertEqual(passage.stretches.map { [$0.from, $0.to] }, [[9500, 12_220], [12_220, 15_080]], "A word that begins early is not cut")
        let plan = ShareVideoPlan(passage, meanings: [4, 6])
        XCTAssertEqual(plan.pages[0].seconds, 0.3 + 2.72 + 0.5 + 4 + 0.5, accuracy: 1e-9)
        XCTAssertEqual(plan.pages[1].seconds, 2.86 + 0.5 + 6 + 0.7, accuracy: 1e-9)
        XCTAssertEqual(plan.seconds, plan.pages[0].seconds + plan.pages[1].seconds, accuracy: 1e-9)
        let marks = plan.pages.map { $0.words.suffix(3).map { [Int(($0.from * 1000).rounded()), $0.word] } }
        XCTAssertEqual(marks[0], [[3020, 0], [3520, ShareVideoPlan.meaning], [7520, 0]], "The translation is marked while it is read, and no word")
        XCTAssertEqual(marks[1], [[2860, 0], [3360, ShareVideoPlan.meaning], [9360, 0]])
        func place(_ moment: Double) -> [Int] { let place = passage.place(at: moment); return [place.page, place.word] }
        XCTAssertEqual([9000, 9600, 11_500, 12_300, 14_000].map(place), [[0, 0], [0, 1], [0, 4], [1, 1], [1, 2]])
        // Heard alone, an ayah stays on its card to the end and past it.
        func alone(_ moment: Double, _ page: Int) -> [Int] { let place = passage.place(at: moment, in: page); return [place.page, place.word] }
        XCTAssertEqual([12_219, 12_220, 12_260].map { alone($0, 0) }, [[0, 4], [0, 4], [0, 4]])
        XCTAssertEqual([12_200, 12_220, 15_080].map { alone($0, 1) }, [[1, 1], [1, 1], [1, 2]])
    }

    func testTheWordsOfAnAyahAreFoundInWhatIsDrawn() {
        let ayah = SpelledAyah(["بِسْمِ", "", "ج د", "ه"])
        XCTAssertEqual(ayah.text, "بِسْمِ ج د ه")
        let letters = Array(ayah.text.unicodeScalars)
        XCTAssertEqual(ayah.words.map { String(String.UnicodeScalarView(letters[$0])) }, ["بِسْمِ", "", "ج د", "ه"])
        XCTAssertNil(ayah.letters(2, .indopak, surah: 1, ayah: 1), "It is not drawn")
        XCTAssertNil(ayah.letters(5, .indopak, surah: 1, ayah: 1))
        // The reciters say two of its words as one.
        XCTAssertEqual([3, 4].map { SpelledAyah.Spelling.indopak.word($0, surah: 2, ayah: 181) }, [3, 5])
        XCTAssertEqual(SpelledAyah.Spelling.madinah.word(4, surah: 2, ayah: 181), 4)
        XCTAssertEqual([SpelledAyah.Spelling.indopak, .uthmani].map { $0.word(4, surah: 37, ayah: 130) }, [3, 4])
    }

    /// `SHARE_CARDS`, a folder: keeps the cards there to look at.
    @MainActor func testTheWordsAreAtTheTopTheMiddleOrTheBottom() throws {
        let kept = try JSONDecoder().decode(ShareLook.self, from: JSONEncoder().encode(ShareLook()))
        XCTAssertEqual(kept.textPlace, .top, "Over a photo, as before there was a choice")
        let content = ShareCardContent(title: nil, parts: [.init(heading: nil, arabic: "بِسْمِ اللّٰهِ الرَّحْمٰنِ الرَّحِیْمِ", hafs: nil, pronunciation: nil, meaning: "In the name of Allah, the Entirely Merciful, the Especially Merciful.")],
                                       source: "Al-Fatihah 1:1", grade: nil, strength: nil, credits: [], code: "en", isUrdu: false)
        for style in ShareStyle.allCases {
            for shape in ShareShape.allCases {
                var look = ShareLook()
                (look.style, look.shape) = (style, shape)
                let first = look.textPlace
                look.textPlace = .middle
                XCTAssertEqual(look.textPlace, style == .panel && shape != .horizontal ? .bottom : .middle, "A panel has no middle")
                var pictures: [Data] = []
                for place in look.places {
                    look.textPlace = place
                    let fit = try XCTUnwrap(ShareCard.fit(content, look)), image = try XCTUnwrap(ShareCard.picture(content, look, fit: fit))
                    let data = try XCTUnwrap(image.jpegData(compressionQuality: 0.8))
                    pictures.append(data)
                    if let folder = ProcessInfo.processInfo.environment["SHARE_CARDS"] { try data.write(to: URL(fileURLWithPath: "\(folder)/\(style.rawValue)-\(shape.rawValue)-\(place.rawValue).jpg")) }
                }
                XCTAssertEqual(Set(pictures).count, look.places.count, "\(style) \(shape)")
                XCTAssertTrue(look.places.contains(first))
            }
        }
    }

    func testALookKeptBeforeThereWereVideos() throws {
        var kept = try XCTUnwrap(JSONSerialization.jsonObject(with: JSONEncoder().encode(ShareLook())) as? [String: Any])
        XCTAssertNil(kept["reciter"])
        XCTAssertNil(kept["marks"])
        kept["ink"] = 2
        let look = try JSONDecoder().decode(ShareLook.self, from: JSONSerialization.data(withJSONObject: kept))
        XCTAssertEqual(look.ink, 2)
        XCTAssertTrue(look.marksWords)
        XCTAssertFalse(look.readsMeaning)
        XCTAssertNotEqual(look.markColor, look.inkColor, "The word being said is never in the colour of the others")
    }

    func testAMovingBackgroundIsForAVideoOnly() throws {
        XCTAssertEqual(SharePhoto.loops.count, 11)
        XCTAssertTrue(Set(SharePhoto.loops.map(\.id)).isDisjoint(with: SharePhoto.library.map(\.id)))
        for loop in SharePhoto.loops {
            XCTAssertTrue(loop.isMoving)
            for shape in ShareShape.allCases {
                if let clip = loop.fetched(for: shape.size) {
                    XCTAssertTrue(clip.name.hasPrefix("\(loop.id)-") && clip.sha256.count == 64, clip.name)
                } else {
                    XCTAssertNotNil(loop.clip(for: shape.size), "\(loop.id) \(shape)")
                }
                XCTAssertNotNil(loop.picture(for: shape.size), "\(loop.id) \(shape)")
            }
        }
        XCTAssertEqual(SharePhoto.loops.filter { $0.clips == nil }.map(\.id), ["shooting-stars"], "One comes with the app, for where there is no internet")
        var look = ShareLook()
        look.choose(try XCTUnwrap(SharePhoto.find("sea")))
        look.choose(SharePhoto.loops[3])
        look = try JSONDecoder().decode(ShareLook.self, from: JSONEncoder().encode(look))
        XCTAssertEqual(look.shown(isVideo: true).photo, SharePhoto.loops[3])
        XCTAssertEqual(look.shown(isVideo: false).photo?.id, "sea", "A picture has the photo chosen last")
        look.choose(try XCTUnwrap(SharePhoto.find("forest")))
        XCTAssertEqual(look.shown(isVideo: true).photo?.id, "forest", "A photo takes its place")
    }

    /// Fetched once, and only kept when it is the file it should be.
    @MainActor func testAClipIsFetchedWhenItIsChosen() async throws {
        URLProtocol.registerClass(ClipServer.self)
        defer { URLProtocol.unregisterClass(ClipServer.self) }
        let sum = SHA256.hash(data: ClipServer.file).map { String(format: "%02x", $0) }.joined()
        let clip = SharePhoto.Clip(name: "test-\(UUID().uuidString)", sha256: sum), clips = ShareClips()
        XCTAssertNil(ShareClips.kept(clip))
        async let one = clips.get(clip)
        async let other = clips.get(clip)
        let (first, second) = try await (one, other)
        defer { try? FileManager.default.removeItem(at: first) }
        XCTAssertEqual(first, second)
        XCTAssertEqual(try Data(contentsOf: first), ClipServer.file)
        XCTAssertEqual(ShareClips.kept(clip), first)
        XCTAssertTrue(clips.getting.isEmpty && clips.failed.isEmpty)

        let wrong = SharePhoto.Clip(name: "test-\(UUID().uuidString)", sha256: String(repeating: "0", count: 64))
        do { try await clips.get(wrong); XCTFail("Another file was taken for the clip") } catch {}
        XCTAssertNil(ShareClips.kept(wrong))
        XCTAssertEqual(clips.failed, [wrong.name])
        XCTAssertTrue(clips.getting.isEmpty)
    }

    /// Answers for the clips of a test.
    private final class ClipServer: URLProtocol {
        static let file = Data("A clip".utf8)
        override class func canInit(with request: URLRequest) -> Bool { request.url?.path.hasPrefix("/share-loops/test-") == true }
        override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
        override func startLoading() {
            guard let url = request.url, let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil) else { return }
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: Self.file)
            client?.urlProtocolDidFinishLoading(self)
        }
        override func stopLoading() {}
    }

    /// The clip begins again where it ended, and its times go on.
    func testAClipGoesRound() async throws {
        let url = try XCTUnwrap(SharePhoto.loops.first { $0.clips == nil }?.clip(for: ShareShape.vertical.size))
        let opened = await QaidaClipLoop(url)
        let loop = try XCTUnwrap(opened)
        XCTAssertEqual(loop.size, CGSize(width: 720, height: 1280))
        for time in [0, 8, 15.9, 16, 16.1, 40] {
            let image = await loop.image(at: time)
            XCTAssertNotNil(image, "\(time)")
        }
    }

    /// The card of a video is clear exactly where its clip is drawn.
    @MainActor func testTheCardIsClearWhereTheClipIs() throws {
        let content = ShareCardContent(title: nil, parts: [.init(heading: nil, arabic: "بِسْمِ اللّٰهِ", hafs: nil, pronunciation: nil, meaning: "In the name of Allah")],
                                       source: "Al-Fatihah 1:1", grade: nil, strength: nil, credits: [], code: "en", isUrdu: false)
        for shape in ShareShape.allCases {
            var look = ShareLook()
            (look.style, look.shape) = (.panel, shape)
            look.choose(SharePhoto.loops[0])
            for place in look.places {
                look.textPlace = place
                let fit = try XCTUnwrap(ShareCard.fit(content, look)), space = try XCTUnwrap(ShareCard.space(look, fit: fit))
                let renderer = ImageRenderer(content: ShareCard(content: content, look: look, fit: fit, motion: .clear))
                let image = try XCTUnwrap(renderer.cgImage), size = shape.size
                func alpha(_ point: CGPoint) -> UInt8 {
                    var pixel = [UInt8](repeating: 0, count: 4)
                    let context = CGContext(data: &pixel, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
                    context?.draw(image, in: CGRect(x: -point.x, y: point.y - size.height + 1, width: size.width, height: size.height))
                    return pixel[3]
                }
                let area = space.area.insetBy(dx: 3, dy: 3)
                XCTAssertEqual(alpha(CGPoint(x: area.midX, y: area.midY)), 0, "\(shape) \(place)")
                XCTAssertEqual(alpha(CGPoint(x: area.minX, y: area.minY)), 0, "\(shape) \(place)")
                // Just beyond the line at its edge there is paper.
                let paper = look.isSideBySide ? CGPoint(x: space.area.maxX + 8, y: 8) : CGPoint(x: 8, y: place == .top ? space.area.minY - 8 : space.area.maxY + 8)
                XCTAssertEqual(alpha(paper), 255, "\(shape) \(place)")
            }
        }
    }
}
