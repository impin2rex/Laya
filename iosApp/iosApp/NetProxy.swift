import Foundation

/// The connection setup's proxy, for the sessions that carry the audio (ChunkedResourceLoader, StreamCache,
/// HlsAssembly). The browse traffic is Kotlin's (shared/.../platform/IosProxy.kt) and decides the same way from the
/// same stored keys: AppSettings.KEY_PROXY_SCOPE / KEY_CUSTOM_PROXY, and IosProxy.KEY_WG_ACTIVE.
enum NetProxy {
    /// wireguard-go's HTTP proxy on loopback; IosProxy.LOCAL_PORT in Kotlin.
    static let localPort = 18090

    /// Audio goes through the proxy only for "Everything"; "Lists only" leaves it direct.
    static func endpoint() -> (host: String, port: Int)? {
        let d = UserDefaults.standard
        guard d.string(forKey: "net_proxy_scope") == "everything" else { return nil }
        let custom = (d.string(forKey: "net_custom_proxy") ?? "").trimmingCharacters(in: .whitespaces)
        if !custom.isEmpty {
            let bare = custom.replacingOccurrences(of: "http://", with: "").trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            if let colon = bare.lastIndex(of: ":"), let port = Int(bare[bare.index(after: colon)...]), colon != bare.startIndex {
                return (String(bare[..<colon]), port)
            }
        }
        return d.bool(forKey: "net_wg_active") ? ("127.0.0.1", localPort) : nil
    }

    /// Routes a session through the proxy when one is set up. Call before the URLSession is created.
    static func apply(to config: URLSessionConfiguration) {
        guard let p = endpoint() else { return }
        config.connectionProxyDictionary = [
            "HTTPEnable": 1, "HTTPProxy": p.host, "HTTPPort": p.port,
            "HTTPSEnable": 1, "HTTPSProxy": p.host, "HTTPSPort": p.port,
            // The phone's own network never goes out and back.
            "ExceptionsList": ["localhost", "127.0.0.1", "*.local", "10.*", "192.168.*", "172.16.*"],
        ]
    }
}
