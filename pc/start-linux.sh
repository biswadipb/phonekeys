#!/usr/bin/env sh
# PhoneKeys receiver for Linux: sets up a private Python environment on first run.
set -e
cd "$(dirname "$0")"
if [ ! -d .venv ]; then
  python3 -m venv .venv
  .venv/bin/pip install -r requirements.txt
fi
exec .venv/bin/python phonekeys_receiver.py "$@"
