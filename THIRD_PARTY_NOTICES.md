# Third-party notices

- ProNet itself: GPL-3.0 (see LICENSE).
- Xray-core: MPL-2.0. https://github.com/XTLS/Xray-core
- AndroidLibXrayLite (libv2ray.aar): LGPL-3.0.
  https://github.com/2dust/AndroidLibXrayLite — fetched pinned by
  scripts/fetch-core.sh with SHA-256 verification; replace the AAR
  with your own build of that library to exercise LGPL relinking.
- AndroidLiquidGlass (backdrop/shapes): Apache-2.0.
- Jetpack Compose / AndroidX / CameraX: Apache-2.0.
- ZXing: Apache-2.0.
- Liquid glass components (bottom tabs, button, toggle) follow the
  catalog component design of Kyant0/AndroidLiquidGlass (Apache-2.0),
  https://github.com/Kyant0/AndroidLiquidGlass — adapted to ProNet
  tokens/RTL/Performance mode in LiquidComponents.kt. Flag artwork
  in FlagArtwork.kt is drawn in code by ProNet (no third-party assets).
