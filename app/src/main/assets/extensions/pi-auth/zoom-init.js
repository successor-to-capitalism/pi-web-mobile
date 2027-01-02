// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Built-in GeckoView WebExtension document_start script scoped to `http://127.0.0.1:30141`.
 *
 * Applies persisted CSS `zoom` with `100%` viewport height compensation before first paint
 * to avoid FOUC and prevent Gecko's `100dvh` zoom multiplication from leaving blank margins
 * or clipping the bottom composer.
 */
"use strict";

if (window.location.origin === "http://127.0.0.1:30141") {
  const STORAGE_KEY = "pi_mobile_web_zoom_pct";
  const STYLE_ID = "pi-mobile-zoom-style";
  const MIN_ZOOM = 50;
  const MAX_ZOOM = 200;

  function applyWebZoom(percent) {
    const raw = Number(percent);
    const clamped = Math.min(MAX_ZOOM, Math.max(MIN_ZOOM, Math.round(Number.isFinite(raw) ? raw : 100)));

    try {
      window.localStorage.setItem(STORAGE_KEY, String(clamped));
    } catch (_) {
      // Ignore storage errors in restricted contexts
    }

    const existing = document.getElementById(STYLE_ID);
    if (clamped === 100) {
      if (existing && existing.parentNode) {
        existing.parentNode.removeChild(existing);
      }
      return;
    }

    const z = (clamped / 100).toFixed(4);
    const css = [
      "html {",
      `  zoom: ${z} !important;`,
      "  width: 100% !important;",
      "  height: 100% !important;",
      "  --app-viewport-height: 100% !important;",
      "}",
      "body {",
      "  width: 100% !important;",
      "  height: 100% !important;",
      "}",
      ".config-panel-root.is-modal > .config-panel-surface {",
      "  max-width: calc(100% - 16px) !important;",
      "  max-height: calc(100% - 16px) !important;",
      "}",
    ].join("\n");

    const styleEl = existing || document.createElement("style");
    styleEl.id = STYLE_ID;
    styleEl.textContent = css;
    if (!styleEl.parentNode) {
      const target = document.head || document.documentElement;
      if (target) {
        target.appendChild(styleEl);
      }
    }
  }

  window.__piMobileApplyWebZoom = applyWebZoom;

  try {
    const cached = window.localStorage.getItem(STORAGE_KEY);
    if (cached !== null) {
      applyWebZoom(cached);
    }
  } catch (_) {
    // Ignore storage read errors
  }
}
