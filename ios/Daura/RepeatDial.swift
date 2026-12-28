import SwiftUI

/// Chooses how many times something is repeated, from 1 to 50: a dial that is slid sideways, or tapped on a number.
struct RepeatDial: View {
    static let range = 1...50

    /// A number's place on the dial. Not the plain number: the page around it scrolls to an ayah by its number.
    private struct Place: Hashable { let number: Int }

    @Binding var times: Int
    @ScaledMetric(relativeTo: .subheadline) private var step: CGFloat = 44
    @ScaledMetric(relativeTo: .subheadline) private var height: CGFloat = 36
    /// Where the dial is. Only read while it slides: moving it then would stop a flick halfway.
    @State private var position: ScrollPosition
    /// A hand slid it. It also moves by itself, as when it opens, which chooses nothing.
    @State private var sliding = false

    init(times: Binding<Int>) {
        _times = times
        _position = State(initialValue: ScrollPosition(id: Place(number: Self.within(times.wrappedValue)), anchor: .center))
    }

    static func title(_ times: Int) -> String { times == 1 ? "1 time" : "\(times) times" }

    /// What was kept before may be outside the dial.
    private static func within(_ number: Int) -> Int { min(max(number, range.lowerBound), range.upperBound) }
    private var chosen: Int { Self.within(times) }

    private func choose(_ number: Int) {
        if Self.within(number) != times { times = Self.within(number) }
    }

    /// The number in the middle.
    private func middle(_ place: ScrollGeometry) -> Int {
        Self.within(Self.range.lowerBound + Int(((place.contentOffset.x + place.contentInsets.leading) / step).rounded()))
    }

    var body: some View {
        // The width is needed at once, so that the dial opens at the chosen number.
        GeometryReader { space in
            ScrollView(.horizontal) {
                HStack(spacing: 0) {
                    ForEach(Self.range.map(Place.init), id: \.self) { place in
                        let number = place.number
                        Text("\(number)")
                            .font(.subheadline.weight(number == chosen ? .semibold : .regular).monospacedDigit())
                            .foregroundStyle(number == chosen ? Palette.ink : Palette.muted)
                            .frame(width: step, height: height)
                            .contentShape(Rectangle())
                            .onTapGesture { choose(number) }
                    }
                }
                .scrollTargetLayout()
            }
            .scrollIndicators(.hidden)
            .scrollTargetBehavior(.viewAligned(limitBehavior: .never))
            .scrollPosition($position, anchor: .center)
            .onScrollGeometryChange(for: Int.self) { middle($0) } action: { _, number in
                if sliding { choose(number) }
            }
            .onScrollPhaseChange { _, phase, context in
                if phase == .interacting { sliding = true }
                if phase == .idle, sliding {
                    sliding = false
                    choose(middle(context.geometry))
                }
            }
            // Once there is room: before that the dial cannot be moved to the chosen number.
            .onChange(of: space.size.width, initial: true) { position.scrollTo(id: Place(number: chosen), anchor: .center) }
            .onChange(of: times) { if !sliding { withAnimation(.snappy) { position.scrollTo(id: Place(number: chosen), anchor: .center) } } }
            .contentMargins(.horizontal, max(0, (space.size.width - step) / 2), for: .scrollContent)
            .mask {
                LinearGradient(stops: [.init(color: .clear, location: 0), .init(color: .black, location: 0.2),
                                       .init(color: .black, location: 0.8), .init(color: .clear, location: 1)],
                               startPoint: .leading, endPoint: .trailing)
            }
            .background {
                Capsule().fill(Color(uiColor: .systemBackground))
                    .overlay { Capsule().strokeBorder(Palette.green, lineWidth: 1.5) }
                    .frame(width: step + 6, height: height - 4)
            }
        }
        .frame(height: height)
        .background(Color(uiColor: .tertiarySystemFill), in: Capsule())
        .sensoryFeedback(.selection, trigger: times)
        .accessibilityElement(children: .ignore)
        .contentShape(.accessibility, Capsule()) // not the whole row of numbers
        .accessibilityLabel("Repeat")
        .accessibilityAdjustableAction { direction in
            switch direction {
            case .increment: choose(chosen + 1)
            case .decrement: choose(chosen - 1)
            @unknown default: break
            }
        }
        .accessibilityValue(Text(Self.title(chosen)))
    }
}
