import XCTest
@testable import Daura

/// Finding the ayah that words are from, as a camera or the share sheet gives them: never exactly as they are written.
final class AyahFinderTests: XCTestCase {
    private static let text = MushafText()
    private static let finder = text.map { text in AyahFinder(ayat: text.verseFirst.indices.map { text.verseWords($0) }) }

    private func place(_ words: String, file: StaticString = #filePath, line: UInt = #line) throws -> [String] {
        let text = try XCTUnwrap(Self.text, file: file, line: line), finder = try XCTUnwrap(Self.finder, file: file, line: line)
        return finder.find(words).map { "\(text.verseSurah[$0.verse]):\(text.verseAyah[$0.verse])" }
    }

    func testWordsWithoutVowels() throws {
        // Ayat al-Kursi as it is typed, in the everyday spelling.
        XCTAssertEqual(try place("الله لا إله إلا هو الحي القيوم لا تأخذه سنة ولا نوم"), ["2:255"])
    }

    func testUthmaniSpelling() throws {
        XCTAssertEqual(try place("ٱللَّهُ لَآ إِلَـٰهَ إِلَّا هُوَ ٱلْحَىُّ ٱلْقَيُّومُ ۚ لَا تَأْخُذُهُۥ سِنَةٌۭ وَلَا نَوْمٌۭ"), ["2:255"])
    }

    func testTheAppsOwnText() throws {
        let text = try XCTUnwrap(Self.text), finder = try XCTUnwrap(Self.finder)
        // Every tenth ayah that is long enough to be told from the others finds itself.
        var missed: [String] = []
        for verse in text.verseFirst.indices where AyahFinder.skeleton(text.verseText(verse)).count >= 8 {
            // An ayah that is word for word in other places too is found at one of them.
            let words = AyahFinder.skeleton(text.verseText(verse))
            if !finder.find(text.verseText(verse), limit: 40).contains(where: { AyahFinder.skeleton(text.verseText($0.verse)) == words }) {
                missed.append(text.reference(verse))
            }
        }
        XCTAssertEqual(missed, [])
    }

    func testMisreadAndMissingWords() throws {
        // A camera drops a word, misreads another and adds the ayah's number.
        XCTAssertEqual(try place("شهر رمضان الذي انزل فيه القران هدي للناس وبينت من الهدي ١٨٥ والفرقان فمن شهد منكم الشهر فليصمه").first, "2:185")
    }

    func testAPageStartsAtItsFirstAyah() throws {
        let text = try XCTUnwrap(Self.text), finder = try XCTUnwrap(Self.finder)
        let start = try XCTUnwrap(text.verseIndex(surah: 18, ayah: 10))
        let page = (start..<start + 6).map { text.verseText($0) }.joined(separator: "\n")
        let found = finder.find(page)
        XCTAssertEqual(found.first?.verse, start)
        XCTAssertTrue(AyahFinder.isClear(found))
    }

    func testARepeatedAyahIsInManyPlaces() throws {
        // The refrain of Ash-Shu'ara, after each of its stories.
        let refrain = "ان في ذلك لايه وما كان اكثرهم مومنين"
        let found = try place(refrain)
        XCTAssertGreaterThan(found.count, 1)
        XCTAssertTrue(found.allSatisfy { $0.hasPrefix("26:") })
        XCTAssertFalse(AyahFinder.isClear(try XCTUnwrap(Self.finder).find(refrain)))
        // An ayah that comes back every few lines is one stretch of the page: its first place.
        XCTAssertEqual(try place("فباي الاء ربكما تكذبان"), ["55:13"])
    }

    func testWhatIsNotTheQuran() throws {
        XCTAssertEqual(try place("ذهب الولد الى المدرسة صباح اليوم مع صديقه"), [])
        XCTAssertEqual(try place("The quick brown fox jumps over the lazy dog"), [])
        XCTAssertEqual(try place("الله"), [])
        XCTAssertEqual(try place(""), [])
    }

    func testSharedTextIsTakenOnce() {
        SharedText.save("  قل هو الله احد  ", now: Date(timeIntervalSince1970: 1000))
        XCTAssertEqual(SharedText.take(now: Date(timeIntervalSince1970: 1060)), "قل هو الله احد")
        XCTAssertNil(SharedText.take(now: Date(timeIntervalSince1970: 1061)))
        // Words that waited too long are not shown.
        SharedText.save("قل هو الله احد", now: Date(timeIntervalSince1970: 1000))
        XCTAssertNil(SharedText.take(now: Date(timeIntervalSince1970: 1000 + 11 * 60)))
    }
}
