import EventKit
import EventKitUI
import SwiftUI

/// "2 reminders set, 8:50 PM and 8:59 PM", with the way to change them.
struct QuizReminderLine: View {
    var round: QuizTarget
    @Binding var path: [QuizStep]
    @State private var store = QuizStore.shared

    var body: some View {
        let set = store.reminders(for: round), refused = set.isEmpty ? 0 : store.refused[round.id] ?? 0
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 14) {
                Image(systemName: store.areNotificationsOff || refused > 0 ? "bell.slash" : "bell").font(.title3).foregroundStyle(Palette.green).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(set.isEmpty ? "No reminders set" : refused == 1 ? "Reminders are not saved yet" : refused > 1 ? "Reminders could not be saved" : "\(set.count) reminder\(set.count == 1 ? "" : "s") set").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.ink)
                    if refused > 0 {
                        Text(refused == 1 ? "Your \(Device.name) did not accept them. Daura tries again in a moment." : "Your \(Device.name) did not accept them, so they may not come. Restart it, then open this page again.")
                            .font(.footnote).foregroundStyle(refused == 1 ? Palette.muted : QuizLook.red).fixedSize(horizontal: false, vertical: true)
                    } else if !set.isEmpty { Text(set.map { QuizDate.clock($0.time) }.formatted(.list(type: .and).locale(Locale(identifier: "en_GB")))).font(.footnote).foregroundStyle(Palette.muted) }
                }
                Spacer(minLength: 0)
                Button(set.isEmpty ? "Set" : "Change") { path.append(.reminders(round, number: nil)) }.font(.subheadline.weight(.semibold))
                    .accessibilityLabel(set.isEmpty ? "Set reminders" : "Change reminders")
            }
            if !set.isEmpty { QuizNotificationsOff() }
        }
        .task { await store.checkNotifications() }
    }
}

/// Registering works without notifications; this says how to allow them.
private struct QuizNotificationsOff: View {
    @State private var store = QuizStore.shared
    @Environment(\.scenePhase) private var phase

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            if store.areNotificationsOff {
                Text("Notifications are off for Daura, so no reminder will come. Allow them in Settings.").font(.footnote).foregroundStyle(QuizLook.red)
                OpenSettingsButton().font(.subheadline.weight(.semibold))
            }
        }
        .onChange(of: phase) { _, now in if now == .active { Task { await store.checkNotifications() } } }
    }
}

struct QuizRemindersView: View {
    var round: QuizTarget
    /// The step of registering it is, if it is one.
    var number: Int?
    @Binding var path: [QuizStep]
    @State private var store = QuizStore.shared
    @State private var choice = QuizStore.shared.choice
    @State private var wantsCalendar = false
    @State private var event: EKEvent?
    @State private var isBusy = false

    private var isAdded: Bool { store.calendar == round.id }

    var body: some View {
        QuizPage(title: "Reminders") {
            if let number {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Step \(number) of 3").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.goldDeep)
                    HStack(spacing: 6) { ForEach(1...3, id: \.self) { _ in Capsule().fill(Palette.gold).frame(height: 6) } }.accessibilityHidden(true)
                }
            }
            VStack(alignment: .leading, spacing: 8) {
                Text("When should we remind you?").font(.title2.weight(.bold)).foregroundStyle(Palette.ink).accessibilityAddTraits(.isHeader)
                Text("Be here when joining opens. Nobody can join after the quiz starts.").foregroundStyle(Palette.muted)
            }
            .fixedSize(horizontal: false, vertical: true)
            VStack(alignment: .leading, spacing: 0) {
                Text(QuizDate.comingDay(round.startsAt)).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.ink).padding(.bottom, 4)
                row(.hour, $choice.hour)
                row(.tenMinutes, $choice.tenMinutes)
                row(.joining, $choice.joining)
                tick("Add to my calendar", isAdded ? "Already added. Tick to add it again." : "With a link to the quiz", $wantsCalendar)
                Divider()
                tick("With sound", "Off sends a silent notification", $choice.sound)
            }
            .card()
            QuizNotificationsOff()
        } foot: {
            QuizButton("Save reminders", isBusy: isBusy) { Task { await save() } }
        }
        .onAppear { if let set = store.reminded[round.id] { choice = set } }
        .task { await store.checkNotifications() }
        .sheet(item: $event, onDismiss: finish) { event in
            QuizCalendarView(event: event) { if $0 { store.addedToCalendar(round) }; self.event = nil }.ignoresSafeArea()
        }
    }

    private func save() async {
        isBusy = true
        await store.setReminders(choice, for: round)
        isBusy = false
        guard wantsCalendar else { return finish() }
        let made = EKEvent(eventStore: QuizCalendarView.store)
        made.title = store.title(of: round.id)
        made.startDate = QuizDate.date(round.startsAt)
        let length = store.next?.round.map { $0.endsAt - $0.startsAt } ?? 600_000
        made.endDate = QuizDate.date(round.startsAt + max(300_000, length))
        made.url = QuizLink.url
        made.notes = "Joining opens at \(QuizDate.clock(round.joinOpensAt)). The organiser can change the time: Daura shows the latest one in Learn.\n\(QuizLink.url.absoluteString)"
        event = made
    }

    private func finish() { path = [] }

    @ViewBuilder private func row(_ kind: QuizReminder.Kind, _ isOn: Binding<Bool>) -> some View {
        let isPast = kind.time(round) <= store.now
        tick(kind.title, isPast ? "This time has passed" : QuizDate.clock(kind.time(round)), isPast ? .constant(false) : isOn).disabled(isPast).opacity(isPast ? 0.5 : 1)
        Divider()
    }

    private func tick(_ title: String, _ note: String, _ isOn: Binding<Bool>) -> some View {
        Toggle(isOn: isOn) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).foregroundStyle(Palette.ink)
                Text(note).font(.footnote).foregroundStyle(Palette.muted)
            }
        }
        .tint(Palette.green)
        .padding(.vertical, 9)
    }
}

extension EKEvent: @retroactive Identifiable { public var id: ObjectIdentifier { ObjectIdentifier(self) } }

/// iOS's own page for a new event. It runs outside the app, so Daura asks for no access to the calendar.
private struct QuizCalendarView: UIViewControllerRepresentable {
    static let store = EKEventStore()
    var event: EKEvent
    var done: (Bool) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(done: done) }

    func makeUIViewController(context: Context) -> EKEventEditViewController {
        let page = EKEventEditViewController()
        page.eventStore = Self.store
        page.event = event
        page.editViewDelegate = context.coordinator
        return page
    }

    func updateUIViewController(_ page: EKEventEditViewController, context: Context) {}

    final class Coordinator: NSObject, EKEventEditViewDelegate {
        var done: (Bool) -> Void
        init(done: @escaping (Bool) -> Void) { self.done = done }
        func eventEditViewController(_ controller: EKEventEditViewController, didCompleteWith action: EKEventEditViewAction) { done(action == .saved) }
    }
}
