#!/bin/bash
# Runs the ntfy server and the Credit-KeepAlive app side by side in one container.
# If either one stops, the container stops and Docker restarts it.
mkdir -p /data/ntfy

# The phone server address comes from the app's Settings page (saved in the database), or from
# NTFY_BASE_URL if that is set. ntfy refuses an upstream URL without a base URL, so the upstream
# (which lets iPhones receive instant push; only poll requests go to ntfy.sh) is set only when
# an address is known.
DB="${DB_PATH:-/data/cards.db}"
PHONE_URL="${NTFY_BASE_URL:-}"
if [ -z "$PHONE_URL" ] && [ -f "$DB" ]; then
  PHONE_URL=$(python3 - "$DB" <<'PY'
import sqlite3, sys
try:
    row = sqlite3.connect(sys.argv[1]).execute("SELECT value FROM settings WHERE key='phone_address'").fetchone()
    print((row[0] if row else "").strip())
except Exception:
    print("")
PY
)
fi
if [ -n "$PHONE_URL" ]; then
  export NTFY_BASE_URL="${PHONE_URL%/}"
  export NTFY_UPSTREAM_BASE_URL="https://ntfy.sh"
else
  echo "The phone server address is not set yet, so instant iPhone push is off. Set Phone address in Settings, then restart the container." >&2
fi

# Behind a proxy, count each visitor by their own address. Otherwise one stranger's failed logins
# would block every phone, because they all arrive from the proxy.
case "${TRUST_PROXY:-}" in 1|true|yes) export NTFY_BEHIND_PROXY=true ;; esac

trap 'kill $(jobs -p) 2>/dev/null' TERM INT

# The ntfy account tool only works once the server has created its auth file, which happens on
# first start. So: start the server, wait for that file, create the admin, phone and publisher
# logins, then restart the server so it loads them. Nobody can read or publish on the phone
# server without a login (NTFY_AUTH_DEFAULT_ACCESS=deny-all).
ntfy serve &
first_start=$!
for _ in $(seq 1 30); do
  [ -s /data/ntfy/auth.db ] && break
  sleep 1
done
sleep 2
if ! python3 /app/ntfy_accounts.py; then
  echo "The phone server logins could not be set up. Phone alerts won't work until the container restarts cleanly." >&2
fi
kill "$first_start" 2>/dev/null
wait "$first_start" 2>/dev/null

ntfy serve &
gunicorn --workers 1 --threads 16 --bind 0.0.0.0:8080 app:app &

wait -n
status=$?
kill $(jobs -p) 2>/dev/null
exit $status
