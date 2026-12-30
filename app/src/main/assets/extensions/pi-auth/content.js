/**
 * Built-in GeckoView WebExtension content script scoped to `http://127.0.0.1:30141`.
 * Non-destructively forwards `pi-web:session-row-contextmenu` events to the Android host.
 */
"use strict";

// Gecko MatchPattern omits ports (`http://127.0.0.1/*`), so guard exact Pi-Web origin here.
if (window.location.origin === "http://127.0.0.1:30141") {
  // Listen for Pi-Web's official session-row context menu event without canceling it,
  // so built-in web actions remain intact while the Android host can offer "Open in New Tab".
  window.addEventListener("pi-web:session-row-contextmenu", (event) => {
    const detail = event && event.detail;
    if (!detail || typeof detail !== "object") {
      return;
    }
    try {
      browser.runtime.sendMessage({
        type: "sessionRowContextMenu",
        id: typeof detail.id === "string" ? detail.id : "",
        path: typeof detail.path === "string" ? detail.path : "",
        cwd: typeof detail.cwd === "string" ? detail.cwd : "",
        name: typeof detail.name === "string" ? detail.name : ""
      });
    } catch (_) {
      // Ignore if background script is restarting
    }
  });
}
