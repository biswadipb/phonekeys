# PhoneKeys: use your Android phone as a keyboard for your Mac, Windows or Linux computer

| Part | Folder | What it does |
|---|---|---|
| Android app | `android/` | Type with PhoneKeys' own full‑screen keyboard, or with your phone's normal keyboard app. |
| Mac receiver | `mac/` | Wi‑Fi mode on macOS. A small native program. |
| Windows / Linux receiver | `pc/` | Wi‑Fi mode on Windows and Linux (also runs on macOS). Python. |

## Screenshots

**Laptop mode**: landscape, full MacBook layout (PC layout for Windows/Linux), shown with the *Rainbow wave* RGB effect.

<img src="screenshots/15-laptop-mac-rgb-wave.png" width="720">

| Mac layout, Light theme | Windows layout, Ocean theme + solid cyan lighting |
|---|---|
| <img src="screenshots/16-laptop-mac-light.png" width="360"> | <img src="screenshots/17-laptop-windows-ocean.png" width="360"> |

| QWERTY + static rainbow | Settings in the Sunset theme |
|---|---|
| <img src="screenshots/18-qwerty-rgb-rainbow.png" width="240"> | <img src="screenshots/19-settings-sunset.png" width="240"> |

| Full‑screen QWERTY + suggestions | Glide typing (Ocean theme) | Settings |
|---|---|---|
| <img src="screenshots/07-glide-result.png" width="240"> | <img src="screenshots/08-ocean-glide-trail.png" width="240"> | <img src="screenshots/02-settings.png" width="240"> |
| **Light theme, key popup** | **Borderless dark** | **Phone keyboard mode** |
| <img src="screenshots/09-light-popup.png" width="240"> | <img src="screenshots/13-borderless-dark-keyboard.png" width="240"> | <img src="screenshots/14-phone-keyboard-mode.png" width="240"> |

## Two ways to connect

| | Wi‑Fi | Bluetooth |
|---|---|---|
| Computer software | The receiver must be running | None: the phone pairs as a normal Bluetooth keyboard |
| Works with | Mac, Windows, Linux (X11) | Mac, Windows, Linux (including Wayland) |
| Emoji, accents, other scripts | ✅ | ❌ (US keyboard layout only) |
| Android version | 8.0+ | 9.0+, and the phone maker must allow Bluetooth keyboard mode |
| Security | 6‑digit PIN each session | Standard Bluetooth pairing |

## Typing modes

Switch any time with the button at the top of the keyboard screen.

- **Full‑screen QWERTY** (default): PhoneKeys' built‑in keyboard.
  - Glide typing: slide across the letters to type a word.
  - Suggestion strip and autocorrect. Backspace right after a correction undoes it, and the app learns that word.
  - Auto‑capitalisation and double‑space for ". ".
  - Symbols pages, a key preview popup, and shift / caps lock (double‑tap shift).
  - Adjustable height (28–80% of the screen) and a full‑screen option that hides the status and navigation bars.
  - 10+ themes: Dark, Light, Borderless dark/light, Midnight blue, Ocean, Sunset, Forest, Blossom, Terminal, plus wallpaper colours on Android 12+. The theme colours every screen of the app, not just the keys.
- **RGB lighting** (QWERTY and Laptop):
  - Still effects: Solid (pick a colour) and Rainbow.
  - Moving effects: Rainbow wave, Colour cycle, Breathing, and Reactive (keys light up when pressed).
  - Adjustable speed, plus an option to light up the key labels too.
- **Laptop** (landscape): a full laptop keyboard.
  - Mac layout like a MacBook: esc and F1–F12, the number row with shifted symbols, caps lock light, fn/globe, control, option, command, and half‑height arrows.
  - Windows/Linux get a PC layout: ctrl, ⊞ Win / ❖ Super, alt, enter, backspace.
  - Multi‑touch: hold ⌘ with one finger and tap C with another. Tapping a modifier on its own latches it for the next key.
  - fn + arrows send Home, End, Page Up and Page Down.
  - The screen shows only the keyboard. To close the app, press **volume up + volume down together**. Android doesn't let apps read the power button, so the volume buttons are used instead. A single volume press does nothing in this mode.
- **Phone keyboard**: type with Gboard, Samsung Keyboard, SwiftKey or whatever you have installed. Its predictions and autocorrect are off by default so each key arrives instantly. Turn them on in Settings.

Above either keyboard are shortcut rows: modifiers (⌘ ⌥ ⌃ ⇧ on a Mac; Ctrl, Alt, Shift and Win/Super on a PC), arrows, esc, tab, Copy/Paste/Undo, app switcher, and F1 to F12. Tap a modifier, then a key; long‑press a modifier to keep it held down.

All of this is in **⚙ Settings**, together with the computer type, vibration and sound, **Keep screen on** (on by default: the display never turns off while PhoneKeys is open), the number row, and a **Try the keyboard** button that works without a connection.

## 1. Start the receiver (Wi‑Fi mode)

### Mac

```bash
cd mac
swiftc -O PhoneKeysServer.swift -o phonekeys-server   # first time, or after changing the code
./phonekeys-server
```

Give it permission to type: **System Settings → Privacy & Security → Accessibility**, then turn on **Terminal** (or whichever app you ran it from). Restart `phonekeys-server` afterwards. If macOS asks about incoming network connections, click **Allow**.

### Windows

1. Install Python 3 from https://www.python.org/downloads/ and tick **"Add python.exe to PATH"** during setup.
2. Double‑click `pc\start-windows.bat`. The first run installs what it needs into `pc\.venv`.
3. When Windows Firewall asks, allow access on **Private networks**.

PhoneKeys can't type into windows that are running as administrator unless the receiver also runs as administrator.

### Linux

```bash
cd pc
./start-linux.sh
```

Needs Python 3 with `venv` (on Debian/Ubuntu: `sudo apt install python3-venv`). Typing into other apps works in **X11** sessions. On **Wayland**, apps can't inject keystrokes, so either pick an "on Xorg" session at the login screen or use **Bluetooth mode**, which works everywhere.

Each receiver prints the computer's name, IP address, port (5050) and a **PIN**.

Receiver options (`pc/`): `--port 6000`, `--cmd-as super` (make the app's ⌘ key the Windows/Super key instead of Ctrl), `--name "Desk PC"`, `--dry-run` (print instead of typing).

## 2. Install the Android app

Install `PhoneKeys.apk` on the phone, or build it yourself:

1. Install [Android Studio](https://developer.android.com/studio) and open the `android` folder.
2. Plug in the phone with **USB debugging** on and click **Run ▶**, or use **Build → Build APK(s)**.

## 3. Connect

**Wi‑Fi:** phone and computer on the same network. Open PhoneKeys; your computer appears under "Computers on this Wi‑Fi" (or type its IP address). Enter the PIN and tap **Connect**.

**Bluetooth:** tap **Connect over Bluetooth instead** and allow "Nearby devices".
1. **First time:** tap **Pair a new computer**, then pair from the computer's Bluetooth settings (Mac: System Settings → Bluetooth; Windows: Settings → Bluetooth & devices → Add device; Linux: Settings → Bluetooth).
   - If the phone was paired with that computer before, remove it on both sides first, then pair again with PhoneKeys open, so the computer learns it's a keyboard.
   - On a Mac, if *Keyboard Setup Assistant* appears, choose ANSI or close it.
2. After that, tap the computer in the paired list.
3. In **Settings → Computer**, pick Mac, Windows or Linux so the modifier keys and shortcuts match. Over Wi‑Fi this is detected automatically.

If the Bluetooth screen says the phone "doesn't allow apps to act as a Bluetooth keyboard", the manufacturer has turned off Android's keyboard profile. Use Wi‑Fi instead.

## Troubleshooting

- **The computer doesn't appear in the list**: type its IP address by hand (the receiver prints it). Guest and office networks often block discovery. On Windows/Linux, install `zeroconf` (the start scripts do this) for automatic discovery.
- **It connects but nothing gets typed**: on a Mac, the Accessibility permission is missing (restart the receiver after granting it). On Linux, you're probably on Wayland (see above).
- **Words only appear after pressing space** (phone‑keyboard mode): your keyboard app is holding text back for predictions. Turn off "Phone keyboard: predictions & autocorrect" in Settings, or use the built‑in QWERTY mode.
- **Wrong PIN**: the receiver was restarted and has a new PIN.

## Protocol (if you want to extend it)

TCP, one JSON object per line:

```json
{"type":"auth","pin":"123456"}            // first; reply {"type":"auth","ok":true,"os":"mac|windows|linux"}
{"type":"text","text":"Hello 👋"}
{"type":"key","key":"c","mods":["cmd"]}   // key = a character, or return/tab/escape/backspace/left/…/f12/super
                                          // mods: cmd, ctrl, alt, shift, super
```
