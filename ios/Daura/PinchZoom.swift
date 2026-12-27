import SwiftUI
import UIKit

/// Two fingers, as UIKit tells them apart: they go along with scrolling, touches and menus.
struct PinchGesture: UIGestureRecognizerRepresentable {
    var onBegin: () -> Void = {}
    /// How much further apart the fingers are than the last time, and the middle between them.
    let onChange: (CGFloat, CGPoint) -> Void
    let onEnd: () -> Void

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
    }

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator { Coordinator() }

    func makeUIGestureRecognizer(context: Context) -> UIPinchGestureRecognizer {
        let pinch = UIPinchGestureRecognizer()
        pinch.delegate = context.coordinator
        return pinch
    }

    func handleUIGestureRecognizerAction(_ recognizer: UIPinchGestureRecognizer, context: Context) {
        switch recognizer.state {
        case .began:
            onBegin()
            onChange(recognizer.scale, context.converter.localLocation)
            recognizer.scale = 1
        case .changed:
            // With one finger left, the middle would jump to it.
            guard recognizer.numberOfTouches >= 2 else { return }
            onChange(recognizer.scale, context.converter.localLocation)
            recognizer.scale = 1
        case .ended, .cancelled, .failed:
            onEnd()
        default:
            break
        }
    }
}

/// How far a mushaf page is zoomed in, like a picture, and which part of it is seen.
@Observable @MainActor
final class PageZoom {
    static let largest: CGFloat = 4

    private(set) var scale: CGFloat = 1
    private(set) var offset = CGSize.zero
    /// The size the page's letters are drawn at: the zoom at the end of the last pinch, so that they are sharp.
    private(set) var drawn: CGFloat = 1
    /// The page is held by the fingers or larger than its room, and the pager must not turn it.
    private(set) var isIn = false
    /// The page, or the two pages of the open book, that this is about. Those beside it stay whole.
    private(set) var leaf: Int?
    @ObservationIgnored private var middle: CGPoint?
    @ObservationIgnored private var dragged: CGSize?
    @ObservationIgnored private var startsAtEdge = (left: false, right: false)

    func begin(_ leaf: Int) {
        if leaf != self.leaf { reset() }
        self.leaf = leaf
        middle = nil
        dragged = nil
        if !isIn { isIn = true }
    }

    /// The point under the fingers stays under them.
    func pinch(_ factor: CGFloat, around point: CGPoint, in room: CGSize) {
        let last = middle ?? point
        middle = point
        let next = min(max(scale * factor, 1), Self.largest)
        let ratio = next / scale
        scale = next
        offset = within(CGSize(width: point.x - (last.x - offset.width) * ratio, height: point.y - (last.y - offset.height) * ratio), room)
    }

    func end() {
        middle = nil
        dragged = nil
        guard scale >= 1.05 else { withAnimation(.snappy) { reset() }; return }
        drawn = scale
    }

    func reset() {
        guard isIn else { return }
        scale = 1
        offset = .zero
        drawn = 1
        isIn = false
        middle = nil
        dragged = nil
    }

    /// One finger moves the page. `translation`: from where it began.
    func drag(_ translation: CGSize, in room: CGSize) {
        guard isIn, middle == nil else { dragged = nil; return }
        if dragged == nil { startsAtEdge = (offset.width >= -1, offset.width <= room.width * (1 - scale) + 1) }
        let last = dragged ?? translation
        dragged = translation
        offset = within(CGSize(width: offset.width + translation.width - last.width, height: offset.height + translation.height - last.height), room)
    }

    /// The finger is gone. A drag sideways that began at the page's edge turns it: 1 to the next page, which is at the left.
    func drop(_ translation: CGSize) -> Int {
        defer { dragged = nil }
        guard isIn, dragged != nil, abs(translation.width) > 60, abs(translation.width) > abs(translation.height) else { return 0 }
        return translation.width > 0 ? (startsAtEdge.left ? 1 : 0) : (startsAtEdge.right ? -1 : 0)
    }

    private func within(_ wanted: CGSize, _ room: CGSize) -> CGSize {
        CGSize(width: min(0, max(room.width * (1 - scale), wanted.width)), height: min(0, max(room.height * (1 - scale), wanted.height)))
    }
}

extension EnvironmentValues {
    /// How many times larger than its place a mushaf page is drawn, because it is zoomed in.
    @Entry var pageZoom: CGFloat = 1
}

/// Two fingers zoom the page, and one moves it while it is zoomed.
struct Zoomable: ViewModifier {
    let zoom: PageZoom
    /// The page's number, or that of the two pages.
    let leaf: Int
    /// Turns to the next page, or with -1 to the one before.
    let turn: (Int) -> Void

    func body(content: Content) -> some View {
        let isCurrent = zoom.leaf == leaf
        GeometryReader { geo in
            let drawn = isCurrent ? zoom.drawn : 1
            content
                .environment(\.pageZoom, drawn)
                .environment(\.layoutDirection, .rightToLeft)
                .frame(width: geo.size.width * drawn, height: geo.size.height * drawn)
                .scaleEffect(isCurrent ? zoom.scale / drawn : 1, anchor: .topLeading)
                .offset(isCurrent ? zoom.offset : .zero)
                .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
                .contentShape(Rectangle())
                .simultaneousGesture(
                    DragGesture(minimumDistance: 8)
                        .onChanged { zoom.drag($0.translation, in: geo.size) }
                        .onEnded { let by = zoom.drop($0.translation); if by != 0 { turn(by) } },
                    including: isCurrent && zoom.isIn ? .all : .subviews)
                .gesture(PinchGesture(onBegin: { zoom.begin(leaf) },
                                      onChange: { zoom.pinch($0, around: $1, in: geo.size) },
                                      onEnd: { zoom.end() }))
        }
        // Left is left here; the page itself is set from the right.
        .environment(\.layoutDirection, .leftToRight)
    }
}

/// The room around the two pages of the open book, which grows with them.
struct SpreadMargins: ViewModifier {
    @Environment(\.pageZoom) private var zoom
    func body(content: Content) -> some View {
        content.padding(.vertical, 12 * zoom).padding(.horizontal, 24 * zoom)
    }
}
