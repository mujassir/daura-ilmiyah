import ActivityKit
import SwiftUI
import UserNotifications

/// When the Salah alert goes off, and how long after each salah time its iqamah is.
struct SalahAlertPlan: Equatable {
    enum Moment: String, CaseIterable, Identifiable {
        case salah, iqamah, both
        var id: String { rawValue }
        var title: String {
            switch self {
            case .salah: "Salah time"
            case .iqamah: "Iqamah"
            case .both: "Both"
            }
        }
    }

    struct Alert: Equatable {
        var date: Date
        var title: String
        var body: String
    }

    static let step = 5, longest = 60
    /// iOS keeps the 64 soonest notifications of an app. The reminders of the quiz and of Self Tazkiyah have places of their own, and one is left free.
    static let most = 64 - QuizReminder.most - TazkiyahReminder.most - 1

    var moment = Moment.both
    /// The Live Activity from the salah time to iqamah, when iqamah is used.
    var progress = true
    var showsProgress: Bool { progress && moment != .salah }
    /// Whether something should sound at the salah time: the bar where there is one, else a text alert.
    var announcesSalah: Bool { moment != .iqamah }
    private var minutes: [PrayerKind: Int] = [:]

    static func usual(_ kind: PrayerKind) -> Int { kind == .maghrib ? 5 : 15 }

    func minutes(_ kind: PrayerKind) -> Int { minutes[kind] ?? Self.usual(kind) }
    func iqamah(_ prayer: PrayerMoment) -> Date { prayer.date.addingTimeInterval(Double(minutes(prayer.kind)) * 60) }
    var isUsual: Bool { minutes.allSatisfy { $0.value == Self.usual($0.key) } }

    mutating func set(_ value: Int, for kind: PrayerKind) { minutes[kind] = min(Self.longest, max(0, value)) }
    mutating func reset() { minutes = [:] }

    /// The text alerts still to come for these prayers, soonest first. `announced`: salah times that a bar announces.
    /// Such a time keeps a text alert a minute later until its bar has started, for when it does not: iOS removes the
    /// planned bars at each update of Daura, without telling it.
    func alerts(for prayers: [PrayerMoment], after now: Date, announced: Set<Date> = []) -> [Alert] {
        prayers.filter { $0.kind != .sunrise }.flatMap { prayer -> [Alert] in
            let name = prayer.kind.title, wait = minutes(prayer.kind), iqamah = iqamah(prayer)
            let atSalah = Alert(date: prayer.date, title: name, body: "It is time for \(name)."
                + (moment == .both && wait > 0 ? " Iqamah is at \(iqamah.shortTime), in \(wait) minutes." : ""))
            let backup = Alert(date: prayer.date.addingTimeInterval(60), title: name, body: "It is time for \(name). Iqamah is at \(iqamah.shortTime).")
            let atIqamah = Alert(date: iqamah, title: "\(name) iqamah", body: "It is time to pray \(name).")
            switch moment {
            case .salah: return [atSalah]
            case .iqamah: return [atIqamah]
            // With no wait the two would arrive together.
            case .both:
                if wait == 0 { return [atSalah] }
                if !announced.contains(prayer.date) { return [atSalah, atIqamah] }
                return prayer.date > now ? [backup, atIqamah] : [atIqamah]
            }
        }
        .filter { $0.date > now }
        .sorted { $0.date < $1.date }
        .prefix(Self.most).map { $0 }
    }

    // MARK: Saved

    private static let momentKey = "salah-alert.at"
    private static let progressKey = "salah-alert.progress"
    private static func key(_ kind: PrayerKind) -> String { "salah-alert.iqamah.\(kind.rawValue)" }

    /// Someone who had reminders on before there was an iqamah keeps one alert, at the salah time.
    static func load(from store: UserDefaults = .standard) -> SalahAlertPlan {
        var plan = SalahAlertPlan()
        plan.moment = store.string(forKey: momentKey).flatMap(Moment.init) ?? (store.bool(forKey: "azan") ? .salah : .both)
        plan.progress = store.object(forKey: progressKey) as? Bool ?? true
        for kind in PrayerKind.allCases {
            if let saved = store.object(forKey: key(kind)) as? Int { plan.set(saved, for: kind) }
        }
        return plan
    }

    func save(to store: UserDefaults = .standard) {
        store.set(moment.rawValue, forKey: Self.momentKey)
        store.set(progress, forKey: Self.progressKey)
        for kind in PrayerKind.allCases {
            if let value = minutes[kind] { store.set(value, forKey: Self.key(kind)) } else { store.removeObject(forKey: Self.key(kind)) }
        }
    }
}

/// The switch. Turning it on for the first time opens the screen with the iqamah times.
struct SalahAlertSwitch: View {
    @Environment(AppModel.self) private var model
    var title = "Salah alert"
    /// Set to open the screen; nil where that is open already.
    var opens: Binding<Bool>?

    var body: some View {
        Toggle(isOn: Binding(get: { model.azanEnabled }, set: { on in
            Task {
                await model.setAzan(on)
                guard on, model.azanEnabled, let opens, !UserDefaults.standard.bool(forKey: Self.seen) else { return }
                opens.wrappedValue = true
            }
        })) {
            FeatureRow(title: title, subtitle: nil, symbol: "bell.badge.fill", tint: .red)
        }
        .tint(Palette.green)
    }

    static let seen = "salah-alert.seen"
}

/// The way to the iqamah times, under the switch while it is on.
struct IqamahTimesLabel: View {
    @Environment(AppModel.self) private var model
    var title = "Iqamah times"

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.body.weight(.medium)).foregroundStyle(Palette.ink)
            Text(summary).font(.footnote).foregroundStyle(Palette.muted)
        }
        .padding(.leading, 48) // under the switch's title
        .padding(.vertical, 2)
    }

    private var summary: String {
        let plan = model.salahAlert
        if plan.moment == .salah { return "Alert at the salah time only" }
        return plan.isUsual ? "15 min after, Maghrib 5" : "Your own times"
    }
}

/// The iqamah under a salah time, in the day's list, when the alert uses it.
struct IqamahNote: View {
    @Environment(AppModel.self) private var model
    var prayer: PrayerMoment

    var body: some View {
        if model.azanEnabled, model.salahAlert.moment != .salah, prayer.kind != .sunrise {
            Text("Iqamah \(model.salahAlert.iqamah(prayer).shortTime)")
                .font(.caption.monospacedDigit())
                .foregroundStyle(Palette.muted)
                .lineLimit(1)
                .fixedSize()
        }
    }
}

/// When to be alerted, and the minutes between each salah time and its iqamah.
struct SalahAlertView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var model = model
        let place = PrayerPlace.current(model)
        let usesIqamah = model.salahAlert.moment != .salah
        List {
            Section { SalahAlertSwitch() }

            Section("Alert me at") {
                Picker("Alert me at", selection: $model.salahAlert.moment) {
                    ForEach(SalahAlertPlan.Moment.allCases) { Text($0.title).tag($0) }
                }
                .pickerStyle(.segmented)
                .labelsHidden()
                .listRowInsets(EdgeInsets())
                .listRowBackground(Color.clear)
            }
            .disabled(!model.azanEnabled)

            Section {
                ForEach(PrayerCalculator.times(latitude: place.latitude, longitude: place.longitude, on: Date()).filter { $0.kind != .sunrise }) {
                    IqamahRow(prayer: $0)
                }
            } header: {
                HStack {
                    Text("Minutes after salah time")
                    Spacer()
                    Text("Iqamah")
                }
                .accessibilityHidden(true)
            } footer: {
                Text(footer(place))
            }
            .disabled(!model.azanEnabled || !usesIqamah)
            .opacity(model.azanEnabled && usesIqamah ? 1 : 0.45)

            Section {
                Toggle("Progress bar until iqamah", isOn: $model.salahAlert.progress).tint(Palette.green)
            } footer: {
                Text(progressNote)
            }
            .disabled(!model.azanEnabled || !usesIqamah)

            Section {
                Button("Reset to 15 min, Maghrib 5") { withAnimation { model.salahAlert.reset() } }
                    .frame(maxWidth: .infinity)
                    .disabled(model.salahAlert.isUsual || !model.azanEnabled || !usesIqamah)
            }
        }
        .listStyle(.insetGrouped)
        .dauraScreen()
        .navigationTitle("Salah alert")
        .navigationBarTitleDisplayMode(.inline)
        .remindersBlockedAlert()
        .onAppear { UserDefaults.standard.set(true, forKey: SalahAlertSwitch.seen) }
    }

    private var progressNote: String {
        if !ActivityAuthorizationInfo().areActivitiesEnabled { return "Live Activities are off for Daura. Allow them in the Settings app to see the bar." }
        let what = "On the Lock Screen, a bar fills from the salah time to iqamah."
        if #available(iOS 26.0, *) { return what }
        return what + " Open Daura after the salah time to start it. From iOS 26 it starts by itself."
    }

    private func footer(_ place: PrayerPlace) -> String {
        place.isEstimate
            ? "Times shown are for \(place.name), from your time zone. Alerts start once Daura has your location."
            : "Iqamah moves with the salah time each day. Times shown are for today in \(place.name == AppModel.unnamedPlace ? "your location" : place.name)."
    }
}

private struct IqamahRow: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dynamicTypeSize) private var textSize
    var prayer: PrayerMoment

    private var minutes: Int { model.salahAlert.minutes(prayer.kind) }

    var body: some View {
        let layout = textSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8))
            : AnyLayout(HStackLayout(spacing: 6))
        layout {
            VStack(alignment: .leading, spacing: 1) {
                Text(prayer.kind.title).font(.body.weight(.semibold)).foregroundStyle(Palette.ink)
                Text(prayer.date.shortTime).font(.footnote.monospacedDigit()).foregroundStyle(Palette.muted)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            HStack(spacing: 0) {
                button("minus", -SalahAlertPlan.step, off: minutes == 0)
                Text("+\(minutes)")
                    .font(.body.weight(.semibold).monospacedDigit())
                    .foregroundStyle(Palette.ink)
                    .frame(minWidth: 44)
                button("plus", SalahAlertPlan.step, off: minutes == SalahAlertPlan.longest)
            }
            .background(Palette.canvas, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            Text(model.salahAlert.iqamah(prayer).shortTime)
                .font(.body.weight(.bold).monospacedDigit())
                .foregroundStyle(Palette.green)
                .frame(minWidth: 80, alignment: .trailing)
        }
        .lineLimit(1)
        .minimumScaleFactor(0.8)
        .padding(.vertical, 4)
        // One control for VoiceOver: swipe up or down to change it.
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(prayer.kind.title) iqamah")
        .accessibilityValue("\(minutes) minutes after \(prayer.date.shortTime), at \(model.salahAlert.iqamah(prayer).shortTime)")
        .accessibilityAdjustableAction { change($0 == .increment ? SalahAlertPlan.step : -SalahAlertPlan.step) }
    }

    private func change(_ by: Int) { model.salahAlert.set(minutes + by, for: prayer.kind) }

    private func button(_ symbol: String, _ by: Int, off: Bool) -> some View {
        Button { change(by) } label: {
            Image(systemName: symbol)
                .font(.body.weight(.semibold))
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.borderless) // each its own button in the row
        .tint(Palette.green)
        .disabled(off)
    }
}
