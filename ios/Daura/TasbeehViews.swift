import SwiftUI

extension TasbeehLog {
    /// Whose tasbeeh are ticked: the child whose device or profile this is, or Myself.
    @MainActor static var person: String { ChildStore.shared.only?.uuidString ?? myself }
}

/// The way to the tasbeeh from the Prayer screen.
struct TasbeehRow: View {
    var body: some View {
        FeatureRow(title: "Tasbeeh", subtitle: "Tick off your dhikr", symbol: "circle.hexagonpath.fill", tint: Palette.goldDeep)
    }
}

/// What is ticked today, on Today. It opens the ticks.
struct TasbeehCard: View {
    @Environment(AppModel.self) private var model
    private var log: TasbeehLog { .shared }

    var body: some View {
        TimelineView(.everyMinute) { context in
            let day = TrackedDay(now: context.date, place: .current(model), log: .shared).day
            let person = TasbeehLog.person
            HStack(spacing: 14) {
                IconTile(symbol: "circle.hexagonpath.fill", tint: Palette.goldDeep, size: 56)
                VStack(alignment: .leading, spacing: 6) {
                    Text("Tasbeeh").font(.headline).foregroundStyle(Palette.ink)
                    Text(summary(salah: log.salahCount(by: person, on: day), daily: log.dailyCount(by: person, on: day),
                                 azkar: Azkar.allCases.reduce(0) { $0 + log.azkarCount($1, by: person, on: day) }))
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
        .accessibilityHint("Opens your tasbeeh")
    }

    private func summary(salah: Int, daily: Int, azkar: Int) -> String {
        if salah + daily + azkar == 0 { return "Nothing ticked yet today" }
        var parts = ["\(salah) of \(PrayerKind.daily.count) salah"]
        if daily > 0 { parts.append("\(daily) of \(Dhikr.daily.count) daily") }
        if azkar > 0 { parts.append("\(azkar) azkar") }
        return parts.joined(separator: " · ")
    }
}

/// Ticks for the tasbeeh after each salah, the morning and evening azkar and those said once a day: one day at a time, or a week at a glance.
struct TasbeehView: View {
    private enum Mode { case day, week }

    @Environment(AppModel.self) private var model
    @State private var mode = Mode.day
    /// How many days before today the day shown is.
    @State private var daysBack = 0
    /// How many weeks before the last seven days the week shown is.
    @State private var weeksBack = 0
    private var log: TasbeehLog { .shared }

    var body: some View {
        TimelineView(.everyMinute) { context in
            let tracked = TrackedDay(now: context.date, place: .current(model), log: .shared)
            ScrollView {
                VStack(spacing: 14) {
                    Picker("Show", selection: shownMode) {
                        Text("Day").tag(Mode.day)
                        Text("Week").tag(Mode.week)
                    }
                    .pickerStyle(.segmented)
                    .controlSize(.large)
                    switch mode {
                    case .day: day(tracked, now: context.date)
                    case .week: week(tracked)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
            }
        }
        .dauraScreen()
        .navigationTitle("Tasbeeh")
        .navigationBarTitleDisplayMode(.inline)
    }

    /// The switch always goes to today, or to the last seven days.
    private var shownMode: Binding<Mode> {
        Binding { mode } set: { mode = $0; daysBack = 0; weeksBack = 0 }
    }

    private func date(_ tracked: TrackedDay, back: Int) -> Date { PrayerLog.shared.day(before: tracked.day, by: back) }

    private func short(_ day: Date) -> String { day.formatted(.dateTime.day().month(.abbreviated)) }

    // MARK: Day

    @ViewBuilder
    private func day(_ tracked: TrackedDay, now: Date) -> some View {
        let person = TasbeehLog.person
        let day = date(tracked, back: daysBack)
        let name = daysBack == 0 && !tracked.isLastNight ? "Today" : day.formatted(.dateTime.weekday(.abbreviated))
        TasbeehDates(title: "\(name), \(short(day))", unit: "day", back: $daysBack, last: TasbeehLog.shownDays - 1)
        if daysBack == 0 && tracked.isLastNight {
            Text("Ticks count for yesterday, until Fajr").font(.footnote).foregroundStyle(Palette.muted)
        }
        AfterSalahCard(person: person, day: day) { daysBack > 0 || tracked.hasOpened($0, now: now) }
        heading("Morning and evening")
        AzkarCard(person: person, day: day)
        heading("Once a day")
        VStack(spacing: 0) {
            ForEach(Dhikr.daily) { dhikr in
                if dhikr != Dhikr.daily.first { Divider().overlay(Palette.line) }
                DailyDhikrRow(dhikr: dhikr, person: person, day: day)
            }
        }
        .padding(.horizontal, 16)
        .background(Palette.card, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
    }

    private func heading(_ title: String) -> some View {
        Text(title)
            .font(.headline)
            .foregroundStyle(Palette.ink)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.leading, 6)
            .accessibilityAddTraits(.isHeader)
    }

    // MARK: Week

    @ViewBuilder
    private func week(_ tracked: TrackedDay) -> some View {
        let person = TasbeehLog.person
        let days = (0..<7).reversed().map { offset in
            let back = weeksBack * 7 + offset
            return WeekDay(back: back, date: date(tracked, back: back))
        }
        TasbeehDates(title: "\(short(days[0].date)) – \(short(days[6].date))", unit: "week", back: $weeksBack, last: TasbeehLog.shownDays / 7 - 1)
        WeekCard(title: "After each salah", detail: "Tap a day to open it", days: days) { day in
            let count = log.salahCount(by: person, on: day.date)
            Button {
                daysBack = day.back
                mode = .day
            } label: {
                WeekDayLabel(day: day) { CountRing(count: count, all: PrayerKind.daily.count) }
            }
            .accessibilityLabel(day.spoken)
            .accessibilityValue("\(count) of \(PrayerKind.daily.count) salah")
            .accessibilityHint("Opens the day")
        }
        ForEach(Azkar.allCases) { azkar in
            let all = log.duas(azkar, of: person).count
            WeekCard(title: azkar.title, detail: "Tap a day to open them", days: days) { day in
                let count = log.azkarCount(azkar, by: person, on: day.date)
                NavigationLink { AzkarView(azkar: azkar, day: day.date) } label: {
                    WeekDayLabel(day: day) { CountRing(count: count, all: all) }
                }
                .accessibilityLabel("\(azkar.title), \(day.spoken)")
                .accessibilityValue("\(count) of \(all)")
            }
        }
        ForEach(Dhikr.daily) { dhikr in
            WeekCard(title: dhikr.title, detail: "\(dhikr.target) times", arabic: dhikr.opening, days: days) { day in
                let isOn = log.isTicked(.dhikr(dhikr), by: person, on: day.date)
                Button { log.toggle(.dhikr(dhikr), by: person, on: day.date) } label: {
                    WeekDayLabel(day: day) { TickCircle(isOn: isOn, size: 28) }
                }
                .sensoryFeedback(.selection, trigger: isOn)
                .accessibilityLabel("\(dhikr.title), \(day.spoken)")
                .accessibilityValue(isOn ? "Ticked" : "Not ticked")
                .accessibilityAddTraits(isOn ? .isSelected : [])
            }
        }
    }
}

// MARK: - Parts

/// The day or week shown, with arrows to the ones before and after it.
private struct TasbeehDates: View {
    var title: String
    var unit: String
    @Binding var back: Int
    /// How far back it goes.
    var last: Int

    var body: some View {
        HStack {
            arrow("chevron.left", "Previous \(unit)", by: 1).disabled(back >= last)
            Text(title)
                .font(.headline)
                .foregroundStyle(Palette.ink)
                .frame(maxWidth: .infinity)
                .accessibilityAddTraits(.isHeader)
            arrow("chevron.right", "Next \(unit)", by: -1).disabled(back <= 0)
        }
    }

    private func arrow(_ symbol: String, _ label: String, by step: Int) -> some View {
        Button { back += step } label: {
            Image(systemName: symbol).font(.body.weight(.semibold)).frame(width: 44, height: 44).contentShape(Rectangle())
        }
        .tint(Palette.green)
        .accessibilityLabel(label)
    }
}

/// A round tick: filled when it is on.
struct TickCircle: View {
    var isOn: Bool
    var size: CGFloat
    var fill = Palette.green
    var mark = Palette.card
    var outline = Palette.muted.opacity(0.7)

    var body: some View {
        ZStack {
            if isOn {
                Circle().fill(fill)
                Image(systemName: "checkmark").font(.system(size: size * 0.45, weight: .bold)).foregroundStyle(mark)
            } else {
                Circle().strokeBorder(outline, lineWidth: 2)
            }
        }
        .frame(width: size, height: size)
    }
}

/// The three dhikr said after salah, and a tick for each of the five. A salah can't be ticked before its time comes in.
private struct AfterSalahCard: View {
    var person: String
    var day: Date
    var isOpen: (PrayerKind) -> Bool
    private var log: TasbeehLog { .shared }

    var body: some View {
        let count = log.salahCount(by: person, on: day)
        // The pattern keeps to the corner, clear of the Arabic.
        HeroCard(patternOffset: CGSize(width: 180, height: -130)) {
            VStack(spacing: 14) {
                HStack(alignment: .firstTextBaseline) {
                    Text("After each salah").font(.headline).accessibilityAddTraits(.isHeader)
                    Spacer(minLength: 8)
                    Text("\(count) of \(PrayerKind.daily.count)")
                        .font(.subheadline)
                        .opacity(0.85)
                        .contentTransition(.numericText())
                }
                // From left to right in the order they are said, as their names and the prayers below are.
                HStack(alignment: .bottom, spacing: 4) {
                    ForEach(Dhikr.afterSalah) { dhikr in
                        VStack(spacing: 4) {
                            Text(dhikr.arabic)
                                .arabicFont(size: 22, relativeTo: .title3)
                                .lineLimit(1)
                                .minimumScaleFactor(0.6)
                            Text("\(dhikr.target) times").font(.footnote.weight(.semibold)).foregroundStyle(Palette.goldOnGreen)
                        }
                        .frame(maxWidth: .infinity)
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel("\(dhikr.title), \(dhikr.meaning), \(dhikr.target) times")
                    }
                }
                // Three and five columns share the width, so their text can't grow without end.
                .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
                Rectangle().fill(.white.opacity(0.18)).frame(height: 1)
                HStack(spacing: 0) {
                    ForEach(PrayerKind.daily) { tick($0).frame(maxWidth: .infinity) }
                }
                .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
            }
        }
        .animation(.snappy, value: count)
        .sensoryFeedback(.success, trigger: count) { old, new in new == PrayerKind.daily.count && old == new - 1 }
    }

    private func tick(_ kind: PrayerKind) -> some View {
        let isOn = log.isTicked(.salah(kind), by: person, on: day)
        let canTick = isOn || isOpen(kind)
        return Button { log.toggle(.salah(kind), by: person, on: day) } label: {
            VStack(spacing: 8) {
                TickCircle(isOn: isOn, size: 42, fill: Palette.goldOnGreen, mark: Palette.greenDeep, outline: .white.opacity(0.6))
                Text(kind.title).font(.footnote.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.7)
            }
            .frame(minWidth: 44, minHeight: 44)
            .contentShape(Rectangle())
            .opacity(canTick ? 1 : 0.4)
        }
        .buttonStyle(.plain)
        .disabled(!canTick)
        .sensoryFeedback(.selection, trigger: isOn)
        .accessibilityLabel("After \(kind.title)")
        .accessibilityValue(isOn ? "Ticked" : canTick ? "Not ticked" : "Not time yet")
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }
}

/// A dhikr said once in the day. The whole row ticks it.
private struct DailyDhikrRow: View {
    var dhikr: Dhikr
    var person: String
    var day: Date
    private var log: TasbeehLog { .shared }

    var body: some View {
        let isOn = log.isTicked(.dhikr(dhikr), by: person, on: day)
        Button { log.toggle(.dhikr(dhikr), by: person, on: day) } label: {
            HStack(spacing: 14) {
                TickCircle(isOn: isOn, size: 30)
                // The Arabic is beside the name, or below it where both don't fit.
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 10) {
                        name
                        Spacer(minLength: 0)
                        arabic.lineLimit(1)
                    }
                    VStack(alignment: .leading, spacing: 8) {
                        name
                        arabic
                            .multilineTextAlignment(.leading)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .environment(\.layoutDirection, .rightToLeft)
                    }
                }
            }
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity, minHeight: 64, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .animation(.snappy, value: isOn)
        .sensoryFeedback(.selection, trigger: isOn)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(dhikr.title), \(dhikr.meaning), \(dhikr.target) times")
        .accessibilityValue(isOn ? "Ticked" : "Not ticked")
        .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
        .accessibilityAction { log.toggle(.dhikr(dhikr), by: person, on: day) }
    }

    private var name: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(dhikr.title).font(.body.weight(.semibold)).foregroundStyle(Palette.ink)
            Text("\(dhikr.target) times").font(.footnote).foregroundStyle(Palette.muted)
        }
    }

    private var arabic: some View {
        Text(dhikr.arabic).arabicFont(size: 22, relativeTo: .title3).foregroundStyle(Palette.green)
    }
}

private struct WeekDay: Identifiable {
    /// Days before today.
    var back: Int
    var date: Date
    var id: Int { back }
    var spoken: String { back == 0 ? "Today" : date.formatted(.dateTime.weekday(.wide).day().month(.wide)) }
}

/// One line of the week: what it is, and its seven days.
private struct WeekCard<Day: View>: View {
    var title: String
    var detail: String
    var arabic: String?
    var days: [WeekDay]
    @ViewBuilder var day: (WeekDay) -> Day

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            // As in the day: the Arabic goes below the name where both don't fit.
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 10) {
                    name
                    Spacer(minLength: 0)
                    words
                }
                VStack(alignment: .leading, spacing: 6) {
                    name
                    words.frame(maxWidth: .infinity, alignment: .trailing)
                }
            }
            HStack(spacing: 0) {
                ForEach(days) { day($0).frame(maxWidth: .infinity) }
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 14)
        .padding(.top, 12)
        .padding(.bottom, 8)
        .background(Palette.card, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
    }

    private var name: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.body.weight(.semibold)).foregroundStyle(Palette.ink).accessibilityAddTraits(.isHeader)
            Text(detail).font(.footnote).foregroundStyle(Palette.muted)
        }
    }

    @ViewBuilder
    private var words: some View {
        if let arabic {
            Text(arabic)
                .arabicFont(size: 20, relativeTo: .title3)
                .foregroundStyle(Palette.green)
                .lineLimit(1)
                .accessibilityHidden(true)
        }
    }
}

/// A day's name above its tick. Today stands out.
private struct WeekDayLabel<Mark: View>: View {
    var day: WeekDay
    @ViewBuilder var mark: Mark

    var body: some View {
        VStack(spacing: 6) {
            Text(day.date.formatted(.dateTime.weekday(.abbreviated)))
                .font(.caption.weight(.semibold))
                .foregroundStyle(day.back == 0 ? Palette.green : Palette.muted)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
            mark
        }
        // Seven of them share the width, so their names can't grow without end.
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        .padding(.vertical, 4)
        .frame(maxWidth: .infinity, minHeight: 66)
        .background(day.back == 0 ? Palette.green.opacity(0.12) : .clear, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .contentShape(Rectangle())
    }
}

/// How many of the day's five salah were followed by the tasbeeh, or how many azkar were said: a ring, and a full tick once all are.
private struct CountRing: View {
    var count: Int
    var all: Int

    var body: some View {
        if count == 0 || count == all {
            // Without a dua in the list there is nothing to say, and no full tick.
            TickCircle(isOn: count > 0, size: 28)
        } else {
            ZStack {
                Circle().inset(by: 2).stroke(Palette.green.opacity(0.18), lineWidth: 4)
                Circle()
                    .inset(by: 2)
                    .trim(from: 0, to: Double(count) / Double(all))
                    .stroke(Palette.green, lineWidth: 4)
                    .rotationEffect(.degrees(-90))
                Text("\(count)").font(.system(size: 12, weight: .bold)).foregroundStyle(Palette.ink)
            }
            .frame(width: 28, height: 28)
        }
    }
}
