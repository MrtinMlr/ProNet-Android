# ProNet — پرونت

ProNet VPN is an open-source Android VPN client built for one-tap connection:
a clean liquid-glass interface, automatic fastest-config selection, and
professional settings that stay out of the way until you need them.

پرونت یک کلاینت VPN اوپن‌سورس برای اندروید است؛ اتصال با یک دکمه،
انتخاب خودکار سریع‌ترین کانفیگ و تنظیمات حرفه‌ای در پس‌زمینه.

**Design preview:** https://mrtinmlr.github.io/pronet/

## Status: MVP (1.0.0)

What works now:

- One-tap connect/disconnect with a real Android `VpnService` tunnel.
- Xray-core (via AndroidLibXrayLite) with its native TUN inbound.
- Share-link configs: VLESS (including REALITY), VMess, Trojan, Shadowsocks.
- Subscription import (URL or clipboard) with base64 decoding.
- Latency test for all configs and automatic fastest selection.
- Daily free-usage counter with a 1 GB/day free limit display.
- Activation-code entry (local format/checksum validation in the MVP;
  server-side validation arrives with the subscription backend).
- Tools: public IP check, download speed test, ping.
- Persian RTL interface, light/dark themes, real liquid-glass material
  (refraction + blur) on the tab bar, cards, connect button and sheets.

Honest limits of the MVP:

- Sample configs shown on first run are placeholders and cannot connect;
  import a real subscription or config link first.
- The 1 GB/day free limit is counted locally on the device. Enforcing it
  per user needs per-user subscriptions with server-side accounting, which
  is not built yet.
- DNS leak test, QR import and settings backup are designed but not yet
  implemented; they are marked as coming soon in the app.
- ProNet is a censorship-circumvention tool. It does not promise anonymity.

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
