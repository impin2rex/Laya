import Foundation
import LayaKit
import UniformTypeIdentifiers
import UIKit
import Wgproxy

/// The in-app WireGuard tunnel and the file picker that feeds it. iOS gives a sideloaded app no Network Extension, so
/// the tunnel is wireguard-go's userspace netstack (native/wgproxy) behind an HTTP proxy on loopback, and only the
/// app's own traffic goes through it (see NetProxy and Kotlin's IosProxy).
enum WireGuardTunnel {
    private(set) static var up = false

    /// Called once from iOSApp.init, before Kotlin builds its first network client. Synchronous on purpose: the
    /// clients read `net_wg_active` when they are created, and a tunnel that came up a moment late would leave them direct.
    static func startIfNeeded() {
        let d = UserDefaults.standard
        d.set(false, forKey: "net_wg_active")
        up = false
        guard let scope = d.string(forKey: "net_proxy_scope"), scope != "none" else { return }
        // A plain proxy wins over the profile (AppSettings.customProxy), so there is no tunnel to raise.
        if !(d.string(forKey: "net_custom_proxy") ?? "").trimmingCharacters(in: .whitespaces).isEmpty { return }
        guard let conf = d.string(forKey: "net_wg_conf"), !conf.isEmpty else { return }
        do {
            try WgproxyStart(conf, NetProxy.localPort)
            up = true
            d.set(true, forKey: "net_wg_active")
        } catch {
            NSLog("Laya WireGuard: tunnel did not start: \(error.localizedDescription)")
        }
    }
}

final class WireGuardNativeImpl: NSObject, WireGuardNative, UIDocumentPickerDelegate {
    private var sink: ConfSink?

    func tunnelUp() -> Bool { WireGuardTunnel.up }

    func pickConf(sink: ConfSink) {
        DispatchQueue.main.async {
            self.sink = sink
            // `.conf` has no system type of its own, so any file is allowed and the parser is the judge.
            let types: [UTType] = [UTType(filenameExtension: "conf"), .plainText, .data].compactMap { $0 }
            let picker = UIDocumentPickerViewController(forOpeningContentTypes: types, asCopy: true)
            picker.delegate = self
            picker.allowsMultipleSelection = false
            Self.topController()?.present(picker, animated: true)
        }
    }

    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        let text = urls.first.flatMap { try? String(contentsOf: $0, encoding: .utf8) }
        finish(text)
    }

    func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) { finish(nil) }

    private func finish(_ text: String?) {
        let s = sink
        sink = nil
        s?.deliver(text: text)
    }

    private static func topController() -> UIViewController? {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first { $0.activationState == .foregroundActive }
        var top = scene?.windows.first(where: \.isKeyWindow)?.rootViewController
        while let next = top?.presentedViewController { top = next }
        return top
    }
}
