import FirebaseMessaging
import SafariServices
import UIKit
import UserNotifications
import WebKit

/// Shows your web page with the MeetingLawyers Web SDK in a WKWebView, in one file you can copy into your app.
/// Your page signs the user in as it does in a browser; this file only passes push notifications to it.
final class MeetingLawyersWebChat: NSObject {
    static let shared = MeetingLawyersWebChat()

    private(set) var url: URL?
    private var allowedHosts: Set<String> = []
    private var pushToken: String?
    private weak var screen: MeetingLawyersWebChatViewController?

    /// Sets the page to show. Hosts in `allowedHosts` (for example your sign-in) stay inside the chat too.
    func configure(url: URL, allowedHosts: [String] = []) {
        self.url = url
        self.allowedHosts = Set(allowedHosts + [url.host].compactMap { $0 })
    }

    /// Pushes the chat screen onto your navigation controller.
    @MainActor
    func open(in navigationController: UINavigationController) {
        open(in: navigationController, notificationPayload: nil)
    }

    @MainActor
    private func open(in navigationController: UINavigationController, notificationPayload: String?) {
        if let screen, screen.navigationController != nil {
            if let notificationPayload { screen.deliverNotificationTap(notificationPayload) }
            return
        }
        guard let url else { return }
        let screen = MeetingLawyersWebChatViewController(url: url, allowedHosts: allowedHosts)
        screen.pushToken = pushToken
        screen.pendingNotificationPayload = notificationPayload
        self.screen = screen
        navigationController.pushViewController(screen, animated: true)
    }

    /// The string in the `data` field of a MeetingLawyers push; nil for any other push.
    static func meetingLawyersPayload(_ userInfo: [AnyHashable: Any]) -> String? {
        guard let payload = userInfo["data"] as? String,
              let json = try? JSONSerialization.jsonObject(with: Data(payload.utf8)) as? [String: Any],
              let professional = json["professional"] as? [String: Any],
              professional["hash"] is String else { return nil }
        return payload
    }
}

// MARK: - Push notifications

extension MeetingLawyersWebChat: MessagingDelegate, UNUserNotificationCenterDelegate {
    /// Takes over push delivery; call it on launch, after `FirebaseApp.configure()`.
    func startHandlingPushNotifications() {
        Messaging.messaging().delegate = self
        UNUserNotificationCenter.current().delegate = self
    }

    /// Asks for permission and registers with APNs. The chat screen calls it when it opens.
    func registerForPushNotifications() async {
        _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .badge, .sound])
        await MainActor.run { UIApplication.shared.registerForRemoteNotifications() }
    }

    /// Keeps the FCM token and passes it to the page when it is open.
    func messaging(_ messaging: Messaging, didReceiveRegistrationToken fcmToken: String?) {
        guard let fcmToken else { return }
        Task { @MainActor in
            self.pushToken = fcmToken
            self.screen?.pushToken = fcmToken
        }
    }

    /// Shows pushes in the foreground, except MeetingLawyers ones while the chat is on screen.
    func userNotificationCenter(_ center: UNUserNotificationCenter,
                                willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        let isChatPush = Self.meetingLawyersPayload(notification.request.content.userInfo) != nil
        Task { @MainActor in
            let chatVisible = self.screen?.viewIfLoaded?.window != nil
            completionHandler(isChatPush && chatVisible ? [] : [.banner, .list, .sound])
        }
    }

    /// Opens the chat of a tapped MeetingLawyers push, from any screen; ignores the rest.
    func userNotificationCenter(_ center: UNUserNotificationCenter,
                                didReceive response: UNNotificationResponse,
                                withCompletionHandler completionHandler: @escaping () -> Void) {
        guard let payload = Self.meetingLawyersPayload(response.notification.request.content.userInfo) else {
            completionHandler()
            return
        }
        Task { @MainActor in
            if let navigationController = Self.appNavigationController {
                self.open(in: navigationController, notificationPayload: payload)
            }
            completionHandler()
        }
    }

    /// Where the chat of a tapped push opens: the topmost navigation controller, or its selected tab's.
    @MainActor
    private static var appNavigationController: UINavigationController? {
        var top = UIApplication.shared.connectedScenes
            .compactMap { ($0 as? UIWindowScene)?.keyWindow?.rootViewController }
            .first
        while let presented = top?.presentedViewController { top = presented }
        return (top as? UITabBarController)?.selectedViewController as? UINavigationController
            ?? top as? UINavigationController
    }
}

// MARK: - Chat screen

/// The WKWebView screen: keeps the page inside your hosts, opens the rest outside and passes pushes to the page.
final class MeetingLawyersWebChatViewController: UIViewController {
    private let url: URL
    private let allowedHosts: Set<String>
    private let webView: WKWebView
    private let errorView = UIStackView()
    private var pageLoaded = false

    /// Sent to the page on every load: each page load is a new SDK session.
    var pushToken: String? {
        didSet { sendPushToken() }
    }
    /// A tapped push waiting for the page to load.
    var pendingNotificationPayload: String?

    init(url: URL, allowedHosts: Set<String>) {
        self.url = url
        self.allowedHosts = allowedHosts
        let configuration = WKWebViewConfiguration()
        // iPad reports a desktop user agent by default; the SDK needs a mobile one to register the push token as iOS.
        configuration.defaultWebpagePreferences.preferredContentMode = .mobile
        configuration.allowsInlineMediaPlayback = true
        webView = WKWebView(frame: .zero, configuration: configuration)
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { nil }

    override func viewDidLoad() {
        super.viewDidLoad()
        title = "Chat"
        view.backgroundColor = .systemBackground
        webView.navigationDelegate = self
        webView.uiDelegate = self
        #if DEBUG
        if #available(iOS 16.4, *) { webView.isInspectable = true }
        #endif
        layout()
        webView.load(URLRequest(url: url))
        Task { await MeetingLawyersWebChat.shared.registerForPushNotifications() }
    }

    func deliverNotificationTap(_ payload: String) {
        pendingNotificationPayload = payload
        sendPendingNotification()
    }

    private func sendPushToken() {
        guard let pushToken else { return }
        callPage("window.onNativePushToken?.(value)", value: pushToken)
    }

    private func sendPendingNotification() {
        guard let payload = pendingNotificationPayload, pageLoaded else { return }
        pendingNotificationPayload = nil
        callPage("window.onNativePushOpened?.(value)", value: payload)
    }

    /// Calls the page only once loaded and only on your hosts, passing `value` as an argument, never inside the code.
    private func callPage(_ code: String, value: String) {
        guard pageLoaded, let host = webView.url?.host, allowedHosts.contains(host) else { return }
        webView.callAsyncJavaScript(code, arguments: ["value": value], in: nil, in: .page) { _ in }
    }

    @objc private func retry() {
        errorView.isHidden = true
        webView.load(URLRequest(url: url))
    }

    private func showError() {
        errorView.isHidden = false
    }

    private func openOutside(_ url: URL) {
        if url.scheme == "http" || url.scheme == "https" {
            present(SFSafariViewController(url: url), animated: true)
        } else {
            UIApplication.shared.open(url)
        }
    }
}

// MARK: - Navigation

extension MeetingLawyersWebChatViewController: WKNavigationDelegate, WKUIDelegate {
    func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
        pageLoaded = false
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        pageLoaded = true
        errorView.isHidden = true
        sendPushToken()
        sendPendingNotification()
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        if !Self.isCancellation(error) { showError() }
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
        if !Self.isCancellation(error) { showError() }
    }

    /// The system ended the page's process (for example, low memory in the background): load it again.
    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        pageLoaded = false
        webView.load(URLRequest(url: url))
    }

    /// Your hosts stay in the page, other schemes (tel:, mailto:…) and other sites open outside.
    func webView(_ webView: WKWebView,
                 decidePolicyFor navigationAction: WKNavigationAction,
                 decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard let url = navigationAction.request.url, let scheme = url.scheme?.lowercased() else {
            decisionHandler(.cancel)
            return
        }
        let isWebScheme = ["http", "https", "about", "blob", "data"].contains(scheme)
        let isMainFrame = navigationAction.targetFrame?.isMainFrame ?? false
        let leavesYourHosts = isMainFrame && (scheme == "http" || scheme == "https")
            && !allowedHosts.contains(url.host ?? "")
        if !isWebScheme || leavesYourHosts {
            openOutside(url)
            decisionHandler(.cancel)
            return
        }
        decisionHandler(.allow)
    }

    /// Files the page cannot show (for example a download) open outside.
    func webView(_ webView: WKWebView,
                 decidePolicyFor navigationResponse: WKNavigationResponse,
                 decisionHandler: @escaping (WKNavigationResponsePolicy) -> Void) {
        if !navigationResponse.canShowMIMEType, let url = navigationResponse.response.url {
            openOutside(url)
            decisionHandler(.cancel)
            return
        }
        decisionHandler(.allow)
    }

    /// Links that open a new window (`target="_blank"`, `window.open`) open outside.
    func webView(_ webView: WKWebView,
                 createWebViewWith configuration: WKWebViewConfiguration,
                 for navigationAction: WKNavigationAction,
                 windowFeatures: WKWindowFeatures) -> WKWebView? {
        if let url = navigationAction.request.url, url.scheme != "about" {
            openOutside(url)
        }
        return nil
    }

    private static func isCancellation(_ error: Error) -> Bool {
        let error = error as NSError
        // Cancelled by a new navigation, or by this screen opening a link outside.
        return (error.domain == NSURLErrorDomain && error.code == NSURLErrorCancelled)
            || (error.domain == WKError.errorDomain && error.code == 102)
    }
}

// MARK: - Layout

private extension MeetingLawyersWebChatViewController {
    func layout() {
        webView.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(webView)

        let label = UILabel()
        label.text = "The chat could not be loaded."
        label.numberOfLines = 0
        label.textAlignment = .center
        var configuration = UIButton.Configuration.filled()
        configuration.title = "Retry"
        let button = UIButton(configuration: configuration)
        button.addTarget(self, action: #selector(retry), for: .touchUpInside)
        errorView.addArrangedSubview(label)
        errorView.addArrangedSubview(button)
        errorView.axis = .vertical
        errorView.spacing = 12
        errorView.isHidden = true
        errorView.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(errorView)

        NSLayoutConstraint.activate([
            webView.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor),
            webView.leadingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.leadingAnchor),
            webView.trailingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.trailingAnchor),
            // Ends above the keyboard, so the chat input stays visible.
            webView.bottomAnchor.constraint(equalTo: view.keyboardLayoutGuide.topAnchor),
            errorView.centerYAnchor.constraint(equalTo: view.centerYAnchor),
            errorView.leadingAnchor.constraint(equalTo: view.layoutMarginsGuide.leadingAnchor),
            errorView.trailingAnchor.constraint(equalTo: view.layoutMarginsGuide.trailingAnchor)
        ])
    }
}
