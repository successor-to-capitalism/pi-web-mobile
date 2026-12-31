# syntax=docker/dockerfile:1
# Builds the preconfigured ARM64 Debian Bookworm rootfs for Pi-Web Mobile:
# - Official deb.debian.org base CLI tools (git, python3, ripgrep, fd, jq, openssh, etc.)
# - Prebuilt official Node.js 22.x linux-arm64 binary + global `@agegr/pi-web`
# - Container boot entrypoint `/usr/local/bin/pi-mobile-boot.sh`
# - Trims non-runtime docs/man/locales/tests/source-maps to cut file count & speed up extraction
FROM --platform=linux/arm64 debian:bookworm-slim

ARG NODE_VERSION=22.24.0
ARG PI_WEB_VERSION=latest

ENV DEBIAN_FRONTEND=noninteractive \
    LANG=C.UTF-8 \
    LC_ALL=C.UTF-8 \
    NODE_COMPILE_CACHE=/var/cache/node-compile-cache \
    PATH="/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"

# 1. Base Debian Bookworm packages from official deb.debian.org international mirror
RUN apt-get update && apt-get install -y --no-install-recommends \
      bash \
      ca-certificates \
      curl \
      fd-find \
      git \
      jq \
      openssh-client \
      procps \
      python3 \
      ripgrep \
      tar \
      unzip \
      xz-utils \
    && ln -sf /usr/bin/fdfind /usr/local/bin/fd \
    && rm -rf /var/lib/apt/lists/* /var/cache/apt/archives/*

# 2. Official prebuilt Node.js ARM64 tarball (zero local compilation)
RUN set -eux; \
    ARCH_TAR="node-v${NODE_VERSION}-linux-arm64.tar.xz"; \
    curl -fsSL "https://nodejs.org/dist/v${NODE_VERSION}/${ARCH_TAR}" -o "/tmp/${ARCH_TAR}"; \
    curl -fsSL "https://nodejs.org/dist/v${NODE_VERSION}/SHASUMS256.txt" -o /tmp/SHASUMS256.txt; \
    grep " ${ARCH_TAR}$" /tmp/SHASUMS256.txt | (cd /tmp && sha256sum -c -); \
    tar -xJf "/tmp/${ARCH_TAR}" -C /usr/local --strip-components=1; \
    rm -f "/tmp/${ARCH_TAR}" /tmp/SHASUMS256.txt; \
    node -v; \
    npm -v

# 3. Install @agegr/pi-web from official npmjs registry (native ARM64 postinstall)
RUN set -eux; \
    npm config set registry https://registry.npmjs.org/; \
    npm install -g "@agegr/pi-web@${PI_WEB_VERSION}"; \
    npm cache clean --force; \
    rm -rf /root/.npm /tmp/*

# 4. Install boot script, prepare mount points & compile cache dir
COPY pi-mobile-boot.sh /usr/local/bin/pi-mobile-boot.sh
RUN chmod 0755 /usr/local/bin/pi-mobile-boot.sh \
    && mkdir -p /workspace /root/.pi/agent /var/cache/node-compile-cache

# 5. Trim non-runtime docs, man pages, locales, python tests, and source maps
#    (keeps /usr/local/include/node/node_version.h so host app reads Node version from disk)
RUN set -eux; \
    rm -rf \
      /usr/share/doc/* \
      /usr/share/man/* \
      /usr/share/info/* \
      /usr/share/lintian/* \
      /usr/share/linda/* \
      /usr/local/share/doc \
      /usr/local/share/man \
      /usr/local/lib/node_modules/npm/docs \
      /usr/local/lib/node_modules/npm/man \
      /usr/lib/python3.*/test \
      /usr/lib/python3.*/unittest \
      /usr/lib/python3.*/idlelib \
      /usr/lib/python3.*/tkinter \
      /usr/lib/python3.*/turtledemo \
      /usr/lib/python3.*/ensurepip; \
    find /usr/share/locale -mindepth 1 -maxdepth 1 ! -name 'locale.alias' -exec rm -rf {} + 2>/dev/null || true; \
    find /usr/lib/python3* -type d -name '__pycache__' -exec rm -rf {} + 2>/dev/null || true; \
    find /usr/local/lib/node_modules/@agegr/pi-web/node_modules -type f \( -name '*.map' -o -name '*.d.ts' -o -name '*.d.mts' -o -name '*.d.cts' \) -delete 2>/dev/null || true; \
    rm -rf /tmp/* /var/tmp/*

# 6. Smoke test & warm initial V8 compile cache inside native ARM64 build environment
RUN node -v && pi-web version
