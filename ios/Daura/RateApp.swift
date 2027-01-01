import Foundation

/// "Rate Daura" in Settings, from the third day on which the app was used. The days are kept on this device only.
enum RateApp {
    static let daysKey = "rate.days"
    private static let enough = 3

    /// The page for writing a review, not Apple's own prompt: that one may show nothing when it is tapped.
    static let page = URL(string: "https://apps.apple.com/app/id6849989169?action=write-review")!

    /// `days`: what is kept under `daysKey`, such as "2027-01-01,2027-01-03".
    static func isShown(_ days: String) -> Bool { list(days).count >= enough }

    /// The app was opened or came back.
    static func used(_ now: Date = .now, calendar: Calendar = Calendar(identifier: .gregorian), defaults: UserDefaults = .standard) {
        let kept = defaults.string(forKey: daysKey) ?? ""
        let parts = calendar.dateComponents([.year, .month, .day], from: now)
        let day = String(format: "%04d-%02d-%02d", parts.year ?? 0, parts.month ?? 0, parts.day ?? 0)
        guard !isShown(kept), !list(kept).contains(day) else { return }
        defaults.set((list(kept) + [day]).joined(separator: ","), forKey: daysKey)
    }

    private static func list(_ days: String) -> [String] { days.split(separator: ",").map(String.init) }
}
