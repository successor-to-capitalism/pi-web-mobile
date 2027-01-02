// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Lightweight compatibility shim loaded BEFORE official Violentmonkey `background/index.js`
 * inside GeckoView Android.
 *
 * Ensures optional desktop WebExtension APIs (`notifications`, `permissions`, `browserAction`)
 * have safe no-op fallbacks if GeckoView omits them, while keeping Violentmonkey's core
 * runtime (`webRequest`, `contentScripts`, `storage`, `tabs`, `cookies`, `injected.js`,
 * `injected-web.js`) 100% genuine and untouched.
 */
"use strict";

(function () {
  const b = typeof browser !== "undefined" ? browser : null;
  if (!b) return;

  const noopEvent = () => ({
    addListener() {},
    removeListener() {},
    hasListener() { return false; },
  });

  // Capture any background runtime errors so they can be forwarded to Android host logs
  const capturedErrors = [];
  globalThis.__piVmErrors = capturedErrors;
  const recordErr = (prefix, err) => {
    try {
      const msg = err && (err.stack || err.message) ? (err.stack || err.message) : String(err);
      capturedErrors.push(prefix + ": " + msg);
      if (capturedErrors.length > 20) capturedErrors.shift();
    } catch (_) {}
  };
  if (typeof addEventListener === "function") {
    addEventListener("error", (e) => recordErr("bg-error", (e && (e.error || e.message)) || e));
    addEventListener("unhandledrejection", (e) => recordErr("bg-rejection", e && e.reason));
  }

  if (b.webRequest) {
    try {
      if (!b.webRequest.OnBeforeSendHeadersOptions) {
        b.webRequest.OnBeforeSendHeadersOptions = {};
      }
      if (!b.webRequest.OnHeadersReceivedOptions) {
        b.webRequest.OnHeadersReceivedOptions = {};
      }
    } catch (_) {}
  }

  if (!b.notifications) {
    try {
      b.notifications = {
        create: async (id) => id || ("vm-notif-" + Date.now()),
        clear: async () => true,
        onClicked: noopEvent(),
        onClosed: noopEvent(),
      };
    } catch (_) {}
  }

  if (!b.permissions) {
    try {
      b.permissions = {
        contains: async () => false,
        request: async () => false,
        remove: async () => false,
        onAdded: noopEvent(),
        onRemoved: noopEvent(),
      };
    } catch (_) {}
  }

  if (!b.browserAction) {
    try {
      b.browserAction = {
        setIcon: async () => {},
        setBadgeText: async () => {},
        setBadgeBackgroundColor: async () => {},
        setTitle: async () => {},
        enable: async () => {},
        disable: async () => {},
      };
    } catch (_) {}
  }
})();
