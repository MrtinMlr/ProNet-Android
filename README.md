# ProNet — پرونت

ProNet VPN is an open-source Android VPN client built for one-tap connection:
a clean liquid-glass interface, automatic best-config selection, and
professional settings that stay out of the way until you need them.

پرونت یک کلاینت VPN اوپن‌سورس برای اندروید است؛ اتصال با یک دکمه،
انتخاب خودکار بهترین کانفیگ و تنظیمات حرفه‌ای در پس‌زمینه.

**Design preview:** https://mrtinmlr.github.io/ProNet-Web/
**Admin panel preview:** https://mrtinmlr.github.io/pronet-server/

Version stays **1.0.0** while the product is in testing.

## What exists today

ProNet currently has two separate pieces. They are not the same thing, and
this README keeps them apart on purpose.

### 1. Android app (real tunnel, own configs)

The Kotlin/Jetpack Compose app now matches the design page: Home, Servers
and Settings in Persian (RTL) and English, light/dark/system themes, real
liquid glass (Kyant0/AndroidLiquidGlass refraction, blur and vibrancy),
hold-drag tab lens and switches.

- One-tap connect/disconnect with a real Android `VpnService` tunnel and
  Xray-core (via AndroidLibXrayLite). Dual-stack TUN (IPv4 + IPv6), so
  configs reached over IPv6 still carry IPv4 traffic.
- Import your own configs every way: camera QR scan, clipboard,
  subscription URL (groups, auto-update), file, and manual links, with an
  import preview (counts, duplicates, invalid entries) before saving.
  VLESS (including REALITY), VMess, Trojan, Shadowsocks, WireGuard,
  HTTP/HTTPS/SOCKS proxies, WireGuard .conf files, and full Xray JSON
  configs / JSON arrays / custom outbounds, including subscriptions that
  return a JSON array. Subscription format (JSON, Base64, plain text) is
  detected, not assumed.
- Per-config edit, rename, favorite, share/export (link and QR), groups,
  latency test one/all, sort by ping, smart fastest selection and
  failover to the next config when a connection drops.
- Real connection state, duration, session usage and live speed from the
  tunnel; daily/session usage counters (no daily limit).
- Tools: exit-IP check, DNS/IPv6 leak check, speed test, ping test and
  connection log.
- Settings that actually apply: custom DNS, IP version, sniffing, mux,
  fragment, routing mode, per-app split tunneling, auto-connect, and a
  kill-switch shortcut to the Android system setting (Android owns it).
- Configs and subscription URLs are encrypted at rest with an Android
  Keystore AES-GCM key and excluded from cloud backup/device transfer.
- Backup/restore of configs, subscriptions and settings as a file, with
  validation, merge-or-replace choice, and optional password encryption.
- In-app updates: the app checks GitHub Releases, downloads the new APK
  and prompts to install it. Version name stays 1.0.0 during testing;
  the internal versionCode increases so Android accepts the update.
- Releases ship one APK per CPU architecture (arm64-v8a for modern
  phones, armeabi-v7a for older ones) instead of a fat universal APK,
  so downloads stay small. Build with `PRONET_ABI=arm64-v8a` (default)
  or `PRONET_ABI=armeabi-v7a`.
- Feature set follows the v2rayNG reference (GPL-3.0, like this repo),
  reimplemented on ProNet's own shell with a simpler one-button flow.

Honest limits of the Android app:

- No built-in servers yet: import your own configs or subscription first.
  The backend exists in the separate pronet-server repo but is not
  deployed or wired to the app yet.
- Tor, Psiphon, Masque and Warp in Warp appear in the protocol list as
  "coming soon" and are not implemented; Auto and WireGuard are real.
- There is no activation or payment system. ProNet is free and open source.

### 2. Web design preview (interface prototype)

The GitHub Pages page is a visual, interactive prototype of the interface:
Home, Servers and Settings with Persian/English and RTL/LTR, light/dark/system
themes, liquid-glass tab lens and switches, slide/swipe navigation, config
management (add by link, clipboard, subscription group, per-config menus,
favorites, recent, compare, details), connection states, tools and
diagnostics screens, and settings export/import/reset.

Honest limits of the preview:

- It is not a VPN. Browsers cannot tunnel device traffic, and nothing on
  the page connects anywhere.
- Servers, pings, jitter, packet loss, speeds, usage, exit-IP and leak-check
  results, subscription groups and connection logs are samples for the
  design and are labeled "sample" in the interface.
- The QR scanner and QR view are designed placeholders; camera scanning and
  real QR generation arrive with the app.
- Settings export/import/reset in the preview are real for the preview's
  own local settings only. They do not back up configs or secrets.
- Protocol options beyond the MVP's share-link protocols are preview
  choices, not implemented engines.

### 3. Built, but not deployed or integrated yet

- Backend: implemented in
  [MrtinMlr/pronet-server](https://github.com/MrtinMlr/pronet-server)
  (Rust API: devices, subscriptions, configs, nodes, counter-based usage
  accounting, revocation propagation, audit log), with its integration
  tests passing — but **not deployed** yet. VPS deployment is pending
  and the VPN nodes are separate infrastructure that is not connected to
  the backend yet. Test status is local-only until CI is enabled (see the
  server README); no CI run has verified these tests yet.
- Admin panel: built on the same API (dashboard, users/devices, configs,
  nodes, usage, audit log, settings; Persian/English, light/dark) and
  live as a preview at https://mrtinmlr.github.io/pronet-server/ — in
  demo mode with labeled sample data until the backend is deployed, then
  it talks to the real API.
- Real leak protection tests on a physical device in Iran, and an iOS version.
  The kill switch remains Android's system setting (Always-on VPN +
  Block connections without VPN); the app links to it honestly.
- Payment or paid plans are out of scope. ProNet is free and open source.

ProNet is a censorship-circumvention tool. It does not promise anonymity.

## Build

Requirements: JDK 17+ (CI/manual scripts may use 21), Android SDK 36 (compile) / target SDK 35.

```bash
./scripts/fetch-core.sh   # downloads the pinned Xray-core Android library
./gradlew :app:assembleDebug
```

The Xray core library (`libv2ray.aar`, AndroidLibXrayLite v26.11.9) is not
committed to this repository; the script fetches it from the upstream
release and verifies its SHA-256.

## Third-party components

- [Xray-core](https://github.com/XTLS/Xray-core) — MPL-2.0
- [AndroidLibXrayLite](https://github.com/2dust/AndroidLibXrayLite) — LGPL-3.0
- [AndroidLiquidGlass / Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) — Apache-2.0

## License

ProNet is free software under the [GNU General Public License v3.0](LICENSE).
