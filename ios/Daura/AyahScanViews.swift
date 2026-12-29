import AVFoundation
import SwiftUI
import VisionKit

/// Finds an ayah from a page in front of the camera, or from words that were shared with the app, and opens the Qur'an there.
struct AyahScanScreen: View {
    let request: AyahScan.Request

    @Environment(\.dismiss) private var dismiss
    @State private var finder: AyahFinder?
    /// The Qur'an's text could not be read, so nothing can be found.
    @State private var failed = false
    @State private var matches: [AyahFinder.Match] = []
    /// The shared words were looked for.
    @State private var searched = false
    /// What the camera reads at this moment.
    @State private var seen = ""
    @State private var camera = Camera.asking
    @State private var opened: Opening?

    private enum Camera { case asking, ready, denied, missing }

    private struct Opening: Hashable {
        var surah: Int
        var ayah: Int
    }

    private var text: MushafText? { MushafModel.shared.text }

    var body: some View {
        NavigationStack {
            Group {
                if failed {
                    ContentUnavailableView("The Qur'an could not be opened", systemImage: "exclamationmark.triangle")
                } else {
                    switch request {
                    case .camera: cameraBody
                    case .words(let words): wordsBody(words)
                    }
                }
            }
            .navigationTitle(request == .camera ? "Scan a Page" : "Find Ayah")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } }
            }
            .navigationDestination(item: $opened) { FlowingReaderView(startSurah: $0.surah, startAyah: $0.ayah) }
        }
        .task {
            MushafFont.register()
            finder = await AyahFinder.load()
            failed = finder == nil
        }
    }

    // MARK: The camera

    @ViewBuilder private var cameraBody: some View {
        switch camera {
        case .asking:
            LoadingState(text: "Opening the camera…").task { await askForCamera() }
        case .missing:
            ContentUnavailableView("This device cannot scan a page", systemImage: "camera.slash",
                                   description: Text("Its camera cannot read Arabic text."))
        case .denied:
            ContentUnavailableView {
                Label("Daura cannot use the camera", systemImage: "camera.slash")
            } description: {
                Text("Allow the camera in Settings to scan a page of the Qur'an.")
            } actions: {
                OpenSettingsButton().buttonStyle(.borderedProminent)
            }
        case .ready:
            TextScanner { seen = $0 }
                .ignoresSafeArea(edges: .bottom)
                .accessibilityLabel("Camera, reading the page")
                .overlay(alignment: .bottom) { found }
                .task(id: "\(finder != nil) \(seen)") { await look() }
        }
    }

    private func askForCamera() async {
        guard DataScannerViewController.isSupported, !TextScanner.arabic.isEmpty else { return camera = .missing }
        let allowed = await AVCaptureDevice.requestAccess(for: .video)
        camera = allowed && DataScannerViewController.isAvailable ? .ready : .denied
    }

    /// Looks for what the camera reads, once it has held still for a moment.
    private func look() async {
        try? await Task.sleep(for: .milliseconds(350))
        guard !Task.isCancelled, let finder, !seen.isEmpty else { return }
        let read = seen
        let now = await Task.detached(priority: .userInitiated) { finder.find(read, limit: 3) }.value
        // What was found stays while the camera moves: nothing found now does not take it away.
        guard !Task.isCancelled, !now.isEmpty else { return }
        withAnimation(.snappy) { matches = now }
    }

    /// What was found, over the bottom of the camera's picture.
    @ViewBuilder private var found: some View {
        if matches.isEmpty {
            Label("Hold the phone still over a few lines of the Qur'an", systemImage: "text.viewfinder")
                .font(.subheadline.weight(.medium))
                .padding(.horizontal, 16).padding(.vertical, 12)
                .glassBackground()
                .padding(20)
        } else {
            VStack(alignment: .leading, spacing: 10) {
                Text(AyahFinder.isClear(matches) ? "Found" : "These words are in more than one place")
                    .font(.caption.weight(.semibold)).foregroundStyle(Palette.muted)
                ForEach(matches, id: \.verse) { match in
                    Button { open(match) } label: { row(match) }.buttonStyle(.plain)
                    if match != matches.last { Divider() }
                }
            }
            .padding(16)
            .glassBackground(in: RoundedRectangle(cornerRadius: 24, style: .continuous))
            .padding(.horizontal, 16).padding(.bottom, 20)
            .frame(maxWidth: 560)
        }
    }

    // MARK: Shared words

    @ViewBuilder private func wordsBody(_ words: String) -> some View {
        Group {
            if !searched {
                LoadingState(text: "Looking for the ayah…")
            } else if matches.isEmpty {
                ContentUnavailableView("No ayah found", systemImage: "text.magnifyingglass",
                                       description: Text("Share at least three words of the Qur'an in Arabic, as they are written on the page."))
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        if !AyahFinder.isClear(matches) {
                            Text("These words are in more than one place").font(.subheadline).foregroundStyle(Palette.muted)
                        }
                        ForEach(matches, id: \.verse) { match in
                            Button { open(match) } label: { row(match).card() }.buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 16).padding(.vertical, 12)
                }
            }
        }
        .dauraScreen()
        .task(id: finder != nil) {
            guard let finder, !searched else { return }
            let now = await Task.detached(priority: .userInitiated) { finder.find(words) }.value
            matches = now
            searched = true
            // One place and no other: there is nothing to choose.
            if AyahFinder.isClear(now), let first = now.first { open(first) }
        }
    }

    // MARK: A place that was found

    private func row(_ match: AyahFinder.Match) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(text?.reference(match.verse) ?? "").font(.headline).foregroundStyle(Palette.ink)
                Spacer()
                Chevron()
            }
            Text(text?.verseText(match.verse) ?? "")
                .font(.custom(MushafFont.name, size: 22))
                .foregroundStyle(Palette.ink)
                .lineLimit(2)
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)
                .environment(\.layoutDirection, .rightToLeft)
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .accessibilityHint("Opens the Qur'an at this ayah")
    }

    private func open(_ match: AyahFinder.Match) {
        guard let text, text.verseSurah.indices.contains(match.verse) else { return }
        opened = Opening(surah: text.verseSurah[match.verse], ayah: text.verseAyah[match.verse])
    }
}

/// The camera, reading Arabic text. It gives everything it reads at a moment, from the top of the picture down.
private struct TextScanner: UIViewControllerRepresentable {
    var read: (String) -> Void

    /// The Arabic the camera can read on this device.
    @MainActor static var arabic: [String] {
        DataScannerViewController.supportedTextRecognitionLanguages.filter { $0.hasPrefix("ar") }
    }

    func makeCoordinator() -> Coordinator { Coordinator(read: read) }

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(recognizedDataTypes: [.text(languages: Self.arabic)], qualityLevel: .accurate,
                                                recognizesMultipleItems: true, isPinchToZoomEnabled: true,
                                                isGuidanceEnabled: false, isHighlightingEnabled: true)
        scanner.delegate = context.coordinator
        try? scanner.startScanning()
        return scanner
    }

    func updateUIViewController(_ scanner: DataScannerViewController, context: Context) {
        context.coordinator.read = read
    }

    static func dismantleUIViewController(_ scanner: DataScannerViewController, coordinator: Coordinator) {
        scanner.stopScanning()
    }

    @MainActor final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        var read: (String) -> Void

        init(read: @escaping (String) -> Void) { self.read = read }

        func dataScanner(_ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem], allItems: [RecognizedItem]) { tell(allItems) }
        func dataScanner(_ dataScanner: DataScannerViewController, didUpdate updatedItems: [RecognizedItem], allItems: [RecognizedItem]) { tell(allItems) }
        func dataScanner(_ dataScanner: DataScannerViewController, didRemove removedItems: [RecognizedItem], allItems: [RecognizedItem]) { tell(allItems) }

        private func tell(_ items: [RecognizedItem]) {
            let lines = items.compactMap { item -> (top: CGFloat, words: String)? in
                guard case .text(let text) = item else { return nil }
                return (item.bounds.topLeft.y, text.transcript)
            }
            read(lines.sorted { $0.top < $1.top }.map(\.words).joined(separator: "\n"))
        }
    }
}

/// Shows the scanner over the whole app when it is asked for: by the Qur'an tab's button, the Lock Screen control,
/// a link, or words from the share sheet.
struct AyahScanCover: ViewModifier {
    /// Somebody is still choosing who uses the app; the scanner waits for them.
    var waits: Bool
    private let scan = AyahScan.shared

    func body(content: Content) -> some View {
        let asked = waits ? nil : scan.asked
        content.fullScreenCover(item: Binding(get: { asked }, set: { scan.asked = $0 })) { request in
            AyahScanScreen(request: request).id(request)
        }
    }
}
