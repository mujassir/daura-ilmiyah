import ActivityKit
import Foundation

/// Starts and clears the Live Activities that run from a salah time to its iqamah. From iOS 26 they are planned ahead
/// and start with Daura closed; before that one starts only when Daura is opened between the two times.
@MainActor
enum SalahProgress {
    /// The salah times that already had theirs, so one the person swiped away does not come back.
    private static let startedKey = "salah-alert.started"

    /// `prayers` in order of time; empty to clear them all.
    static func renew(_ prayers: [PrayerMoment], plan: SalahAlertPlan, now: Date = Date()) async {
        let wanted = ActivityAuthorizationInfo().areActivitiesEnabled && plan.showsProgress
            ? prayers.filter { $0.kind != .sunrise && plan.minutes($0.kind) > 0 && plan.iqamah($0) > now } : []
        var started = Set((UserDefaults.standard.array(forKey: startedKey) as? [Double] ?? []).filter { $0 > now.timeIntervalSince1970 - 86_400 })
        var kept = Set<Double>()
        defer { UserDefaults.standard.set(Array(started), forKey: startedKey) }

        for activity in Activity<SalahActivity>.activities where activity.activityState != .dismissed && activity.activityState != .ended {
            let salah = activity.attributes, key = salah.start.timeIntervalSince1970
            let match = wanted.first { $0.kind == salah.kind && abs($0.date.timeIntervalSince(salah.start)) < 1 }
            if let match, !kept.contains(key), abs(plan.iqamah(match).timeIntervalSince(activity.content.state.iqamah)) < 1 {
                kept.insert(key)
            } else {
                // Finished, or the place or the minutes changed: a new one follows if it is still wanted.
                await activity.end(nil, dismissalPolicy: .immediate)
                started.remove(key)
            }
        }

        for prayer in wanted {
            let key = prayer.date.timeIntervalSince1970
            if Task.isCancelled { return }
            if kept.contains(key) || (prayer.date <= now && started.contains(key)) { continue }
            let salah = SalahActivity(prayer: prayer.kind.rawValue, start: prayer.date), iqamah = plan.iqamah(prayer)
            // Stale from iqamah on: that is what turns the bar into "time to pray", with no help from the app.
            let content = ActivityContent(state: SalahActivity.ContentState(iqamah: iqamah), staleDate: iqamah)
            do {
                if prayer.date <= now {
                    _ = try Activity.request(attributes: salah, content: content)
                } else if #available(iOS 26.0, *) {
                    // Without a sound of its own: the salah alert comes at the same moment.
                    let alert = AlertConfiguration(title: "\(prayer.kind.title)", body: "Iqamah is at \(iqamah.shortTime).", sound: .named("silence.caf"))
                    _ = try Activity.request(attributes: salah, content: content, pushType: nil, style: .standard, alertConfiguration: alert, start: prayer.date)
                } else {
                    return
                }
                started.insert(key)
            } catch {
                // iOS allows only a few at a time. The soonest are planned first, and the rest when Daura next opens.
                #if DEBUG
                print("Salah progress: \(prayer.kind.title) \(prayer.date): \(error)")
                #endif
                return
            }
        }
    }
}
