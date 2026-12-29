import XCTest
@testable import Daura

/// The quiz demo: three questions on the device alone, in the times of a round.
final class QuizDemoTests: XCTestCase {
    func testQuestions() {
        XCTAssertEqual(QuizDemo.items.count, 3)
        XCTAssertEqual(QuizDemo.answer, 20_000)
        for item in QuizDemo.items {
            XCTAssertEqual(item.options.map(\.id), ["a", "b", "c", "d"])
            XCTAssertTrue(item.options.contains { $0.id == item.correct })
            for text in [item.text] + item.options.map(\.text) {
                XCTAssertFalse(text.en.isEmpty || text.ur.isEmpty || text.roman.isEmpty)
            }
        }
        XCTAssertEqual(QuizDemo.items.map { item in item.options.first { $0.id == item.correct }?.text.en }, ["Five", "Fajr", "Three"])
    }

    func testAWholeDemo() {
        var demo = QuizDemo(now: 1000)
        XCTAssertEqual(demo.play.phase, .waiting)
        XCTAssertEqual(demo.wakes, 6000)
        demo.tap("c", now: 5999) // nothing is open yet
        XCTAssertEqual(demo.play.phase, .waiting)

        demo.pass(now: 6000)
        XCTAssertEqual(demo.play.phase, .question)
        XCTAssertEqual(demo.play.question?.index, 0)
        XCTAssertEqual(demo.play.question?.total, 3)
        XCTAssertEqual(demo.play.question?.closesAt, 26_000)
        demo.tap("c", now: 7000)
        demo.tap("a", now: 7001) // the first tap is final
        XCTAssertEqual(demo.play.choice, "c")
        XCTAssertEqual(demo.play.answer, .sent)
        // Answered early, the question still stays for its whole time.
        demo.pass(now: 25_999)
        XCTAssertEqual(demo.play.phase, .question)
        demo.pass(now: 26_000)
        XCTAssertEqual(demo.play.phase, .closed)
        XCTAssertEqual(demo.play.lines(now: 26_100), ["Answer sent", "Next question"])

        demo.pass(now: 28_000)
        XCTAssertEqual(demo.play.question?.index, 1)
        XCTAssertNil(demo.play.choice)
        demo.tap("a", now: 48_000) // too late
        XCTAssertEqual(demo.play.phase, .closed)
        XCTAssertEqual(demo.play.lines(now: 48_000), ["Time is up", "Next question"])

        demo.pass(now: 50_000)
        demo.tap("a", now: 50_001)
        demo.pass(now: 70_000)
        XCTAssertEqual(demo.play.lines(now: 70_000), ["Answer sent", "Working out the results…"])
        XCTAssertFalse(demo.play.isOver)
        demo.pass(now: 72_000)
        XCTAssertEqual(demo.play.phase, .finished)
        XCTAssertNil(demo.wakes)

        let results = demo.results
        XCTAssertEqual(results.review.map(\.yourChoice), ["c", nil, "a"])
        XCTAssertEqual(results.me?.right, 1)
        XCTAssertEqual(results.me?.total, 3)
        XCTAssertEqual(results.missed, 1)
        XCTAssertEqual(results.wrong, 1)
        XCTAssertTrue(results.winners.isEmpty)
        XCTAssertNil(results.place)
    }

    /// The app was away for the whole of it.
    func testCatchesUp() {
        var demo = QuizDemo(now: 0)
        demo.pass(now: 3_600_000)
        XCTAssertEqual(demo.play.phase, .finished)
        XCTAssertEqual(demo.results.missed, 3)
        XCTAssertEqual(demo.results.me?.right, 0)
    }
}
