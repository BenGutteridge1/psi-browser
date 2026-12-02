"use strict";
// Top-frame helpers: reader view and translate-a-selection.
// Messages to the app go through this tab's own channel (runtime.sendNativeMessage / connectNative),
// so the app always knows which tab they came from. A page can't call into this script (it runs in
// Psi's isolated world), and taps on the translate chip are only acted on when the browser marks
// them as real (isTrusted), so a page can't spend your DeepL quota.
(() => {
  if (window.top !== window) return;
  const ask = (m) => browser.runtime.sendNativeMessage("psi", m)
    .then((r) => { try { return typeof r === "string" ? JSON.parse(r) : r; } catch (_) { return null; } })
    .catch(() => null);
  let port = null;
  function connect() {
    if (port) return port;
    try {
      port = browser.runtime.connectNative("psi");
      port.onMessage.addListener(onNative);
      port.onDisconnect.addListener(() => { port = null; });
      port.postMessage({ type: "pageHello" });
    } catch (_) { port = null; }
    return port;
  }

  function onNative(m) {
    if (!m || m.type !== "cmd") return;
    if (m.cmd === "reader") openReader();
    if (m.cmd === "translateSelection") translateSelection(true);
  }

  // ---------- reader view ----------
  function checkReaderable() {
    let ok = false;
    try { ok = isProbablyReaderable(document, { minContentLength: 140, minScore: 20 }); } catch (_) {}
    ask({ type: "readerable", ok });
    if (ok) connect();
  }
  if (document.readyState === "complete") setTimeout(afterLoad, 300);
  else window.addEventListener("load", () => setTimeout(afterLoad, 300), { once: true });
  function afterLoad() { checkReaderable(); siteIcon(); }

  // ---------- site icon ----------
  // Fetched here, as part of the page, so it takes the page's route (Tor in private tabs). Drawn to a
  // 64 px PNG, which handles .ico and SVG icons the phone can't decode itself.
  async function siteIcon() {
    try {
      const links = [...document.querySelectorAll('link[rel~="icon"], link[rel="apple-touch-icon"], link[rel="apple-touch-icon-precomposed"], link[rel="shortcut icon"]')];
      const size = (l) => { const m = /(\d+)x\d+/.exec(l.getAttribute("sizes") || ""); return m ? +m[1] : (/apple/.test(l.rel) ? 180 : (/svg/.test(l.type || l.href) ? 512 : 32)); };
      const best = links.filter((l) => l.href).sort((a, b) => Math.abs(size(a) - 96) - Math.abs(size(b) - 96))[0];
      const href = best ? best.href : new URL("/favicon.ico", location.href).href;
      if (!/^https?:/.test(href)) return;
      const r = await fetch(href, { credentials: "omit", cache: "force-cache" });
      if (!r.ok) { ask({ type: "icon", none: true }); return; }
      const blob = await r.blob();
      if (blob.size > 512 * 1024) return;
      const url = URL.createObjectURL(blob);
      const img = new Image();
      img.src = url;
      await img.decode();
      const c = document.createElement("canvas"); c.width = c.height = 64;
      c.getContext("2d").drawImage(img, 0, 0, 64, 64);
      URL.revokeObjectURL(url);
      ask({ type: "icon", png: c.toDataURL("image/png").split(",")[1] });
    } catch (_) { ask({ type: "icon", none: true }); }
  }

  async function openReader() {
    try {
      await browser.runtime.sendMessage({ type: "loadReadability" });
      // Readability changes the document it's given, so it gets a copy.
      const article = new Readability(document.cloneNode(true), { charThreshold: 300 }).parse();
      if (!article || !article.content) { ask({ type: "readerFailed" }); return; }
      const key = await browser.runtime.sendMessage({
        type: "readerStore",
        article: { title: article.title, byline: article.byline, siteName: article.siteName, content: article.content,
          excerpt: article.excerpt, length: article.length, lang: article.lang || document.documentElement.lang, url: location.href },
      });
      ask({ type: "readerReady", key });
    } catch (e) { ask({ type: "readerFailed", error: String(e) }); }
  }

  // ---------- translate a selection ----------
  let host = null, root = null, chip = null, card = null, lastText = "", lastLang = null, timer = 0;
  const T = {
    tr: '<path d="M3 6h9M7.5 4v2M5 6c.8 3 2.8 5.2 5.5 6.5M10 6c-.8 3.2-3 5.6-6 7"/><path d="M12.5 20l3.8-9 3.7 9M13.8 17h5"/>',
    copy: '<rect x="8.5" y="8.5" width="11" height="11" rx="2.5"/><path d="M15.5 8.5V6.5a2 2 0 0 0-2-2h-7a2 2 0 0 0-2 2v7a2 2 0 0 0 2 2h2"/>',
    rep: '<path d="M4 8h13l-3.5-3.5M20 16H7l3.5 3.5"/>',
    set: '<path d="M4 7h9M17 7h3M4 17h3M11 17h9"/><circle cx="15" cy="7" r="2"/><circle cx="9" cy="17" r="2"/>',
  };
  const icon = (k, s = 15) => `<svg viewBox="0 0 24 24" width="${s}" height="${s}" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">${T[k]}</svg>`;

  function ensureUi() {
    if (host) return;
    host = document.createElement("div");
    root = host.attachShadow({ mode: "closed" });
    // Psi's Compact / Regular / Large size setting scales the card and chip like the rest of Psi.
    host.style.setProperty("--k", String(globalThis.psiConfig?.scale || 1));
    // Opaque Psi surfaces (no see-through), Phi's curve for motion.
    root.innerHTML = `<style>
      :host{all:initial;position:absolute;z-index:2147483646;left:0;top:0}
      .w{font:600 calc(12px*var(--k,1))/1.35 system-ui,Roboto,sans-serif;color:#f2f2f4}
      .chip{position:absolute;display:flex;align-items:center;gap:calc(5px*var(--k,1));height:calc(30px*var(--k,1));padding:0 calc(11px*var(--k,1)) 0 calc(9px*var(--k,1));border-radius:calc(15px*var(--k,1));
        background:#2b2f33;border:calc(1px*var(--k,1)) solid #3a3f44;box-shadow:0 calc(8px*var(--k,1)) calc(20px*var(--k,1)) rgba(0,0,0,.35);cursor:pointer;white-space:nowrap;
        transform:translateY(calc(4px*var(--k,1))) scale(.96);opacity:0;transition:opacity .18s,transform .3s cubic-bezier(.22,1,.36,1)}
      .chip.on{opacity:1;transform:none}
      .chip svg{color:#8ec5ff}
      .card{position:absolute;box-sizing:border-box;width:min(calc(100vw - calc(16px*var(--k,1))),calc(420px*var(--k,1)));border-radius:calc(22px*var(--k,1));background:#26292d;border:calc(1px*var(--k,1)) solid #3a3f44;
        box-shadow:0 calc(14px*var(--k,1)) calc(34px*var(--k,1)) rgba(0,0,0,.4);padding:calc(12px*var(--k,1)) calc(14px*var(--k,1));opacity:0;transform:translateY(calc(8px*var(--k,1)));
        transition:opacity .2s,transform .32s cubic-bezier(.22,1,.36,1)}
      .card.on{opacity:1;transform:none}
      .lg{color:#a3a8ae;font-size:calc(11px*var(--k,1));margin-bottom:calc(6px*var(--k,1))}
      .tx{font:400 calc(15px*var(--k,1))/1.5 system-ui,Roboto,sans-serif;margin:0 0 calc(10px*var(--k,1));color:#f2f2f4;user-select:text;white-space:pre-wrap}
      .acts{display:flex;gap:calc(6px*var(--k,1));align-items:center}
      button{all:unset;cursor:pointer;display:flex;align-items:center;gap:calc(5px*var(--k,1));height:calc(30px*var(--k,1));padding:0 calc(11px*var(--k,1));border-radius:calc(15px*var(--k,1));background:#33383d;color:#f2f2f4;font:600 calc(12px*var(--k,1)) system-ui,sans-serif}
      button.ic{padding:0 calc(7px*var(--k,1));margin-left:auto;background:none;color:#a3a8ae}
      button:focus-visible{outline:calc(2px*var(--k,1)) solid #8ec5ff}
      .muted{color:#a3a8ae;font-weight:400}
      @media (prefers-reduced-motion:reduce){.chip,.card{transition:none}}
    </style><div class="w"></div>`;
    (document.body || document.documentElement).appendChild(host);
  }

  function hideUi() {
    chip && chip.classList.remove("on");
    card && card.classList.remove("on");
    setTimeout(() => { if (chip && !chip.classList.contains("on")) { chip.remove(); chip = null; } if (card && !card.classList.contains("on")) { card.remove(); card = null; } }, 320);
  }

  function selectionInfo() {
    const ae = document.activeElement;
    if (ae && (ae.tagName === "TEXTAREA" || (ae.tagName === "INPUT" && /^(text|search|url|email)?$/i.test(ae.type || "")))) {
      const t = ae.value.slice(ae.selectionStart, ae.selectionEnd);
      return t ? { text: t, rect: ae.getBoundingClientRect(), field: ae, start: ae.selectionStart, end: ae.selectionEnd } : null;
    }
    const sel = window.getSelection();
    if (!sel || sel.isCollapsed || !sel.rangeCount) return null;
    const range = sel.getRangeAt(0);
    if (host && host.contains(range.commonAncestorContainer)) return null;
    const text = sel.toString().trim();
    return text ? { text, rect: range.getBoundingClientRect(), range: range.cloneRange() } : null;
  }

  let current = null;
  document.addEventListener("selectionchange", () => {
    clearTimeout(timer);
    timer = setTimeout(async () => {
      const info = selectionInfo();
      if (!info || info.text.length < 2 || info.text.length > 5000) { lastText = ""; if (!card || !card.classList.contains("on")) hideUi(); return; }
      if (info.text === lastText) return;
      lastText = info.text; current = info;
      // Detected on the phone; nothing leaves it until you tap the chip.
      const r = await ask({ type: "detectLanguage", text: info.text.slice(0, 600) });
      // Psi's selection bar shows Translate highlighted for foreign text (the app heard this answer).
      lastLang = r && r.foreign ? r : null;
      connect();
    }, 350);
  });

  // Below the selection if it fits, else above it, else docked just above Psi's bar. Always on screen.
  function place(el, rect, below = 10) {
    const h = el.offsetHeight, w = el.offsetWidth, barRoom = 100;
    const x = Math.max(8, Math.min(innerWidth - w - 8, rect.left));
    let y;
    if (rect.bottom + below + h <= innerHeight - barRoom && rect.bottom >= 0) y = rect.bottom + below;
    else if (rect.top - below - h >= 8 && rect.top <= innerHeight) y = rect.top - below - h;
    else y = innerHeight - barRoom - h;
    y = Math.max(8, y);
    el.style.left = (x + scrollX) + "px"; el.style.top = (y + scrollY) + "px";
  }

  function showChip(info, lang) {
    ensureUi();
    if (card) { card.remove(); card = null; }
    if (!chip) {
      chip = document.createElement("div"); chip.className = "chip";
      chip.addEventListener("click", (e) => { if (e.isTrusted) translateSelection(false); });
      root.querySelector(".w").appendChild(chip);
    }
    chip.innerHTML = icon("tr") + `<span>${lang.targetName || "English"}</span>`;
    place(chip, info.rect);
    requestAnimationFrame(() => chip.classList.add("on"));
  }

  async function translateSelection(fromMenu) {
    const info = selectionInfo() || current;
    if (!info) return;
    ensureUi();
    if (!card) { card = document.createElement("div"); card.className = "card"; root.querySelector(".w").appendChild(card); }
    card.innerHTML = `<div class="lg">${lastLang ? (lastLang.name || lastLang.lang) + " → " + (lastLang.targetName || "English") : "Translating"}</div><p class="tx muted">Translating…</p>`;
    place(card, info.rect, 10);
    requestAnimationFrame(() => card.classList.add("on"));
    if (chip) chip.classList.remove("on");
    // The card has the text now; clearing the selection keeps Psi's selection bar from covering it.
    if (info.field) info.field.setSelectionRange(info.end, info.end); else window.getSelection().removeAllRanges();
    const r = await ask({ type: "translate", text: info.text, fromMenu });
    if (!card) return;
    const replace_ = () => requestAnimationFrame(() => card && place(card, info.rect, 10));
    if (!r || r.error) {
      const msg = r && r.error === "nokey" ? "Add your DeepL API key in Psi's settings to translate." :
        r && r.error === "declined" ? "Not sent." : "Couldn't translate: " + ((r && r.error) || "no answer");
      card.innerHTML = `<div class="lg">Translate</div><p class="tx muted">${msg}</p><div class="acts"><button class="settings">${icon("set")}Settings</button></div>`;
      card.querySelector(".settings").addEventListener("click", (e) => { if (e.isTrusted) ask({ type: "openTranslateSettings" }); });
      replace_();
      return;
    }
    card.innerHTML = `<div class="lg">${(r.fromName || lastLang?.name || r.from || "")} → ${r.toName || "English"}</div>
      <p class="tx"></p>
      <div class="acts"><button class="copy">${icon("copy")}Copy</button><button class="rep">${icon("rep")}Replace</button>
      <button class="ic settings" aria-label="Translate settings">${icon("set", 17)}</button></div>`;
    card.querySelector(".tx").textContent = r.text;
    replace_();
    card.querySelector(".copy").addEventListener("click", (e) => {
      if (!e.isTrusted) return;
      navigator.clipboard.writeText(r.text).then(() => { e.target.closest("button").lastChild.textContent = "Copied"; });
    });
    card.querySelector(".rep").addEventListener("click", (e) => { if (e.isTrusted) { replace(info, r.text); hideUi(); } });
    card.querySelector(".settings").addEventListener("click", (e) => { if (e.isTrusted) ask({ type: "openTranslateSettings" }); });
  }

  function replace(info, text) {
    if (info.field) { info.field.setRangeText(text, info.start, info.end, "end"); info.field.dispatchEvent(new Event("input", { bubbles: true })); return; }
    if (info.range) { info.range.deleteContents(); info.range.insertNode(document.createTextNode(text)); }
  }

  document.addEventListener("pointerdown", (e) => { if (host && !e.composedPath().includes(host)) hideUi(); }, true);
})();
