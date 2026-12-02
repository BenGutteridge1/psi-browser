/* Psi: a browser.windows API for GeckoView.
 *
 * GeckoView has no windows API, but extensions written for desktop Firefox (Bitwarden among them) look up
 * "the current tab" through it, and fail without it. In GeckoView every tab is its own window, so this maps
 * the API onto GeckoView's own window tracker: the current window is the tab on screen, and creating a
 * window opens a tab (the app decides where to show it). */

"use strict";

// GeckoViewTabBridge and mobileWindowTracker are defined by GeckoView's ext-tabs.js, which shares this scope.

this.windows = class extends ExtensionAPIPersistent {
  PERSISTENT_EVENTS = {
    onFocusChanged({ fire, context }) {
      const listener = (eventName, event) => {
        if (event.isPrivate && !context.privateBrowsingAllowed) {
          return;
        }
        fire.async(event.windowId);
      };
      mobileWindowTracker.on("tab-activated", listener);
      return {
        unregister() {
          mobileWindowTracker.off("tab-activated", listener);
        },
        convert(_fire, _context) {
          fire = _fire;
          context = _context;
        },
      };
    },
  };

  getAPI(context) {
    const { extension } = context;
    const { windowManager } = extension;
    const module = "windows";
    const extensionApi = this;

    const wrap = window => {
      const w = window && windowManager.getWrapper(window);
      if (!w) {
        throw new ExtensionError("No window");
      }
      return w;
    };
    const byId = windowId => {
      const w = windowManager.get(windowId, context);
      if (!w) {
        throw new ExtensionError(`Invalid window ID: ${windowId}`);
      }
      return w;
    };
    const noEvent = name =>
      new EventManager({ context, name, register: () => () => {} }).api();

    return {
      windows: {
        onCreated: noEvent("windows.onCreated"),
        onRemoved: noEvent("windows.onRemoved"),
        onFocusChanged: new EventManager({
          context,
          module,
          event: "onFocusChanged",
          extensionApi,
        }).api(),

        get(windowId, getInfo) {
          return byId(windowId).convert(getInfo);
        },

        getCurrent(getInfo) {
          return wrap(windowTracker.getCurrentWindow(context)).convert(getInfo);
        },

        getLastFocused(getInfo) {
          return wrap(windowTracker.topWindow).convert(getInfo);
        },

        getAll(getInfo) {
          const types = getInfo && getInfo.windowTypes;
          return Array.from(windowManager.getAll(context), w =>
            w.convert(getInfo)
          ).filter(w => !types || types.includes(w.type));
        },

        async create(createData = {}) {
          let url = createData.url;
          if (Array.isArray(url)) {
            url = url[0];
          }
          if (url != null) {
            url = context.uri.resolve(url);
            if (
              !ExtensionUtils.isExtensionUrl(url) &&
              !context.checkLoadURL(url, { dontReportErrors: true })
            ) {
              throw new ExtensionError(`Illegal URL: ${url}`);
            }
          }
          url ??= "about:blank";
          const nativeTab = await GeckoViewTabBridge.createNewTab({
            extensionId: extension.id,
            createProperties: { active: true, url },
          });
          const { browser } = nativeTab;
          browser.fixupAndLoadURIString(url, {
            loadFlags: Ci.nsIWebNavigation.LOAD_FLAGS_NONE,
            triggeringPrincipal: ExtensionUtils.isExtensionUrl(url)
              ? extension.principal
              : Services.scriptSecurityManager.createNullPrincipal({}),
          });
          const newWindow = browser.documentGlobal;
          mobileWindowTracker.setTabActive(newWindow, true);
          return wrap(newWindow).convert({ populate: true });
        },

        // Size, position and state don't apply on a phone; focusing a window makes its tab current.
        update(windowId, updateInfo) {
          const w = byId(windowId);
          if (updateInfo && updateInfo.focused) {
            mobileWindowTracker.setTabActive(w.window, true);
          }
          return w.convert();
        },

        async remove(windowId) {
          const w = byId(windowId);
          await GeckoViewTabBridge.closeTab({
            window: w.window,
            extensionId: extension.id,
          });
        },
      },
    };
  }
};
