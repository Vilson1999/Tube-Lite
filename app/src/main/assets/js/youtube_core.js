(function(){
  window.__tfCfg = /*__TF_CFG__*/;
  if (typeof window.__stDataSaver === 'undefined') {
    window.__stDataSaver = !!(window.__tfCfg && window.__tfCfg.dataSaver);
  }
  if (window.__tfInstalled) {
    if (window.__tfSync) window.__tfSync();
    return;
  }
  window.__tfInstalled = true;

  var isYT = /(^|\.)youtube\.com$/i.test(location.hostname);
  var lastHex = '';
  var lastDark = null;
  var lastAppliedTheme = null;
  var themeSwitchTimer = null;
  var lastPlayKey = '';
  var savedMuted = null;
  var savedVolume = null;
  var lastSkippedTime = 0;
  var lastShortSkipTime = 0;
  var autoPlayedVid = '';
  var lastPlayAttemptAt = 0;
  var playInFlight = false;
  var lastTopbarContrastKey = '';
  var htmlObsTimer = null;
  var lastAdMediaKey = '';
  var userMutedVid = '';
  var fastAdTimer = null;
  var fastAdTicks = 0;
  var playerObs = null;
  var observedPlayer = null;
  var observedVideo = null;
  var pendingAdCount = 0;
  var reportTimer = null;

  var SVG_NS = 'http://www.w3.org/2000/svg';
  var PATH_BOOKMARKS = 'M17 3H7c-1.1 0-2 .9-2 2v16l7-3 7 3V5c0-1.1-.9-2-2-2zm0 15l-5-2.18L7 18V5h10v13z';
  var PATH_SETTINGS = 'M19.14 12.94c.04-.31.06-.63.06-.94s-.02-.63-.06-.94l2.03-1.58a.5.5 0 0 0 .12-.64l-1.92-3.32a.5.5 0 0 0-.6-.22l-2.39.96a7.03 7.03 0 0 0-1.62-.94l-.36-2.54a.49.49 0 0 0-.49-.41h-3.84a.49.49 0 0 0-.49.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96a.5.5 0 0 0-.6.22L2.71 8.84a.5.5 0 0 0 .12.64l2.03 1.58c-.04.31-.06.63-.06.94s.02.63.06.94l-2.03 1.58a.5.5 0 0 0-.12.64l1.92 3.32c.13.22.39.3.6.22l2.39-.96c.49.37 1.03.7 1.62.94l.36 2.54c.05.24.25.41.49.41h3.84c.24 0 .44-.17.49-.41l.36-2.54c.59-.24 1.13-.57 1.62-.94l2.39.96c.22.08.47 0 .6-.22l1.92-3.32a.5.5 0 0 0-.12-.64l-2.03-1.58zM12 15.5a3.5 3.5 0 1 1 0-7 3.5 3.5 0 0 1 0 7z';
  var searchHideTimer = null;

  function addBlocked(n) {
    if (n <= 0) return;
    pendingAdCount += n;
    if (!reportTimer) {
      reportTimer = setTimeout(function() {
        var c = pendingAdCount;
        pendingAdCount = 0;
        reportTimer = null;
        try {
          if (c > 0 && window.TubeFlowBridge && window.TubeFlowBridge.onAdBlocked) {
            window.TubeFlowBridge.onAdBlocked(c);
          }
        } catch (e) {}
      }, 600);
    }
  }

  // ---- 1. Continuous Fullscreen, Audio Mode & B play Shield ----
  function shouldKeepAlive() {
    if ((location.pathname || '').indexOf('/shorts') === 0) return false;
    if (window.__stInPopup || window.__stMiniAudio || window.__stInFullscreen || document.fullscreenElement || document.webkitFullscreenElement) return true;
    var c = window.__tfCfg;
    var bgAllowed = !!(window.__stAudio || window.__stBPlay || (c && (c.audio || c.bgPlay)));
    if (!window.__tfInBg) {
      return false;
    }
    return bgAllowed;
  }
  try {
    var origHidden = Object.getOwnPropertyDescriptor(Document.prototype, 'hidden');
    var origVis = Object.getOwnPropertyDescriptor(Document.prototype, 'visibilityState');
    Object.defineProperty(document, 'hidden', {
      configurable: true,
      get: function() {
        return shouldKeepAlive() ? false : (origHidden ? origHidden.get.call(document) : false);
      }
    });
    Object.defineProperty(document, 'visibilityState', {
      configurable: true,
      get: function() {
        return shouldKeepAlive() ? 'visible' : (origVis ? origVis.get.call(document) : 'visible');
      }
    });
    ['visibilitychange', 'webkitvisibilitychange', 'pagehide', 'blur'].forEach(function(ev) {
      window.addEventListener(ev, function(e) {
        if (shouldKeepAlive()) e.stopImmediatePropagation();
      }, true);
      document.addEventListener(ev, function(e) {
        if (shouldKeepAlive()) e.stopImmediatePropagation();
      }, true);
    });
  } catch (e) {}

  // ---- 2. Theme, Watch Topbar Hide & System Bar Sync ----
  function rgbToHex(s) {
    if (!s) return null;
    s = s.trim();
    if (/^#[0-9a-f]{6}$/i.test(s)) return s.toLowerCase();
    var m = s.match(/rgba?\((\d+),\s*(\d+),\s*(\d+)(?:,\s*([0-9.]+))?\)/);
    if (!m) return null;
    if (m[4] !== undefined && parseFloat(m[4]) === 0) return null;
    function h(x) { var v = parseInt(x, 10).toString(16); return v.length === 1 ? '0' + v : v; }
    return '#' + h(m[1]) + h(m[2]) + h(m[3]);
  }

  function isHexDark(hex) {
    if (!hex || hex.length !== 7) return false;
    var r = parseInt(hex.substr(1, 2), 16);
    var g = parseInt(hex.substr(3, 2), 16);
    var b = parseInt(hex.substr(5, 2), 16);
    return (0.299 * r + 0.587 * g + 0.114 * b) < 128;
  }

  function setPrefDark(wantDark) {
    try {
      var target = wantDark ? 'f6=400' : 'f6=80000';
      var ck = document.cookie || '';
      var m = ck.match(/PREF=([^;]+)/);
      var pref = m ? m[1] : '';
      var f6m = pref.match(/f6=([0-9a-fA-F]+)/);
      if (f6m) {
        var val = parseInt(f6m[1], 16);
        var hasDark = (val & 0x400) !== 0;
        var hasLight = (val & 0x80000) !== 0;
        if ((wantDark && hasDark) || (!wantDark && !hasDark && hasLight)) return;
      }
      if (!pref) pref = target;
      else if (/f6=[0-9a-fA-F]+/.test(pref)) pref = pref.replace(/f6=[0-9a-fA-F]+/, target);
      else pref = pref + '&' + target;
      document.cookie = 'PREF=' + pref + '; domain=.youtube.com; path=/; max-age=31536000; SameSite=Lax; Secure';
    } catch (e) {}
  }

  function ensureThemeCss() {
    if (!isYT) return;
    var id = 'st-theme-fix-css';
    if (document.getElementById(id)) return;
    var st = document.createElement('style');
    st.id = id;
    st.textContent = [
      'html.st-theme-switching *,html.st-theme-switching *::before,html.st-theme-switching *::after{transition:none !important;animation-duration:0ms !important;}',
      'html[data-st-theme="dark"],html[data-st-theme="dark"] body,html[data-st-theme="dark"] ytm-app,html[data-st-theme="dark"] ytd-app{background-color:#0f0f0f !important;color:#f1f1f1 !important;color-scheme:dark !important;--yt-spec-base-background:#0f0f0f !important;--yt-spec-raised-background:#212121 !important;--yt-spec-menu-background:#282828 !important;--yt-spec-brand-background-primary:#0f0f0f !important;--yt-spec-brand-background-solid:#0f0f0f !important;--yt-spec-static-overlay-background-solid:#0f0f0f !important;--yt-spec-general-background-a:#0f0f0f !important;--yt-spec-general-background-b:#0f0f0f !important;--yt-spec-text-primary:#f1f1f1 !important;--yt-spec-text-secondary:#aaaaaa !important;--yt-spec-icon-active-other:#f1f1f1 !important;--yt-spec-icon-inactive:#aaaaaa !important;--yt-spec-outline:rgba(255,255,255,0.2) !important;--yt-spec-10-percent-layer:rgba(255,255,255,0.1) !important;}',
      'html[data-st-theme="light"],html[data-st-theme="light"] body,html[data-st-theme="light"] ytm-app,html[data-st-theme="light"] ytd-app{background-color:#ffffff !important;color:#0f0f0f !important;color-scheme:light !important;--yt-spec-base-background:#ffffff !important;--yt-spec-raised-background:#ffffff !important;--yt-spec-menu-background:#ffffff !important;--yt-spec-brand-background-primary:#ffffff !important;--yt-spec-brand-background-solid:#ffffff !important;--yt-spec-static-overlay-background-solid:#ffffff !important;--yt-spec-general-background-a:#ffffff !important;--yt-spec-general-background-b:#f8f8f8 !important;--yt-spec-text-primary:#0f0f0f !important;--yt-spec-text-secondary:#606060 !important;--yt-spec-icon-active-other:#0f0f0f !important;--yt-spec-icon-inactive:#606060 !important;--yt-spec-outline:rgba(0,0,0,0.1) !important;--yt-spec-10-percent-layer:rgba(0,0,0,0.05) !important;}',
      /* Instant YouTube bottom bar & topbar theme sync (zero transition or backdrop-filter lag) */
      'ytm-pivot-bar-renderer,ytm-pivot-bar-renderer *,ytm-pivot-bar-item-renderer,ytm-pivot-bar-item-renderer *{transition:none !important;animation-duration:0ms !important;}',
      'html[data-st-theme="dark"] ytm-pivot-bar-renderer{background:#0f0f0f !important;background-color:#0f0f0f !important;color:#f1f1f1 !important;border-top-color:rgba(255,255,255,0.12) !important;backdrop-filter:none !important;-webkit-backdrop-filter:none !important;}',
      'html[data-st-theme="light"] ytm-pivot-bar-renderer{background:#ffffff !important;background-color:#ffffff !important;color:#0f0f0f !important;border-top-color:rgba(0,0,0,0.1) !important;backdrop-filter:none !important;-webkit-backdrop-filter:none !important;}',
      'html[data-st-theme="dark"] ytm-pivot-bar-renderer .pivot-bar-item-tab,html[data-st-theme="dark"] ytm-pivot-bar-renderer ytm-pivot-bar-item-renderer,html[data-st-theme="dark"] ytm-pivot-bar-renderer .pivot-bar-item-title,html[data-st-theme="dark"] ytm-pivot-bar-renderer c3-icon,html[data-st-theme="dark"] ytm-pivot-bar-renderer svg{color:#f1f1f1 !important;background-color:transparent !important;}',
      'html[data-st-theme="light"] ytm-pivot-bar-renderer .pivot-bar-item-tab,html[data-st-theme="light"] ytm-pivot-bar-renderer ytm-pivot-bar-item-renderer,html[data-st-theme="light"] ytm-pivot-bar-renderer .pivot-bar-item-title,html[data-st-theme="light"] ytm-pivot-bar-renderer c3-icon,html[data-st-theme="light"] ytm-pivot-bar-renderer svg{color:#0f0f0f !important;background-color:transparent !important;}',
      'html[data-st-theme="dark"] ytm-pivot-bar-renderer svg path:not([fill="none"]),html[data-st-theme="dark"] ytm-pivot-bar-renderer svg polygon:not([fill="none"]),html[data-st-theme="dark"] ytm-pivot-bar-renderer svg circle:not([fill="none"]),html[data-st-theme="dark"] ytm-pivot-bar-renderer svg rect:not([fill="none"]){fill:#f1f1f1 !important;}',
      'html[data-st-theme="light"] ytm-pivot-bar-renderer svg path:not([fill="none"]),html[data-st-theme="light"] ytm-pivot-bar-renderer svg polygon:not([fill="none"]),html[data-st-theme="light"] ytm-pivot-bar-renderer svg circle:not([fill="none"]),html[data-st-theme="light"] ytm-pivot-bar-renderer svg rect:not([fill="none"]){fill:#0f0f0f !important;}',
      'html[data-st-theme="dark"] ytm-pivot-bar-renderer svg [stroke]:not([stroke="none"]){stroke:#f1f1f1 !important;}',
      'html[data-st-theme="light"] ytm-pivot-bar-renderer svg [stroke]:not([stroke="none"]){stroke:#0f0f0f !important;}',
      'html[data-st-theme="dark"] ytm-mobile-topbar-renderer,html[data-st-theme="dark"] ytm-mobile-topbar-renderer header.mobile-topbar-header,html[data-st-theme="dark"] #masthead-container ytd-masthead{background-color:#0f0f0f !important;backdrop-filter:none !important;-webkit-backdrop-filter:none !important;}',
      'html[data-st-theme="light"] ytm-mobile-topbar-renderer,html[data-st-theme="light"] ytm-mobile-topbar-renderer header.mobile-topbar-header,html[data-st-theme="light"] #masthead-container ytd-masthead{background-color:#ffffff !important;backdrop-filter:none !important;-webkit-backdrop-filter:none !important;}',
      /* Always turn off YouTube Ambient / Cinematic Mode across both variants and themes */
      '#cinematics,#cinematics-container,ytd-watch-flexy #cinematics,.ytp-cinematic-container,ytm-cinematic-container-renderer,ytd-cinematic-container-renderer,.cinematic-container,.ambient-mode-canvas,.ytp-ambient-mode,.ytp-cinematic-background,#cinematics canvas,.ytp-cinematic-canvas{display:none !important;visibility:hidden !important;opacity:0 !important;width:0 !important;height:0 !important;max-height:0 !important;pointer-events:none !important;}',
      /* Keep YouTube topbar wordmark & icons crisp and never hidden against light or dark topbars */
      'html[data-st-topbar-dark="0"] ytm-mobile-topbar-renderer,html[data-st-topbar-dark="0"] ytm-mobile-topbar-renderer header,html[data-st-topbar-dark="0"] ytm-mobile-topbar-renderer .mobile-topbar-header-endpoint,html[data-st-topbar-dark="0"] ytm-mobile-topbar-renderer .mobile-topbar-header-content,html[data-st-topbar-dark="0"] ytm-mobile-topbar-renderer button,html[data-st-topbar-dark="0"] ytm-mobile-topbar-renderer a,html[data-st-topbar-dark="0"] ytm-mobile-topbar-renderer c3-icon,html[data-st-topbar-dark="0"] ytm-mobile-topbar-renderer ytm-logo,html[data-st-topbar-dark="0"] #masthead-container,html[data-st-topbar-dark="0"] #masthead-container button,html[data-st-topbar-dark="0"] #masthead-container yt-icon,html[data-st-topbar-dark="0"] #masthead-container ytd-topbar-logo-renderer{color:#0f0f0f !important;}',
      'html[data-st-topbar-dark="1"] ytm-mobile-topbar-renderer,html[data-st-topbar-dark="1"] ytm-mobile-topbar-renderer header,html[data-st-topbar-dark="1"] ytm-mobile-topbar-renderer .mobile-topbar-header-endpoint,html[data-st-topbar-dark="1"] ytm-mobile-topbar-renderer .mobile-topbar-header-content,html[data-st-topbar-dark="1"] ytm-mobile-topbar-renderer button,html[data-st-topbar-dark="1"] ytm-mobile-topbar-renderer a,html[data-st-topbar-dark="1"] ytm-mobile-topbar-renderer c3-icon,html[data-st-topbar-dark="1"] ytm-mobile-topbar-renderer ytm-logo,html[data-st-topbar-dark="1"] #masthead-container,html[data-st-topbar-dark="1"] #masthead-container button,html[data-st-topbar-dark="1"] #masthead-container yt-icon,html[data-st-topbar-dark="1"] #masthead-container ytd-topbar-logo-renderer{color:#ffffff !important;}',
      'html[data-st-topbar-dark="0"] ytm-mobile-topbar-renderer [data-st-tb-fg="1"],html[data-st-topbar-dark="0"] #masthead-container [data-st-tb-fg="1"]{fill:#0f0f0f !important;color:#0f0f0f !important;}',
      'html[data-st-topbar-dark="1"] ytm-mobile-topbar-renderer [data-st-tb-fg="1"],html[data-st-topbar-dark="1"] #masthead-container [data-st-tb-fg="1"]{fill:#ffffff !important;color:#ffffff !important;}',
      'html[data-st-topbar-dark="0"] ytm-mobile-topbar-renderer [data-st-tb-stroke="1"],html[data-st-topbar-dark="0"] #masthead-container [data-st-tb-stroke="1"]{stroke:#0f0f0f !important;color:#0f0f0f !important;}',
      'html[data-st-topbar-dark="1"] ytm-mobile-topbar-renderer [data-st-tb-stroke="1"],html[data-st-topbar-dark="1"] #masthead-container [data-st-tb-stroke="1"]{stroke:#ffffff !important;color:#ffffff !important;}',
      /* Custom Home/browse topbar actions (Bookmarks before Search, Settings after Search; hidden while searching/typing) */
      '#st-topbar-actions{display:inline-flex !important;align-items:center !important;justify-content:center !important;gap:2px !important;margin:0 2px 0 0 !important;padding:0 !important;flex:0 0 auto !important;vertical-align:middle !important;}',
      '.st-tb-btn{display:inline-flex !important;align-items:center !important;justify-content:center !important;width:36px !important;height:36px !important;min-width:36px !important;min-height:36px !important;padding:0 !important;margin:0 !important;border:none !important;border-radius:50% !important;background:transparent !important;cursor:pointer !important;-webkit-tap-highlight-color:transparent !important;position:relative !important;flex:0 0 auto !important;outline:none !important;}',
      '.st-tb-btn:active{transform:scale(0.92);}',
      '.st-tb-btn svg{width:22px !important;height:22px !important;fill:currentColor !important;display:block !important;pointer-events:none !important;}',
      'html[data-st-topbar-dark="0"] .st-tb-btn{color:#0f0f0f !important;}',
      'html[data-st-topbar-dark="1"] .st-tb-btn{color:#ffffff !important;}',
      'html.st-searching #st-topbar-actions,html.st-searching #st-topbar-bookmarks,html.st-searching #st-topbar-settings{display:none !important;visibility:hidden !important;pointer-events:none !important;}',
      /* Hide inline autoplay preview videos on Home/Search when Data Saver is active */
      'html[data-st-data-saver="1"] ytm-video-with-context-renderer video,html[data-st-data-saver="1"] ytd-rich-item-renderer video{display:none !important;visibility:hidden !important;opacity:0 !important;}',
      /* Hide YouTube topbar strictly on playing screen (/watch, /live/) and shift video cleanly to the top edge */
      'html[data-st-hide-watch-topbar="1"]{--ytd-masthead-height:0px !important;--ytd-toolbar-height:0px !important;--header-height:0px !important;--ytm-mobile-topbar-height:0px !important;--yt-mobile-topbar-height:0px !important;--mobile-topbar-height:0px !important;--header-bar-height:0px !important;--yt-spec-topbar-height:0px !important;--topbar-height:0px !important;--sticky-player-top:0px !important;}',
      'html[data-st-hide-watch-topbar="1"] ytm-mobile-topbar-renderer,html[data-st-hide-watch-topbar="1"] header.mobile-topbar-header,html[data-st-hide-watch-topbar="1"] .mobile-topbar-header,html[data-st-hide-watch-topbar="1"] .mobile-topbar-header-background,html[data-st-hide-watch-topbar="1"] .mobile-topbar-background,html[data-st-hide-watch-topbar="1"] .mobile-topbar-header-content,html[data-st-hide-watch-topbar="1"] .mobile-topbar-header-spacer,html[data-st-hide-watch-topbar="1"] ytm-header-bar,html[data-st-hide-watch-topbar="1"] header.header-bar,html[data-st-hide-watch-topbar="1"] .header-bar,html[data-st-hide-watch-topbar="1"] ytm-topbar-header-renderer,html[data-st-hide-watch-topbar="1"] #masthead-container,html[data-st-hide-watch-topbar="1"] ytd-masthead,html[data-st-hide-watch-topbar="1"] #header-bar,html[data-st-hide-watch-topbar="1"] [data-st-watch-top-hidden="1"]{display:none !important;height:0 !important;min-height:0 !important;max-height:0 !important;margin:0 !important;padding:0 !important;overflow:hidden !important;visibility:hidden !important;pointer-events:none !important;opacity:0 !important;}',
      'html[data-st-hide-watch-topbar="1"] ytm-app::before,html[data-st-hide-watch-topbar="1"] ytm-watch::before,html[data-st-hide-watch-topbar="1"] #app::before{display:none !important;height:0 !important;content:none !important;}',
      'html[data-st-hide-watch-topbar="1"] body,html[data-st-hide-watch-topbar="1"] ytm-app,html[data-st-hide-watch-topbar="1"] ytd-app,html[data-st-hide-watch-topbar="1"] ytm-watch,html[data-st-hide-watch-topbar="1"] .page-container,html[data-st-hide-watch-topbar="1"] ytd-page-manager,html[data-st-hide-watch-topbar="1"] #page-manager,html[data-st-hide-watch-topbar="1"] #player-container-id,html[data-st-hide-watch-topbar="1"] ytm-player,html[data-st-hide-watch-topbar="1"] .player-container,html[data-st-hide-watch-topbar="1"] #player,html[data-st-hide-watch-topbar="1"] #sticky-player,html[data-st-hide-watch-topbar="1"] ytm-watch .sticky-player,html[data-st-hide-watch-topbar="1"] #movie_player{padding-top:0 !important;margin-top:0 !important;top:0 !important;}',
      /* Hide YouTube topbar on Shorts (both Lite & Standard) and force dark backdrop/bottom bar */
      'html[data-st-hide-shorts-topbar="1"]{--ytd-masthead-height:0px !important;--ytd-toolbar-height:0px !important;--header-height:0px !important;--ytm-mobile-topbar-height:0px !important;--yt-mobile-topbar-height:0px !important;--mobile-topbar-height:0px !important;--header-bar-height:0px !important;--yt-spec-topbar-height:0px !important;--topbar-height:0px !important;}',
      'html[data-st-hide-shorts-topbar="1"] ytm-mobile-topbar-renderer,html[data-st-hide-shorts-topbar="1"]:not([data-st-shorts-controls="1"]) header.mobile-topbar-header,html[data-st-hide-shorts-topbar="1"]:not([data-st-shorts-controls="1"]) .mobile-topbar-header,html[data-st-hide-shorts-topbar="1"]:not([data-st-shorts-controls="1"]) .mobile-topbar-header-background,html[data-st-hide-shorts-topbar="1"]:not([data-st-shorts-controls="1"]) .mobile-topbar-background,html[data-st-hide-shorts-topbar="1"]:not([data-st-shorts-controls="1"]) .mobile-topbar-header-content,html[data-st-hide-shorts-topbar="1"]:not([data-st-shorts-controls="1"]) .mobile-topbar-header-spacer,html[data-st-hide-shorts-topbar="1"]:not([data-st-shorts-controls="1"]) ytm-header-bar,html[data-st-hide-shorts-topbar="1"]:not([data-st-shorts-controls="1"]) header.header-bar,html[data-st-hide-shorts-topbar="1"]:not([data-st-shorts-controls="1"]) .header-bar,html[data-st-hide-shorts-topbar="1"]:not([data-st-shorts-controls="1"]) ytm-topbar-header-renderer,html[data-st-hide-shorts-topbar="1"] #masthead-container,html[data-st-hide-shorts-topbar="1"] ytd-masthead,html[data-st-hide-shorts-topbar="1"]:not([data-st-shorts-controls="1"]) #header-bar,html[data-st-hide-shorts-topbar="1"] [data-st-watch-top-hidden="1"],html[data-st-hide-shorts-topbar="1"] #st-topbar-actions,html[data-st-hide-shorts-topbar="1"] #st-topbar-bookmarks,html[data-st-hide-shorts-topbar="1"] #st-topbar-settings{display:none !important;height:0 !important;min-height:0 !important;max-height:0 !important;margin:0 !important;padding:0 !important;overflow:hidden !important;visibility:hidden !important;pointer-events:none !important;opacity:0 !important;}',
      'html[data-st-hide-shorts-topbar="1"][data-st-shorts-controls="1"] ytm-mobile-topbar-renderer,html[data-st-hide-shorts-topbar="1"][data-st-shorts-controls="1"] header.mobile-topbar-header,html[data-st-hide-shorts-topbar="1"][data-st-shorts-controls="1"] .mobile-topbar-header{display:flex !important;position:fixed !important;top:0 !important;left:0 !important;right:0 !important;height:auto !important;min-height:48px !important;max-height:none !important;visibility:visible !important;opacity:1 !important;pointer-events:auto !important;background:transparent !important;background-color:transparent !important;color:#ffffff !important;box-shadow:none !important;z-index:25 !important;}',
      'html[data-st-hide-shorts-topbar="1"][data-st-shorts-controls="1"] ytm-mobile-topbar-renderer ytm-home-logo,html[data-st-hide-shorts-topbar="1"][data-st-shorts-controls="1"] ytm-mobile-topbar-renderer #logo{display:none !important;}',
      'html[data-st-hide-shorts-topbar="1"][data-st-shorts-controls="1"] ytm-mobile-topbar-renderer button,html[data-st-hide-shorts-topbar="1"][data-st-shorts-controls="1"] ytm-mobile-topbar-renderer svg,html[data-st-hide-shorts-topbar="1"][data-st-shorts-controls="1"] ytm-reel-player-header-renderer button,html[data-st-hide-shorts-topbar="1"][data-st-shorts-controls="1"] ytm-reel-player-header-renderer svg{color:#ffffff !important;fill:#ffffff !important;opacity:1 !important;visibility:visible !important;}',
      'html[data-st-hide-shorts-topbar="1"][data-st-shorts-controls="1"] ytm-reel-player-header-renderer,html[data-st-hide-shorts-topbar="1"][data-st-shorts-controls="1"] ytm-reel-player-overlay-renderer{visibility:visible !important;z-index:24 !important;}',
      '#st-shorts-lite-topbar{position:fixed !important;top:0 !important;left:0 !important;right:0 !important;height:52px !important;display:flex !important;align-items:center !important;justify-content:space-between !important;padding:0 4px !important;box-sizing:border-box !important;z-index:9999 !important;pointer-events:none !important;background:transparent !important;}',
      '#st-shorts-lite-topbar .st-shorts-group{display:inline-flex !important;align-items:center !important;gap:0 !important;pointer-events:auto !important;}',
      '#st-shorts-lite-topbar .st-shorts-btn{width:48px !important;height:48px !important;min-width:48px !important;min-height:48px !important;border:none !important;background:transparent !important;color:#ffffff !important;display:inline-flex !important;align-items:center !important;justify-content:center !important;padding:0 !important;margin:0 !important;cursor:pointer !important;pointer-events:auto !important;-webkit-tap-highlight-color:transparent !important;}',
      '#st-shorts-lite-topbar .st-shorts-btn:active{transform:scale(0.92);}',
      '#st-shorts-lite-topbar .st-shorts-btn svg{width:24px !important;height:24px !important;fill:#ffffff !important;pointer-events:none !important;}',
      'html[data-st-hide-shorts-topbar="1"] body,html[data-st-hide-shorts-topbar="1"] ytm-app,html[data-st-hide-shorts-topbar="1"] ytd-app,html[data-st-hide-shorts-topbar="1"] ytm-shorts,html[data-st-hide-shorts-topbar="1"] .page-container,html[data-st-hide-shorts-topbar="1"] ytd-page-manager,html[data-st-hide-shorts-topbar="1"] #page-manager,html[data-st-hide-shorts-topbar="1"] #shorts-container{padding-top:0 !important;margin-top:0 !important;top:0 !important;background-color:#0f0f0f !important;}',
      'html[data-st-hide-shorts-topbar="1"],html[data-st-theme="light"][data-st-hide-shorts-topbar="1"],html[data-st-theme="light"][data-st-hide-shorts-topbar="1"] body,html[data-st-theme="light"][data-st-hide-shorts-topbar="1"] ytm-app,html[data-st-theme="light"][data-st-hide-shorts-topbar="1"] ytd-app{background-color:#0f0f0f !important;color-scheme:dark !important;}',
      'html[data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer,html[data-st-theme="light"][data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer{background:#0f0f0f !important;background-color:#0f0f0f !important;color:#f1f1f1 !important;border-top-color:rgba(255,255,255,0.12) !important;}',
      'html[data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer .pivot-bar-item-tab,html[data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer ytm-pivot-bar-item-renderer,html[data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer .pivot-bar-item-title,html[data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer c3-icon,html[data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer svg,html[data-st-theme="light"][data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer .pivot-bar-item-tab,html[data-st-theme="light"][data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer ytm-pivot-bar-item-renderer,html[data-st-theme="light"][data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer .pivot-bar-item-title,html[data-st-theme="light"][data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer c3-icon,html[data-st-theme="light"][data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer svg{color:#f1f1f1 !important;background-color:transparent !important;}',
      'html[data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer svg path:not([fill="none"]),html[data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer svg polygon:not([fill="none"]),html[data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer svg circle:not([fill="none"]),html[data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer svg rect:not([fill="none"]),html[data-st-theme="light"][data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer svg path:not([fill="none"]),html[data-st-theme="light"][data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer svg polygon:not([fill="none"]),html[data-st-theme="light"][data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer svg circle:not([fill="none"]),html[data-st-theme="light"][data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer svg rect:not([fill="none"]){fill:#f1f1f1 !important;}',
      'html[data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer svg [stroke]:not([stroke="none"]),html[data-st-theme="light"][data-st-hide-shorts-topbar="1"] ytm-pivot-bar-renderer svg [stroke]:not([stroke="none"]){stroke:#f1f1f1 !important;}'
    ].join('');
    (document.head || document.documentElement).appendChild(st);
  }

  function syncDataSaverAttr() {
    var root = document.documentElement;
    if (!root) return;
    if (window.__stDataSaver) {
      if (root.getAttribute('data-st-data-saver') !== '1') {
        root.setAttribute('data-st-data-saver', '1');
      }
      if (!isMediaPath()) {
        var previewVids = document.querySelectorAll('ytm-video-with-context-renderer video');
        for (var i = 0; i < previewVids.length; i++) {
          try { if (!previewVids[i].paused) previewVids[i].pause(); } catch (e) {}
        }
      }
    } else if (root.hasAttribute('data-st-data-saver')) {
      root.removeAttribute('data-st-data-saver');
    }
  }

  window.__stToggleDataSaver = function() {
    window.__stDataSaver = !window.__stDataSaver;
    if (window.__tfCfg) window.__tfCfg.dataSaver = !!window.__stDataSaver;
    syncDataSaverAttr();
    try {
      if (window.TubeFlowBridge && window.TubeFlowBridge.onDataSaverChanged) {
        window.TubeFlowBridge.onDataSaverChanged(!!window.__stDataSaver);
      }
    } catch (e) {}
    if (window.__stSyncWatchUI) window.__stSyncWatchUI();
  };

  function makeTopbarSvg(pathData) {
    var svg = document.createElementNS(SVG_NS, 'svg');
    svg.setAttribute('viewBox', '0 0 24 24');
    var p = document.createElementNS(SVG_NS, 'path');
    p.setAttribute('d', pathData);
    svg.appendChild(p);
    return svg;
  }

  function isEditableElement(el) {
    if (!el) return false;
    var tag = (el.tagName || '').toLowerCase();
    if (tag === 'textarea' || tag === 'select') return true;
    if (tag === 'input') {
      var t = (el.getAttribute('type') || 'text').toLowerCase();
      return t !== 'checkbox' && t !== 'radio' && t !== 'button' && t !== 'submit' && t !== 'reset' && t !== 'hidden' && t !== 'range' && t !== 'file';
    }
    return !!(el.isContentEditable || (el.getAttribute && (el.getAttribute('contenteditable') === 'true' || el.getAttribute('contenteditable') === '')));
  }

  function isSearchingOrTyping() {
    try {
      var active = document.activeElement;
      if (isEditableElement(active)) return true;
      if (document.querySelector(
        'ytm-mobile-topbar-renderer[mode="searching"], ytm-mobile-topbar-renderer.searching, header.search-bar-active, ytm-search-box.focused, ytm-search-box[opened], #search-form.focused'
      )) {
        return true;
      }
      var mobileInputs = document.querySelectorAll(
        'ytm-mobile-topbar-renderer input[name="search_query"], ytm-mobile-topbar-renderer input[type="search"], ytm-mobile-topbar-renderer form.search-bar-form input, ytm-mobile-topbar-renderer input.searchbox-input'
      );
      for (var i = 0; i < mobileInputs.length; i++) {
        if (mobileInputs[i] && mobileInputs[i].offsetParent !== null) return true;
      }
      var suggestions = document.querySelectorAll('ytm-searchbox-suggestions, .searchbox-suggestions, .gstl_50');
      for (var j = 0; j < suggestions.length; j++) {
        if (suggestions[j] && suggestions[j].offsetParent !== null) return true;
      }
    } catch (e) {}
    return false;
  }

  function syncSearchingState() {
    var root = document.documentElement;
    if (!root || !root.classList) return;
    var active = isSearchingOrTyping();
    if (active) {
      if (!root.classList.contains('st-searching')) root.classList.add('st-searching');
    } else {
      if (root.classList.contains('st-searching')) root.classList.remove('st-searching');
    }
  }

  function removeTopbarActions() {
    var existingWatch = document.getElementById('st-topbar-actions');
    if (existingWatch) existingWatch.remove();
    var existingSettings = document.getElementById('st-topbar-settings');
    if (existingSettings) existingSettings.remove();
  }

  var PATH_SHORTS_BACK = 'M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z';
  var PATH_SHORTS_SEARCH = 'M15.5 14h-.79l-.28-.27A6.471 6.471 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z';
  var PATH_SHORTS_MORE = 'M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z';

  function hasVisibleTopControl(selector) {
    try {
      var list = document.querySelectorAll(selector);
      for (var i = 0; i < list.length; i++) {
        var el = list[i];
        if (!el || (el.closest && el.closest('#st-shorts-lite-topbar'))) continue;
        if (el.offsetParent === null) continue;
        var r = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
        if (r && r.top >= -8 && r.top < 110 && r.width >= 16 && r.height >= 16) return true;
      }
    } catch (e) {}
    return false;
  }

  function removeShortsLiteTopbar() {
    var bar = document.getElementById('st-shorts-lite-topbar');
    if (bar) bar.remove();
  }

  function syncShortsLiteTopbar() {
    var cfg = window.__tfCfg || {};
    var wantLiteShortsBar = isShortsPath() && !!cfg.lite && !isSearchingOrTyping();
    if (!wantLiteShortsBar) {
      removeShortsLiteTopbar();
      return;
    }
    var hasBack = hasVisibleTopControl('button[aria-label*="Back" i], a[aria-label*="Back" i]');
    var hasSearch = hasVisibleTopControl('button[aria-label*="Search" i], a[aria-label*="Search" i], a[href*="/results"]');
    var hasMore = hasVisibleTopControl('button[aria-label*="More" i], button[aria-label*="Menu" i], ytm-menu-renderer button');
    if (hasBack && hasSearch && hasMore) {
      removeShortsLiteTopbar();
      return;
    }
    if (document.getElementById('st-shorts-lite-topbar')) return;
    var rootHost = document.body || document.documentElement;
    if (!rootHost) return;

    var bar = document.createElement('div');
    bar.id = 'st-shorts-lite-topbar';

    var leftGroup = document.createElement('div');
    leftGroup.className = 'st-shorts-group';
    var backBtn = document.createElement('button');
    backBtn.type = 'button';
    backBtn.id = 'st-shorts-back';
    backBtn.className = 'st-shorts-btn';
    backBtn.setAttribute('aria-label', 'Back');
    backBtn.appendChild(makeTopbarSvg(PATH_SHORTS_BACK));
    backBtn.addEventListener('click', function(e) {
      e.preventDefault();
      e.stopPropagation();
      if (history.length > 1) history.back();
      else location.href = 'https://m.youtube.com';
    });
    leftGroup.appendChild(backBtn);

    var rightGroup = document.createElement('div');
    rightGroup.className = 'st-shorts-group';
    var searchBtn = document.createElement('button');
    searchBtn.type = 'button';
    searchBtn.id = 'st-shorts-search';
    searchBtn.className = 'st-shorts-btn';
    searchBtn.setAttribute('aria-label', 'Search');
    searchBtn.appendChild(makeTopbarSvg(PATH_SHORTS_SEARCH));
    searchBtn.addEventListener('click', function(e) {
      e.preventDefault();
      e.stopPropagation();
      var nativeSearch = document.querySelector('ytm-mobile-topbar-renderer button[aria-label*="Search" i], ytm-search-box button, a[href*="/results"]');
      if (nativeSearch && typeof nativeSearch.click === 'function') {
        try { nativeSearch.click(); return; } catch (err) {}
      }
      location.href = 'https://m.youtube.com/results?search_query=';
    });

    var moreBtn = document.createElement('button');
    moreBtn.type = 'button';
    moreBtn.id = 'st-shorts-more';
    moreBtn.className = 'st-shorts-btn';
    moreBtn.setAttribute('aria-label', 'More options');
    moreBtn.appendChild(makeTopbarSvg(PATH_SHORTS_MORE));
    moreBtn.addEventListener('click', function(e) {
      e.preventDefault();
      e.stopPropagation();
      var nativeMore = document.querySelector(
        'ytm-reel-video-renderer[is-active] button[aria-label*="More" i], ytm-reel-video-renderer[is-active] button[aria-label*="Menu" i], ytm-reel-video-renderer[is-active] ytm-menu-renderer button, ytm-reel-player-header-renderer button[aria-label*="More" i], button[aria-label*="More actions" i]'
      );
      if (nativeMore && typeof nativeMore.click === 'function') {
        try { nativeMore.click(); return; } catch (err) {}
      }
      try {
        if (window.TubeFlowBridge && window.TubeFlowBridge.onOpenSettings) {
          window.TubeFlowBridge.onOpenSettings();
        }
      } catch (err) {}
    });

    rightGroup.appendChild(searchBtn);
    rightGroup.appendChild(moreBtn);
    bar.appendChild(leftGroup);
    bar.appendChild(rightGroup);
    rootHost.appendChild(bar);
  }

  function findSearchAnchorInTopbar(topbar) {
    if (!topbar) return null;
    var candidates = topbar.querySelectorAll(
      'button[aria-label*="Search" i], a[aria-label*="Search" i], a[href*="/results"], ytm-search-box button, .search-bar-button, #search-icon-legacy'
    );
    for (var i = 0; i < candidates.length; i++) {
      var el = candidates[i];
      if (!el || (el.closest && el.closest('#st-topbar-actions, #st-topbar-bookmarks, #st-topbar-settings'))) continue;
      if (el.offsetParent === null) continue;
      var anchor = el;
      var cur = el;
      while (cur && cur !== topbar && cur.parentElement && cur.parentElement !== topbar) {
        var pCls = (cur.parentElement.className || '');
        if (typeof pCls === 'string' && pCls.indexOf('mobile-topbar-header-content') !== -1) {
          anchor = cur;
          break;
        }
        cur = cur.parentElement;
      }
      if (anchor.parentElement) return anchor;
    }
    return null;
  }

  function createBookmarksWrap() {
    var wrap = document.createElement('div');
    wrap.id = 'st-topbar-actions';

    var bmBtn = document.createElement('button');
    bmBtn.type = 'button';
    bmBtn.id = 'st-topbar-bookmarks';
    bmBtn.className = 'st-tb-btn';
    bmBtn.setAttribute('aria-label', 'Watch Later');
    bmBtn.setAttribute('title', 'Watch Later');
    bmBtn.appendChild(makeTopbarSvg(PATH_BOOKMARKS));
    bmBtn.addEventListener('click', function(e) {
      e.preventDefault();
      e.stopPropagation();
      try {
        if (window.TubeFlowBridge && window.TubeFlowBridge.onOpenBookmarks) {
          window.TubeFlowBridge.onOpenBookmarks();
        }
      } catch (err) {}
    });

    wrap.appendChild(bmBtn);
    return wrap;
  }

  function createSettingsButton() {
    var setBtn = document.createElement('button');
    setBtn.type = 'button';
    setBtn.id = 'st-topbar-settings';
    setBtn.className = 'st-tb-btn';
    setBtn.setAttribute('aria-label', 'Settings');
    setBtn.setAttribute('title', 'Settings');
    setBtn.appendChild(makeTopbarSvg(PATH_SETTINGS));
    setBtn.addEventListener('click', function(e) {
      e.preventDefault();
      e.stopPropagation();
      try {
        if (window.TubeFlowBridge && window.TubeFlowBridge.onOpenSettings) {
          window.TubeFlowBridge.onOpenSettings();
        }
      } catch (err) {}
    });
    return setBtn;
  }

  function ensureTopbarActions() {
    if (!isYT) return;
    if (isWatchTopbarHiddenPath() || isShortsPath()) {
      removeTopbarActions();
      return;
    }
    var topbar = getTopBarElement();
    if (!topbar) return;
    var searchAnchor = findSearchAnchorInTopbar(topbar);
    var fallbackHost = topbar.querySelector('.mobile-topbar-header-content, #buttons, #end');

    var wrap = document.getElementById('st-topbar-actions');
    if (!wrap) {
      wrap = createBookmarksWrap();
    }
    if (searchAnchor && searchAnchor.parentElement) {
      if (wrap.nextElementSibling !== searchAnchor) {
        searchAnchor.parentElement.insertBefore(wrap, searchAnchor);
      }
    } else if (fallbackHost && !wrap.parentElement) {
      fallbackHost.insertBefore(wrap, fallbackHost.firstChild);
    }

    var setBtn = document.getElementById('st-topbar-settings');
    if (!setBtn) {
      setBtn = createSettingsButton();
    }
    if (searchAnchor && searchAnchor.parentElement) {
      if (searchAnchor.nextElementSibling !== setBtn) {
        searchAnchor.parentElement.insertBefore(setBtn, searchAnchor.nextSibling);
      }
    } else if (fallbackHost && !setBtn.parentElement) {
      fallbackHost.appendChild(setBtn);
    }

    syncDataSaverAttr();
    syncSearchingState();
  }

  function resolveWantDark() {
    var cfg = window.__tfCfg || {};
    if (cfg.theme === 'dark') return true;
    if (cfg.theme === 'light') return false;
    if (typeof cfg.dark === 'boolean') return cfg.dark;
    try {
      return !!(window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches);
    } catch (e) {
      return true;
    }
  }

  var lastAmbientHref = '';
  function disableAmbientMode() {
    try {
      var root = document.documentElement;
      if (root && root.getAttribute('data-st-ambient-off') !== '1') {
        root.setAttribute('data-st-ambient-off', '1');
      }
      if (!isMediaPath() && lastAmbientHref === location.href) return;
      lastAmbientHref = location.href;
      var hosts = document.querySelectorAll('ytm-watch, #movie_player');
      for (var h = 0; h < hosts.length; h++) {
        var host = hosts[h];
        if (host.hasAttribute('ambient-mode')) host.removeAttribute('ambient-mode');
        if (host.hasAttribute('has-cinematics')) host.removeAttribute('has-cinematics');
        if (host.hasAttribute('cinematic-container-enabled')) host.removeAttribute('cinematic-container-enabled');
        if (host.classList && host.classList.contains('ytp-cinematic-enabled')) {
          host.classList.remove('ytp-cinematic-enabled');
        }
      }
      var canvases = document.querySelectorAll(
        '#cinematics canvas, #cinematics-container canvas, .ytp-cinematic-container canvas, ytm-cinematic-container-renderer canvas, .ambient-mode-canvas'
      );
      for (var c = 0; c < canvases.length; c++) {
        var cv = canvases[c];
        if (cv.width !== 0) cv.width = 0;
        if (cv.height !== 0) cv.height = 0;
      }
    } catch (e) {}
  }

  function syncBottomBarInstant(wantDark) {
    try {
      var useDark = wantDark || isShortsPath();
      var bg = useDark ? '#0f0f0f' : '#ffffff';
      var fg = useDark ? '#f1f1f1' : '#0f0f0f';
      var border = useDark ? 'rgba(255,255,255,0.12)' : 'rgba(0,0,0,0.1)';
      var bars = document.querySelectorAll('ytm-pivot-bar-renderer');
      for (var i = 0; i < bars.length; i++) {
        var bar = bars[i];
        bar.style.transition = 'none';
        bar.style.backgroundColor = bg;
        bar.style.color = fg;
        bar.style.borderTopColor = border;
      }
    } catch (e) {}
  }

  function applyTheme() {
    if (!isYT) return;
    var root = document.documentElement;
    if (!root) return;
    ensureThemeCss();
    syncDataSaverAttr();
    try {
      var liteVal = (window.__tfCfg && window.__tfCfg.lite) ? '1' : '0';
      if (root.getAttribute('data-st-lite') !== liteVal) root.setAttribute('data-st-lite', liteVal);
    } catch (e) {}
    disableAmbientMode();
    var wantDark = resolveWantDark();
    var nextKey = wantDark ? 'dark' : 'light';
    if (lastAppliedTheme === nextKey && root.getAttribute('data-st-theme') === nextKey) {
      ensureTopbarActions();
      reportTheme();
      return;
    }
    var themeChanged = lastAppliedTheme !== null && lastAppliedTheme !== nextKey;

    if (themeChanged) {
      root.classList.add('st-theme-switching');
      if (themeSwitchTimer) clearTimeout(themeSwitchTimer);
    }

    setPrefDark(wantDark);
    root.setAttribute('data-st-theme', nextKey);
    var effectiveChromeDark = wantDark || isShortsPath();
    if (effectiveChromeDark) {
      if (wantDark) root.setAttribute('dark', '');
      root.style.colorScheme = 'dark';
      root.style.backgroundColor = '#0f0f0f';
      if (document.body) {
        if (wantDark) document.body.setAttribute('dark', '');
        document.body.style.backgroundColor = '#0f0f0f';
      }
    } else {
      root.removeAttribute('dark');
      root.style.colorScheme = 'light';
      root.style.backgroundColor = '#ffffff';
      if (document.body) {
        document.body.removeAttribute('dark');
        document.body.style.backgroundColor = '#ffffff';
      }
    }
    syncBottomBarInstant(effectiveChromeDark);
    var meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.setAttribute('content', effectiveChromeDark ? '#0f0f0f' : '#ffffff');
    lastAppliedTheme = nextKey;

    if (themeChanged) {
      // Clear switching class smoothly on next animation frames without forcing a synchronous full-page reflow
      var clearSwitching = function() {
        themeSwitchTimer = null;
        if (document.documentElement) document.documentElement.classList.remove('st-theme-switching');
      };
      if (window.requestAnimationFrame) {
        window.requestAnimationFrame(function() {
          window.requestAnimationFrame(clearSwitching);
        });
      }
      themeSwitchTimer = setTimeout(clearSwitching, 120);
    }
    ensureTopbarActions();
    reportTheme();
  }

  function getVisibleBgHex(el) {
    if (!el) return null;
    try {
      var bg = getComputedStyle(el).backgroundColor;
      return rgbToHex(bg);
    } catch (e) {
      return null;
    }
  }

  function isRedLogoFill(val) {
    if (!val) return false;
    var f = String(val).trim().toLowerCase();
    return f === 'red' || f === '#f00' || f === '#ff0000' || f === '#ff0033' || f === '#fe0000' ||
      f.indexOf('rgb(255, 0,') === 0 || f.indexOf('rgb(255,0,') === 0 || f.indexOf('rgb(254, 0,') === 0;
  }

  function isWhiteFill(val) {
    if (!val) return false;
    var f = String(val).trim().toLowerCase();
    return f === 'white' || f === '#fff' || f === '#ffffff' ||
      f === 'rgb(255, 255, 255)' || f === 'rgb(255,255,255)';
  }

  function isWatchTopbarHiddenPath() {
    var p = location.pathname || '';
    return p === '/watch' || p === '/watch/' || p.indexOf('/live/') === 0;
  }

  function restoreWatchHiddenBars() {
    try {
      var hidden = document.querySelectorAll('[data-st-watch-top-hidden="1"]');
      for (var i = 0; i < hidden.length; i++) {
        var el = hidden[i];
        el.removeAttribute('data-st-watch-top-hidden');
        if (el.style) {
          el.style.removeProperty('display');
          el.style.removeProperty('height');
          el.style.removeProperty('min-height');
          el.style.removeProperty('max-height');
          el.style.removeProperty('visibility');
          el.style.removeProperty('pointer-events');
          el.style.removeProperty('opacity');
        }
      }
      var resetEls = document.querySelectorAll('[data-st-watch-top-reset="1"]');
      for (var r = 0; r < resetEls.length; r++) {
        var rel = resetEls[r];
        rel.removeAttribute('data-st-watch-top-reset');
        if (rel.style) {
          rel.style.removeProperty('padding-top');
          rel.style.removeProperty('margin-top');
          rel.style.removeProperty('top');
        }
      }
    } catch (e) {}
  }

  function isProtectedWatchPlayerEl(el) {
    if (!el) return true;
    var tag = (el.tagName || '').toLowerCase();
    if (tag === 'html' || tag === 'body' || tag === 'video' || tag === 'ytm-app' || tag === 'ytm-watch' || tag === 'ytm-shorts') return true;
    if (el.closest && el.closest('#movie_player, #player-container-id, .html5-video-player, ytm-player, #player, #player-control-container, #player-control-overlay, .player-controls-content, .player-controls-top, .player-controls-bottom, ytm-custom-control, .ytp-chrome-top, .ytp-chrome-bottom, #st-audio-overlay, #st-player-loader, #st-watch-pills, #st-shorts-lite-topbar, #shorts-container, #shorts-player, ytm-reel-video-renderer, ytm-reel-player-overlay-renderer, ytm-reel-player-header-renderer, ytm-menu-renderer')) {
      return true;
    }
    if (el.querySelector && el.querySelector('video, #movie_player, #player-container-id, #shorts-player, button[aria-label*="Back" i], button[aria-label*="Search" i], button[aria-label*="More" i]')) {
      return true;
    }
    return false;
  }

  function hideWatchTopOverlayBar() {
    if (window.__stInFullscreen || window.__stInPopup) return;
    try {
      var vw = window.innerWidth || (document.documentElement ? document.documentElement.clientWidth : 0) || 360;
      var candidates = [];
      var named = document.querySelectorAll(
        'ytm-mobile-topbar-renderer, header.mobile-topbar-header, .mobile-topbar-header-background, .mobile-topbar-header-spacer, ytm-header-bar, #header-bar, #masthead-container, ytd-masthead, header[role="banner"], [role="banner"]'
      );
      var allNamedAlreadyHidden = named.length > 0;
      for (var n = 0; n < named.length; n++) {
        candidates.push(named[n]);
        if (named[n].getAttribute('data-st-watch-top-hidden') !== '1') {
          allNamedAlreadyHidden = false;
        }
      }
      var playerHostCheck = document.querySelector('#player-container-id, ytm-player, .player-container, #movie_player');
      var playerTop = (playerHostCheck && playerHostCheck.getBoundingClientRect) ? playerHostCheck.getBoundingClientRect().top : 0;
      if (document.elementsFromPoint && (!allNamedAlreadyHidden || playerTop > 2)) {
        var xs = [Math.round(vw * 0.2), Math.round(vw * 0.5), Math.round(vw * 0.8)];
        for (var xi = 0; xi < xs.length; xi++) {
          var stack = document.elementsFromPoint(xs[xi], 12) || [];
          for (var si = 0; si < stack.length; si++) {
            var se = stack[si];
            if (!se || isProtectedWatchPlayerEl(se)) continue;
            var cs = getComputedStyle(se);
            if (cs.position !== 'fixed' && cs.position !== 'sticky' && cs.position !== 'absolute') continue;
            var rect = se.getBoundingClientRect();
            if (rect.top <= 4 && rect.bottom >= 20 && rect.bottom <= 104 && rect.width >= vw * 0.65) {
              candidates.push(se);
            }
          }
        }
      }
      for (var i = 0; i < candidates.length; i++) {
        var el = candidates[i];
        if (!el || isProtectedWatchPlayerEl(el)) continue;
        if (el.getAttribute('data-st-watch-top-hidden') === '1') continue;
        el.setAttribute('data-st-watch-top-hidden', '1');
        if (el.style) {
          el.style.setProperty('display', 'none', 'important');
          el.style.setProperty('height', '0', 'important');
          el.style.setProperty('min-height', '0', 'important');
          el.style.setProperty('max-height', '0', 'important');
          el.style.setProperty('visibility', 'hidden', 'important');
          el.style.setProperty('pointer-events', 'none', 'important');
          el.style.setProperty('opacity', '0', 'important');
        }
      }
      // Clear any inline top offset or top padding pushing or clipping the player below status bar
      if ((window.scrollY || 0) < 4) {
        var playerHost = document.querySelector('#player-container-id, ytm-player, .player-container, #movie_player');
        if (playerHost && playerHost.getBoundingClientRect) {
          var pRect = playerHost.getBoundingClientRect();
          if (pRect.top > 2 && pRect.top < 120) {
            var cur = playerHost;
            for (var d = 0; d < 5 && cur && cur !== document.documentElement; d++) {
              var pcs = getComputedStyle(cur);
              var pt = parseFloat(pcs.paddingTop) || 0;
              var mt = parseFloat(pcs.marginTop) || 0;
              var tp = (pcs.position === 'fixed' || pcs.position === 'absolute' || pcs.position === 'sticky' || pcs.position === 'relative')
                ? (parseFloat(pcs.top) || 0)
                : 0;
              if (pt > 0 || mt > 0 || tp > 0) {
                cur.setAttribute('data-st-watch-top-reset', '1');
                if (pt > 0) cur.style.setProperty('padding-top', '0', 'important');
                if (mt > 0) cur.style.setProperty('margin-top', '0', 'important');
                if (tp > 0) cur.style.setProperty('top', '0', 'important');
              }
              cur = cur.parentElement;
            }
          }
        }
      }
    } catch (e) {}
  }

  function syncWatchTopbarVisibility() {
    try {
      var root = document.documentElement;
      if (!root) return false;
      var hideWatch = isWatchTopbarHiddenPath();
      var hideShorts = isShortsPath();
      var wantShortsControls = hideShorts && !!(window.__tfCfg && window.__tfCfg.lite);
      var hadShortsAttr = root.hasAttribute('data-st-hide-shorts-topbar');
      if (hideWatch) {
        if (root.getAttribute('data-st-hide-watch-topbar') !== '1') {
          root.setAttribute('data-st-hide-watch-topbar', '1');
        }
      } else if (root.hasAttribute('data-st-hide-watch-topbar')) {
        root.removeAttribute('data-st-hide-watch-topbar');
      }
      if (hideShorts) {
        if (root.getAttribute('data-st-hide-shorts-topbar') !== '1') {
          root.setAttribute('data-st-hide-shorts-topbar', '1');
        }
      } else if (hadShortsAttr) {
        root.removeAttribute('data-st-hide-shorts-topbar');
      }
      if (wantShortsControls) {
        if (root.getAttribute('data-st-shorts-controls') !== '1') {
          root.setAttribute('data-st-shorts-controls', '1');
        }
      } else if (root.hasAttribute('data-st-shorts-controls')) {
        root.removeAttribute('data-st-shorts-controls');
      }
      if (hideWatch) {
        hideWatchTopOverlayBar();
        removeTopbarActions();
      } else if (hideShorts) {
        restoreWatchHiddenBars();
        removeTopbarActions();
      } else {
        restoreWatchHiddenBars();
      }
      syncShortsLiteTopbar();
      if (hideShorts !== hadShortsAttr) {
        var wantDarkNow = resolveWantDark();
        var useDarkBg = wantDarkNow || hideShorts;
        root.style.backgroundColor = useDarkBg ? '#0f0f0f' : '#ffffff';
        if (document.body) document.body.style.backgroundColor = useDarkBg ? '#0f0f0f' : '#ffffff';
        syncBottomBarInstant(useDarkBg);
      }
      return hideWatch || hideShorts;
    } catch (e) {
      return false;
    }
  }

  function getTopBarElement() {
    return document.querySelector(
      'ytm-mobile-topbar-renderer header.mobile-topbar-header, header.mobile-topbar-header, ytm-mobile-topbar-renderer, #masthead-container ytd-masthead, #masthead-container, #header-bar'
    );
  }

  function getEffectiveTopBarHex() {
    if (isWatchTopbarHiddenPath()) return '#000000';
    if (isShortsPath()) return '#000000';
    var cfg = window.__tfCfg || {};
    var fallbackHex = (cfg.theme === 'dark') ? '#0f0f0f' : (cfg.theme === 'light' ? '#ffffff' : (cfg.dark ? '#0f0f0f' : '#ffffff'));
    var topbar = getTopBarElement();
    if (topbar) {
      var ownColor = getVisibleBgHex(topbar);
      if (ownColor) return ownColor;
      var inners = topbar.querySelectorAll('header, .mobile-topbar-header-content, #background, #container');
      for (var j = 0; j < inners.length; j++) {
        var ic = getVisibleBgHex(inners[j]);
        if (ic) return ic;
      }
      var cur = topbar.parentElement;
      for (var i = 0; i < 6 && cur && cur !== document.documentElement; i++) {
        var c = getVisibleBgHex(cur);
        if (c) return c;
        cur = cur.parentElement;
      }
    }
    return fallbackHex;
  }

  function isInsideBox(inner, outer) {
    if (!inner || !outer || outer.width <= 0 || outer.height <= 0) return false;
    return inner.x >= outer.x - 1 &&
      inner.y >= outer.y - 1 &&
      (inner.x + inner.width) <= (outer.x + outer.width + 1) &&
      (inner.y + inner.height) <= (outer.y + outer.height + 1);
  }

  function syncTopbarContrast(topbarDark) {
    try {
      var root = document.documentElement;
      if (root) {
        var nextAttr = topbarDark ? '1' : '0';
        if (root.getAttribute('data-st-topbar-dark') !== nextAttr) {
          root.setAttribute('data-st-topbar-dark', nextAttr);
        }
      }
      var headers = document.querySelectorAll('ytm-mobile-topbar-renderer, #masthead-container');
      var totalSvgs = 0;
      for (var hc = 0; hc < headers.length; hc++) {
        totalSvgs += headers[hc].querySelectorAll('svg').length;
      }
      var contrastKey = (topbarDark ? '1' : '0') + ':' + totalSvgs + ':' + (location.pathname || '');
      if (contrastKey === lastTopbarContrastKey) return;
      lastTopbarContrastKey = contrastKey;
      for (var h = 0; h < headers.length; h++) {
        var svgs = headers[h].querySelectorAll('svg');
        for (var si = 0; si < svgs.length; si++) {
          var svg = svgs[si];
          if (svg.closest && svg.closest('#st-topbar-actions, #st-topbar-bookmarks, #st-topbar-settings')) continue;
          var shapes = svg.querySelectorAll('path, polygon, circle, rect');
          var redEls = [];
          var redBoxes = null;
          var hasRedBadge = false;
          for (var ri = 0; ri < shapes.length; ri++) {
            var rEl = shapes[ri];
            var rFill = rEl.getAttribute('fill') || (rEl.style && rEl.style.fill) || '';
            if (isRedLogoFill(rFill)) {
              hasRedBadge = true;
              redEls.push(rEl);
            }
          }
          for (var pi = 0; pi < shapes.length; pi++) {
            var sh = shapes[pi];
            var rawFill = sh.getAttribute('fill') || (sh.style && sh.style.fill) || '';
            var rawStroke = sh.getAttribute('stroke') || (sh.style && sh.style.stroke) || '';
            var normFill = String(rawFill).trim().toLowerCase();
            var normStroke = String(rawStroke).trim().toLowerCase();
            if (isRedLogoFill(rawFill)) {
              sh.removeAttribute('data-st-tb-fg');
              sh.removeAttribute('data-st-tb-stroke');
              continue;
            }
            // Keep the white play triangle inside the red YouTube logo badge untouched without forcing SVG layout unless needed
            var isPlayTriangle = false;
            if (hasRedBadge && isWhiteFill(rawFill)) {
              if (redBoxes === null) {
                redBoxes = [];
                for (var rbi = 0; rbi < redEls.length; rbi++) {
                  try {
                    if (redEls[rbi].getBBox) {
                      var rb = redEls[rbi].getBBox();
                      if (rb && rb.width > 0 && rb.height > 0) redBoxes.push(rb);
                    }
                  } catch (be) {}
                }
              }
              if (redBoxes.length > 0 && sh.getBBox) {
                try {
                  var sb = sh.getBBox();
                  for (var bi = 0; bi < redBoxes.length; bi++) {
                    if (isInsideBox(sb, redBoxes[bi])) {
                      isPlayTriangle = true;
                      break;
                    }
                  }
                } catch (be2) {}
              } else if (!sh.closest('#youtube-paths, [id*="youtube-paths"]')) {
                isPlayTriangle = true;
              }
            }
            if (isPlayTriangle) {
              sh.removeAttribute('data-st-tb-fg');
              sh.removeAttribute('data-st-tb-stroke');
              continue;
            }
            if (normFill === 'none' && normStroke && normStroke !== 'none') {
              sh.removeAttribute('data-st-tb-fg');
              if (sh.getAttribute('data-st-tb-stroke') !== '1') {
                sh.setAttribute('data-st-tb-stroke', '1');
              }
              continue;
            }
            sh.removeAttribute('data-st-tb-stroke');
            if (sh.getAttribute('data-st-tb-fg') !== '1') {
              sh.setAttribute('data-st-tb-fg', '1');
            }
          }
        }
      }
    } catch (e) {}
  }

  function reportTheme() {
    try {
      var hideWatchTopbar = syncWatchTopbarVisibility();
      var hex = getEffectiveTopBarHex();
      var dark = isHexDark(hex);
      if (!hideWatchTopbar) {
        if (!window.__stInFullscreen && !window.__stInPopup) {
          syncTopbarContrast(dark);
          ensureTopbarActions();
        }
      } else {
        removeTopbarActions();
      }
      var metaEl = document.querySelector('meta[name="theme-color"]');
      if (metaEl && metaEl.getAttribute('content') !== hex) {
        metaEl.setAttribute('content', hex);
      }

      if (hex !== lastHex || dark !== lastDark) {
        lastHex = hex;
        lastDark = dark;
        if (window.TubeFlowBridge && window.TubeFlowBridge.onThemeChanged) {
          window.TubeFlowBridge.onThemeChanged(hex, dark);
        }
        if (window.__stSyncWatchUI) window.__stSyncWatchUI();
      }
    } catch (e) {}
  }

  // ---- 3. Cross-Version Safe CSS (Standard, :has(), and data-st-ad fallback) ----
  function updateCss() {
    if (!isYT) return;
    var baseId = 'st-ad-css';
    var hasId = 'st-ad-has-css';
    var cfg = window.__tfCfg || {};
    var elBase = document.getElementById(baseId);
    var elHas = document.getElementById(hasId);

    if (!cfg.ad || !cfg.css) {
      if (elBase) elBase.remove();
      if (elHas) elHas.remove();
      return;
    }

    var baseRules = [
      '[data-st-ad="1"],',
      '#masthead-ad,#player-ads,#offer-module,.masthead-ad-control,',
      '.video-ads,.ytm-ad-overlay,.ytp-ad-module,',
      '.ytp-ad-overlay-container,.ytp-ad-text-overlay,.ytp-ad-image-overlay,',
      '.ytp-ad-overlay-slot,.ytp-ad-message-container,.ytp-ad-progress-list,',
      '.ytp-ad-player-overlay,.ytp-ad-player-overlay-layout,.ytp-ad-action-interstitial,',
      '.ytp-ad-preview-container,.ytp-ad-persistent-progress-bar-container,',
      '.ytp-ad-avatar-lockup-card,.ytp-ad-badge,.ytp-ad-button-vm,.ytp-ad-button-icon,',
      '.ytp-ad-player-overlay-flyout-cta,.ytp-ad-hover-text-container,',
      '.ytp-featured-product,.ytp-suggested-action-badge,.ytp-paid-content-overlay,',
      'ytm-promoted-sparkles-web-renderer,ytm-promoted-sparkles-text-search-renderer,',
      'ytm-promoted-video-renderer,ytm-companion-ad-renderer,ytm-companion-slot-renderer,',
      'ytm-ad-slot-renderer,ytm-in-feed-ad-layout-renderer,ytm-ad-inline-playback-meta-block,',
      'ytm-merch-shelf-renderer,ytm-statement-banner-renderer,ytm-brand-video-shelf-renderer,',
      'ytm-brand-video-singleton-renderer,ytm-search-pyv-renderer,',
      'ytm-paid-content-overlay-renderer,ytm-feed-nudge-renderer,ytm-shorts-ad-renderer,',
      'ad-slot-renderer,ad-badge-view-model,ad-avatar-lockup-view-model,[data-ad-slot-id],',
      'ytm-badge-supported-renderer .badge-style-type-ad,.yt-badge-shape--ad,.badge-shape-wiz--ad,',
      'ytm-upsell-dialog-renderer,yt-mealbar-promo-renderer,ytm-mealbar-promo-renderer,',
      'div[id^="div-gpt-ad"],.sparkles-light-cta {',
      '  display:none !important; height:0 !important; min-height:0 !important;',
      '  margin:0 !important; padding:0 !important; pointer-events:none !important;',
      '}',
      '#movie_player.ad-showing video,#movie_player.ad-interrupting video,',
      '.html5-video-player.ad-showing video,.html5-video-player.ad-interrupting video,',
      '[data-st-ad-active="1"] video {',
      '  opacity:0 !important; visibility:hidden !important;',
      '}',
      '#movie_player.ad-showing .ytp-ad-player-overlay-instream-info,',
      '#movie_player.ad-showing .ytp-ad-visit-advertiser-button,',
      '#movie_player.ad-showing .ytp-ad-duration-remaining,',
      '#movie_player.ad-showing .ytp-ad-text,',
      '#movie_player.ad-showing .ytp-ad-survey-player-overlay-layout,',
      '#movie_player.ad-showing .ytp-ad-action-interstitial-background-container,',
      '#movie_player.ad-interrupting .ytp-ad-player-overlay-instream-info,',
      '#movie_player.ad-interrupting .ytp-ad-visit-advertiser-button,',
      '#movie_player.ad-interrupting .ytp-ad-duration-remaining,',
      '#movie_player.ad-interrupting .ytp-ad-text,',
      '#movie_player.ad-interrupting .ytp-ad-survey-player-overlay-layout,',
      '#movie_player.ad-interrupting .ytp-ad-action-interstitial-background-container,',
      '[data-st-ad-active="1"] .ytp-ad-player-overlay-instream-info,',
      '[data-st-ad-active="1"] .ytp-ad-visit-advertiser-button,',
      '[data-st-ad-active="1"] .ytp-ad-duration-remaining,',
      '[data-st-ad-active="1"] .ytp-ad-text,',
      '[data-st-ad-active="1"] .ytp-ad-survey-player-overlay-layout,',
      '[data-st-ad-active="1"] .ytp-ad-action-interstitial-background-container {',
      '  display:none !important; opacity:0 !important; pointer-events:none !important;',
      '}',
      '#movie_player.ad-showing .ytp-ad-skip-button-container,',
      '#movie_player.ad-showing .ytp-ad-skip-button-slot,',
      '#movie_player.ad-interrupting .ytp-ad-skip-button-container,',
      '#movie_player.ad-interrupting .ytp-ad-skip-button-slot,',
      '[data-st-ad-active="1"] .ytp-ad-skip-button-container,',
      '[data-st-ad-active="1"] .ytp-ad-skip-button-slot {',
      '  opacity:0 !important; pointer-events:none !important;',
      '}'
    ].join('');

    var hasParts = [
      'ytm-rich-item-renderer:has(ytm-ad-slot-renderer){display:none !important;}',
      'ytm-rich-item-renderer:has(ad-slot-renderer){display:none !important;}',
      'ytm-rich-item-renderer:has(ad-badge-view-model){display:none !important;}',
      'ytm-rich-item-renderer:has(ad-avatar-lockup-view-model){display:none !important;}',
      'ytm-rich-item-renderer:has(ytm-promoted-video-renderer){display:none !important;}',
      'ytm-rich-item-renderer:has(.badge-style-type-ad){display:none !important;}',
      'ytm-rich-item-renderer:has(.yt-badge-shape--ad){display:none !important;}',
      'ytm-rich-section-renderer:has(ytm-ad-slot-renderer){display:none !important;}',
      'ytm-rich-section-renderer:has(ad-slot-renderer){display:none !important;}',
      'ytm-rich-section-renderer:has(ytm-statement-banner-renderer){display:none !important;}',
      'ytm-rich-section-renderer:has(ytm-brand-video-shelf-renderer){display:none !important;}',
      'ytm-video-with-context-renderer:has(ad-badge-view-model){display:none !important;}',
      'ytm-video-with-context-renderer:has(.badge-style-type-ad){display:none !important;}',
      'ytm-video-with-context-renderer:has(.yt-badge-shape--ad){display:none !important;}',
      'tp-yt-paper-dialog:has(yt-mealbar-promo-renderer){display:none !important;}'
    ];
    if (cfg.shorts) {
      hasParts.push(
        'ytm-reel-video-renderer:has(ytm-ad-slot-renderer){display:none !important;}',
        'ytm-reel-video-renderer:has(ad-slot-renderer){display:none !important;}',
        'ytm-reel-video-renderer:has(ad-badge-view-model){display:none !important;}',
        'ytm-reel-video-renderer:has(.badge-style-type-ad){display:none !important;}',
        'ytm-reel-video-renderer:has(.yt-badge-shape--ad){display:none !important;}'
      );
    }

    var parent = document.head || document.documentElement;
    if (!parent) return;

    if (!elBase) {
      elBase = document.createElement('style');
      elBase.id = baseId;
      parent.appendChild(elBase);
    }
    if (elBase.textContent !== baseRules) elBase.textContent = baseRules;

    var hasRules = hasParts.join('');
    if (!elHas) {
      elHas = document.createElement('style');
      elHas.id = hasId;
      parent.appendChild(elHas);
    }
    if (elHas.textContent !== hasRules) elHas.textContent = hasRules;
  }

  // ---- 4. Native fetch/XHR/ytInitialPlayerResponse kept untouched to pass YouTube BotGuard ----
  var SPONSORED_CHILD_SELECTOR = 'ad-slot-renderer,ad-badge-view-model,ad-avatar-lockup-view-model,ytm-ad-slot-renderer,ytm-in-feed-ad-layout-renderer,ytm-ad-inline-playback-meta-block,ytm-shorts-ad-renderer,ytm-promoted-sparkles-web-renderer,ytm-promoted-sparkles-text-search-renderer,ytm-promoted-video-renderer,ytm-statement-banner-renderer,ytm-brand-video-shelf-renderer,.badge-style-type-ad,.yt-badge-shape--ad,.badge-shape-wiz--ad,[data-ad-slot-id],[aria-label="Sponsored"]';
  var CARD_CONTAINER_SELECTOR = 'ytm-rich-item-renderer,ytm-video-with-context-renderer,ytm-compact-video-renderer,ytm-rich-section-renderer,ytm-reel-video-renderer';

  function markSponsoredCards() {
    var cfg = window.__tfCfg || {};
    if (!cfg.ad || !cfg.css) return;
    try {
      if (isShortsPath()) {
        var markedReels = document.querySelectorAll('ytm-reel-video-renderer[data-st-ad="1"]');
        for (var r = 0; r < markedReels.length; r++) {
          var reel = markedReels[r];
          if (!cfg.shorts || !reel.querySelector(SPONSORED_CHILD_SELECTOR)) {
            reel.removeAttribute('data-st-ad');
          }
        }
      }

      var adMarkers = document.querySelectorAll(SPONSORED_CHILD_SELECTOR);
      var newlyMarked = 0;
      for (var i = 0; i < adMarkers.length; i++) {
        var marker = adMarkers[i];
        var card = marker.closest ? marker.closest(CARD_CONTAINER_SELECTOR) : null;
        if (card && card.getAttribute('data-st-ad') !== '1') {
          var tag = card.tagName ? card.tagName.toLowerCase() : '';
          if (tag.indexOf('reel-video') !== -1 && !cfg.shorts) continue;
          card.setAttribute('data-st-ad', '1');
          newlyMarked += 1;
        }
      }
      if (newlyMarked > 0) addBlocked(newlyMarked);

      if (cfg.shorts && location.pathname.indexOf('/shorts') === 0) {
        var activeShort = document.querySelector('ytm-reel-video-renderer[is-active]');
        if (activeShort && activeShort.getAttribute('data-st-ad') === '1') {
          var now = Date.now();
          if (now - lastShortSkipTime > 700) {
            lastShortSkipTime = now;
            var nextBtn = document.querySelector('#navigation-button-down button, button[aria-label="Next video"], ytm-reel-player-overlay-renderer .next-button');
            if (nextBtn) {
              nextBtn.click();
              addBlocked(1);
            } else if (activeShort.nextElementSibling) {
              activeShort.nextElementSibling.scrollIntoView({ behavior: 'auto' });
              addBlocked(1);
            }
          }
        }
      }
    } catch (e) {}
  }

  // ---- 5. Accurate Instant Ad Skipper ----
  function reportVideoState(video) {
    if (!video) return;
    var playing = !video.paused && !video.ended && video.readyState >= 2;
    var w = video.videoWidth || 16;
    var h = video.videoHeight || 9;
    var key = playing + ':' + w + ':' + h;
    if (key !== lastPlayKey) {
      lastPlayKey = key;
      try {
        if (window.TubeFlowBridge && window.TubeFlowBridge.onPlaybackStateChanged) {
          window.TubeFlowBridge.onPlaybackStateChanged(playing, w, h);
        }
      } catch (e) {}
    }
  }

  var SKIP_BUTTON_SELECTORS = [
    'button.ytp-skip-ad-button',
    'button.ytp-ad-skip-button-modern',
    'button.ytp-ad-skip-button',
    '.ytp-ad-skip-button-modern',
    '.ytp-skip-ad-button',
    '.ytp-skip-ad-button__text',
    '.ytp-ad-skip-button-icon-modern',
    'ytm-ad-skip-button button',
    '[id^="skip-button"] button',
    '.videoAdUiSkipButton',
    '.ytp-ad-overlay-close-button',
    '.ytp-ad-skip-button-slot button',
    '.ytp-ad-skip-button-container button',
    'ytm-button-renderer.ad-skip-button button',
    'button[class*="skip-ad" i]',
    'button[aria-label*="Skip ad" i]',
    'button[aria-label*="Skip this ad" i]',
    'button[aria-label*="Skip" i][class*="ad" i]'
  ];

  function tryClickSkipIn(root) {
    if (!root || !root.querySelector) return false;
    for (var i = 0; i < SKIP_BUTTON_SELECTORS.length; i++) {
      var el = root.querySelector(SKIP_BUTTON_SELECTORS[i]);
      if (!el) continue;
      var btn = (el.tagName !== 'BUTTON' && el.closest) ? (el.closest('button') || el) : el;
      if (btn && !btn.disabled && btn.getAttribute('aria-disabled') !== 'true') {
        try {
          btn.click();
          addBlocked(1);
          return true;
        } catch (e) {}
      }
    }
    return false;
  }

  function clickVisibleSkipButtons(player) {
    if (player && tryClickSkipIn(player)) return true;
    return tryClickSkipIn(document);
  }

  function skipActiveAdIfNeeded(player, video) {
    var cfg = window.__tfCfg || {};
    if (!cfg.ad || !cfg.skip || !player || !video) {
      if (player && player.hasAttribute('data-st-ad-active')) {
        player.removeAttribute('data-st-ad-active');
      }
      if (video && savedMuted !== null) {
        video.muted = savedMuted;
        if (savedVolume !== null && savedVolume > 0) video.volume = savedVolume;
        savedMuted = null;
        savedVolume = null;
        if (video.playbackRate > 2) video.playbackRate = 1;
      }
      return;
    }
    var isAd = isPlayerShowingAd(player);

    if (isAd) {
      if (player.getAttribute('data-st-ad-active') !== '1') {
        player.setAttribute('data-st-ad-active', '1');
      }
      if (savedMuted === null) {
        savedMuted = video.muted;
        savedVolume = video.volume;
      }
      if (!video.muted) video.muted = true;
      if (video.volume > 0) {
        try { video.volume = 0; } catch (e) {}
      }
      clickVisibleSkipButtons(player);
      var now = Date.now();
      if (isFinite(video.duration) && video.duration > 0.25 && video.currentTime < video.duration - 0.15 && (now - lastSkippedTime > 35)) {
        lastSkippedTime = now;
        try {
          var endTarget = video.duration - 0.05;
          if (video.seekable && video.seekable.length > 0) {
            var seekEnd = video.seekable.end(video.seekable.length - 1);
            if (isFinite(seekEnd) && seekEnd > 0.1) endTarget = Math.min(endTarget, seekEnd);
          }
          video.currentTime = Math.max(0, endTarget);
        } catch (e) {}
        addBlocked(1);
      }
      if (video.playbackRate < 16) {
        try { video.playbackRate = 16; } catch (e) { try { video.playbackRate = 4; } catch (e2) {} }
      }
      if (video.paused && !video.ended) {
        try {
          var ap = video.play();
          if (ap && ap.catch) ap.catch(function() {});
        } catch (e) {}
      }
    } else {
      var wasAdActive = player.hasAttribute('data-st-ad-active');
      if (wasAdActive) {
        player.removeAttribute('data-st-ad-active');
      }
      if (wasAdActive || savedMuted !== null || video.playbackRate > 2) {
        var curVidId = getCurrentMediaKey();
        var shouldMute = !!(userMutedVid && userMutedVid === curVidId);
        if (savedMuted !== null) {
          video.muted = shouldMute;
          if (!shouldMute) {
            video.removeAttribute('muted');
            var restoreVol = (savedVolume !== null && savedVolume > 0) ? savedVolume : 1;
            try { video.volume = restoreVol; } catch (e) {}
          }
          savedMuted = null;
          savedVolume = null;
        }
        if (video.playbackRate > 2) {
          try { video.playbackRate = 1; } catch (e) {}
        }
        playInFlight = false;
        lastPlayAttemptAt = 0;
        if (!window.__stUserPaused && !window.__stFocusPaused && !window.__tfInBg && isMediaPath() && video.paused && !video.ended) {
          ensureUnmutedAutoplay(player, video);
        }
      }
    }
  }

  function isShortsPath() {
    return (location.pathname || '').indexOf('/shorts') === 0;
  }

  function isMediaPath() {
    var p = location.pathname || '';
    return p === '/watch' || p === '/watch/' || p.indexOf('/live/') === 0 || p.indexOf('/shorts') === 0;
  }

  function getCurrentMediaKey() {
    var p = location.pathname || '';
    if (p.indexOf('/shorts/') === 0) {
      return 's:' + (p.split('/shorts/')[1].split('/')[0].split('?')[0] || '');
    }
    try {
      var v = new URL(location.href).searchParams.get('v') || '';
      if (v) return 'v:' + v;
    } catch (e) {}
    return p + (location.search || '');
  }

  var lastAdQueryAt = 0;
  var lastAdQueryResult = false;
  var lastAdQueryPlayer = null;
  function resetAdQueryCache() {
    lastAdQueryAt = 0;
    lastAdQueryResult = false;
    lastAdQueryPlayer = null;
  }
  function isPlayerShowingAd(player) {
    if (!player) return false;
    if (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting')) {
      lastAdQueryPlayer = player;
      lastAdQueryResult = true;
      lastAdQueryAt = Date.now();
      return true;
    }
    var now = Date.now();
    if (player === lastAdQueryPlayer && (now - lastAdQueryAt < 150)) return lastAdQueryResult;
    lastAdQueryPlayer = player;
    lastAdQueryAt = now;
    lastAdQueryResult = !!player.querySelector('.ytp-ad-player-overlay-layout, .ytp-ad-player-overlay');
    return lastAdQueryResult;
  }

  function startFastAdBurst() {
    if (!isYT || window.__tfInBg || document.hidden) return;
    var cfg = window.__tfCfg;
    if (cfg && !cfg.ad && !cfg.skip) return;
    if (fastAdTimer) return;
    fastAdTicks = 0;
    fastAdTimer = setInterval(function() {
      fastAdTicks++;
      if (window.__tfInBg || document.hidden || fastAdTicks > 40) {
        clearInterval(fastAdTimer);
        fastAdTimer = null;
        return;
      }
      checkPlayerAdsAndState();
      if (
        !isShortsPath() &&
        observedPlayer &&
        observedPlayer.isConnected &&
        observedVideo &&
        observedVideo.isConnected &&
        !isPlayerShowingAd(observedPlayer) &&
        !observedVideo.paused &&
        !observedVideo.ended &&
        observedVideo.readyState >= 2 &&
        fastAdTicks >= 5
      ) {
        clearInterval(fastAdTimer);
        fastAdTimer = null;
      }
    }, 40);
  }

  function ensureUnmutedAutoplay(player, video) {
    if (!video || !isMediaPath()) return;
    if (window.__stBrowseMuted || window.__tfInBg) return;
    if (isPlayerShowingAd(player)) return;
    var curKey = getCurrentMediaKey();

    if (userMutedVid !== curKey) {
      try {
        var hasIsMuted = !!(player && typeof player.isMuted === 'function');
        var playerMuted = hasIsMuted ? !!player.isMuted() : false;
        var needsUnmuteBtn = video.muted || video.volume === 0 || playerMuted;
        if (video.muted) {
          video.muted = false;
          video.removeAttribute('muted');
        }
        if (video.volume === 0) video.volume = 1;
        if (player && typeof player.unMute === 'function' && (!hasIsMuted || playerMuted)) {
          player.unMute();
        }
        if (needsUnmuteBtn) {
          var unmuteBtns = document.querySelectorAll('.ytp-unmute, button.ytp-unmute-button, .unmute-button, .ytm-unmute-button');
          for (var ui = 0; ui < unmuteBtns.length; ui++) {
            var ub = unmuteBtns[ui];
            if (ub && ub.offsetParent !== null) {
              try { ub.click(); } catch (err) {}
              break;
            }
          }
        }
      } catch (e) {}
    }

    if (!window.__stUserPaused && !window.__stFocusPaused && autoPlayedVid !== curKey && video.paused && !video.ended) {
      var hasSource = video.readyState >= 1 || !!(video.currentSrc || video.src);
      var nowMs = Date.now();
      var retryGapMs = video.readyState >= 2 ? 120 : 220;
      if (!hasSource || playInFlight || (nowMs - lastPlayAttemptAt < retryGapMs)) return;
      lastPlayAttemptAt = nowMs;
      playInFlight = true;
      try {
        var playPromise = video.play();
        if (playPromise && typeof playPromise.then === 'function') {
          playPromise.then(function() {
            playInFlight = false;
            autoPlayedVid = curKey;
          }).catch(function() {
            playInFlight = false;
          });
        } else {
          playInFlight = false;
          autoPlayedVid = curKey;
        }
      } catch (e) {
        playInFlight = false;
      }
    } else if (!video.paused && !video.ended) {
      playInFlight = false;
      autoPlayedVid = curKey;
    }
  }

  function findActiveVideo() {
    if (isShortsPath()) {
      var activeReel = document.querySelector('ytm-reel-video-renderer[is-active] video');
      if (activeReel) return activeReel;
      var allVideos = document.querySelectorAll('video');
      for (var i = 0; i < allVideos.length; i++) {
        if (!allVideos[i].paused && !allVideos[i].ended && allVideos[i].readyState >= 1) {
          return allVideos[i];
        }
      }
      return allVideos.length > 0 ? allVideos[allVideos.length - 1] : null;
    }
    return document.querySelector('video.html5-main-video') || document.querySelector('video');
  }

  function checkPlayerAdsAndState() {
    if (!isYT) return;
    var onShorts = isShortsPath();
    if (isMediaPath()) {
      var curMediaKey = getCurrentMediaKey();
      if (curMediaKey && curMediaKey !== lastAdMediaKey) {
        lastAdMediaKey = curMediaKey;
        window.__stUserPaused = false;
        autoPlayedVid = '';
        playInFlight = false;
        lastPlayAttemptAt = 0;
        lastTopbarContrastKey = '';
        resetAdQueryCache();
        startFastAdBurst();
      }
    }
    var player = onShorts
      ? document.querySelector('ytm-reel-video-renderer[is-active] #shorts-player, #shorts-player')
      : ((observedPlayer && observedPlayer.isConnected)
          ? observedPlayer
          : document.querySelector('#movie_player, .html5-video-player'));
    var video = onShorts
      ? findActiveVideo()
      : ((observedVideo && observedVideo.isConnected) ? observedVideo : findActiveVideo());

    if (player && player !== observedPlayer) {
      observedPlayer = player;
      resetAdQueryCache();
      if (playerObs) playerObs.disconnect();
      playerObs = new MutationObserver(function() {
        resetAdQueryCache();
        if (!isShortsPath()) {
          skipActiveAdIfNeeded(observedPlayer, observedVideo);
          if (isPlayerShowingAd(observedPlayer)) {
            startFastAdBurst();
          }
        }
      });
      playerObs.observe(player, { attributes: true, attributeFilter: ['class'] });
    } else if (!player && observedPlayer && onShorts) {
      if (playerObs) playerObs.disconnect();
      playerObs = null;
      observedPlayer = null;
      resetAdQueryCache();
    }

    if (video && video !== observedVideo) {
      observedVideo = video;
      try {
        video.setAttribute('playsinline', '');
        video.setAttribute('webkit-playsinline', '');
        if (!onShorts && isWatchTopbarHiddenPath()) {
          var isLiteCfg = !!(window.__tfCfg && window.__tfCfg.lite);
          video.setAttribute('preload', (window.__stDataSaver || isLiteCfg) ? 'metadata' : 'auto');
        }
      } catch (e) {}
      if (!video.__stHooked) {
        video.__stHooked = true;
        ['play', 'playing', 'pause', 'ended', 'loadedmetadata', 'canplay'].forEach(function(ev) {
          video.addEventListener(ev, function() {
            if (ev === 'loadedmetadata') resetAdQueryCache();
            if (ev === 'loadedmetadata' || ev === 'canplay' || ev === 'play') {
              ensureUnmutedAutoplay(observedPlayer, video);
            }
            if ((isWatchTopbarHiddenPath() || isShortsPath()) && (ev === 'play' || ev === 'playing' || ev === 'loadedmetadata')) {
              syncWatchTopbarVisibility();
            }
            reportVideoState(video);
          }, { passive: true });
        });
        ['durationchange', 'loadeddata', 'emptied', 'timeupdate'].forEach(function(ev) {
          video.addEventListener(ev, function() {
            if (ev !== 'timeupdate') resetAdQueryCache();
            if (ev === 'loadeddata') {
              ensureUnmutedAutoplay(observedPlayer, video);
            }
            if (!isShortsPath() && observedPlayer && isPlayerShowingAd(observedPlayer)) {
              skipActiveAdIfNeeded(observedPlayer, video);
            }
          }, { passive: true });
        });
      }
    }

    if (!onShorts) {
      skipActiveAdIfNeeded(player, video);
    } else if (video && savedMuted !== null) {
      video.muted = (userMutedVid && userMutedVid === getCurrentMediaKey()) ? true : false;
      if (!video.muted && savedVolume !== null && savedVolume > 0) {
        try { video.volume = savedVolume; } catch (e) {}
      }
      savedMuted = null;
      savedVolume = null;
      if (video.playbackRate > 2) video.playbackRate = 1;
    }
    ensureUnmutedAutoplay(player, video);
    reportVideoState(video);
  }

  window.__tfSync = function() {
    if (window.__tfCfg && typeof window.__tfCfg.dataSaver === 'boolean') {
      window.__stDataSaver = window.__tfCfg.dataSaver;
    }
    syncWatchTopbarVisibility();
    applyTheme();
    disableAmbientMode();
    updateCss();
    checkPlayerAdsAndState();
    markSponsoredCards();
    ensureTopbarActions();
  };

  window.__tfSync();

  var htmlObs = null;
  var bodyObserved = false;
  function ensureBodyObserved() {
    if (htmlObs && !bodyObserved && document.body) {
      try {
        htmlObs.observe(document.body, { attributes: true, attributeFilter: ['dark', 'class', 'style'] });
        bodyObserved = true;
      } catch (e) {}
    }
  }
  try {
    htmlObs = new MutationObserver(function() {
      if (document.documentElement && document.documentElement.classList.contains('st-theme-switching')) return;
      if (htmlObsTimer) clearTimeout(htmlObsTimer);
      htmlObsTimer = setTimeout(function() {
        htmlObsTimer = null;
        if (!window.__tfInBg) reportTheme();
      }, 120);
    });
    htmlObs.observe(document.documentElement, { attributes: true, attributeFilter: ['dark', 'darker-dark-theme', 'class', 'style'] });
    ensureBodyObserved();
  } catch (e) {}

  document.addEventListener('focusin', function() {
    if (searchHideTimer) { clearTimeout(searchHideTimer); searchHideTimer = null; }
    syncSearchingState();
  }, true);
  document.addEventListener('focusout', function() {
    if (searchHideTimer) clearTimeout(searchHideTimer);
    searchHideTimer = setTimeout(function() {
      searchHideTimer = null;
      syncSearchingState();
    }, 120);
  }, true);
  document.addEventListener('input', function() {
    syncSearchingState();
  }, true);
  document.addEventListener('click', function(e) {
    var tgt = e.target;
    if (!tgt || !tgt.closest) return;
    if (tgt.closest('ytm-mobile-topbar-renderer, #masthead-container, ytm-search-box, header.mobile-topbar-header')) {
      setTimeout(syncSearchingState, 80);
      setTimeout(syncSearchingState, 260);
    }
    var btn = tgt.closest('button.ytp-mute-button, button[aria-label="Mute" i], button[aria-label="Unmute" i], .ytp-unmute, .ytm-unmute-button');
    if (!btn) return;
    var aria = (btn.getAttribute('aria-label') || '').toLowerCase();
    var curKey = getCurrentMediaKey();
    if (aria.indexOf('unmute') !== -1 || btn.classList.contains('ytp-unmute') || btn.classList.contains('ytm-unmute-button')) {
      userMutedVid = '';
    } else if (aria.indexOf('mute') !== -1) {
      userMutedVid = curKey;
    }
  }, true);

  try {
    var mqDark = window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)');
    if (mqDark) {
      var onMqChange = function() {
        var cfg = window.__tfCfg || {};
        if (cfg.theme === 'auto') {
          cfg.dark = !!mqDark.matches;
          applyTheme();
        }
      };
      if (mqDark.addEventListener) mqDark.addEventListener('change', onMqChange);
      else if (mqDark.addListener) mqDark.addListener(onMqChange);
    }
  } catch (e) {}

  window.addEventListener('yt-navigate-start', function() {
    window.__stUserPaused = false;
    playInFlight = false;
    lastPlayAttemptAt = 0;
    lastTopbarContrastKey = '';
    resetAdQueryCache();
    syncWatchTopbarVisibility();
    startFastAdBurst();
  }, { passive: true });

  ['yt-navigate-finish', 'yt-page-data-updated', 'popstate', 'DOMContentLoaded', 'load'].forEach(function(ev) {
    window.addEventListener(ev, function() {
      ensureBodyObserved();
      syncWatchTopbarVisibility();
      applyTheme();
      updateCss();
      checkPlayerAdsAndState();
      if (isMediaPath()) startFastAdBurst();
      markSponsoredCards();
      if (window.__stEnsureWatchMounted) window.__stEnsureWatchMounted();
      setTimeout(reportTheme, 180);
      setTimeout(reportTheme, 650);
    }, { passive: true });
  });

  // Single shared feed MutationObserver hub so bigscreen & hints scripts do not attach duplicate subtree observers
  var feedObsCallbacks = [];
  var feedObsInstance = null;
  var feedObsBound = false;
  function bindSharedFeedObserver() {
    if (feedObsBound || typeof MutationObserver === 'undefined' || !document.body) return;
    if (feedObsCallbacks.length === 0) return;
    try {
      feedObsInstance = new MutationObserver(function(mutations) {
        if (window.__tfInBg) return;
        domDirty = true;
        for (var fi = 0; fi < feedObsCallbacks.length; fi++) {
          try { feedObsCallbacks[fi](mutations); } catch (e) {}
        }
      });
      feedObsInstance.observe(document.body, { childList: true, subtree: true });
      feedObsBound = true;
    } catch (e) {}
  }
  window.__stRegisterFeedObserver = function(cb) {
    if (typeof cb !== 'function') return;
    if (feedObsCallbacks.indexOf(cb) === -1) feedObsCallbacks.push(cb);
    if (document.body) bindSharedFeedObserver();
    else document.addEventListener('DOMContentLoaded', bindSharedFeedObserver, { once: true, passive: true });
  };

  var domDirty = true;
  var lastHousekeepHref = location.href;
  var isCoreScrolling = false;
  var coreScrollTimer = null;
  window.addEventListener('scroll', function() {
    isCoreScrolling = true;
    if (coreScrollTimer) clearTimeout(coreScrollTimer);
    coreScrollTimer = setTimeout(function() {
      coreScrollTimer = null;
      isCoreScrolling = false;
    }, 250);
  }, { passive: true });

  var housekeepMs = (window.__tfCfg && window.__tfCfg.lite) ? 6000 : 3200;
  setInterval(function() {
    if (window.__tfInBg || document.hidden) return;
    var isLiteTick = !!(window.__tfCfg && window.__tfCfg.lite);
    if (isLiteTick && !isMediaPath()) return;
    checkPlayerAdsAndState();
    if (isMediaPath()) disableAmbientMode();
    if (window.__stInFullscreen || window.__stInPopup || isCoreScrolling) return;
    var curHref = location.href;
    var needsScan = domDirty || curHref !== lastHousekeepHref;
    lastHousekeepHref = curHref;
    if (window.__stEnsureWatchMounted) window.__stEnsureWatchMounted();
    if (!needsScan) return;
    domDirty = false;
    if (!isLiteTick && window.__stSyncBigScreen) window.__stSyncBigScreen();
    if (!isLiteTick) markSponsoredCards();
    if (!isLiteTick) reportTheme();
  }, housekeepMs);
})();
