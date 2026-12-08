# PhoneKeys: use your Android phone as a keyboard for your Mac

Two parts:

| Part | Folder | What it does |
|---|---|---|
| Mac receiver | `mac/` | Needed for Wi‑Fi mode only. A small command‑line program. It waits for the phone on your Wi‑Fi and types whatever the phone sends. |
| Android app | `android/` | Uses your phone's normal keyboard (Gboard, Samsung, SwiftKey…) and sends each keystroke to the Mac. |

Two ways to connect:

| | Wi‑Fi | Bluetooth |
|---|---|---|
| Mac software | `phonekeys-server` must be running | None: the phone pairs as a normal Bluetooth keyboard |
| Emoji, accents, other scripts | ✅ | ❌ (US keyboard layout only) |
| Android version | 8.0+ | 9.0+, and the phone maker must allow Bluetooth keyboard mode |
| Security | 6‑digit PIN each session | Standard Bluetooth pairing |

## 1. Mac: run the receiver

```bash
cd mac
swiftc -O PhoneKeysServer.swift -o phonekeys-server   # only needed if you change the code
./phonekeys-server
```

The first time, macOS needs to let it send keystrokes:
**System Settings → Privacy & Security → Accessibility**, then turn on **Terminal** (or iTerm, or whichever app you ran it from). Restart `phonekeys-server` after that.

If macOS asks whether to accept incoming network connections, click **Allow**.

It prints the Mac's name, IP address, port (5050) and the **PIN**.

## 2. Android: build and install the app

1. Install [Android Studio](https://developer.android.com/studio).
2. **File → Open** and choose the `android` folder. Let Gradle sync; it downloads what it needs.
3. On the phone, turn on **Developer options → USB debugging**. Plug in the phone and click **Run ▶**.
   (Or use **Build → Build APK(s)**, then copy `app/build/outputs/apk/debug/app-debug.apk` to the phone.)

Needs Android 8.0 or newer.

## 3. Use it

1. Phone and Mac on the **same Wi‑Fi**.
2. Open **PhoneKeys**. Your Mac shows up under "Macs on this Wi‑Fi". Tap it, or type the IP address.
3. Enter the PIN and tap **Connect**.
4. Type. Everything goes to whichever Mac app is in front.

Extras on the keyboard screen:
- **⌘ ⌥ ⌃ ⇧**: tap one, then a key, to send a combination (for example ⌘ then `c` = copy). Long‑press a modifier to keep it held down.
- **esc, tab, arrows, ⌫, ⏎**
- A scrolling row with Copy, Paste, Undo, Select all, Spotlight (⌘Space), App switch (⌘Tab), Close, New tab, Home/End, Page Up/Down, Forward delete, and F1 to F12.
- Emoji and non‑English characters are typed as Unicode (Wi‑Fi only).

## Bluetooth mode

No Mac receiver needed.

1. In PhoneKeys, tap **Connect over Bluetooth instead** and allow the "Nearby devices" permission.
2. **First time only:** tap **Pair a new Mac**, allow the phone to be visible, then on the Mac open **System Settings → Bluetooth**, find your phone under *Nearby Devices* and click **Connect**. Confirm the code on both devices.
   - If the phone was already paired with this Mac before, remove it on both sides first ("Forget This Device"), then pair again with PhoneKeys open, so the Mac learns it's a keyboard.
   - If the Mac shows *Keyboard Setup Assistant*, choose ANSI or just close it.
3. After that, open the Bluetooth screen and tap your Mac in the paired list. The keyboard screen opens when it connects.

If the screen says the phone "doesn't allow apps to act as a Bluetooth keyboard", the manufacturer has turned off Android's keyboard profile. Use Wi‑Fi instead.

## Troubleshooting

- **The Mac doesn't appear in the list**: type its IP address by hand (the receiver prints it). Some guest or office networks block discovery or device‑to‑device traffic.
- **It connects but nothing gets typed**: Accessibility permission is missing (see step 1). Restart the receiver after you grant it.
- **Words appear only after pressing space**: your keyboard app is holding text back for predictions. PhoneKeys asks keyboards to turn this off, but some ignore it. Try Gboard.
- **Different port**: `PHONEKEYS_PORT=6000 ./phonekeys-server`, then enter 6000 in the app.

## Protocol (if you want to extend it)

TCP, one JSON object per line:

```json
{"type":"auth","pin":"123456"}          // first message; the server replies {"type":"auth","ok":true}
{"type":"text","text":"Hello 👋"}
{"type":"key","key":"c","mods":["cmd"]} // key = a character or return/tab/escape/backspace/left/…/f12
```
