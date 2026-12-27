import ActivityKit
import Foundation

/// Starts and clears the Live Activities that run from a salah time to its iqamah. From iOS 26 they are planned ahead
/// and start with Daura closed; before that one starts only when Daura is opened between the two times.
@MainActor
enum SalahProgress {
    /// The salah times that already had theirs, so one the person swiped away does not come back.
    private static let startedKey = "salah-alert.started"
    /// Which install made them: iOS removes an app's Live Activities, planned ones too, each time it is updated.
    private static let installKey = "salah-alert.install"

    /// `prayers` in order of time; empty to clear them all. Returns the salah times that a bar announces, which need no
    /// text alert as well.
    @discardableResult
    static func renew(_ prayers: [PrayerMoment], plan: SalahAlertPlan, now: Date = Date()) async -> Set<Date> {
        var announced = Set<Date>()
        let wanted = ActivityAuthorizationInfo().areActivitiesEnabled && plan.showsProgress
            ? prayers.filter { $0.kind != .sunrise && plan.minutes($0.kind) > 0 && plan.iqamah($0) > now } : []
        // Another path is another install, so what is missing was not swiped away.
        let install = Bundle.main.bundlePath
        if UserDefaults.standard.string(forKey: installKey) != install {
            UserDefaults.standard.removeObject(forKey: startedKey)
            UserDefaults.standard.set(install, forKey: installKey)
        }
        var started = Set((UserDefaults.standard.array(forKey: startedKey) as? [Double] ?? []).filter { $0 > now.timeIntervalSince1970 - 86_400 })
        var kept = Set<Double>()
        defer { UserDefaults.standard.set(Array(started), forKey: startedKey) }

        for activity in Activity<SalahActivity>.activities where activity.activityState != .dismissed && activity.activityState != .ended {
            let salah = activity.attributes, key = salah.start.timeIntervalSince1970
            let match = wanted.first { $0.kind == salah.kind && abs($0.date.timeIntervalSince(salah.start)) < 1 }
            if let match, !kept.contains(key), match.date <= now || salah.announces == plan.announcesSalah, abs(plan.iqamah(match).timeIntervalSince(activity.content.state.iqamah)) < 1 {
                kept.insert(key)
                if salah.announces { announced.insert(match.date) }
            } else {
                // Finished, or the place or the minutes changed: a new one follows if it is still wanted.
                await activity.end(nil, dismissalPolicy: .immediate)
                started.remove(key)
            }
        }

        for prayer in wanted {
            let key = prayer.date.timeIntervalSince1970
            if Task.isCancelled { return announced }
            if kept.contains(key) || (prayer.date <= now && started.contains(key)) { continue }
            let salah = SalahActivity(prayer: prayer.kind.rawValue, start: prayer.date, announces: plan.announcesSalah), iqamah = plan.iqamah(prayer)
            // Stale from iqamah on: that is what turns the bar into "time to pray", with no help from the app.
            let content = ActivityContent(state: SalahActivity.ContentState(iqamah: iqamah), staleDate: iqamah)
            do {
                if prayer.date <= now {
                    _ = try Activity.request(attributes: salah, content: content)
                } else if #available(iOS 26.0, *) {
                    // Silent for someone who asked to be alerted at iqamah only.
                    let alert = AlertConfiguration(title: "\(prayer.kind.title)", body: "It is time for \(prayer.kind.title). Iqamah is at \(iqamah.shortTime).",
                                                   sound: plan.announcesSalah ? .default : .named("silence.caf"))
                    _ = try Activity.request(attributes: salah, content: content, pushType: nil, style: .standard, alertConfiguration: alert, start: prayer.date)
                    if plan.announcesSalah { announced.insert(prayer.date) }
                } else {
                    return announced
                }
                started.insert(key)
            } catch {
                // iOS allows only a few at a time. The soonest are planned first, and the rest when Daura next opens.
                #if DEBUG
                print("Salah progress: \(prayer.kind.title) \(prayer.date): \(error)")
                #endif
                return announced
            }
        }
        return announced
    }

    /// Calls `changed` when a Live Activity starts or ends, for which iOS wakes the app: the text alert behind it is
    /// no longer needed, or is needed again.
    static func watch(_ changed: @escaping @MainActor () async -> Void) {
        func follow(_ activity: Activity<SalahActivity>) {
            Task {
                for await state in activity.activityStateUpdates {
                    if state == .active || state == .ended || state == .dismissed { await changed() }
                    if state == .ended || state == .dismissed { return }
                }
            }
        }
        // Those an earlier run of the app planned, then the new ones.
        Activity<SalahActivity>.activities.forEach(follow)
        Task {
            for await activity in Activity<SalahActivity>.activityUpdates { follow(activity) }
        }
    }
}
