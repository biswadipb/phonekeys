// PhoneKeys command-line receiver (the menu bar app does the same thing with a window).
// Build: ./build.sh cli    Run: ./phonekeys-server    (optional: PHONEKEYS_PORT=5050)
//
// Needs Accessibility permission for the app you run it from (e.g. Terminal):
// System Settings → Privacy & Security → Accessibility.

import Foundation

setvbuf(stdout, nil, _IOLBF, 0)

let port = UInt16(ProcessInfo.processInfo.environment["PHONEKEYS_PORT"] ?? "") ?? 5050
let server = PhoneKeysServer(port: port, pin: PhoneKeysServer.randomPin())

if isatty(0) != 0 { if !Typist.allowed { Typist.requestPermission() } }
if !Typist.allowed {
    print("""
    ⚠️  Accessibility permission is missing, so keystrokes will be ignored by macOS.
        Open System Settings → Privacy & Security → Accessibility and enable the app
        you launched this from (Terminal, iTerm, …). Then restart this program.
    """)
}

server.onEvent = { event in
    switch event {
    case .ready(let port):
        let ips = PhoneKeysServer.localAddresses().joined(separator: ", ")
        print("""

        PhoneKeys is running on “\(server.computerName)”
            Address: \(ips.isEmpty ? "unknown" : ips)   Port: \(port)
            PIN:     \(server.pin)

        Open PhoneKeys on your Android phone (same Wi‑Fi), pick this Mac, enter the PIN.
        Press Ctrl+C to stop.

        """)
    case .failed(let msg): print(msg); exit(1)
    case .connected(let who): print("Connected: \(who)")
    case .wrongPin(let who): print("Wrong PIN from \(who)")
    case .disconnected(let who): print("Disconnected: \(who)")
    case .unknownKey(let k): print("Unknown key: \(k)")
    }
}
server.start()

signal(SIGINT) { _ in print("\nStopped."); exit(0) }
dispatchMain()
