"use strict";

const BASE_URL = "http://127.0.0.1:30141/";
const COOKIE_NAME = "pi_web_session_http";
const NATIVE_APP = "piAuth";

let port = null;
let lastAuthNotifyAt = 0;

function connectNativePort() {
  try {
    port = browser.runtime.connectNative(NATIVE_APP);
    port.onMessage.addListener(handleNativeMessage);
    port.onDisconnect.addListener(() => {
      port = null;
      setTimeout(connectNativePort, 1000);
    });
    port.postMessage({ type: "ready" });
  } catch (err) {
    port = null;
    setTimeout(connectNativePort, 1500);
  }
}

async function handleNativeMessage(message) {
  if (!message || typeof message !== "object") {
    return;
  }

  if (message.type === "setCookie") {
    const requestId = message.requestId || null;
    try {
      const value = typeof message.value === "string" ? message.value : "";
      if (!value) {
        throw new Error("Missing session cookie value");
      }
      const maxAgeSeconds = Number.isFinite(message.maxAgeSeconds)
        ? message.maxAgeSeconds
        : 60 * 60 * 24 * 30;
      const expirationDate = Math.floor(Date.now() / 1000) + maxAgeSeconds;

      const cookie = await browser.cookies.set({
        url: BASE_URL,
        name: message.name || COOKIE_NAME,
        value,
        path: "/",
        httpOnly: true,
        secure: false,
        sameSite: "lax",
        expirationDate
      });

      postSafe({
        type: "setCookieResult",
        requestId,
        ok: Boolean(cookie),
        error: cookie ? null : "browser.cookies.set returned null"
      });
    } catch (err) {
      postSafe({
        type: "setCookieResult",
        requestId,
        ok: false,
        error: String(err)
      });
    }
    return;
  }

  if (message.type === "ping") {
    postSafe({ type: "pong", requestId: message.requestId || null });
  }
}

function postSafe(payload) {
  if (!port) return;
  try {
    port.postMessage(payload);
  } catch (_) {
    // Port reconnect is handled by onDisconnect
  }
}

// Watch loopback responses for 401 so host can silently refresh cookie & reload
if (browser.webRequest && browser.webRequest.onCompleted) {
  browser.webRequest.onCompleted.addListener(
    (details) => {
      if (details.statusCode === 401) {
        const now = Date.now();
        if (now - lastAuthNotifyAt > 2000) {
          lastAuthNotifyAt = now;
          postSafe({
            type: "authRequired",
            url: details.url || BASE_URL,
            status: details.statusCode
          });
        }
      }
    },
    { urls: ["http://127.0.0.1:30141/*"] }
  );
}

// Relay non-destructive pi-web:session-row-contextmenu events from content.js to host
browser.runtime.onMessage.addListener((message) => {
  if (message && message.type === "sessionRowContextMenu") {
    postSafe(message);
  }
});

connectNativePort();
