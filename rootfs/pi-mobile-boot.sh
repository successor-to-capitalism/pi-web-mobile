#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Copyright (C) 2026 Pi-Web Mobile Contributors
# Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
# Container entrypoint executed inside PRoot by EngineService (`PdnProotRuntime`).
# Enables Node 22 V8 compile cache, launches `@agegr/pi-web`'s `bin/next-server.js` directly
# (skipping the redundant outer CLI Node process), and falls back to `pi-web` if absent.
set -euo pipefail

export HOME="/root"
export PATH="/usr/local/bin:/usr/bin:/bin"
export PI_WEB_NO_OPEN=1
export PI_WEB_SKIP_VERSION_CHECK=1
export PI_WEB_HOSTNAME="127.0.0.1"
export PORT="30141"
# Full-performance policy: never auto-reclaim idle sessions or cap workers/heap
export PI_WEB_IDLE_TIMEOUT_MS=0
# Node 22 persistent V8 bytecode compile cache (dramatically accelerates subsequent boots)
export NODE_COMPILE_CACHE="/var/cache/node-compile-cache"
mkdir -p "$NODE_COMPILE_CACHE" 2>/dev/null || true

# PI_WEB_PASSWORD and optional HTTP_PROXY / HTTPS_PROXY / NO_PROXY are injected via process env
PKG_DIR="/usr/local/lib/node_modules/@agegr/pi-web"
if [ -f "$PKG_DIR/bin/next-server.js" ] && [ -d "$PKG_DIR/.next" ]; then
  cd "$PKG_DIR"
  exec /usr/local/bin/node "$PKG_DIR/bin/next-server.js" start -H 127.0.0.1 -p 30141
fi

exec pi-web --no-open -H 127.0.0.1 -p 30141
