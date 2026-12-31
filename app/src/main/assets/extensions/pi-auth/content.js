/**
 * Built-in GeckoView WebExtension content script scoped to `http://127.0.0.1:30141`.
 *
 * Responsibilities:
 * 1. Non-destructively forwards `pi-web:session-row-contextmenu` events to the Android host.
 * 2. Watches the active Pi-Web chat transcript and reports the first 10 characters of the
 *    user's latest sentence (strictly user messages, never AI replies) directly to the
 *    owning GeckoSession via `nativeMessagingFromContent` (`piTabBridge`).
 */
"use strict";

// Gecko MatchPattern omits ports (`http://127.0.0.1/*`), so guard exact Pi-Web origin here.
if (window.location.origin === "http://127.0.0.1:30141") {
  const TAB_BRIDGE_APP = "piTabBridge";
  const MAX_LABEL_CHARS = 10;
  const THROTTLE_MS = 280;

  let lastSentKey = null;
  let scheduledTimer = null;
  let lastObservedHref = window.location.href;

  function isInsideExpandableSkillBlock(el) {
    // In Pi-Web's UserMessage, an invoked skill's expanded markdown is rendered inside
    // ExpandableBlock, whose header row holds a toggle button with `aria-expanded`.
    let node = el.parentElement;
    for (let depth = 0; depth < 4 && node; depth += 1) {
      if (node.querySelector && node.querySelector(":scope > div > button[aria-expanded]")) {
        return true;
      }
      node = node.parentElement;
    }
    return false;
  }

  function extractLastSentencePrefix(rawText) {
    if (!rawText || typeof rawText !== "string") return "";
    const lines = rawText
      .replace(/\r\n?/g, "\n")
      .split("\n")
      .map((line) => line.replace(/\s+/g, " ").trim())
      .filter((line) => line.length > 0);

    if (lines.length === 0) return "";
    const lastLine = lines[lines.length - 1];

    // Split into sentences on Chinese/English sentence terminators while keeping readable core text.
    const parts = lastLine
      .split(/(?:[。！？!?；;]+|(?<=\.)\s+)/)
      .map((part) => part.replace(/^[\s"'`“”‘’([{\-•*#>]+/, "").trim())
      .filter((part) => part.length > 0);

    const target = parts.length > 0 ? parts[parts.length - 1] : lastLine;
    // Slice by Unicode code points so CJK characters and emoji are never split mid-surrogate.
    return Array.from(target).slice(0, MAX_LABEL_CHARS).join("").trim();
  }

  function findLatestUserSentence() {
    const root = document.querySelector(".chat-transcript") || document;
    const candidates = root.querySelectorAll(".markdown-user-message");
    if (!candidates || candidates.length === 0) {
      return "";
    }

    for (let i = candidates.length - 1; i >= 0; i -= 1) {
      const el = candidates[i];
      if (!el || isInsideExpandableSkillBlock(el)) continue;
      if (el.closest && el.closest("[data-message-role='assistant'], [data-process-details]")) {
        continue;
      }
      const raw = typeof el.innerText === "string" && el.innerText.trim()
        ? el.innerText
        : (el.textContent || "");
      const snippet = extractLastSentencePrefix(raw);
      if (snippet) {
        return snippet;
      }
    }
    return "";
  }

  function reportUserLastSentence(force) {
    const href = window.location.href;
    const text = findLatestUserSentence();
    const key = href + "\u0000" + text;
    if (!force && key === lastSentKey) {
      return;
    }
    lastSentKey = key;

    try {
      browser.runtime.sendNativeMessage(TAB_BRIDGE_APP, {
        type: "userLastSentence",
        text,
        url: href
      }).catch(() => {
        // Ignore transient disconnect while session delegate attaches
      });
    } catch (_) {
      // Ignore if native messaging bridge is temporarily unavailable
    }
  }

  function scheduleReport() {
    if (scheduledTimer !== null) return;
    scheduledTimer = window.setTimeout(() => {
      scheduledTimer = null;
      reportUserLastSentence(false);
    }, THROTTLE_MS);
  }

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

  // Observe DOM mutations for newly sent user messages or switched sessions.
  const observer = new MutationObserver(() => {
    scheduleReport();
  });

  function startObserver() {
    const target = document.body || document.documentElement;
    if (target) {
      observer.observe(target, {
        childList: true,
        subtree: true,
        characterData: true
      });
    }
    reportUserLastSentence(true);
    // Secondary checks cover async Next.js hydration & session fetch completion.
    window.setTimeout(() => reportUserLastSentence(false), 700);
    window.setTimeout(() => reportUserLastSentence(false), 1800);
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", startObserver, { once: true });
  } else {
    startObserver();
  }

  // Track SPA session navigation (Next.js router.replace("?session=..."))
  window.addEventListener("popstate", () => scheduleReport());
  window.addEventListener("hashchange", () => scheduleReport());
  window.setInterval(() => {
    if (window.location.href !== lastObservedHref) {
      lastObservedHref = window.location.href;
      scheduleReport();
    }
  }, 1000);

  // Persistent native bridge port for real-time host -> content zoom updates
  let bridgePort = null;
  function connectTabBridgePort() {
    try {
      bridgePort = browser.runtime.connectNative(TAB_BRIDGE_APP);
      bridgePort.onMessage.addListener((msg) => {
        if (msg && msg.type === "setWebZoom" && typeof window.__piMobileApplyWebZoom === "function") {
          window.__piMobileApplyWebZoom(msg.zoomPercent);
        }
      });
      bridgePort.onDisconnect.addListener(() => {
        bridgePort = null;
        window.setTimeout(connectTabBridgePort, 1000);
      });
    } catch (_) {
      bridgePort = null;
      window.setTimeout(connectTabBridgePort, 1500);
    }
  }

  connectTabBridgePort();
}
