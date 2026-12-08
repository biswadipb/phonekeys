// PhoneKeys receiver core: listens on the local network for the PhoneKeys Android app
// and types what it sends. Shared by the menu bar app and the command-line receiver.

import Foundation
import Network
import CoreGraphics
import ApplicationServices

// MARK: - Key mapping (US ANSI virtual key codes)

private let namedKeys: [String: CGKeyCode] = [
    "return": 36, "enter": 76, "super": 55, "tab": 48, "space": 49, "backspace": 51, "escape": 53,
    "forwarddelete": 117, "home": 115, "end": 119, "pageup": 116, "pagedown": 121,
    "left": 123, "right": 124, "down": 125, "up": 126,
    "f1": 122, "f2": 120, "f3": 99, "f4": 118, "f5": 96, "f6": 97,
    "f7": 98, "f8": 100, "f9": 101, "f10": 109, "f11": 103, "f12": 111,
]

private let baseChars: [Character: CGKeyCode] = [
    "a": 0, "s": 1, "d": 2, "f": 3, "h": 4, "g": 5, "z": 6, "x": 7, "c": 8, "v": 9,
    "b": 11, "q": 12, "w": 13, "e": 14, "r": 15, "y": 16, "t": 17, "1": 18, "2": 19,
    "3": 20, "4": 21, "6": 22, "5": 23, "=": 24, "9": 25, "7": 26, "-": 27, "8": 28,
    "0": 29, "]": 30, "o": 31, "u": 32, "[": 33, "i": 34, "p": 35, "l": 37, "j": 38,
    "'": 39, "k": 40, ";": 41, "\\": 42, ",": 43, "/": 44, "n": 45, "m": 46, ".": 47,
    "`": 50, " ": 49,
]

private let shiftedChars: [Character: Character] = [
    "~": "`", "!": "1", "@": "2", "#": "3", "$": "4", "%": "5", "^": "6", "&": "7",
    "*": "8", "(": "9", ")": "0", "_": "-", "+": "=", "{": "[", "}": "]", "|": "\\",
    ":": ";", "\"": "'", "<": ",", ">": ".", "?": "/",
]

/// The physical key for a character plus whether Shift is needed.
private func keyFor(_ ch: Character) -> (CGKeyCode, Bool)? {
    if let code = baseChars[ch] { return (code, false) }
    if let base = shiftedChars[ch], let code = baseChars[base] { return (code, true) }
    let lower = Character(ch.lowercased())
    if lower != ch, let code = baseChars[lower] { return (code, true) }
    return nil
}

private func flags(from mods: [String]) -> CGEventFlags {
    var f: CGEventFlags = []
    for m in mods {
        switch m {
        case "cmd", "super", "win": f.insert(.maskCommand)
        case "shift": f.insert(.maskShift)
        case "alt", "option": f.insert(.maskAlternate)
        case "ctrl": f.insert(.maskControl)
        case "fn": f.insert(.maskSecondaryFn)
        default: break
        }
    }
    return f
}

// MARK: - Typing

public enum Typist {
    private static let source = CGEventSource(stateID: .hidSystemState)

    /// Whether macOS lets this program type into other apps.
    public static var allowed: Bool { AXIsProcessTrusted() }

    /// Ask macOS for permission (shows the system dialog once).
    public static func requestPermission() {
        let opts = [kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String: true] as CFDictionary
        _ = AXIsProcessTrustedWithOptions(opts)
    }

    private static func post(_ code: CGKeyCode, flags: CGEventFlags, unicode: [UniChar]? = nil) {
        for down in [true, false] {
            guard let e = CGEvent(keyboardEventSource: source, virtualKey: code, keyDown: down) else { continue }
            e.flags = flags
            if let u = unicode { e.keyboardSetUnicodeString(stringLength: u.count, unicodeString: u) }
            e.post(tap: .cghidEventTap)
        }
        usleep(1500)
    }

    public static func type(_ text: String) {
        for ch in text {
            switch ch {
            case "\n", "\r", "\r\n": post(namedKeys["return"]!, flags: [])
            case "\t": post(namedKeys["tab"]!, flags: [])
            default:
                let utf16 = Array(String(ch).utf16)
                if let (code, shift) = keyFor(ch) {
                    post(code, flags: shift ? .maskShift : [], unicode: utf16)
                } else {
                    // No physical key (emoji, accents, other scripts): send the character itself.
                    post(0, flags: [], unicode: utf16)
                }
            }
        }
    }

    /// Returns false for keys it doesn't know.
    @discardableResult
    public static func press(_ key: String, mods: [String]) -> Bool {
        var f = flags(from: mods)
        if let code = namedKeys[key.lowercased()] {
            post(code, flags: f)
        } else if key.count == 1, let ch = key.first, let (code, shift) = keyFor(ch) {
            if shift { f.insert(.maskShift) }
            post(code, flags: f)
        } else {
            return false
        }
        return true
    }
}

// MARK: - Server

public final class PhoneKeysServer {
    public enum Event {
        case ready(port: UInt16)
        case failed(String)
        case connected(String)
        case wrongPin(String)
        case disconnected(String)
        case unknownKey(String)
    }

    public let port: UInt16
    public var pin: String
    public let computerName = Host.current().localizedName ?? "Mac"
    /// Called on the main queue.
    public var onEvent: ((Event) -> Void)?
    /// Phones that entered the right PIN and are still connected.
    public var connectedPhones: [String] { clients.filter { $0.authed }.map { $0.name } }

    private var listener: NWListener?
    private var clients: [Client] = []

    public init(port: UInt16 = 5050, pin: String) {
        self.port = port
        self.pin = pin
    }

    public static func randomPin() -> String { String(format: "%06d", Int.random(in: 0...999_999)) }

    public func start() {
        let tcp = NWProtocolTCP.Options()
        tcp.noDelay = true
        let params = NWParameters(tls: nil, tcp: tcp)
        params.includePeerToPeer = true
        guard let nwPort = NWEndpoint.Port(rawValue: port),
              let l = try? NWListener(using: params, on: nwPort) else {
            onEvent?(.failed("Could not use port \(port). Is PhoneKeys already running?"))
            return
        }
        l.service = NWListener.Service(name: computerName, type: "_phonekeys._tcp")
        l.newConnectionHandler = { [weak self] conn in
            guard let self else { return }
            let c = Client(conn, server: self)
            self.clients.append(c)
            c.start()
        }
        l.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            switch state {
            case .ready: self.onEvent?(.ready(port: self.port))
            case .failed(let err): self.onEvent?(.failed("Network error: \(err)"))
            default: break
            }
        }
        l.start(queue: .main)
        listener = l
    }

    /// Disconnect every phone (e.g. after changing the PIN).
    public func disconnectAll() {
        for c in clients { c.conn.cancel() }
    }

    public func stop() {
        disconnectAll()
        listener?.cancel()
        listener = nil
    }

    fileprivate func remove(_ c: Client) { clients.removeAll { $0 === c } }
    fileprivate func emit(_ e: Event) { onEvent?(e) }

    /// This computer's IPv4 addresses on Wi‑Fi / Ethernet.
    public static func localAddresses() -> [String] {
        var result: [String] = []
        var ifaddr: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifaddr) == 0, let first = ifaddr else { return [] }
        defer { freeifaddrs(ifaddr) }
        for ptr in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let ifa = ptr.pointee
            guard let addr = ifa.ifa_addr, addr.pointee.sa_family == UInt8(AF_INET) else { continue }
            guard String(cString: ifa.ifa_name).hasPrefix("en") else { continue }
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            if getnameinfo(addr, socklen_t(addr.pointee.sa_len), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST) == 0 {
                result.append(String(cString: host))
            }
        }
        return result
    }
}

private final class Client {
    let conn: NWConnection
    weak var server: PhoneKeysServer?
    var buffer = Data()
    var authed = false
    let name: String

    init(_ conn: NWConnection, server: PhoneKeysServer) {
        self.conn = conn
        self.server = server
        if case let .hostPort(host, _) = conn.endpoint {
            var h = "\(host)"
            if let pct = h.firstIndex(of: "%") { h = String(h[..<pct]) }   // drop "%en0"
            if h.hasPrefix("::ffff:") { h = String(h.dropFirst(7)) }
            name = h
        } else {
            name = "\(conn.endpoint)"
        }
    }

    func start() {
        conn.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            switch state {
            case .failed, .cancelled: self.finish()
            default: break
            }
        }
        conn.start(queue: .main)
        receive()
    }

    func receive() {
        conn.receive(minimumIncompleteLength: 1, maximumLength: 65536) { [weak self] data, _, done, error in
            guard let self else { return }
            if let data { self.buffer.append(data); self.drain() }
            if done || error != nil { self.conn.cancel(); return }
            if self.buffer.count > 1_000_000 { self.conn.cancel(); return }
            self.receive()
        }
    }

    func drain() {
        while let nl = buffer.firstIndex(of: 0x0A) {
            let line = buffer[buffer.startIndex..<nl]
            buffer.removeSubrange(buffer.startIndex...nl)
            guard let obj = try? JSONSerialization.jsonObject(with: line) as? [String: Any],
                  let type = obj["type"] as? String else { continue }
            handle(type, obj)
        }
    }

    func handle(_ type: String, _ obj: [String: Any]) {
        guard let server else { return }
        if !authed {
            guard type == "auth" else { return }
            if (obj["pin"] as? String) == server.pin {
                authed = true
                send(["type": "auth", "ok": true, "os": "mac"])
                server.emit(.connected(name))
            } else {
                server.emit(.wrongPin(name))
                // Slow down guessing, then drop the connection.
                DispatchQueue.main.asyncAfter(deadline: .now() + 1) {
                    self.send(["type": "auth", "ok": false, "error": "Wrong PIN"])
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { self.conn.cancel() }
                }
            }
            return
        }
        switch type {
        case "text":
            if let t = obj["text"] as? String { Typist.type(t) }
        case "key":
            if let k = obj["key"] as? String, !Typist.press(k, mods: obj["mods"] as? [String] ?? []) {
                server.emit(.unknownKey(k))
            }
        case "ping":
            send(["type": "pong"])
        default:
            break
        }
    }

    func send(_ obj: [String: Any]) {
        guard var data = try? JSONSerialization.data(withJSONObject: obj) else { return }
        data.append(0x0A)
        conn.send(content: data, completion: .contentProcessed { _ in })
    }

    func finish() {
        let wasAuthed = authed
        authed = false
        server?.remove(self)
        if wasAuthed { server?.emit(.disconnected(name)) }
    }
}
