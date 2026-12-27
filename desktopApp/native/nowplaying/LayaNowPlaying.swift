// The macOS half of the system's media controls: Control Center's and the lock screen's Now
// Playing card, the keyboard's media keys, and headphone buttons. Apple's MediaPlayer framework,
// built into liblaya_nowplaying.dylib and called from the JVM through JNA (DesktopMacMedia.kt),
// so the API is plain C.

import AppKit
import MediaPlayer

/// command: 0 play, 1 pause, 2 next, 3 previous, 4 stop, 5 play/pause, 6 seek (to `seconds`).
public typealias LayaNowPlayingCallback = @convention(c) (_ command: Int32, _ seconds: Double) -> Void

/// Main thread only, all of it.
private final class NowPlaying {
    static let shared = NowPlaying()

    private var info: [String: Any] = [:]
    private var artUrl = ""
    private var artTask: URLSessionDataTask?
    private var commands: [MPRemoteCommand] = []

    func start(_ callback: @escaping LayaNowPlayingCallback) {
        stop()
        let center = MPRemoteCommandCenter.shared()
        let buttons: [(MPRemoteCommand, Int32)] = [
            (center.playCommand, 0),
            (center.pauseCommand, 1),
            (center.nextTrackCommand, 2),
            (center.previousTrackCommand, 3),
            (center.stopCommand, 4),
            (center.togglePlayPauseCommand, 5),
        ]
        for (command, id) in buttons {
            command.addTarget { _ in
                callback(id, 0)
                return .success
            }
        }
        center.changePlaybackPositionCommand.addTarget { event in
            guard let event = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            callback(6, event.positionTime)
            return .success
        }
        commands = buttons.map { $0.0 } + [center.changePlaybackPositionCommand]
    }

    func stop() {
        commands.forEach { $0.removeTarget(nil) }
        commands = []
        clear()
    }

    func clear() {
        artTask?.cancel()
        artTask = nil
        artUrl = ""
        info = [:]
        let center = MPNowPlayingInfoCenter.default()
        center.nowPlayingInfo = nil
        center.playbackState = .stopped
    }

    func update(_ next: [String: Any], art: String, playing: Bool) {
        // Told after stop(): nothing left to answer the buttons the card would show.
        guard !commands.isEmpty else { return }
        let artwork = art == artUrl ? info[MPMediaItemPropertyArtwork] : nil
        info = next
        info[MPMediaItemPropertyArtwork] = artwork
        let center = MPNowPlayingInfoCenter.default()
        center.nowPlayingInfo = info
        // macOS has no audio session to read this from; without it the card never appears.
        center.playbackState = playing ? .playing : .paused
        // Asked again on the next update if the last try failed.
        if artwork == nil, art != artUrl || artTask == nil { loadArt(art) }
    }

    private func loadArt(_ art: String) {
        artTask?.cancel()
        artTask = nil
        artUrl = art
        guard !art.isEmpty, let url = art.hasPrefix("/") ? URL(fileURLWithPath: art) : URL(string: art) else { return }
        let task = URLSession.shared.dataTask(with: url) { data, _, _ in
            let image = data.flatMap { NSImage(data: $0) }
            DispatchQueue.main.async {
                guard self.artUrl == art else { return }
                self.artTask = nil
                guard let image, image.size.width > 0 else { return }
                self.info[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
                // The card's clock runs from when it is told, so the position is brought up to date.
                let center = MPNowPlayingInfoCenter.default()
                self.info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = self.elapsedNow()
                self.stamp = ProcessInfo.processInfo.systemUptime
                center.nowPlayingInfo = self.info
            }
        }
        artTask = task
        task.resume()
    }

    var stamp = ProcessInfo.processInfo.systemUptime

    private func elapsedNow() -> Double {
        let elapsed = info[MPNowPlayingInfoPropertyElapsedPlaybackTime] as? Double ?? 0
        let rate = info[MPNowPlayingInfoPropertyPlaybackRate] as? Double ?? 0
        return elapsed + (ProcessInfo.processInfo.systemUptime - stamp) * rate
    }
}

@_cdecl("laya_nowplaying_start")
public func laya_nowplaying_start(_ callback: @escaping LayaNowPlayingCallback) {
    DispatchQueue.main.async { NowPlaying.shared.start(callback) }
}

@_cdecl("laya_nowplaying_stop")
public func laya_nowplaying_stop() {
    DispatchQueue.main.async { NowPlaying.shared.stop() }
}

/// No track: the card goes away.
@_cdecl("laya_nowplaying_clear")
public func laya_nowplaying_clear() {
    DispatchQueue.main.async { NowPlaying.shared.clear() }
}

/// `art`: a file or web address, or empty. `rate`: how fast the position is moving, 0 while it isn't.
@_cdecl("laya_nowplaying_update")
public func laya_nowplaying_update(
    _ title: UnsafePointer<CChar>,
    _ artist: UnsafePointer<CChar>,
    _ album: UnsafePointer<CChar>,
    _ art: UnsafePointer<CChar>,
    _ playing: Int32,
    _ position: Double,
    _ duration: Double,
    _ rate: Double
) {
    var info: [String: Any] = [
        MPMediaItemPropertyTitle: String(cString: title),
        MPMediaItemPropertyArtist: String(cString: artist),
        MPMediaItemPropertyAlbumTitle: String(cString: album),
        MPNowPlayingInfoPropertyMediaType: MPNowPlayingInfoMediaType.audio.rawValue,
        MPNowPlayingInfoPropertyElapsedPlaybackTime: position,
        MPNowPlayingInfoPropertyPlaybackRate: rate,
    ]
    if duration > 0 { info[MPMediaItemPropertyPlaybackDuration] = duration }
    let art = String(cString: art)
    let stamp = ProcessInfo.processInfo.systemUptime
    DispatchQueue.main.async {
        NowPlaying.shared.stamp = stamp
        NowPlaying.shared.update(info, art: art, playing: playing != 0)
    }
}
