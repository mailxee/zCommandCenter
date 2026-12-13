#!/bin/sh
# Served by the Manage Everything Pi app (Set up or update the Pi):  curl -fsSL http://<phone>:8767/get | sudo sh
set -e
SRC="__SOURCE__"
if [ "$(id -u)" != 0 ]; then echo "Please run with sudo"; exit 1; fi
T=$(mktemp -d)
echo "Getting Manage Everything from your phone ..."
curl -fsS "$SRC/manage-everything-pi.tgz" -o "$T/me.tgz"
tar -xzf "$T/me.tgz" -C "$T"
export ME_CODE="__CODE__"
bash "$T/pi/install-pi.sh"
rm -rf "$T"
