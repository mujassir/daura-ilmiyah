import ReciteEngine
import XCTest
@testable import Daura

/// The order of the Hifz drill of the car, and the length of its silences.
final class HifzDrillTests: XCTestCase {
    /// "3r1" is the reciter's first time at ayah 3, "3t1" the turn after it.
    private func steps(_ plan: inout HifzDrillPlan, _ count: Int) -> [String] {
        (0..<count).map { _ in
            defer { plan.advance() }
            return "\(plan.ayah)\(plan.isTurn ? "t" : "r")\(plan.round)"
        }
    }

    func testEachAyahThreeTimesThenTheNextAndBackToTheFirst() {
        var plan = HifzDrillPlan(surah: 67, count: 30, chosen: [5, 3])
        XCTAssertEqual(steps(&plan, 13), ["3r1", "3t1", "3r2", "3t2", "3r3", "3t3", "5r1", "5t1", "5r2", "5t2", "5r3", "5t3", "3r1"])
    }

    func testAllAyatWhenNoneIsTicked() {
        XCTAssertEqual(HifzDrillPlan(surah: 108, count: 3).ayat, [1, 2, 3])
        // Ayat the surah does not have are left out.
        XCTAssertEqual(HifzDrillPlan(surah: 108, count: 3, chosen: [0, 2, 9]).ayat, [2])
        XCTAssertEqual(HifzDrillPlan(surah: 108, count: 3, chosen: [9]).ayat, [1, 2, 3])
    }

    func testOneAyahGoesOnByItself() {
        var plan = HifzDrillPlan(surah: 2, count: 286, chosen: [255])
        XCTAssertEqual(steps(&plan, 7).last, "255r1")
    }

    func testNextAndPrevious() {
        var plan = HifzDrillPlan(surah: 108, count: 3)
        plan.previous()
        XCTAssertEqual(plan.ayah, 1)
        plan.next()
        // In the silence too, the ayah starts from its first time.
        for _ in 0..<3 { plan.advance() }
        XCTAssertTrue(plan.isTurn)
        plan.next()
        XCTAssertEqual([plan.ayah, plan.round], [3, 1])
        XCTAssertFalse(plan.isTurn)
        plan.next()
        XCTAssertEqual(plan.ayah, 1)
        plan.next()
        plan.advance()
        plan.previous()
        XCTAssertEqual(plan.ayah, 1)
        XCTAssertFalse(plan.isTurn)
    }

    func testGoesOnWhereItStopped() {
        var plan = HifzDrillPlan(surah: 67, count: 30, chosen: [3, 4, 5])
        plan.next()
        XCTAssertEqual(HifzDrillPlan(surah: 67, count: 30, chosen: [3, 4, 5], kept: plan.kept).ayah, 4)
        // Other ayat, another surah, or nothing that can be read: from the first.
        XCTAssertEqual(HifzDrillPlan(surah: 67, count: 30, chosen: [3, 4], kept: plan.kept).ayah, 3)
        XCTAssertEqual(HifzDrillPlan(surah: 36, count: 83, chosen: [3, 4, 5], kept: plan.kept).ayah, 3)
        XCTAssertEqual(HifzDrillPlan(surah: 67, count: 30, chosen: [3, 4, 5], kept: "x").ayah, 3)
    }

    func testSilence() {
        XCTAssertEqual(HifzDrillPlan.silence(after: 10), 12, accuracy: 0.001)
        XCTAssertEqual(HifzDrillPlan.silence(after: 1), 4)
        // The silent sound is long enough for a very long ayah, recited slowly.
        XCTAssertNotNil(Bundle.main.url(forResource: "hifz-silence", withExtension: "m4a"))
    }

    func testWhatTheCarShows() {
        var plan = HifzDrillPlan(surah: 67, count: 30, chosen: [5])
        XCTAssertEqual(plan.title(surahName: "Al-Mulk"), "Hifz · Al-Mulk · Ayah 5")
        XCTAssertEqual(plan.subtitle(reciter: "Hani ar-Rifai"), "Hani ar-Rifai")
        for _ in 0..<3 { plan.advance() }
        XCTAssertEqual(plan.subtitle(reciter: "Hani ar-Rifai"), "Your turn · 2 of 3")
        XCTAssertEqual(plan.subtitle(reciter: "Hani ar-Rifai", listening: true), "Your turn · 2 of 3 · Listening")
    }

    /// A car that shows few rows gets the surahs in parts, with none left out.
    func testListsOfTheCarFitItsLimit() {
        XCTAssertEqual(CarScene.parts(of: 114, limit: 500), [0..<114])
        let parts = CarScene.parts(of: 114, limit: 12)
        XCTAssertEqual(parts.count, 10)
        XCTAssertEqual(parts.flatMap { Array($0) }, Array(0..<114))
        XCTAssertTrue(parts.allSatisfy { $0.count <= 12 })
    }

    func testAsManyTurnsAsChosen() {
        var plan = HifzDrillPlan(surah: 108, count: 3, times: 2)
        XCTAssertEqual(steps(&plan, 5), ["1r1", "1t1", "1r2", "1t2", "2r1"])
        XCTAssertEqual(HifzDrillPlan(surah: 108, count: 3, times: 0).times, 1)
    }

    /// Every turn is kept by itself, also the next time round at the same ayah, and one that was paused goes on.
    @MainActor func testTheRecordOfTheTurns() throws {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".json")
        defer { try? FileManager.default.removeItem(at: file) }
        let log = HifzDrillLog(file: file)
        var plan = HifzDrillPlan(surah: 108, count: 3, chosen: [1], times: 1)
        log.begin(plan)
        XCTAssertTrue(log.records.isEmpty) // nothing was heard yet
        plan.advance()
        log.nextTurn()
        log.heard([0: .ok, 1: .maybe], of: 3, in: plan)
        log.heard([2: .likely], of: 3, in: plan)
        log.nextTurn()
        log.heard([0: .ok], of: 3, in: plan)
        let record = try XCTUnwrap(log.records.first)
        XCTAssertEqual(record.turns.map { $0.marks }, [[0: .ok, 1: .maybe, 2: .likely], [0: .ok]])
        XCTAssertEqual(record.score, 2.5 / 4, accuracy: 0.001)
        // Another drill is another record, and both are there the next time.
        log.begin(plan)
        log.heard([0: .ok], of: 3, in: plan)
        XCTAssertEqual(HifzDrillLog(file: file).records, log.records)
        XCTAssertEqual(log.records.count, 2)
        log.delete(record.id)
        XCTAssertEqual(HifzDrillLog(file: file).records.count, 1)
    }
}
