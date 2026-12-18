import UIKit

/// Home screen: opens the web chat of the page in `ML_WEB_URL`.
final class ViewController: UIViewController {
    private static let brandColor = UIColor(red: 0x2E / 255, green: 0x7D / 255, blue: 0x6B / 255, alpha: 1)

    private let messageLabel = UILabel()
    private lazy var openButton = makeButton("Open chat", action: #selector(openChat))

    override func viewDidLoad() {
        super.viewDidLoad()
        title = "MeetingLawyers WebView"
        view.backgroundColor = .systemBackground
        layout()
        if let url = Constants.webURL {
            messageLabel.text = url.absoluteString
        } else {
            messageLabel.text = "Fill in ML_WEB_URL in the repo-root .env, then rebuild."
            messageLabel.textColor = .systemRed
            openButton.isEnabled = false
        }
    }

    @objc private func openChat() {
        guard let navigationController else { return }
        MeetingLawyersWebChat.shared.open(in: navigationController)
    }

    private func layout() {
        messageLabel.numberOfLines = 0
        messageLabel.textColor = .secondaryLabel
        let stack = UIStackView(arrangedSubviews: [messageLabel, openButton])
        stack.axis = .vertical
        stack.spacing = 12
        stack.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(stack)
        NSLayoutConstraint.activate([
            stack.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor, constant: 24),
            stack.leadingAnchor.constraint(equalTo: view.layoutMarginsGuide.leadingAnchor),
            stack.trailingAnchor.constraint(equalTo: view.layoutMarginsGuide.trailingAnchor)
        ])
    }

    private func makeButton(_ title: String, action: Selector) -> UIButton {
        var configuration = UIButton.Configuration.filled()
        configuration.title = title
        configuration.baseBackgroundColor = Self.brandColor
        let button = UIButton(configuration: configuration)
        button.addTarget(self, action: action, for: .touchUpInside)
        return button
    }
}
