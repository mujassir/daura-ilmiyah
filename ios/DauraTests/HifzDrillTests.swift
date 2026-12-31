import XCTest
@testable import Daura

/// Hifz by ear: which ayah comes when, and how long the silences are.
final class HifzDrillTests: XCTestCase {
    private func steps(_ plan: inout HifzDrillPlan, _ count: Int) -> [String] {
        (0..<count).map { _ in
            defer { plan.advance() }
            return "\(plan.verse)\(plan.silent ? "-" : "+")\(plan.round)"
        }
    }

    func testEachAyahThreeTimesThenTheNextAndAroundAgain() throws {
        var plan = try XCTUnwrap(HifzDrillPlan(verses: [10, 12]))
        XCTAssertEqual(steps(&plan, 13), ["10+1", "10-1", "10+2", "10-2", "10+3", "10-3", "12+1", "12-1", "12+2", "12-2", "12+3", "12-3", "10+1"])
    }

    func testNothingToRecite() {
        XCTAssertNil(HifzDrillPlan(verses: []))
    }

    func testNext() throws {
        var plan = try XCTUnwrap(HifzDrillPlan(verses: [10, 12]))
        _ = steps(&plan, 3) // in the silence after the second time
        plan.next()
        XCTAssertEqual([plan.verse, plan.round], [12, 1])
        XCTAssertFalse(plan.silent)
        plan.next()
        XCTAssertEqual(plan.verse, 10)
    }

    func testPrevious() throws {
        var plan = try XCTUnwrap(HifzDrillPlan(verses: [10, 12, 15]))
        plan.next()
        plan.previous(playedFor: 5) // well into it: from its start
        XCTAssertEqual(plan.verse, 12)
        plan.advance()
        plan.previous(playedFor: 0) // in its silence: the same
        XCTAssertEqual([plan.verse, plan.round], [12, 1])
        XCTAssertFalse(plan.silent)
        plan.previous(playedFor: 1) // only just begun: the one before
        XCTAssertEqual(plan.verse, 10)
        plan.previous(playedFor: 1)
        XCTAssertEqual(plan.verse, 15)
    }

    func testOneAyahStaysInItself() throws {
        var plan = try XCTUnwrap(HifzDrillPlan(verses: [7]))
        plan.next()
        plan.previous(playedFor: 0)
        XCTAssertEqual(steps(&plan, 7).last, "7+1")
    }

    func testSilence() {
        XCTAssertEqual(HifzDrillPlan.silence(after: 1), 4)
        XCTAssertEqual(HifzDrillPlan.silence(after: 10), 12, accuracy: 0.001)
    }

    func testTickedAyat() {
        XCTAssertEqual(HifzDrillPlan.ayat(ticked: "", of: 3), [1, 2, 3])
        XCTAssertEqual(HifzDrillPlan.ayat(ticked: "5,2,9", of: 6), [2, 5])
        XCTAssertEqual(HifzDrillPlan.ayat(ticked: "9", of: 6), Array(1...6))
    }

    func testSilentSound() {
        let sound = SilentSound.wav(seconds: 4)
        XCTAssertEqual(sound.count, 44 + 4 * 8000 * 2)
        XCTAssertEqual(String(decoding: sound.prefix(4), as: UTF8.self), "RIFF")
        XCTAssertTrue(sound.dropFirst(44).allSatisfy { $0 == 0 })
    }
}
