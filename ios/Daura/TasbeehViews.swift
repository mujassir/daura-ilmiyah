import SwiftUI

extension TasbeehLog {
    /// Whose tasbeeh are counted: the child whose device or profile this is, or Myself.
    @MainActor static var person: String { ChildStore.shared.only?.uuidString ?? myself }
}

/// The way to the counter from the Prayer screen.
struct TasbeehRow: View {
    var body: some View {
        FeatureRow(title: "Tasbeeh", subtitle: "Count your dhikr", symbol: "circle.hexagonpath.fill", tint: Palette.goldDeep)
    }
}

/// Today's count on Today. It opens the counter.
struct TasbeehCard: View {
    @Environment(AppModel.self) private var model
    private var log: TasbeehLog { .shared }

    var body: some View {
        TimelineView(.everyMinute) { context in
            let day = TrackedDay(now: context.date, place: .current(model), log: .shared).day
            let person = TasbeehLog.person
            let total = log.total(of: person, on: day)
            HStack(spacing: 14) {
                IconTile(symbol: "circle.hexagonpath.fill", tint: Palette.goldDeep, size: 56)
                VStack(alignment: .leading, spacing: 6) {
                    Text("Tasbeeh").font(.headline).foregroundStyle(Palette.ink)
                    Text(total == 0 ? "Nothing counted yet today" : "\(total) counted today")
                        .font(.subheadline)
                        .foregroundStyle(Palette.muted)
                        .contentTransition(.numericText())
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Chevron()
            }
        }
        .card(padding: 14)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityHint("Opens the counter")
    }
}

/// The counter: choose a dhikr, and tap the ring for each one said.
struct TasbeehView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var askReset = false
    private var log: TasbeehLog { .shared }

    var body: some View {
        TimelineView(.everyMinute) { context in
            let tracked = TrackedDay(now: context.date, place: .current(model), log: .shared)
            content(tracked.day, isLastNight: tracked.isLastNight)
        }
        .dauraScreen()
        .navigationTitle("Tasbeeh")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                NavigationLink { TasbeehHistoryView() } label: { Label("Earlier days", systemImage: "calendar") }
            }
        }
    }

    private func content(_ day: Date, isLastNight: Bool) -> some View {
        let person = TasbeehLog.person
        let dhikr = log.chosen(by: person)
        let count = log.count(dhikr, of: person, on: day)
        return ScrollView {
            VStack(spacing: 24) {
                choices(dhikr, person: person, day: day)
                words(dhikr)
                ring(dhikr, count: count) { log.add(by: person, on: day) }
                HStack(spacing: 12) {
                    Button { log.undo(by: person, on: day) } label: { Label("Undo", systemImage: "arrow.uturn.backward") }
                        .disabled(!log.canUndo(by: person, on: day))
                    Button { askReset = true } label: { Label("Reset", systemImage: "arrow.counterclockwise") }
                        .disabled(count == 0)
                }
                .buttonStyle(.bordered)
                .tint(Palette.green)
                .confirmationDialog("Reset \(dhikr.title)?", isPresented: $askReset, titleVisibility: .visible) {
                    Button("Reset", role: .destructive) { log.reset(by: person, on: day) }
                } message: {
                    Text("Today's count of \(count) goes back to 0.")
                }
                VStack(spacing: 2) {
                    Text("\(log.total(of: person, on: day)) counted today")
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(Palette.ink)
                    if isLastNight {
                        Text("Counts for yesterday, until Fajr").font(.footnote).foregroundStyle(Palette.muted)
                    }
                }
            }
            .padding(.vertical, 16)
            .frame(maxWidth: .infinity)
        }
        .sensoryFeedback(trigger: log.total(of: person, on: day)) { old, new in new > old ? .impact(weight: .light) : nil }
        .sensoryFeedback(.success, trigger: rounds(of: person, on: day)) { old, new in new > old }
    }

    /// Every full round of the day, whichever dhikr it was of.
    private func rounds(of person: String, on day: Date) -> Int {
        Dhikr.all.reduce(0) { $0 + $1.rounds(log.count($1, of: person, on: day)) }
    }

    private func choices(_ chosen: Dhikr, person: String, day: Date) -> some View {
        ScrollViewReader { scroll in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(Dhikr.all) { dhikr in
                        let isChosen = dhikr == chosen
                        let count = log.count(dhikr, of: person, on: day)
                        Button { log.choose(dhikr, by: person) } label: {
                            HStack(spacing: 6) {
                                Text(dhikr.title)
                                if count > 0 { Text("\(count)").monospacedDigit().opacity(0.7) }
                            }
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(isChosen ? Palette.card : Palette.green)
                            .padding(.horizontal, 14)
                            .frame(minHeight: 44)
                            .background(isChosen ? Palette.green : Palette.green.opacity(0.12), in: Capsule())
                        }
                        .buttonStyle(.plain)
                        .accessibilityValue(count > 0 ? "\(count) today" : "")
                        .accessibilityAddTraits(isChosen ? .isSelected : [])
                        .id(dhikr.id)
                    }
                }
                .padding(.horizontal, 16)
            }
            .onChange(of: chosen, initial: true) { _, now in
                withAnimation(reduceMotion ? nil : .snappy) { scroll.scrollTo(now.id, anchor: .center) }
            }
        }
    }

    @ViewBuilder
    private func words(_ dhikr: Dhikr) -> some View {
        if dhikr.arabic.isEmpty {
            Text("Count anything, with no target.").font(.subheadline).foregroundStyle(Palette.muted)
        } else {
            VStack(spacing: 8) {
                Text(dhikr.arabic)
                    .arabicFont(size: dhikr.arabic.count > 60 ? 24 : 34, relativeTo: .title)
                    .foregroundStyle(Palette.ink)
                    .environment(\.layoutDirection, .rightToLeft)
                Text(dhikr.meaning).font(.body).foregroundStyle(Palette.ink)
                Text(dhikr.source).font(.footnote).foregroundStyle(Palette.muted)
            }
            .multilineTextAlignment(.center)
            .padding(.horizontal, 24)
        }
    }

    private func ring(_ dhikr: Dhikr, count: Int, onTap: @escaping () -> Void) -> some View {
        let shown = dhikr.inRound(count), rounds = dhikr.rounds(count)
        return Button(action: onTap) {
            ZStack {
                Circle().fill(Palette.card)
                Circle().strokeBorder(Palette.green.opacity(0.15), lineWidth: 14)
                if let target = dhikr.target {
                    Circle()
                        .inset(by: 7)
                        .trim(from: 0, to: Double(shown) / Double(target))
                        .stroke(Palette.green, style: StrokeStyle(lineWidth: 14, lineCap: .round))
                        .rotationEffect(.degrees(-90))
                        .animation(reduceMotion ? nil : .snappy, value: shown)
                }
                VStack(spacing: 4) {
                    Text("\(shown)")
                        .font(.system(size: 72, weight: .bold, design: .rounded).monospacedDigit())
                        .foregroundStyle(Palette.ink)
                        .lineLimit(1)
                        .minimumScaleFactor(0.4)
                    if let target = dhikr.target {
                        Text("of \(target)").font(.headline).foregroundStyle(Palette.muted)
                    }
                    if rounds > 0 {
                        Label("\(rounds) \(rounds == 1 ? "round" : "rounds")", systemImage: "checkmark.circle.fill")
                            .font(.footnote.weight(.semibold))
                            .foregroundStyle(Palette.goldDeep)
                            .lineLimit(1)
                            .minimumScaleFactor(0.5)
                    }
                }
                .padding(36)
            }
            .frame(width: 260, height: 260)
            .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Count \(dhikr.title)")
        .accessibilityValue(dhikr.target.map { "\(shown) of \($0), \(rounds) \(rounds == 1 ? "round" : "rounds") today" } ?? "\(shown)")
        .accessibilityAddTraits(.isButton)
        .accessibilityAction { onTap() }
    }
}

/// What was counted on each of the last two weeks.
struct TasbeehHistoryView: View {
    @Environment(AppModel.self) private var model
    private var log: TasbeehLog { .shared }

    var body: some View {
        TimelineView(.everyMinute) { context in
            let today = TrackedDay(now: context.date, place: .current(model), log: .shared).day
            List {
                Section {
                    ForEach(0..<TasbeehLog.shownDays, id: \.self) { offset in
                        row(PrayerLog.shared.day(before: today, by: offset))
                    }
                } header: {
                    Text("Last two weeks")
                } footer: {
                    Text("A day lasts until Fajr, as in the Prayer Tracker. Your counts are saved only on this \(Device.name).")
                }
            }
        }
        .dauraScreen()
        .navigationTitle("Earlier Days")
        .navigationBarTitleDisplayMode(.inline)
    }

    private func row(_ day: Date) -> some View {
        let person = TasbeehLog.person
        let total = log.total(of: person, on: day)
        let counted = Dhikr.all.compactMap { dhikr in
            let count = log.count(dhikr, of: person, on: day)
            return count > 0 ? "\(dhikr.title) \(count)" : nil
        }
        return HStack(alignment: .firstTextBaseline, spacing: 12) {
            VStack(alignment: .leading, spacing: 3) {
                Text(day.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated)))
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Palette.ink)
                if !counted.isEmpty {
                    Text(counted.joined(separator: " · ")).font(.footnote).foregroundStyle(Palette.muted)
                }
            }
            Spacer(minLength: 0)
            Text(total == 0 ? "–" : "\(total)")
                .font(.body.weight(.semibold).monospacedDigit())
                .foregroundStyle(total == 0 ? Palette.muted : Palette.goldDeep)
                .accessibilityLabel(total == 0 ? "Nothing counted" : "\(total) counted")
        }
        .accessibilityElement(children: .combine)
    }
}
