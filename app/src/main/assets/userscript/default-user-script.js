// ==UserScript==
// @name         Pi-Web Sharp Corners
// @namespace    pi-web-mobile
// @version      1.0.0
// @description  Remove border-radius across all web pages so every box uses crisp right angles.
// @match        *://*/*
// @run-at       document-start
// @grant        GM_addStyle
// ==/UserScript==

(function () {
  "use strict";

  const SHARP_CSS = `
    *,
    *::before,
    *::after {
      border-radius: 0 !important;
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

  function applySharpCorners() {
    if (typeof GM_addStyle === "function") {
      GM_addStyle(SHARP_CSS);
      return;
    }
    const style = document.createElement("style");
    style.textContent = SHARP_CSS;
    (document.head || document.documentElement).appendChild(style);
  }

  applySharpCorners();
})();
