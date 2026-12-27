import SwiftUI
import LayaKit

@main
struct iOSApp: App {
    @UIApplicationDelegateAdaptor(QuickActionsAppDelegate.self) private var quickActions
    /// One engine for the app's lifetime; Kotlin drives it.
    static let audioEngine = AVAudioEngineImpl()

    /// Google Cast; created at launch because the SDK wants its context set up early.
    static let castNative = CastNativeImpl()

    init() {
        IosKaraoke.shared.native = KaraokeNativeImpl()
        IosAutomix.shared.native = AutomixNativeImpl()
        IosLyricsVideo.shared.native = LyricsVideoNativeImpl()
        // Laya Connect: CryptoKit for its pairing and sessions, Bonjour to find the other devices.
        IosConnectCrypto.shared.native = ConnectCryptoNativeImpl()
        IosConnect.shared.discovery = ConnectDiscoveryNativeImpl()
        _ = iOSApp.castNative // statics are lazy
        // Home-screen widgets: what they draw, and where their buttons' intents land. The engine goes along
        // so a widget tap that background-launched the app can play with no UI (iOS refuses to bring one up).
        IosWidgets.shared.host = WidgetHostImpl()
        IosWidgets.shared.engine = iOSApp.audioEngine
        LayaWidgetCommands.handler = { IosWidgets.shared.perform(command: $0) }
        // Music recognition's lock-screen / Dynamic Island status while it listens.
        // A launch never starts mid-listen, so any one still up was left by the last run.
        let liveActivity = RecognitionLiveActivityImpl()
        liveActivity.end()
        RecognitionNotifier.shared.liveActivity = liveActivity
    }

    var body: some Scene {
        WindowGroup {
            ComposeView().ignoresSafeArea()
                .onOpenURL { url in
                    if IosWidgets.shared.handleUrl(url: url.absoluteString) { return }
                    _ = IosPartyKt.handleInviteUrl(url: url.absoluteString)
                }
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        let host = StatusBarHost()
        host.embed(MainViewControllerKt.MainViewController(engine: iOSApp.audioEngine, cast: iOSApp.castNative, onStatusBarLight: { light in
            host.light = light.boolValue
        }))
        return host
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

/// Owns the status bar style for the Compose screen: light icons over dark content, dark over light.
final class StatusBarHost: UIViewController {
    var light = true { didSet { setNeedsStatusBarAppearanceUpdate() } }
    override var preferredStatusBarStyle: UIStatusBarStyle { light ? .lightContent : .darkContent }

    func embed(_ child: UIViewController) {
        // Shows through the (non-opaque) Compose canvas while it resizes on rotation; otherwise systemBackground, white in light mode.
        view.backgroundColor = .black
        addChild(child)
        child.view.frame = view.bounds
        child.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(child.view)
        child.didMove(toParent: self)
        // Compose shows its first dialog/popup by un-hiding its layers window, sized to the whole screen.
        NotificationCenter.default.addObserver(self, selector: #selector(fitComposeLayers), name: UIWindow.didBecomeVisibleNotification, object: nil)
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        fitComposeLayers()
    }

    /// Compose (1.10) draws dialogs, popups and every bottom sheet, the player included, in its own UIWindow
    /// made at UIScreen.main.bounds and never resized with the scene, so after rotating an iPad, or resizing
    /// its window, they kept the old size (issue #89). Keep that window's frame on the app window's.
    /// ponytail: picked out by its level (UIWindowLevelAlert + 1, which Compose sets); drop once on Compose 1.11+,
    /// whose layers live in the app window.
    @objc private func fitComposeLayers() {
        guard let main = view.window, let scene = main.windowScene else { return }
        for window in scene.windows where window !== main && window.windowLevel == .alert + 1 && window.frame != main.frame {
            window.frame = main.frame
        }
    }
}
