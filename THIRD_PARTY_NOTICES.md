# Third-Party Notices, Authors & Open-Source Licenses

Pi-Web Mobile is licensed under the GNU General Public License v3.0 only (GPL-3.0-only; see [`LICENSE`](./LICENSE)),
with additional terms under Section 7(b) and 7(c) for original contributions (see ADDITIONAL_TERMS).

Corresponding Source Repository: https://github.com/successor-to-capitalism/pi-web-mobile
Full texts of `GNU GPL v3.0`, `Apache-2.0`, `MPL-2.0`, and `LGPL-3.0` are bundled offline under `app/src/main/assets/legal/`, and verbatim upstream `NOTICE`/`AUTHORS`/`LICENSE` files are preserved untouched under `legal/upstream/`.

## 1. Direct & Transitive Runtime Dependencies (Android APK)

- pdn-engine (1.3.0) — io.github.emerladd:pdn-engine:1.3.0
  Licenses: GPL-2.0-or-later (src/proot/, derivative of PRoot & termux-proot),
            LGPL-3.0-or-later (talloc), MIT (android/ API & pr-cli at tag v1.3.0).
  Corresponding Source: https://github.com/EMERLADD/proot-distro-nolib/tree/v1.3.0 (commit 0341a691)
  Compliance Pin: Locked to v1.3.0 (2026-12-20), predating upstream's 2026-12-30 MITNC-1.0 change.

- Mozilla GeckoView (162.0.20261218144139) — org.mozilla.geckoview:geckoview-arm64-v8a:162.0.20261218144139
  License: MPL-2.0 (Mozilla Public License 2.0).
  Corresponding Source: https://hg.mozilla.org/releases/mozilla-release/rev/b9752a64d66f3a56ba7c6ae2811da23650f41a50
  Note: Transitive dependency com.google.android.gms:play-services-fido is explicitly excluded
        at Gradle build time so no proprietary Google Play Services SDK is bundled in the APK.
  Included Transitive OSS Libraries: androidx.media3:* (1.11.1, Apache-2.0),
        org.yaml:snakeyaml (2.2, Apache-2.0), androidx.* (Apache-2.0).

- Termux Terminal View & Emulator (v0.118.3) — com.github.termux.termux-app:terminal-view & terminal-emulator
  License: GPL-3.0-only (with portions derived from Jackpal Android-Terminal-Emulator under Apache-2.0).
  Corresponding Source: https://github.com/termux/termux-app/tree/v0.118.3

- AndroidX, Jetpack Compose & Material 3 (Compose BOM 2026.12.00, core-ktx, activity-compose, lifecycle, datastore, documentfile)
  License: Apache-2.0 (Copyright The Android Open Source Project).
  Upstream: https://cs.android.com/androidx/platform/frameworks/support

- Kotlin Standard Library (2.4.21), kotlinx-coroutines-android (1.11.0), kotlinx-serialization-json (1.13.0)
  License: Apache-2.0 (Copyright JetBrains s.r.o. and contributors).
  Upstream: https://github.com/JetBrains/kotlin , https://github.com/Kotlin/kotlinx.coroutines , https://github.com/Kotlin/kotlinx.serialization

- OkHttp (5.5.1) & transitive Okio (com.squareup.okio:okio)
  License: Apache-2.0 (Copyright Square, Inc.).
  Upstream: https://github.com/square/okhttp , https://github.com/square/okio

- Apache Commons Compress (1.28.0) & transitive Commons Codec (1.19.0), Commons IO (2.20.0), Commons Lang3 (3.18.0)
  License: Apache-2.0 (Copyright The Apache Software Foundation).
  Upstream: https://commons.apache.org/proper/commons-compress/

- XZ for Java (1.13) — org.tukaani:xz:1.13
  License: 0BSD (BSD Zero Clause License).
  Upstream: https://github.com/tukaani-project/xz-java

## 2. Bundled WebExtension, Design Assets & Optional Rootfs Upstream

- Violentmonkey (v2.50.0) — bundled headless core under app/src/main/assets/extensions/violentmonkey/
  License: MIT (Copyright (c) 2017 Gerald).
  Upstream: https://github.com/violentmonkey/violentmonkey/tree/v2.50.0
  Local Modifications: Removed desktop popup/options UI and _locales/ directory (APK JAR entry
    compatibility), cleared built-in cloud-sync OAuth credentials in background/index.js,
    added background/gecko-shim.js and background/host-bridge.js for Android GeckoView native port.

- Pi-Web (@agegr/pi-web) — installed in optional Debian Rootfs; app icon (public/icons/icon-512.png),
  14 theme palettes, and 7-locale terminology aligned with upstream.
  License: MIT (Copyright (c) 2026 agegr).
  Upstream: https://github.com/agegr/pi-web

- Pi Coding Agent & Pi Geometric Emblem (@earendil-works/pi-coding-agent / pi.dev)
  License: MIT (Copyright (c) 2026 Earendil Inc.).
  Upstream: https://github.com/badlogic/pi-mono

- Prebuilt Debian Bookworm ARM64 Rootfs (separate downloadable archive built by rootfs/Dockerfile)
  Contains Debian Bookworm ARM64 packages (deb.debian.org), Node.js 22.24.0 (nodejs.org),
  and @agegr/pi-web npm packages (registry.npmjs.org) under their respective OSS licenses
  (GPL-2.0, GPL-3.0, LGPL, MIT, BSD, Apache-2.0). Official corresponding sources are hosted
  by Debian, Node.js, and npmjs upstream repositories.

## 3. Preserved Verbatim Upstream NOTICE Files (Apache-2.0 Section 4(d))

### Apache Commons Compress — NOTICE.txt

```text
Apache Commons Compress
Copyright 2002-2026 The Apache Software Foundation

This product includes software developed at
The Apache Software Foundation (https://www.apache.org/).
```

### Apache Commons Codec — NOTICE.txt

```text
Apache Commons Codec
Copyright 2002-2026 The Apache Software Foundation

This product includes software developed at
The Apache Software Foundation (https://www.apache.org/).
```

### Apache Commons IO — NOTICE.txt

```text
Apache Commons IO
Copyright 2002-2026 The Apache Software Foundation

This product includes software developed at
The Apache Software Foundation (https://www.apache.org/).
```

### Apache Commons Lang — NOTICE.txt

```text
Apache Commons Lang
Copyright 2001-2026 The Apache Software Foundation

This product includes software developed at
The Apache Software Foundation (https://www.apache.org/).
```

### Kotlin — license/NOTICE.txt

```text
=========================================================================
   ==  NOTICE file corresponding to the section 4 d of                    ==
   ==  the Apache License, Version 2.0,                                   ==
   ==  in this case for the Kotlin Compiler distribution.                 ==
   =========================================================================

   Kotlin Compiler
   Copyright 2010-2024 JetBrains s.r.o and respective authors and developers
```

### kotlinx.coroutines — license/NOTICE.txt

```text
=========================================================================
==  NOTICE file corresponding to the section 4 d of                    ==
==  the Apache License, Version 2.0,                                   ==
==  in this case for the kotlinx.coroutines library.                   ==
=========================================================================

kotlinx.coroutines library.
Copyright 2016-2025 JetBrains s.r.o and contributors
```

### kotlinx.serialization — license/NOTICE.txt

```text
=========================================================================
   ==  NOTICE file corresponding to the section 4 d of                    ==
   ==  the Apache License, Version 2.0,                                   ==
   ==  in this case for the kotlix.serialization library.                 ==
   =========================================================================

   kotlinx.serialization library.
   Copyright 2017-2019 JetBrains s.r.o and respective authors and developers
```

## 4. Preserved Verbatim Upstream AUTHORS & Credits Files

### PRoot (bundled in pdn-engine v1.3.0) — src/proot/AUTHORS

```text
The copyright holder for PRoot and CARE is STMicroelectronics, these
tools were originally developed in the Compilation Expertise Center by:

Cédric VINCENT <cedric.vincent@st.com>
        Original author, maintainer.

Rémi DURAFFORT <remi.duraffort@st.com>
        Improved the -0 feature, many experiments, bug reports, fixes, and articles.

Christophe GUILLON <christophe.guillon@st.com>
        Improved CARE, plugin experiments, bug reports, and fixes.

Yves JANIN <yves.janin@st.com>
        Support for the i386 architecture, many experiments and bug reports.

Antoine MOYNAULT <antoine.moynault@st.com>
        Many experiments and bug reports.

Claire ROBINE <claire.robine@st.com>
        Many bug fixes.

Clément BAZIN <clement@bazin-fr.org>
        Plugins interface, dependency tracker plugin, and bug reports.

Christian BERTIN <christian.bertin@st.com>
        Valuable support.

Denis FERRANTI <denis.ferranti@st.com>
        Valuable support.

Paul GHALEB <paul.ghaleb@st.com>
        User manual review.

Lucas Ramage <ramage.lucas@protonmail.com>
        Website re-design, documentation, maintainer.
```

### XZ for Java — AUTHORS.md

```text
The authors of XZ for Java
==========================

  XZ for Java is developed and maintained by
  Lasse Collin <lasse.collin@tukaani.org>.

  Major parts of XZ for Java are based on code written by
  Igor Pavlov in the [LZMA SDK](<https://7-zip.org/sdk.html>).

  Other authors:
   * Brett Okken <brett.okken.os@gmail.com>

  Many people have contributed improvements or reported bugs.
  Most of these people are mentioned in the file THANKS.md.
```

### XZ for Java — THANKS.md

```text
Thanks
======

People (in alphabetical order):
  - Stefan Bodewig
  - Carl Hasselskog
  - Sam James
  - Simon Legner
  - Konstantinos Margaritis
  - Arunesh Mathur
  - Jim Meyering
  - Benoit Nadeau
  - Adrien Nader
  - Brett Okken
  - Igor Sakovich
  - Christian Schlichtherle
  - Matthias Stevens
  - Alyosha Vasilieva
  - Daniel Wilhelm

Companies (in alphabetical order):
  - Cerner
  - Red Hat
```

## 5. Preserved Verbatim Upstream MIT, 0BSD & Multi-License Notices

### pdn-engine v1.3.0 — LICENSE

```text
pr — Multi-License
==================

This project uses different licenses for different components.

Component License Map
---------------------

  src/proot/                    GPL-2.0-or-later  (derivative of proot/termux-proot)
  src/scripts/plugins/          GPL-3.0-or-later  (derivative of termux-proot-distro)
  src/pr-cli/                   MIT
  src/proot-integration-test/   MIT
  android/                      MIT
  src/scripts/bootstrap.sh      MIT
  scripts/                      MIT
  docs/                         MIT

Vendor submodules (READ ONLY, not modified):
  vendor/proot/                 GPL-2.0
  vendor/termux-proot/          GPL-2.0
  vendor/termux-proot-distro/   GPL-3.0
  vendor/busybox/               GPL-2.0
  vendor/samba/                 GPL-3.0
  vendor/musl/                  MIT
  vendor/bionic/                BSD (AOSP)
  vendor/termlib/               Apache-2.0

Full license texts are in the vendor subdirectories.

GPL-2.0-or-later
-----------------

This license applies to src/proot/ (derivative work of proot v5.4.0 by
STMicroelectronics / Cédric Vincent, and termux-proot by Termux contributors).

Full text: vendor/proot/COPYING

GPL-3.0-or-later
-----------------

This license applies to src/scripts/plugins/ (derivative work of termux-proot-distro
by Termux contributors).

Full text: vendor/termux-proot-distro/LICENSE

MIT License
-----------

Copyright (c) 2026 pr contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### Termux App v0.118.3 — LICENSE.md

```text
The `termux/termux-app` repository is released under [GPLv3 only](https://www.gnu.org/licenses/gpl-3.0.html) license.

### Exceptions

- [Terminal Emulator for Android](https://github.com/jackpal/Android-Terminal-Emulator) code is used which is released under [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0). Check [`terminal-view`](terminal-view) and [`terminal-emulator`](terminal-emulator) libraries.
- Check [`termux-shared/LICENSE.md`](termux-shared/LICENSE.md) for `termux-shared` library related exceptions.
```

### Violentmonkey v2.50.0 — LICENSE (MIT)

```text
MIT License

Copyright (c) 2017 Gerald

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### Pi-Web — LICENSE (MIT)

```text
MIT License

Copyright (c) 2026 agegr

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### Pi / Pi Coding Agent — LICENSE (MIT)

```text
MIT License

Copyright (c) 2026 Earendil Inc.

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### XZ for Java — COPYING (0BSD)

```text
Copyright (C) The XZ for Java authors and contributors

Permission to use, copy, modify, and/or distribute this
software for any purpose with or without fee is hereby granted.

THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL
WARRANTIES WITH REGARD TO THIS SOFTWARE INCLUDING ALL IMPLIED
WARRANTIES OF MERCHANTABILITY AND FITNESS. IN NO EVENT SHALL
THE AUTHOR BE LIABLE FOR ANY SPECIAL, DIRECT, INDIRECT, OR
CONSEQUENTIAL DAMAGES OR ANY DAMAGES WHATSOEVER RESULTING FROM
LOSS OF USE, DATA OR PROFITS, WHETHER IN AN ACTION OF CONTRACT,
NEGLIGENCE OR OTHER TORTIOUS ACTION, ARISING OUT OF OR IN
CONNECTION WITH THE USE OR PERFORMANCE OF THIS SOFTWARE.
```
