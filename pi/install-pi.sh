#!/usr/bin/env bash
# Install or update Manage Everything on the Raspberry Pi.
#   From the phone: Manage Everything Pi app > Set up or update the Pi (the phone sends these files)
#   From the repo:  build the web app first (./gradlew :web:webDist), then  sudo pi/install-pi.sh
# Settings and copies already on the Pi stay.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
[ "$(id -u)" = 0 ] || { echo "Run with sudo: sudo $0"; exit 1; }
command -v python3 >/dev/null || { apt-get update && apt-get install -y python3; }

id manage-everything >/dev/null 2>&1 || useradd --system --home /var/lib/manage-everything --shell /usr/sbin/nologin manage-everything
mkdir -p /opt/manage-everything /var/lib/manage-everything
if [ "$HERE" != /opt/manage-everything ]; then
  install -m 755 "$HERE/manage_everything_pi.py" /opt/manage-everything/manage_everything_pi.py
  install -m 755 "$HERE/install-pi.sh" /opt/manage-everything/install-pi.sh
  install -m 644 "$HERE/manage-everything.service" /opt/manage-everything/manage-everything.service
  WEBSRC="$HERE/web"; [ -d "$WEBSRC" ] || WEBSRC="$HERE/../web/build/web-dist"
  if [ -d "$WEBSRC" ]; then
    rm -rf /opt/manage-everything/web.new && cp -r "$WEBSRC" /opt/manage-everything/web.new
    # Sent compressed, so the browser loads the 11 MB web app as about 4 MB.
    find /opt/manage-everything/web.new -type f \( -name '*.wasm' -o -name '*.mjs' -o -name '*.html' \) -exec gzip -k -9 -f {} \;
    rm -rf /opt/manage-everything/web.old
    [ -d /opt/manage-everything/web ] && mv /opt/manage-everything/web /opt/manage-everything/web.old
    mv /opt/manage-everything/web.new /opt/manage-everything/web && rm -rf /opt/manage-everything/web.old
  else
    echo "No web app files found next to the installer; the web page won't open until they are installed."
  fi
fi

# The upload code: the phone's (sent with these files) replaces any older one, so they match.
if [ -n "${ME_CODE:-}" ]; then
  python3 /opt/manage-everything/manage_everything_pi.py set-code "$ME_CODE" >/dev/null
fi
[ -f /etc/manage-everything.json ] || python3 -c 'import sys; sys.path.insert(0,"/opt/manage-everything"); import manage_everything_pi as p; c=p.load_config(); c["code"]=c.get("code") or p.new_code(); p.save_config(c)'
chown manage-everything:manage-everything /etc/manage-everything.json && chmod 600 /etc/manage-everything.json
chown -R manage-everything:manage-everything /var/lib/manage-everything

install -m 644 /opt/manage-everything/manage-everything.service /etc/systemd/system/manage-everything.service
systemctl daemon-reload
systemctl enable manage-everything >/dev/null 2>&1
systemctl restart manage-everything
sleep 2
echo
systemctl --no-pager --lines=5 status manage-everything || true
echo
echo "Web app:  http://$(hostname):8020"
echo "Upload code (already in the phone app if it sent these files): $(sudo -u manage-everything python3 /opt/manage-everything/manage_everything_pi.py code)"
