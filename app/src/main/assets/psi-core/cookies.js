"use strict";
// Cookie banners: answers them the way you chose in Settings → Privacy → Cookie banners.
//   "reject": the banner's own "reject all" / "essential only" button (non-essential cookies refused)
//   "accept": its "accept all" button
//   "off":    leave banners alone
// Private tabs never accept: "accept" means "reject" there.
//
// It uses the consent tools' own buttons and functions (OneTrust, Cookiebot, Didomi…), so the site records
// a real choice and the banner doesn't come back. A careful fallback handles simple banners: only buttons
// inside something that is clearly a cookie notice, with an exact "reject"/"accept" label.
(() => {
  const win = window.wrappedJSObject;
  const t0 = Date.now();
  let mode = null, done = false;

  // Known consent tools: [their script's API (page function) or button selectors] for each answer.
  const TOOLS = [
    { name: "OneTrust", reject: ["#onetrust-reject-all-handler", ".ot-pc-refuse-all-handler"], accept: ["#onetrust-accept-btn-handler"],
      api: (w, r) => w.OneTrust && (r ? w.OneTrust.RejectAll() : w.OneTrust.AllowAll(), true) },
    { name: "Cookiebot", reject: ["#CybotCookiebotDialogBodyButtonDecline", "#CybotCookiebotDialogBodyLevelButtonLevelOptinDeclineAll"],
      accept: ["#CybotCookiebotDialogBodyLevelButtonLevelOptinAllowAll", "#CybotCookiebotDialogBodyButtonAccept"],
      api: (w, r) => w.Cookiebot && w.Cookiebot.dialog && (r ? w.Cookiebot.decline() : w.Cookiebot.submitCustomConsent(true, true, true), true) },
    { name: "Didomi", reject: ["#didomi-notice-disagree-button"], accept: ["#didomi-notice-agree-button"],
      api: (w, r) => w.Didomi && w.Didomi.notice && w.Didomi.notice.isVisible() && (r ? w.Didomi.setUserDisagreeToAll() : w.Didomi.setUserAgreeToAll(), true) },
    { name: "Usercentrics", reject: [], accept: [],
      api: (w, r) => w.UC_UI && w.UC_UI.isInitialized && w.UC_UI.isInitialized() && (r ? w.UC_UI.denyAllConsents() : w.UC_UI.acceptAllConsents()).then(() => w.UC_UI.closeCMP()) && true },
    { name: "TrustArc", reject: ["#truste-consent-required"], accept: ["#truste-consent-button"] },
    { name: "Quantcast", reject: [".qc-cmp2-summary-buttons button[mode=secondary]", ".qc-cmp2-buttons-desktop button[mode=secondary]"],
      accept: [".qc-cmp2-summary-buttons button[mode=primary]"], label: true },
    { name: "Google Funding Choices", reject: [".fc-cta-do-not-consent"], accept: [".fc-cta-consent"] },
    { name: "CookieYes", reject: [".cky-btn-reject"], accept: [".cky-btn-accept"] },
    { name: "Complianz", reject: [".cmplz-btn.cmplz-deny"], accept: [".cmplz-btn.cmplz-accept"] },
    { name: "Osano", reject: [".osano-cm-denyAll", ".osano-cm-button--type_deny"], accept: [".osano-cm-accept-all", ".osano-cm-button--type_accept"] },
    { name: "Iubenda", reject: [".iubenda-cs-reject-btn"], accept: [".iubenda-cs-accept-btn"] },
    { name: "Klaro", reject: [".cm-btn-decline", ".cn-decline"], accept: [".cm-btn-accept-all", ".cm-btn-success"] },
    { name: "Termly", reject: ["[data-tid=banner-decline]"], accept: ["[data-tid=banner-accept]"] },
    { name: "CookieFirst", reject: ["[data-cookiefirst-action=reject]"], accept: ["[data-cookiefirst-action=accept]"] },
    { name: "Borlabs", reject: ["._brlbs-refuse-btn a", "._brlbs-refuse-btn"], accept: ["._brlbs-btn-accept-all"] },
    { name: "Cookie Notice", reject: ["#cn-refuse-cookie"], accept: ["#cn-accept-cookie"] },
    { name: "Axeptio", reject: ["#axeptio_btn_dismiss"], accept: ["#axeptio_btn_acceptAll"] },
    { name: "Ketch", reject: ["#ketch-banner-button-secondary"], accept: ["#ketch-banner-button-primary"] },
    { name: "consentmanager", reject: [".cmpboxbtnno"], accept: [".cmpboxbtnyes"] },
    { name: "Civic", reject: ["#ccc-reject-settings"], accept: ["#ccc-recommended-settings"] },
  ];

  // The fallback and frame-based tools (Sourcepoint, Google's consent page): exact button labels.
  const REJECT = /^(reject( all)?( cookies)?|decline( all)?( cookies)?|refuse( all)?|deny( all)?|necessary( cookies)? only|only (strictly )?necessary( cookies)?|use necessary cookies only|essential( cookies)? only|only essential( cookies)?|accept (only )?(necessary|essential)( cookies)?( only)?|continue without (accepting|agreeing)|i do not accept|do not accept|tout refuser|alle ablehnen|ablehnen|rechazar todo|rifiuta tutto)$/i;
  const ACCEPT = /^(accept( all)?( cookies)?|allow( all)?( cookies)?|agree( to all)?|i agree|i accept|ok(ay)?|got it|yes,? i('m| am) happy|tout accepter|alle akzeptieren|akzeptieren|aceptar todo|accetta tutto)$/i;
  const NOTICE = /cookie|consent|gdpr|privacy|cmp|sp_message|fc-consent|truste|banner/i;

  const visible = (el) => {
    if (!el || !el.isConnected) return false;
    const r = el.getBoundingClientRect();
    if (r.width < 4 || r.height < 4) return false;
    const cs = getComputedStyle(el);
    return cs.visibility !== "hidden" && cs.display !== "none" && cs.opacity !== "0";
  };
  const label = (el) => (el.innerText || el.value || el.getAttribute("aria-label") || el.title || "").replace(/\s+/g, " ").trim();

  function clickFirst(selectors) {
    for (const s of selectors) {
      for (const el of document.querySelectorAll(s)) if (visible(el)) { el.click(); return true; }
    }
    return false;
  }

  // Inside something that is clearly a cookie/consent notice (by id/class/aria, or the whole consent frame).
  function inNotice(el) {
    if (window.top !== window && /consent|cmp|sp_message|privacy-mgmt|cookie/i.test(location.href)) return true;
    for (let a = el; a && a !== document.body; a = a.parentElement) {
      const id = (a.id || "") + " " + (typeof a.className === "string" ? a.className : "") + " " + (a.getAttribute("aria-label") || "");
      if (NOTICE.test(id)) return true;
      const cs = getComputedStyle(a);
      if ((cs.position === "fixed" || cs.position === "sticky") && NOTICE.test(a.innerText.slice(0, 600))) return true;
    }
    return false;
  }

  function fallback(reject) {
    const want = reject ? REJECT : ACCEPT;
    const consentPage = /^consent\.(google|youtube)\./.test(location.hostname);
    for (const el of document.querySelectorAll("button, [role=button], a[role=button], input[type=button], input[type=submit]")) {
      const text = label(el);
      if (!text || text.length > 48 || !want.test(text) || !visible(el)) continue;
      if (consentPage || inNotice(el)) { el.click(); return true; }
    }
    return false;
  }

  function attempt() {
    if (done || !mode || mode === "off") return;
    const reject = mode === "reject";
    for (const tool of TOOLS) {
      try {
        if (tool.api && tool.api(win, reject)) return finish(tool.name);
      } catch (_) {}
      if (clickFirst(reject ? tool.reject : tool.accept)) return finish(tool.name);
    }
    if (fallback(reject)) finish("label");
  }

  function finish(by) {
    done = true;
    observer?.disconnect();
    try { browser.runtime.sendMessage({ type: "cookieBanner", how: mode, by, host: location.hostname }).catch(() => {}); } catch (_) {}
  }

  // Banners appear late (after consent scripts load): watch for 20 seconds, checking at most every 400 ms.
  let observer = null, pending = false;
  const schedule = () => {
    if (done || pending || Date.now() - t0 > 20000) { if (Date.now() - t0 > 20000) observer?.disconnect(); return; }
    pending = true;
    setTimeout(() => { pending = false; attempt(); }, 400);
  };

  Promise.all([
    browser.storage.local.get("cookieMode").then((s) => (s && s.cookieMode) || "reject", () => "reject"),
    browser.runtime.sendMessage({ type: "isPrivate" }).catch(() => true),
  ]).then(([m, isPrivate]) => {
    mode = m === "accept" && isPrivate ? "reject" : m;
    if (mode === "off") return;
    const start = () => {
      observer = new MutationObserver(schedule);
      observer.observe(document.documentElement, { childList: true, subtree: true });
      schedule();
      setTimeout(attempt, 1500); setTimeout(attempt, 4000);
    };
    if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", start, { once: true }); else start();
  });
})();
