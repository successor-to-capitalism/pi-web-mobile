// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Native messaging bridge loaded AFTER official Violentmonkey `background/index.js`.
 *
 * Connects to Android host native app `piViolentmonkey` and keeps Violentmonkey's
 * real database synchronized with the single user script edited in Pi-Web Mobile:
 * - Enforces strictly 1 active script slot in Violentmonkey's database.
 * - Uses Violentmonkey's real `handleCommandMessage({ cmd: "ParseScript" | "MarkRemoved" | "RemoveScripts" | "GetData" })`
 *   so metadata (`@match`, `@grant`, `@run-at`, `@require`, `@resource`, `@inject-into`),
 *   CSP handling, `GM_*` APIs, `unsafeWindow`, and `contentScripts` preinjection behave
 *   100% identically to official Violentmonkey.
 */
"use strict";

(function () {
  const NATIVE_APP = "piViolentmonkey";
  const SINGLE_SCRIPT_URL = "https://piwebmobile.local/user-script.user.js";

  let port = null;
  let reconnectAttempt = 0;
  let syncQueue = Promise.resolve();
  let lastSyncedCode = null;

  function callVm(cmd, data) {
    const handler = globalThis.handleCommandMessage || window.handleCommandMessage;
    if (typeof handler !== "function") {
      return Promise.reject(new Error("Violentmonkey handleCommandMessage unavailable"));
    }
    return Promise.resolve(handler({ cmd, data }));
  }

  function postSafe(payload) {
    if (!port) return;
    try {
      port.postMessage(payload);
    } catch (_) {}
  }

  function ensureValidMetaBlock(rawCode) {
    const trimmed = rawCode.trim();
    if (/\/\/\s*==UserScript==[\s\S]*?\/\/\s*==\/UserScript==/.test(rawCode)) {
      return rawCode;
    }
    return [
      "// ==UserScript==",
      "// @name         Pi-Web User Script",
      "// @namespace    pi-web-mobile",
      "// @version      1.0.0",
      "// @match        *://*/*",
      "// @run-at       document-start",
      "// @grant        GM_addStyle",
      "// @grant        GM_getValue",
      "// @grant        GM_setValue",
      "// @grant        GM_deleteValue",
      "// @grant        GM_listValues",
      "// @grant        GM_xmlhttpRequest",
      "// @grant        unsafeWindow",
      "// ==/UserScript==",
      "",
      trimmed,
      "",
    ].join("\n");
  }

  async function syncSingleScript(rawCode, requestId) {
    const code = typeof rawCode === "string" ? rawCode : "";
    if (lastSyncedCode === code) {
      postSafe({ type: "syncResult", requestId, ok: true, skipped: true });
      return;
    }

    try {
      const data = await callVm("GetData", {});
      const scripts = (data && Array.isArray(data.scripts)) ? data.scripts : [];
      const alive = scripts.filter((s) => s && s.props && s.props.id && !(s.config && s.config.removed));

      if (!code.trim()) {
        if (alive.length > 0) {
          const ids = [];
          for (const s of alive) {
            const id = s.props.id;
            await callVm("MarkRemoved", { id, removed: true });
            ids.push(id);
          }
          await callVm("RemoveScripts", ids);
        }
        lastSyncedCode = code;
        postSafe({ type: "syncResult", requestId, ok: true, count: 0 });
        return;
      }

      const finalCode = ensureValidMetaBlock(code);
      const primaryId = alive.length > 0 ? alive[0].props.id : undefined;

      if (alive.length > 1) {
        const extraIds = [];
        for (let i = 1; i < alive.length; i += 1) {
          const id = alive[i].props.id;
          await callVm("MarkRemoved", { id, removed: true });
          extraIds.push(id);
        }
        await callVm("RemoveScripts", extraIds);
      }

      const parsePayload = {
        code: finalCode,
        url: SINGLE_SCRIPT_URL,
        config: { enabled: 1, removed: 0 },
        custom: {
          origInclude: true,
          origExclude: true,
          origMatch: true,
          origExcludeMatch: true,
          match: ["*://*/*"],
        },
        message: "",
      };
      if (primaryId !== undefined) {
        parsePayload.id = primaryId;
      }

      const result = await callVm("ParseScript", parsePayload);
      lastSyncedCode = code;
      postSafe({
        type: "syncResult",
        requestId,
        ok: true,
        count: 1,
        id: result && result.where ? result.where.id : primaryId,
        errors: result && result.errors ? result.errors : null,
      });
    } catch (err) {
      postSafe({
        type: "syncResult",
        requestId,
        ok: false,
        error: String(err && err.message ? err.message : err),
      });
    }
  }

  function handleMessage(message) {
    if (!message || typeof message !== "object") return;
    if (message.type === "setUserScript") {
      const code = typeof message.code === "string" ? message.code : "";
      const requestId = message.requestId || null;
      syncQueue = syncQueue
        .then(() => syncSingleScript(code, requestId))
        .catch(() => {});
    }
  }

  function nextReconnectDelay() {
    reconnectAttempt += 1;
    if (reconnectAttempt <= 5) return 200;
    if (reconnectAttempt <= 10) return 500;
    return 1000;
  }

  function connectNativePort() {
    try {
      port = browser.runtime.connectNative(NATIVE_APP);
      port.onMessage.addListener(handleMessage);
      port.onDisconnect.addListener(() => {
        port = null;
        setTimeout(connectNativePort, nextReconnectDelay());
      });
      port.postMessage({
        type: "ready",
        hasHandler: typeof (globalThis.handleCommandMessage || window.handleCommandMessage) === "function",
        errors: Array.isArray(globalThis.__piVmErrors) ? globalThis.__piVmErrors.slice() : [],
      });
      reconnectAttempt = 0;
    } catch (_) {
      port = null;
      setTimeout(connectNativePort, nextReconnectDelay());
    }
  }

  connectNativePort();
})();
