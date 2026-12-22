# Security policy

ProNet is a VPN client; config links and subscription URLs are secrets.

- Report vulnerabilities privately to the maintainer via GitHub
  (MrtinMlr) instead of opening a public issue with exploit details.
- Never paste real config links, subscription URLs, or credentials in
  issues, logs, or screenshots. Diagnostics in the app redact them.
- Configs and subscription URLs are encrypted at rest with an Android
  Keystore AES-GCM key and excluded from cloud backup/device transfer.
- The local SOCKS inbound is loopback-only, on a random port, with
  per-session authentication.
- In-app updates are downloaded from GitHub Releases and verified
  (SHA-256 + signing certificate) before the installer is opened.
