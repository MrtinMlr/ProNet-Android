# Changelog

Version name stays 1.0.0 during testing; internal versionCode increases.

## versionCode 7
- Optional biometric/PIN app lock, rooted-device and changed-signature
  warnings, sensitive clipboard auto-clear after 60 s.
- Notification "Switch server" action; subscription health warning when
  30%+ of tested servers are dead; intent/deep-link validation.
- MainActivity split (UiHelpers), StrictMode in debug builds, more tests.

## versionCode 6
- Connect starts immediately with the selected/best-known server;
  no ping sweep of the whole list first (max 5 candidates, 45 s cap).
- Removed the 1 GB/day local cap entirely.
- Audit fixes: '+' in passwords, service restart/revoke safety,
  allowInsecure warning, subscription header allowlist, import
  depth/count caps, name sanitizing, split-tunneling off toggle,
  back-to-Home, contrast, QR scanner reuse, home-screen widget,
  onboarding, licenses page, R8 release config.

## versionCode 5
- Universal import (JSON array subscriptions, HTTP outbound, Clash),
  tools through the tunnel, encrypted storage, in-app updates.
