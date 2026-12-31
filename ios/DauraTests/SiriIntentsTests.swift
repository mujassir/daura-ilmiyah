import XCTest
@testable import Daura

/// What Siri says about the prayer times, at a place and a time that are given.
final class SiriIntentsTests: XCTestCase {
    private let lahore = TimeZone(identifier: "Asia/Karachi")!

    private func answers(hour: Int, minute: Int = 0) -> PrayerAnswers {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = lahore
        let now = calendar.date(from: DateComponents(year: 2026, month: 3, day: 10, hour: hour, minute: minute))!
        return PrayerAnswers(latitude: 31.55, longitude: 74.34, place: "Lahore", now: now, timeZone: lahore)
    }

    func testLength() {
        XCTAssertEqual(PrayerAnswers.length(20), "1 minute")
        XCTAssertEqual(PrayerAnswers.length(59 * 60), "59 minutes")
        XCTAssertEqual(PrayerAnswers.length(60 * 60), "1 hour")
        XCTAssertEqual(PrayerAnswers.length(70 * 60), "1 hour 10 minutes")
        XCTAssertEqual(PrayerAnswers.length(2 * 3600 + 61), "2 hours 2 minutes")
    }

    func testNextPrayer() {
        let noon = answers(hour: 11)
        XCTAssertEqual(noon.next.kind, .dhuhr)
        XCTAssertTrue(noon.nextAnswer.hasPrefix("Dhuhr is at "), noon.nextAnswer)
        XCTAssertTrue(noon.nextAnswer.contains(", in 1 hour"), noon.nextAnswer)
        // After Isha the next prayer is tomorrow's Fajr.
        XCTAssertEqual(answers(hour: 23).next.kind, .fajr)
    }

    func testThePrayerOfTheHour() {
        XCTAssertEqual(answers(hour: 14).current, .dhuhr)
        XCTAssertEqual(answers(hour: 23).current, .isha)
        // Before Fajr it is still last night's Isha.
        XCTAssertEqual(answers(hour: 2).current, .isha)
        // Between sunrise and Dhuhr it is no prayer's time.
        XCTAssertNil(answers(hour: 9).current)
    }

    func testTimeOfAPrayer() {
        let morning = answers(hour: 9)
        XCTAssertTrue(morning.answer(for: .asr).contains(" and ends at "), morning.answer(for: .asr))
        XCTAssertTrue(morning.answer(for: .fajr).hasPrefix("Fajr was at "), morning.answer(for: .fajr))
        XCTAssertTrue(morning.answer(for: .fajr).contains("Tomorrow it is at "))
        // Isha's end is not said.
        XCTAssertFalse(morning.answer(for: .isha).contains("ends"))
        let afternoon = answers(hour: 14)
        XCTAssertTrue(afternoon.answer(for: .dhuhr).hasPrefix("Dhuhr started at "), afternoon.answer(for: .dhuhr))
    }

    func testTodaysTimes() {
        let answer = answers(hour: 9).todayAnswer
        XCTAssertTrue(answer.hasPrefix("Today's prayer times in Lahore: Fajr "), answer)
        XCTAssertTrue(answer.hasSuffix("Next is Dhuhr."), answer)
    }

    func testOtherNamesOfASurah() {
        XCTAssertEqual(SurahEntity.otherNames("Al-Baqarah"), ["Al Baqarah", "Baqarah", "Surah Al Baqarah", "Surah Baqarah"])
        XCTAssertEqual(SurahEntity.otherNames("Ya-Sin"), ["Ya Sin", "YaSin", "Surah Ya Sin", "Surah YaSin"])
        XCTAssertEqual(SurahEntity.otherNames("Yusuf"), ["Surah Yusuf"])
    }

    func testWhatSiriMayHearForASurah() {
        let mulk = SurahEntity.synonyms(67, "Al-Mulk", meaning: "The Sovereignty")
        for name in ["Surah 67", "Mulk", "Surah Mulk", "Tabarak", "Surah Tabarak", "The Sovereignty"] { XCTAssertTrue(mulk.contains(name), name) }
        XCTAssertEqual(Set(mulk).count, mulk.count)
        XCTAssertFalse(mulk.contains("Al-Mulk"))
    }

    /// iOS takes ten, and leaves out the rest without a word.
    func testNoMoreShortcutsThanIOSTakes() {
        XCTAssertLessThanOrEqual(DauraShortcuts.appShortcuts.count, 10)
    }
}
