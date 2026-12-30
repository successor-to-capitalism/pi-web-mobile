#!/usr/bin/env bash
# Container entrypoint executed inside PRoot by EngineService (`PdnProotRuntime`).
# Configures loopback host/port, full-performance idle policy (`PI_WEB_IDLE_TIMEOUT_MS=0`),
# and launches `@agegr/pi-web` with `PI_WEB_PASSWORD` inherited from process env.
set -euo pipefail

export HOME="/root"
export PATH="/usr/local/bin:/usr/bin:/bin"
export PI_WEB_NO_OPEN=1
export PI_WEB_SKIP_VERSION_CHECK=1
export PI_WEB_HOSTNAME="127.0.0.1"
export PORT="30141"
# Full-performance policy: never auto-reclaim idle sessions or cap workers/heap
export PI_WEB_IDLE_TIMEOUT_MS=0
# PI_WEB_PASSWORD and optional HTTP_PROXY / HTTPS_PROXY / NO_PROXY are injected via process env

exec pi-web --no-open -H 127.0.0.1 -p 30141
