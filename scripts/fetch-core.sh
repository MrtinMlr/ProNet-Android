#!/usr/bin/env bash
# Fetches the pinned AndroidLibXrayLite release (Xray-core for Android, LGPL-3.0)
# and verifies its SHA-256 against the upstream release checksum.
set -euo pipefail

VERSION="v26.11.9"
SHA256="cdfef146218233a31a8b52c8b1016557730d3b63fc121d4c84cacea50e669155"
URL="https://github.com/2dust/AndroidLibXrayLite/releases/download/${VERSION}/libv2ray.aar"
DEST="$(dirname "$0")/../app/libs/libv2ray.aar"

mkdir -p "$(dirname "$DEST")"
curl --fail --retry 3 -L -o "$DEST" "$URL"
if command -v sha256sum >/dev/null; then echo "${SHA256}  ${DEST}" | sha256sum -c -; else echo "${SHA256}  ${DEST}" | shasum -a 256 -c -; fi
echo "libv2ray.aar ${VERSION} ready."
