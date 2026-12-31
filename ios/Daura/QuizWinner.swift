import SwiftUI

/// Before the results of someone who came first, second or third: a page with a party popper.
struct QuizWinnerView: View {
    var place: Int
    var onDone: () -> Void
    @State private var popped = false
    @ScaledMetric(relativeTo: .largeTitle) private var trophy = 96.0

    /// The place to celebrate. Only when the results are news to this device, so that it is seen once and never for an old quiz.
    static func place(_ results: QuizResults, isNews: Bool) -> Int? {
        guard isNews, let me = results.me, me.points > 0, let place = results.place, (1...3).contains(place) else { return nil }
        return place
    }

    var body: some View {
        GeometryReader { page in
            ScrollView {
                VStack(spacing: 12) {
                    Image(systemName: "trophy.fill").font(.system(size: min(trophy, 150))).foregroundStyle(QuizPodium.colour(place)).padding(.bottom, 12).accessibilityHidden(true)
                    Text("Masha’Allah!").font(.largeTitle.weight(.bold))
                    Text("You came \(quizOrdinal(place))").font(.title2.weight(.semibold))
                    Button(action: onDone) {
                        Text("See the results").font(.headline).foregroundStyle(QuizLook.green).padding(.horizontal, 28).frame(minHeight: 52).background(.white, in: Capsule())
                    }
                    .buttonStyle(.plain)
                    .padding(.top, 36)
                }
                .multilineTextAlignment(.center)
                .padding(24)
                .frame(maxWidth: .infinity, minHeight: page.size.height)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .foregroundStyle(.white)
        .background(QuizLook.green.ignoresSafeArea())
        .overlay { QuizConfetti(place: place).ignoresSafeArea() }
        .toolbarBackground(.hidden, for: .navigationBar)
        .toolbarColorScheme(.dark, for: .navigationBar)
        .sensoryFeedback(.success, trigger: popped)
        .onAppear { popped = true }
    }
}

/// Paper from a party popper, for three seconds. With Reduce Motion it hangs still.
struct QuizConfetti: View {
    @State private var pieces: [Piece]
    @State private var start = Date()
    @State private var isOver = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    static let length = 3.0

    init(place: Int) { _pieces = State(initialValue: Piece.some(for: place)) }

    struct Piece {
        var angle, speed, size, turn, spin: Double
        var colour: Color
        var isRound: Bool

        /// The most for the first place.
        static func some(for place: Int) -> [Piece] {
            let colours = [QuizPodium.colour(place), .white, Color(red: 0.94, green: 0.6, blue: 0.48), Color(red: 0.62, green: 0.88, blue: 0.8)]
            return (0..<(place == 1 ? 160 : place == 2 ? 100 : 60)).map { _ in
                Piece(angle: .random(in: 0..<2 * .pi), speed: .random(in: 0.7...2.4), size: .random(in: 7...13), turn: .random(in: 0..<2 * .pi), spin: .random(in: 4...11),
                      colour: colours.randomElement()!, isRound: Int.random(in: 0..<10) > 6)
            }
        }
    }

    var body: some View {
        // Read here: the drawing does not follow what it reads by itself.
        let still = reduceMotion ? 0.7 : nil, pieces = pieces, begin = start
        TimelineView(.animation(paused: still != nil || isOver)) { timeline in
            let time = still ?? timeline.date.timeIntervalSince(begin)
            Canvas { canvas, size in
                guard time < Self.length else { return }
                Self.draw(pieces, in: canvas, size: size, time: max(0, time))
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .onAppear { start = Date() }
        .task {
            try? await Task.sleep(for: .seconds(Self.length + 0.2))
            if !Task.isCancelled { isOver = true }
        }
    }

    private static func draw(_ pieces: [Piece], in canvas: GraphicsContext, size: CGSize, time: Double) {
        let reach = min(size.width, 600), far = (1 - exp(-1.7 * time)) / 1.7
        for piece in pieces {
            var one = canvas
            one.opacity = min(1, (length - time) / 0.7)
            one.translateBy(x: size.width / 2 + cos(piece.angle) * piece.speed * reach * far + sin(time * 3 + piece.turn) * 8,
                            y: size.height * 0.36 + sin(piece.angle) * piece.speed * reach * far + 0.36 * reach * time * time)
            one.rotate(by: .radians(piece.turn + piece.spin * time * 0.6))
            one.scaleBy(x: 1, y: 0.35 + 0.65 * abs(cos(piece.spin * time)))
            let box = CGRect(x: -piece.size / 2, y: -piece.size / 3, width: piece.size, height: piece.isRound ? piece.size : piece.size * 0.66)
            one.fill(piece.isRound ? Path(ellipseIn: box) : Path(box), with: .color(piece.colour))
        }
    }
}
