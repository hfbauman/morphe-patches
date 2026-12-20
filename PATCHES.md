# Patches

> Generated from `patches-list.json` — **v1.1.0-dev.2** (`dev`) · **7 patches** across **2 apps** · back to [README](README.md)

---

## Colgate Connect (com.colgate.hum)

**Supported versions:** `2.27.0`

| Patch | Details |
|---|---|
| **Change package name** | Changes the app package name and ContentProvider authorities so the patched app can be installed side-by-side with the official Colgate Connect app.<br><sub>Options: Package name</sub> |
| **Custom branding** | Changes the app name and/or recolors the red launcher icon to blue.<br><sub>Options: App name, Blue app icon</sub> |
| **Disable app retirement** | Disables the Dec 12, 2026 decommission kill-switch, local data wiper, and App Retirement nag popup. |
| **Local database backup &amp; restore** | Replaces 'Email me my data' in Settings with a local .zip backup &amp; restore picker, and automatically mirrors databases to Android/data/&lt;pkg&gt;/files/backup/. |
| **Offline backend fallback** | Passes API requests through while live servers are available, and seamlessly falls back to local mock responses when offline or after server shutdown. Supports initializing from exported profile data via patch options or Android/data/com.colgate.hum/files/seed.json.<br><sub>Options: Force offline mode, Offline profile email, Offline profile first name, +4 more</sub> |

---

## HotWired (com.hotwired.mec)

**Supported versions:** `1.1.4`

| Patch | Details |
|---|---|
| **Android Auto support** | Adds an Android Auto IoT CarAppService to control paired HotWired heated gear zones (Off, Low, Med, High, Max, and -1/+1 steps) directly from your Android Auto head unit. |
| **Change package name** | Changes the HotWired package name (and optionally app label) so the patched app can be installed side-by-side with the official HotWired app.<br><sub>Options: Package name, App name</sub> |

---
