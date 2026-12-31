import ReciteEngine
import SwiftUI
import XCTest
@testable import Daura

/// Which kind words are said when, in Qaida and Learn Arabic.
@MainActor
final class PraiseTests: XCTestCase {
    private func report(said: Int, of all: Int, _ marks: [SaidWord?]? = nil) -> ArabicPracticeReport {
        let line = ArabicLine(ar: "لا", en: "No", ur: "")
        return ArabicPracticeReport(title: "Lesson 1", position: "Book 1", topic: nil, seconds: 60, partners: [], lines: (0..<all).map {
            .init(id: $0, line: line, speaker: .everyone, tint: .green, marks: $0 < said ? marks : nil, voice: $0 < said ? .init(sound: [0.1], ends: [nil]) : nil)
        })
    }

    func testADialogue() {
        XCTAssertNil(report(said: 0, of: 2).praise(before: nil))
        XCTAssertEqual(report(said: 8, of: 10, [.right]).praise(before: nil), .early)
        XCTAssertEqual(report(said: 2, of: 2).praise(before: nil), .passed)
        XCTAssertEqual(report(said: 2, of: 2, [.right]).praise(before: 1), .perfect)
        // One line was skipped.
        XCTAssertEqual(report(said: 9, of: 10, [.right]).praise(before: nil), .great)
        XCTAssertEqual(report(said: 1, of: 1, [.right, .right, .right, .wrong]).praise(before: 0.5), .better)
        XCTAssertEqual(report(said: 1, of: 1, [.right, .wrong]).praise(before: 0.5), .again)
    }

    func testAQaidaLesson() {
        let marks = QaidaBook.marks(onPage: 1).prefix(10).map(\.id)
        func attempt(right: Int, else other: QaidaItemResult = .missed, _ kind: QaidaAttempt.Kind = .full) -> QaidaAttempt {
            QaidaAttempt(kind: kind, seconds: 60, items: (0..<10).map { QaidaItemOutcome(mark: marks[$0], result: $0 < right ? .right : other, tries: 1) })
        }
        func said(_ attempts: QaidaAttempt...) -> Praise.Kind? {
            var lesson = QaidaLessonPlan(from: marks[0], to: marks[9])
            lesson.attempts = attempts
            return lesson.praise(attempts.last!)
        }
        XCTAssertEqual(said(attempt(right: 5)), .again)
        XCTAssertEqual(said(attempt(right: 7)), .passed)
        XCTAssertEqual(said(attempt(right: 5), attempt(right: 7)), .better)
        var missed = attempt(right: 10, .missed)
        missed.items.removeFirst(5)
        XCTAssertEqual(said(attempt(right: 5), missed), .perfect)
        XCTAssertNil(said(attempt(right: 0, else: .skipped)))
    }

    func testOnlyLinesThatFit() {
        let kinds: [Praise.Kind] = [.perfect, .memory, .better, .great, .hints, .streak, .passed, .again, .early]
        for kind in kinds {
            XCTAssertEqual(Praise.Place.quran.lines(kind), [1, 2, 3])
            for place in [Praise.Place.qaida, .dialogue, .arabicQuiz] { XCTAssertFalse(place.lines(kind).isEmpty) }
        }
        // "Let's go over these ayat" and "Excellent recitation".
        for place in [Praise.Place.qaida, .dialogue, .arabicQuiz] {
            XCTAssertFalse(place.lines(.again).contains(1))
            XCTAssertFalse(place.lines(.great).contains(3))
            XCTAssertFalse(place.lines(.better).contains(1))
        }
        XCTAssertEqual(Praise.Place.arabicQuiz.lines(.perfect), [3])
    }
}
