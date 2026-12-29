import LocalAuthentication
import SwiftUI
import UserNotifications

/// What a person wrote in Self Tazkiyah. One file on this device: encrypted by iOS while the device is locked, left out of the
/// backup, and never sent anywhere, the family's sync included. It belongs to Myself; a child's profile or device never opens it.
@MainActor @Observable
final class TazkiyahStore {
    static let shared = TazkiyahStore()

    private(set) var record = TazkiyahRecord()
    /// Whether the file was read. Until then nothing is saved, so that what is in it is never lost.
    private(set) var isOpen = false
    private(set) var problem: String?
    /// Opened with Face ID, until the app leaves the screen.
    var isUnlocked = false

    static let lockKey = "tazkiyah.lock"

    @ObservationIgnored private let file: URL

    init(file: URL? = nil) {
        self.file = file ?? FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("Tazkiyah", isDirectory: true).appendingPathComponent("record.json")
    }

    /// Reads the file. Safe to call again and again.
    func open() {
        guard !isOpen else { return }
        problem = nil
        guard FileManager.default.fileExists(atPath: file.path) else { return isOpen = true }
        guard let data = try? Data(contentsOf: file) else {
            problem = "Your notes could not be read. Unlock your \(Device.name) and try again."
            return
        }
        if let kept = try? JSONDecoder().decode(TazkiyahRecord.self, from: data) {
            record = kept
            isOpen = true
        } else {
            // Never written over.
            problem = "Your notes could not be read. They are still on this \(Device.name)."
        }
    }

    func change(_ edit: (inout TazkiyahRecord) -> Void) {
        guard isOpen else { return }
        let reviews = TazkiyahReminder.reviewDays(record, from: TazkiyahDay.of(.now))
        edit(&record)
        save()
        if TazkiyahReminder.reviewDays(record, from: TazkiyahDay.of(.now)) != reviews { Task { await TazkiyahReminder.renew(record) } }
    }

    private func save() {
        do {
            try Download.makeFolder(file.deletingLastPathComponent()) // left out of the backup
            let encoder = JSONEncoder()
            encoder.outputFormatting = [.sortedKeys]
            try encoder.encode(record).write(to: file, options: [.atomic, .completeFileProtection])
            problem = nil
        } catch {
            problem = "Your last change could not be saved. Check that your \(Device.name) has free space."
        }
    }

    /// Everything goes, also a file that could not be read, and the reminders with it.
    func deleteAll() {
        do {
            if FileManager.default.fileExists(atPath: file.path) { try FileManager.default.removeItem(at: file) }
        } catch {
            problem = "Your notes could not be deleted. Please try again."
            return
        }
        (record, isOpen, problem) = (TazkiyahRecord(), true, nil)
        TazkiyahReminder.choice = .init()
        Task { await TazkiyahReminder.renew(record) }
    }

    func unlock() async -> Bool {
        let context = LAContext()
        // Without a passcode there is nothing to ask for.
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: nil) else { isUnlocked = true; return true }
        let passed = (try? await context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: "Open your private notes.")) ?? false
        if passed { isUnlocked = true }
        return passed
    }
}

/// The reminders: one that comes back each day or week, and one for the next thing to look at again. Neither says what it is about.
enum TazkiyahReminder {
    enum Often: String, CaseIterable, Identifiable {
        case off, daily, weekly
        var id: String { rawValue }
        var title: String {
            switch self {
            case .off: "Off"
            case .daily: "Every day"
            case .weekly: "Every Friday"
            }
        }
    }
    struct Choice: Equatable {
        var often = Often.off
        /// Minutes after midnight.
        var time = 21 * 60
    }

    /// How many review days wait at once. Each rings once, so a later plan's day must already wait when an earlier one rings:
    /// iOS does not let Daura plan the next while it is closed.
    static let reviews = 3
    /// `SalahAlertPlan.most` leaves room for these: the regular one and the review days.
    static let most = 1 + reviews
    static let title = "Daura"
    static let body = "Time for your review."
    private static let regular = "tazkiyah-regular", review = "tazkiyah-review"
    /// The first keeps the name it had when there was only one, so that one is taken away too.
    private static let reviewIDs = (0..<reviews).map { $0 == 0 ? review : "\(review)-\($0 + 1)" }
    private static let oftenKey = "tazkiyah.reminder", timeKey = "tazkiyah.reminder.time"

    static var choice: Choice {
        get {
            let store = UserDefaults.standard
            return Choice(often: store.string(forKey: oftenKey).flatMap(Often.init) ?? .off, time: store.object(forKey: timeKey) as? Int ?? Choice().time)
        }
        set {
            UserDefaults.standard.set(newValue.often.rawValue, forKey: oftenKey)
            UserDefaults.standard.set(newValue.time, forKey: timeKey)
        }
    }

    /// Asks for notifications where that was not decided yet. false: they are off for Daura.
    static func allow() async -> Bool {
        (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) ?? false
    }

    static func regularTime(_ choice: Choice) -> DateComponents? {
        var parts = DateComponents(hour: choice.time / 60, minute: choice.time % 60)
        switch choice.often {
        case .off: return nil
        case .daily: break
        case .weekly: parts.weekday = 6 // Friday
        }
        return parts
    }

    /// The review days that get a reminder: the soonest `reviews` of them.
    static func reviewDays(_ record: TazkiyahRecord, from day: String) -> [String] { Array(record.reviews(from: day).prefix(reviews)) }

    /// On the days of the next reviews, today's included until its time has passed.
    static func reviewTimes(_ record: TazkiyahRecord, _ choice: Choice, now: Date) -> [DateComponents] {
        let today = TazkiyahDay.of(now), clock = Calendar.current.dateComponents([.hour, .minute], from: now)
        let isOver = (clock.hour ?? 0) * 60 + (clock.minute ?? 0) >= choice.time
        return reviewDays(record, from: isOver ? TazkiyahDay.add(1, to: today) : today).compactMap { day in
            let parts = day.split(separator: "-").compactMap { Int($0) }
            guard parts.count == 3 else { return nil }
            return DateComponents(calendar: Calendar(identifier: .gregorian), year: parts[0], month: parts[1], day: parts[2], hour: choice.time / 60, minute: choice.time % 60)
        }
    }

    /// The soonest of `reviewTimes`.
    static func reviewTime(_ record: TazkiyahRecord, _ choice: Choice, now: Date) -> DateComponents? { reviewTimes(record, choice, now: now).first }

    /// When Daura opens: the review days that came into reach since it last planned them. Not for a child, who has no Self Tazkiyah.
    @MainActor static func renewOnOpen() async {
        guard !Family.isChildDevice else { return }
        let store = TazkiyahStore.shared
        store.open()
        if store.isOpen { await renew(store.record) }
    }

    static func renew(_ record: TazkiyahRecord) async {
        let center = UNUserNotificationCenter.current(), choice = Self.choice
        center.removePendingNotificationRequests(withIdentifiers: [regular] + reviewIDs)
        let times = [(regular, regularTime(choice), true)] + zip(reviewIDs, reviewTimes(record, choice, now: .now)).map { ($0, Optional($1), false) }
        for (id, time, repeats) in times {
            guard let time else { continue }
            let content = UNMutableNotificationContent()
            content.title = title
            content.body = body
            content.sound = .default
            try? await center.add(UNNotificationRequest(identifier: id, content: content, trigger: UNCalendarNotificationTrigger(dateMatching: time, repeats: repeats)))
        }
    }
}
