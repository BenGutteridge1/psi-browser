"use strict";
// Psi player: Psi's controls over any video on a page (embeds included, since this runs in
// every frame). The overlay lives in a closed shadow root, fixed over the video, and drives
// the page's own <video> element, so DRM and site streaming keep working.
//
// Layout follows YouTube's phone player: one row of plain icons at the bottom, a full-width
// seek bar just inside the video's bottom edge (all white, with a ringed thumb so it stays
// visible on its own track), and a big play with the skips in the middle only when paused.
//
// Talks to the app over a native port: state goes up (time, playing, size, position),
// commands come down (play, seek, rate, captions, fit, picture-in-picture layout).
(() => {
  const MIN_W = 200, MIN_H = 112;
  const cfg = globalThis.psiConfig = { enabled: true, keepVisible: true, scale: 1 };
  let configured = false; // no overlay until the app has said whether this site uses Psi's player
  const players = new Map();
  let active = null;
  let port = null;
  // Batches layout work into the next frame. Defined first: start() can run immediately.
  const pending = new Set();
  let raf = 0;
  function schedule(fn) {
    pending.add(fn);
    if (!raf) raf = requestAnimationFrame(() => { raf = 0; const f = [...pending]; pending.clear(); f.forEach((x) => x()); });
  }

  // ---------- link to the app ----------
  function connect() {
    if (port) return port;
    try {
      port = browser.runtime.connectNative("psi");
      port.onMessage.addListener(onNative);
      port.onDisconnect.addListener(() => { port = null; });
    } catch (e) { port = null; }
    return port;
  }
  function post(m) { const p = connect(); if (p) try { p.postMessage(m); } catch (e) { port = null; } }

  const silenced = new Set(); // elements muted because the tab was closed

  function onNative(m) {
    if (!m) return;
    if (m.type === "config") {
      Object.assign(cfg, m);
      configured = true;
      for (const p of players.values()) p.place?.();
      if (!cfg.enabled) for (const p of players.values()) p.destroy();
      else scan();
      return;
    }
    if (m.type !== "cmd") return;
    if (m.cmd === "frameOn" || m.cmd === "frameOff") { if (window.top === window) frameLayout(m); return; }
    // The tab is closing: silence this frame completely (Psi's player or not).
    if (m.cmd === "silence") {
      for (const el of document.querySelectorAll("video, audio")) {
        try { el.pause(); if (!el.muted) { el.muted = true; silenced.add(el); } } catch (_) {}
      }
      return;
    }
    // Brought back with Undo: sound back as it was (still paused).
    if (m.cmd === "unsilence") { for (const el of silenced) { try { el.muted = false; } catch (_) {} } silenced.clear(); return; }
    const p = (m.id && [...players.values()].find((x) => x.id === m.id)) || active;
    if (p) p.command(m);
  }

  // ---------- enlarging an embed for picture in picture (top frame) ----------
  let frameSaved = null;
  function frameLayout(m) {
    if (m.cmd === "frameOff") {
      if (!frameSaved) return;
      const [f, st, root] = frameSaved;
      st == null ? f.removeAttribute("style") : f.setAttribute("style", st);
      root == null ? document.documentElement.removeAttribute("style") : document.documentElement.setAttribute("style", root);
      frameSaved = null; return;
    }
    const frames = [...document.querySelectorAll("iframe")];
    const norm = (u) => { try { const x = new URL(u, location.href); return x.origin + x.pathname; } catch (_) { return ""; } };
    const f = frames.find((x) => norm(x.src) === norm(m.src)) ||
      frames.sort((a, b) => b.offsetWidth * b.offsetHeight - a.offsetWidth * a.offsetHeight)[0];
    if (!f || frameSaved) return;
    frameSaved = [f, f.getAttribute("style"), document.documentElement.getAttribute("style")];
    for (const [k, val] of [["position", "fixed"], ["inset", "0"], ["width", "100vw"], ["height", "100vh"], ["max-width", "none"],
      ["z-index", "2147483647"], ["margin", "0"], ["border", "0"], ["background", "#000"], ["transform", "none"]]) f.style.setProperty(k, val, "important");
    document.documentElement.style.setProperty("overflow", "hidden", "important");
  }

  // ---------- finding videos ----------
  function qualifies(v) {
    const r = v.getBoundingClientRect();
    if (r.width < MIN_W || r.height < MIN_H) return false;
    // Silent looping background clips (hero banners) keep their own look.
    if (v.muted && v.loop && v.autoplay && !v.controls) return false;
    return true;
  }
  function scan() {
    if (!cfg.enabled) return;
    const found = [...document.querySelectorAll("video")].filter((v) => !players.has(v) && qualifies(v));
    if (!found.length) return;
    if (!configured) { connect(); return; } // scan again when the config arrives
    for (const v of found) {
      if (!players.has(v) && qualifies(v)) players.set(v, new Player(v));
    }
  }
  const mo = new MutationObserver(() => schedule(scan));
  function start() {
    mo.observe(document.documentElement, { childList: true, subtree: true });
    scan();
    // A page that embeds players needs a link too, to enlarge the embed when its video floats.
    if (window.top === window) setTimeout(() => { if (document.querySelector("iframe")) connect(); }, 1500);
  }
  for (const ev of ["loadedmetadata", "play", "resize"]) {
    document.addEventListener(ev, (e) => { if (e.target instanceof HTMLVideoElement) schedule(scan); }, true);
  }


  // ---------- icons (same paths as the designs; fullscreen is YouTube's) ----------
  const I = {
    play: '<path fill="currentColor" stroke="none" d="M8 5.2v13.6c0 .8.9 1.3 1.6.8l10-6.8c.6-.4.6-1.2 0-1.6l-10-6.8C8.9 3.9 8 4.4 8 5.2z"/>',
    pause: '<rect fill="currentColor" stroke="none" x="6" y="5" width="4.2" height="14" rx="1.3"/><rect fill="currentColor" stroke="none" x="13.8" y="5" width="4.2" height="14" rx="1.3"/>',
    b10: '<path d="M5.2 9A7.5 7.5 0 1 1 4.5 13"/><path d="M4.5 4.8V9h4.2"/><text x="12.4" y="15.6" font-size="7" font-weight="700" text-anchor="middle" fill="currentColor" stroke="none" font-family="sans-serif">10</text>',
    f10: '<path d="M18.8 9A7.5 7.5 0 1 0 19.5 13"/><path d="M19.5 4.8V9h-4.2"/><text x="11.6" y="15.6" font-size="7" font-weight="700" text-anchor="middle" fill="currentColor" stroke="none" font-family="sans-serif">10</text>',
    cc: '<rect x="2.6" y="5" width="18.8" height="14" rx="3" fill="none" stroke="currentColor" stroke-width="1.9"/><text x="12" y="15.4" font-size="7" font-weight="800" text-anchor="middle" fill="currentColor" stroke="none" font-family="sans-serif">CC</text>',
    gear: '<path d="M9.671 4.136a2.34 2.34 0 0 1 4.659 0 2.34 2.34 0 0 0 3.319 1.915 2.34 2.34 0 0 1 2.33 4.033 2.34 2.34 0 0 0 0 3.831 2.34 2.34 0 0 1-2.33 4.033 2.34 2.34 0 0 0-3.319 1.915 2.34 2.34 0 0 1-4.659 0 2.34 2.34 0 0 0-3.32-1.915 2.34 2.34 0 0 1-2.33-4.033 2.34 2.34 0 0 0 0-3.831A2.34 2.34 0 0 1 6.35 6.051a2.34 2.34 0 0 0 3.319-1.915"/><circle cx="12" cy="12" r="3"/>',
    pip: '<rect x="3" y="5" width="18" height="14" rx="2.5"/><rect x="12" y="11.5" width="6.5" height="5" rx="1" fill="currentColor" stroke="none"/>',
    // YouTube's fullscreen icon: sharp filled corners, not the rounded outline Psi used before.
    full: '<path fill="currentColor" stroke="none" d="M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z"/>',
  };
  // Sizes are in design units (calc(n * --u)): the design draws its phone 286 px wide, and --u scales that
  // to this screen (and down for small embedded videos), so controls keep the design's proportions.
  const svg = (k, size = 20) => `<svg viewBox="0 0 24 24" style="width:calc(${size}px * var(--u,1));height:calc(${size}px * var(--u,1))" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${I[k]}</svg>`;
  const fmt = (s) => {
    if (!isFinite(s) || s < 0) return "–:––";
    s = Math.floor(s);
    const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), sec = String(s % 60).padStart(2, "0");
    return h ? `${h}:${String(m).padStart(2, "0")}:${sec}` : `${m}:${sec}`;
  };

  const CSS = `
  :host{all:initial;position:fixed;z-index:2147483646;contain:strict;touch-action:none;-webkit-tap-highlight-color:transparent}
  .w{position:absolute;inset:0;font:600 calc(13px * var(--u,1))/1 system-ui,-apple-system,Roboto,sans-serif;color:#fff;user-select:none}
  .pc{position:absolute;inset:0;opacity:0;transition:opacity .22s cubic-bezier(.22,1,.36,1);
      background:linear-gradient(180deg,transparent 45%,rgba(0,0,0,.7));pointer-events:none}
  .w.show .pc{opacity:1;pointer-events:auto}
  button{all:unset;cursor:pointer;display:grid;place-items:center;color:#fff;box-sizing:border-box}
  button:focus-visible{outline:2px solid #8ec5ff}
  .ic{width:calc(30px * var(--u,1));height:calc(30px * var(--u,1));flex:none}
  .ic svg{width:calc(21px * var(--u,1));height:calc(21px * var(--u,1));filter:drop-shadow(0 1px 2px rgba(0,0,0,.5))}
  .ic.play svg{width:calc(24px * var(--u,1));height:calc(24px * var(--u,1))}
  .row{position:absolute;left:calc(6px * var(--u,1));right:calc(6px * var(--u,1));bottom:calc(28px * var(--u,1));
      height:calc(34px * var(--u,1));display:flex;align-items:center;gap:calc(4px * var(--u,1))}
  .time{font-variant-numeric:tabular-nums;padding:0 calc(5px * var(--u,1));white-space:nowrap;
      text-shadow:0 1px 2px rgba(0,0,0,.55);letter-spacing:.01em}
  .time b{font-weight:600}
  .time span{font-weight:500;opacity:.62}
  .sp{flex:1}
  .cc[aria-pressed="true"]{color:var(--acc,#8ec5ff)}
  /* Paused: the big play in the middle says it already, so the row's button makes way for the time. */
  .w.paused .row .play{display:none}
  .ctr{position:absolute;inset:0;display:flex;align-items:center;justify-content:center;gap:calc(40px * var(--u,1));
      opacity:0;transition:opacity .2s;pointer-events:none}
  .w.show.paused .ctr{opacity:1;pointer-events:auto}
  .ctr .sk{width:calc(48px * var(--u,1));height:calc(48px * var(--u,1));opacity:.92}
  .ctr .sk svg{width:calc(28px * var(--u,1));height:calc(28px * var(--u,1));filter:drop-shadow(0 1px 2px rgba(0,0,0,.5))}
  .ctr .big{width:calc(74px * var(--u,1));height:calc(74px * var(--u,1));border-radius:50%;background:rgba(0,0,0,.42);
      box-shadow:0 2px 10px rgba(0,0,0,.3)}
  .ctr .big svg{width:calc(30px * var(--u,1));height:calc(30px * var(--u,1))}
  /* The seek bar runs the video's whole width, 5 dp up so its thumb is never cut by the edge.
     Progress, buffer and thumb are all white; the thumb carries a dark ring so it reads on its own track. */
  /* 18 dp in from each side and 16 dp up: both ends of the bar stay clear of the screen's
     edges, and the bar stays out of the system's gesture strip at the bottom, so the start
     and the end of the video can always be seen and scrubbed to in either orientation. */
  .seek{position:absolute;left:calc(18px * var(--u,1));right:calc(18px * var(--u,1));bottom:calc(16px * var(--u,1));
      height:calc(16px * var(--u,1));display:flex;align-items:flex-end;cursor:pointer}
  .seek .track{position:relative;width:100%;height:calc(2.5px * var(--u,1));background:rgba(255,255,255,.26);
      transition:height .18s cubic-bezier(.22,1,.36,1)}
  .seek .buf{position:absolute;left:0;top:0;bottom:0;width:0;background:rgba(255,255,255,.42)}
  .seek .prog{position:absolute;left:0;top:0;bottom:0;width:0;background:#fff}
  .seek .knob{position:absolute;top:50%;left:0;width:calc(10px * var(--u,1));height:calc(10px * var(--u,1));
      margin:calc(-5px * var(--u,1)) 0 0 calc(-5px * var(--u,1));border-radius:50%;background:#fff;
      box-shadow:0 0 0 calc(1.5px * var(--u,1)) rgba(0,0,0,.55),0 1px 3px rgba(0,0,0,.45)}
  .seek .tick{position:absolute;top:0;bottom:0;width:calc(2px * var(--u,1));margin-left:calc(-1px * var(--u,1));
      background:rgba(0,0,0,.6);z-index:1}
  .seek.drag .track{height:calc(6px * var(--u,1))}
  .seek.drag .knob{width:calc(16px * var(--u,1));height:calc(16px * var(--u,1));
      margin:calc(-8px * var(--u,1)) 0 0 calc(-8px * var(--u,1))}
  .bub{position:absolute;bottom:calc(100% + 4px);left:0;
      display:none;text-align:center;white-space:nowrap;z-index:2}
  .w.dragging .bub{display:block}
  .bub b{display:block;background:rgba(18,18,20,.92);border-radius:calc(9px * var(--u,1));
      padding:calc(6px * var(--u,1)) calc(10px * var(--u,1));font-size:calc(13px * var(--u,1));
      font-variant-numeric:tabular-nums;box-shadow:0 4px 14px rgba(0,0,0,.4)}
  .bub span{display:block;margin-top:calc(3px * var(--u,1));font-size:calc(9.5px * var(--u,1));
      color:rgba(255,255,255,.75);text-shadow:0 1px 2px rgba(0,0,0,.6);max-width:calc(170px * var(--u,1));
      overflow:hidden;text-overflow:ellipsis}
  .hint{position:absolute;top:50%;padding:calc(8px * var(--u,1)) calc(13px * var(--u,1));
      border-radius:calc(18px * var(--u,1));background:rgba(18,18,20,.85);transform:translate(-50%,-50%) scale(.85);
      opacity:0;transition:opacity .18s, transform .25s cubic-bezier(.22,1,.36,1);pointer-events:none;
      font-size:calc(13px * var(--u,1));white-space:nowrap}
  .hint.on{opacity:1;transform:translate(-50%,-50%) scale(1)}
  .fast{position:absolute;left:calc(10px * var(--u,1));top:calc(10px * var(--u,1));display:flex;align-items:center;
      gap:calc(4px * var(--u,1));padding:calc(6px * var(--u,1)) calc(9px * var(--u,1));
      border-radius:calc(9px * var(--u,1));background:rgba(18,18,20,.85);font-size:calc(10.5px * var(--u,1));
      opacity:0;transition:opacity .15s}
  .fast.on{opacity:1}
  .fast svg{width:calc(11px * var(--u,1));height:calc(11px * var(--u,1))}
  @media (prefers-reduced-motion:reduce){.pc,.hint,.fast,.seek .track{transition:none}}
  `;


  // ---------- chapters, subtitles and qualities the page itself provides ----------
  const subs = (v) => [...(v.textTracks || [])].filter((t) => t.kind === "subtitles" || t.kind === "captions");

  /** Chapter starts from the page's <track kind="chapters"> (the HTML standard's way). */
  function chapters(v) {
    const out = [];
    for (const t of [...(v.textTracks || [])].filter((t) => t.kind === "chapters")) {
      if (t.mode === "disabled") t.mode = "hidden"; // cues only load once the track isn't disabled
      for (const c of [...(t.cues || [])].slice(0, 100)) out.push({ t: c.startTime, title: (c.text || "").replace(/<[^>]*>/g, "").trim() });
    }
    return out.sort((a, b) => a.t - b.t);
  }

  /** The page's own size options: several <source> elements with a size or label (720p, 360p…). */
  function qualities(v) {
    const label = (s) => s.getAttribute("size") || s.getAttribute("label") || s.getAttribute("res") || s.dataset.res || s.dataset.quality ||
      s.getAttribute("title") || ((/(\d{3,4})p\b/i.exec(s.src || "") || [])[0]);
    const list = [...v.querySelectorAll("source")].filter((s) => s.src && (!s.type || v.canPlayType(s.type)));
    if (list.length < 2) return [];
    const cur = v.currentSrc;
    return list.map((s, i) => { const l = label(s); return { label: l ? (/^\d+$/.test(l) ? l + "p" : l) : "Option " + (i + 1), current: s.src === cur }; });
  }

  class Player {
    constructor(v) {
      this.v = v;
      this.id = Math.random().toString(36).slice(2, 10);
      this.hadControls = v.hasAttribute("controls");
      if (this.hadControls) v.removeAttribute("controls");
      this.host = document.createElement("div");
      this.root = this.host.attachShadow({ mode: "closed" });
      this.root.innerHTML = `<style>${CSS}</style>
      <div class="w"><div class="pc">
        <div class="ctr"><button class="sk back" aria-label="Back 10 seconds">${svg("b10", 28)}</button>
          <button class="big play" aria-label="Play">${svg("play", 30)}</button>
          <button class="sk fwd" aria-label="Forward 10 seconds">${svg("f10", 28)}</button></div>
        <div class="row"><button class="ic play" aria-label="Play">${svg("play", 24)}</button>
          <span class="time"><b class="t">0:00</b><span class="d"> / –:––</span></span><span class="sp"></span>
          <button class="ic cc" aria-label="Subtitles" aria-pressed="false" style="display:none">${svg("cc", 21)}</button>
          <button class="ic gear" aria-label="Video settings">${svg("gear", 21)}</button>
          <button class="ic pip" aria-label="Float video">${svg("pip", 21)}</button>
          <button class="ic fs" aria-label="Fullscreen">${svg("full", 21)}</button></div>
        <div class="seek"><div class="track"><div class="buf"></div><div class="prog"></div><div class="knob"></div></div>
          <div class="bub"><b></b><span></span></div></div>
      </div><div class="hint"></div><div class="fast">2× ${svg("play", 11)}${svg("play", 11)}</div></div>`;
      const $ = (s) => this.root.querySelector(s);
      this.el = { w: $(".w"), big: $(".big"), play: $(".row .play"), t: $(".t"), d: $(".d"),
        buf: $(".buf"), prog: $(".prog"), knob: $(".knob"), track: $(".track"), seek: $(".seek"),
        cc: $(".cc"), hint: $(".hint"), fast: $(".fast"), bub: $(".bub"), bubT: $(".bub b"), bubC: $(".bub span") };
      (document.body || document.documentElement).appendChild(this.host);

      this.bind();
      this.place();
      this.render();
      this.show(true);
      this.listeners = [];
      const on = (t, ev, fn, o) => { t.addEventListener(ev, fn, o); this.listeners.push(() => t.removeEventListener(ev, fn, o)); };
      for (const ev of ["play", "pause", "ended", "ratechange", "durationchange", "progress", "loadedmetadata", "seeked", "volumechange"]) {
        on(v, ev, () => {
          if (ev === "play") active = this;
          if (ev === "pause") this.pausedAt = performance.now();
          this.render(); this.report(true);
          if (ev === "play") this.autoHide();
        });
      }
      on(v, "timeupdate", () => { this.render(); this.report(false); });
      on(window, "scroll", () => schedule(() => this.place()), { passive: true, capture: true });
      on(window, "resize", () => this.placeSoon(), { passive: true });
      // Coming back to Psi (from Home or picture in picture) the page settles its layout over a few
      // frames; placing once could leave the controls where the page was mid-change.
      on(document, "visibilitychange", () => { if (!document.hidden) this.placeSoon(); });
      on(window, "pageshow", () => this.placeSoon());
      on(this.v, "loadeddata", () => this.placeSoon());
      on(document, "fullscreenchange", () => { this.place(); this.report(true); });
      this.ro = new ResizeObserver(() => schedule(() => this.place()));
      this.ro.observe(v);
      if (!v.paused) active = this;
      this.report(true);
    }

    destroy() {
      this.listeners.forEach((f) => f()); this.ro.disconnect();
      this.host.remove();
      if (this.hadControls) this.v.setAttribute("controls", "");
      this.pipOff();
      post({ type: "gone", id: this.id });
      players.delete(this.v);
      if (active === this) active = null;
    }

    placeSoon() {
      schedule(() => this.place());
      for (const ms of [120, 350, 800]) setTimeout(() => this.v.isConnected && this.place(), ms);
    }

    place() {
      if (!this.v.isConnected) return this.destroy();
      const r = this.v.getBoundingClientRect();
      const fsEl = document.fullscreenElement;
      // Only over a video that's mostly on screen: sites like YouTube keep the real video
      // element half off the top (behind a thumbnail) until it plays, and controls there sat over the header.
      const onScreen = Math.min(r.bottom, innerHeight) - Math.max(r.top, 0);
      const hidden = r.width < MIN_W || r.height < MIN_H || onScreen < r.height * 0.5 || this.pip ||
        (fsEl && fsEl !== this.v && !fsEl.contains(this.v)) || fsEl === this.v;
      const s = this.host.style;
      s.display = hidden ? "none" : "block";
      if (hidden) return;
      // transform, not left/top, so moving with the page doesn't trigger layout.
      s.left = "0px"; s.top = "0px"; s.width = r.width + "px"; s.height = r.height + "px";
      s.transform = `translate3d(${r.left}px,${r.top}px,0)`;
      // Design units for this screen, smaller when the video is too narrow for full-size controls.
      // Psi's Compact / Regular / Large size setting scales the player with the rest of the interface.
      const u = Math.max(0.7, Math.min(Math.min(screen.width, screen.height) / 286 * (cfg.scale || 1), r.width / 300, r.height / 175));
      if (Math.abs(u - (this.u || 0)) > 0.01) { this.u = u; s.setProperty("--u", u.toFixed(3)); }
      // The app needs the box too (picture in picture starts from it): tell it when the size changes.
      const old = this.rect;
      this.rect = r;
      if (!old || Math.abs(old.width - r.width) > 1 || Math.abs(old.height - r.height) > 1) this.report(true);
    }

    // ---------- drawing ----------
    render() {
      const v = this.v, e = this.el;
      if (this.lastPaused !== v.paused) {
        this.lastPaused = v.paused;
        e.w.classList.toggle("paused", v.paused);
        const icon = v.paused ? "play" : "pause", label = v.paused ? "Play" : "Pause";
        e.big.innerHTML = svg(icon, 30); e.big.setAttribute("aria-label", label);
        e.play.innerHTML = svg(icon, 24); e.play.setAttribute("aria-label", label);
      }
      if (!this.dragging) {
        e.t.textContent = fmt(v.currentTime);
        const p = v.duration ? v.currentTime / v.duration : 0;
        e.prog.style.width = p * 100 + "%"; e.knob.style.left = p * 100 + "%";
      }
      e.d.textContent = " / " + fmt(v.duration);
      let b = 0;
      try { for (let i = 0; i < v.buffered.length; i++) if (v.buffered.start(i) <= v.currentTime) b = v.buffered.end(i); } catch (_) {}
      e.buf.style.width = (v.duration ? (b / v.duration) * 100 : 0) + "%";
      const tracks = subs(v);
      e.cc.style.display = tracks.length ? "" : "none";
      e.cc.setAttribute("aria-pressed", String(tracks.some((t) => t.mode === "showing")));
      this.drawChapters();
    }

    drawChapters() {
      const v = this.v, d = v.duration;
      const marks = d ? chapters(v).filter((c) => c.t > 0.5 && c.t < d - 0.5) : [];
      const key = marks.map((c) => c.t).join(",") + "|" + d;
      if (key === this.chapterKey) return;
      this.chapterKey = key;
      this.el.track.querySelectorAll(".tick").forEach((x) => x.remove());
      for (const c of marks) {
        const i = document.createElement("i"); i.className = "tick"; i.style.left = (c.t / d) * 100 + "%"; this.el.track.appendChild(i);
      }
    }

    /** The chapter a time falls in, for the bubble while dragging. */
    chapterTitle(t) {
      return chapters(this.v).reduce((name, c) => (c.t <= t + 0.25 ? c.title : name), "");
    }

    show(on) {
      this.el.w.classList.toggle("show", on);
      this.shown = on;
      if (on) this.autoHide();
    }
    autoHide() {
      clearTimeout(this.hideT);
      this.hideT = setTimeout(() => { if (!this.v.paused && !this.dragging) this.show(false); }, 2600);
    }
    flash(text, x) {
      const h = this.el.hint;
      h.textContent = text; h.style.left = x + "px";
      h.classList.add("on"); clearTimeout(this.flashT);
      this.flashT = setTimeout(() => h.classList.remove("on"), 550);
    }

    // ---------- input ----------
    bind() {
      const r = this.root, v = this.v;
      const click = (sel, fn) => r.querySelector(sel).addEventListener("click", (e) => { e.stopPropagation(); fn(e); this.autoHide(); });
      click(".row .play", () => (v.paused ? v.play() : v.pause()));
      click(".big", () => (v.paused ? v.play() : v.pause()));
      click(".back", () => this.seekBy(-10));
      click(".fwd", () => this.seekBy(10));
      click(".cc", () => this.toggleCaptions());
      click(".gear", () => post({ type: "openSettings", id: this.id }));
      click(".pip", () => {
        active = this;
        let sent = false;
        const go = () => { if (!sent) { sent = true; post({ type: "pip", id: this.id }); } };
        if (document.fullscreenElement) return go();
        // The tap allows real fullscreen: the page then shows only the video, the way the site
        // expects, rather than Psi's laid-over copy (which some sites, like YouTube, fight).
        // Fullscreen first, then float: a page that's already shrinking can't go fullscreen.
        post({ type: "pipPrep", id: this.id });
        this.fsForPip = true;
        globalThis.psiFloatGuard?.(true);
        setTimeout(() => { if (!this.pip) globalThis.psiFloatGuard?.(false); }, 3000);
        this.v.requestFullscreen({ navigationUI: "hide" })
          .then(() => setTimeout(go, 150))
          .catch(() => { this.fsForPip = false; go(); });
        setTimeout(go, 900);
      });
      click(".fs", () => this.fullscreen());

      // Scrubbing
      const sc = this.el.seek;
      const at = (e) => { const t = sc.querySelector(".track").getBoundingClientRect(); return Math.min(1, Math.max(0, (e.clientX - t.left) / t.width)); };
      sc.addEventListener("pointerdown", (e) => {
        e.stopPropagation(); sc.setPointerCapture(e.pointerId); this.dragging = true; sc.classList.add("drag");
        this.el.w.classList.add("dragging");
        this.drag(at(e));
      });
      sc.addEventListener("pointermove", (e) => { if (this.dragging) this.drag(at(e)); });
      const end = (e) => {
        if (!this.dragging) return;
        this.dragging = false; sc.classList.remove("drag"); this.el.w.classList.remove("dragging");
        if (v.duration) v.currentTime = at(e) * v.duration;
        this.autoHide();
      };
      sc.addEventListener("pointerup", end); sc.addEventListener("pointercancel", end);

      // Taps, double taps, hold for 2×, swipe up for fullscreen — anywhere on the video.
      const w = this.el.w;
      let down = null, holdT = 0, holding = false, lastTap = 0, tapT = 0;
      w.addEventListener("pointerdown", (e) => {
        if (e.target.closest && e.target.closest("button,.seek")) return;
        down = { x: e.clientX, y: e.clientY, t: e.timeStamp };
        holdT = setTimeout(() => {
          holding = true; this.savedRate = v.playbackRate; v.playbackRate = 2;
          this.el.fast.classList.add("on");
        }, 450);
      });
      w.addEventListener("pointermove", (e) => {
        if (!down) return;
        if (Math.hypot(e.clientX - down.x, e.clientY - down.y) > 12 && !holding) clearTimeout(holdT);
      });
      const release = (e) => {
        clearTimeout(holdT);
        if (!down) return;
        const d = down; down = null;
        if (holding) {
          holding = false; v.playbackRate = this.savedRate || 1; this.el.fast.classList.remove("on"); return;
        }
        const dy = e.clientY - d.y, dx = e.clientX - d.x;
        if (dy < -60 && Math.abs(dy) > Math.abs(dx)) { this.fullscreen(); return; }
        if (Math.hypot(dx, dy) > 12) return;
        const rect = this.host.getBoundingClientRect();
        const x = e.clientX - rect.left, third = rect.width / 3;
        const now = e.timeStamp;
        if (now - lastTap < 300 && (x < third || x > 2 * third)) {
          clearTimeout(tapT); lastTap = now;
          this.seekBy(x < third ? -10 : 10);
          this.flash(x < third ? "−10 s" : "+10 s", x < third ? third / 2 : rect.width - third / 2);
          return;
        }
        lastTap = now;
        tapT = setTimeout(() => this.show(!this.shown), 300);
      };
      w.addEventListener("pointerup", release);
      w.addEventListener("pointercancel", () => { clearTimeout(holdT); if (holding) { holding = false; v.playbackRate = this.savedRate || 1; this.el.fast.classList.remove("on"); } down = null; });
    }

    drag(p) {
      const e = this.el, v = this.v, t = p * (v.duration || 0);
      e.prog.style.width = p * 100 + "%"; e.knob.style.left = p * 100 + "%";
      e.bubT.textContent = fmt(t);
      e.bubC.textContent = this.chapterTitle(t);
      // Keep the bubble inside the bar, so its text isn't cut at either end of the video.
      const w = e.seek.clientWidth || 0, half = e.bub.offsetWidth / 2;
      e.bub.style.left = Math.min(Math.max(p * w, half), Math.max(half, w - half)) + "px";
    }

    seekBy(s) {
      const v = this.v;
      v.currentTime = Math.max(0, Math.min((v.duration || Infinity) - 0.1, v.currentTime + s));
    }

    toggleCaptions(index) {
      const tracks = subs(this.v);
      if (!tracks.length) return;
      const showing = tracks.findIndex((t) => t.mode === "showing");
      const next = index !== undefined ? index : (showing >= 0 ? -1 : 0);
      tracks.forEach((t, i) => { t.mode = i === next ? "showing" : "disabled"; });
      this.render(); this.report(true);
    }

    fullscreen() {
      active = this;
      if (document.fullscreenElement) { document.exitFullscreen().catch(() => {}); return; }
      this.v.requestFullscreen({ navigationUI: "hide" }).catch(() => {});
    }

    // Picture in picture: lay the video over the whole page (no user gesture needed),
    // so Android's floating window shows just the video. Undone when the window closes.
    pipOn() {
      const v = this.v;
      // Some sites pause the video as the window shrinks. If it was playing when it floated, keep it playing.
      const wasPlaying = !v.paused || (this.pausedAt && performance.now() - this.pausedAt < 1200);
      if (wasPlaying && !this.pip) {
        if (v.paused) v.play().catch(() => {});
        const until = performance.now() + 1500;
        const again = () => { if (this.pip && performance.now() < until) v.play().catch(() => {}); };
        v.addEventListener("pause", again);
        setTimeout(() => v.removeEventListener("pause", again), 1600);
      }
      globalThis.psiFloatGuard?.(true);
      if (document.fullscreenElement === v) { this.pip = true; this.place(); return; }
      if (this.pipSaved) return;
      const saved = { style: v.getAttribute("style"), anc: [], root: document.documentElement.getAttribute("style") };
      for (let a = v.parentElement; a && a !== document.documentElement; a = a.parentElement) {
        const cs = getComputedStyle(a);
        if (cs.transform !== "none" || cs.filter !== "none" || cs.perspective !== "none" || /paint|layout|strict|content/.test(cs.contain) || cs.willChange.includes("transform")) {
          saved.anc.push([a, a.getAttribute("style")]);
          for (const [k, val] of [["transform", "none"], ["filter", "none"], ["perspective", "none"], ["contain", "none"], ["will-change", "auto"]]) a.style.setProperty(k, val, "important");
        }
      }
      for (const [k, val] of [["position", "fixed"], ["inset", "0"], ["left", "0"], ["top", "0"], ["width", "100vw"], ["height", "100vh"],
        ["max-width", "none"], ["max-height", "none"], ["z-index", "2147483647"], ["object-fit", "contain"], ["background", "#000"], ["transform", "none"], ["margin", "0"]]) {
        v.style.setProperty(k, val, "important");
      }
      for (const [k, val] of [["border", "0"], ["padding", "0"], ["overflow", "hidden"], ["box-sizing", "border-box"]]) v.style.setProperty(k, val, "important");
      document.documentElement.style.setProperty("overflow", "hidden", "important");
      // The top layer (a popover) sits above every stacking context on the page, such as a site
      // header with its own z-index, and needs no tap, unlike real fullscreen.
      if (typeof v.showPopover === "function" && !v.hasAttribute("popover")) {
        try { v.setAttribute("popover", "manual"); v.showPopover(); saved.popover = true; }
        catch (_) { v.removeAttribute("popover"); }
      }
      this.pipSaved = saved; this.pip = true; this.place();
    }

    pipOff() {
      // Sites also react to the window growing back (YouTube pauses): keep ignoring them a moment longer.
      if (this.pip) setTimeout(() => { if (!this.pip) globalThis.psiFloatGuard?.(false); }, 1500);
      else globalThis.psiFloatGuard?.(false);
      if (this.fsForPip) {
        this.fsForPip = false;
        if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
      }
      const s = this.pipSaved;
      if (!s) { if (this.pip) { this.pip = false; this.place(); this.placeSoon(); } return; }
      if (s.popover) { try { this.v.hidePopover(); } catch (_) {} this.v.removeAttribute("popover"); }
      const restore = (el, st) => (st == null ? el.removeAttribute("style") : el.setAttribute("style", st));
      restore(this.v, s.style); s.anc.forEach(([a, st]) => restore(a, st)); restore(document.documentElement, s.root);
      this.pipSaved = null; this.pip = false; this.place(); this.placeSoon();
    }

    command(m) {
      const v = this.v;
      switch (m.cmd) {
        case "play": v.play().catch(() => {}); break;
        case "pause": v.pause(); break;
        case "toggle": v.paused ? v.play().catch(() => {}) : v.pause(); break;
        case "seekBy": this.seekBy(m.s); break;
        case "seekTo": v.currentTime = m.t; break;
        case "rate": v.playbackRate = m.r; break;
        case "hold": if (m.on) { this.savedRate = v.playbackRate; v.playbackRate = 2; } else v.playbackRate = this.savedRate || 1; break;
        case "captions": this.toggleCaptions(m.index); break;
        case "fit": v.style.setProperty("object-fit", m.fit, "important"); break;
        case "exitFullscreen":
          if (this.fill) { this.fill = false; this.pipOff(); this.report(true); }
          else if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
          break;
        // Turned sideways while playing: the video fills the screen over the page (a page can't enter real
        // fullscreen without a tap). Psi shows its fullscreen controls; turning back upright leaves it.
        case "fillOn": if (!this.fill && !document.fullscreenElement) { this.fill = true; this.pipOn(); this.report(true); } break;
        case "quality": {
          // Switch to another of the page's sources, keeping the place, speed and play state.
          const list = [...v.querySelectorAll("source")].filter((x) => x.src && (!x.type || v.canPlayType(x.type)));
          const to = list[m.i]; if (!to || to.src === v.currentSrc) break;
          const t = v.currentTime, playing = !v.paused, rate = v.playbackRate;
          v.src = to.src;
          v.addEventListener("loadedmetadata", () => { v.currentTime = t; v.playbackRate = rate; if (playing) v.play().catch(() => {}); this.report(true); }, { once: true });
          v.load();
          break;
        }
        case "pipOn": this.pipOn(); break;
        case "pipOff": this.pipOff(); break;
        case "show": this.show(true); break;
      }
    }

    // ---------- state to the app (throttled while playing) ----------
    report(now) {
      const t = performance.now();
      if (!now && t - (this.lastReport || 0) < 500) return;
      this.lastReport = t;
      const v = this.v, r = this.rect || v.getBoundingClientRect();
      post({
        type: "video", id: this.id, active: active === this,
        playing: !v.paused && !v.ended, t: v.currentTime, d: isFinite(v.duration) ? v.duration : 0, rate: v.playbackRate,
        muted: v.muted, w: v.videoWidth, h: v.videoHeight,
        fullscreen: document.fullscreenElement === v || !!this.fill,
        rect: [r.left, r.top, r.width, r.height], dpr: devicePixelRatio, topFrame: window.top === window, frameUrl: location.href,
        tracks: subs(v).map((tr) => ({ label: tr.label || tr.language || "Track", showing: tr.mode === "showing" })),
        sources: [],
        chapters: chapters(v),
        qualities: qualities(v),
      });
    }
  }

  // Start last, so every definition above exists even when the page is already loaded.
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", start, { once: true });
  else start();
})();
