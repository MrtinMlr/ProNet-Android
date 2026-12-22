# Changelog

Version name stays 1.0.0 during testing; internal versionCode increases.

## versionCode 19
- Fix connect failure "unknown protocol: bittorrent": bittorrent removed
  from sniffing destOverride (core only accepts http/tls/quic/fakedns;
  BitTorrent is sniffed separately for the routing protocol rule, which
  stays). Generated and imported configs now pass a final sanitize gate
  validating enum fields (destOverride, domainStrategy, queryStrategy,
  loglevel, rule network/protocol, mux xudpProxyUDP443, stream
  network/security, TLS fingerprint) against core-accepted values.
- Signing unchanged: same fixed certificate, build fails on mismatch.

## versionCode 18
- Smooth tab/page transitions: pager keeps neighbouring pages composed,
  page content eases with offset (fade/scale), tab lens follows the pager
  continuously instead of jumping after settle.
- Widget redesigned: square rendered power button (never stretched oval),
  green ring when connected, state label inside the button.
- First-run onboarding (3 steps, new users only), share-app row,
  one-tap problem report sharing redacted diagnostics (server report
  includes name/protocol/ping only, never the config link).
- Signing unchanged: same certificate as versionCode 13-17, build fails
  on fingerprint mismatch.

## versionCode 17
- Fix connect failure: geosite.dat/geoip.dat now bundled in assets and
  extracted to filesDir before core start; routing falls back to plain
  rules if extraction fails, so connect never breaks on missing geo data.
- Short single-line connection error (detail in Diagnostics), Settings
  SOCKS5 row layout, glass tab bar consistent on all tabs.

## versionCode 16
- Security: diagnostics second-stage redaction, SSRF/private-host blocking
  for subscription/DoH/update fetches, hop-by-hop header stripping,
  updater digest fail-closed, crash-log rotation, hashed parser cache,
  backup/import size limits, dangerous Xray fields stripped.
- Connection: underlying-network handover, SOCKS port reservation,
  crash quarantine, false-connect probe, reconnect backoff+jitter,
  pause/resume without disconnecting, battery (no idle polling,
  slower screen-off stats).
- UI: liquid glass closer to web page, green-ring connect button,
  switch tap fix, opaque nav with transparent backdrop, small-screen
  padding, smaller testing pill, fast parallel TCP ping pre-check
  (native probe stays serial), flag leak/IP results, QS tile logo,
  1x1 resizable widget power button, notification speeds + actions.

## versionCode 15
- Standard CERT signer name for V1 signature.

## versionCode 14
- Pin instead of Favorite, group edit/disable/delete, subscription
  group settings, update dialog on open, IP tap-to-copy, no background
  circles, Persian nav fix.

## versionCode 13
- Stable signing key outside temp, fingerprint gate, probe blocked
  while VPN active, 12-stage connection log, arm64-only release.

## versionCode 12
- Serialized native probes, smaller header logo, splash fix,
  manual update check bypasses cache.

## versionCode 11
- Missing-class fix (versionedparcelable/livedata), new P logo,
  settings icons fixed, verify-dex gate.

## versionCode 10
- Transparent logo, crash guards (Throwable), crash log in diagnostics.

## versionCode 9
- V1+V2+V3 signing, PN logo/icons, connect crash guard.

## versionCode 8
- Data saver, scheduled dark theme, update-check cache, server RBAC
  and hardening.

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
