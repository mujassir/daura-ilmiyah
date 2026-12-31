import SwiftUI
import XCTest
@testable import Daura

/// The supporting language also sets the translations.
final class SupportLanguageTests: XCTestCase {
    private let keys = [SupportLanguage.key, SalahLanguage.storageKey, LearnBook.duas.meaning, LearnBook.hadith.meaning]
    private var before: [String: Any] = [:]

    override func setUp() { for key in keys { before[key] = UserDefaults.standard.object(forKey: key) } }
    override func tearDown() { for key in keys { UserDefaults.standard.set(before[key], forKey: key) } }

    private var kept: [String?] { keys.map { UserDefaults.standard.string(forKey: $0) } }

    func testOneForEverything() {
        SupportLanguage.urdu.choose()
        XCTAssertEqual(kept, ["ur", "ur", "urdu", "urdu"])
        UserDefaults.standard.set(DuaMeaning.roman.rawValue, forKey: LearnBook.duas.meaning)
        SupportLanguage.urdu.choose() // tapped again
        XCTAssertEqual(kept, ["ur", "ur", "urdu", "urdu"])
        SupportLanguage.english.choose()
        XCTAssertEqual(kept, ["en", "en", "english", "english"])
    }
}
