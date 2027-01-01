// ==UserScript==
// @name         Pi-Web Sharp Corners
// @namespace    pi-web-mobile
// @version      1.1.0
// @description  Remove all border-radius across web pages so every box uses crisp right angles.
// @match        *://*/*
// @run-at       document-start
// @grant        GM_addStyle
// ==/UserScript==

(function () {
  "use strict";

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
  if (typeof Element !== "undefined" && Element.prototype && Element.prototype.attachShadow) {
    const origAttachShadow = Element.prototype.attachShadow;
    Element.prototype.attachShadow = function (init) {
      const shadow = origAttachShadow.call(this, init);
      try {
        ensureStyleIn(shadow);
      } catch (_) {}
      return shadow;
    };
  }
})();
