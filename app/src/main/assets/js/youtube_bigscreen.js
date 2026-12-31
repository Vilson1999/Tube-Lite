(function(){
  window.__stLandscapeMode = __INIT_LANDSCAPE__;
  if (window.__stBigScreenInstalled) {
    if (window.__stSyncBigScreen) window.__stSyncBigScreen();
    return;
  }
  window.__stBigScreenInstalled = true;

  var isYT = /(^|\.)youtube\.com$/i.test(location.hostname);
  if (!isYT) return;

  var STYLE_ID = 'st-big-screen-css';
  var resizeTimer = null;
  var delayedTimer = null;

  var isDispatchingOrientation = false;
  var currentSpoofedLandscape = null;
  var origOrientationDesc = null;
  var origScreenOrientation = null;
  var origScreenOrientationDesc = null;
  var origScreenDims = null;
  var origMatchMedia = null;
  var spoofedMqlEntries = [];
  var fakeScreenOrientationListeners = {};
  var fakeScreenOrientation = null;

  function captureOriginalOrientationApis() {
    if (origScreenDims) return;
    try { origOrientationDesc = Object.getOwnPropertyDescriptor(window, 'orientation') || null; } catch (e) {}
    try {
      origScreenOrientation = (window.screen && window.screen.orientation) ? window.screen.orientation : null;
      origScreenOrientationDesc = window.screen ? (Object.getOwnPropertyDescriptor(window.screen, 'orientation') || null) : null;
    } catch (e) {}
    var sw = (window.screen && typeof window.screen.width === 'number') ? window.screen.width : 360;
    var sh = (window.screen && typeof window.screen.height === 'number') ? window.screen.height : 800;
    var aw = (window.screen && typeof window.screen.availWidth === 'number') ? window.screen.availWidth : sw;
    var ah = (window.screen && typeof window.screen.availHeight === 'number') ? window.screen.availHeight : sh;
    origScreenDims = {
      width: sw,
      height: sh,
      availWidth: aw,
      availHeight: ah,
      widthDesc: null,
      heightDesc: null,
      availWidthDesc: null,
      availHeightDesc: null,
    };
    try { origScreenDims.widthDesc = Object.getOwnPropertyDescriptor(window.screen, 'width') || null; } catch (e) {}
    try { origScreenDims.heightDesc = Object.getOwnPropertyDescriptor(window.screen, 'height') || null; } catch (e) {}
    try { origScreenDims.availWidthDesc = Object.getOwnPropertyDescriptor(window.screen, 'availWidth') || null; } catch (e) {}
    try { origScreenDims.availHeightDesc = Object.getOwnPropertyDescriptor(window.screen, 'availHeight') || null; } catch (e) {}
    try { origMatchMedia = (typeof window.matchMedia === 'function') ? window.matchMedia.bind(window) : null; } catch (e) {}
  }

  function makeFakeOrientationEvent(type) {
    try { return new Event(type); } catch (e) { return { type: type }; }
  }

  function dispatchFakeScreenOrientationChange() {
    var ev = makeFakeOrientationEvent('change');
    if (fakeScreenOrientation && typeof fakeScreenOrientation.onchange === 'function') {
      try { fakeScreenOrientation.onchange(ev); } catch (e) {}
    }
    var list = fakeScreenOrientationListeners['change'];
    if (list && list.length) {
      for (var i = 0; i < list.length; i++) {
        try { list[i].call(fakeScreenOrientation, ev); } catch (e) {}
      }
    }
  }

  function ensureFakeScreenOrientation() {
    if (fakeScreenOrientation) return fakeScreenOrientation;
    fakeScreenOrientation = {
      type: 'landscape-primary',
      angle: 90,
      onchange: null,
      lock: function() { return Promise.resolve(); },
      unlock: function() {},
      addEventListener: function(type, fn) {
        if (!type || typeof fn !== 'function') return;
        if (!fakeScreenOrientationListeners[type]) fakeScreenOrientationListeners[type] = [];
        if (fakeScreenOrientationListeners[type].indexOf(fn) === -1) {
          fakeScreenOrientationListeners[type].push(fn);
        }
      },
      removeEventListener: function(type, fn) {
        var list = fakeScreenOrientationListeners[type];
        if (!list) return;
        var idx = list.indexOf(fn);
        if (idx !== -1) list.splice(idx, 1);
      },
      dispatchEvent: function(ev) {
        if (!ev || !ev.type) return true;
        if (ev.type === 'change' && typeof fakeScreenOrientation.onchange === 'function') {
          try { fakeScreenOrientation.onchange(ev); } catch (e) {}
        }
        var list = fakeScreenOrientationListeners[ev.type];
        if (list) {
          for (var i = 0; i < list.length; i++) {
            try { list[i].call(fakeScreenOrientation, ev); } catch (e) {}
          }
        }
        return true;
      },
    };
    return fakeScreenOrientation;
  }

  function computeSpoofedOrientationMatch(query, landscape) {
    if (!query || typeof query !== 'string') return null;
    var q = query.toLowerCase();
    var hasLand = /orientation\s*:\s*landscape/.test(q);
    var hasPort = /orientation\s*:\s*portrait/.test(q);
    if (hasLand && !hasPort) return !!landscape;
    if (hasPort && !hasLand) return !landscape;
    return null;
  }

  function installSpoofedMatchMedia() {
    if (!origMatchMedia) return;
    window.matchMedia = function(query) {
      var realMql = origMatchMedia(query);
      var initialOverride = computeSpoofedOrientationMatch(query, isLandscapeRequested());
      if (initialOverride === null) return realMql;

      var entry = {
        query: query,
        lastMatches: initialOverride,
        listeners: [],
        legacyListeners: [],
        onchange: null,
      };
      spoofedMqlEntries.push(entry);
      if (spoofedMqlEntries.length > 64) spoofedMqlEntries.shift();

      var proxyMql = {
        get matches() {
          var ov = computeSpoofedOrientationMatch(query, currentSpoofedLandscape === true);
          return ov === null ? (realMql ? realMql.matches : false) : ov;
        },
        get media() { return (realMql && realMql.media) ? realMql.media : String(query); },
        get onchange() { return entry.onchange; },
        set onchange(fn) { entry.onchange = (typeof fn === 'function') ? fn : null; },
        addEventListener: function(type, fn) {
          if (type === 'change' && typeof fn === 'function' && entry.listeners.indexOf(fn) === -1) {
            entry.listeners.push(fn);
          }
        },
        removeEventListener: function(type, fn) {
          if (type !== 'change') return;
          var idx = entry.listeners.indexOf(fn);
          if (idx !== -1) entry.listeners.splice(idx, 1);
        },
        addListener: function(fn) {
          if (typeof fn === 'function' && entry.legacyListeners.indexOf(fn) === -1) {
            entry.legacyListeners.push(fn);
          }
        },
        removeListener: function(fn) {
          var idx = entry.legacyListeners.indexOf(fn);
          if (idx !== -1) entry.legacyListeners.splice(idx, 1);
        },
        dispatchEvent: function() { return true; },
      };
      entry.mql = proxyMql;
      return proxyMql;
    };
  }

  function notifySpoofedMatchMedia(landscape) {
    for (var i = 0; i < spoofedMqlEntries.length; i++) {
      var entry = spoofedMqlEntries[i];
      var nextMatches = computeSpoofedOrientationMatch(entry.query, landscape);
      if (nextMatches === null || nextMatches === entry.lastMatches) continue;
      entry.lastMatches = nextMatches;
      var ev = { matches: nextMatches, media: entry.query, type: 'change' };
      if (typeof entry.onchange === 'function') {
        try { entry.onchange(ev); } catch (e) {}
      }
      for (var li = 0; li < entry.listeners.length; li++) {
        try { entry.listeners[li].call(entry.mql, ev); } catch (e) {}
      }
      for (var gi = 0; gi < entry.legacyListeners.length; gi++) {
        try { entry.legacyListeners[gi].call(entry.mql, ev); } catch (e) {}
      }
    }
  }

  function restoreDescriptor(target, prop, savedDesc) {
    if (!target) return;
    try {
      if (savedDesc) Object.defineProperty(target, prop, savedDesc);
      else delete target[prop];
    } catch (e) {}
  }

  function fireOrientationEvents(landscape) {
    isDispatchingOrientation = true;
    try {
      notifySpoofedMatchMedia(landscape);
      if (landscape) {
        dispatchFakeScreenOrientationChange();
      } else if (origScreenOrientation && typeof origScreenOrientation.dispatchEvent === 'function') {
        try { origScreenOrientation.dispatchEvent(makeFakeOrientationEvent('change')); } catch (e) {}
      }
      try { window.dispatchEvent(makeFakeOrientationEvent('orientationchange')); } catch (e) {}
      try { window.dispatchEvent(makeFakeOrientationEvent('resize')); } catch (e) {}
    } finally {
      isDispatchingOrientation = false;
    }
  }

  function isShortsPlayerPage() {
    return (location.pathname || '').indexOf('/shorts') === 0;
  }

  function isLandscapeRequested() {
    return window.__stLandscapeMode === true;
  }

  function applySpoofedOrientation(wantLandscape) {
    var root = document.documentElement;
    if (root) {
      var modeAttr = wantLandscape ? 'landscape' : 'portrait';
      if (root.getAttribute('data-st-device-mode') !== modeAttr) {
        root.setAttribute('data-st-device-mode', modeAttr);
      }
    }
    if (currentSpoofedLandscape === wantLandscape) return;
    captureOriginalOrientationApis();
    currentSpoofedLandscape = wantLandscape;

    if (wantLandscape) {
      var landW = Math.max(origScreenDims.width, origScreenDims.height);
      var landH = Math.min(origScreenDims.width, origScreenDims.height);
      var availW = Math.max(origScreenDims.availWidth, origScreenDims.availHeight);
      var availH = Math.min(origScreenDims.availWidth, origScreenDims.availHeight);
      try {
        Object.defineProperty(window, 'orientation', {
          configurable: true,
          enumerable: true,
          get: function() { return 90; },
        });
      } catch (e) {}
      try {
        if (window.screen) {
          Object.defineProperty(window.screen, 'orientation', {
            configurable: true,
            enumerable: true,
            get: function() { return ensureFakeScreenOrientation(); },
          });
          Object.defineProperty(window.screen, 'width', {
            configurable: true,
            enumerable: true,
            get: function() { return landW; },
          });
          Object.defineProperty(window.screen, 'height', {
            configurable: true,
            enumerable: true,
            get: function() { return landH; },
          });
          Object.defineProperty(window.screen, 'availWidth', {
            configurable: true,
            enumerable: true,
            get: function() { return availW; },
          });
          Object.defineProperty(window.screen, 'availHeight', {
            configurable: true,
            enumerable: true,
            get: function() { return availH; },
          });
        }
      } catch (e) {}
      installSpoofedMatchMedia();
      fireOrientationEvents(true);
    } else {
      restoreDescriptor(window, 'orientation', origOrientationDesc);
      if (window.screen) {
        restoreDescriptor(window.screen, 'orientation', origScreenOrientationDesc);
        restoreDescriptor(window.screen, 'width', origScreenDims.widthDesc);
        restoreDescriptor(window.screen, 'height', origScreenDims.heightDesc);
        restoreDescriptor(window.screen, 'availWidth', origScreenDims.availWidthDesc);
        restoreDescriptor(window.screen, 'availHeight', origScreenDims.availHeightDesc);
      }
      if (origMatchMedia) {
        try { window.matchMedia = origMatchMedia; } catch (e) {}
      }
      fireOrientationEvents(false);
    }
  }

  function isWatchPage() {
    var p = location.pathname || '';
    return p === '/watch' || p === '/watch/' || p.indexOf('/live/') === 0;
  }

  function ensureStyles() {
    if (document.getElementById(STYLE_ID)) return;
    var s = document.createElement('style');
    s.id = STYLE_ID;
    s.textContent = [
      'html[data-st-single-poster="1"],html[data-st-single-poster="1"] body,html[data-st-single-poster="1"] ytm-app{max-width:100% !important;overflow-x:hidden !important;overflow-x:clip !important;}',
      'html[data-st-single-poster="1"] [data-st-single-list="1"],',
      'html[data-st-single-poster="1"] ytm-rich-grid-renderer #contents,',
      'html[data-st-single-poster="1"] ytm-rich-grid-renderer .rich-grid-contents,',
      'html[data-st-single-poster="1"] ytm-rich-grid-renderer > lazy-list,',
      'html[data-st-single-poster="1"] ytm-item-section-renderer > lazy-list,',
      'html[data-st-single-poster="1"] ytm-item-section-renderer > #contents,',
      'html[data-st-single-poster="1"] ytm-watch-next-secondary-results-renderer > lazy-list,',
      'html[data-st-single-poster="1"] ytm-watch-next-secondary-results-renderer #contents {',
      '  display:flex !important;flex-direction:column !important;flex-wrap:nowrap !important;',
      '  grid-template-columns:minmax(0,1fr) !important;align-items:stretch !important;',
      '  gap:0 !important;padding:0 !important;width:100% !important;max-width:100% !important;min-width:0 !important;box-sizing:border-box !important;',
      '}',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"],',
      'html[data-st-single-poster="1"] ytm-rich-item-renderer:not([is-slim-media]),',
      'html[data-st-single-poster="1"] ytm-video-with-context-renderer,',
      'html[data-st-single-poster="1"] ytm-compact-video-renderer,',
      'html[data-st-single-poster="1"] ytm-compact-radio-renderer,',
      'html[data-st-single-poster="1"] ytm-compact-playlist-renderer,',
      'html[data-st-single-poster="1"] ytm-radio-renderer,',
      'html[data-st-single-poster="1"] ytm-playlist-renderer {',
      '  display:flex !important;flex-direction:column !important;grid-column:1 / -1 !important;flex:0 0 auto !important;position:relative !important;z-index:0 !important;isolation:isolate !important;',
      '  width:100% !important;min-width:0 !important;max-width:100% !important;height:auto !important;min-height:0 !important;max-height:none !important;',
      '  margin:0 0 14px 0 !important;padding:0 !important;box-sizing:border-box !important;',
      '}',
      'html[data-st-single-poster="1"] [data-st-shorts-shelf="1"] [data-st-poster-card="1"],html[data-st-single-poster="1"] [data-st-shorts-row="1"] > *{margin:0 !important;}',
      'html[data-st-single-poster="1"] [data-st-poster-stack="1"],',
      'html[data-st-single-poster="1"] ytm-compact-video-renderer .compact-media-item,',
      'html[data-st-single-poster="1"] ytm-compact-video-renderer > a,',
      'html[data-st-single-poster="1"] ytm-compact-video-renderer ytm-media-item,',
      'html[data-st-single-poster="1"] ytm-compact-radio-renderer .compact-media-item,',
      'html[data-st-single-poster="1"] ytm-compact-playlist-renderer .compact-media-item,',
      'html[data-st-single-poster="1"] ytm-compact-radio-renderer > a,',
      'html[data-st-single-poster="1"] ytm-compact-playlist-renderer > a,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .yt-lockup-view-model-wiz--horizontal,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .yt-lockup-view-model--horizontal,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .ytLockupViewModelHorizontal {',
      '  display:flex !important;flex-direction:column !important;align-items:stretch !important;width:100% !important;max-width:100% !important;min-width:0 !important;height:auto !important;gap:0 !important;margin:0 !important;padding:0 !important;box-sizing:border-box !important;',
      '}',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] ytm-media-item{display:block !important;position:relative !important;width:100% !important;min-width:0 !important;max-width:100% !important;height:auto !important;margin:0 !important;padding:0 !important;box-sizing:border-box !important;}',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .media-item-thumbnail-container,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .compact-media-item-image,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] ytm-thumbnail-cover,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] yt-thumbnail-view-model,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .yt-lockup-view-model-wiz__content-image,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .yt-lockup-view-model__content-image,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .ytLockupViewModelContentImage,',
      'html[data-st-single-poster="1"] [data-st-poster-thumb="1"],',
      'html[data-st-single-poster="1"] ytm-video-with-context-renderer .media-item-thumbnail-container,',
      'html[data-st-single-poster="1"] ytm-compact-video-renderer .compact-media-item-image,',
      'html[data-st-single-poster="1"] ytm-compact-video-renderer .media-item-thumbnail-container,',
      'html[data-st-single-poster="1"] ytm-compact-radio-renderer .compact-media-item-image,',
      'html[data-st-single-poster="1"] ytm-compact-playlist-renderer .compact-media-item-image {',
      '  display:block !important;position:relative !important;width:100% !important;min-width:0 !important;max-width:100% !important;flex:0 0 auto !important;height:auto !important;min-height:0 !important;max-height:none !important;aspect-ratio:16 / 9 !important;padding:0 !important;padding-top:0 !important;padding-bottom:0 !important;border-radius:0 !important;overflow:hidden !important;margin:0 !important;box-sizing:border-box !important;',
      '}',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .video-thumbnail-container-large,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .video-thumbnail-container-compact,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .ytThumbnailViewModelImage,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .yt-thumbnail-view-model__image,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .yt-thumbnail-view-model-wiz__image,',
      'html[data-st-single-poster="1"] ytm-compact-video-renderer .video-thumbnail-container-compact,',
      'html[data-st-single-poster="1"] ytm-compact-radio-renderer .video-thumbnail-container-compact,',
      'html[data-st-single-poster="1"] ytm-compact-playlist-renderer .video-thumbnail-container-compact,',
      'html[data-st-single-poster="1"] ytm-video-with-context-renderer .video-thumbnail-container-large {',
      '  display:block !important;position:relative !important;width:100% !important;height:100% !important;min-width:0 !important;min-height:0 !important;max-width:100% !important;max-height:100% !important;aspect-ratio:16 / 9 !important;padding:0 !important;padding-top:0 !important;padding-bottom:0 !important;margin:0 !important;border-radius:0 !important;overflow:hidden !important;box-sizing:border-box !important;',
      '}',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .video-thumbnail-img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] img.cover,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] yt-thumbnail-view-model img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .ytThumbnailViewModelImage img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .yt-thumbnail-view-model__image img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .yt-thumbnail-view-model-wiz__image img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] ytm-thumbnail-cover img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .video-thumbnail-container-large > img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .video-thumbnail-container-compact > img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .compact-media-item-image > img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .media-item-thumbnail-container > img,',
      'html[data-st-single-poster="1"] [data-st-poster-thumb="1"] > img,',
      'html[data-st-single-poster="1"] ytm-compact-video-renderer .compact-media-item-image img,',
      'html[data-st-single-poster="1"] ytm-compact-radio-renderer .compact-media-item-image img,',
      'html[data-st-single-poster="1"] ytm-compact-playlist-renderer .compact-media-item-image img {',
      '  position:absolute !important;top:0 !important;left:0 !important;right:0 !important;bottom:0 !important;inset:0 !important;width:100% !important;height:100% !important;min-width:0 !important;min-height:0 !important;max-width:100% !important;max-height:100% !important;aspect-ratio:auto !important;object-fit:cover !important;object-position:center center !important;transform:none !important;margin:0 !important;padding:0 !important;display:block !important;border-radius:0 !important;z-index:0 !important;',
      '}',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .video-thumbnail-overlay-bottom-group,html[data-st-single-poster="1"] [data-st-poster-card="1"] ytm-thumbnail-overlay-time-status-renderer{z-index:2 !important;}',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .media-item-info,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .details,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .compact-media-item-metadata,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .yt-lockup-view-model-wiz__metadata,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .yt-lockup-view-model__metadata,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] .ytLockupViewModelMetadata,',
      'html[data-st-single-poster="1"] ytm-compact-video-renderer .compact-media-item-metadata,',
      'html[data-st-single-poster="1"] ytm-compact-video-renderer .details,',
      'html[data-st-single-poster="1"] ytm-compact-radio-renderer .compact-media-item-metadata,',
      'html[data-st-single-poster="1"] ytm-compact-playlist-renderer .compact-media-item-metadata {',
      '  position:relative !important;z-index:1 !important;width:100% !important;max-width:100% !important;min-width:0 !important;height:auto !important;margin:0 !important;padding:10px 12px 4px 12px !important;box-sizing:border-box !important;',
      '}',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] yt-avatar-shape img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] yt-decorated-avatar-view-model img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] ytm-profile-icon img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] yt-profile-icon img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] #avatar img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] [class*="avatar" i] img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] [class*="Avatar"] img,',
      'html[data-st-single-poster="1"] [data-st-poster-card="1"] [class*="profile" i] img {',
      '  position:static !important;inset:auto !important;aspect-ratio:1 / 1 !important;border-radius:50% !important;width:100% !important;height:100% !important;object-fit:cover !important;',
      '}',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"],',
      'html[data-st-shorts-single-row="1"] ytm-reel-shelf-renderer,',
      'html[data-st-shorts-single-row="1"] grid-shelf-view-model[data-st-shorts-shelf="1"],',
      'html[data-st-shorts-single-row="1"] ytm-grid-shelf-view-model[data-st-shorts-shelf="1"],',
      'html[data-st-shorts-single-row="1"] yt-grid-shelf-view-model[data-st-shorts-shelf="1"] {',
      '  display:block !important;position:relative !important;z-index:0 !important;isolation:isolate !important;width:100% !important;max-width:100% !important;min-width:0 !important;height:auto !important;margin-left:0 !important;margin-right:0 !important;padding-left:0 !important;padding-right:0 !important;box-sizing:border-box !important;overflow-x:hidden !important;overflow-y:visible !important;contain:none !important;',
      '}',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-row="1"],',
      'html[data-st-shorts-single-row="1"] ytm-reel-shelf-renderer .reel-shelf-items:not([data-st-shorts-row-flatten="1"]),',
      'html[data-st-shorts-single-row="1"] ytm-reel-shelf-renderer .reel-shelf-screen:not([data-st-shorts-row-flatten="1"]),',
      'html[data-st-shorts-single-row="1"] ytm-reel-shelf-renderer .reel-shelf-items.is-grid:not([data-st-shorts-row-flatten="1"]),',
      'html[data-st-shorts-single-row="1"] ytm-rich-shelf-renderer[data-st-shorts-shelf="1"] #contents:not([data-st-shorts-row-flatten="1"]),',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"] .ytGridShelfViewModelGridShelfRow:not([data-st-shorts-row-flatten="1"]) {',
      '  display:flex !important;flex-direction:row !important;flex-wrap:nowrap !important;align-items:flex-start !important;justify-content:flex-start !important;grid-template-columns:none !important;grid-auto-flow:unset !important;position:relative !important;z-index:0 !important;isolation:isolate !important;overflow-x:auto !important;overflow-y:hidden !important;overscroll-behavior-x:contain !important;touch-action:pan-x pan-y !important;gap:10px !important;padding:6px 4px 14px 12px !important;scroll-padding-left:12px !important;scroll-padding-right:16px !important;margin:0 !important;width:100% !important;max-width:100% !important;min-width:0 !important;height:auto !important;min-height:0 !important;max-height:none !important;box-sizing:border-box !important;contain:none !important;-webkit-overflow-scrolling:touch !important;scroll-snap-type:x proximity !important;scrollbar-width:none !important;',
      '}',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-row="1"]::after,',
      'html[data-st-shorts-single-row="1"] ytm-reel-shelf-renderer .reel-shelf-items:not([data-st-shorts-row-flatten="1"])::after,',
      'html[data-st-shorts-single-row="1"] ytm-reel-shelf-renderer .reel-shelf-screen:not([data-st-shorts-row-flatten="1"])::after,',
      'html[data-st-shorts-single-row="1"] ytm-reel-shelf-renderer .reel-shelf-items.is-grid:not([data-st-shorts-row-flatten="1"])::after,',
      'html[data-st-shorts-single-row="1"] ytm-rich-shelf-renderer[data-st-shorts-shelf="1"] #contents:not([data-st-shorts-row-flatten="1"])::after,',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"] .ytGridShelfViewModelGridShelfRow:not([data-st-shorts-row-flatten="1"])::after {',
      '  content:"" !important;display:block !important;flex:0 0 6px !important;width:6px !important;min-width:6px !important;height:1px !important;margin:0 !important;padding:0 !important;pointer-events:none !important;scroll-snap-align:end !important;',
      '}',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"] [data-st-shorts-row-flatten="1"],',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-row="1"] [data-st-shorts-row-flatten="1"],',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-row-flatten="1"]{display:contents !important;contain:none !important;content-visibility:visible !important;overflow:visible !important;margin:0 !important;padding:0 !important;gap:0 !important;}',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-row="1"] [data-st-shorts-row="1"],',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] [data-st-shorts-row="1"]{display:flex !important;flex-direction:column !important;overflow:visible !important;overflow-x:visible !important;overflow-y:visible !important;padding:0 !important;margin:0 !important;gap:0 !important;scroll-snap-type:none !important;}',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-row="1"]::-webkit-scrollbar,html[data-st-shorts-single-row="1"] ytm-reel-shelf-renderer .reel-shelf-items::-webkit-scrollbar,html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"] .ytGridShelfViewModelGridShelfRow::-webkit-scrollbar{display:none !important;}',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-row="1"] > :not([data-st-shorts-row-flatten="1"]):not(style):not(template):not(dom-repeat):not(script):not([hidden]),',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"],',
      'html[data-st-shorts-single-row="1"] ytm-reel-shelf-renderer .reel-shelf-items:not([data-st-shorts-row-flatten="1"]) > ytm-reel-item-renderer,',
      'html[data-st-shorts-single-row="1"] ytm-reel-shelf-renderer .reel-shelf-screen:not([data-st-shorts-row-flatten="1"]) > ytm-reel-item-renderer {',
      '  display:flex !important;flex-direction:column !important;position:relative !important;top:auto !important;left:auto !important;right:auto !important;bottom:auto !important;inset:auto !important;transform:none !important;z-index:0 !important;isolation:isolate !important;flex:0 0 148px !important;flex-grow:0 !important;flex-shrink:0 !important;width:148px !important;min-width:148px !important;max-width:148px !important;height:auto !important;min-height:0 !important;max-height:none !important;scroll-snap-align:start !important;margin:0 !important;padding:0 !important;overflow:visible !important;overflow-x:visible !important;overflow-y:visible !important;box-sizing:border-box !important;contain:none !important;',
      '}',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] ytm-shorts-lockup-view-model,',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] ytm-shorts-lockup-view-model-v2,',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] shorts-lockup-view-model,',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] yt-shorts-lockup-view-model,',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] ytm-reel-item-renderer,',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] > a {',
      '  display:flex !important;flex-direction:column !important;position:relative !important;top:auto !important;left:auto !important;right:auto !important;bottom:auto !important;inset:auto !important;transform:none !important;width:100% !important;min-width:0 !important;max-width:100% !important;height:auto !important;min-height:0 !important;flex:0 0 auto !important;margin:0 !important;padding:0 !important;overflow:visible !important;overflow-x:visible !important;overflow-y:visible !important;box-sizing:border-box !important;',
      '}',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] > :not([data-st-short-thumb="1"]){overflow-x:visible !important;}',
      'html[data-st-shorts-single-row="1"] [data-st-short-thumb="1"],',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] .shortsLockupViewModelHostThumbnailContainer,',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] .shortsLockupViewModelHostThumbnailParentContainer,',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] .ytm-shorts-lockup-view-model-v2__thumbnail-container,',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] .reel-item-image-container,',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] yt-thumbnail-view-model {',
      '  display:block !important;position:relative !important;width:100% !important;min-width:0 !important;max-width:100% !important;height:auto !important;min-height:0 !important;aspect-ratio:9 / 16 !important;padding:0 !important;padding-top:0 !important;padding-bottom:0 !important;margin:0 !important;border-radius:10px !important;overflow:hidden !important;flex:0 0 auto !important;box-sizing:border-box !important;',
      '}',
      'html[data-st-shorts-single-row="1"] [data-st-short-thumb="1"] > img,',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] .shortsLockupViewModelHostThumbnailContainer img,',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] .shortsLockupViewModelHostThumbnailParentContainer img,',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] .ytm-shorts-lockup-view-model-v2__thumbnail-container img,',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] .reel-item-image-container img,',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] yt-thumbnail-view-model img {',
      '  position:absolute !important;top:0 !important;left:0 !important;right:0 !important;bottom:0 !important;inset:0 !important;width:100% !important;height:100% !important;min-width:0 !important;min-height:0 !important;max-width:100% !important;max-height:100% !important;aspect-ratio:auto !important;object-fit:cover !important;object-position:center center !important;transform:none !important;border-radius:10px !important;margin:0 !important;padding:0 !important;display:block !important;z-index:0 !important;',
      '}',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] .shortsLockupViewModelHostOutsideMetadata,html[data-st-shorts-single-row="1"] [data-st-short-item="1"] .reel-item-metadata{position:relative !important;z-index:1 !important;width:100% !important;max-width:100% !important;min-width:0 !important;margin:6px 0 0 0 !important;padding:0 2px !important;box-sizing:border-box !important;}',
      'html[data-st-shorts-single-row="1"] [data-st-short-item="1"] .shortsLockupViewModelHostOverlayMetadata,html[data-st-shorts-single-row="1"] [data-st-short-item="1"] .shortsLockupViewModelHostMetadataRounded,html[data-st-shorts-single-row="1"] [data-st-short-item="1"] .reel-item-watch-later-button,html[data-st-shorts-single-row="1"] [data-st-short-item="1"] .shortsLockupViewModelHostEndpoint button{z-index:2 !important;}',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"] yt-avatar-shape img,',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"] yt-decorated-avatar-view-model img,',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"] ytm-profile-icon img,',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"] yt-profile-icon img,',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"] #avatar img,',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"] [class*="avatar" i] img,',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"] [class*="Avatar"] img,',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"] [class*="profile" i] img {',
      '  position:static !important;inset:auto !important;aspect-ratio:1 / 1 !important;border-radius:50% !important;width:100% !important;height:100% !important;object-fit:cover !important;',
      '}',
      'html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"] .reel-shelf-expand,html[data-st-shorts-single-row="1"] [data-st-shorts-shelf="1"] .ytGridShelfViewModelGridShelfExpandButton,html[data-st-shorts-single-row="1"] ytm-reel-shelf-renderer .reel-shelf-expand{display:none !important;}',
      'html[data-st-device-mode="landscape"] #player-container-id,html[data-st-device-mode="landscape"] #movie_player,html[data-st-device-mode="landscape"] .html5-video-player{width:100% !important;max-width:100% !important;aspect-ratio:16 / 9 !important;}',
      'html[data-st-device-mode="landscape"] [data-st-single-list="1"] > [data-st-poster-card="1"]{width:100% !important;max-width:100% !important;}'
    ].join('');
    (document.head || document.documentElement).appendChild(s);
  }

  var VIDEO_CARD_TAGS = {
    'ytm-rich-item-renderer': 1, 'ytm-video-with-context-renderer': 1, 'ytm-compact-video-renderer': 1,
    'ytm-compact-radio-renderer': 1, 'ytm-compact-playlist-renderer': 1, 'ytm-radio-renderer': 1,
    'ytm-playlist-renderer': 1, 'yt-lockup-view-model': 1, 'ytm-lockup-view-model': 1
  };
  var SHORTS_TAGS = {
    'ytm-reel-item-renderer': 1, 'ytm-shorts-lockup-view-model': 1, 'ytm-shorts-lockup-view-model-v2': 1,
    'shorts-lockup-view-model': 1, 'yt-shorts-lockup-view-model': 1
  };

  function isShortElement(el) {
    if (!el || !el.tagName) return false;
    var tag = el.tagName.toLowerCase();
    if (SHORTS_TAGS[tag]) return true;
    if (el.hasAttribute && (el.hasAttribute('is-slim-media') || el.getAttribute('data-st-short-item') === '1')) return true;
    if (el.closest && el.closest('[data-st-shorts-shelf="1"], [data-st-shorts-row="1"], ytm-reel-shelf-renderer')) return true;
    if (el.querySelector && el.querySelector('ytm-shorts-lockup-view-model, ytm-shorts-lockup-view-model-v2, shorts-lockup-view-model, yt-shorts-lockup-view-model, ytm-reel-item-renderer')) return true;
    return false;
  }

  function hasRegularWatchLink(el) {
    if (!el || !el.querySelector) return false;
    return !!el.querySelector('a[href*="/watch?v="], a[href^="/watch?"]');
  }

  function isInsideExcludedSection(el) {
    if (!el || !el.closest) return false;
    return !!el.closest(
      'ytm-comments-section-renderer, ytm-engagement-panel-section-list-renderer, #movie_player, #player-container-id, ytm-mobile-topbar-renderer, #masthead-container, ytm-pivot-bar-renderer, ytm-slim-video-metadata-section-renderer, ytm-slim-owner-renderer'
    );
  }

  function isAvatarImg(img) {
    if (!img || !img.closest) return false;
    return !!img.closest(
      'yt-avatar-shape, yt-decorated-avatar-view-model, ytm-profile-icon, yt-profile-icon, #avatar, [class*="avatar" i], [class*="Avatar"], [class*="profile" i]'
    );
  }

  function isVideoStartingOnWatch() {
    if (!isWatchPage()) return false;
    var v = document.querySelector('video.html5-main-video') || document.querySelector('video');
    if (!v) return true;
    return !v.ended && v.readyState < 3 && v.currentTime < 0.5;
  }

  var highPriorityThumbCount = 0;
  function upgradeThumbnailSharpness(card) {
    if (!card || !card.querySelectorAll) return;
    var isLiteMode = !!(window.__tfCfg && window.__tfCfg.lite);
    var skipUpgrade = isLiteMode || !!window.__stDataSaver || isVideoStartingOnWatch();
    var vh = window.innerHeight || 800;
    var imgs = card.querySelectorAll('img');
    for (var i = 0; i < imgs.length; i++) {
      var img = imgs[i];
      if (!img || img.getAttribute('data-st-thumb-done') === '1' || isAvatarImg(img)) continue;
      if (img.decoding !== 'async') img.decoding = 'async';
      if (skipUpgrade) {
        if (!img.getAttribute('loading')) img.loading = 'lazy';
        img.setAttribute('data-st-thumb-done', '1');
        continue;
      }
      var rect = img.getBoundingClientRect ? img.getBoundingClientRect() : null;
      var isNearViewport = !rect || (rect.bottom >= -120 && rect.top <= vh * 2.2);
      if (highPriorityThumbCount < 2 && rect && rect.top >= 0 && rect.top < vh && rect.width >= 120) {
        if (img.loading !== 'eager') img.loading = 'eager';
        try { img.setAttribute('fetchpriority', 'high'); } catch (e) {}
        highPriorityThumbCount++;
      } else if (!isNearViewport && !img.getAttribute('loading')) {
        img.loading = 'lazy';
      }
      // Respect Data Saver Mode and avoid off-screen upgrades stealing bandwidth from visible posters or video playback
      if (!isNearViewport) continue;
      if (img.getAttribute('data-st-hq-tried') === '1') {
        img.setAttribute('data-st-thumb-done', '1');
        continue;
      }
      var src = img.getAttribute('src') || img.currentSrc || '';
      if (!src || src.indexOf('i.ytimg.com/vi/') === -1) {
        if (img.complete && src) img.setAttribute('data-st-thumb-done', '1');
        continue;
      }
      if (/\/(default|mqdefault)\.jpg(\?|$)/i.test(src)) {
        var origSrc = src;
        var hqSrc = src.replace(/\/(default|mqdefault)\.jpg(\?|$)/i, '/hqdefault.jpg$2');
        if (hqSrc !== origSrc) {
          img.setAttribute('data-st-hq-tried', '1');
          img.setAttribute('data-st-thumb-done', '1');
          img.setAttribute('data-st-orig-src', origSrc);
          img.addEventListener('error', function() {
            var fallback = this.getAttribute('data-st-orig-src');
            if (fallback && this.getAttribute('src') !== fallback) {
              this.setAttribute('src', fallback);
            }
          }, { once: true });
          img.setAttribute('src', hqSrc);
        }
      } else {
        img.setAttribute('data-st-thumb-done', '1');
      }
    }
  }

  function markShortThumbnailContainer(card) {
    if (!card || !card.querySelectorAll) return;
    card.removeAttribute('data-st-poster-card');
    var prevThumbs = card.querySelectorAll('[data-st-short-thumb="1"]');
    var imgs = card.querySelectorAll('img');
    for (var i = 0; i < imgs.length; i++) {
      var img = imgs[i];
      if (!img || isAvatarImg(img)) continue;
      var p = img.parentElement;
      while (p && p !== card && (p.tagName || '').toLowerCase() === 'picture') {
        p = p.parentElement;
      }
      if (
        p && p !== card &&
        !p.classList.contains('shortsLockupViewModelHostOutsideMetadata') &&
        !p.querySelector('.shortsLockupViewModelHostOutsideMetadata, .reel-item-metadata')
      ) {
        var pTag = (p.tagName || '').toLowerCase();
        if (pTag === 'a' && (p.textContent || '').trim().length > 40) continue;
        if (prevThumbs.length > 0 && prevThumbs[0] !== p) {
          for (var pt = 0; pt < prevThumbs.length; pt++) prevThumbs[pt].removeAttribute('data-st-short-thumb');
        }
        p.setAttribute('data-st-short-thumb', '1');
        break;
      }
    }
  }

  var SHELF_TAGS = {
    'ytm-reel-shelf-renderer': 1,
    'ytm-rich-shelf-renderer': 1,
    'ytm-rich-section-renderer': 1,
    'grid-shelf-view-model': 1, 'ytm-grid-shelf-view-model': 1, 'yt-grid-shelf-view-model': 1,
    'ytm-shelf-renderer': 1, 'ytm-item-section-renderer': 1
  };
  var SHORT_LEAF_SELECTOR =
    'ytm-reel-item-renderer, ytm-shorts-lockup-view-model-v2, ytm-shorts-lockup-view-model, shorts-lockup-view-model, yt-shorts-lockup-view-model';

  function getShortIdFromHref(href) {
    if (!href) return '';
    var idx = href.indexOf('/shorts/');
    if (idx === -1) return '';
    var rest = href.slice(idx + 8);
    var end = rest.search(/[/?&#]/);
    return end === -1 ? rest : rest.slice(0, end);
  }

  function countDistinctShorts(el, limit) {
    if (!el || !el.querySelectorAll) return 0;
    var max = limit || 999;
    var seen = {};
    var count = 0;
    var links = el.querySelectorAll('a[href*="/shorts/"]');
    for (var i = 0; i < links.length; i++) {
      var sid = getShortIdFromHref(links[i].getAttribute('href') || '');
      var key = sid || ('__u' + i);
      if (!seen[key]) {
        seen[key] = 1;
        count++;
        if (count >= max) return count;
      }
    }
    var leaves = el.querySelectorAll(SHORT_LEAF_SELECTOR);
    for (var j = 0; j < leaves.length; j++) {
      var lf = leaves[j];
      if (lf.parentElement && lf.parentElement.closest(SHORT_LEAF_SELECTOR)) continue;
      if (lf.querySelector && lf.querySelector('a[href*="/shorts/"]')) continue;
      count++;
      if (count >= max) return count;
    }
    return count;
  }

  function getTopShortLeaves(root) {
    if (!root || !root.querySelectorAll) return [];
    var raw = root.querySelectorAll(SHORT_LEAF_SELECTOR);
    var out = [];
    for (var i = 0; i < raw.length; i++) {
      var el = raw[i];
      if (!el || isInsideExcludedSection(el)) continue;
      if (el.parentElement && el.parentElement.closest(SHORT_LEAF_SELECTOR)) continue;
      out.push(el);
    }
    return out;
  }

  function clearShortsAttrsInside(el) {
    if (!el || !el.querySelectorAll) return;
    var nested = el.querySelectorAll('[data-st-short-item="1"], [data-st-shorts-row="1"], [data-st-shorts-row-flatten="1"]');
    for (var i = 0; i < nested.length; i++) {
      nested[i].removeAttribute('data-st-short-item');
      nested[i].removeAttribute('data-st-shorts-row');
      nested[i].removeAttribute('data-st-shorts-row-flatten');
    }
  }

  function promoteSingleShortCard(leaf, hostRow) {
    var card = leaf;
    var cur = leaf.parentElement;
    while (cur && cur !== hostRow && cur !== document.body) {
      if (isInsideExcludedSection(cur)) break;
      var tag = (cur.tagName || '').toLowerCase();
      if (SHELF_TAGS[tag]) break;
      if (cur.getAttribute && cur.getAttribute('data-st-shorts-row-flatten') === '1') break;
      if (hasRegularWatchLink(cur)) break;
      if (countDistinctShorts(cur, 2) !== 1) break;
      card = cur;
      cur = cur.parentElement;
    }
    return card;
  }

  function hasNonShortsSibling(parent, rowEls) {
    if (!parent || !parent.children) return false;
    for (var i = 0; i < parent.children.length; i++) {
      var ch = parent.children[i];
      if (!ch || rowEls.indexOf(ch) !== -1) continue;
      if (ch.getAttribute && ch.getAttribute('data-st-shorts-track') === '1') continue;
      var tag = ch.tagName ? ch.tagName.toLowerCase() : '';
      if (tag === 'style' || tag === 'template' || tag === 'script') continue;
      return true;
    }
    return false;
  }

  function findShortestRowLevel(shelf) {
    var selectorGroups = ['.ytGridShelfViewModelGridShelfRow', '.reel-shelf-screen', '.reel-shelf-items', '#items', '#contents'];
    for (var g = 0; g < selectorGroups.length; g++) {
      var list = shelf.querySelectorAll(selectorGroups[g]);
      var valid = [];
      for (var i = 0; i < list.length; i++) {
        var el = list[i];
        if (!el || hasRegularWatchLink(el)) continue;
        if (countDistinctShorts(el, 1) >= 1) valid.push(el);
      }
      if (valid.length >= 2) return valid;
      if (valid.length === 1 && countDistinctShorts(valid[0], 2) >= 2) return valid;
    }
    return [];
  }

  // Structural fallback: detect multi-row Shorts grids (e.g. 2x4 search grid) regardless of class names
  function findStructuralMultiRowGroup(shelf) {
    if (!shelf || !shelf.children) return [];
    var queue = [shelf];
    var steps = 0;
    while (queue.length > 0 && steps < 40) {
      var node = queue.shift();
      steps++;
      if (!node || !node.children) continue;
      var kids = node.children;
      var shortRows = [];
      var hasRowWithMultiple = false;
      var hasWatch = false;
      for (var i = 0; i < kids.length; i++) {
        var ch = kids[i];
        if (!ch || !ch.tagName) continue;
        var ct = ch.tagName.toLowerCase();
        if (ct === 'style' || ct === 'script' || ct === 'template') continue;
        if (hasRegularWatchLink(ch)) { hasWatch = true; break; }
        var cnt = countDistinctShorts(ch, 2);
        if (cnt >= 1) {
          shortRows.push(ch);
          if (cnt >= 2) hasRowWithMultiple = true;
        }
      }
      if (!hasWatch && shortRows.length >= 2 && hasRowWithMultiple) {
        return shortRows;
      }
      for (var q = 0; q < kids.length; q++) {
        var qc = kids[q];
        if (qc && qc.children && qc.children.length > 0 && !hasRegularWatchLink(qc) && countDistinctShorts(qc, 2) >= 2) {
          queue.push(qc);
        }
      }
    }
    return [];
  }

  function flattenAncestorsBetween(card, hostRow) {
    var cur = card.parentElement;
    while (cur && cur !== hostRow && cur !== document.body) {
      if (countDistinctShorts(cur, 2) >= 2) {
        cur.setAttribute('data-st-shorts-row-flatten', '1');
        cur.removeAttribute('data-st-shorts-row');
      }
      cur = cur.parentElement;
    }
  }

  function applyShelfItemsLayout(shelf, hostRow, leaves) {
    if (!hostRow || countDistinctShorts(hostRow, 2) < 2) return;
    // Clear any stale nested row markers inside this shelf before setting the single host row
    var prevRows = shelf.querySelectorAll('[data-st-shorts-row="1"]');
    for (var pr = 0; pr < prevRows.length; pr++) {
      if (prevRows[pr] !== hostRow) prevRows[pr].removeAttribute('data-st-shorts-row');
    }
    hostRow.removeAttribute('data-st-shorts-row-flatten');
    hostRow.setAttribute('data-st-shorts-row', '1');

    for (var li = 0; li < leaves.length; li++) {
      var leaf = leaves[li];
      if (!leaf || !hostRow.contains(leaf)) continue;
      var card = promoteSingleShortCard(leaf, hostRow);
      flattenAncestorsBetween(card, hostRow);
      card.setAttribute('data-st-short-item', '1');
      card.removeAttribute('data-st-shorts-row');
      card.removeAttribute('data-st-shorts-row-flatten');
      clearShortsAttrsInside(card);
      markShortThumbnailContainer(card);
    }
  }

  function markMultiRowShortsContainer(shelf, fallbackRow) {
    if (!shelf || hasRegularWatchLink(shelf)) return;
    var totalShorts = countDistinctShorts(shelf, 2);
    if (totalShorts < 2) return;
    shelf.setAttribute('data-st-shorts-shelf', '1');

    var existingTrack = shelf.querySelector('[data-st-shorts-track="1"]');
    var rowCandidates = findShortestRowLevel(shelf);
    if (rowCandidates.length < 2) {
      var structuralRows = findStructuralMultiRowGroup(shelf);
      if (structuralRows.length >= 2) rowCandidates = structuralRows;
    }

    var hostRow = null;
    if (rowCandidates.length > 1) {
      var commonParent = rowCandidates[0].parentElement;
      if (existingTrack && commonParent === existingTrack) {
        hostRow = existingTrack;
        for (var er = 0; er < rowCandidates.length; er++) {
          rowCandidates[er].setAttribute('data-st-shorts-row-flatten', '1');
          rowCandidates[er].removeAttribute('data-st-shorts-row');
        }
      } else if (commonParent && shelf.contains(commonParent) && !hasRegularWatchLink(commonParent)) {
        var siblingRows = [];
        for (var sr = 0; sr < rowCandidates.length; sr++) {
          if (rowCandidates[sr].parentElement === commonParent && !hasRegularWatchLink(rowCandidates[sr])) {
            siblingRows.push(rowCandidates[sr]);
          }
        }
        if (siblingRows.length > 1) {
          if (hasNonShortsSibling(commonParent, siblingRows)) {
            hostRow = existingTrack;
            if (!hostRow) {
              hostRow = document.createElement('div');
              hostRow.setAttribute('data-st-shorts-track', '1');
              commonParent.insertBefore(hostRow, siblingRows[0]);
            }
            for (var mr = 0; mr < siblingRows.length; mr++) {
              var mRow = siblingRows[mr];
              mRow.setAttribute('data-st-shorts-row-flatten', '1');
              mRow.removeAttribute('data-st-shorts-row');
              if (mRow.parentElement !== hostRow) hostRow.appendChild(mRow);
            }
          } else {
            hostRow = commonParent;
            for (var r = 0; r < siblingRows.length; r++) {
              siblingRows[r].setAttribute('data-st-shorts-row-flatten', '1');
              siblingRows[r].removeAttribute('data-st-shorts-row');
            }
          }
        }
      }
    }

    if (!hostRow && existingTrack && countDistinctShorts(existingTrack, 2) >= 2) {
      hostRow = existingTrack;
    }
    if (!hostRow && rowCandidates.length >= 1 && countDistinctShorts(rowCandidates[0], 2) >= 2) {
      hostRow = rowCandidates[0];
    }
    if (!hostRow && fallbackRow && !SHORTS_TAGS[(fallbackRow.tagName || '').toLowerCase()] && countDistinctShorts(fallbackRow, 2) >= 2) {
      hostRow = fallbackRow;
    }
    if (!hostRow) return;

    var leaves = getTopShortLeaves(hostRow);
    if (leaves.length > 0) {
      applyShelfItemsLayout(shelf, hostRow, leaves);
    } else {
      hostRow.removeAttribute('data-st-shorts-row-flatten');
      if (hostRow.getAttribute('data-st-shorts-row') !== '1') {
        hostRow.setAttribute('data-st-shorts-row', '1');
      }
    }
  }

  function scanShortsLinksFallback() {
    var links = document.querySelectorAll('a[href*="/shorts/"]');
    var seenParents = [];
    for (var i = 0; i < links.length; i++) {
      var a = links[i];
      if (!a || isInsideExcludedSection(a)) continue;
      // Only skip if already inside a properly normalized multi-short horizontal row
      var existingRow = a.closest('[data-st-shorts-row="1"]');
      if (existingRow && countDistinctShorts(existingRow, 2) >= 2 && a.closest('[data-st-short-item="1"]')) continue;
      var node = a;
      for (var depth = 0; depth < 8 && node && node.parentElement && node.parentElement !== document.body; depth++) {
        var parent = node.parentElement;
        var pTag = parent.tagName ? parent.tagName.toLowerCase() : '';
        if (pTag === 'body' || pTag === 'ytm-app') break;
        if (isInsideExcludedSection(parent)) break;
        if (SHORTS_TAGS[pTag]) { node = parent; continue; }
        var kids = parent.children;
        if (kids && kids.length >= 2) {
          var shortKids = [];
          var hasWatch = false;
          for (var k = 0; k < kids.length; k++) {
            var ch = kids[k];
            if (!ch || !ch.querySelector) continue;
            if (hasRegularWatchLink(ch)) { hasWatch = true; break; }
            if (ch.querySelector('a[href*="/shorts/"]')) shortKids.push(ch);
          }
          if (!hasWatch && shortKids.length >= 2 && countDistinctShorts(parent, 2) >= 2) {
            if (seenParents.indexOf(parent) === -1) {
              seenParents.push(parent);
              var outerShelf = parent.parentElement;
              if (outerShelf && !isInsideExcludedSection(outerShelf) && !hasRegularWatchLink(outerShelf)) {
                if (outerShelf.getAttribute('data-st-shorts-shelf') !== '1') {
                  outerShelf.setAttribute('data-st-shorts-shelf', '1');
                }
                var siblingRows = outerShelf.children;
                var matchingRowEls = [];
                if (siblingRows && siblingRows.length >= 2) {
                  var allShortsRows = true;
                  var totalShorts = 0;
                  for (var sr = 0; sr < siblingRows.length; sr++) {
                    var rowEl = siblingRows[sr];
                    if (hasRegularWatchLink(rowEl)) { allShortsRows = false; break; }
                    var rowCount = countDistinctShorts(rowEl, 2);
                    if (rowCount >= 2) {
                      totalShorts += rowCount;
                      matchingRowEls.push(rowEl);
                    } else if (rowCount === 1 && rowEl.querySelector && rowEl.querySelector('a[href*="/shorts/"]')) {
                      allShortsRows = false;
                      break;
                    }
                  }
                  if (allShortsRows && totalShorts >= 3 && matchingRowEls.length >= 2) {
                    var hostRow = outerShelf;
                    if (hasNonShortsSibling(outerShelf, matchingRowEls)) {
                      hostRow = outerShelf.querySelector('[data-st-shorts-track="1"]');
                      if (!hostRow) {
                        hostRow = document.createElement('div');
                        hostRow.setAttribute('data-st-shorts-track', '1');
                        outerShelf.insertBefore(hostRow, matchingRowEls[0]);
                      }
                    }
                    if (hostRow.hasAttribute('data-st-shorts-row-flatten')) hostRow.removeAttribute('data-st-shorts-row-flatten');
                    if (hostRow.getAttribute('data-st-shorts-row') !== '1') hostRow.setAttribute('data-st-shorts-row', '1');
                    for (var fl = 0; fl < matchingRowEls.length; fl++) {
                      var fRow = matchingRowEls[fl];
                      if (fRow.getAttribute('data-st-shorts-row-flatten') !== '1') fRow.setAttribute('data-st-shorts-row-flatten', '1');
                      if (fRow.hasAttribute('data-st-shorts-row')) fRow.removeAttribute('data-st-shorts-row');
                      if (hostRow !== outerShelf && fRow.parentElement !== hostRow) hostRow.appendChild(fRow);
                      for (var fc = 0; fc < fRow.children.length; fc++) {
                        var item = fRow.children[fc];
                        if (item.querySelector && item.querySelector('a[href*="/shorts/"]')) {
                          if (item.getAttribute('data-st-short-item') !== '1') item.setAttribute('data-st-short-item', '1');
                          clearShortsAttrsInside(item);
                          markShortThumbnailContainer(item);
                        }
                      }
                    }
                    break;
                  }
                }
              }
              if (parent.getAttribute('data-st-shorts-row-flatten') !== '1' && parent.getAttribute('data-st-shorts-row') !== '1') {
                parent.setAttribute('data-st-shorts-row', '1');
              }
              for (var s = 0; s < shortKids.length; s++) {
                if (!shortKids[s].getAttribute('data-st-shorts-row-flatten')) {
                  if (shortKids[s].getAttribute('data-st-short-item') !== '1') shortKids[s].setAttribute('data-st-short-item', '1');
                  clearShortsAttrsInside(shortKids[s]);
                  markShortThumbnailContainer(shortKids[s]);
                }
              }
            }
            break;
          }
        }
        node = parent;
      }
    }
  }

  function clearStaleShortsRowAttrs() {
    var rows = document.querySelectorAll('[data-st-shorts-row="1"]');
    if (!rows.length) return;
    for (var i = 0; i < rows.length; i++) {
      var row = rows[i];
      if (
        row.getAttribute('data-st-shorts-row-flatten') === '1' ||
        (row.parentElement && row.parentElement.closest('[data-st-short-item="1"], [data-st-shorts-row="1"]')) ||
        countDistinctShorts(row, 2) < 2
      ) {
        row.removeAttribute('data-st-shorts-row');
      }
    }
  }

  function scanShortsSingleRow() {
    if (!document.body) return;
    // Remove invalid single-card or nested horizontal scrollers from previous DOM states
    clearStaleShortsRowAttrs();

    var processedShelves = [];
    var shelfNodes = document.querySelectorAll(
      'ytm-reel-shelf-renderer, ytm-rich-shelf-renderer, grid-shelf-view-model, ytm-grid-shelf-view-model, yt-grid-shelf-view-model'
    );
    for (var sh = 0; sh < shelfNodes.length; sh++) {
      var snShelf = shelfNodes[sh];
      if (!snShelf || isInsideExcludedSection(snShelf) || hasRegularWatchLink(snShelf)) continue;
      if (countDistinctShorts(snShelf, 2) >= 2) {
        processedShelves.push(snShelf);
        markMultiRowShortsContainer(snShelf, null);
      }
    }

    var shortNodes = getTopShortLeaves(document);
    for (var i = 0; i < shortNodes.length; i++) {
      var sn = shortNodes[i];
      if (!sn || isInsideExcludedSection(sn)) continue;
      var shelf = sn.closest && sn.closest('ytm-rich-section-renderer, ytm-reel-shelf-renderer, ytm-rich-shelf-renderer, grid-shelf-view-model, ytm-grid-shelf-view-model, yt-grid-shelf-view-model, ytm-shelf-renderer');
      if (shelf && !hasRegularWatchLink(shelf) && countDistinctShorts(shelf, 2) >= 2) {
        if (processedShelves.indexOf(shelf) === -1) {
          processedShelves.push(shelf);
          markMultiRowShortsContainer(shelf, null);
        }
        continue;
      }
      // Walk up only until we reach a container holding multiple shorts (never tag a 1-card wrapper as a row!)
      var rowParent = sn.parentElement;
      while (rowParent && rowParent !== document.body && !isInsideExcludedSection(rowParent)) {
        if (hasRegularWatchLink(rowParent)) { rowParent = null; break; }
        if (countDistinctShorts(rowParent, 2) >= 2) break;
        rowParent = rowParent.parentElement;
      }
      if (rowParent && rowParent !== document.body) {
        var card = promoteSingleShortCard(sn, rowParent);
        if (card.getAttribute('data-st-short-item') !== '1') card.setAttribute('data-st-short-item', '1');
        if (card.hasAttribute('data-st-shorts-row')) card.removeAttribute('data-st-shorts-row');
        clearShortsAttrsInside(card);
        markShortThumbnailContainer(card);
        if (
          rowParent.getAttribute('data-st-shorts-row-flatten') !== '1' &&
          !rowParent.closest('[data-st-shorts-row="1"]') &&
          rowParent.getAttribute('data-st-shorts-row') !== '1'
        ) {
          rowParent.setAttribute('data-st-shorts-row', '1');
        }
      } else {
        if (sn.getAttribute('data-st-short-item') !== '1') sn.setAttribute('data-st-short-item', '1');
        if (sn.hasAttribute('data-st-shorts-row')) sn.removeAttribute('data-st-shorts-row');
        markShortThumbnailContainer(sn);
      }
    }
    scanShortsLinksFallback();
    clearStaleShortsRowAttrs();
  }

  function scanSinglePosterCards() {
    if (!document.body) return;
    var candidateLists = document.querySelectorAll(
      'ytm-rich-grid-renderer #contents, ytm-rich-grid-renderer .rich-grid-contents, ytm-rich-grid-renderer > lazy-list, ytm-section-list-renderer > lazy-list, ytm-item-section-renderer > lazy-list, ytm-item-section-renderer > #contents, ytm-item-section-renderer .item-section-renderer-contents, ytm-watch-next-secondary-results-renderer > lazy-list, ytm-watch-next-secondary-results-renderer #contents'
    );
    for (var j = 0; j < candidateLists.length; j++) {
      var list = candidateLists[j];
      if (!list || isInsideExcludedSection(list)) continue;
      if (list.getAttribute('data-st-shorts-row') === '1' || list.closest('[data-st-shorts-shelf="1"]')) continue;
      if (isWatchPage() && !list.closest('ytm-watch-next-secondary-results-renderer, #related')) {
        if (list.hasAttribute('data-st-single-list')) list.removeAttribute('data-st-single-list');
        continue;
      }
      var kids = list.children;
      if (!kids || kids.length === 0) continue;
      var regularVideoCount = 0;
      for (var k = 0; k < kids.length; k++) {
        var child = kids[k];
        if (!child || !child.tagName) continue;
        var ctag = child.tagName.toLowerCase();
        if (isShortElement(child) || (child.querySelector && child.querySelector('ytm-reel-shelf-renderer, grid-shelf-view-model'))) {
          if (child.hasAttribute('data-st-poster-card')) child.removeAttribute('data-st-poster-card');
          continue;
        }
        if (VIDEO_CARD_TAGS[ctag] || hasRegularWatchLink(child)) {
          if (ctag === 'ytm-item-section-renderer' || ctag === 'ytm-rich-section-renderer' || ctag === 'ytm-compact-channel-renderer') continue;
          if (child.getAttribute('data-st-poster-card') !== '1') child.setAttribute('data-st-poster-card', '1');
          upgradeThumbnailSharpness(child);
          regularVideoCount++;
        }
      }
      if (regularVideoCount >= 1) {
        if (list.getAttribute('data-st-single-list') !== '1') list.setAttribute('data-st-single-list', '1');
      } else {
        if (list.hasAttribute('data-st-single-list')) list.removeAttribute('data-st-single-list');
      }
    }

    var deferThumbUpgrade = isVideoStartingOnWatch();
    var explicitCards = document.querySelectorAll(
      'ytm-rich-item-renderer, ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-compact-radio-renderer, ytm-compact-playlist-renderer, ytm-radio-renderer, ytm-playlist-renderer, yt-lockup-view-model, ytm-lockup-view-model'
    );
    var cardsToMark = [];
    var scannedToMark = [];
    for (var i = 0; i < explicitCards.length; i++) {
      var card = explicitCards[i];
      if (!card || isInsideExcludedSection(card) || isShortElement(card)) continue;
      if (isWatchPage() && !card.closest('ytm-watch-next-secondary-results-renderer, #related')) continue;
      if (card.closest('ytm-horizontal-list-renderer, yt-horizontal-list-renderer, ytm-reel-shelf-renderer, [data-st-shorts-shelf="1"], [data-st-shorts-row="1"]')) continue;
      if (card.getAttribute('data-st-poster-card') !== '1') cardsToMark.push(card);
      if (!deferThumbUpgrade) upgradeThumbnailSharpness(card);
      if (card.getAttribute('data-st-poster-scanned') === '1') continue;
      scannedToMark.push(card);
    }
    // Batch DOM attribute writes to avoid forced layout thrashing on both SonTube and SonTube Lite
    for (var cm = 0; cm < cardsToMark.length; cm++) {
      cardsToMark[cm].setAttribute('data-st-poster-card', '1');
    }
    for (var sm = 0; sm < scannedToMark.length; sm++) {
      scannedToMark[sm].setAttribute('data-st-poster-scanned', '1');
    }
  }

  function applyBigScreenMode(force) {
    if (window.__tfInBg || window.__stInPopup || (!force && isLiteScrolling)) return;
    var root = document.documentElement;
    if (!root) return;
    ensureStyles();

    if (window.__stInFullscreen) return;
    if (isShortsPlayerPage()) {
      if (root.hasAttribute('data-st-shorts-single-row')) root.removeAttribute('data-st-shorts-single-row');
      if (root.hasAttribute('data-st-single-poster')) root.removeAttribute('data-st-single-poster');
      applySpoofedOrientation(false);
      return;
    }

    var isLiteMode = !!(window.__tfCfg && window.__tfCfg.lite);
    if (root.getAttribute('data-st-shorts-single-row') !== '1') {
      root.setAttribute('data-st-shorts-single-row', '1');
    }
    if (!isLiteMode || !isWatchPage()) {
      scanShortsSingleRow();
    }

    if (root.getAttribute('data-st-single-poster') !== '1') root.setAttribute('data-st-single-poster', '1');
    applySpoofedOrientation(isLandscapeRequested());
    scanSinglePosterCards();
  }

  window.__stSyncBigScreen = function() { applyBigScreenMode(true); };

  function scheduleSync(withLatePass) {
    if (resizeTimer) clearTimeout(resizeTimer);
    resizeTimer = setTimeout(function() {
      resizeTimer = null;
      applyBigScreenMode(false);
    }, 120);
    if (withLatePass) {
      if (delayedTimer) clearTimeout(delayedTimer);
      delayedTimer = setTimeout(function() {
        delayedTimer = null;
        applyBigScreenMode(false);
      }, 520);
    }
  }

  applyBigScreenMode(true);
  window.addEventListener('resize', function() { if (!isDispatchingOrientation) scheduleSync(false); }, { passive: true });
  window.addEventListener('orientationchange', function() { if (!isDispatchingOrientation) scheduleSync(false); }, { passive: true });
  ['yt-navigate-finish', 'yt-page-data-updated', 'popstate', 'DOMContentLoaded', 'load'].forEach(function(ev) {
    window.addEventListener(ev, function() {
      if (ev === 'yt-navigate-finish') highPriorityThumbCount = 0;
      scheduleSync(ev === 'yt-navigate-finish' || ev === 'yt-page-data-updated' || ev === 'load');
    }, { passive: true });
  });
  document.addEventListener('playing', function(e) {
    if (e.target && e.target.tagName === 'VIDEO' && isWatchPage()) scheduleSync(false);
  }, true);
  var isLiteScrolling = false;
  var liteScrollEndTimer = null;
  try {
    window.addEventListener('scroll', function() {
      isLiteScrolling = true;
      if (liteScrollEndTimer) clearTimeout(liteScrollEndTimer);
      liteScrollEndTimer = setTimeout(function() {
        liteScrollEndTimer = null;
        isLiteScrolling = false;
      }, 250);
    }, { passive: true });
    var shortGridObsTimer = null;
    var onFeedMutated = function(mutations) {
      if (window.__tfInBg || window.__stInFullscreen || window.__stInPopup || isShortsPlayerPage() || isLiteScrolling) return;
      var lite = !!(window.__tfCfg && window.__tfCfg.lite);
      var hasRelevantAdded = false;
      for (var mi = 0; mi < mutations.length; mi++) {
        var mut = mutations[mi];
        if (!mut.addedNodes || mut.addedNodes.length === 0) continue;
        var tgt = mut.target;
        if (tgt && tgt.closest && (tgt.closest('#movie_player, .html5-video-player') || tgt.closest('#st-audio-overlay, #st-player-loader, #st-topbar-actions, #st-topbar-settings, ytm-comments-section-renderer'))) continue;
        for (var ai = 0; ai < mutations[mi].addedNodes.length; ai++) {
          if (mutations[mi].addedNodes[ai] && mutations[mi].addedNodes[ai].nodeType === 1) {
            hasRelevantAdded = true;
            break;
          }
        }
        if (hasRelevantAdded) break;
      }
      if (!hasRelevantAdded) return;
      if (shortGridObsTimer) clearTimeout(shortGridObsTimer);
      var obsDelay = isVideoStartingOnWatch() ? (lite ? 1200 : 900) : (lite ? 650 : 220);
      shortGridObsTimer = setTimeout(function() {
        shortGridObsTimer = null;
        if (!window.__tfInBg && !isShortsPlayerPage() && !isLiteScrolling) applyBigScreenMode(false);
      }, obsDelay);
    };
    if (window.__stRegisterFeedObserver) {
      window.__stRegisterFeedObserver(onFeedMutated);
    } else {
      var shortGridObs = new MutationObserver(onFeedMutated);
      if (document.body) shortGridObs.observe(document.body, { childList: true, subtree: true });
      else document.addEventListener('DOMContentLoaded', function() {
        if (document.body) shortGridObs.observe(document.body, { childList: true, subtree: true });
      }, { once: true });
    }
  } catch (e) {}
})();
