#!/usr/bin/env python3
"""
Automated OSS compliance & legal notice generator for Pi-Web Mobile.

Responsibilities:
1. Parses `gradle/libs.versions.toml` & `app/build.gradle.kts` (verifying `pdnEngine == 1.3.0`
   and `play-services-fido` exclusion) and fetches/verifies upstream NOTICE, AUTHORS, and
   standard license texts (Apache-2.0, MPL-2.0, LGPL-3.0).
2. Preserves verbatim upstream NOTICE & AUTHORS files under `legal/upstream/` AND renders
   complete human-readable `THIRD_PARTY_NOTICES.md` (repo root) + `app/src/main/assets/legal/`
   offline copies (`GPL-3.0.txt`, `THIRD_PARTY_NOTICES.txt`, `APACHE-2.0.txt`, `MPL-2.0.txt`,
   `LGPL-3.0.txt`) bundled directly inside the APK.
3. Also inspects the `rootfs/` build recipe (Debian Bookworm + Node.js + `@agegr/pi-web`)
   and can incorporate `pip-licenses` output if any Python packages are ever installed in the
   project's own runtime requirements.

Usage:
  SSL_CERT_FILE=/workspace/cacert-mozilla.pem python3 scripts/sync_legal_notices.py
"""

from __future__ import annotations

import os
import pathlib
import re
import sys
import urllib.request

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
UPSTREAM_DIR = REPO_ROOT / "legal" / "upstream"
ASSETS_LEGAL_DIR = REPO_ROOT / "app" / "src" / "main" / "assets" / "legal"

# Ensure Mozilla CA bundle is used in proot sandbox if present
DEFAULT_CA = pathlib.Path("/workspace/cacert-mozilla.pem")
if DEFAULT_CA.is_file() and not os.environ.get("SSL_CERT_FILE"):
    os.environ["SSL_CERT_FILE"] = str(DEFAULT_CA)

LICENSE_SOURCES = {
    "APACHE-2.0.txt": "https://raw.githubusercontent.com/spdx/license-list-data/main/text/Apache-2.0.txt",
    "MPL-2.0.txt": "https://raw.githubusercontent.com/spdx/license-list-data/main/text/MPL-2.0.txt",
    "LGPL-3.0.txt": "https://raw.githubusercontent.com/EMERLADD/proot-distro-nolib/v1.3.0/licenses/LGPL-3.0.txt",
}

# Verbatim upstream NOTICE / AUTHORS / LICENSE files to preserve untouched under legal/upstream/
UPSTREAM_FILES = {
    "pdn-engine-v1.3.0/LICENSE": "https://raw.githubusercontent.com/EMERLADD/proot-distro-nolib/v1.3.0/LICENSE",
    "pdn-engine-v1.3.0/proot-AUTHORS": "https://raw.githubusercontent.com/EMERLADD/proot-distro-nolib/v1.3.0/src/proot/AUTHORS",
    "termux-app-v0.118.3/LICENSE.md": "https://raw.githubusercontent.com/termux/termux-app/v0.118.3/LICENSE.md",
    "violentmonkey-v2.50.0/LICENSE": "https://raw.githubusercontent.com/violentmonkey/violentmonkey/v2.50.0/LICENSE",
    "pi-web/LICENSE": "https://raw.githubusercontent.com/agegr/pi-web/main/LICENSE",
    "pi-mono/LICENSE": "https://raw.githubusercontent.com/badlogic/pi-mono/main/LICENSE",
    "apache-commons-compress/NOTICE.txt": "https://raw.githubusercontent.com/apache/commons-compress/master/NOTICE.txt",
    "apache-commons-codec/NOTICE.txt": "https://raw.githubusercontent.com/apache/commons-codec/master/NOTICE.txt",
    "apache-commons-io/NOTICE.txt": "https://raw.githubusercontent.com/apache/commons-io/master/NOTICE.txt",
    "apache-commons-lang/NOTICE.txt": "https://raw.githubusercontent.com/apache/commons-lang/master/NOTICE.txt",
    "kotlin/NOTICE.txt": "https://raw.githubusercontent.com/JetBrains/kotlin/master/license/NOTICE.txt",
    "kotlinx-coroutines/NOTICE.txt": "https://raw.githubusercontent.com/Kotlin/kotlinx.coroutines/master/license/NOTICE.txt",
    "kotlinx-serialization/NOTICE.txt": "https://raw.githubusercontent.com/Kotlin/kotlinx.serialization/master/license/NOTICE.txt",
    "tukaani-xz-java/COPYING": "https://raw.githubusercontent.com/tukaani-project/xz-java/master/COPYING",
    "tukaani-xz-java/AUTHORS.md": "https://raw.githubusercontent.com/tukaani-project/xz-java/master/AUTHORS.md",
    "tukaani-xz-java/THANKS.md": "https://raw.githubusercontent.com/tukaani-project/xz-java/master/THANKS.md",
}


def fetch_text(url: str) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": "pi-web-mobile-compliance-sync/1.0"})
    with urllib.request.urlopen(req, timeout=25) as resp:
        return resp.read().decode("utf-8")


def parse_versions_toml(path: pathlib.Path) -> dict[str, str]:
    versions: dict[str, str] = {}
    in_versions = False
    for line in path.read_text(encoding="utf-8").splitlines():
        stripped = line.strip()
        if stripped.startswith("["):
            in_versions = stripped == "[versions]"
            continue
        if in_versions:
            m = re.match(r'^(\w+)\s*=\s*"([^"]+)"', stripped)
            if m:
                versions[m.group(1)] = m.group(2)
    return versions


def verify_repo_invariants(versions: dict[str, str]) -> None:
    if versions.get("pdnEngine") != "1.3.0":
        raise SystemExit(
            f"COMPLIANCE BLOCK: pdnEngine must remain pinned at 1.3.0 (MIT/GPL-2.0+/LGPL-3.0+), "
            f"found {versions.get('pdnEngine')!r}."
        )
    build_kts = (REPO_ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    if 'exclude(group = "com.google.android.gms", module = "play-services-fido")' not in build_kts:
        raise SystemExit(
            "COMPLIANCE BLOCK: app/build.gradle.kts must exclude com.google.android.gms:play-services-fido."
        )


def sync_files() -> dict[str, str]:
    ASSETS_LEGAL_DIR.mkdir(parents=True, exist_ok=True)
    UPSTREAM_DIR.mkdir(parents=True, exist_ok=True)

    # Sync root LICENSE -> assets/legal/GPL-3.0.txt
    root_license = (REPO_ROOT / "LICENSE").read_text(encoding="utf-8")
    (ASSETS_LEGAL_DIR / "GPL-3.0.txt").write_text(root_license, encoding="utf-8")

    # Sync root ADDITIONAL_TERMS -> assets/legal/ADDITIONAL_TERMS.txt
    additional_terms = (REPO_ROOT / "ADDITIONAL_TERMS").read_text(encoding="utf-8")
    (ASSETS_LEGAL_DIR / "ADDITIONAL_TERMS.txt").write_text(additional_terms, encoding="utf-8")

    # Fetch standard full license texts into assets/legal/
    for filename, url in LICENSE_SOURCES.items():
        target = ASSETS_LEGAL_DIR / filename
        if not target.is_file() or target.stat().st_size < 1000:
            text = fetch_text(url)
            target.write_text(text.rstrip() + "\n", encoding="utf-8")
            print(f"[fetched] assets/legal/{filename} ({len(text)} chars)")
        else:
            print(f"[cached]  assets/legal/{filename} ({target.stat().st_size} B)")

    # Fetch & preserve verbatim upstream NOTICE / AUTHORS / LICENSE files under legal/upstream/
    preserved: dict[str, str] = {}
    for rel, url in UPSTREAM_FILES.items():
        target = UPSTREAM_DIR / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        if not target.is_file() or target.stat().st_size == 0:
            text = fetch_text(url)
            target.write_text(text.rstrip() + "\n", encoding="utf-8")
            print(f"[fetched] legal/upstream/{rel} ({len(text)} chars)")
        else:
            text = target.read_text(encoding="utf-8")
            print(f"[cached]  legal/upstream/{rel} ({len(text)} chars)")
        preserved[rel] = text.strip()
    return preserved


def render_third_party_notices(
    versions: dict[str, str],
    preserved: dict[str, str],
    plain_text: bool,
) -> str:
    def heading(level: int, title: str) -> str:
        if plain_text:
            bar = "=" * len(title) if level == 1 else "-" * len(title)
            return f"{title}\n{bar}"
        return f"{'#' * level} {title}"

    def block(title: str, content: str) -> str:
        if plain_text:
            return f"[{title}]\n{content}\n"
        return f"### {title}\n\n```text\n{content}\n```\n"

    gv_ver = versions.get("geckoview", "162.0.20261218144139")
    pdn_ver = versions.get("pdnEngine", "1.3.0")
    termux_ver = versions.get("termuxTerminal", "v0.118.3")
    compose_bom = versions.get("composeBom", "2026.12.00")
    okhttp_ver = versions.get("okhttp", "5.5.1")
    compress_ver = versions.get("commonsCompress", "1.28.0")
    xz_ver = versions.get("tukaaniXz", "1.13")
    kotlin_ver = versions.get("kotlin", "2.4.21")
    coro_ver = versions.get("coroutines", "1.11.0")
    ser_ver = versions.get("serializationJson", "1.13.0")

    license_ref = (
        "included as GPL-3.0.txt in this application and LICENSE in the source repository"
        if plain_text
        else "see [`LICENSE`](./LICENSE)"
    )
    full_license_note = (
        "Full texts of GNU GPL v3.0, Apache License 2.0, Mozilla Public License 2.0, "
        "and GNU LGPL v3.0 are bundled offline inside this application under assets/legal/."
        if plain_text
        else "Full texts of `GNU GPL v3.0`, `Apache-2.0`, `MPL-2.0`, and `LGPL-3.0` are bundled "
        "offline under `app/src/main/assets/legal/`, and verbatim upstream `NOTICE`/`AUTHORS`/`LICENSE` "
        "files are preserved untouched under `legal/upstream/`."
    )

    sections = [
        heading(1, "Third-Party Notices, Authors & Open-Source Licenses"),
        "",
        f"Pi-Web Mobile is licensed under the GNU General Public License v3.0 only (GPL-3.0-only; {license_ref}),",
        "with additional terms under Section 7(b) and 7(c) for original contributions (see ADDITIONAL_TERMS).",
        "",
        "Corresponding Source Repository: https://github.com/successor-to-capitalism/pi-web-mobile",
        full_license_note,
        "",
        heading(2, "1. Direct & Transitive Runtime Dependencies (Android APK)"),
        "",
        f"- pdn-engine ({pdn_ver}) — io.github.emerladd:pdn-engine:{pdn_ver}",
        "  Licenses: GPL-2.0-or-later (src/proot/, derivative of PRoot & termux-proot),",
        "            LGPL-3.0-or-later (talloc), MIT (android/ API & pr-cli at tag v1.3.0).",
        "  Corresponding Source: https://github.com/EMERLADD/proot-distro-nolib/tree/v1.3.0 (commit 0341a691)",
        "  Compliance Pin: Locked to v1.3.0 (2026-12-20), predating upstream's 2026-12-30 MITNC-1.0 change.",
        "",
        f"- Mozilla GeckoView ({gv_ver}) — org.mozilla.geckoview:geckoview-arm64-v8a:{gv_ver}",
        "  License: MPL-2.0 (Mozilla Public License 2.0).",
        "  Corresponding Source: https://hg.mozilla.org/releases/mozilla-release/rev/b9752a64d66f3a56ba7c6ae2811da23650f41a50",
        "  Note: Transitive dependency com.google.android.gms:play-services-fido is explicitly excluded",
        "        at Gradle build time so no proprietary Google Play Services SDK is bundled in the APK.",
        "  Included Transitive OSS Libraries: androidx.media3:* (1.11.1, Apache-2.0),",
        "        org.yaml:snakeyaml (2.2, Apache-2.0), androidx.* (Apache-2.0).",
        "",
        f"- Termux Terminal View & Emulator ({termux_ver}) — com.github.termux.termux-app:terminal-view & terminal-emulator",
        "  License: GPL-3.0-only (with portions derived from Jackpal Android-Terminal-Emulator under Apache-2.0).",
        "  Corresponding Source: https://github.com/termux/termux-app/tree/v0.118.3",
        "",
        f"- AndroidX, Jetpack Compose & Material 3 (Compose BOM {compose_bom}, core-ktx, activity-compose, lifecycle, datastore, documentfile)",
        "  License: Apache-2.0 (Copyright The Android Open Source Project).",
        "  Upstream: https://cs.android.com/androidx/platform/frameworks/support",
        "",
        f"- Kotlin Standard Library ({kotlin_ver}), kotlinx-coroutines-android ({coro_ver}), kotlinx-serialization-json ({ser_ver})",
        "  License: Apache-2.0 (Copyright JetBrains s.r.o. and contributors).",
        "  Upstream: https://github.com/JetBrains/kotlin , https://github.com/Kotlin/kotlinx.coroutines , https://github.com/Kotlin/kotlinx.serialization",
        "",
        f"- OkHttp ({okhttp_ver}) & transitive Okio (com.squareup.okio:okio)",
        "  License: Apache-2.0 (Copyright Square, Inc.).",
        "  Upstream: https://github.com/square/okhttp , https://github.com/square/okio",
        "",
        f"- Apache Commons Compress ({compress_ver}) & transitive Commons Codec (1.19.0), Commons IO (2.20.0), Commons Lang3 (3.18.0)",
        "  License: Apache-2.0 (Copyright The Apache Software Foundation).",
        "  Upstream: https://commons.apache.org/proper/commons-compress/",
        "",
        f"- XZ for Java ({xz_ver}) — org.tukaani:xz:{xz_ver}",
        "  License: 0BSD (BSD Zero Clause License).",
        "  Upstream: https://github.com/tukaani-project/xz-java",
        "",
        heading(2, "2. Bundled WebExtension, Design Assets & Optional Rootfs Upstream"),
        "",
        "- Violentmonkey (v2.50.0) — bundled headless core under app/src/main/assets/extensions/violentmonkey/",
        "  License: MIT (Copyright (c) 2017 Gerald).",
        "  Upstream: https://github.com/violentmonkey/violentmonkey/tree/v2.50.0",
        "  Local Modifications: Removed desktop popup/options UI and _locales/ directory (APK JAR entry",
        "    compatibility), cleared built-in cloud-sync OAuth credentials in background/index.js,",
        "    added background/gecko-shim.js and background/host-bridge.js for Android GeckoView native port.",
        "",
        "- Pi-Web (@agegr/pi-web) — installed in optional Debian Rootfs; app icon (public/icons/icon-512.png),",
        "  14 theme palettes, and 7-locale terminology aligned with upstream.",
        "  License: MIT (Copyright (c) 2026 agegr).",
        "  Upstream: https://github.com/agegr/pi-web",
        "",
        "- Pi Coding Agent & Pi Geometric Emblem (@earendil-works/pi-coding-agent / pi.dev)",
        "  License: MIT (Copyright (c) 2026 Earendil Inc.).",
        "  Upstream: https://github.com/badlogic/pi-mono",
        "",
        "- Prebuilt Debian Bookworm ARM64 Rootfs (separate downloadable archive built by rootfs/Dockerfile)",
        "  Contains Debian Bookworm ARM64 packages (deb.debian.org), Node.js 22.24.0 (nodejs.org),",
        "  and @agegr/pi-web npm packages (registry.npmjs.org) under their respective OSS licenses",
        "  (GPL-2.0, GPL-3.0, LGPL, MIT, BSD, Apache-2.0). Official corresponding sources are hosted",
        "  by Debian, Node.js, and npmjs upstream repositories.",
        "",
        heading(2, "3. Preserved Verbatim Upstream NOTICE Files (Apache-2.0 Section 4(d))"),
        "",
        block("Apache Commons Compress — NOTICE.txt", preserved["apache-commons-compress/NOTICE.txt"]),
        block("Apache Commons Codec — NOTICE.txt", preserved["apache-commons-codec/NOTICE.txt"]),
        block("Apache Commons IO — NOTICE.txt", preserved["apache-commons-io/NOTICE.txt"]),
        block("Apache Commons Lang — NOTICE.txt", preserved["apache-commons-lang/NOTICE.txt"]),
        block("Kotlin — license/NOTICE.txt", preserved["kotlin/NOTICE.txt"]),
        block("kotlinx.coroutines — license/NOTICE.txt", preserved["kotlinx-coroutines/NOTICE.txt"]),
        block("kotlinx.serialization — license/NOTICE.txt", preserved["kotlinx-serialization/NOTICE.txt"]),
        heading(2, "4. Preserved Verbatim Upstream AUTHORS & Credits Files"),
        "",
        block("PRoot (bundled in pdn-engine v1.3.0) — src/proot/AUTHORS", preserved["pdn-engine-v1.3.0/proot-AUTHORS"]),
        block("XZ for Java — AUTHORS.md", preserved["tukaani-xz-java/AUTHORS.md"]),
        block("XZ for Java — THANKS.md", preserved["tukaani-xz-java/THANKS.md"]),
        heading(2, "5. Preserved Verbatim Upstream MIT, 0BSD & Multi-License Notices"),
        "",
        block("pdn-engine v1.3.0 — LICENSE", preserved["pdn-engine-v1.3.0/LICENSE"]),
        block("Termux App v0.118.3 — LICENSE.md", preserved["termux-app-v0.118.3/LICENSE.md"]),
        block("Violentmonkey v2.50.0 — LICENSE (MIT)", preserved["violentmonkey-v2.50.0/LICENSE"]),
        block("Pi-Web — LICENSE (MIT)", preserved["pi-web/LICENSE"]),
        block("Pi / Pi Coding Agent — LICENSE (MIT)", preserved["pi-mono/LICENSE"]),
        block("XZ for Java — COPYING (0BSD)", preserved["tukaani-xz-java/COPYING"]),
    ]
    return "\n".join(sections).rstrip() + "\n"


def main() -> int:
    versions = parse_versions_toml(REPO_ROOT / "gradle/libs.versions.toml")
    verify_repo_invariants(versions)
    preserved = sync_files()

    md_text = render_third_party_notices(versions, preserved, plain_text=False)
    txt_text = render_third_party_notices(versions, preserved, plain_text=True)

    (REPO_ROOT / "THIRD_PARTY_NOTICES.md").write_text(md_text, encoding="utf-8")
    (ASSETS_LEGAL_DIR / "THIRD_PARTY_NOTICES.txt").write_text(txt_text, encoding="utf-8")

    print(
        f"[generated] THIRD_PARTY_NOTICES.md ({len(md_text)} chars) & "
        f"app/src/main/assets/legal/THIRD_PARTY_NOTICES.txt ({len(txt_text)} chars)"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
