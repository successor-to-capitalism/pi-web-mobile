// ==UserScript==
// @name         Pi-Web Sharp Corners & Keep Keyboard on Model Switch
// @namespace    pi-web-mobile
// @version      1.2.1
// @description  Remove all border-radius across web pages and keep the soft keyboard open while opening the model selector and picking a model.
// @match        *://*/*
// @run-at       document-start
// @grant        GM_addStyle
// @grant        unsafeWindow
// ==/UserScript==

// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.

(function () {
  "use strict";

  const pageWin = typeof unsafeWindow !== "undefined" ? unsafeWindow : window;

  // ---------------------------------------------------------------------------
  // 1. Sharp Corners: remove border-radius across all elements & Shadow DOM
  // ---------------------------------------------------------------------------
  const STYLE_ATTR = "data-pi-web-sharp-corners";
  const SHARP_CSS = `
    *,
    *::before,
    *::after {
      border-radius: 0 !important;
      -webkit-border-radius: 0 !important;
      border-top-left-radius: 0 !important;
      border-top-right-radius: 0 !important;
      border-bottom-right-radius: 0 !important;
      border-bottom-left-radius: 0 !important;
      border-start-start-radius: 0 !important;
      border-start-end-radius: 0 !important;
      border-end-start-radius: 0 !important;
      border-end-end-radius: 0 !important;
    }
  `;

  function ensureStyleIn(root) {
    if (!root) return;
    let style = root.querySelector ? root.querySelector(`style[${STYLE_ATTR}]`) : null;
    if (!style) {
      style = document.createElement("style");
      style.setAttribute(STYLE_ATTR, "1");
      style.textContent = SHARP_CSS;
      root.appendChild(style);
    } else if (root.lastElementChild !== style) {
      root.appendChild(style);
    }
  }

  function applyDocumentStyle() {
    const target = document.head || document.documentElement;
    if (target) {
      ensureStyleIn(target);
    }
  }

  if (typeof GM_addStyle === "function") {
    try {
      GM_addStyle(SHARP_CSS);
    } catch (_) {}
  }

  applyDocumentStyle();

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", applyDocumentStyle, { once: true });
  }
  window.addEventListener("load", applyDocumentStyle, { once: true });

  // Also inject into any Shadow DOM roots created by web components
  function patchAttachShadow(win) {
    try {
      if (!win || !win.Element || !win.Element.prototype || !win.Element.prototype.attachShadow) {
        return;
      }
      const proto = win.Element.prototype;
      if (proto.attachShadow.__piSharpPatched) return;
      const origAttachShadow = proto.attachShadow;
      const wrapped = function (init) {
        const shadow = origAttachShadow.call(this, init);
        try {
          ensureStyleIn(shadow);
        } catch (_) {}
        return shadow;
      };
      wrapped.__piSharpPatched = true;
      proto.attachShadow = wrapped;
    } catch (_) {}
  }

  patchAttachShadow(pageWin);
  if (pageWin !== window) {
    patchAttachShadow(window);
  }

  // ---------------------------------------------------------------------------
  // 2. Keep Keyboard Open While Switching Models
  //    - Prevents the model trigger & option rows from stealing focus from an
  //      already-focused editor (e.g. .chat-input-textarea).
  //    - Blocks model filter <input autoFocus> from stealing focus when the
  //      editor already owns the keyboard (otherwise unmounting the panel on
  //      model pick immediately blurs IME and closes the keyboard).
  //    - Still allows explicitly tapping the filter <input> to search, and
  //      transfers focus right back to the saved editor when a model is picked.
  // ---------------------------------------------------------------------------
  const MODEL_SCOPE_SELECTOR = ".model-selector, .model-selector-panel";
  const KEEP_WINDOW_MS = 800;
  const FILTER_TAP_WINDOW_MS = 600;

  let savedEditor = null;
  let keepUntilMs = 0;
  let explicitFilterTapEl = null;
  let explicitFilterTapUntilMs = 0;

  function toElement(target) {
    if (!target) return null;
    return target.nodeType === 1 ? target : target.parentElement || null;
  }

  function isEditable(el) {
    if (!el || el.nodeType !== 1) return false;
    if (el.isContentEditable) return true;
    const tag = el.tagName;
    return tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT";
  }

  function isInsideModelSelector(el) {
    return Boolean(el && el.closest && el.closest(MODEL_SCOPE_SELECTOR));
  }

  function isModelFilterInput(el) {
    return isEditable(el) && isInsideModelSelector(el);
  }

  function isExternalEditor(el) {
    return isEditable(el) && !isInsideModelSelector(el);
  }

  function isExplicitFilterTap(el) {
    return Boolean(el && el === explicitFilterTapEl && Date.now() <= explicitFilterTapUntilMs);
  }

  function clearSavedEditor() {
    savedEditor = null;
    keepUntilMs = 0;
    explicitFilterTapEl = null;
    explicitFilterTapUntilMs = 0;
  }

  function hasLiveSavedEditor() {
    if (!savedEditor || !savedEditor.isConnected) {
      return false;
    }
    if (savedEditor.disabled) {
      return false;
    }
    return true;
  }

  function focusEditorNow(el) {
    if (!el || !el.isConnected || el.disabled) return;
    if (document.activeElement === el) return;
    try {
      el.focus({ preventScroll: true });
    } catch (_) {
      try {
        el.focus();
      } catch (_) {}
    }
  }

  function scheduleEditorRestore(el) {
    if (!el || !el.isConnected || el.disabled) return;
    const restore = () => {
      if (savedEditor !== el || Date.now() > keepUntilMs) return;
      if (isExplicitFilterTap(document.activeElement)) return;
      focusEditorNow(el);
    };
    restore();
    if (typeof queueMicrotask === "function") {
      queueMicrotask(restore);
    }
    window.requestAnimationFrame(restore);
    window.setTimeout(restore, 30);
  }

  function armOnModelPointer(event) {
    const target = toElement(event && event.target);
    if (!target) return;

    if (!isInsideModelSelector(target)) {
      clearSavedEditor();
      return;
    }

    const active = document.activeElement;
    if (isExternalEditor(active)) {
      savedEditor = active;
    }

    if (isModelFilterInput(target)) {
      // User explicitly tapped the filter box: let it take focus while
      // remembering `savedEditor` so picking a model returns focus smoothly.
      explicitFilterTapEl = target;
      explicitFilterTapUntilMs = Date.now() + FILTER_TAP_WINDOW_MS;
      keepUntilMs = 0;
      return;
    }

    // User tapped the trigger button, a provider header, or a model option row.
    explicitFilterTapEl = null;
    explicitFilterTapUntilMs = 0;
    if (hasLiveSavedEditor()) {
      keepUntilMs = Date.now() + KEEP_WINDOW_MS;
    }
  }

  // Track intent on touchstart/pointerdown WITHOUT preventDefault(), so touch
  // scrolling inside the model dropdown continues to work smoothly.
  document.addEventListener("touchstart", armOnModelPointer, true);
  document.addEventListener("pointerdown", armOnModelPointer, true);

  // Prevent focus theft on mousedown; native click still fires once normally.
  document.addEventListener(
    "mousedown",
    (event) => {
      const target = toElement(event && event.target);
      if (!target) return;

      if (!isInsideModelSelector(target)) {
        clearSavedEditor();
        return;
      }

      const active = document.activeElement;
      if (isExternalEditor(active)) {
        savedEditor = active;
      }

      if (isModelFilterInput(target)) {
        explicitFilterTapEl = target;
        explicitFilterTapUntilMs = Date.now() + FILTER_TAP_WINDOW_MS;
        keepUntilMs = 0;
        return;
      }

      if (hasLiveSavedEditor()) {
        keepUntilMs = Date.now() + KEEP_WINDOW_MS;
        event.preventDefault();
      }
    },
    true,
  );

  // After clicking a model option (which unmounts the panel & any focused
  // filter input), immediately restore focus to `savedEditor` well within
  // GeckoView's 100ms DISMISS_VKB_DELAY_MS so the soft keyboard never hides.
  document.addEventListener(
    "click",
    (event) => {
      const target = toElement(event && event.target);
      if (!target || !isInsideModelSelector(target) || isModelFilterInput(target)) {
        return;
      }
      if (!hasLiveSavedEditor()) return;
      keepUntilMs = Date.now() + KEEP_WINDOW_MS;
      scheduleEditorRestore(savedEditor);
    },
    false,
  );

  // Block programmatic autoFocus on the model filter input when an external
  // editor is already open (and user did not explicitly tap the filter input).
  function patchElementFocus(win) {
    try {
      if (!win || !win.HTMLElement || !win.HTMLElement.prototype || !win.HTMLElement.prototype.focus) {
        return;
      }
      const proto = win.HTMLElement.prototype;
      if (proto.focus.__piKeepKeyboardPatched) return;
      const origFocus = proto.focus;
      const wrappedFocus = function (...args) {
        if (
          isModelFilterInput(this) &&
          hasLiveSavedEditor() &&
          Date.now() <= keepUntilMs &&
          !isExplicitFilterTap(this)
        ) {
          return;
        }
        return origFocus.apply(this, args);
      };
      wrappedFocus.__piKeepKeyboardPatched = true;
      proto.focus = wrappedFocus;
    } catch (_) {}
  }

  patchElementFocus(pageWin);
  if (pageWin !== window) {
    patchElementFocus(window);
  }

  // Fallback guard if any element inside the model selector steals focus while
  // we are keeping `savedEditor` active.
  document.addEventListener(
    "focus",
    (event) => {
      const target = toElement(event && event.target);
      if (!target) return;
      if (isExternalEditor(target)) {
        savedEditor = target;
        return;
      }
      if (!hasLiveSavedEditor() || Date.now() > keepUntilMs) return;
      if (isInsideModelSelector(target) && !isExplicitFilterTap(target)) {
        focusEditorNow(savedEditor);
      }
    },
    true,
  );

  // If `savedEditor` (or the filter input being unmounted on model pick) blurs
  // during the active keep window, immediately re-focus `savedEditor`.
  document.addEventListener(
    "blur",
    (event) => {
      const target = toElement(event && event.target);
      if (!target || !hasLiveSavedEditor() || Date.now() > keepUntilMs) return;
      if (target === savedEditor || isModelFilterInput(target)) {
        scheduleEditorRestore(savedEditor);
      }
    },
    true,
  );
})();
