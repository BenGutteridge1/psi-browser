"use strict";
// 1. Keep-visible: while a video or audio element in this frame is playing with sound,
//    the page is told it is still visible, so sites that pause on visibilitychange keep
//    playing with the screen off or Psi in the background. When nothing is playing,
//    the real visibility passes straight through.
(() => {
  const win = window.wrappedJSObject;

  // ---------- private-tab guard ----------
  // Private tabs lose WebRTC (its UDP traffic bypasses the Tor proxy and can reveal your address) and
  // service workers (their requests aren't tied to a tab, so they can't be routed through Tor).
  // Whether this tab is private is only known asynchronously, so until the answer arrives both are
  // blocked; in normal tabs they work as usual a few milliseconds later. Blocking is the safe failure.
  let privacy = "pending"; // "pending" | "private" | "normal"
  const decided = browser.runtime.sendMessage({ type: "isPrivate" })
    .then((p) => { privacy = p ? "private" : "normal"; }, () => { privacy = "private"; });
  const blockedError = (what) => new win.DOMException(what + " is off in private tabs", "SecurityError");
  // Human checks (Cloudflare and others) look for built-in functions that have been replaced. Once a tab
  // is known to be normal, every guard below puts the browser's own function back, so normal pages see
  // an untouched browser. Only private tabs keep them.
  const restores = [];
  decided.then(() => { if (privacy === "normal") restores.forEach((f) => { try { f(); } catch (_) {} }); });
  for (const name of ["RTCPeerConnection", "webkitRTCPeerConnection", "mozRTCPeerConnection"]) {
    const Real = win[name];
    if (typeof Real !== "function") continue;
    const realDesc = Object.getOwnPropertyDescriptor(win, name);
    // Arguments are passed one by one: an array made here would belong to Psi's sandbox, which the page can't read.
    const Guard = exportFunction(function (config, constraints) {
      if (privacy === "private") throw blockedError("WebRTC");
      // Pre-gathering (iceCandidatePoolSize) starts network traffic straight away, so it waits for the answer.
      if (privacy === "pending" && config && config.iceCandidatePoolSize > 0) throw blockedError("WebRTC");
      const pc = arguments.length > 1 ? new Real(config, constraints) : arguments.length ? new Real(config) : new Real();
      if (privacy === "pending") {
        // Nothing reaches the network until a description is set, so that step waits for the answer:
        // normal tabs carry on as usual; private tabs get the connection closed before anything is sent.
        for (const m of ["setLocalDescription", "setRemoteDescription"]) {
          const real = pc[m];
          Object.defineProperty(pc, m, { configurable: true, writable: true, value: exportFunction(function (desc) {
            const n = arguments.length;
            return new win.Promise(exportFunction((resolve, reject) => {
              decided.then(() => {
                if (privacy !== "normal") { try { pc.close(); } catch (_) {} reject(blockedError("WebRTC")); }
                else (n ? real.call(pc, desc) : real.call(pc)).then(resolve, reject);
              });
            }, win));
          }, win) });
        }
      }
      return pc;
    }, win);
    try {
      Guard.prototype = Real.prototype; // instanceof keeps working in normal tabs
      Object.defineProperty(win, name, { value: Guard, writable: true, configurable: true });
      const installed = win[name]; // the page's view of it, to tell later whether the page replaced it
      if (realDesc) restores.push(() => { if (win[name] === installed) Object.defineProperty(win, name, realDesc); });
    } catch (_) {}
  }
  try {
    const proto = win.ServiceWorkerContainer && win.ServiceWorkerContainer.prototype;
    const realRegister = proto && proto.register;
    if (realRegister) {
      const realDesc = Object.getOwnPropertyDescriptor(proto, "register");
      Object.defineProperty(proto, "register", {
        configurable: true, writable: true,
        value: exportFunction(function (scriptURL, options) {
          const container = this, n = arguments.length;
          return new win.Promise(exportFunction((resolve, reject) => {
            decided.then(() => {
              if (privacy !== "normal") reject(blockedError("Service workers"));
              else (n > 1 ? realRegister.call(container, scriptURL, options) : realRegister.call(container, scriptURL)).then(resolve, reject);
            });
          }, win));
        }, win),
      });
      const ours = proto.register;
      restores.push(() => { if (proto.register === ours) Object.defineProperty(proto, "register", realDesc); });
    }
  } catch (_) {}
  const docProto = win.Document.prototype;
  const realState = Object.getOwnPropertyDescriptor(docProto, "visibilityState").get;
  const realHidden = Object.getOwnPropertyDescriptor(docProto, "hidden").get;
  const realStateDesc = Object.getOwnPropertyDescriptor(docProto, "visibilityState");
  const realHiddenDesc = Object.getOwnPropertyDescriptor(docProto, "hidden");
  let keepVisible = false;
  // Installed only while sound plays, and taken off again after, so pages normally see the browser's own.
  const spoofVisibility = (on) => {
    try {
      if (on) {
        Object.defineProperty(docProto, "visibilityState", {
          configurable: true, enumerable: true,
          get: exportFunction(function () { return keepVisible ? "visible" : realState.call(this); }, win)
        });
        Object.defineProperty(docProto, "hidden", {
          configurable: true, enumerable: true,
          get: exportFunction(function () { return keepVisible ? false : realHidden.call(this); }, win)
        });
      } else {
        Object.defineProperty(docProto, "visibilityState", realStateDesc);
        Object.defineProperty(docProto, "hidden", realHiddenDesc);
      }
    } catch (_) {}
  };
  // Registered at document_start, so this capture listener runs before any of the page's.
  window.addEventListener("visibilitychange", (e) => {
    if (keepVisible && realHidden.call(win.document)) e.stopImmediatePropagation();
  }, true);

  // While a video floats, the floating window's buttons are the controls. Some sites (YouTube) react
  // to the window shrinking by leaving fullscreen and pausing; their own calls are ignored until it
  // stops floating. Psi's buttons use the real methods (this script's view isn't wrapped).
  // Installed only while floating (player.js calls psiFloatGuard), then the originals go back.
  const mediaProto = win.HTMLMediaElement.prototype;
  const floatReal = [[mediaProto, "pause"], [docProto, "exitFullscreen"], [docProto, "mozCancelFullScreen"]]
    .map(([o, name]) => [o, name, Object.getOwnPropertyDescriptor(o, name)])
    .filter(([, , d]) => d && typeof d.value === "function");
  let floatGuarded = false;
  globalThis.psiFloatGuard = (on) => {
    on = !!on;
    if (on === floatGuarded) return;
    floatGuarded = on;
    for (const [o, name, d] of floatReal) {
      try {
        if (on) exportFunction(function () { return name === "exitFullscreen" ? win.Promise.resolve() : undefined; }, o, { defineAs: name });
        else Object.defineProperty(o, name, d);
      } catch (_) {}
    }
  };

  const audiblePlaying = () => Array.from(document.querySelectorAll("video, audio"))
    .some((m) => !m.paused && !m.ended && !m.muted && m.volume > 0 && m.readyState > 2);
  const update = () => {
    // "Keep playing with the screen off" can be turned off in video settings (player.js sets this).
    const next = audiblePlaying() && globalThis.psiConfig?.keepVisible !== false;
    if (next !== keepVisible) {
      keepVisible = next;
      spoofVisibility(next);
      send({ type: "keepVisible", on: next, url: location.href });
    }
  };
  for (const ev of ["playing", "pause", "ended", "volumechange", "emptied"]) {
    document.addEventListener(ev, update, true);
  }

  function send(m) { browser.runtime.sendMessage(m).catch(() => {}); }

})();
