/**
 * Built-in GeckoView WebExtension content script scoped to `http://127.0.0.1:30141`.
 *
 * Responsibilities:
 * 1. Non-destructively forwards `pi-web:session-row-contextmenu` events to the Android host.
 * 2. Watches the active Pi-Web chat transcript and reports the first 10 characters of the
 *    user's latest sentence (strictly user messages, never AI replies) directly to the
 *    owning GeckoSession via `nativeMessagingFromContent` (`piTabBridge`).
 * 3. Receives real-time CSS web zoom updates over the persistent `piTabBridge` port.
 * 4. Captures per-tab semantic scroll anchor + expandable disclosure states in real time
 *    and performs one-shot restoration after restart/crash/eviction (briefly ignoring touch
 *    input during the active restoration window, then releasing control completely).
 */
"use strict";

// Gecko MatchPattern omits ports (`http://127.0.0.1/*`), so guard exact Pi-Web origin here.
if (window.location.origin === "http://127.0.0.1:30141") {
  const TAB_BRIDGE_APP = "piTabBridge";
  const MAX_LABEL_CHARS = 10;
  const THROTTLE_MS = 280;
  const VIEW_STATE_THROTTLE_MS = 450;
  const MAX_EXPANDED_KEYS = 60;
  const RESTORE_HARD_DEADLINE_MS = 4500;
  const THEME_STORAGE_KEY = "pi-theme";
  const VALID_THEME_IDS = new Set([
    "auto",
    "light",
    "mist",
    "lilac",
    "sand",
    "rose",
    "dark",
    "pine",
    "dusk",
    "ember",
    "slate",
    "contrast-light",
    "contrast-dark",
    "zenburn"
  ]);
  const DARK_THEME_IDS = new Set([
    "dark",
    "pine",
    "dusk",
    "ember",
    "slate",
    "contrast-dark",
    "zenburn"
  ]);

  let lastSentKey = null;
  let scheduledTimer = null;
  let lastObservedHref = window.location.href;
  let lastObservedThemePref = null;
  let themeReloadTimer = null;

  let lastViewStateDigest = null;
  let viewStateTimer = null;
  let observedScrollContainer = null;
  let isRestoring = false;

  function isInsideExpandableSkillBlock(el) {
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

    const parts = lastLine
      .split(/(?:[。！？!?；;]+|(?<=\.)\s+)/)
      .map((part) => part.replace(/^[\s"'`“”‘’([{\-•*#>]+/, "").trim())
      .filter((part) => part.length > 0);

    const target = parts.length > 0 ? parts[parts.length - 1] : lastLine;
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
      }).catch(() => {});
    } catch (_) {}
  }

  function scheduleReport() {
    if (scheduledTimer !== null) return;
    scheduledTimer = window.setTimeout(() => {
      scheduledTimer = null;
      reportUserLastSentence(false);
    }, THROTTLE_MS);
  }

  // ---------------------------------------------------------------------------
  // Route B: Semantic Anchor Scroll Restoration & Disclosure State Persistence
  // ---------------------------------------------------------------------------

  function shortHash(str) {
    let h = 2166136261;
    for (let i = 0; i < str.length; i += 1) {
      h ^= str.charCodeAt(i);
      h = Math.imul(h, 16777619);
    }
    return (h >>> 0).toString(36);
  }

  function normalizeSessionKey(urlStr) {
    try {
      const u = new URL(urlStr, window.location.origin);
      return u.pathname + "?" + (u.searchParams.get("session") || "");
    } catch (_) {
      return urlStr || "";
    }
  }

  function isScrollableElement(el) {
    if (!el || el === document.body || el === document.documentElement) return false;
    const style = window.getComputedStyle(el);
    const oy = style ? style.overflowY : "";
    return (oy === "auto" || oy === "scroll" || oy === "overlay") &&
      el.scrollHeight > el.clientHeight + 8;
  }

  function findScrollContainer() {
    const transcript = document.querySelector(".chat-transcript");
    if (transcript) {
      let cur = transcript;
      while (cur && cur !== document.body && cur !== document.documentElement) {
        if (isScrollableElement(cur)) return cur;
        cur = cur.parentElement;
      }
      // Even before overflow happens, pick the nearest ancestor with overflow-y auto/scroll
      cur = transcript;
      while (cur && cur !== document.body && cur !== document.documentElement) {
        const oy = window.getComputedStyle(cur).overflowY;
        if (oy === "auto" || oy === "scroll" || oy === "overlay") return cur;
        cur = cur.parentElement;
      }
    }
    return document.scrollingElement || document.documentElement;
  }

  function getMessageBlocks() {
    const transcript = document.querySelector(".chat-transcript");
    if (!transcript) return [];
    const roleNodes = transcript.querySelectorAll("[data-message-role], [data-entry-id], [data-message-id]");
    if (roleNodes && roleNodes.length > 0) {
      const list = [];
      for (let i = 0; i < roleNodes.length; i += 1) {
        const el = roleNodes[i];
        // Keep top-level message nodes inside transcript
        if (!el.parentElement || !el.parentElement.closest("[data-message-role], [data-entry-id], [data-message-id]")) {
          list.push(el);
        }
      }
      if (list.length > 0) return list;
    }
    return Array.from(transcript.children || []);
  }

  function computeMessageKey(el, idx) {
    if (!el) return "";
    const explicitId =
      el.getAttribute("data-entry-id") ||
      el.getAttribute("data-message-id") ||
      el.id;
    if (explicitId) return "id:" + explicitId;
    const role = el.getAttribute("data-message-role") || "msg";
    const text = (el.textContent || "").replace(/\s+/g, " ").trim().slice(0, 48);
    return `m:${idx}:${role}:${shortHash(text)}`;
  }

  function computeDisclosureKey(ctrl, msgKey, localIdx) {
    const tag = ctrl.tagName ? ctrl.tagName.toLowerCase() : "el";
    let label = "";
    if (tag === "details") {
      const summary = ctrl.querySelector(":scope > summary");
      label = summary ? (summary.textContent || "") : "";
    } else {
      label = ctrl.textContent || ctrl.getAttribute("aria-label") || "";
    }
    const norm = label.replace(/\s+/g, " ").trim().slice(0, 32);
    return `${msgKey}|${tag}:${localIdx}:${shortHash(norm)}`;
  }

  function collectDisclosureControls() {
    const root = document.querySelector(".chat-transcript") || document.body;
    if (!root) return [];
    const blocks = getMessageBlocks();
    const blockKeyMap = new Map();
    blocks.forEach((b, idx) => blockKeyMap.set(b, computeMessageKey(b, idx)));

    const controls = root.querySelectorAll("button[aria-expanded], details");
    const perScopeCount = new Map();
    const items = [];
    for (let i = 0; i < controls.length; i += 1) {
      const ctrl = controls[i];
      let scopeKey = "root";
      for (const [b, k] of blockKeyMap.entries()) {
        if (b.contains(ctrl)) {
          scopeKey = k;
          break;
        }
      }
      const localIdx = perScopeCount.get(scopeKey) || 0;
      perScopeCount.set(scopeKey, localIdx + 1);
      const key = computeDisclosureKey(ctrl, scopeKey, localIdx);
      const isExpanded = ctrl.tagName.toLowerCase() === "details"
        ? Boolean(ctrl.open)
        : ctrl.getAttribute("aria-expanded") === "true";
      items.push({ el: ctrl, key, isExpanded });
    }
    return items;
  }

  function captureViewState() {
    const container = findScrollContainer();
    if (!container) return null;
    const isDoc = container === document.documentElement || container === document.body;
    const scrollTop = Math.max(0, Math.round(isDoc ? window.scrollY : container.scrollTop));
    const maxScroll = Math.max(0, (isDoc ? document.documentElement.scrollHeight - window.innerHeight : container.scrollHeight - container.clientHeight));
    const scrollRatio = maxScroll > 0 ? Math.min(1, Math.max(0, scrollTop / maxScroll)) : 0;

    const containerRect = isDoc ? { top: 0, height: window.innerHeight } : container.getBoundingClientRect();
    const blocks = getMessageBlocks();
    let anchorKey = "";
    let anchorOffsetRatio = 0;
    for (let i = 0; i < blocks.length; i += 1) {
      const b = blocks[i];
      const rect = b.getBoundingClientRect();
      if (rect.height <= 0) continue;
      if (rect.bottom > containerRect.top + 2) {
        anchorKey = computeMessageKey(b, i);
        anchorOffsetRatio = Math.min(1, Math.max(0, (containerRect.top - rect.top) / rect.height));
        break;
      }
    }

    const viewportCenterY = containerRect.top + containerRect.height * 0.5;
    const expanded = collectDisclosureControls()
      .filter((item) => item.isExpanded)
      .map((item) => {
        const rect = item.el.getBoundingClientRect();
        const dist = Math.abs((rect.top + rect.bottom) * 0.5 - viewportCenterY);
        return { key: item.key, dist };
      });
    if (expanded.length > MAX_EXPANDED_KEYS) {
      expanded.sort((a, b) => a.dist - b.dist);
    }
    const expandedKeys = expanded.slice(0, MAX_EXPANDED_KEYS).map((x) => x.key);

    return {
      url: window.location.href,
      scrollTop,
      scrollRatio: Number(scrollRatio.toFixed(5)),
      anchorKey,
      anchorOffsetRatio: Number(anchorOffsetRatio.toFixed(5)),
      expandedKeys,
      updatedAtMs: Date.now()
    };
  }

  function sendViewStateNow(force) {
    if (isRestoring) return;
    const state = captureViewState();
    if (!state) return;
    const digest = JSON.stringify([
      state.url,
      state.scrollTop,
      state.anchorKey,
      state.expandedKeys
    ]);
    if (!force && digest === lastViewStateDigest) return;
    lastViewStateDigest = digest;

    try {
      browser.runtime.sendNativeMessage(TAB_BRIDGE_APP, {
        type: "tabViewState",
        state
      }).catch(() => {});
    } catch (_) {}
  }

  function scheduleViewStateCapture() {
    if (isRestoring) return;
    if (viewStateTimer !== null) return;
    viewStateTimer = window.setTimeout(() => {
      viewStateTimer = null;
      sendViewStateNow(false);
    }, VIEW_STATE_THROTTLE_MS);
  }

  function bindScrollListener() {
    const container = findScrollContainer();
    if (!container || container === observedScrollContainer) return;
    if (observedScrollContainer) {
      observedScrollContainer.removeEventListener("scroll", scheduleViewStateCapture);
    }
    observedScrollContainer = container;
    const target = (container === document.documentElement || container === document.body) ? window : container;
    target.addEventListener("scroll", scheduleViewStateCapture, { passive: true });
  }

  // Touch-blocking shield active ONLY during the brief restoration window
  function blockTouchEvent(e) {
    e.preventDefault();
    e.stopImmediatePropagation();
  }

  function setRestorationTouchShield(active) {
    const events = ["touchstart", "touchmove", "touchend", "pointerdown", "pointermove", "wheel"];
    events.forEach((evt) => {
      if (active) {
        window.addEventListener(evt, blockTouchEvent, { capture: true, passive: false });
      } else {
        window.removeEventListener(evt, blockTouchEvent, { capture: true });
      }
    });
  }

  function startOneShotRestoration(savedState) {
    if (!savedState || typeof savedState !== "object") return;
    if (savedState.url && normalizeSessionKey(savedState.url) !== normalizeSessionKey(window.location.href)) {
      return;
    }

    isRestoring = true;
    setRestorationTouchShield(true);

    const targetExpanded = new Set(Array.isArray(savedState.expandedKeys) ? savedState.expandedKeys : []);
    const clickedKeys = new Set();
    const deadlineAt = Date.now() + RESTORE_HARD_DEADLINE_MS;
    let pollTimer = null;
    let stableFrames = 0;

    function finishRestoration() {
      if (!isRestoring) return;
      if (pollTimer !== null) {
        window.clearTimeout(pollTimer);
        pollTimer = null;
      }
      setRestorationTouchShield(false);
      isRestoring = false;
      bindScrollListener();
      // Sync digest to current restored state without immediately clobbering
      lastViewStateDigest = null;
    }

    function applyScrollOnce() {
      const container = findScrollContainer();
      if (!container) return false;
      const isDoc = container === document.documentElement || container === document.body;
      const blocks = getMessageBlocks();

      let applied = false;
      if (savedState.anchorKey && blocks.length > 0) {
        for (let i = 0; i < blocks.length; i += 1) {
          const b = blocks[i];
          if (computeMessageKey(b, i) === savedState.anchorKey) {
            const containerRect = isDoc ? { top: 0 } : container.getBoundingClientRect();
            const currentScroll = isDoc ? window.scrollY : container.scrollTop;
            const rect = b.getBoundingClientRect();
            const targetTop = Math.max(
              0,
              Math.round(currentScroll + (rect.top - containerRect.top) + rect.height * (savedState.anchorOffsetRatio || 0))
            );
            if (isDoc) {
              window.scrollTo(0, targetTop);
            } else {
              container.scrollTop = targetTop;
            }
            applied = true;
            break;
          }
        }
      }

      if (!applied) {
        const maxScroll = Math.max(0, (isDoc ? document.documentElement.scrollHeight - window.innerHeight : container.scrollHeight - container.clientHeight));
        if (maxScroll <= 0 && (savedState.scrollTop > 0 || savedState.scrollRatio > 0)) {
          return false;
        }
        const fallbackTop = savedState.scrollTop > 0 && savedState.scrollTop <= maxScroll
          ? savedState.scrollTop
          : Math.round(maxScroll * (savedState.scrollRatio || 0));
        if (isDoc) {
          window.scrollTo(0, fallbackTop);
        } else {
          container.scrollTop = fallbackTop;
        }
        applied = true;
      }
      return applied;
    }

    function step() {
      if (!isRestoring) return;
      if (Date.now() >= deadlineAt) {
        applyScrollOnce();
        finishRestoration();
        return;
      }

      // Phase 1: Wait until transcript content is hydrated
      const blocks = getMessageBlocks();
      const hasContent = blocks.length > 0 || (document.scrollingElement && document.scrollingElement.scrollHeight > window.innerHeight);
      if (!hasContent && (savedState.scrollTop > 0 || savedState.scrollRatio > 0 || targetExpanded.size > 0)) {
        pollTimer = window.setTimeout(step, 120);
        return;
      }

      // Phase 2: Restore expandable disclosures (each key triggered at most once)
      let expandedAnyThisPass = false;
      if (targetExpanded.size > 0) {
        const controls = collectDisclosureControls();
        for (let i = 0; i < controls.length; i += 1) {
          const item = controls[i];
          if (targetExpanded.has(item.key) && !item.isExpanded && !clickedKeys.has(item.key)) {
            clickedKeys.add(item.key);
            try {
              if (item.el.tagName.toLowerCase() === "details") {
                item.el.open = true;
              } else {
                item.el.click();
              }
              expandedAnyThisPass = true;
            } catch (_) {}
          }
        }
      }

      if (expandedAnyThisPass) {
        stableFrames = 0;
        pollTimer = window.setTimeout(step, 120);
        return;
      }

      // Phase 3: Apply semantic anchor scroll and confirm across 2 animation frames
      const ok = applyScrollOnce();
      if (ok) {
        stableFrames += 1;
        if (stableFrames >= 2) {
          finishRestoration();
          return;
        }
      }
      window.requestAnimationFrame(() => {
        if (isRestoring) {
          pollTimer = window.setTimeout(step, 80);
        }
      });
    }

    pollTimer = window.setTimeout(step, 80);
  }

  // ---------------------------------------------------------------------------
  // Bidirectional Theme Sync (`pi-theme` <-> Android Host)
  // ---------------------------------------------------------------------------

  function readStoredWebTheme() {
    try {
      const raw = window.localStorage.getItem(THEME_STORAGE_KEY);
      if (raw && VALID_THEME_IDS.has(raw)) {
        return raw;
      }
    } catch (_) {}
    return null;
  }

  function resolveEffectiveTheme(pref) {
    if (pref && pref !== "auto" && VALID_THEME_IDS.has(pref)) {
      return pref;
    }
    try {
      return window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches
        ? "dark"
        : "light";
    } catch (_) {
      return "light";
    }
  }

  function applyDomThemeImmediately(pref) {
    const resolved = resolveEffectiveTheme(pref);
    const root = document.documentElement;
    if (!root) return;
    if (root.dataset.theme !== resolved) {
      root.classList.add("theme-switching");
      root.dataset.theme = resolved;
      root.classList.toggle("dark", DARK_THEME_IDS.has(resolved));
      window.requestAnimationFrame(() => {
        window.requestAnimationFrame(() => root.classList.remove("theme-switching"));
      });
    } else {
      root.classList.toggle("dark", DARK_THEME_IDS.has(resolved));
    }
    try {
      const panelColor = window.getComputedStyle(root).getPropertyValue("--bg-panel").trim();
      if (panelColor) {
        document.querySelectorAll('meta[name="theme-color"]').forEach((meta) => {
          meta.content = panelColor;
        });
      }
    } catch (_) {}
  }

  function reportWebThemeToHost(pref) {
    if (!pref || !VALID_THEME_IDS.has(pref)) return;
    try {
      browser.runtime.sendNativeMessage(TAB_BRIDGE_APP, {
        type: "webThemeChanged",
        theme: pref
      }).catch(() => {});
    } catch (_) {}
  }

  function checkWebThemeChange() {
    const stored = readStoredWebTheme();
    if (!stored) return;
    if (lastObservedThemePref === null) {
      lastObservedThemePref = stored;
      return;
    }
    if (stored !== lastObservedThemePref) {
      lastObservedThemePref = stored;
      reportWebThemeToHost(stored);
    }
  }

  function applyHostTheme(themeId, shouldReload, preferWebIfUnset) {
    const normalized = VALID_THEME_IDS.has(themeId) ? themeId : "auto";
    const existingStored = readStoredWebTheme();

    // First-time upgrade path: if host has never explicitly chosen a theme yet,
    // adopt the user's existing Pi-Web localStorage theme instead of overwriting it.
    if (preferWebIfUnset && existingStored) {
      lastObservedThemePref = existingStored;
      if (existingStored !== normalized) {
        reportWebThemeToHost(existingStored);
      }
      return;
    }

    const prevEffective = existingStored || "auto";
    lastObservedThemePref = normalized;

    if (prevEffective === normalized) {
      applyDomThemeImmediately(normalized);
      return;
    }

    // If Pi-Web's own Settings > Appearance radio group is currently mounted,
    // clicking the radio updates React's useTheme() store natively without a reload.
    const radio = document.querySelector(
      `input[type="radio"][name="theme"][value="${normalized}"]`
    );
    if (radio && !radio.checked) {
      try {
        radio.click();
        return;
      } catch (_) {}
    }

    try {
      window.localStorage.setItem(THEME_STORAGE_KEY, normalized);
    } catch (_) {}
    applyDomThemeImmediately(normalized);

    // Debounced reload keeps React's module-level useTheme() & useTerminalTheme()
    // 100% in sync if the user taps multiple swatches rapidly in Android Settings.
    if (shouldReload) {
      if (themeReloadTimer !== null) {
        window.clearTimeout(themeReloadTimer);
      }
      themeReloadTimer = window.setTimeout(() => {
        themeReloadTimer = null;
        window.location.reload();
      }, 450);
    }
  }

  const themeAttrObserver = new MutationObserver(() => {
    // useTheme.ts calls applyDomTheme() one line before localStorage.setItem(),
    // so read on the next macrotask after localStorage has been committed.
    window.setTimeout(checkWebThemeChange, 0);
  });

  if (document.documentElement) {
    themeAttrObserver.observe(document.documentElement, {
      attributes: true,
      attributeFilter: ["data-theme", "class"]
    });
  }

  document.addEventListener("change", (event) => {
    const target = event && event.target;
    if (target && target.name === "theme") {
      window.setTimeout(checkWebThemeChange, 0);
    }
  }, true);

  window.addEventListener("storage", (event) => {
    if (!event || event.key === THEME_STORAGE_KEY) {
      checkWebThemeChange();
    }
  });

  // Listen for Pi-Web's official session-row context menu event without canceling it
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
    } catch (_) {}
  });

  // Observe DOM mutations for newly sent user messages, switched sessions, or disclosure toggles
  const observer = new MutationObserver(() => {
    scheduleReport();
    bindScrollListener();
    scheduleViewStateCapture();
  });

  function startObserver() {
    const target = document.body || document.documentElement;
    if (target) {
      observer.observe(target, {
        childList: true,
        subtree: true,
        characterData: true,
        attributes: true,
        attributeFilter: ["aria-expanded", "open"]
      });
    }
    bindScrollListener();
    reportUserLastSentence(true);
    window.setTimeout(() => reportUserLastSentence(false), 700);
    window.setTimeout(() => reportUserLastSentence(false), 1800);
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", startObserver, { once: true });
  } else {
    startObserver();
  }

  document.addEventListener("click", () => {
    scheduleViewStateCapture();
  }, { passive: true, capture: true });

  document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "hidden") {
      sendViewStateNow(true);
    }
  });
  window.addEventListener("pagehide", () => sendViewStateNow(true));

  // Track SPA session navigation (Next.js router.replace("?session=..."))
  window.addEventListener("popstate", () => {
    scheduleReport();
    scheduleViewStateCapture();
  });
  window.addEventListener("hashchange", () => {
    scheduleReport();
    scheduleViewStateCapture();
  });
  window.setInterval(() => {
    if (window.location.href !== lastObservedHref) {
      lastObservedHref = window.location.href;
      scheduleReport();
      scheduleViewStateCapture();
    }
    checkWebThemeChange();
  }, 1000);

  // Persistent native bridge port for real-time host -> content zoom, locale, theme & restoration commands
  let bridgePort = null;
  function connectTabBridgePort() {
    try {
      bridgePort = browser.runtime.connectNative(TAB_BRIDGE_APP);
      bridgePort.onMessage.addListener((msg) => {
        if (!msg || typeof msg !== "object") return;
        if (msg.type === "setWebZoom" && typeof window.__piMobileApplyWebZoom === "function") {
          window.__piMobileApplyWebZoom(msg.zoomPercent);
        } else if (msg.type === "setWebLocale" && typeof msg.locale === "string" && msg.locale) {
          try {
            const prev = window.localStorage.getItem("pi-locale");
            if (prev !== msg.locale) {
              window.localStorage.setItem("pi-locale", msg.locale);
              if (msg.reload) {
                window.location.reload();
              }
            }
          } catch (_) {}
        } else if (msg.type === "setWebTheme" && typeof msg.theme === "string" && msg.theme) {
          applyHostTheme(msg.theme, Boolean(msg.reload), Boolean(msg.preferWebIfUnset));
        } else if (msg.type === "setUserScript" && typeof msg.code === "string") {
          try {
            if (typeof window.__piMobileSyncUserScriptCache === "function") {
              window.__piMobileSyncUserScriptCache(msg.code);
            } else {
              window.localStorage.setItem("__pi_mobile_userscript_cache", msg.code);
            }
          } catch (_) {}
        } else if (msg.type === "restoreTabViewState" && msg.state) {
          startOneShotRestoration(msg.state);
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
