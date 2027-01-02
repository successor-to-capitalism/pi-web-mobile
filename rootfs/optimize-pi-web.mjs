#!/usr/bin/env node
// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Build-time & post-upgrade optimizer for `@agegr/pi-web` inside ARM64 PRoot.
 *
 * 1. Switches `@earendil-works/pi-coding-agent` package entry from 366+ unbundled files
 *    (`./dist/index.js`) to its official pre-bundled `./dist/bundle/index.js` (24 chunks,
 *    identical 158 exports), eliminating tens of thousands of PRoot ptrace openat/stat calls.
 * 2. Defers the non-blocking startup preload of `@earendil-works/pi-coding-agent` in
 *    Next.js `instrumentation-node` by 2500ms so `/api/web-auth` and initial `/` HTML
 *    respond immediately instead of queuing behind full SDK module loading.
 */
import fs from "node:fs";
import path from "node:path";

const PI_WEB_DIR = "/usr/local/lib/node_modules/@agegr/pi-web";

function patchCodingAgentEntry() {
  const pkgDir = path.join(PI_WEB_DIR, "node_modules", "@earendil-works", "pi-coding-agent");
  const pkgJsonPath = path.join(pkgDir, "package.json");
  const bundleEntry = path.join(pkgDir, "dist", "bundle", "index.js");

  if (!fs.existsSync(pkgJsonPath) || !fs.existsSync(bundleEntry)) {
    console.log("[optimize] pi-coding-agent bundle entry not found; skipping.");
    return false;
  }

  const pkg = JSON.parse(fs.readFileSync(pkgJsonPath, "utf8"));
  let changed = false;

  if (pkg.main !== "./dist/bundle/index.js") {
    pkg.main = "./dist/bundle/index.js";
    changed = true;
  }
  if (pkg.exports && pkg.exports["."]) {
    const dot = pkg.exports["."];
    if (typeof dot === "string" && dot !== "./dist/bundle/index.js") {
      pkg.exports["."] = "./dist/bundle/index.js";
      changed = true;
    } else if (dot && typeof dot === "object" && dot.import !== "./dist/bundle/index.js") {
      dot.import = "./dist/bundle/index.js";
      changed = true;
    }
  }

  if (changed) {
    fs.writeFileSync(pkgJsonPath, JSON.stringify(pkg, null, 2) + "\n", "utf8");
    console.log("[optimize] Switched @earendil-works/pi-coding-agent entry -> ./dist/bundle/index.js");
  } else {
    console.log("[optimize] @earendil-works/pi-coding-agent already using ./dist/bundle/index.js");
  }
  return changed;
}

function patchInstrumentationDefer() {
  const serverDir = path.join(PI_WEB_DIR, ".next", "server");
  const instPath = path.join(serverDir, "instrumentation.js");
  const chunksDir = path.join(serverDir, "chunks");

  if (!fs.existsSync(instPath) || !fs.existsSync(chunksDir)) {
    console.log("[optimize] Next.js instrumentation files not found; skipping.");
    return false;
  }

  const instSrc = fs.readFileSync(instPath, "utf8");
  const modMatch = instSrc.match(/(\d+):\w+=>\{\w+\.exports=import\("@earendil-works\/pi-coding-agent"\)\}/);
  if (!modMatch) {
    console.log("[optimize] pi-coding-agent module id not found in instrumentation.js; skipping.");
    return false;
  }

  const modId = modMatch[1];
  const chunkFiles = fs.readdirSync(chunksDir).filter((f) => f.endsWith(".js"));
  const pattern = new RegExp(
    `Promise\\.resolve\\(\\)\\.then\\((\\w+)\\.bind\\(\\1,${modId}\\)\\)\\.catch\\(\\(\\)=>\\{\\}\\)`
  );

  for (const file of chunkFiles) {
    const full = path.join(chunksDir, file);
    const src = fs.readFileSync(full, "utf8");
    if (!src.includes("registerNodeInstrumentation")) continue;
    if (src.includes("/*pi-mobile-deferred*/")) {
      console.log(`[optimize] Instrumentation preload already deferred in ${file}`);
      return false;
    }
    const nextSrc = src.replace(
      pattern,
      `setTimeout(()=>{/*pi-mobile-deferred*/Promise.resolve().then($1.bind($1,${modId})).catch(()=>{})},2500).unref()`
    );
    if (nextSrc !== src) {
      fs.writeFileSync(full, nextSrc, "utf8");
      console.log(`[optimize] Deferred SDK preload (mod=${modId}) in chunks/${file}`);
      return true;
    }
  }

  console.log("[optimize] Matching instrumentation preload call not found; skipping.");
  return false;
}

patchCodingAgentEntry();
patchInstrumentationDefer();
