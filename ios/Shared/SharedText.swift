import Foundation

/// Words given to Daura from another app's share sheet, such as text the Camera read off a page of the Qur'an.
/// The share extension keeps them in the App Group and the app takes them from there. Nothing leaves the device.
enum SharedText {
    private static let group = "group.com.mujassir.daura"
    private static let textKey = "shared.text"
    private static let timeKey = "shared.text.time"
    /// More than a page of the Qur'an is never needed.
    private static let longest = 4000
    /// Words that were shared long ago are not shown when the app is opened for something else.
    private static let keptFor: TimeInterval = 10 * 60

    private static var defaults: UserDefaults { UserDefaults(suiteName: group) ?? .standard }

    /// The link that opens the app on what was shared.
    static let link = URL(string: "daura://shared")!
    /// The link that opens the camera on a page of the Qur'an.
    static let scanLink = URL(string: "daura://scan")!

    static func isLink(_ url: URL) -> Bool { url.scheme == "daura" && url.host() == "shared" }
    static func isScanLink(_ url: URL) -> Bool { url.scheme == "daura" && url.host() == "scan" }

    static func save(_ text: String, now: Date = Date()) {
        defaults.set(String(text.prefix(longest)), forKey: textKey)
        defaults.set(now.timeIntervalSince1970, forKey: timeKey)
    }

    /// The words that were shared, once: they are gone after this.
    static func take(now: Date = Date()) -> String? {
        let defaults = defaults
        guard let text = defaults.string(forKey: textKey) else { return nil }
        let age = now.timeIntervalSince1970 - defaults.double(forKey: timeKey)
        defaults.removeObject(forKey: textKey)
        defaults.removeObject(forKey: timeKey)
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return age <= keptFor && !trimmed.isEmpty ? trimmed : nil
    }
}
