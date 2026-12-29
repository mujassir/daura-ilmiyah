import UIKit
import UniformTypeIdentifiers

/// "Find Ayah" in the share sheet. It takes the text that was shared, such as words the Camera read off a page of the
/// Qur'an, keeps it for the app and opens the app, which finds the ayah. The Qur'an's text is in the app, not here.
final class ShareViewController: UIViewController {
    private let label = UILabel()
    private let done = UIButton(configuration: .borderedProminent())

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        label.text = "Opening Daura…"
        label.font = .preferredFont(forTextStyle: .headline)
        label.adjustsFontForContentSizeCategory = true
        label.textAlignment = .center
        label.numberOfLines = 0
        done.configuration?.title = "Done"
        done.isHidden = true
        done.addAction(UIAction { [weak self] _ in self?.finish() }, for: .touchUpInside)
        let stack = UIStackView(arrangedSubviews: [label, done])
        stack.axis = .vertical
        stack.alignment = .center
        stack.spacing = 20
        stack.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(stack)
        NSLayoutConstraint.activate([
            stack.centerYAnchor.constraint(equalTo: view.centerYAnchor),
            stack.leadingAnchor.constraint(equalTo: view.layoutMarginsGuide.leadingAnchor),
            stack.trailingAnchor.constraint(equalTo: view.layoutMarginsGuide.trailingAnchor),
        ])
        Task { await start() }
    }

    private func start() async {
        guard let text = await sharedText(), !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            return stay("There was no text to look for.")
        }
        SharedText.save(text)
        // iOS gives a share extension no supported way to open its app. This way works on the systems Daura runs on;
        // where it does not, the app still shows the ayah the next time it is opened.
        guard let app = sequence(first: self as UIResponder, next: \.next).lazy.compactMap({ $0 as? UIApplication }).first else {
            return stay("Open Daura to see the ayah.")
        }
        app.open(SharedText.link, options: [:]) { [weak self] opened in
            if opened { self?.finish() } else { self?.stay("Open Daura to see the ayah.") }
        }
    }

    /// The text of what was shared: the first piece that is plain text.
    private func sharedText() async -> String? {
        let items = (extensionContext?.inputItems as? [NSExtensionItem]) ?? []
        for provider in items.flatMap({ $0.attachments ?? [] }) where provider.hasItemConformingToTypeIdentifier(UTType.plainText.identifier) {
            let item = try? await provider.loadItem(forTypeIdentifier: UTType.plainText.identifier)
            if let text = item as? String { return text }
            if let data = item as? Data, let text = String(data: data, encoding: .utf8) { return text }
        }
        return items.lazy.compactMap { $0.attributedContentText?.string }.first
    }

    private func stay(_ message: String) {
        label.text = message
        done.isHidden = false
    }

    private func finish() {
        extensionContext?.completeRequest(returningItems: nil)
    }
}
