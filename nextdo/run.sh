#!/bin/sh
set -eu
export NEXTDO_DATA=/data
export NEXTDO_TZ=Europe/Rome
# Connect proposals are opt-in. A missing or malformed options file leaves writes disabled.
export NEXTDO_CONNECT_WRITES="$(/opt/venv/bin/python -c 'import json
try:
    with open("/data/options.json") as f: options = json.load(f)
    print("1" if options.get("connect_writes") is True else "0")
except (OSError, ValueError, AttributeError):
    print("0")')"
exec /opt/venv/bin/uvicorn app.main:app --host 0.0.0.0 --port 8095
