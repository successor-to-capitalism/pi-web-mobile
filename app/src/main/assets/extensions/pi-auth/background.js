/**
 * Built-in GeckoView WebExtension background script (`pi-auth@piwebmobile.local`).
 * Connects native messaging port `piAuth`, injects the server-issued session cookie
 * (`pi_web_session` or `pi_web_session_http`) via `browser.cookies.set`, watches 401s
 * on `http://127.0.0.1:30141/*`, and relays context-menu events.
 */
"use strict";

const BASE_URL = "http://127.0.0.1:30141/";
const AUTH_ENDPOINT = "http://127.0.0.1:30141/api/web-auth";
const DEFAULT_COOKIE_NAME = "pi_web_session";
const NATIVE_APP = "piAuth";

let port = null;
let connectAttempt = 0;
let lastAuthNotifyAt = 0;

function nextReconnectDelayMs() {
  connectAttempt += 1;
  if (connectAttempt <= 5) return 200;
  if (connectAttempt <= 10) return 500;
  return 1000;
}

function connectNativePort() {
  try {
    port = browser.runtime.connectNative(NATIVE_APP);
    port.onMessage.addListener(handleNativeMessage);
    port.onDisconnect.addListener(() => {
      port = null;
      setTimeout(connectNativePort, nextReconnectDelayMs());
    });
    port.postMessage({ type: "ready" });
    connectAttempt = 0;
  } catch (err) {
    port = null;
    setTimeout(connectNativePort, nextReconnectDelayMs());
  }
}

async function handleNativeMessage(message) {
  if (!message || typeof message !== "object") {
    return;
  }

  if (message.type === "setCookie" || message.type === "login") {
    const requestId = message.requestId || null;
    try {
      let ok = false;
      let methodError = null;

      if (typeof message.value === "string" && message.value && browser.cookies && browser.cookies.set) {
        try {
          const maxAgeSeconds = Number.isFinite(message.maxAgeSeconds)
            ? message.maxAgeSeconds
            : 60 * 60 * 24 * 30;
          const expirationDate = Math.floor(Date.now() / 1000) + maxAgeSeconds;
          const cookieName = (typeof message.name === "string" && message.name)
            ? message.name
            : DEFAULT_COOKIE_NAME;

          const cookie = await browser.cookies.set({
            url: BASE_URL,
            name: cookieName,
            value: message.value,
            path: "/",
            httpOnly: true,
            secure: false,
            sameSite: "lax",
            expirationDate
          });
          ok = Boolean(cookie);
          if (!ok) {
            methodError = "browser.cookies.set returned null";
          }
        } catch (cookieErr) {
          methodError = String(cookieErr);
        }
      }

      if (!ok && typeof message.password === "string" && message.password) {
        const resp = await fetch(AUTH_ENDPOINT, {
          method: "POST",
          credentials: "include",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ password: message.password })
        });
        ok = resp.ok;
        if (!ok) {
          methodError = "POST /api/web-auth HTTP " + resp.status;
        }
      }

      postSafe({
        type: "setCookieResult",
        requestId,
        ok,
        error: ok ? null : (methodError || "Cookie injection failed")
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

  if (message.type === "setUserScript") {
    const code = typeof message.code === "string" ? message.code : "";
    try {
      if (browser.storage && browser.storage.local) {
        await browser.storage.local.set({ pi_mobile_user_script: code });
      }
    } catch (_) {}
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

// Watch loopback responses for 401 so host can silently refresh cookie & reload.
// Gecko MatchPattern ignores ports in host strings, so filter by host and check exact origin.
if (browser.webRequest && browser.webRequest.onCompleted) {
  browser.webRequest.onCompleted.addListener(
    (details) => {
      if (
        details.statusCode === 401 &&
        typeof details.url === "string" &&
        details.url.startsWith(BASE_URL)
      ) {
        const now = Date.now();
        if (now - lastAuthNotifyAt > 2000) {
          lastAuthNotifyAt = now;
          postSafe({
            type: "authRequired",
            url: details.url,
            status: details.statusCode
          });
        }
      }
    },
    { urls: ["http://127.0.0.1/*"] }
  );
}

// Relay non-destructive pi-web:session-row-contextmenu events from content.js to host
browser.runtime.onMessage.addListener((message) => {
  if (message && message.type === "sessionRowContextMenu") {
    postSafe(message);
  }
});

connectNativePort();
