import SwiftUI

/// What is new, shown once over the whole screen when the app opens after an update.
@MainActor @Observable final class News {
    static let shared = News()

    /// The version that `items` are about. Change both for every release: while they belong to another version nothing is shown.
    static let version = "1.1.13"
    /// The most important of `WhatsNewView`. Five at most: they never scroll.
    static let items = [
        // CarPlay is only on the iPhone.
        Device.isPad ? nil : Item(title: "CarPlay", text: "Play any surah or parah on your car’s screen.", symbol: "car.fill", tint: Palette.gold),
        // The iPad still has the Search from before.
        Device.isPad ? nil : Item(title: "A new Search", text: "Hold the mic and ask in Urdu, English or Arabic. Let go to search.", symbol: "mic.fill", tint: Palette.green),
        Item(title: "Share an ayah as a video", text: "With the reciter’s voice, the translation and a moving background.", symbol: "video.fill", tint: Palette.gold),
        Item(title: "Quiz certificates", text: "See your earlier quizzes and share your certificates.", symbol: "rosette", tint: Palette.green),
    ].compactMap { $0 }

    struct Item: Identifiable {
        let title: String, text: String, symbol: String, tint: Color
        var id: String { title }
    }

    private(set) var isDue = false
    private static let seenKey = "news.seen"

    /// `isNewInstall`: everything is new then, so nothing is told.
    func start(isNewInstall: Bool) {
        if isNewInstall { UserDefaults.standard.set(Self.version, forKey: Self.seenKey) }
        let now = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String
        isDue = now == Self.version && UserDefaults.standard.string(forKey: Self.seenKey) != Self.version
    }

    func close() {
        UserDefaults.standard.set(Self.version, forKey: Self.seenKey)
        isDue = false
    }
}

/// The logo comes up in the middle, moves up, and the news follow it line by line.
struct NewsSplash: View {
    let onClose: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.horizontalSizeClass) private var sizeClass
    @Environment(\.colorScheme) private var scheme
    @State private var isIn = false
    @State private var isUp = false
    private static let space = "news"
    private var isDark: Bool { scheme == .dark }

    var body: some View {
        GeometryReader { screen in
            // The first that fits: a small screen or large text gets fewer items, and then only their titles.
            ViewThatFits(in: .vertical) {
                page(5, height: screen.size.height)
                page(4, height: screen.size.height)
                page(3, height: screen.size.height)
                page(5, hasText: false, height: screen.size.height)
                page(3, hasText: false, height: screen.size.height)
            }
            .frame(width: screen.size.width, height: screen.size.height)
            .coordinateSpace(.named(Self.space))
        }
        .background {
            LinearGradient(colors: isDark ? [Palette.greenDeep, .black] : [.white, Palette.canvas], startPoint: .top, endPoint: .bottom)
                .ignoresSafeArea()
        }
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
        .task {
            withAnimation(.easeOut(duration: 0.5)) { isIn = true }
            if !reduceMotion { try? await Task.sleep(for: .milliseconds(850)) }
            isUp = true
        }
    }

    private func page(_ count: Int, hasText: Bool = true, height: CGFloat) -> some View {
        let isWide = sizeClass == .regular
        let isHigh = isUp || reduceMotion
        return VStack(spacing: 0) {
            Image("Logo")
                .resizable()
                .frame(width: isWide ? 120 : 92, height: isWide ? 120 : 92)
                .clipShape(RoundedRectangle(cornerRadius: isWide ? 28 : 21, style: .continuous))
                .shadow(color: .black.opacity(0.18), radius: 14, y: 6)
                .scaleEffect(isIn || reduceMotion ? 1 : 0.7)
                .opacity(isIn ? 1 : 0)
                // It stands in the middle of the screen first.
                .visualEffect { [space = Self.space] logo, place in logo.offset(y: isHigh ? 0 : height / 2 - place.frame(in: .named(space)).midY) }
                .animation(.easeInOut(duration: 0.6), value: isUp)
                .accessibilityHidden(true)
            VStack(spacing: 4) {
                Text("What’s New in Daura").font(.title.bold()).foregroundStyle(Palette.ink).accessibilityAddTraits(.isHeader)
                Text("Version \(News.version)").font(.subheadline).foregroundStyle(Palette.muted)
            }
            .multilineTextAlignment(.center)
            .padding(.top, 20)
            .modifier(rise(0.45))
            VStack(alignment: .leading, spacing: isWide ? 26 : 20) {
                ForEach(Array(News.items.prefix(count).enumerated()), id: \.element.id) { at, item in
                    HStack(spacing: 16) {
                        IconTile(symbol: item.symbol, tint: item.tint, size: isWide ? 52 : 44)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(item.title).font(.headline).foregroundStyle(Palette.ink)
                            if hasText { Text(item.text).font(.subheadline).foregroundStyle(Palette.muted) }
                        }
                        .fixedSize(horizontal: false, vertical: true)
                        Spacer(minLength: 0)
                    }
                    .accessibilityElement(children: .combine)
                    .modifier(rise(0.6 + Double(at) * 0.13))
                }
            }
            .padding(.top, isWide ? 40 : 30)
            Button(action: onClose) {
                Text("Continue")
                    .font(.headline)
                    .foregroundStyle(isDark ? .black : .white)
                    .frame(maxWidth: .infinity, minHeight: 52)
                    .background(Palette.green, in: Capsule())
            }
            .buttonStyle(.plain)
            .padding(.top, isWide ? 44 : 34)
            .modifier(rise(0.7 + Double(count) * 0.13))
        }
        .frame(maxWidth: isWide ? 460 : 400)
        .padding(.horizontal, 28)
        .padding(.vertical, 16)
    }

    private func rise(_ after: Double) -> Rise { Rise(isUp: isUp, after: reduceMotion ? 0 : after, by: reduceMotion ? 0 : 18) }

    /// Comes in from a little lower.
    private struct Rise: ViewModifier {
        let isUp: Bool, after: Double, by: CGFloat
        func body(content: Content) -> some View {
            content
                .opacity(isUp ? 1 : 0)
                .offset(y: isUp ? 0 : by)
                .animation(.easeOut(duration: 0.45).delay(after), value: isUp)
        }
    }
}
