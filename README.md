# ProNet — پرونت

ProNet VPN is an open-source Android VPN client built for one-tap connection:
a clean liquid-glass interface, automatic best-config selection, and
professional settings that stay out of the way until you need them.

پرونت یک کلاینت VPN اوپن‌سورس برای اندروید است؛ اتصال با یک دکمه،
انتخاب خودکار بهترین کانفیگ و تنظیمات حرفه‌ای در پس‌زمینه.

**Design preview:** https://mrtinmlr.github.io/pronet/
**Admin panel preview:** https://mrtinmlr.github.io/pronet-server/

Version stays **1.0.0** while the product is in testing.

## What exists today

ProNet currently has two separate pieces. They are not the same thing, and
this README keeps them apart on purpose.

### 1. Android MVP (real tunnel, early)

- One-tap connect/disconnect with a real Android `VpnService` tunnel.
- Xray-core (via AndroidLibXrayLite) with its native TUN inbound.
- Share-link configs: VLESS (including REALITY), VMess, Trojan, Shadowsocks.
- Subscription import (URL or clipboard) with base64 decoding.
- Latency test for all configs and automatic fastest selection.
- Daily usage counter with a 1 GB/day free-limit display, counted locally.
- Tools: public IP check, download speed test, ping.
- Persian RTL interface, light/dark themes, liquid-glass material
  (refraction + blur) on the tab bar, cards, connect button and sheets.

Honest limits of the Android MVP:

- Sample configs shown on first run are placeholders and cannot connect;
  import a real subscription or config link first.
- The 1 GB/day limit is counted locally on the device and can be bypassed
  by reinstalling. Per-user enforcement needs the backend's server-side
  accounting, which exists but is not deployed or wired to the app yet.
- Real DNS/IPv6 leak tests, camera QR import and settings backup are not
  implemented in the Android MVP yet.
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
- Real leak protection tests, a real kill switch and split tunneling at the
  system level, encrypted config storage, and an iOS version.
- Payment or paid plans are out of scope. ProNet is free and open source.

ProNet is a censorship-circumvention tool. It does not promise anonymity.

## Build

Requirements: JDK 17, Android SDK 35.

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
