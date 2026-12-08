// PhoneKeys Mac receiver
// Listens on the local network for the PhoneKeys Android app and types what it sends.
//
// Build:  swiftc -O PhoneKeysServer.swift -o phonekeys-server
// Run:    ./phonekeys-server            (optional: PHONEKEYS_PORT=5050)
//
// Needs Accessibility permission for the app you run it from (e.g. Terminal):
// System Settings → Privacy & Security → Accessibility.

import Foundation
import Network
import CoreGraphics
import ApplicationServices

setvbuf(stdout, nil, _IOLBF, 0)

let port = UInt16(ProcessInfo.processInfo.environment["PHONEKEYS_PORT"] ?? "") ?? 5050
let pin = String(format: "%06d", Int.random(in: 0...999_999))
let serviceType = "_phonekeys._tcp"

// MARK: - Accessibility

// Only show the system prompt when run interactively from a terminal.
let axOptions = [kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String: isatty(0) != 0] as CFDictionary
if !AXIsProcessTrustedWithOptions(axOptions) {
    print("""
    ⚠️  Accessibility permission is missing, so keystrokes will be ignored by macOS.
        Open System Settings → Privacy & Security → Accessibility and enable the app
        you launched this from (Terminal, iTerm, …). Then restart this program.
    """)
}

// MARK: - Key mapping (US ANSI virtual key codes)

let namedKeys: [String: CGKeyCode] = [
    "return": 36, "enter": 76, "super": 55, "tab": 48, "space": 49, "backspace": 51, "escape": 53,
    "forwarddelete": 117, "home": 115, "end": 119, "pageup": 116, "pagedown": 121,
    "left": 123, "right": 124, "down": 125, "up": 126,
    "f1": 122, "f2": 120, "f3": 99, "f4": 118, "f5": 96, "f6": 97,
    "f7": 98, "f8": 100, "f9": 101, "f10": 109, "f11": 103, "f12": 111,
]

let baseChars: [Character: CGKeyCode] = [
    "a": 0, "s": 1, "d": 2, "f": 3, "h": 4, "g": 5, "z": 6, "x": 7, "c": 8, "v": 9,
    "b": 11, "q": 12, "w": 13, "e": 14, "r": 15, "y": 16, "t": 17, "1": 18, "2": 19,
    "3": 20, "4": 21, "6": 22, "5": 23, "=": 24, "9": 25, "7": 26, "-": 27, "8": 28,
    "0": 29, "]": 30, "o": 31, "u": 32, "[": 33, "i": 34, "p": 35, "l": 37, "j": 38,
    "'": 39, "k": 40, ";": 41, "\\": 42, ",": 43, "/": 44, "n": 45, "m": 46, ".": 47,
    "`": 50, " ": 49,
]

let shiftedChars: [Character: Character] = [
    "~": "`", "!": "1", "@": "2", "#": "3", "$": "4", "%": "5", "^": "6", "&": "7",
    "*": "8", "(": "9", ")": "0", "_": "-", "+": "=", "{": "[", "}": "]", "|": "\\",
    ":": ";", "\"": "'", "<": ",", ">": ".", "?": "/",
]

/// Returns the physical key for a character plus whether Shift is needed.
func keyFor(_ ch: Character) -> (CGKeyCode, Bool)? {
    if let code = baseChars[ch] { return (code, false) }
    if let base = shiftedChars[ch], let code = baseChars[base] { return (code, true) }
    let lower = Character(ch.lowercased())
    if lower != ch, let code = baseChars[lower] { return (code, true) }
    return nil
}

func flags(from mods: [String]) -> CGEventFlags {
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

// MARK: - Event injection

let eventSource = CGEventSource(stateID: .hidSystemState)

func post(_ code: CGKeyCode, flags: CGEventFlags, unicode: [UniChar]? = nil) {
    for down in [true, false] {
        guard let e = CGEvent(keyboardEventSource: eventSource, virtualKey: code, keyDown: down) else { continue }
        e.flags = flags
        if let u = unicode { e.keyboardSetUnicodeString(stringLength: u.count, unicodeString: u) }
        e.post(tap: .cghidEventTap)
    }
    usleep(1500)
}

func typeText(_ text: String) {
    for ch in text {
        switch ch {
        case "\n", "\r", "\r\n": post(namedKeys["return"]!, flags: [])
        case "\t": post(namedKeys["tab"]!, flags: [])
        default:
            let utf16 = Array(String(ch).utf16)
            if let (code, shift) = keyFor(ch) {
                post(code, flags: shift ? .maskShift : [], unicode: utf16)
            } else {
                // Characters with no physical key (emoji, accents, other scripts)
                post(0, flags: [], unicode: utf16)
            }
        }
    }
}

func pressKey(_ key: String, mods: [String]) {
    var f = flags(from: mods)
    if let code = namedKeys[key.lowercased()] {
        post(code, flags: f)
    } else if key.count == 1, let ch = key.first, let (code, shift) = keyFor(ch) {
        if shift { f.insert(.maskShift) }
        post(code, flags: f)
    } else {
        print("Unknown key: \(key)")
    }
}

// MARK: - Networking

final class Client {
    let conn: NWConnection
    var buffer = Data()
    var authed = false
    let name: String

    init(_ conn: NWConnection) {
        self.conn = conn
        self.name = "\(conn.endpoint)"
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
        if !authed {
            guard type == "auth" else { return }
            if (obj["pin"] as? String) == pin {
                authed = true
                send(["type": "auth", "ok": true, "os": "mac"])
                print("✅ Connected: \(name)")
            } else {
                print("❌ Wrong PIN from \(name)")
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
            if let t = obj["text"] as? String { typeText(t) }
        case "key":
            if let k = obj["key"] as? String { pressKey(k, mods: obj["mods"] as? [String] ?? []) }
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
        if authed { print("👋 Disconnected: \(name)") }
        clients.removeAll { $0 === self }
    }
}

var clients: [Client] = []

let tcp = NWProtocolTCP.Options()
tcp.noDelay = true
let params = NWParameters(tls: nil, tcp: tcp)
params.includePeerToPeer = true

guard let nwPort = NWEndpoint.Port(rawValue: port),
      let listener = try? NWListener(using: params, on: nwPort) else {
    print("Could not listen on port \(port). Is another copy already running?")
    exit(1)
}

let macName = Host.current().localizedName ?? "Mac"
listener.service = NWListener.Service(name: macName, type: serviceType)
listener.newConnectionHandler = { conn in
    let c = Client(conn)
    clients.append(c)
    c.start()
}
listener.stateUpdateHandler = { state in
    switch state {
    case .ready:
        let ips = localIPv4Addresses().joined(separator: ", ")
        print("""

        ⌨️  PhoneKeys is running on “\(macName)”
            Address: \(ips.isEmpty ? "unknown" : ips)   Port: \(port)
            PIN:     \(pin)

        Open PhoneKeys on your Android phone (same Wi‑Fi), pick this Mac, enter the PIN.
        Press Ctrl+C to stop.

        """)
    case .failed(let err):
        print("Listener failed: \(err)")
        exit(1)
    default: break
    }
}
listener.start(queue: .main)

func localIPv4Addresses() -> [String] {
    var result: [String] = []
    var ifaddr: UnsafeMutablePointer<ifaddrs>?
    guard getifaddrs(&ifaddr) == 0, let first = ifaddr else { return [] }
    defer { freeifaddrs(ifaddr) }
    for ptr in sequence(first: first, next: { $0.pointee.ifa_next }) {
        let ifa = ptr.pointee
        guard let addr = ifa.ifa_addr, addr.pointee.sa_family == UInt8(AF_INET) else { continue }
        let name = String(cString: ifa.ifa_name)
        guard name.hasPrefix("en") else { continue }
        var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
        if getnameinfo(addr, socklen_t(addr.pointee.sa_len), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST) == 0 {
            result.append(String(cString: host))
        }
    }
    return result
}

signal(SIGINT) { _ in print("\nStopped."); exit(0) }
dispatchMain()
