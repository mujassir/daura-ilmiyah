import XCTest
@testable import Daura

/// Ticking tasbeeh: after each salah and once a day, each person's own days, and the counts from before there were ticks.
final class TasbeehTests: XCTestCase {
    private let suite = "tasbeeh.tests"
    private var defaults: UserDefaults!
    private var log: TasbeehLog!
    private let day = Date(timeIntervalSince1970: 1_798_545_600) // 2026-12-29
    private let me = TasbeehLog.myself
    private let istighfar = Dhikr.all.first { $0.id == "istighfar" }!

    override func setUp() {
        defaults = UserDefaults(suiteName: suite)
        defaults.removePersistentDomain(forName: suite)
        log = make()
    }

    override func tearDown() { defaults.removePersistentDomain(forName: suite) }

    private func make() -> TasbeehLog { TasbeehLog(defaults: defaults, timeZone: TimeZone(identifier: "UTC")!) }

    func testTheDhikr() {
        XCTAssertEqual(Dhikr.afterSalah.map(\.target), [33, 33, 34])
        XCTAssertEqual(Dhikr.daily.map(\.id), ["bihamdihi", "istighfar", "tahlil"])
        XCTAssertEqual(Dhikr.daily.map(\.target), [100, 100, 100])
        XCTAssertEqual(Dhikr.daily[2].opening, "لَا إِلَهَ إِلَّا اللَّهُ")
        XCTAssertEqual(istighfar.opening, istighfar.arabic)
    }

    func testTickAndTakeBack() {
        log.toggle(.salah(.fajr), by: me, on: day)
        log.toggle(.salah(.isha), by: me, on: day)
        log.toggle(.dhikr(istighfar), by: me, on: day)
        XCTAssertTrue(log.isTicked(.salah(.fajr), by: me, on: day))
        XCTAssertFalse(log.isTicked(.salah(.asr), by: me, on: day))
        XCTAssertEqual(log.salahCount(by: me, on: day), 2)
        XCTAssertEqual(log.dailyCount(by: me, on: day), 1)
        log.toggle(.salah(.fajr), by: me, on: day)
        XCTAssertFalse(log.isTicked(.salah(.fajr), by: me, on: day))
        XCTAssertEqual(log.salahCount(by: me, on: day), 1)
    }

    func testAzkar() {
        log.toggle(.azkar(.evening, "protection"), by: me, on: day)
        log.toggle(.azkar(.evening, "evening"), by: me, on: day)
        XCTAssertTrue(log.isTicked(.azkar(.evening, "protection"), by: me, on: day))
        XCTAssertFalse(log.isTicked(.azkar(.morning, "protection"), by: me, on: day))
        XCTAssertEqual(log.azkarCount(.evening, by: me, on: day), 2)
        XCTAssertEqual(log.azkarCount(.morning, by: me, on: day), 0)
        // They are not counted with the others.
        XCTAssertEqual(log.salahCount(by: me, on: day) + log.dailyCount(by: me, on: day), 0)
        // Every dua of the set is in one of the two lists, and no other.
        XCTAssertEqual(Set(Azkar.allCases.flatMap(\.duas)), Set(DuaLibrary.duas.duas(in: Azkar.set).map(\.id)))
    }

    func testAddingAndRemovingDuas() {
        log.toggle(.azkar(.morning, "protection"), by: me, on: day)
        log.choose("protection", in: .morning, isIn: false, by: me)
        log.choose("waking", in: .morning, isIn: true, by: me)
        XCTAssertEqual(Set(make().duas(.morning, of: me)), Set(Azkar.morning.duas).subtracting(["protection"]).union(["waking"]))
        XCTAssertEqual(log.duas(.evening, of: me), Azkar.evening.duas)
        XCTAssertEqual(log.duas(.morning, of: "child"), Azkar.morning.duas)
        // A tick counts only while its dua is in the list.
        XCTAssertEqual(log.azkarCount(.morning, by: me, on: day), 0)
        log.choose("protection", in: .morning, isIn: true, by: me)
        XCTAssertEqual(log.azkarCount(.morning, by: me, on: day), 1)
        // Every one can be removed, and the app's own list comes back.
        for dua in log.duas(.morning, of: me) { log.choose(dua, in: .morning, isIn: false, by: me) }
        XCTAssertEqual(make().duas(.morning, of: me), [])
        log.resetDuas(.morning, of: me)
        XCTAssertEqual(make().duas(.morning, of: me), Azkar.morning.duas)
        log.choose("waking", in: .evening, isIn: true, by: "child")
        log.remove("child")
        XCTAssertEqual(make().duas(.evening, of: "child"), Azkar.evening.duas)
    }

    func testShortestDuaFirst() {
        XCTAssertEqual(DuaLibrary.duas.shortestFirst(Azkar.morning.duas).map(\.id),
                       ["hundred-tasbih", "morning", "as-many-as-creation", "protection", "health", "best-forgiveness", "day-begins"])
    }

    func testEachPersonAndDayApart() {
        let next = day.addingTimeInterval(86_400)
        log.toggle(.salah(.fajr), by: me, on: day)
        log.toggle(.salah(.asr), by: "child", on: day)
        XCTAssertFalse(log.isTicked(.salah(.asr), by: me, on: day))
        XCTAssertEqual(log.salahCount(by: me, on: next), 0)
        log.remove("child")
        XCTAssertEqual(log.salahCount(by: "child", on: day), 0)
        XCTAssertEqual(log.salahCount(by: me, on: day), 1)
    }

    func testKept() {
        log.toggle(.salah(.maghrib), by: me, on: day)
        XCTAssertTrue(make().isTicked(.salah(.maghrib), by: me, on: day))
    }

    func testFullCountsBecomeTicksOnce() {
        defaults.removePersistentDomain(forName: suite)
        defaults.set([me: ["2026-12-29": ["subhanallah": 33, "istighfar": 100, "tahlil": 99, "free": 500]],
                      "child": ["2026-12-29": ["bihamdihi": 210]]], forKey: "tasbeeh.log")
        log = make()
        XCTAssertTrue(log.isTicked(.dhikr(istighfar), by: me, on: day))
        XCTAssertEqual(log.dailyCount(by: me, on: day), 1)
        XCTAssertEqual(log.salahCount(by: me, on: day), 0)
        XCTAssertEqual(log.dailyCount(by: "child", on: day), 1)
        // A tick taken back stays off, though the old count is still there.
        log.toggle(.dhikr(istighfar), by: me, on: day)
        XCTAssertFalse(make().isTicked(.dhikr(istighfar), by: me, on: day))
        log.remove("child")
        XCTAssertNil(defaults.dictionary(forKey: "tasbeeh.log")?["child"])
    }
}
