# PhoneKeys: use your Android phone as a keyboard for your Mac, Windows or Linux computer

| Part | Folder | What it does |
|---|---|---|
| Android app | `android/` | Type with PhoneKeys' own full‑screen keyboard, or with your phone's normal keyboard app. |
| Mac app | `mac/` | Wi‑Fi mode on macOS. A menu bar app: open it and it shows the PIN. |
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

**⚙ Settings** keeps the essentials up front: typing mode, computer, theme, RGB lighting, keyboard size, glide typing, suggestions & autocorrect, vibration, **Keep screen on** (on by default) and a **Try the keyboard** button that works without a connection. Everything else (glide trail, auto‑caps, number row, sound, shortcut rows, full screen, effect speed…) is under **More settings**.

## 1. Start the receiver (Wi‑Fi mode)

### Mac

1. Download **PhoneKeys-mac.zip** from the [latest release](https://github.com/biswadipb/phonekeys/releases/latest). Double‑click it and drag **PhoneKeys** into **Applications**.
2. Open PhoneKeys. The first time, macOS says it can't verify the developer, because the app isn't signed with a paid Apple developer account.
   - **macOS 15 and later:** click **Done**, then go to **System Settings → Privacy & Security**, scroll down and click **Open Anyway**.
   - **macOS 14 and earlier:** right‑click PhoneKeys in Applications, choose **Open**, then click **Open**.
3. A window shows your **PIN**. Click **Allow typing…** and turn on **PhoneKeys** under Accessibility. If macOS asks about incoming network connections or devices on your local network, click **Allow**.

PhoneKeys then lives in the menu bar (the keyboard icon at the top of the screen). The icon fills in while a phone is connected. Its menu shows the PIN and has **Copy PIN**, **New PIN**, **Open at Login** and **Quit**. The PIN stays the same until you click **New PIN**.

Works on macOS 12 and later, on Apple silicon and Intel Macs.

**Build it yourself** (needs Xcode or the Command Line Tools):

```bash
cd mac
./build.sh          # makes PhoneKeys.app and dist/PhoneKeys-mac.zip
./build.sh cli      # or: the Terminal version, ./phonekeys-server
```

The Terminal version prints the PIN instead of showing a window. Give **Terminal** (or whichever app you run it from) Accessibility permission, then restart it.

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

Each receiver shows the computer's name, IP address, port (5050) and a **PIN**.

Receiver options (`pc/`): `--port 6000`, `--cmd-as super` (make the app's ⌘ key the Windows/Super key instead of Ctrl), `--name "Desk PC"`, `--dry-run` (print instead of typing).

## 2. Install the Android app

Download **PhoneKeys.apk** from the [latest release](https://github.com/biswadipb/phonekeys/releases/latest) and open it on the phone (allow installing from your browser or Files app when asked), or build it yourself:

1. Install [Android Studio](https://developer.android.com/studio) and open the `android` folder.
2. Plug in the phone with **USB debugging** on and click **Run ▶**, or use **Build → Build APK(s)**.

## 3. Connect

**Wi‑Fi:** phone and computer on the same network. Open PhoneKeys; your computer appears under "On this Wi‑Fi" (or tap **Enter address instead**). Tap it, enter the PIN and tap **Connect**.

**Bluetooth:** tap **Use Bluetooth instead** and allow "Nearby devices".
1. **First time:** on the computer, turn Bluetooth on and open its Bluetooth settings (Mac: System Settings → Bluetooth). On the phone, tap **Pair a new computer**, then tap your computer in the list. A code appears on both: confirm it on both.
   - Pairing is started from the phone on purpose: Macs pair much more reliably that way, because the phone is already acting as a keyboard when the Mac first sees it.
   - **Pairing fails?** The Mac probably remembers the phone from before as a phone, not a keyboard. On the Mac, click ⓘ next to the phone in Bluetooth settings → **Forget This Device**. On the phone, tap **Forget a device on this phone** and forget the Mac. Then pair again.
   - Computer not in the list? Tap **Make this phone visible instead** and pair from the computer's Bluetooth settings.
   - On a Mac, if *Keyboard Setup Assistant* appears, choose ANSI or close it.
2. After that, tap the computer under **Your computers**.
3. In **Settings → Computer**, pick Mac, Windows or Linux so the modifier keys and shortcuts match. Over Wi‑Fi this is detected automatically.

If the Bluetooth screen says the phone "doesn't allow apps to act as a Bluetooth keyboard", the manufacturer has turned off Android's keyboard profile. Use Wi‑Fi instead.

## Troubleshooting

- **The computer doesn't appear in the list**: type its IP address by hand (the receiver prints it). Guest and office networks often block discovery. On Windows/Linux, install `zeroconf` (the start scripts do this) for automatic discovery.
- **It connects but nothing gets typed**: on a Mac, PhoneKeys doesn't have Accessibility permission yet (menu bar icon → **Allow typing**). After installing a newer version, remove PhoneKeys from the Accessibility list and add it again, because macOS treats each build as a new app. On Linux, you're probably on Wayland (see above).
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
