import XCTest
@testable import Daura

final class RateAppTests: XCTestCase {
    private let suite = "RateAppTests"
    private lazy var defaults = UserDefaults(suiteName: suite)!
    private let calendar: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Asia/Karachi")!
        return calendar
    }()

    override func setUp() { defaults.removePersistentDomain(forName: suite) }
    override func tearDown() { defaults.removePersistentDomain(forName: suite) }

    private var isShown: Bool { RateApp.isShown(defaults.string(forKey: RateApp.daysKey) ?? "") }

    private func use(_ month: Int, _ day: Int, hour: Int = 12) {
        RateApp.used(calendar.date(from: DateComponents(year: 2027, month: month, day: day, hour: hour))!, calendar: calendar, defaults: defaults)
    }

    func testShownFromTheThirdDayNotInARow() {
        XCTAssertFalse(isShown)
        use(1, 1)
        use(1, 2)
        XCTAssertFalse(isShown)
        use(2, 10)
        XCTAssertTrue(isShown)
        use(2, 11)
        XCTAssertTrue(isShown)
    }

    func testADayCountsOnce() {
        for hour in [0, 9, 23] { use(1, 1, hour: hour) }
        use(1, 2)
        use(1, 1) // the clock went back
        XCTAssertFalse(isShown)
    }

    func testItOpensTheReviewPage() {
        XCTAssertEqual(RateApp.page.absoluteString, "https://apps.apple.com/app/id6849989169?action=write-review")
    }
}
