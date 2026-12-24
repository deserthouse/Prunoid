<div align="center">

# Prunoid

Find embedded SDKs in Android apps and choose which components to disable on a rooted device.

[Installation](#-getting-started) · [Screenshots](#-screenshots) · [Compatibility](#-compatibility)

[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE) [![Platform](https://img.shields.io/badge/Platform-Android%2012%2B-green.svg)](#-compatibility) [![Root](https://img.shields.io/badge/Requires-Root-orange.svg)](#-getting-started) [![Release](https://img.shields.io/github/v/release/deserthouse/Prunoid?include_prereleases&color=yellow&style=flat-square)](https://github.com/deserthouse/Prunoid/releases)

[简体中文](README.md) · **English**

</div>

---

> ⚠️ **This project is still at a very early stage.** Make sure you have read and fully understood this document before you start using it. No promises are made about its future: it may see large-scale changes and refactors, may change direction, and may be abandoned or stop being maintained at any time.

> **Prunoid** is a root-required Android tool that scans every installed app, identifies embedded ad / analytics / push SDKs, and selectively blocks their components through the system-level Intent Firewall — **without hooking the target app**. In our tested scope, IFW-level blocking has not been detected by target apps, and blocked components stay disabled until you restore them (pm-level blocking is detectable and app-recoverable — see the engine table below).

## ✨ Features

### Identification

- **Three-way matching**: app package prefixes + exact component anchors + class-name prefixes, against a 1,900+ SDK ruleset (built-in snapshot, extensible via subscription)
- **4-level safety grading**: safe / caution / risky / unknown — every rule carries sources and a confidence level
- **SDK archive sheet**: brand icon, description, dev team, side effects, rule contributors
- **Unrecognized components view**: unmatched components clustered by package prefix, with heuristic "suspected ad/analytics" hints (advisory only, never auto-blocked)

### Block & restore

| Engine | Mechanism | Notes |
|---|---|---|
| **IFW (primary)** | writes rules to `/data/system/ifw/` | framework-level blocking, no APK modification; no self-recovery observed in tested scope; survives app updates |
| **pm disable (secondary)** | system-level component disable | good compatibility; apps may detect and re-enable; survives updates |

- Per-SDK checkboxes, category filters (ads/analytics/push…), select-all-filtered one-tap block
- **Auto reapply**, three modes: off / reconcile on open (default; checks once when Prunoid opens and prompts about gaps, no resident service) / realtime re-apply (persistent foreground guard service re-applies incrementally right after app install/update, new components included)
- **Safety layer (non-removable)**: optional auto-backup (off by default); per-app restore / backup restore / clear-all / adb emergency broadcast (requires the app’s Realtime guard to be alive — Android 16 does not dispatch the static broadcast); hard whitelist block on framework packages (no bootloop observed in tested scope)

### Rules ecosystem

- **Multi-source subscription**: official + custom sources merged (same-id conflicts resolved by confidence); self-hosting supported
- **SDK library browser**: full ruleset in Found / Not-found sections
- **Community**: standalone Apache-2.0 rules repo, PRs + CI validation, per-rule `sources[]` attribution

## 📸 Screenshots

<p float="left">
  <img src="docs/screenshots/list.png" width="270" alt="App list"/>
  <img src="docs/screenshots/archive_sheet.png" width="270" alt="SDK archive sheet"/>
  <img src="docs/screenshots/library.png" width="270" alt="SDK library"/>
  <img src="docs/screenshots/settings.png" width="270" alt="Settings"/>
  <img src="docs/screenshots/stats.png" width="270" alt="Stats"/>
  <img src="docs/screenshots/about.png" width="270" alt="About"/>
</p>

## 🚀 Getting started

**[📥 Download the latest release](https://github.com/deserthouse/Prunoid/releases)**

Requirements: Android 12+ (API 31), rooted (Magisk or similar).

1. Install the APK, grant notification permission (guard service)
2. Grant root access
3. Open any app → review matched SDKs (archive sheet shows description / side effects / contributors)
4. Check the SDKs to block (nothing pre-checked — review each SDK yourself) → Apply
5. Something broke? Restore the app from its detail page (most common), or restore a snapshot if auto-backup is on, or clear all IFW rules over adb

## ❓ FAQ

**Q: Will blocking crash apps?**

A: Possibly. Rules carry 4-level grading and side-effect notes; risky ones require explicit opt-in. Every operation can be reverted from the app\'s detail page; the optional auto-backup (off by default) adds point-in-time snapshots.

**Q: Can apps detect the blocking?**

A: Not with the IFW engine — interception happens at the framework level. The pm engine can be detected and re-enabled by apps.

**Q: Do rules survive app updates?**

A: Yes. IFW rule files are independent of the APK. Components newly introduced by an update are picked up immediately by the guard service in "realtime re-apply" mode; the default "reconcile on open" mode only reports the gap when Prunoid opens — re-apply from the app's detail page.

**Q: Relationship to Blocker / Thanox?**

A: Prunoid's cold-start ruleset merges blocker-general-rules (Apache-2.0) and LibChecker-Rules anchors; icons & descriptions come from LibChecker-Rules-Bundle (Apache-2.0, see NOTICE). Independent projects, no affiliation.

**Q: Does it phone home?**

A: Network access only when you actively subscribe/refresh a rule source. No telemetry, no crash reporting, no data upload. Separately from that: Android system backup (device migration / cloud backup) may include app-private data such as the disable ledger and your preferences — that transfer is performed by the OS under your device settings, not by Prunoid connecting to any server.

## 📊 Compatibility

| Item | Status |
|---|---|
| Min | Android 12 (API 31) |
| Target | Android 17 (API 37) |
| Verified | Android 16 (API 36) end-to-end (rooted emulator, incl. 6 real-world CN app samples) |
| Root | Magisk tested; any root that can write `/data/system/ifw/` should work |
| Non-root (Shizuku/ADB) | Not supported — shell identity cannot change normal app component state (AOSP limitation) |

## 🛠️ How it works

```
┌────────────┐   scan (PackageManager, 4 component types)
│  Prunoid   │ ──────────────▶ three-way rule match ──▶ SDK report
│  (root)    │
│            │   apply (auto backup first)
│  IFW       │ ──────────────▶ /data/system/ifw/<pkg>.xml (grouped by type)
│  pm        │ ──────────────▶ pm disable <pkg>/<component>
│            │
│  guard     │ ◀── PACKAGE_ADDED/REPLACED ── incremental reapply
└────────────┘
```

- **Third-party apps only** — framework packages are hard-blocked by whitelist; no bootloop observed in tested scope (recovery above if ever needed).

## 🤝 Acknowledgements

- **[LibChecker / LibChecker-Rules / LibChecker-Rules-Bundle](https://github.com/LibChecker)** — component anchors, brand icons and descriptions (Apache-2.0)
- **[lihenggui / blocker-general-rules](https://github.com/lihenggui/blocker-general-rules)** — 467 block rules with safeToBlock/sideEffect (Apache-2.0)
- **[topjohnwu / libsu](https://github.com/topjohnwu/libsu)** — root shell (Apache-2.0)
- **[topjohnwu / Magisk](https://github.com/topjohnwu/Magisk)** — foundation of the verification environment

## 🔐 Permission disclosure (QUERY_ALL_PACKAGES)

Prunoid requests `QUERY_ALL_PACKAGES` solely to enumerate installed apps and scan their component manifests — SDK components are not limited to apps with launcher icons. No data collection, no telemetry; network access is limited to user-initiated rule-subscription fetches.

## ⚠️ Disclaimer

> A personal hobby project provided "as is", without warranty of any kind.
>
> - **No functional guarantee** across devices/ROMs; custom ROM behavior may vary.
> - **No roadmap commitment**; development may slow or stop at any time.
> - **Use at your own risk** — blocking components may affect app functionality (push, login, etc.); rooting carries its own risks.
> - **No affiliation** with Google/Android or any vendor/project mentioned; trademarks belong to their owners.
> - **Use determines purpose**; the developer is not responsible for misuse.

Full bilingual statement: [DISCLAIMER.md](DISCLAIMER.md).

<a name="-ai-disclosure"></a>

## AI disclosure

This project contains no human ingredients. AI produced most of the project’s code and documentation. The maintainer sets requirements and reviews the results. Rule data retains its source and contributor credits.

## ⚖️ License

Apache-2.0. The ruleset lives in [Prunoid-Rules](https://github.com/deserthouse/Prunoid-Rules) (Apache-2.0) with per-rule `sources[]` attribution; icon/description assets originate from LibChecker-Rules-Bundle (Apache-2.0, see [NOTICE](NOTICE)).

---

<div align="center">

If this project helps you, a ⭐ would be appreciated

</div>
