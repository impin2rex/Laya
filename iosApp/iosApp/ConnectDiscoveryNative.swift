import Foundation
import LayaKit

/// Laya Connect's Bonjour browsing: finds `_laya._tcp` devices on the Wi-Fi and hands Kotlin each
/// one's id (from its TXT record) and host. Main thread, only while Kotlin asks (the output drawer).
final class ConnectDiscoveryNativeImpl: NSObject, ConnectDiscoveryNative, NetServiceBrowserDelegate, NetServiceDelegate {
    private var listener: ConnectDiscoveryListener?
    private var browser: NetServiceBrowser?
    /// Held while they resolve: a NetService nobody holds resolves nothing.
    private var resolving: [NetService] = []

    func setListener(listener__ listener: ConnectDiscoveryListener?) { self.listener = listener }

    func browse(active: Bool) {
        browser?.stop()
        browser = nil
        resolving.forEach { $0.stop() }
        resolving.removeAll()
        guard active else { return }
        let b = NetServiceBrowser()
        b.delegate = self
        b.searchForServices(ofType: "_laya._tcp.", inDomain: "local.")
        browser = b
    }

    func netServiceBrowser(_ browser: NetServiceBrowser, didFind service: NetService, moreComing: Bool) {
        service.delegate = self
        resolving.append(service)
        service.resolve(withTimeout: 5)
    }

    func netServiceBrowser(_ browser: NetServiceBrowser, didRemove service: NetService, moreComing: Bool) {
        listener?.onLost(name: service.name)
    }

    func netServiceDidResolveAddress(_ sender: NetService) {
        defer { resolving.removeAll { $0 === sender } }
        guard let host = sender.hostName, sender.port > 0, let data = sender.txtRecordData() else { return }
        let txt = NetService.dictionary(fromTXTRecord: data)
        func text(_ key: String) -> String? { txt[key].flatMap { String(data: $0, encoding: .utf8) } }
        guard let id = text("id"), !id.isEmpty else { return }
        listener?.onFound(id: id, name: sender.name, form: text("form") ?? "phone", host: host, port: Int32(sender.port))
    }

    func netService(_ sender: NetService, didNotResolve errorDict: [String: NSNumber]) {
        resolving.removeAll { $0 === sender }
    }
}
