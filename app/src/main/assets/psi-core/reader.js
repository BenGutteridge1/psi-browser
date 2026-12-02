"use strict";
// Psi reader page: shows the article saved by page.js. Runs as an extension page, so the original
// site's scripts don't run here. Images still load from the site (through Tor in private tabs).
(async () => {
  const hash = location.hash.slice(1);
  const key = hash.split("|")[0];
  const original = decodeURIComponent(hash.slice(key.length + 1).replace(/\+/g, " "));
  // Psi's Compact / Regular / Large size setting scales the reader like the rest of Psi.
  const k = (await browser.storage.local.get("uiScale")).uiScale;
  if (k) document.documentElement.style.zoom = String(k);
  const prefs = Object.assign({ theme: matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light", size: 19 },
    (await browser.storage.local.get("reader")).reader || {});
  const apply = () => {
    document.documentElement.dataset.theme = prefs.theme;
    document.documentElement.style.setProperty("--size", prefs.size + "px");
  };
  const save = () => browser.storage.local.set({ reader: prefs });
  apply();
  const a = await browser.runtime.sendMessage({ type: "readerGet", key });
  const el = document.getElementById("article");
  // Articles live in memory only: after a restart the reader page hands over to the original.
  if (!a) { if (/^https?:/.test(original)) location.replace(original); else el.innerHTML = '<p class="meta">This article is no longer available.</p>'; return; }
  document.title = a.title || "Reader";
  if (a.lang) document.documentElement.lang = a.lang;
  el.innerHTML = "";
  const h = document.createElement("h1"); h.className = "title"; h.textContent = a.title || ""; el.appendChild(h);
  const meta = document.createElement("p"); meta.className = "meta";
  const mins = Math.max(1, Math.round((a.length || 0) / 1200));
  meta.textContent = [a.siteName || new URL(a.url).hostname, a.byline, mins + " min read"].filter(Boolean).join(" · ");
  el.appendChild(meta);
  // Readability's output is cleaned HTML; this page's own security policy stops any script in it from running.
  const body = document.createElement("div"); body.innerHTML = a.content; el.appendChild(body);
  for (const link of body.querySelectorAll("a[href]")) link.href = new URL(link.getAttribute("href"), a.url).href;
  document.getElementById("smaller").onclick = () => { prefs.size = Math.max(14, prefs.size - 1); apply(); save(); };
  document.getElementById("larger").onclick = () => { prefs.size = Math.min(28, prefs.size + 1); apply(); save(); };
  const themes = ["light", "sepia", "dark"];
  document.getElementById("theme").onclick = () => { prefs.theme = themes[(themes.indexOf(prefs.theme) + 1) % 3]; apply(); save(); };
  document.getElementById("original").onclick = () => { history.length > 1 ? history.back() : location.replace(a.url); };
})();
