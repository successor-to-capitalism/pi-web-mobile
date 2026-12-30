"use strict";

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
