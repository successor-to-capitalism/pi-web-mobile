// ==UserScript==
// @name         Pi-Web Sharp Corners
// @namespace    pi-web-mobile
// @version      1.0.0
// @description  Remove all border-radius across web pages so every box uses crisp right angles.
// @match        *://*/*
// @run-at       document-start
// @grant        GM_addStyle
// ==/UserScript==

(function () {
  "use strict";

  GM_addStyle(`
    *,
    *::before,
    *::after {
      border-radius: 0 !important;
      border-top-left-radius: 0 !important;
      border-top-right-radius: 0 !important;
      border-bottom-right-radius: 0 !important;
      border-bottom-left-radius: 0 !important;
    }
  `);
})();
