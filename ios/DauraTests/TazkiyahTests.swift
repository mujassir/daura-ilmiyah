import XCTest
@testable import Daura

final class TazkiyahTests: XCTestCase {
    private let book = TazkiyahBook.shared
    private let day = "2026-12-29"

    // What comes with the app

    func testEveryEntryIsWholeAndPointsToWhatExists() {
        XCTAssertEqual(book.entries.count, 40)
        XCTAssertEqual(Set(book.entries.map(\.id)).count, 40)
        for entry in book.entries {
            XCTAssertNotNil(book.level(entry), entry.id)
            XCTAssertTrue(book.categories.contains { $0.id == entry.category }, entry.id)
            XCTAssertFalse(entry.quran.isEmpty, entry.id)
            XCTAssertTrue(!entry.hadith.isEmpty || entry.hadithNote != nil, entry.id)
            XCTAssertTrue(entry.habits.allSatisfy { book.habit($0) != nil }, entry.id)
            for text in [entry.title, entry.ruling, entry.question, entry.answer] {
                XCTAssertFalse(text.en.isEmpty || text.ur.isEmpty || text.ro.isEmpty, entry.id)
            }
            for passage in entry.quran { XCTAssertTrue((1...114).contains(passage.surah) && passage.from >= 1 && passage.from <= passage.to, entry.id) }
        }
        XCTAssertTrue(book.categories.allSatisfy { !book.find("", category: $0.id).isEmpty })
        XCTAssertTrue(book.supportFor.allSatisfy { book.entry($0) != nil })
    }

    func testNobodyIsAskedAboutTheirFaithOrTheirLife() {
        for entry in book.entries where ["creed", "permitted"].contains(entry.level) || book.supportFor.contains(entry.id) {
            XCTAssertFalse(entry.assess, entry.id)
        }
        XCTAssertFalse(book.assessed.isEmpty)
    }

    func testRightsAreOnlyAStepWhereThereMayBeSome() {
        XCTAssertTrue(book.steps(for: book.entry("TZ-012")!).contains { $0.id == "restore" })
        XCTAssertFalse(book.steps(for: book.entry("TZ-025")!).contains { $0.id == "restore" })
    }

    func testFindsInEveryLanguage() {
        XCTAssertEqual(book.find("backbiting").first?.id, "TZ-012")
        XCTAssertTrue(book.find("GHEEBAT").contains { $0.id == "TZ-012" })
        XCTAssertTrue(book.find("غیبت").contains { $0.id == "TZ-012" })
        XCTAssertTrue(book.find("الغيبة").contains { $0.id == "TZ-012" })
        XCTAssertTrue(book.find("Allah's mercy").contains { $0.id == "TZ-030" })
        XCTAssertTrue(book.find("backbiting", category: "wealth").isEmpty)
        XCTAssertTrue(book.find("", level: "permitted").map(\.id) == ["TZ-003"])
        XCTAssertTrue(book.find("zzzz").isEmpty)
    }

    // What a person writes

    func testDays() {
        XCTAssertEqual(TazkiyahDay.add(3, to: day), "2027-01-01")
        XCTAssertEqual(TazkiyahDay.add(-1, to: "2028-03-01"), "2028-02-29")
        let karachi = TimeZone(identifier: "Asia/Karachi")!, london = TimeZone(identifier: "Europe/London")!
        let late = Date(timeIntervalSince1970: 1_798_574_400) // 29 December 2026, 20:00 UTC
        XCTAssertEqual(TazkiyahDay.of(late, in: karachi), "2026-12-30")
        XCTAssertEqual(TazkiyahDay.of(late, in: london), "2026-12-29")
    }

    func testMarksCanBeTakenBackAndAreCounted() {
        var record = TazkiyahRecord()
        record.mark(.kept, for: "TZ-012", on: day)
        XCTAssertTrue(record.isEmpty, "Nothing is kept without a plan")
        record.plans["TZ-012"] = .init(started: day)
        record.mark(.kept, for: "TZ-012", on: day)
        record.mark(.slipped, for: "TZ-012", on: TazkiyahDay.add(-6, to: day))
        record.mark(.kept, for: "TZ-012", on: TazkiyahDay.add(-7, to: day))
        XCTAssertEqual(record.plans["TZ-012"]?.count(.kept, last: 7, today: day), 1)
        XCTAssertEqual(record.plans["TZ-012"]?.count(.slipped, last: 7, today: day), 1)
        record.mark(.kept, for: "TZ-012", on: day)
        XCTAssertNil(record.plans["TZ-012"]?.days[day])
    }

    func testDuePlansComeFirstAndLookingAgainSetsTheNextDay() {
        var record = TazkiyahRecord()
        record.plans["TZ-012"] = .init(started: day)
        record.plans["TZ-014"] = .init(started: "2026-12-01", review: "2026-12-28")
        record.plans["TZ-019"] = .init(started: "2026-12-20", review: "2027-01-05")
        XCTAssertEqual(record.working(in: book, today: day).map(\.id), ["TZ-014", "TZ-012", "TZ-019"])
        XCTAssertEqual(record.nextReview(from: day), "2027-01-05")
        record.look(at: "TZ-014", on: day, next: "2026-12-30")
        XCTAssertEqual(record.plans["TZ-014"]?.reviewed, [day])
        XCTAssertEqual(record.nextReview(from: day), "2026-12-30")
        XCTAssertFalse(record.plans["TZ-014"]!.isDue(on: day))
    }

    func testEmptyThingsAreNotKept() {
        var record = TazkiyahRecord()
        record.toggle(habit: "quran", on: day)
        record.toggle(habit: "quran", on: day)
        record.write("Prayed on time", for: "well", on: day)
        record.write("  \n", for: "well", on: day)
        XCTAssertTrue(record.isEmpty)
        var plan = TazkiyahRecord.Plan(started: day)
        plan.toggle(step: "stop")
        plan.toggle(step: "regret")
        plan.toggle(step: "stop")
        XCTAssertEqual(plan.steps, ["regret"])
    }

    func testGoesOnWithTheFirstUnansweredQuestion() {
        var record = TazkiyahRecord()
        XCTAssertEqual(record.next(in: book)?.id, book.assessed[0].id)
        record.answers[book.assessed[0].id] = .skip
        XCTAssertEqual(record.next(in: book)?.id, book.assessed[1].id)
        XCTAssertEqual(record.answered(in: book), 1)
    }

    func testTheExportHoldsWhatWasWritten() {
        var record = TazkiyahRecord()
        record.answers["TZ-012"] = .applies
        record.plans["TZ-012"] = .init(started: day, steps: ["stop"], right: .yes, note: "Leave the group chat", habit: "good-word", review: "2027-01-05")
        record.write("I was patient", for: "well", on: day)
        record.toggle(habit: "quran", on: day)
        let text = record.exported(from: book)
        for part in ["Backbiting", "Applies to me", "Stop the sin", "Leave the group chat", "2027-01-05", "I was patient", "Read some Qur’an"] { XCTAssertTrue(text.contains(part), part) }
    }

    @MainActor func testTheFileIsKeptReadAndDeleted() throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let file = folder.appendingPathComponent("record.json")
        let store = TazkiyahStore(file: file)
        store.change { $0.answers["TZ-012"] = .applies }
        XCTAssertTrue(store.record.isEmpty, "Nothing changes before the file was read")
        store.open()
        store.change { $0.answers["TZ-012"] = .applies }
        let again = TazkiyahStore(file: file)
        again.open()
        XCTAssertEqual(again.record, store.record)
        XCTAssertEqual(try folder.resourceValues(forKeys: [.isExcludedFromBackupKey]).isExcludedFromBackup, true)
        again.deleteAll()
        XCTAssertFalse(FileManager.default.fileExists(atPath: file.path))
        XCTAssertTrue(again.record.isEmpty)
    }

    @MainActor func testAFileThatCannotBeReadIsNeverWrittenOver() throws {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: file) }
        try Data("not json".utf8).write(to: file)
        let store = TazkiyahStore(file: file)
        store.open()
        XCTAssertFalse(store.isOpen)
        XCTAssertNotNil(store.problem)
        store.change { $0.answers["TZ-012"] = .no }
        XCTAssertEqual(try Data(contentsOf: file), Data("not json".utf8))
    }

    // The reminders

    func testRemindersSayNothingAboutWhatTheyAreFor() {
        let text = (TazkiyahReminder.title + " " + TazkiyahReminder.body).lowercased()
        for word in ["sin", "tazkiyah", "repent", "tawbah"] { XCTAssertFalse(text.split { !$0.isLetter }.contains(Substring(word)), word) }
    }

    func testReminderTimes() {
        XCTAssertNil(TazkiyahReminder.regularTime(.init()))
        XCTAssertEqual(TazkiyahReminder.regularTime(.init(often: .daily, time: 21 * 60 + 5)), DateComponents(hour: 21, minute: 5))
        XCTAssertEqual(TazkiyahReminder.regularTime(.init(often: .weekly, time: 8 * 60))?.weekday, 6)
        var record = TazkiyahRecord()
        let noon = TazkiyahDay.date(day)!, late = noon.addingTimeInterval(10 * 3600)
        XCTAssertNil(TazkiyahReminder.reviewTime(record, .init(), now: noon))
        record.plans["TZ-012"] = .init(started: day, review: "2027-01-05")
        let time = TazkiyahReminder.reviewTime(record, .init(), now: noon)
        XCTAssertEqual([time?.year, time?.month, time?.day, time?.hour], [2027, 1, 5, 21])
        // Today's still comes, until its time has passed.
        record.plans["TZ-014"] = .init(started: day, review: day)
        XCTAssertEqual(TazkiyahReminder.reviewTime(record, .init(), now: noon)?.day, 29)
        XCTAssertEqual(TazkiyahReminder.reviewTime(record, .init(), now: late)?.day, 5)
    }

    /// A review day rings once and iOS plans nothing while Daura is closed, so the days of later plans wait too.
    func testLaterPlansWaitToo() {
        var record = TazkiyahRecord()
        let noon = TazkiyahDay.date(day)!
        for (id, review) in [("TZ-012", "2027-01-10"), ("TZ-014", "2027-01-05"), ("TZ-015", "2027-01-05"), ("TZ-016", "2027-02-01"), ("TZ-017", "2027-03-01"), ("TZ-018", "2020-01-01")] {
            record.plans[id] = .init(started: day, review: review)
        }
        // The soonest first, a day shared by two plans once, a past day never, and no more than there is room for.
        let times = TazkiyahReminder.reviewTimes(record, .init(), now: noon)
        XCTAssertEqual(times.map { [$0.month, $0.day] }, [[1, 5], [1, 10], [2, 1]])
        XCTAssertEqual(times.count, TazkiyahReminder.reviews)
        XCTAssertEqual(TazkiyahReminder.most, 1 + TazkiyahReminder.reviews)
        XCTAssertLessThanOrEqual(SalahAlertPlan.most + QuizReminder.most + TazkiyahReminder.most, 63)
    }
}
