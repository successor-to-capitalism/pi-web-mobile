/**
 * Violentmonkey-compatible single-userscript runner for Pi-Web Mobile.
 *
 * Runs at `document_start` on every `http://*/*` and `https://*/*` page:
 * - Parses standard `// ==UserScript==` metadata (`@name`, `@version`, `@run-at`, etc.).
 * - Provides Violentmonkey-compatible `GM_addStyle`, `GM_getValue`, `GM_setValue`,
 *   `GM_deleteValue`, `GM_listValues`, `GM_info`, and `unsafeWindow`.
 * - Executes synchronously from `localStorage` cache on `document_start` for zero-FOUC
 *   styling, then reconciles asynchronously with `browser.storage.local` so cross-origin
 *   and newly visited pages always stay in sync with the Android host editor.
 */
"use strict";

(function () {
  const STORAGE_KEY = "pi_mobile_user_script";
  const CACHE_KEY = "__pi_mobile_userscript_cache";
  const GM_VALUE_PREFIX = "__pi_mobile_gm_val__:";

  let executedCode = null;

  function parseMetadata(code) {
    const meta = {
      name: "Pi-Web User Script",
      namespace: "pi-web-mobile",
      version: "1.0.0",
      description: "",
      runAt: "document-start",
    };
    if (typeof code !== "string") return meta;
    const blockMatch = code.match(/\/\/\s*==UserScript==([\s\S]*?)\/\/\s*==\/UserScript==/);
    if (!blockMatch) return meta;
    const lines = blockMatch[1].split(/\r?\n/);
    for (let i = 0; i < lines.length; i += 1) {
      const m = lines[i].match(/^\s*\/\/\s*@([\w-]+)\s+(.*?)\s*$/);
      if (!m) continue;
      const key = m[1].toLowerCase();
      const val = m[2];
      if (key === "name") meta.name = val;
      else if (key === "namespace") meta.namespace = val;
      else if (key === "version") meta.version = val;
      else if (key === "description") meta.description = val;
      else if (key === "run-at") meta.runAt = val.toLowerCase();
    }
    return meta;
  }

  function buildWrappedScript(code, meta) {
    const metaJson = JSON.stringify(meta);
    const prefixJson = JSON.stringify(GM_VALUE_PREFIX);
    return (
      "(function(){\n" +
      "  const __piMeta = " + metaJson + ";\n" +
      "  const __piGmPrefix = " + prefixJson + ";\n" +
      "  const unsafeWindow = window;\n" +
      "  const GM_info = {\n" +
      "    script: __piMeta,\n" +
      "    scriptHandler: 'Pi-Web Userscript (Violentmonkey-compat)',\n" +
      "    version: '1.0.0'\n" +
      "  };\n" +
      "  function GM_addStyle(css) {\n" +
      "    const style = document.createElement('style');\n" +
      "    style.setAttribute('data-pi-userscript', '1');\n" +
      "    style.textContent = String(css || '');\n" +
      "    const target = document.head || document.documentElement;\n" +
      "    if (target) target.appendChild(style);\n" +
      "    return style;\n" +
      "  }\n" +
      "  function GM_getValue(key, defaultValue) {\n" +
      "    try {\n" +
      "      const raw = window.localStorage.getItem(__piGmPrefix + key);\n" +
      "      return raw === null ? defaultValue : JSON.parse(raw);\n" +
      "    } catch (_) { return defaultValue; }\n" +
      "  }\n" +
      "  function GM_setValue(key, value) {\n" +
      "    try {\n" +
      "      window.localStorage.setItem(__piGmPrefix + key, JSON.stringify(value));\n" +
      "    } catch (_) {}\n" +
      "  }\n" +
      "  function GM_deleteValue(key) {\n" +
      "    try { window.localStorage.removeItem(__piGmPrefix + key); } catch (_) {}\n" +
      "  }\n" +
      "  function GM_listValues() {\n" +
      "    const keys = [];\n" +
      "    try {\n" +
      "      for (let i = 0; i < window.localStorage.length; i += 1) {\n" +
      "        const k = window.localStorage.key(i);\n" +
      "        if (k && k.startsWith(__piGmPrefix)) keys.push(k.slice(__piGmPrefix.length));\n" +
      "      }\n" +
      "    } catch (_) {}\n" +
      "    return keys;\n" +
      "  }\n" +
      "  const GM = {\n" +
      "    info: GM_info,\n" +
      "    addStyle: GM_addStyle,\n" +
      "    getValue: (k, d) => Promise.resolve(GM_getValue(k, d)),\n" +
      "    setValue: (k, v) => Promise.resolve(GM_setValue(k, v)),\n" +
      "    deleteValue: (k) => Promise.resolve(GM_deleteValue(k)),\n" +
      "    listValues: () => Promise.resolve(GM_listValues())\n" +
      "  };\n" +
      "  try {\n" +
      code + "\n" +
      "  } catch (err) {\n" +
      "    console.error('[Pi-Web Userscript]', err);\n" +
      "  }\n" +
      "})();\n"
    );
  }

  function injectNow(code) {
    if (typeof code !== "string" || !code.trim()) return;
    if (executedCode === code) return;
    executedCode = code;

    const meta = parseMetadata(code);
    const wrapped = buildWrappedScript(code, meta);

    const run = () => {
      try {
        const root = document.head || document.documentElement;
        if (root) {
          const scriptEl = document.createElement("script");
          scriptEl.setAttribute("data-pi-userscript-runner", "1");
          scriptEl.textContent = wrapped;
          root.appendChild(scriptEl);
          scriptEl.remove();
          return;
        }
      } catch (_) {
        // Fallback below if CSP blocks inline <script>
      }
      try {
        const fn = new Function(wrapped);
        fn();
      } catch (err) {
        console.error("[Pi-Web Userscript fallback]", err);
      }
    };

    if (meta.runAt === "document-end" && document.readyState === "loading") {
      document.addEventListener("DOMContentLoaded", run, { once: true });
    } else if (meta.runAt === "document-idle" && document.readyState !== "complete") {
      window.addEventListener("load", run, { once: true });
    } else {
      run();
    }
  }

  function writeLocalCache(code) {
    try {
      window.localStorage.setItem(CACHE_KEY, code);
    } catch (_) {}
  }

  // Expose helper so content.js can sync cache immediately when host updates the script
  window.__piMobileSyncUserScriptCache = function (code) {
    if (typeof code === "string") {
      writeLocalCache(code);
    }
  };

  // 1. Synchronous zero-FOUC execution from localStorage cache on document_start
  let cached = null;
  try {
    cached = window.localStorage.getItem(CACHE_KEY);
  } catch (_) {}
  if (typeof cached === "string" && cached.trim()) {
    injectNow(cached);
  }

  // 2. Authoritative async sync from browser.storage.local (covers fresh origins & updates)
  try {
    if (typeof browser !== "undefined" && browser.storage && browser.storage.local) {
      browser.storage.local.get(STORAGE_KEY).then((res) => {
        if (!res || typeof res[STORAGE_KEY] !== "string") return;
        const latest = res[STORAGE_KEY];
        writeLocalCache(latest);
        if (executedCode === null && latest.trim()) {
          injectNow(latest);
        }
      }).catch(() => {});
    }
  } catch (_) {}
})();
