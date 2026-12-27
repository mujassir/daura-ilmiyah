import Foundation
import CoreLocation
import Observation
import SwiftUI
import UserNotifications

@MainActor
@Observable
final class AppModel {
    var location: CLLocation?
    static let unnamedPlace = "Your location"
    var placeName = AppModel.unnamedPlace
    var locationError: String?
    /// True while a new location is being looked for.
    private(set) var isLocating = false
    /// What an update the person asked for found, shown under the button for a few seconds.
    private(set) var locationNews: String?
    /// Set when an update the person asked for failed, to say why and what to do.
    var locationFailed = false
    /// Whether the person asked for the update under way, rather than a screen that needs a location.
    private var askedToLocate = false
    /// Set when the Salah alert was asked for but notifications are turned off for Daura.
    var remindersBlocked = false
    var azanEnabled = UserDefaults.standard.bool(forKey: "azan")
    /// When the alert goes off, and the iqamah times.
    var salahAlert = SalahAlertPlan.load() {
        didSet {
            guard salahAlert != oldValue else { return }
            salahAlert.save()
            // A moment later, as + and − are often tapped several times.
            Task { await renewAzan(after: .milliseconds(600)) }
        }
    }
    private var renewing: Task<Void, Never>?
    var qaidaPage = UserDefaults.standard.integer(forKey: "qaida-page")
    /// Set the first time the Qaida is opened (or if a page was already saved), so Today shows it only once begun.
    var qaidaStarted = UserDefaults.standard.bool(forKey: "qaida-started") || UserDefaults.standard.integer(forKey: "qaida-page") > 0

    private let locator = Locator()

    init() {
        QuranTranslation.keepToOffered()
        // Earlier versions had a sign-in; forget any that was saved.
        Keychain.delete("access")
        UserDefaults.standard.removeObject(forKey: "user")
        locator.onUpdate = { [weak self] location, name in
            self?.found(location, name: name)
        }
        locator.onError = { [weak self] message in
            guard let self else { return }
            locationError = message
            isLocating = false
            locationFailed = askedToLocate
            askedToLocate = false
        }
        restorePlace()
        SalahActivityBridge.renew = { [weak self] in await self?.renewAzan() }
        // At launch too, as iOS may have started Daura only because a Live Activity did.
        SalahProgress.watch { [weak self] in await self?.renewAzan(after: .milliseconds(300)) }
        Task { await renewAzan() }
        if ChildStore.closedOnChild {
            ChildStore.shared.select(nil)
            qaidaPage = QaidaLessonStore.shared.track.page ?? 1
            UserDefaults.standard.set(qaidaPage, forKey: "qaida-page")
        }
    }

    /// True when location is turned off for Daura, so only the Settings app can turn it on.
    var locationDenied: Bool { locator.denied }

    /// Looks for the phone's location. With `asked`, the person is told how it went.
    func locate(asked: Bool = false) {
        // Someone who is only now choosing whether to allow location needs no message about their choice.
        askedToLocate = (asked && !locator.undecided) || (isLocating && askedToLocate)
        locationNews = nil
        isLocating = true
        locator.request()
    }

    private func found(_ new: CLLocation, name: String?) {
        // Without a name for the new place, the old one is right only if this is still the same town.
        let isNear = location.map { $0.distance(from: new) < 10_000 } ?? false
        let oldName = placeName
        placeName = name ?? (isNear ? oldName : Self.unnamedPlace)
        location = new
        locationError = nil
        isLocating = false
        savePlace()
        if askedToLocate {
            askedToLocate = false
            let news = placeName == Self.unnamedPlace ? "Location updated. Prayer times are for where you are now."
                : placeName == oldName ? "You’re still in \(placeName). Prayer times are up to date."
                : "Updated to \(placeName)."
            locationNews = news
            AccessibilityNotification.Announcement(news).post()
            Task {
                try? await Task.sleep(for: .seconds(10))
                if locationNews == news { locationNews = nil }
            }
        }
        Task { await renewAzan() }
    }

    func rememberQaida(_ page: Int) {
        qaidaPage = page
        UserDefaults.standard.set(page, forKey: "qaida-page")
        markQaidaStarted()
        QaidaLessonStore.shared.remember(page: page)
        WidgetSync.refresh()
    }

    /// The Qaida opens where the person now using the app left it.
    func showQaidaPageOfProfile() {
        qaidaPage = QaidaLessonStore.shared.track.page ?? (qaidaStarted ? 1 : 0)
        UserDefaults.standard.set(qaidaPage, forKey: "qaida-page")
    }

    func markQaidaStarted() {
        guard !qaidaStarted else { return }
        qaidaStarted = true
        UserDefaults.standard.set(true, forKey: "qaida-started")
    }

    func setAzan(_ on: Bool) async {
        // Before the switch changes, as what is not saved yet follows from it.
        salahAlert.save()
        azanEnabled = on
        UserDefaults.standard.set(on, forKey: "azan")
        if on {
            let granted = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
            if granted != true {
                azanEnabled = false
                UserDefaults.standard.set(false, forKey: "azan")
                remindersBlocked = true
                return
            }
        }
        // Not awaited: planning a week takes a moment, and the switch should answer at once.
        Task { await renewAzan() }
    }

    /// Plans the alerts of the coming week again. A newer call replaces one still under way, or both would leave theirs.
    func renewAzan(after wait: Duration = .zero) async {
        let before = renewing
        before?.cancel()
        let task = Task {
            await before?.value
            if wait > .zero { try? await Task.sleep(for: wait) }
            if !Task.isCancelled { await planAzan() }
        }
        renewing = task
        await task.value
    }

    private func planAzan() async {
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: (0..<64).map { "azan-\($0)" })
        guard azanEnabled, let location else {
            await SalahProgress.renew([], plan: salahAlert)
            return
        }
        let now = Date()
        let calendar = Calendar.current
        // From yesterday: the iqamah of its Isha can still be to come.
        let prayers = (-1..<7).compactMap { calendar.date(byAdding: .day, value: $0, to: now) }.flatMap {
            PrayerCalculator.times(latitude: location.coordinate.latitude, longitude: location.coordinate.longitude, on: $0)
        }
        // Notifications go off at the full minute, so the bar runs between full minutes too.
        .map { PrayerMoment(kind: $0.kind, date: calendar.dateInterval(of: .minute, for: $0.date)?.start ?? $0.date) }
        let announced = await SalahProgress.renew(prayers.sorted { $0.date < $1.date }, plan: salahAlert, now: now)
        for (index, alert) in salahAlert.alerts(for: prayers, after: now, announced: announced).enumerated() {
            if Task.isCancelled { return }
            let content = UNMutableNotificationContent()
            content.title = alert.title
            content.body = alert.body
            content.sound = .default
            let comps = calendar.dateComponents([.year, .month, .day, .hour, .minute], from: alert.date)
            let trigger = UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)
            try? await center.add(UNNotificationRequest(identifier: "azan-\(index)", content: content, trigger: trigger))
        }
    }

    private func savePlace() {
        guard let location else { return }
        UserDefaults.standard.set(location.coordinate.latitude, forKey: "place.lat")
        UserDefaults.standard.set(location.coordinate.longitude, forKey: "place.lng")
        UserDefaults.standard.set(placeName, forKey: "place.name")
        WidgetSync.refresh()
    }

    private func restorePlace() {
        let lat = UserDefaults.standard.double(forKey: "place.lat")
        let lng = UserDefaults.standard.double(forKey: "place.lng")
        guard lat != 0 || lng != 0 else { return }
        location = CLLocation(latitude: lat, longitude: lng)
        placeName = UserDefaults.standard.string(forKey: "place.name") ?? Self.unnamedPlace
    }
}

final class Locator: NSObject, CLLocationManagerDelegate {
    var onUpdate: ((CLLocation, String?) -> Void)?
    var onError: ((String) -> Void)?
    private let manager = CLLocationManager()

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyHundredMeters
    }

    var denied: Bool { manager.authorizationStatus == .denied || manager.authorizationStatus == .restricted }

    /// True until the person has chosen whether Daura may use location ("Allow Once" lasts for one visit only).
    var undecided: Bool { manager.authorizationStatus == .notDetermined }

    func request() {
        switch manager.authorizationStatus {
        case .notDetermined:
            manager.requestWhenInUseAuthorization()
        case .denied, .restricted:
            reportOff()
        default:
            manager.requestLocation()
        }
    }

    /// Says which switch is off: the phone's own Location Services, or location for Daura.
    private func reportOff() {
        DispatchQueue.global(qos: .userInitiated).async {
            let isOn = CLLocationManager.locationServicesEnabled()
            DispatchQueue.main.async {
                self.onError?(isOn
                    ? "Location is turned off for Daura. In Settings, tap Location and choose While Using the App."
                    : "Location Services is turned off. In Settings, open Privacy & Security, then Location Services, and turn it on.")
            }
        }
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        switch manager.authorizationStatus {
        case .authorizedWhenInUse, .authorizedAlways:
            manager.requestLocation()
        case .denied, .restricted:
            // Say so at once, rather than leaving the prayer card waiting for a location that will not come.
            reportOff()
        default:
            break
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let location = locations.last else { return }
        CLGeocoder().reverseGeocodeLocation(location) { [weak self] marks, _ in
            let name = marks?.first.flatMap { [$0.locality, $0.administrativeArea].compactMap { $0 }.joined(separator: ", ") }
            DispatchQueue.main.async { self?.onUpdate?(location, name?.isEmpty == false ? name : nil) }
        }
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        DispatchQueue.main.async {
            self.onError?("Your location could not be found. Try again outdoors or with Wi-Fi on.")
        }
    }
}

enum Keychain {
    static func delete(_ key: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrAccount as String: key,
        ]
        SecItemDelete(query as CFDictionary)
    }
}
