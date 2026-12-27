import ActivityKit
import SwiftUI
import WidgetKit

/// The bar from the salah time to iqamah, on the Lock Screen and in the Dynamic Island. iOS moves it, not the app.
struct SalahActivityWidget: Widget {
    /// Gold that reads on the black of the Dynamic Island, and on the green card, in light mode too.
    fileprivate static let gold = Color(red: 0.894, green: 0.749, blue: 0.443)

    var body: some WidgetConfiguration {
        ActivityConfiguration(for: SalahActivity.self) { context in
            SalahLockView(salah: context.attributes, iqamah: context.state.iqamah, isTime: context.isStale)
                // One look for light and dark: iOS 27 can draw the card in one and its text in the other.
                .environment(\.colorScheme, .dark)
                .activityBackgroundTint(WidgetPalette.greenDeep)
                .activitySystemActionForegroundColor(Self.gold)
                .widgetURL(DauraLink.prayer.url)
        } dynamicIsland: { context in
            let salah = context.attributes, iqamah = context.state.iqamah
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Label(salah.kind.title, systemImage: salah.kind.symbol)
                        .font(.headline)
                        .foregroundStyle(Self.gold)
                        .padding(.leading, 4)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    if context.isStale {
                        PrayedButton(salah: salah, tint: Self.gold)
                    } else {
                        Countdown(from: salah.start, to: iqamah).font(.headline).frame(width: 70, alignment: .trailing).padding(.trailing, 4)
                    }
                }
                DynamicIslandExpandedRegion(.bottom) {
                    SalahBar(from: salah.start, to: iqamah, tint: Self.gold)
                        // Clear of the island's round corners.
                        .padding(.horizontal, 10)
                        .padding(.bottom, 6)
                }
            } compactLeading: {
                Image(systemName: salah.kind.symbol).foregroundStyle(Self.gold)
            } compactTrailing: {
                if context.isStale {
                    Text(salah.kind.title).foregroundStyle(Self.gold)
                } else {
                    Countdown(from: salah.start, to: iqamah).foregroundStyle(Self.gold).frame(width: 46)
                }
            } minimal: {
                Image(systemName: salah.kind.symbol).foregroundStyle(Self.gold)
            }
            .widgetURL(DauraLink.prayer.url)
        }
    }
}

private struct SalahLockView: View {
    var salah: SalahActivity
    var iqamah: Date
    var isTime: Bool

    var body: some View {
        // The same rows before and after iqamah: a card that changes its height by itself is cut off.
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 12) {
                Image(systemName: salah.kind.symbol)
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(SalahActivityWidget.gold)
                    .frame(width: 40, height: 40)
                    .background(.white.opacity(0.14), in: RoundedRectangle(cornerRadius: 11, style: .continuous))
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 1) {
                    Text(isTime ? "\(salah.kind.title) iqamah" : salah.kind.title).font(.headline).foregroundStyle(.white)
                    Text(isTime ? "It is time to pray" : "Time until iqamah").font(.subheadline).foregroundStyle(.white.opacity(0.75))
                }
                Spacer(minLength: 8)
                if isTime {
                    PrayedButton(salah: salah, tint: SalahActivityWidget.gold)
                } else {
                    Countdown(from: salah.start, to: iqamah)
                        .font(.title2.weight(.bold))
                        .foregroundStyle(SalahActivityWidget.gold)
                        .frame(maxWidth: 100, alignment: .trailing)
                }
            }
            .frame(height: 44)
            SalahBar(from: salah.start, to: iqamah, tint: SalahActivityWidget.gold)
        }
        .padding(16)
    }
}

/// Fills from the salah time to iqamah, with both times under it.
private struct SalahBar: View {
    var from: Date
    var to: Date
    var tint: Color

    var body: some View {
        VStack(spacing: 6) {
            ProgressView(timerInterval: from...max(from, to), countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }
                .progressViewStyle(.linear)
                .tint(tint)
                .scaleEffect(y: 1.8)
                .padding(.vertical, 2)
            HStack {
                Text("Salah \(from.shortTime)")
                Spacer()
                Text("Iqamah \(to.shortTime)")
            }
            .font(.footnote.monospacedDigit())
            .foregroundStyle(.white.opacity(0.75))
        }
    }
}

private struct Countdown: View {
    var from: Date
    var to: Date
    var body: some View {
        Text(timerInterval: from...max(from, to), countsDown: true)
            .monospacedDigit()
            .multilineTextAlignment(.trailing)
            .lineLimit(1)
            .minimumScaleFactor(0.7)
    }
}

/// From iqamah on. The activity stays until it is ticked, swiped away or Daura is opened.
private struct PrayedButton: View {
    var salah: SalahActivity
    var tint: Color

    var body: some View {
        Button(intent: SalahPrayedIntent(salah)) {
            Label("Prayed", systemImage: "checkmark").font(.subheadline.weight(.semibold))
        }
        .tint(tint)
        .accessibilityLabel("Mark \(salah.kind.title) as prayed")
    }
}
