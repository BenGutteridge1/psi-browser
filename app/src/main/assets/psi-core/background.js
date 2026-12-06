"use strict";
// Psi core: routes private-space requests through Tor and relays page probes to the app.
//
// Private tabs are GeckoSessions with a contextId. tabs.get() reports them with a
// "firefox-container-psi-private" cookieStoreId, but proxy.onRequest details carry
// "firefox-default" for them (GeckoView keeps the context in a different origin
// attribute), so routing is decided per tab: each tabId is looked up once and cached.
//
// Private requests go to Tor's SOCKS port with DNS resolved by Tor (proxyDNS). Until
// Tor is ready, they go to a closed local port so they fail instead of leaking.

const CLOSED_PORT = 9; // discard port, nothing listens here
let torPort = 0;
let logBudget = 20;
const tabPrivate = new Map(); // tabId -> boolean

let nativePort = { postMessage() {} }; // replaced once the proxy listener is registered

function isPrivateStore(id) {
  return typeof id === "string" && id.startsWith("firefox-container-psi-private");
}

async function isPrivateTab(tabId) {
  if (tabId == null || tabId < 0) return false;
  if (tabPrivate.has(tabId)) return tabPrivate.get(tabId);
  try {
    const tab = await browser.tabs.get(tabId);
    const p = isPrivateStore(tab.cookieStoreId);
    tabPrivate.set(tabId, p);
    return p;
  } catch (e) {
    // Unknown tab: fail closed rather than guess.
    nativePort.postMessage({ type: "log", text: "tab lookup failed " + tabId + ": " + e.message });
    return true;
  }
}

browser.tabs.onRemoved.addListener((tabId) => tabPrivate.delete(tabId));
browser.tabs.onCreated.addListener((tab) => tabPrivate.set(tab.id, isPrivateStore(tab.cookieStoreId)));

function firstParty(details) {
  try { return new URL(details.documentUrl || details.originUrl || details.url).hostname; } catch (_) { return "unknown"; }
}

// Private tab connection, set by the app: "tor" (default) or "dns" (encrypted DNS only, faster),
// plus sites the user picked to use the faster route even while Tor is on.
let privateMode = "tor";
let directSites = new Set();

// Loopback and home-network addresses never leave the device or the LAN, so they go direct even
// from private tabs (Tor couldn't reach them anyway). Nothing about them is visible to the ISP.
function isLocal(host) {
  return host === "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host === "[::1]" ||
    /^127\./.test(host) || /^10\./.test(host) || /^192\.168\./.test(host) || /^172\.(1[6-9]|2\d|3[01])\./.test(host);
}
function hostOf(u) { try { return new URL(u).hostname; } catch (_) { return ""; } }
function siteOf(h) { return h.replace(/^www\./, ""); }

function torRoute(details) {
  if (!torPort) return { type: "socks", host: "127.0.0.1", port: CLOSED_PORT, proxyDNS: true };
  // Separate Tor circuits per first-party site (stream isolation by credentials).
  return { type: "socks", host: "127.0.0.1", port: torPort, proxyDNS: true, username: "psi:" + firstParty(details), password: "psi" };
}

// Every request (and every encrypted DNS lookup) waits for this answer, so it's given straight away whenever
// possible: synchronously, with nothing sent to the app. Only a tab seen for the first time needs a lookup.
function routeFor(details, priv) {
  if (!priv) return { type: "direct" };
  const site = siteOf(hostOf(details.documentUrl || details.originUrl || details.url));
  if (privateMode === "dns" || directSites.has(site)) return { type: "direct" };
  return torRoute(details);
}
browser.proxy.onRequest.addListener((details) => {
  const host = hostOf(details.url);
  if (isLocal(host)) return { type: "direct" };
  if (isPrivateStore(details.cookieStoreId)) return routeFor(details, true);
  if (details.tabId < 0) {
    // Certificate status checks name the certificate being checked; they go over Tor when it's up.
    if (/(^|\.)ocsp\.|\/ocsp/i.test(details.url)) return torPort ? torRoute(details) : { type: "direct" };
    return { type: "direct" };
  }
  if (tabPrivate.has(details.tabId)) return routeFor(details, tabPrivate.get(details.tabId));
  return isPrivateTab(details.tabId).then((p) => routeFor(details, p));
}, { urls: ["<all_urls>"] });

// Pages ask whether their tab is private (content.js guards WebRTC and service workers until told).
// GeckoView ignores contentScripts.register's cookieStoreId filter, so the tab's own record decides.

// Selected text on pages takes the theme's accent. It goes in as a "user" style marked important, which
// outranks anything a page (or a page-styling extension like Dark Reader) sets, and isn't part of the page.
let selectionCode = null;
function selectionStyle(color) { return "::selection { background-color: " + color + " !important; color: inherit !important; }"; }
function applySelection(tabId, frameId) {
  if (!selectionCode) return;
  const opts = { code: selectionCode, cssOrigin: "user", runAt: "document_start" };
  if (frameId == null) opts.allFrames = true; else opts.frameId = frameId;
  browser.tabs.insertCSS(tabId, opts).catch(() => {});
}
function setSelection(color) {
  if (typeof color !== "string" || !/^rgba?\([\d.,\s]+\)$/.test(color)) return;
  const code = selectionStyle(color);
  if (code === selectionCode) return;
  const old = selectionCode;
  selectionCode = code;
  browser.storage.local.set({ selection: color }).catch(() => {});
  browser.tabs.query({}).then((tabs) => tabs.forEach((t) => {
    if (old) browser.tabs.removeCSS(t.id, { code: old, cssOrigin: "user", allFrames: true }).catch(() => {});
    applySelection(t.id);
  }), () => {});
}
browser.webNavigation.onCommitted.addListener((d) => {
  applySelection(d.tabId, d.frameId);
  if (d.frameId === 0) applyDark(d.tabId, d.url);
});

// ---------- dark pages ----------
// A colour-inverting filter the phone's GPU applies while drawing, put in as a browser-level style before the page
// draws. Photos, video and embeds are flipped back. No page scripts and no stylesheet rewriting, so pages load as
// fast as without it. Pages that are dark already (checked by dark.js) are left alone and remembered.
const DARK_CSS = `html { filter: invert(1) hue-rotate(180deg) !important; }
html { background-color: #fff; }
img:not(picture img):not(:fullscreen):not(:popover-open), picture:not(:fullscreen), video:not(:fullscreen):not(:popover-open),
canvas:not(:fullscreen), iframe:not(:fullscreen), embed, object, svg image,
[style*="background-image"]:not(html):not(body) { filter: invert(1) hue-rotate(180deg) !important; }`;
let darkOn = false;
let darkOffSites = new Set();   // sites where the user turned it off
let darkNative = new Set();     // sites found to be dark already
const darkApplied = new Map();  // tabId -> the selection style added with it

// The selection colour is drawn inside the filtered page, so it's given the colour that comes out as the accent.
function unfilter(rgba) {
  const m = rgba && rgba.match(/rgba?\(([\d.]+),\s*([\d.]+),\s*([\d.]+)(?:,\s*([\d.]+))?\)/);
  if (!m) return null;
  const t = [m[1] / 255, m[2] / 255, m[3] / 255];
  const H = [[-0.574, 1.43, 0.144], [0.426, 0.43, 0.144], [0.426, 1.43, -0.856]];
  const c = H.map((r) => Math.round(Math.min(1, Math.max(0, 1 - (r[0] * t[0] + r[1] * t[1] + r[2] * t[2]))) * 255));
  return "rgba(" + c.join(", ") + ", " + (m[4] || 1) + ")";
}
function darkSkip(host) { return !darkOn || darkOffSites.has(host) || darkNative.has(host); }
function applyDark(tabId, url) {
  const host = hostOf(url || "");
  if (!/^https?:/.test(url || "") || darkSkip(host)) { darkApplied.delete(tabId); return; }
  browser.tabs.insertCSS(tabId, { code: DARK_CSS, cssOrigin: "user", frameId: 0, runAt: "document_start" }).catch(() => {});
  let sel = null;
  if (selectionCode) {
    const c = unfilter((selectionCode.match(/background-color: ([^!]+) !important/) || [])[1]);
    if (c) {
      sel = selectionStyle(c);
      browser.tabs.insertCSS(tabId, { code: sel, cssOrigin: "user", frameId: 0, runAt: "document_start" }).catch(() => {});
    }
  }
  darkApplied.set(tabId, sel);
}
function removeDark(tabId) {
  if (!darkApplied.has(tabId)) return;
  const sel = darkApplied.get(tabId);
  darkApplied.delete(tabId);
  browser.tabs.removeCSS(tabId, { code: DARK_CSS, cssOrigin: "user", frameId: 0 }).catch(() => {});
  if (sel) browser.tabs.removeCSS(tabId, { code: sel, cssOrigin: "user", frameId: 0 }).catch(() => {});
}
// Settings changed: open pages follow straight away.
function setDark(on, off) {
  darkOn = !!on;
  darkOffSites = new Set(Array.isArray(off) ? off : []);
  browser.storage.local.set({ darkOn, darkOffSites: [...darkOffSites] }).catch(() => {});
  browser.tabs.query({}).then((tabs) => tabs.forEach((t) => {
    const want = !darkSkip(hostOf(t.url || "")) && /^https?:/.test(t.url || "");
    if (want && !darkApplied.has(t.id)) applyDark(t.id, t.url);
    else if (!want) removeDark(t.id);
  }), () => {});
}
browser.storage.local.get(["darkOn", "darkOffSites", "darkNative"]).then((s) => {
  darkOn = !!s.darkOn; darkOffSites = new Set(s.darkOffSites || []); darkNative = new Set(s.darkNative || []);
}, () => {});
browser.tabs.onRemoved.addListener((tabId) => darkApplied.delete(tabId));
browser.storage.local.get("selection").then((s) => { if (s && s.selection && !selectionCode) setSelection(s.selection); }, () => {});

// Connecting last tells the app that private routing is in place; it holds private loads until then.
nativePort = browser.runtime.connectNative("psi");
nativePort.onMessage.addListener((m) => {
  if (m && m.type === "tor") {
    torPort = m.port | 0;
    nativePort.postMessage({ type: "log", text: "tor port set to " + torPort });
  }
  if (m && m.type === "selection") setSelection(m.color);
  if (m && m.type === "dark") setDark(m.on, m.off);
  if (m && m.type === "cookies" && ["reject", "accept", "off"].includes(m.mode)) browser.storage.local.set({ cookieMode: m.mode }).catch(() => {});
  if (m && m.type === "uiScale" && m.scale > 0.5 && m.scale < 2) browser.storage.local.set({ uiScale: m.scale }).catch(() => {});
  if (m && m.type === "privacy") {
    privateMode = m.mode === "dns" ? "dns" : "tor";
    directSites = new Set(m.directSites || []);
    nativePort.postMessage({ type: "log", text: "private route " + privateMode + ", direct sites " + directSites.size });
  }
});

browser.proxy.onError.addListener((e) => nativePort.postMessage({ type: "log", text: "proxy error " + e.message }));

// Reader view: articles parsed in a tab are kept here (memory only) for the reader page to show.
const articles = new Map(); // key -> article
browser.tabs.onRemoved.addListener((tabId) => { for (const [k, a] of articles) if (a.tabId === tabId) articles.delete(k); });

browser.runtime.onMessage.addListener((m, sender) => {
  const tab = sender.tab || {};
  if (m && m.type === "darkCheck" && sender.frameId === 0 && tab.id != null) {
    if (m.dark && darkApplied.has(tab.id)) {
      removeDark(tab.id);
      darkNative.add(m.host);
      browser.storage.local.set({ darkNative: [...darkNative] }).catch(() => {});
    }
    return;
  }
  if (m && m.type === "loadReadability") {
    return browser.tabs.executeScript(tab.id, { file: "lib/Readability.js", frameId: 0 }).then(() => true);
  }
  if (m && m.type === "readerStore") {
    const key = Array.from(crypto.getRandomValues(new Uint8Array(12)), (b) => b.toString(16).padStart(2, "0")).join("");
    articles.set(key, Object.assign({}, m.article, { tabId: tab.id }));
    return Promise.resolve(key);
  }
  if (m && m.type === "readerGet") return Promise.resolve(articles.get(m.key) || null);
  if (m && m.type === "isPrivate") {
    // Unknown tab (or a frame we can't place): treat as private. Blocking is the safe failure.
    return Promise.resolve(tab.id == null ? true : isPrivateStore(tab.cookieStoreId));
  }
  nativePort.postMessage(Object.assign({}, m, { cookieStoreId: tab.cookieStoreId || null, tabId: tab.id }));
});
