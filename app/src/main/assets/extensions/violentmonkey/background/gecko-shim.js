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
