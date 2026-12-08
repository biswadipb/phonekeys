#!/usr/bin/env python3
"""
PhoneKeys receiver for Windows and Linux (also works on macOS).

Listens on the local network for the PhoneKeys Android app and types what it sends.
Same protocol as the Swift Mac receiver: one JSON object per line over TCP.

Setup:
    pip install -r requirements.txt
    python phonekeys_receiver.py

Options:
    --port 5050          TCP port (default 5050)
    --cmd-as ctrl|super  What the app's ⌘ key means here (default: ctrl, so ⌘C copies)
    --name NAME          Name shown in the app (default: this computer's name)
    --dry-run            Print what would be typed instead of typing it
"""

import argparse
import asyncio
import json
import os
import platform
import random
import socket
import sys

SERVICE_TYPE = "_phonekeys._tcp.local."


# ---------------------------------------------------------------- typing backends

class DryRunTyper:
    def text(self, s):
        print(f"  text: {s!r}")

    def key(self, name, mods):
        print(f"  key:  {'+'.join(mods + [name])}")


class PynputTyper:
    def __init__(self, cmd_as):
        from pynput.keyboard import Controller, Key  # imported here so --dry-run needs nothing

        self.kb = Controller()
        self.Key = Key
        self.named = {
            "return": Key.enter, "enter": Key.enter, "tab": Key.tab, "space": Key.space,
            "backspace": Key.backspace, "escape": Key.esc, "forwarddelete": Key.delete,
            "home": Key.home, "end": Key.end, "pageup": Key.page_up, "pagedown": Key.page_down,
            "left": Key.left, "right": Key.right, "up": Key.up, "down": Key.down,
            "super": Key.cmd,
            **{f"f{i}": getattr(Key, f"f{i}") for i in range(1, 13)},
        }
        self.mods = {
            "cmd": Key.ctrl if cmd_as == "ctrl" else Key.cmd,
            "super": Key.cmd, "win": Key.cmd,
            "ctrl": Key.ctrl, "alt": Key.alt, "option": Key.alt, "shift": Key.shift,
        }

    def text(self, s):
        parts = s.replace("\r\n", "\n").split("\n")
        for i, part in enumerate(parts):
            if part:
                self.kb.type(part)
            if i < len(parts) - 1:
                self._tap(self.Key.enter)

    def key(self, name, mods):
        target = self.named.get(name.lower())
        if target is None:
            if len(name) != 1:
                print(f"Unknown key: {name}")
                return
            target = name.lower() if name.isalpha() else name
            if name.isalpha() and name.isupper() and "shift" not in mods:
                mods = mods + ["shift"]
        held = [self.mods[m] for m in dict.fromkeys(mods) if m in self.mods]
        if held:
            with self.kb.pressed(*held):
                self._tap(target)
        else:
            self._tap(target)

    def _tap(self, k):
        self.kb.press(k)
        self.kb.release(k)


# ---------------------------------------------------------------- server

class Receiver:
    def __init__(self, typer, pin, os_name):
        self.typer = typer
        self.pin = pin
        self.os_name = os_name

    async def handle(self, reader, writer):
        peer = writer.get_extra_info("peername")
        who = f"{peer[0]}:{peer[1]}" if peer else "unknown"
        authed = False

        def send(obj):
            writer.write((json.dumps(obj) + "\n").encode())

        try:
            while True:
                line = await reader.readline()
                if not line:
                    break
                if len(line) > 1_000_000:
                    break
                try:
                    msg = json.loads(line)
                except ValueError:
                    continue
                kind = msg.get("type")
                if not authed:
                    if kind != "auth":
                        continue
                    if msg.get("pin") == self.pin:
                        authed = True
                        send({"type": "auth", "ok": True, "os": self.os_name})
                        await writer.drain()
                        print(f"✅ Connected: {who}")
                    else:
                        print(f"❌ Wrong PIN from {who}")
                        await asyncio.sleep(1)  # slow down guessing
                        send({"type": "auth", "ok": False, "error": "Wrong PIN"})
                        await writer.drain()
                        break
                    continue
                if kind == "text" and isinstance(msg.get("text"), str):
                    self.typer.text(msg["text"])
                elif kind == "key" and isinstance(msg.get("key"), str):
                    mods = [m for m in msg.get("mods", []) if isinstance(m, str)]
                    self.typer.key(msg["key"], mods)
                elif kind == "ping":
                    send({"type": "pong"})
                    await writer.drain()
        except (ConnectionError, asyncio.IncompleteReadError):
            pass
        finally:
            if authed:
                print(f"👋 Disconnected: {who}")
            writer.close()


def local_ip():
    """The address other devices on the LAN can reach (no packets are sent)."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


def advertise(name, ip, port):
    """Announce the receiver with Bonjour/mDNS so the app finds it. Optional."""
    try:
        from zeroconf import ServiceInfo, Zeroconf
    except ImportError:
        print("ℹ️  Install 'zeroconf' (pip install zeroconf) so the app can find this computer automatically.")
        return None
    host = socket.gethostname().split(".")[0]
    info = ServiceInfo(
        SERVICE_TYPE, f"{name}.{SERVICE_TYPE}",
        addresses=[socket.inet_aton(ip)], port=port, server=f"{host}.local.",
    )
    zc = Zeroconf()
    zc.register_service(info)
    return zc, info


def os_name():
    s = platform.system().lower()
    return {"darwin": "mac", "windows": "windows"}.get(s, "linux")


def main():
    ap = argparse.ArgumentParser(description="PhoneKeys receiver for Windows and Linux")
    ap.add_argument("--port", type=int, default=int(os.environ.get("PHONEKEYS_PORT", 5050)))
    ap.add_argument("--cmd-as", choices=["ctrl", "super"], default="ctrl",
                    help="what the app's ⌘ key does here (default ctrl, so ⌘C copies)")
    ap.add_argument("--name", default=platform.node().split(".")[0] or "Computer")
    ap.add_argument("--pin", help="use a fixed PIN instead of a random one")
    ap.add_argument("--dry-run", action="store_true", help="print keystrokes instead of typing")
    args = ap.parse_args()

    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", line_buffering=True)

    if args.dry_run:
        typer = DryRunTyper()
    else:
        if sys.platform.startswith("linux") and os.environ.get("XDG_SESSION_TYPE") == "wayland":
            print("⚠️  This is a Wayland session. Typing into other apps needs X11 here:\n"
                  "    log out and pick “… on Xorg” at the login screen, or use the app's Bluetooth mode.")
        try:
            typer = PynputTyper(args.cmd_as)
        except ImportError:
            print("Missing dependency. Run:  pip install -r requirements.txt")
            sys.exit(1)

    pin = args.pin or f"{random.randint(0, 999_999):06d}"
    ip = local_ip()
    receiver = Receiver(typer, pin, os_name())

    async def run():
        server = await asyncio.start_server(receiver.handle, host="0.0.0.0", port=args.port)
        zc = advertise(args.name, ip, args.port)
        print(f"""
⌨️  PhoneKeys is running on “{args.name}”
    Address: {ip}   Port: {args.port}
    PIN:     {pin}

Open PhoneKeys on your Android phone (same Wi‑Fi), pick this computer, enter the PIN.
Press Ctrl+C to stop.
""")
        try:
            async with server:
                await server.serve_forever()
        finally:
            if zc:
                zc[0].unregister_service(zc[1])
                zc[0].close()

    try:
        asyncio.run(run())
    except KeyboardInterrupt:
        print("\nStopped.")
    except OSError as e:
        print(f"Could not listen on port {args.port}: {e}")
        sys.exit(1)


if __name__ == "__main__":
    main()
