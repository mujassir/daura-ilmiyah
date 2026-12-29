import XCTest
@testable import Daura

/// Counting tasbeeh: rounds, going on to the next dhikr, taking back, and each person's own days.
final class TasbeehTests: XCTestCase {
    private let suite = "tasbeeh.tests"
    private var defaults: UserDefaults!
    private var log: TasbeehLog!
    private let day = Date(timeIntervalSince1970: 1_798_545_600)
    private let me = TasbeehLog.myself

    override func setUp() {
        defaults = UserDefaults(suiteName: suite)
        defaults.removePersistentDomain(forName: suite)
        log = make()
    }

    override func tearDown() { defaults.removePersistentDomain(forName: suite) }

    private func make() -> TasbeehLog { TasbeehLog(defaults: defaults, timeZone: TimeZone(identifier: "UTC")!) }

    private func add(_ times: Int, by person: String? = nil, on day: Date? = nil) {
        for _ in 0..<times { log.add(by: person ?? me, on: day ?? self.day) }
    }

    private func count(_ id: String) -> Int { log.count(Dhikr.find(id), of: me, on: day) }

    func testAfterSalahGoesOnByItself() {
        add(33)
        XCTAssertEqual(log.chosen(by: me).id, "alhamdulillah")
        add(33)
        XCTAssertEqual(log.chosen(by: me).id, "allahuakbar")
        add(34)
        XCTAssertEqual(log.chosen(by: me).id, "subhanallah")
        XCTAssertEqual([count("subhanallah"), count("alhamdulillah"), count("allahuakbar")], [33, 33, 34])
        XCTAssertEqual(log.total(of: me, on: day), 100)
    }

    func testRounds() {
        let dhikr = Dhikr.find("subhanallah")
        XCTAssertEqual([0, 1, 32, 33, 34, 66].map(dhikr.inRound), [0, 1, 32, 0, 1, 0])
        XCTAssertEqual([0, 32, 33, 66].map(dhikr.rounds), [0, 0, 1, 2])
        XCTAssertEqual(Dhikr.free.inRound(250), 250)
        XCTAssertEqual(Dhikr.free.rounds(250), 0)
    }

    func testUndoGoesBackToTheFullRound() {
        add(33)
        log.undo(by: me, on: day)
        XCTAssertEqual(log.chosen(by: me).id, "subhanallah")
        XCTAssertEqual(count("subhanallah"), 32)
        XCTAssertEqual(count("alhamdulillah"), 0)
    }

    func testUndoStopsAtZero() {
        XCTAssertFalse(log.canUndo(by: me, on: day))
        log.undo(by: me, on: day)
        XCTAssertEqual(log.total(of: me, on: day), 0)
    }

    func testResetClearsOnlyTheChosenDhikr() {
        add(33)
        add(5)
        log.reset(by: me, on: day)
        XCTAssertEqual(count("alhamdulillah"), 0)
        XCTAssertEqual(count("subhanallah"), 33)
    }

    func testFreeCounterStays() {
        log.choose(.free, by: me)
        add(150)
        XCTAssertEqual(log.chosen(by: me), .free)
        XCTAssertEqual(count("free"), 150)
    }

    func testEachPersonAndDayApart() {
        add(3)
        add(2, by: "child")
        add(1, on: day.addingTimeInterval(86_400))
        XCTAssertEqual(log.total(of: me, on: day), 3)
        XCTAssertEqual(log.total(of: "child", on: day), 2)
        log.remove("child")
        XCTAssertEqual(log.total(of: "child", on: day), 0)
        XCTAssertEqual(log.total(of: me, on: day), 3)
    }

    func testKept() {
        add(34)
        let again = make()
        XCTAssertEqual(again.total(of: me, on: day), 34)
        XCTAssertEqual(again.chosen(by: me).id, "alhamdulillah")
    }
}
