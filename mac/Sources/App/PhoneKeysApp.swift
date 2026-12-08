// PhoneKeys for Mac: a menu bar app that receives keystrokes from the PhoneKeys Android app.
// Build with ./build.sh (makes PhoneKeys.app).

import AppKit
import ServiceManagement

@main
final class AppDelegate: NSObject, NSApplicationDelegate, NSMenuDelegate {
    static func main() {
        let app = NSApplication.shared
        let delegate = AppDelegate()
        app.delegate = delegate
        app.setActivationPolicy(.accessory)   // menu bar only, no Dock icon
        app.run()
    }

    private var server: PhoneKeysServer!
    private var statusItem: NSStatusItem!
    private var window: NSWindow?
    private var status = "Starting…"
    private var failed = false

    // Window labels that change
    private let statusLabel = NSTextField(labelWithString: "")
    private let pinLabel = NSTextField(labelWithString: "")
    private let instructions = NSTextField(wrappingLabelWithString: "")
    private let addressLabel = NSTextField(labelWithString: "")
    private let permissionLabel = NSTextField(wrappingLabelWithString: "")
    private let permissionButton = NSButton(title: "Allow typing…", target: nil, action: nil)
    private let loginCheckbox = NSButton(checkboxWithTitle: "Open PhoneKeys when I log in", target: nil, action: nil)

    private var pin: String {
        get {
            if let p = UserDefaults.standard.string(forKey: "pin"), p.count == 6 { return p }
            let p = PhoneKeysServer.randomPin()
            UserDefaults.standard.set(p, forKey: "pin")
            return p
        }
        set { UserDefaults.standard.set(newValue, forKey: "pin") }
    }

    // MARK: - Lifecycle

    func applicationDidFinishLaunching(_ note: Notification) {
        server = PhoneKeysServer(pin: pin)
        server.onEvent = { [weak self] e in self?.handle(e) }
        server.start()

        statusItem = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
        let menu = NSMenu()
        menu.delegate = self
        statusItem.menu = menu
        updateIcon()

        // Keep the permission status current while the user flips the switch in System Settings.
        Timer.scheduledTimer(withTimeInterval: 1.5, repeats: true) { [weak self] _ in self?.refresh() }

        showWindow()
        if let path = ProcessInfo.processInfo.environment["PHONEKEYS_SNAPSHOT"] {
            // Developer aid: save a picture of the window (for README screenshots) and quit.
            DispatchQueue.main.asyncAfter(deadline: .now() + 1) { [weak self] in self?.snapshot(to: path) }
            return
        }
        if !Typist.allowed { Typist.requestPermission() }
    }

    private func snapshot(to path: String) {
        guard let view = window?.contentView, let frameView = view.superview,
              let rep = frameView.bitmapImageRepForCachingDisplay(in: frameView.bounds) else { exit(1) }
        frameView.cacheDisplay(in: frameView.bounds, to: rep)
        try? rep.representation(using: .png, properties: [:])?.write(to: URL(fileURLWithPath: path))
        exit(0)
    }

    func applicationShouldHandleReopen(_ sender: NSApplication, hasVisibleWindows: Bool) -> Bool {
        showWindow()
        return true
    }

    private func handle(_ e: PhoneKeysServer.Event) {
        switch e {
        case .ready: failed = false
        case .failed(let msg): failed = true; status = msg
        case .wrongPin(let who): flash("Wrong PIN from \(who)")
        case .connected, .disconnected, .unknownKey: break
        }
        refresh()
    }

    private func flash(_ text: String) {
        statusLabel.stringValue = text
        statusLabel.textColor = .systemOrange
        DispatchQueue.main.asyncAfter(deadline: .now() + 3) { [weak self] in self?.refresh() }
    }

    // MARK: - State

    private var phones: [String] { server?.connectedPhones ?? [] }

    private var statusText: String {
        if failed { return status }
        if let p = phones.first { return phones.count == 1 ? "Phone connected (\(p))" : "\(phones.count) phones connected" }
        return "Waiting for your phone"
    }

    private var addressText: String {
        let ips = PhoneKeysServer.localAddresses()
        return ips.isEmpty ? "Not on Wi‑Fi" : "Address \(ips.joined(separator: ", "))   ·   port \(server.port)"
    }

    private var spacedPin: String { String(pin.prefix(3)) + " " + String(pin.suffix(3)) }

    private func updateIcon() {
        guard let button = statusItem?.button else { return }
        let name = phones.isEmpty ? "keyboard" : "keyboard.fill"
        let img = NSImage(systemSymbolName: name, accessibilityDescription: "PhoneKeys")
        img?.isTemplate = true
        button.image = img
        button.toolTip = "PhoneKeys: \(statusText)"
    }

    private func refresh() {
        updateIcon()
        guard window != nil else { return }
        statusLabel.stringValue = statusText
        statusLabel.textColor = failed ? .systemRed : (phones.isEmpty ? .secondaryLabelColor : .systemGreen)
        pinLabel.stringValue = spacedPin
        instructions.stringValue = "On your Android phone, open PhoneKeys, pick “\(server.computerName)” and enter this PIN:"
        addressLabel.stringValue = addressText
        if Typist.allowed {
            permissionLabel.stringValue = "✓  Allowed to type into your apps."
            permissionLabel.textColor = .systemGreen
            permissionButton.isHidden = true
        } else {
            permissionLabel.stringValue = "PhoneKeys needs permission to type. Click the button, then turn on PhoneKeys in Accessibility."
            permissionLabel.textColor = .systemOrange
            permissionButton.isHidden = false
        }
        loginCheckbox.state = openAtLogin ? .on : .off
    }

    // MARK: - Window

    @objc private func showWindow() {
        if window == nil { window = makeWindow() }
        refresh()
        window?.center()
        window?.makeKeyAndOrderFront(nil)
        NSApp.activate(ignoringOtherApps: true)
    }

    private func makeWindow() -> NSWindow {
        let w = NSWindow(contentRect: NSRect(x: 0, y: 0, width: 440, height: 420),
                         styleMask: [.titled, .closable, .miniaturizable], backing: .buffered, defer: false)
        w.title = "PhoneKeys"
        w.isReleasedWhenClosed = false

        let title = NSTextField(labelWithString: "PhoneKeys")
        title.font = .systemFont(ofSize: 26, weight: .bold)
        statusLabel.font = .systemFont(ofSize: 13, weight: .medium)

        instructions.font = .systemFont(ofSize: 13)
        instructions.preferredMaxLayoutWidth = 380

        pinLabel.font = .monospacedDigitSystemFont(ofSize: 54, weight: .semibold)
        pinLabel.isSelectable = true
        addressLabel.font = .systemFont(ofSize: 12)
        addressLabel.textColor = .secondaryLabelColor

        let copy = NSButton(title: "Copy PIN", target: self, action: #selector(copyPin))
        let newPin = NSButton(title: "New PIN", target: self, action: #selector(makeNewPin))
        let pinButtons = NSStackView(views: [copy, newPin])
        pinButtons.spacing = 8

        permissionLabel.font = .systemFont(ofSize: 12)
        permissionLabel.preferredMaxLayoutWidth = 380
        permissionButton.target = self
        permissionButton.action = #selector(openAccessibility)
        permissionButton.bezelColor = .controlAccentColor
        permissionButton.keyEquivalent = "\r"

        loginCheckbox.target = self
        loginCheckbox.action = #selector(toggleLogin)
        loginCheckbox.isHidden = !loginSupported

        let foot = NSTextField(wrappingLabelWithString:
            "Closing this window keeps PhoneKeys running in the menu bar (the keyboard icon at the top of the screen). Quit it from there.")
        foot.font = .systemFont(ofSize: 11)
        foot.textColor = .tertiaryLabelColor
        foot.preferredMaxLayoutWidth = 380

        let stack = NSStackView(views: [title, statusLabel, instructions, pinLabel, addressLabel, pinButtons,
                                        permissionLabel, permissionButton, loginCheckbox, foot])
        stack.orientation = .vertical
        stack.alignment = .leading
        stack.spacing = 10
        stack.setCustomSpacing(2, after: title)
        stack.setCustomSpacing(18, after: statusLabel)
        stack.setCustomSpacing(0, after: pinLabel)
        stack.setCustomSpacing(22, after: pinButtons)
        stack.setCustomSpacing(16, after: permissionButton)
        stack.setCustomSpacing(16, after: loginCheckbox)
        stack.edgeInsets = NSEdgeInsets(top: 24, left: 30, bottom: 24, right: 30)
        stack.translatesAutoresizingMaskIntoConstraints = false

        let content = NSView()
        content.addSubview(stack)
        NSLayoutConstraint.activate([
            stack.leadingAnchor.constraint(equalTo: content.leadingAnchor),
            stack.trailingAnchor.constraint(equalTo: content.trailingAnchor),
            stack.topAnchor.constraint(equalTo: content.topAnchor),
            stack.bottomAnchor.constraint(equalTo: content.bottomAnchor),
            content.widthAnchor.constraint(equalToConstant: 440),
        ])
        w.contentView = content
        return w
    }

    // MARK: - Menu bar menu

    func menuNeedsUpdate(_ menu: NSMenu) {
        menu.removeAllItems()
        func info(_ s: String) { let i = NSMenuItem(title: s, action: nil, keyEquivalent: ""); i.isEnabled = false; menu.addItem(i) }
        func item(_ s: String, _ sel: Selector, _ key: String = "") {
            let i = NSMenuItem(title: s, action: sel, keyEquivalent: key); i.target = self; menu.addItem(i)
        }

        info(statusText)
        let pinItem = NSMenuItem(title: "", action: nil, keyEquivalent: "")
        pinItem.attributedTitle = NSAttributedString(string: "PIN  \(spacedPin)", attributes: [
            .font: NSFont.monospacedDigitSystemFont(ofSize: 20, weight: .semibold)])
        pinItem.isEnabled = false
        menu.addItem(pinItem)
        info(addressText)
        menu.addItem(.separator())
        item("Show PhoneKeys Window", #selector(showWindow))
        item("Copy PIN", #selector(copyPin), "c")
        item("New PIN", #selector(makeNewPin))
        if !Typist.allowed { item("⚠︎  Allow typing (Accessibility)…", #selector(openAccessibility)) }
        if loginSupported {
            let login = NSMenuItem(title: "Open at Login", action: #selector(toggleLogin), keyEquivalent: "")
            login.target = self
            login.state = openAtLogin ? .on : .off
            menu.addItem(login)
        }
        menu.addItem(.separator())
        item("Quit PhoneKeys", #selector(quit), "q")
    }

    // MARK: - Actions

    @objc private func copyPin() {
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(pin, forType: .string)
    }

    @objc private func makeNewPin() {
        pin = PhoneKeysServer.randomPin()
        server.pin = pin
        server.disconnectAll()   // phones must use the new PIN
        refresh()
    }

    @objc private func openAccessibility() {
        Typist.requestPermission()
        if let url = URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility") {
            NSWorkspace.shared.open(url)
        }
    }

    private var loginSupported: Bool { if #available(macOS 13, *) { return true } else { return false } }

    private var openAtLogin: Bool {
        if #available(macOS 13, *) { return SMAppService.mainApp.status == .enabled }
        return false
    }

    @objc private func toggleLogin() {
        guard #available(macOS 13, *) else { return }
        do {
            if openAtLogin { try SMAppService.mainApp.unregister() } else { try SMAppService.mainApp.register() }
        } catch {
            let alert = NSAlert()
            alert.messageText = "Couldn't change “Open at Login”"
            alert.informativeText = "Move PhoneKeys to your Applications folder and try again.\n\n\(error.localizedDescription)"
            alert.runModal()
        }
        refresh()
    }

    @objc private func quit() {
        server.stop()
        NSApp.terminate(nil)
    }
}
