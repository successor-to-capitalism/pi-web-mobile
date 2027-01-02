# Pi-Web Mobile

**English** | [简体中文](./README.zh-CN.md)

**Put a desktop-grade AI coding agent straight into your pocket — untouched.**

No PC, no cloud server, no remote desktop — run a **complete, native, uncrippled** `Pi-Web` workstation directly on your Android phone.

> **Desktop-Grade Agent · 100% Uncrippled `pi-web` · Native Upstream `pi-web`, Never Forked**

---

## Why Pi-Web Mobile?

Most mobile AI coding apps are either watered-down chat wrappers or remote controls that only work when your computer is on. Pi-Web Mobile takes the opposite approach:

- **Desktop-Grade Agent**: A full Debian Linux development environment runs inside the app's private sandbox, complete with `git`, `python3`, `ripgrep`, `fd`, `jq`, `ssh`, and `Node.js`. The agent doesn't just chat about code — it **reads and edits local files, runs commands, inspects repos, and generates real Git diffs**.
- **100% Uncrippled `pi-web`**: Multi-tab parallel sessions, file explorer, code diffs, terminal, model and reasoning-level switching, extensions, MCP, slash commands, session-tree branching, and draft persistence — everything you use on desktop works on mobile with **zero features stripped**.
- **Native Upstream `pi-web`, Never Forked**: We never hack up `pi-web` core or maintain a stale private fork. Instead, the Android host handles authentication, browsing, native terminal, themes, and userscript bridging around the genuine upstream package — and Settings includes a **one-tap upgrade to official `@agegr/pi-web@latest`** so you always stay current with upstream.

---

## Highlights

- **Zero-Touch Automated Setup**: Open the app and tap **Start** — it automatically checks device compatibility and free space, downloads and verifies the Linux environment archive, unpacks it, starts the local engine, completes silent authentication, and drops you straight into the workspace. No commands to type, no passwords to enter.
- **Multi-Tab Browsing & Landscape Desktop Mode**: Keep multiple sessions alive side-by-side without losing scroll positions, expanded panels, or input drafts. Rotating to landscape automatically switches to desktop layout, with live 50%–200% proportional zoom and no page reload.
- **14 Official Themes (Two-Way Sync) & 7 Languages**: Borderless sharp 90° minimalist UI with all 14 official `pi-web` color palettes synced automatically in both directions between the app shell and web pages. Supports English, 简体中文, 繁體中文, 한국어, Русский, العربية (RTL), and Français.
- **Native Terminal & Crash-Isolated Floating Controls**: Crisp black-and-white native Linux PTY terminal (pinch-to-zoom, long-press selection/copy, extra-keys bar, and draggable split-screen on landscape/tablet). Two minimal floating square buttons at the bottom-right let you switch tabs or open Terminal, User Script, and Settings anytime — even if a web page stalls.
- **Built-In Official Violentmonkey & One-Tap Migration**: Ships with the real Violentmonkey v2.50.0 single-userscript engine (auto-saved on edit, one-tap Restore Default). The built-in default template squares off web corners and keeps the soft keyboard open while switching models — delete or clear it anytime to restore stock appearance. Also supports one-tap full PRoot environment export/import with optional `/workspace` and `~/.pi/agent` bundling (credentials excluded by default).

---

## Requirements & Installation

### Requirements
- **Architecture**: 64-bit ARM only (`arm64-v8a`)
- **OS**: Android **9.0 (API 28) or higher**
- **Storage**: At least **2.0 GB** free space (4 GB+ recommended)
- **RAM**: **6 GB or more** recommended

### Installation
1. Download the latest ARM64 `.apk` from the repository's **Releases** page and install it (also compatible with [Obtainium](https://github.com/ImranR98/Obtainium) by adding this repository URL for automatic updates).
2. On first launch, tap **Start** to automatically download the latest stable Linux rootfs archive; if your network is restricted, you can download the rootfs archive (`.tar.zst` / `.tar.xz` / `.tar.gz` / `.tar`) separately and tap **Import** to install offline.

> Requires **no Root** and **no All Files Access permission**. All code and config stay isolated in app-private storage, with external file import/export handled cleanly through Android's system file picker (SAF).

---

## Quick Start (3 Steps)

1. **Initialize**: Open the app → (optionally) pick your language → tap **Start** and wait for automated setup to open Pi-Web.
2. **Configure Model & Import Projects**: Add your model API key in Pi-Web settings, then open the bottom-right actions menu → **Files / Settings** to import files, archives, or folders into `/workspace`.
3. **Start Coding**: Chat, edit code, and run tests locally. Rotate to landscape for split-screen web + terminal, and visit **Files / Settings → Keep-Alive Center** to enable unrestricted battery & WakeLock for long-running tasks.

---

## License & Additional Terms

Original code in this repository is licensed under the **[GNU General Public License v3.0 only (GPL-3.0-only)](./LICENSE)**, subject to two additional terms under GPLv3 Section 7 (see [`ADDITIONAL_TERMS`](./ADDITIONAL_TERMS) for full text; complete offline copies of all licenses are also viewable inside the app under **Settings → Legal Notices & Open-Source Licenses**):

- **Section 7(b) (Preserve Origin & Attribution)**: All copies and modified versions must preserve copyright notices and the original upstream repository URL `https://github.com/successor-to-capitalism/pi-web-mobile` in source notices and in the UI's Appropriate Legal Notices.
- **Section 7(c) (Distinct Name for Modified Versions)**: Conveyed modified versions must be clearly marked as different from the original and must not be distributed under the name **"Pi-Web Mobile"** (or confusingly similar names) or the original Android application ID **`com.piwebmobile`** without permission (factual statements such as "Based on Pi-Web Mobile" are permitted).

Full third-party dependency attributions, author credits, and verbatim upstream `NOTICE` files are documented in [`THIRD_PARTY_NOTICES.md`](./THIRD_PARTY_NOTICES.md).  
*(Note: `pdn-engine` is pinned to `1.3.0` under standard `MIT` + `GPL-2.0-or-later` + `LGPL-3.0-or-later` prior to upstream's `MITNC-1.0` change, and proprietary `play-services-fido` is explicitly excluded at build time.)*

> **Disclaimer**: This program is distributed WITHOUT ANY WARRANTY; please back up important project data regularly.
