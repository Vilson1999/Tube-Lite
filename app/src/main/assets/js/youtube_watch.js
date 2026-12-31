(function(){
  if (typeof window.__stAudio === 'undefined') window.__stAudio = __INIT_AUDIO__;
  if (typeof window.__stBPlay === 'undefined') window.__stBPlay = __INIT_BPLAY__;
  if (typeof window.__stAutoPlayNext === 'undefined') window.__stAutoPlayNext = __INIT_AUTOPLAY__;
  if (typeof window.__stDataSaver === 'undefined') window.__stDataSaver = __INIT_DATASAVER__;
  if (typeof window.__stBookmarkedIds === 'undefined') window.__stBookmarkedIds = {};
  if (window.__stWatchInstalled) {
    if (window.__stSyncWatchUI) window.__stSyncWatchUI();
    return;
  }
  window.__stWatchInstalled = true;

  var isYT = /(^|\.)youtube\.com$/i.test(location.hostname);
  if (!isYT) return;

  var STYLE_ID = 'st-watch-pills-css';
  var WRAP_ID = 'st-watch-pills';
  var OVERLAY_ID = 'st-audio-overlay';
  var mountRetries = 0;
  var mountTimer = null;
  var lastQualityMode = 'medium';
  var lastQualityVid = '';

  var SVG_NS = 'http://www.w3.org/2000/svg';
  var PATH_MUSIC = 'M12 3v10.55c-.59-.34-1.27-.55-2-.55-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4V7h4V3h-6z';
  var PATH_BOOKMARK_OFF = 'M17 3H7c-1.1 0-2 .9-2 2v16l7-3 7 3V5c0-1.1-.9-2-2-2zm0 15l-5-2.18L7 18V5h10v13z';
  var PATH_BOOKMARK_ON = 'M17 3H7c-1.1 0-2 .9-2 2v16l7-3 7 3V5c0-1.1-.9-2-2-2z';
  var PATH_PREV = 'M6 6h2v12H6zm3.5 6l8.5 6V6z';
  var PATH_NEXT = 'M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z';
  var PATH_PLAY = 'M8 5v14l11-7z';
  var PATH_PAUSE = 'M6 19h4V5H6v14zm8-14v14h4V5h-4z';

  function createSvgIcon(pathData, svgId, pathId) {
    var svg = document.createElementNS(SVG_NS, 'svg');
    svg.setAttribute('viewBox', '0 0 24 24');
    if (svgId) svg.setAttribute('id', svgId);
    var p = document.createElementNS(SVG_NS, 'path');
    p.setAttribute('d', pathData);
    if (pathId) p.setAttribute('id', pathId);
    svg.appendChild(p);
    return svg;
  }

  function makeOverlayButton(id, className, ariaLabel, child) {
    var b = document.createElement('button');
    b.type = 'button';
    b.id = id;
    b.className = className;
    if (ariaLabel) b.setAttribute('aria-label', ariaLabel);
    if (child) b.appendChild(child);
    return b;
  }

  function buildMusicOverlayDom() {
    var ov = document.createElement('div');
    ov.id = OVERLAY_ID;

    var poster = document.createElement('img');
    poster.className = 'st-ov-bg';
    poster.id = 'st-ov-poster';
    poster.setAttribute('decoding', 'async');
    poster.setAttribute('alt', '');

    var scrim = document.createElement('div');
    scrim.className = 'st-ov-scrim';

    var center = document.createElement('div');
    center.className = 'st-ov-center';
    var controls = document.createElement('div');
    controls.className = 'st-ov-controls';
    var prevBtn = makeOverlayButton('st-ov-prev', 'st-ctrl-btn', 'Previous', createSvgIcon(PATH_PREV));
    var playBtn = makeOverlayButton('st-ov-play', 'st-ctrl-btn st-ctrl-main', 'Play or pause', createSvgIcon(PATH_PAUSE, 'st-ov-play-icon', 'st-ov-play-path'));
    var nextBtn = makeOverlayButton('st-ov-next', 'st-ctrl-btn', 'Next', createSvgIcon(PATH_NEXT));
    controls.appendChild(prevBtn);
    controls.appendChild(playBtn);
    controls.appendChild(nextBtn);

    var progress = document.createElement('div');
    progress.className = 'st-ov-progress';
    var curEl = document.createElement('span');
    curEl.className = 'st-ov-time';
    curEl.id = 'st-ov-cur';
    curEl.textContent = '0:00';
    var seekEl = document.createElement('input');
    seekEl.type = 'range';
    seekEl.className = 'st-ov-seek';
    seekEl.id = 'st-ov-seek';
    seekEl.min = '0';
    seekEl.max = '100';
    seekEl.step = '0.1';
    seekEl.value = '0';
    seekEl.setAttribute('aria-label', 'Playback progress');
    var durEl = document.createElement('span');
    durEl.className = 'st-ov-time';
    durEl.id = 'st-ov-dur';
    durEl.textContent = '0:00';
    progress.appendChild(curEl);
    progress.appendChild(seekEl);
    progress.appendChild(durEl);

    center.appendChild(controls);
    center.appendChild(progress);
    ov.appendChild(poster);
    ov.appendChild(scrim);
    ov.appendChild(center);
    return ov;
  }

  function ensureStyles() {
    if (document.getElementById(STYLE_ID)) return;
    var s = document.createElement('style');
    s.id = STYLE_ID;
    s.textContent = [
      '#st-watch-pills{position:static !important;display:flex !important;align-items:center;justify-content:flex-start;gap:8px;margin:6px 0 8px 0;padding:2px 12px;width:100%;box-sizing:border-box;min-height:36px;clear:both;overflow-x:auto;-webkit-overflow-scrolling:touch;z-index:0 !important;}',
      'html[data-st-hide-watch-topbar="1"] ytm-chip-cloud-renderer,html[data-st-hide-watch-topbar="1"] yt-chip-cloud-renderer,html[data-st-hide-watch-topbar="1"] ytm-related-chip-cloud-renderer,html[data-st-hide-watch-topbar="1"] yt-related-chip-cloud-renderer,html[data-st-hide-watch-topbar="1"] ytm-feed-filter-chip-bar-renderer,html[data-st-hide-watch-topbar="1"] chip-bar-view-model,html[data-st-hide-watch-topbar="1"] .chip-bar,html[data-st-hide-watch-topbar="1"] .chip-bar-contents,html[data-st-hide-watch-topbar="1"] .related-chips-slot-wrapper,html[data-st-hide-watch-topbar="1"] .related-chips,html[data-st-hide-watch-topbar="1"] #chips-wrapper,html[data-st-hide-watch-topbar="1"] ytm-slim-video-metadata-section-renderer,html[data-st-hide-watch-topbar="1"] ytm-slim-video-information-renderer,html[data-st-hide-watch-topbar="1"] ytm-slim-owner-renderer,html[data-st-hide-watch-topbar="1"] ytm-slim-video-action-bar-renderer,html[data-st-hide-watch-topbar="1"] ytm-watch-metadata,html[data-st-hide-watch-topbar="1"] [data-st-watch-unstick="1"]{position:relative !important;top:auto !important;bottom:auto !important;left:auto !important;right:auto !important;inset:auto !important;transform:none !important;z-index:auto !important;}',
      'html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode):not([data-st-in-fs="1"]) #player-container-id{z-index:2 !important;isolation:isolate !important;background-color:#000 !important;}',
      'html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode):not([data-st-in-fs="1"]) #player-container-id #player,html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode):not([data-st-in-fs="1"]) #player-container-id ytm-player{z-index:0 !important;}',
      'html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode):not([data-st-in-fs="1"]) #player-container-id #player-control-container,html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode):not([data-st-in-fs="1"]) #player-container-id ytm-custom-control,html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode):not([data-st-in-fs="1"]) #player-control-overlay{z-index:5 !important;}',
      'html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode) ytm-watch-next-secondary-results-renderer,html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode) #related,html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode) ytm-reel-shelf-renderer,html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode) [data-st-shorts-shelf="1"],html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode) [data-st-shorts-row="1"],html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode) [data-st-short-item="1"],html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode) ytm-reel-item-renderer,html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode) ytm-shorts-lockup-view-model,html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode) ytm-shorts-lockup-view-model-v2,html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode) shorts-lockup-view-model,html[data-st-hide-watch-topbar="1"]:not(.st-popup-mode) yt-shorts-lockup-view-model{position:relative !important;z-index:0 !important;isolation:isolate !important;}',
      'ytm-app-promo,ytm-open-app-button,a[href*="intent://"],[data-st-open-app="1"]{display:none !important;visibility:hidden !important;pointer-events:none !important;}',
      'ytm-slim-owner-renderer{flex:0 0 auto !important;flex-shrink:0 !important;overflow:visible !important;}',
      'ytm-slim-owner-renderer .slim-owner-profile-icon,ytm-slim-owner-renderer yt-profile-icon,ytm-slim-owner-renderer ytm-profile-icon,ytm-slim-owner-renderer yt-avatar-shape,ytm-slim-owner-renderer yt-decorated-avatar-view-model,ytm-slim-owner-renderer .slim-owner-icon-and-title{flex:0 0 auto !important;flex-shrink:0 !important;min-width:36px !important;overflow:visible !important;}',
      'ytm-slim-owner-renderer ytm-subscribe-button-renderer,ytm-slim-owner-renderer .slim-owner-subscribe-button,ytm-slim-owner-renderer yt-subscribe-button-view-model,ytm-slim-owner-renderer subscribe-button-view-model{margin-left:14px !important;flex:0 0 auto !important;flex-shrink:0 !important;position:relative !important;z-index:1 !important;}',
      '#st-watch-pills.st-watch-pills-row{position:static !important;display:flex !important;align-items:center;justify-content:flex-start;gap:8px;margin:6px 0 8px 0;padding:2px 12px;width:100%;box-sizing:border-box;min-height:36px;clear:both;overflow-x:auto;-webkit-overflow-scrolling:touch;z-index:0 !important;}',
      '#st-watch-pills.st-watch-pills-inline{position:static !important;display:inline-flex !important;align-items:center;justify-content:flex-start;gap:6px;margin:0 0 0 8px !important;padding:0 !important;width:auto !important;flex:0 0 auto !important;flex-shrink:0 !important;box-sizing:border-box;min-height:32px;overflow:visible !important;z-index:0 !important;}',
      '#st-watch-pills.st-watch-pills-inline .st-mode-pill{padding:0 10px !important;gap:4px !important;}',
      '.st-mode-pill{display:inline-flex;align-items:center;justify-content:center;gap:5px;height:32px;padding:0 12px;border-radius:18px;border:none;outline:none;cursor:pointer;font-family:Roboto,Arial,sans-serif;font-size:12px;font-weight:600;line-height:1;white-space:nowrap;flex-shrink:0;-webkit-tap-highlight-color:transparent;transition:background-color 140ms ease,color 140ms ease,transform 100ms ease;}',
      '.st-mode-pill:active{transform:scale(0.95);}',
      '.st-mode-pill svg{width:15px;height:15px;flex-shrink:0;fill:currentColor;}',
      '.st-mode-pill.st-off-dark{background:#FFFFFF !important;color:#0F0F0F !important;}',
      '.st-mode-pill.st-off-light{background:#0F0F0F !important;color:#FFFFFF !important;}',
      '.st-mode-pill.st-on{background:#00BCD4 !important;color:#081C20 !important;}',
      'video.st-video-hidden{opacity:0 !important;visibility:hidden !important;}',
      '#st-audio-overlay{position:absolute;top:0;right:0;bottom:0;left:0;inset:0;z-index:18;display:flex;flex-direction:column;align-items:center;justify-content:flex-end;padding:10px 10px 12px 10px;box-sizing:border-box;overflow:hidden;pointer-events:auto;background:#0f0f0f;user-select:none;-webkit-user-select:none;}',
      '#st-audio-overlay .st-ov-bg{position:absolute;top:0;right:0;bottom:0;left:0;inset:0;width:100%;height:100%;object-fit:cover;filter:none;opacity:1;transform:none;pointer-events:none;z-index:0;}',
      '#st-audio-overlay .st-ov-scrim{position:absolute;top:0;right:0;bottom:0;left:0;inset:0;background:transparent;pointer-events:none;z-index:1;}',
      '#st-audio-overlay.st-ov-light .st-ov-scrim{background:transparent;}',
      '#st-audio-overlay .st-ov-center{position:relative;z-index:2;width:100%;max-width:420px;display:flex;flex-direction:column;align-items:center;gap:10px;padding:8px 12px;box-sizing:border-box;background:transparent;border:none;box-shadow:none;}',
      '#st-audio-overlay .st-ov-controls{display:flex;align-items:center;justify-content:center;gap:20px;}',
      '#st-audio-overlay .st-ctrl-btn{width:42px;height:42px;border-radius:50%;border:1px solid rgba(0,229,255,0.72);background:rgba(0,188,212,0.22);color:#00E5FF;display:inline-flex;align-items:center;justify-content:center;cursor:pointer;padding:0;box-shadow:0 3px 12px rgba(0,0,0,0.68),0 1px 3px rgba(0,0,0,0.85);-webkit-tap-highlight-color:transparent;transition:transform 100ms ease,background-color 140ms ease;}',
      '#st-audio-overlay .st-ctrl-btn svg{width:22px;height:22px;fill:currentColor;}',
      '#st-audio-overlay .st-ctrl-btn.st-ctrl-main{width:50px;height:50px;background:rgba(0,188,212,0.95);color:#081C20;border:1.5px solid rgba(255,255,255,0.7);box-shadow:0 4px 12px rgba(0,0,0,0.65);}',
      '#st-audio-overlay .st-ctrl-btn.st-ctrl-main svg{width:26px;height:26px;}',
      '#st-audio-overlay .st-ctrl-btn:active{transform:scale(0.92);}',
      '#st-audio-overlay .st-ov-progress{width:100%;display:flex;align-items:center;gap:8px;}',
      '#st-audio-overlay .st-ov-time{font-family:Roboto,Arial,sans-serif;font-size:11px;font-weight:600;color:rgba(255,255,255,0.98);min-width:34px;text-align:center;text-shadow:0 1px 3px rgba(0,0,0,0.9);font-variant-numeric:tabular-nums;}',
      '#st-audio-overlay .st-ov-seek{-webkit-appearance:none;appearance:none;flex:1;height:5px;border-radius:999px;background:rgba(255,255,255,0.34);outline:none;cursor:pointer;margin:0;box-shadow:0 1px 4px rgba(0,0,0,0.65);}',
      '#st-audio-overlay .st-ov-seek::-webkit-slider-thumb{-webkit-appearance:none;appearance:none;width:14px;height:14px;border-radius:50%;background:#FF0033;border:2px solid #FFFFFF;box-shadow:0 1px 4px rgba(0,0,0,0.7);cursor:pointer;}',
      '@keyframes st-player-spin{from{transform:rotate(0deg);}to{transform:rotate(360deg);}}',
      '#movie_player .ytp-spinner,#movie_player .ytp-spinner-container,.html5-video-player .ytp-spinner,.html5-video-player .ytp-spinner-container,#player-container-id .player-loading-overlay,#player-container-id ytm-spinner,#player-container-id tp-yt-paper-spinner-lite,#player-container-id paper-spinner-lite{display:none !important;visibility:hidden !important;opacity:0 !important;}',
      '#st-player-loader{position:absolute;top:0;right:0;bottom:0;left:0;inset:0;display:none;align-items:center;justify-content:center;pointer-events:none;z-index:22;background:transparent;}',
      '#st-player-loader.st-loading{display:flex;}',
      'html.st-popup-mode #st-player-loader{display:none !important;}',
      '#st-player-loader .st-player-ring{width:44px;height:44px;border-radius:50%;border:3.5px solid rgba(255,0,51,0.22);border-top-color:#FF0033;box-sizing:border-box;}',
      '#st-player-loader.st-loading .st-player-ring{animation:st-player-spin 0.75s linear infinite;will-change:transform;}',
      '@supports not (gap: 1px){#st-watch-pills .st-mode-pill + .st-mode-pill{margin-left:6px !important;}#st-audio-overlay .st-ov-controls .st-ctrl-btn + .st-ctrl-btn{margin-left:20px;}#st-audio-overlay .st-ov-progress > * + *{margin-left:8px;}}'
    ].join('');
    (document.head || document.documentElement).appendChild(s);
  }

  function isPageDark() {
    var htmlDark = document.documentElement && document.documentElement.hasAttribute('dark');
    if (htmlDark) return true;
    var cfg = window.__tfCfg;
    if (cfg && cfg.theme === 'dark') return true;
    if (cfg && cfg.theme === 'light') return false;
    var meta = document.querySelector('meta[name="theme-color"]');
    if (meta) {
      var c = (meta.getAttribute('content') || '').trim().toLowerCase();
      if (/^#[0-9a-f]{6}$/.test(c)) {
        var r = parseInt(c.substr(1,2),16), g = parseInt(c.substr(3,2),16), b = parseInt(c.substr(5,2),16);
        return (0.299*r + 0.587*g + 0.114*b) < 128;
      }
    }
    return cfg ? !!cfg.dark : true;
  }

  function isShortsPage() {
    return (location.pathname || '').indexOf('/shorts') === 0;
  }

  function shouldKeepAliveNow() {
    if (isShortsPage()) return false;
    if (window.__stAudio) return true;
    if (window.__stBPlay) return true;
    if (window.__stInPopup || window.__stMiniAudio) return true;
    return false;
  }

  function applyAudioAndVideoState() {
    var videos = document.querySelectorAll('video');
    var player = document.querySelector('#movie_player, .html5-video-player, #player-container-id');
    var onShorts = isShortsPage();
    var audioOn = !!window.__stAudio && !onShorts;
    var dataSaverOn = !!window.__stDataSaver && !onShorts;
    var hideVideo = !onShorts && (audioOn || (!!window.__tfInBg && shouldKeepAliveNow()));
    var currentVid = extractVideoId();

    for (var vi = 0; vi < videos.length; vi++) {
      if (hideVideo) {
        videos[vi].classList.add('st-video-hidden');
      } else {
        videos[vi].classList.remove('st-video-hidden');
      }
    }

    // Apply quality cap: Music Mode -> tiny, Data Saver -> tiny..medium (360p max), default -> 360p (medium) on both Lite & Standard
    var prefQ = (window.__stQuality || (window.__tfCfg && window.__tfCfg.quality) || 'medium');
    var desiredMode = audioOn ? 'tiny' : (dataSaverOn ? 'saver' : (prefQ && prefQ !== 'auto' ? ('pref:' + prefQ) : 'auto'));
    if (player && typeof player.setPlaybackQuality === 'function') {
      try {
        if (desiredMode !== lastQualityMode || (desiredMode !== 'auto' && currentVid && currentVid !== lastQualityVid)) {
          lastQualityMode = desiredMode;
          lastQualityVid = currentVid || '';
          if (desiredMode === 'tiny') {
            if (player.setPlaybackQualityRange) player.setPlaybackQualityRange('tiny', 'tiny');
            player.setPlaybackQuality('tiny');
          } else if (desiredMode === 'saver') {
            if (player.setPlaybackQualityRange) player.setPlaybackQualityRange('tiny', 'medium');
            player.setPlaybackQuality('medium');
          } else if (desiredMode.indexOf('pref:') === 0) {
            var targetQ = desiredMode.slice(5);
            if (typeof player.getAvailableQualityLevels === 'function') {
              var levels = player.getAvailableQualityLevels();
              if (levels && levels.length && levels.indexOf(targetQ) === -1) {
                if (levels.indexOf('medium') !== -1) targetQ = 'medium';
                else if (levels.indexOf('small') !== -1) targetQ = 'small';
                else if (levels.indexOf('large') !== -1) targetQ = 'large';
              }
            }
            if (player.setPlaybackQualityRange) player.setPlaybackQualityRange(targetQ, targetQ);
            player.setPlaybackQuality(targetQ);
          } else {
            if (player.setPlaybackQualityRange) player.setPlaybackQualityRange('auto', 'auto');
            player.setPlaybackQuality('auto');
          }
        }
      } catch (e) {}
    }

    var existingOverlay = document.getElementById(OVERLAY_ID);
    var onWatch = isWatchPage();
    if (audioOn && onWatch && player) {
      ensureStyles();
      var dark = isPageDark();
      if (!existingOverlay) {
        existingOverlay = buildMusicOverlayDom();

        var stopAll = function(e) { e.stopPropagation(); };
        existingOverlay.addEventListener('click', stopAll);
        existingOverlay.addEventListener('touchstart', stopAll, { passive: true });

        var prevBtn = existingOverlay.querySelector('#st-ov-prev');
        if (prevBtn) prevBtn.addEventListener('click', function(e) { e.stopPropagation(); e.preventDefault(); if (window.__stMediaAction) window.__stMediaAction('prev'); });
        var playBtn = existingOverlay.querySelector('#st-ov-play');
        if (playBtn) playBtn.addEventListener('click', function(e) { e.stopPropagation(); e.preventDefault(); if (window.__stMediaAction) window.__stMediaAction('toggle'); setTimeout(syncMusicOverlay, 80); });
        var nextBtn = existingOverlay.querySelector('#st-ov-next');
        if (nextBtn) nextBtn.addEventListener('click', function(e) { e.stopPropagation(); e.preventDefault(); if (window.__stMediaAction) window.__stMediaAction('next'); });

        var seekEl = existingOverlay.querySelector('#st-ov-seek');
        if (seekEl) {
          seekEl.addEventListener('input', function(e) {
            e.stopPropagation();
            var v = document.querySelector('video.html5-main-video') || document.querySelector('video');
            if (v && isFinite(v.duration) && v.duration > 0) {
              var pct = parseFloat(seekEl.value) || 0;
              var t = (pct / 100) * v.duration;
              try { v.currentTime = t; } catch (err) {}
              var curEl = document.getElementById('st-ov-cur');
              if (curEl) curEl.textContent = formatTime(t);
              seekEl.style.background = 'linear-gradient(to right,#FF0033 0%,#FF0033 ' + pct + '%,rgba(255,255,255,0.34) ' + pct + '%,rgba(255,255,255,0.34) 100%)';
            }
          });
        }

        var cs = getComputedStyle(player);
        if (cs.position === 'static') player.style.position = 'relative';
        player.appendChild(existingOverlay);
      }
      existingOverlay.className = dark ? 'st-ov-dark' : 'st-ov-light';
      syncMusicOverlay();
      startMusicSyncLoop();
    } else if (existingOverlay) {
      stopMusicSyncLoop();
      lastOverlayVid = '';
      lastOverlayPaused = null;
      lastOverlaySec = -1;
      existingOverlay.__stVideo = null;
      existingOverlay.remove();
    } else {
      stopMusicSyncLoop();
    }
    syncPlayerLoader(player);
  }

  var LOADER_ID = 'st-player-loader';
  var isVideoBuffering = false;
  var loaderShowTimer = null;

  function ensureLoaderHooks(video) {
    if (!video || video.__stLoaderHooked) return;
    video.__stLoaderHooked = true;
    ['loadstart', 'waiting', 'stalled', 'seeking', 'emptied'].forEach(function(ev) {
      video.addEventListener(ev, function() {
        isVideoBuffering = true;
        syncPlayerLoader();
      }, { passive: true });
    });
    ['playing', 'canplay', 'canplaythrough', 'seeked', 'pause', 'ended', 'error'].forEach(function(ev) {
      video.addEventListener(ev, function() {
        isVideoBuffering = false;
        syncPlayerLoader();
      }, { passive: true });
    });
    video.addEventListener('timeupdate', function() {
      if (isVideoBuffering && !video.paused && !video.ended && video.readyState >= 3) {
        isVideoBuffering = false;
        syncPlayerLoader();
      }
    }, { passive: true });
  }

  function syncPlayerLoader(playerOpt) {
    var existing = document.getElementById(LOADER_ID);
    if (!isWatchPage() || isShortsPage()) {
      isVideoBuffering = false;
      if (loaderShowTimer) { clearTimeout(loaderShowTimer); loaderShowTimer = null; }
      if (existing) existing.classList.remove('st-loading');
      return;
    }
    var player = playerOpt || document.querySelector('#movie_player, .html5-video-player, #player-container-id');
    if (!player) return;
    ensureStyles();
    if (!existing || existing.parentNode !== player) {
      if (existing) existing.remove();
      existing = document.createElement('div');
      existing.id = LOADER_ID;
      existing.setAttribute('aria-hidden', 'true');
      var ring = document.createElement('div');
      ring.className = 'st-player-ring';
      existing.appendChild(ring);
      var pcs = getComputedStyle(player);
      if (pcs.position === 'static') player.style.position = 'relative';
      player.appendChild(existing);
    }
    var video = player.querySelector('video.html5-main-video') || player.querySelector('video') || document.querySelector('video');
    if (video) ensureLoaderHooks(video);
    var shouldShow = !window.__stUserPaused && (!video || (!video.ended && (video.readyState < 3 || isVideoBuffering)));
    if (shouldShow) {
      if (!existing.classList.contains('st-loading') && !loaderShowTimer) {
        loaderShowTimer = setTimeout(function() {
          loaderShowTimer = null;
          var curLoader = document.getElementById(LOADER_ID);
          if (!curLoader) return;
          var curVideo = document.querySelector('#movie_player video.html5-main-video, video.html5-main-video, video');
          var stillNeed = !window.__stUserPaused && isWatchPage() && !isShortsPage() &&
            (!curVideo || (!curVideo.ended && (curVideo.readyState < 3 || isVideoBuffering)));
          if (stillNeed) curLoader.classList.add('st-loading');
        }, 220);
      }
    } else {
      if (loaderShowTimer) { clearTimeout(loaderShowTimer); loaderShowTimer = null; }
      existing.classList.remove('st-loading');
    }
  }

  var musicSyncTimer = null;
  var lastOverlayVid = '';
  var lastOverlayPaused = null;

  function formatTime(sec) {
    if (!isFinite(sec) || sec < 0) return '0:00';
    var total = Math.floor(sec);
    var h = Math.floor(total / 3600);
    var m = Math.floor((total % 3600) / 60);
    var s = total % 60;
    var ss = s < 10 ? ('0' + s) : ('' + s);
    return h > 0 ? (h + ':' + (m < 10 ? '0' + m : m) + ':' + ss) : (m + ':' + ss);
  }

  var lastOverlaySec = -1;

  function syncMusicOverlay(force) {
    var ov = document.getElementById(OVERLAY_ID);
    if (!ov) return;
    var refs = ov.__stRefs;
    if (!refs) {
      refs = {
        poster: ov.querySelector('#st-ov-poster'),
        playPath: ov.querySelector('#st-ov-play-path'),
        curEl: ov.querySelector('#st-ov-cur'),
        durEl: ov.querySelector('#st-ov-dur'),
        seekEl: ov.querySelector('#st-ov-seek')
      };
      ov.__stRefs = refs;
    }
    var vid = extractVideoId();
    var poster = refs.poster;
    if (vid && poster && (vid !== lastOverlayVid || !poster.getAttribute('src'))) {
      lastOverlayVid = vid;
      lastOverlaySec = -1;
      poster.onerror = function() {
        poster.onerror = null;
        poster.src = 'https://i.ytimg.com/vi/' + vid + '/default.jpg';
      };
      poster.src = 'https://i.ytimg.com/vi/' + vid + '/mqdefault.jpg';
    }
    var v = (ov.__stVideo && ov.__stVideo.isConnected)
      ? ov.__stVideo
      : (document.querySelector('video.html5-main-video') || document.querySelector('video'));
    ov.__stVideo = v || null;
    var playPath = refs.playPath;
    var curEl = refs.curEl;
    var durEl = refs.durEl;
    var seekEl = refs.seekEl;
    if (v) {
      var pausedChanged = lastOverlayPaused !== v.paused;
      var cur = isFinite(v.currentTime) && v.currentTime >= 0 ? v.currentTime : 0;
      var curSec = Math.floor(cur);
      if (force === false && !pausedChanged && curSec === lastOverlaySec) return;
      lastOverlaySec = curSec;
      if (playPath && pausedChanged) {
        lastOverlayPaused = v.paused;
        playPath.setAttribute('d', v.paused ? PATH_PLAY : PATH_PAUSE);
      }
      var dur = isFinite(v.duration) && v.duration > 0 ? v.duration : 0;
      var curTxt = formatTime(cur);
      var durTxt = formatTime(dur);
      if (curEl && curEl.textContent !== curTxt) curEl.textContent = curTxt;
      if (durEl && durEl.textContent !== durTxt) durEl.textContent = durTxt;
      if (seekEl && document.activeElement !== seekEl) {
        var pct = dur > 0 ? Math.min(100, Math.max(0, (cur / dur) * 100)) : 0;
        var pctStr = (Math.round(pct * 2) / 2).toFixed(1);
        if (seekEl.value !== pctStr) {
          seekEl.value = pctStr;
          seekEl.style.background = 'linear-gradient(to right,#FF0033 0%,#FF0033 ' + pctStr + '%,rgba(255,255,255,0.34) ' + pctStr + '%,rgba(255,255,255,0.34) 100%)';
        }
      }
    }
  }

  var cachedSyncVideo = null;
  function startMusicSyncLoop() {
    if (musicSyncTimer) return;
    musicSyncTimer = setInterval(function() {
      if (window.__tfInBg || window.__stInPopup || document.hidden) return;
      if (!document.getElementById(OVERLAY_ID)) {
        cachedSyncVideo = null;
        stopMusicSyncLoop();
        return;
      }
      if (!cachedSyncVideo || !cachedSyncVideo.isConnected) {
        cachedSyncVideo = document.querySelector('video.html5-main-video') || document.querySelector('video');
      }
      var v = cachedSyncVideo;
      if (v && (v.paused || v.ended)) {
        syncMusicOverlay();
        stopMusicSyncLoop();
        return;
      }
      syncMusicOverlay();
    }, 1000);
  }

  function stopMusicSyncLoop() {
    if (musicSyncTimer) {
      clearInterval(musicSyncTimer);
      musicSyncTimer = null;
    }
  }

  function toggleAudioMode() {
    window.__stAudio = !window.__stAudio;
    try {
      if (window.TubeFlowBridge && window.TubeFlowBridge.onAudioModeChanged) {
        window.TubeFlowBridge.onAudioModeChanged(!!window.__stAudio);
      }
    } catch (e) {}
    updatePills();
    applyAudioAndVideoState();
  }

  function toggleBookmark() {
    var vid = extractVideoId();
    if (!vid) return;
    var title = extractMediaTitle() || 'YouTube Video';
    var url = location.href;
    var thumb = 'https://i.ytimg.com/vi/' + vid + '/mqdefault.jpg';
    var nextSaved = !window.__stBookmarkedIds[vid];
    window.__stBookmarkedIds[vid] = nextSaved;
    try {
      if (window.TubeFlowBridge && window.TubeFlowBridge.onBookmarkToggled) {
        window.TubeFlowBridge.onBookmarkToggled(vid, title, url, thumb);
      }
    } catch (e) {}
    updatePills();
  }

  window.__stSetBookmarkIds = function(ids) {
    var map = {};
    if (Array.isArray(ids)) {
      for (var i = 0; i < ids.length; i++) {
        if (ids[i]) map[String(ids[i])] = true;
      }
    }
    window.__stBookmarkedIds = map;
    updatePills();
  };

  function stylePill(btn, isOn, dark) {
    if (!btn) return;
    var nextCls = 'st-mode-pill ' + (isOn ? 'st-on' : (dark ? 'st-off-dark' : 'st-off-light'));
    var nextPressed = isOn ? 'true' : 'false';
    if (btn.className !== nextCls) btn.className = nextCls;
    if (btn.getAttribute('aria-pressed') !== nextPressed) btn.setAttribute('aria-pressed', nextPressed);
  }

  function ensureOwnerAvatarClearance(subHost) {
    try {
      var target = subHost || findSubscribeHost();
      if (!target || !target.getBoundingClientRect) return;
      var ownerRow = target.closest && target.closest(
        'ytm-slim-owner-renderer, #owner, ytm-slim-video-action-bar-renderer'
      );
      var scope = ownerRow || target.parentNode;
      if (!scope || !scope.querySelectorAll) return;

      var rowParent = scope.parentNode;
      var searchRoot = (rowParent && rowParent.querySelectorAll &&
        (getComputedStyle(rowParent).display === 'flex' || getComputedStyle(rowParent).display === 'inline-flex'))
        ? rowParent
        : scope;

      var subBtn = target.querySelector('button, a') || target;
      var subRect = subBtn.getBoundingClientRect();
      if (subRect.width < 16 || subRect.height < 16) return;

      var subWrap = target.closest && target.closest(
        'ytm-subscribe-button-renderer, yt-subscribe-button-view-model, subscribe-button-view-model, .slim-owner-subscribe-button, #subscribe-button'
      ) || target;

      var avatarCandidates = searchRoot.querySelectorAll(
        'yt-avatar-shape, yt-decorated-avatar-view-model, ytm-profile-icon, yt-profile-icon, .slim-owner-profile-icon, #avatar, a[href*="/@"] img, a[href*="/channel/"] img, img'
      );
      var bestAvatar = null;
      var bestRight = -1;
      for (var i = 0; i < avatarCandidates.length; i++) {
        var el = avatarCandidates[i];
        if (!el || el === target || el === subBtn) continue;
        if (target.contains && target.contains(el)) continue;
        if (el.closest && el.closest('#' + WRAP_ID)) continue;
        var r = el.getBoundingClientRect();
        if (r.width < 18 || r.height < 18 || r.width > 80 || r.height > 80) continue;
        var vertOverlap = Math.min(r.bottom, subRect.bottom) - Math.max(r.top, subRect.top);
        if (vertOverlap < 10) continue;
        if (r.left >= subRect.left - 4) continue;
        if (r.right > bestRight) {
          bestRight = r.right;
          bestAvatar = el;
        }
      }
      if (!bestAvatar) return;

      bestAvatar.style.setProperty('flex', '0 0 auto', 'important');
      bestAvatar.style.setProperty('flex-shrink', '0', 'important');
      bestAvatar.style.setProperty('overflow', 'visible', 'important');
      var avParent = bestAvatar.parentNode;
      for (var depth = 0; depth < 3 && avParent && avParent !== searchRoot; depth++) {
        if (avParent.style) {
          avParent.style.setProperty('flex-shrink', '0', 'important');
          avParent.style.setProperty('overflow', 'visible', 'important');
        }
        avParent = avParent.parentNode;
      }
      subWrap.style.setProperty('flex', '0 0 auto', 'important');
      subWrap.style.setProperty('flex-shrink', '0', 'important');

      var aRect = bestAvatar.getBoundingClientRect();
      var sRect = subBtn.getBoundingClientRect();
      var gap = sRect.left - aRect.right;
      var desiredGap = 12;
      if (gap < desiredGap) {
        var curMl = parseFloat(getComputedStyle(subWrap).marginLeft) || 0;
        var nextMl = Math.min(Math.max(14, Math.ceil(curMl + (desiredGap - gap))), 72);
        subWrap.style.setProperty('margin-left', nextMl + 'px', 'important');
      }
      if (searchRoot !== scope && searchRoot.style) {
        var rootCs = getComputedStyle(searchRoot);
        var isRowFlex = (rootCs.display === 'flex' || rootCs.display === 'inline-flex') &&
          (rootCs.flexDirection || 'row').indexOf('row') === 0;
        var hasFeedOrChips = searchRoot.querySelector &&
          !!searchRoot.querySelector('ytm-watch-next-secondary-results-renderer, ytm-chip-cloud-renderer, ytm-related-chip-cloud-renderer, ytm-item-section-renderer');
        if (isRowFlex && !hasFeedOrChips) {
          searchRoot.style.setProperty('overflow-x', 'auto', 'important');
          searchRoot.style.setProperty('-webkit-overflow-scrolling', 'touch');
        }
      }
    } catch (e) {}
  }

  function updatePills() {
    var wrap = document.getElementById(WRAP_ID);
    if (!wrap) return;
    var dark = isPageDark();
    stylePill(wrap.querySelector('#st-pill-audio'), !!window.__stAudio, dark);
    var bmBtn = wrap.querySelector('#st-pill-bookmark');
    var vid = extractVideoId();
    var saved = !!(vid && window.__stBookmarkedIds && window.__stBookmarkedIds[vid]);
    stylePill(bmBtn, saved, dark);
    if (bmBtn) {
      var bmPath = bmBtn.querySelector('path');
      var nextBmD = saved ? PATH_BOOKMARK_ON : PATH_BOOKMARK_OFF;
      if (bmPath && bmPath.getAttribute('d') !== nextBmD) bmPath.setAttribute('d', nextBmD);
      var bmLbl = bmBtn.querySelector('span');
      var nextBmTxt = saved ? 'Saved' : 'Save';
      if (bmLbl && bmLbl.textContent !== nextBmTxt) bmLbl.textContent = nextBmTxt;
    }
    if (isWatchPage() && !isVideoBuffering) {
      var avKey = (vid || '') + ':' + (window.innerWidth || 0);
      if (avKey !== lastAvatarClearanceKey) {
        lastAvatarClearanceKey = avKey;
        ensureOwnerAvatarClearance(null);
      }
    }
  }

  var lastAvatarClearanceKey = '';
  var lastOpenAppHref = '';
  var lastHref = location.href;

  function isWatchPage() {
    var p = location.pathname || '';
    return p === '/watch' || p === '/watch/' || p.indexOf('/live/') === 0;
  }

  function isInsidePlayerOrChrome(el) {
    if (!el || !el.closest) return false;
    return !!el.closest(
      '#movie_player, #player-container-id, .html5-video-player, .player-container, ytm-player-response, ytm-mobile-topbar-renderer, #masthead-container, #player, .watch-below-the-player > #player-container-id, ytm-engagement-panel-section-list-renderer, ytm-dialog, tp-yt-paper-dialog, ytm-bottom-sheet-renderer, [role="dialog"]'
    );
  }

  /*__ST_UNSTICK_HELPERS__*/

  function findSubscribeHost() {
    var selectors = [
      'ytm-subscribe-button-renderer',
      'yt-subscribe-button-view-model',
      'subscribe-button-view-model',
      '#subscribe-button',
      'ytm-slim-owner-renderer .slim-owner-subscribe-button'
    ];
    for (var s = 0; s < selectors.length; s++) {
      var list = document.querySelectorAll(selectors[s]);
      for (var i = 0; i < list.length; i++) {
        var el = list[i];
        if (!el || !el.parentNode) continue;
        if (el.closest && el.closest('#' + WRAP_ID)) continue;
        if (isInsidePlayerOrChrome(el)) continue;
        if (el.offsetParent !== null) return el;
      }
    }
    var ariaBtns = document.querySelectorAll(
      'ytm-slim-owner-renderer button[aria-label*="Subscribe" i], #owner button[aria-label*="Subscribe" i], ytm-slim-video-metadata-section-renderer button[aria-label*="Subscribe" i]'
    );
    for (var j = 0; j < ariaBtns.length; j++) {
      var btn = ariaBtns[j];
      if (!btn || !btn.parentNode) continue;
      if (btn.closest && btn.closest('#' + WRAP_ID)) continue;
      if (isInsidePlayerOrChrome(btn)) continue;
      if (btn.offsetParent !== null) return btn;
    }
    return null;
  }

  function findFallbackRowHost() {
    var rowSelectors = [
      'ytm-slim-owner-renderer',
      'ytm-slim-video-information-renderer',
      'ytm-slim-video-metadata-section-renderer',
      'ytm-slim-video-action-bar-renderer',
      '#owner',
      'ytm-watch-metadata'
    ];
    for (var i = 0; i < rowSelectors.length; i++) {
      var el = document.querySelector(rowSelectors[i]);
      if (el && el.parentNode && el.offsetParent !== null && !isInsidePlayerOrChrome(el)) {
        return el;
      }
    }
    return null;
  }

  function getOrCreateWrap() {
    var wrap = document.getElementById(WRAP_ID);
    if (wrap) return wrap;

    wrap = document.createElement('div');
    wrap.id = WRAP_ID;

    var audioBtn = document.createElement('button');
    audioBtn.id = 'st-pill-audio';
    audioBtn.type = 'button';
    audioBtn.appendChild(createSvgIcon(PATH_MUSIC));
    var audioLbl = document.createElement('span');
    audioLbl.textContent = 'Music';
    audioBtn.appendChild(audioLbl);
    audioBtn.addEventListener('click', function(e) {
      e.stopPropagation();
      e.preventDefault();
      toggleAudioMode();
    });

    var bmBtn = document.createElement('button');
    bmBtn.id = 'st-pill-bookmark';
    bmBtn.type = 'button';
    bmBtn.appendChild(createSvgIcon(PATH_BOOKMARK_OFF));
    var bmLbl = document.createElement('span');
    bmLbl.textContent = 'Save';
    bmBtn.appendChild(bmLbl);
    bmBtn.addEventListener('click', function(e) {
      e.stopPropagation();
      e.preventDefault();
      toggleBookmark();
    });

    wrap.appendChild(audioBtn);
    wrap.appendChild(bmBtn);
    return wrap;
  }

  function hideOpenAppButtons() {
    try {
      var headers = document.querySelectorAll('ytm-mobile-topbar-renderer, #masthead-container');
      for (var h = 0; h < headers.length; h++) {
        var controls = headers[h].querySelectorAll('button, a');
        for (var i = 0; i < controls.length; i++) {
          var el = controls[i];
          if (!el || el.getAttribute('data-st-open-app') === '1') continue;
          if (el.closest && el.closest('#st-topbar-actions, #st-topbar-settings')) continue;
          var href = (el.getAttribute('href') || '').toLowerCase();
          var text = (el.textContent || '').replace(/\s+/g, ' ').trim().toLowerCase();
          var aria = (el.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim().toLowerCase();
          var isOpenApp =
            href.indexOf('intent://') !== -1 ||
            href.indexOf('vnd.youtube') !== -1 ||
            href.indexOf('play.google.com') !== -1 ||
            text === 'open app' || text === 'open youtube' || text === 'get app' || text === 'use app' ||
            aria === 'open app' || aria === 'open youtube' || aria === 'get app' || aria === 'use app';
          if (isOpenApp) {
            el.setAttribute('data-st-open-app', '1');
            if (el.style) el.style.setProperty('display', 'none', 'important');
          }
        }
      }
    } catch (e) {}
  }

  function mountPills() {
    ensureStyles();
    hideOpenAppButtons();
    if (!isWatchPage()) {
      clearWatchUnstickMarks();
      var stale = document.getElementById(WRAP_ID);
      if (stale) stale.remove();
      return false;
    }
    unstickWatchFloatingRows();

    var wrap = getOrCreateWrap();
    var existingBad = wrap.parentNode && isInsidePlayerOrChrome(wrap.parentNode);
    var subHost = findSubscribeHost();
    if (subHost && subHost.parentNode) {
      var parent = subHost.parentNode;
      var inCorrectSpot = wrap.parentNode === parent && subHost.nextSibling === wrap && !existingBad;
      if (!inCorrectSpot) {
        if (parent.insertBefore) {
          parent.insertBefore(wrap, subHost.nextSibling);
        } else {
          parent.appendChild(wrap);
        }
      }
      var parentStyle = getComputedStyle(parent);
      var isFlexRow = (parentStyle.display === 'flex' || parentStyle.display === 'inline-flex') &&
        parentStyle.flexDirection.indexOf('row') === 0;
      wrap.className = isFlexRow ? 'st-watch-pills-inline' : 'st-watch-pills-row';
      wrap.setAttribute('data-st-mode', 'subscribe');
      ensureOwnerAvatarClearance(subHost);
      updatePills();
      return true;
    }

    var rowHost = findFallbackRowHost();
    if (rowHost && rowHost.parentNode) {
      if (wrap.parentNode !== rowHost.parentNode || existingBad) {
        rowHost.parentNode.insertBefore(wrap, rowHost.nextSibling);
      }
      wrap.className = 'st-watch-pills-row';
      wrap.setAttribute('data-st-mode', 'fallback');
      updatePills();
      return true;
    }
    return false;
  }

  function scheduleMount() {
    if (mountTimer) {
      clearTimeout(mountTimer);
      mountTimer = null;
    }
    mountRetries = 0;
    function attempt() {
      var ok = false;
      try {
        ok = mountPills();
        applyAudioAndVideoState();
      } catch (e) {}
      if (!ok && isWatchPage() && mountRetries < 24) {
        mountRetries++;
        var delayMs = mountRetries <= 10 ? 400 : 800;
        mountTimer = setTimeout(attempt, delayMs);
      } else {
        mountTimer = null;
      }
    }
    attempt();
  }

  window.__stEnsureWatchMounted = function() {
    ensureStyles();
    if (location.href !== lastOpenAppHref && !(isWatchPage() && isVideoBuffering)) {
      lastOpenAppHref = location.href;
      hideOpenAppButtons();
    }
    if (location.href !== lastHref) {
      lastHref = location.href;
      lastMediaKey = '';
      lastAvatarClearanceKey = '';
      window.__stUnstickProbes = 0;
      scheduleMount();
      setTimeout(reportMediaInfo, 250);
      return;
    }
    if (!isWatchPage()) {
      mountPills();
      return;
    }
    var wrap = document.getElementById(WRAP_ID);
    var badPlace = wrap && isInsidePlayerOrChrome(wrap);
    var detached = !wrap || !document.body || !document.body.contains(wrap) || badPlace;
    if (detached) {
      if (badPlace) wrap.remove();
      if (!mountTimer) scheduleMount();
      return;
    }
    if (wrap.getAttribute('data-st-mode') === 'fallback' && findSubscribeHost()) {
      mountPills();
      return;
    }
    updatePills();
    unstickWatchFloatingRows();
    applyAudioAndVideoState();
  };

  window.__stApplyBgState = function(inBg) {
    window.__tfInBg = !!inBg;
    var videos = document.querySelectorAll('video');
    if (inBg) {
      if (shouldKeepAliveNow()) {
        applyAudioAndVideoState();
      } else {
        for (var vi = 0; vi < videos.length; vi++) {
          if (!videos[vi].paused) {
            try { videos[vi].pause(); } catch (e) {}
          }
        }
        applyAudioAndVideoState();
      }
    } else {
      if (isShortsPage()) {
        for (var ri = 0; ri < videos.length; ri++) {
          videos[ri].classList.remove('st-video-hidden');
        }
      }
      applyAudioAndVideoState();
      mountPills();
    }
  };

  var lastMediaKey = '';

  function extractVideoId() {
    var p = location.pathname || '';
    if (p.indexOf('/shorts/') === 0) {
      return p.split('/shorts/')[1].split('/')[0].split('?')[0] || '';
    }
    try {
      var u = new URL(location.href);
      return u.searchParams.get('v') || '';
    } catch (e) {
      return '';
    }
  }

  function extractMediaTitle() {
    var selectors = [
      'h2.slim-video-information-title',
      'ytm-slim-video-metadata-section-renderer h2'
    ];
    for (var i = 0; i < selectors.length; i++) {
      var el = document.querySelector(selectors[i]);
      if (el && el.textContent && el.textContent.trim()) {
        return el.textContent.trim();
      }
    }
    var og = document.querySelector('meta[property="og:title"]');
    if (og && og.content) return og.content.trim();
    return (document.title || '').replace(/\s*-\s*YouTube\s*$/i, '').trim();
  }

  function reportMediaInfo() {
    var vid = extractVideoId();
    var title = extractMediaTitle();
    if (/^youtube(\s+music)?$/i.test(title)) title = '';
    if (!title && !vid) return;
    var thumb = vid ? ('https://i.ytimg.com/vi/' + vid + '/mqdefault.jpg') : '';
    var key = vid + '|' + title;
    if (key === lastMediaKey) return;
    lastMediaKey = key;
    try {
      if (window.TubeFlowBridge && window.TubeFlowBridge.onMediaInfoChanged) {
        window.TubeFlowBridge.onMediaInfoChanged(vid, title, thumb);
      }
    } catch (e) {}
  }

  var lastSavedReportAt = 0;
  window.__stSeekToSaved = function(targetVid, targetSec) {
    if (!targetVid || !isFinite(targetSec) || targetSec < 5) return;
    if (window.__stResumedVid === targetVid) return;
    var tries = 0;
    function attemptSeek() {
      if (window.__stResumedVid === targetVid) return;
      if (extractVideoId() !== targetVid) return;
      var v = document.querySelector('video.html5-main-video') || document.querySelector('video');
      if (v && v.readyState >= 1 && isFinite(v.duration) && v.duration > 15) {
        if (targetSec < v.duration - 10 && v.currentTime < 4) {
          try { v.currentTime = targetSec; } catch (e) {}
        }
        window.__stResumedVid = targetVid;
        return;
      }
      if (tries < 12) {
        tries++;
        setTimeout(attemptSeek, 300);
      }
    }
    attemptSeek();
  };

  function reportWatchProgress(v) {
    if (!v || window.__stMiniAudio) return;
    var now = Date.now();
    if (now - lastSavedReportAt < 3000) return;
    lastSavedReportAt = now;
    var c = isFinite(v.currentTime) && v.currentTime >= 0 ? v.currentTime : 0;
    var d = isFinite(v.duration) && v.duration > 0 ? v.duration : 0;
    if (c < 1 && d <= 0) return;
    try {
      if (window.TubeFlowBridge && window.TubeFlowBridge.onPlaybackProgressChanged) {
        window.TubeFlowBridge.onPlaybackProgressChanged(c, d);
      }
    } catch (e) {}
  }

  function findActiveActionVideo() {
    if (isShortsPage()) {
      var activeShortVid = document.querySelector('ytm-reel-video-renderer[is-active] video');
      if (activeShortVid) return activeShortVid;
      var all = document.querySelectorAll('video');
      for (var i = 0; i < all.length; i++) {
        if (!all[i].paused && !all[i].ended && all[i].readyState >= 1) return all[i];
      }
      return all.length > 0 ? all[all.length - 1] : null;
    }
    return document.querySelector('video.html5-main-video') || document.querySelector('video');
  }

  window.__stMediaAction = function(action) {
    var video = findActiveActionVideo();
    if (action === 'play') {
      if (video && video.paused) {
        window.__stUserPaused = false;
        window.__stFocusPaused = false;
        if (window.__stInPopup) window.__stPopupWasPlaying = true;
        try { video.play(); } catch (e) {}
      }
      return;
    }
    if (action === 'pause') {
      if (video) {
        window.__stUserPaused = true;
        window.__stFocusPaused = false;
        window.__stPopupWasPlaying = false;
        lastPlayingAt = 0;
        window.__stLastPlayingAt = 0;
        clearAutoPlayTimer();
        if (window.__stClearResumeGuard) window.__stClearResumeGuard();
        if (window.__stClearPopupTimers) window.__stClearPopupTimers();
        if (!video.paused) {
          try { video.pause(); } catch (e) {}
        }
      }
      return;
    }
    if (action === 'pause_focus') {
      if (video) {
        window.__stFocusPaused = true;
        if (window.__stClearResumeGuard) window.__stClearResumeGuard();
        if (window.__stClearPopupTimers) window.__stClearPopupTimers();
        if (!video.paused) {
          try { video.pause(); } catch (e) {}
        }
      }
      return;
    }
    if (action === 'resume_focus') {
      window.__stFocusPaused = false;
      if (video && video.paused && !video.ended && !window.__stUserPaused) {
        try {
          var rf = video.play();
          if (rf && rf.catch) rf.catch(function() {});
        } catch (e) {}
      }
      return;
    }
    if (action === 'toggle') {
      if (video) {
        if (video.paused) {
          window.__stUserPaused = false;
          window.__stFocusPaused = false;
          if (window.__stInPopup) window.__stPopupWasPlaying = true;
          try { video.play(); } catch (e) {}
        } else {
          window.__stUserPaused = true;
          window.__stFocusPaused = false;
          window.__stPopupWasPlaying = false;
          lastPlayingAt = 0;
          window.__stLastPlayingAt = 0;
          clearAutoPlayTimer();
          if (window.__stClearResumeGuard) window.__stClearResumeGuard();
          if (window.__stClearPopupTimers) window.__stClearPopupTimers();
          try { video.pause(); } catch (e) {}
        }
      }
      return;
    }
    if (action === 'prev') {
      var prevBtn = document.querySelector('.ytp-prev-button, button[aria-label*="Previous"], a[aria-label*="Previous"]');
      if (prevBtn && prevBtn.offsetParent !== null && !prevBtn.disabled) {
        try { prevBtn.click(); return; } catch (e) {}
      }
      if (video && video.currentTime > 3) {
        try { video.currentTime = 0; } catch (e) {}
        return;
      }
      if (!window.__stMiniAudio && history.length > 1) history.back();
      return;
    }
    if (action === 'next') {
      triggerNextVideo('manual');
      return;
    }
    if (action && action.indexOf('seek:') === 0 && video) {
      var sec = parseFloat(action.slice(5));
      if (isFinite(sec) && sec >= 0) {
        var maxDur = isFinite(video.duration) && video.duration > 0 ? video.duration : sec;
        try { video.currentTime = Math.min(sec, maxDur); } catch (e) {}
      }
      return;
    }
    if (action && action.indexOf('seek_rel:') === 0 && video) {
      var delta = parseFloat(action.slice(9));
      if (isFinite(delta)) {
        var curT = isFinite(video.currentTime) ? video.currentTime : 0;
        var maxD = isFinite(video.duration) && video.duration > 0 ? video.duration : (curT + Math.abs(delta));
        var nextT = Math.max(0, Math.min(curT + delta, maxD));
        try { video.currentTime = nextT; } catch (e) {}
      }
    }
  };

  var lastPlayingAt = 0;
  window.__stLastPlayingAt = 0;
  var fsGuardTimers = [];
  var bgGuardTimers = [];

  function clearBgGuardTimers() {
    for (var i = 0; i < bgGuardTimers.length; i++) {
      clearTimeout(bgGuardTimers[i]);
    }
    bgGuardTimers = [];
  }

  window.__stClearResumeGuard = function() {
    lastPlayingAt = 0;
    window.__stLastPlayingAt = 0;
    for (var i = 0; i < fsGuardTimers.length; i++) {
      clearTimeout(fsGuardTimers[i]);
    }
    fsGuardTimers = [];
    clearBgGuardTimers();
  };

  function trackPlayingVideo() {
    var v = document.querySelector('video.html5-main-video') || document.querySelector('video');
    if (v && !v.paused && !v.ended) {
      lastPlayingAt = Date.now();
      window.__stLastPlayingAt = lastPlayingAt;
    }
  }

  function resumeIfWasPlaying() {
    if (window.__stInPopup || window.__stUserPaused || window.__stFocusPaused) return;
    if (Date.now() - lastPlayingAt > 2500) return;
    var v = document.querySelector('video.html5-main-video') || document.querySelector('video');
    if (v && v.paused && !v.ended) {
      try {
        var p = v.play();
        if (p && p.catch) p.catch(function() {});
      } catch (e) {}
    }
  }

  function syncFullscreenAttr(inFs) {
    var root = document.documentElement;
    if (!root) return;
    if (inFs) {
      if (root.getAttribute('data-st-in-fs') !== '1') root.setAttribute('data-st-in-fs', '1');
    } else if (root.hasAttribute('data-st-in-fs')) {
      root.removeAttribute('data-st-in-fs');
    }
  }

  window.__stKeepPlayingOnFs = function(entering, wasPlayingHint) {
    window.__stInFullscreen = !!entering;
    syncFullscreenAttr(!!entering);
    if (window.__stInPopup || window.__stUserPaused || window.__stFocusPaused) return;
    if (wasPlayingHint) {
      lastPlayingAt = Date.now();
      window.__stLastPlayingAt = lastPlayingAt;
    }
    trackPlayingVideo();
    for (var i = 0; i < fsGuardTimers.length; i++) {
      clearTimeout(fsGuardTimers[i]);
    }
    fsGuardTimers = [];
    [120, 320].forEach(function(delay) {
      fsGuardTimers.push(setTimeout(resumeIfWasPlaying, delay));
    });
  };

  ['fullscreenchange', 'webkitfullscreenchange'].forEach(function(ev) {
    document.addEventListener(ev, function() {
      var inFs = !!(document.fullscreenElement || document.webkitFullscreenElement);
      window.__stInFullscreen = inFs;
      syncFullscreenAttr(inFs);
      if (window.__stInPopup || window.__stUserPaused || window.__stFocusPaused) return;
      resumeIfWasPlaying();
      setTimeout(resumeIfWasPlaying, 200);
    }, { passive: true });
  });

  var stallTimer = null;
  var lastReportedErrorAt = 0;

  function clearStallTimer() {
    if (stallTimer) {
      clearTimeout(stallTimer);
      stallTimer = null;
    }
  }

  function reportPlaybackError(code) {
    var now = Date.now();
    if (now - lastReportedErrorAt < 2500) return;
    lastReportedErrorAt = now;
    clearStallTimer();
    try {
      if (window.TubeFlowBridge && window.TubeFlowBridge.onPlaybackError) {
        window.TubeFlowBridge.onPlaybackError(code);
      }
    } catch (err) {}
  }

  function armStallTimer(video) {
    clearStallTimer();
    if (!video || !isWatchPage() || window.__stUserPaused || window.__stFocusPaused || window.__tfInBg) return;
    if (video.paused || video.ended) return;
    stallTimer = setTimeout(function() {
      stallTimer = null;
      if (!isWatchPage() || window.__stUserPaused || window.__stFocusPaused || window.__tfInBg) return;
      if (!video.paused && !video.ended && video.readyState < 3) {
        reportPlaybackError(0);
      }
    }, 12000);
  }

  window.__stRetryPlayback = function(resumeSec) {
    try {
      clearStallTimer();
      lastReportedErrorAt = 0;
      window.__stUserPaused = false;
      window.__stFocusPaused = false;
      var targetSec = (typeof resumeSec === 'number' && isFinite(resumeSec) && resumeSec > 5) ? resumeSec : 0;
      var v = document.querySelector('video.html5-main-video') || document.querySelector('video');
      var mp = document.getElementById('movie_player');
      var vid = '';
      try { vid = new URLSearchParams(location.search).get('v') || ''; } catch (e) {}
      if (mp && typeof mp.loadVideoById === 'function' && vid) {
        mp.loadVideoById(targetSec > 0 ? { videoId: vid, startSeconds: targetSec } : vid);
        return true;
      }
      if (v) {
        v.load();
        if (targetSec > 0) {
          var onReady = function() {
            v.removeEventListener('loadedmetadata', onReady);
            try { v.currentTime = targetSec; } catch (e) {}
          };
          v.addEventListener('loadedmetadata', onReady);
        }
        var p = v.play();
        if (p && p.catch) p.catch(function() {});
        return true;
      }
      return false;
    } catch (e) {
      return false;
    }
  };

  var autoPlayTimer = null;
  var lastAutoPlayedFromVid = '';
  var lastAutoPlayAt = 0;

  function clearAutoPlayTimer() {
    if (autoPlayTimer) {
      clearTimeout(autoPlayTimer);
      autoPlayTimer = null;
    }
  }

  function extractWatchVid(rawUrl) {
    if (!rawUrl) return '';
    try {
      var parsed = new URL(rawUrl, location.origin);
      if ((parsed.pathname || '') === '/watch' || (parsed.pathname || '') === '/watch/') {
        return parsed.searchParams.get('v') || '';
      }
    } catch (e) {}
    return '';
  }

  function getCurrentWatchVid() {
    return extractWatchVid(location.href);
  }

  function syncPlayerAutonav() {
    try {
      var mp = document.getElementById('movie_player');
      if (mp && typeof mp.setAutonavState === 'function') {
        mp.setAutonavState(window.__stAutoPlayNext ? 2 : 1);
      }
    } catch (e) {}
  }

  function findNextVideoTarget() {
    var btnSels = [
      '.ytp-autonav-endscreen-upnext-button:not([disabled])',
      '.ytp-next-button:not([disabled])',
      'a.ytp-next-button',
      'button[aria-label*="Next"]:not([disabled])',
    ];
    for (var bi = 0; bi < btnSels.length; bi++) {
      var btn = document.querySelector(btnSels[bi]);
      if (btn && btn.getAttribute('aria-disabled') !== 'true') {
        return { button: btn };
      }
    }

    var currentVid = getCurrentWatchVid();
    var linkContainers = document.querySelectorAll(
      'ytm-autoplay-bar, .autoplay-bar, ytm-watch-next-secondary-results-renderer, #related, ytm-single-column-watch-next-results-renderer'
    );
    for (var ci = 0; ci < linkContainers.length; ci++) {
      var links = linkContainers[ci].querySelectorAll('a[href*="/watch?v="]');
      for (var li = 0; li < links.length; li++) {
        var link = links[li];
        if (!link || !link.getAttribute) continue;
        if (link.closest && link.closest('ytm-promoted-sparkles-web-renderer, ytm-companion-ad-renderer, ytm-search-pyv-renderer, [data-st-ad-hidden]')) continue;
        var href = link.getAttribute('href') || '';
        if (!href || href.indexOf('/shorts/') !== -1) continue;
        var nextVid = extractWatchVid(href);
        if (!nextVid || (currentVid && nextVid === currentVid)) continue;
        try {
          var absUrl = new URL(href, location.origin).href;
          return { link: link, url: absUrl };
        } catch (e) {}
      }
    }
    return null;
  }

  function triggerNextVideo(reason) {
    if (!isWatchPage()) return false;
    var isAuto = reason === 'autoplay';
    if (isAuto && (!window.__stAutoPlayNext || window.__stUserPaused || window.__stFocusPaused)) return false;

    var curVid = getCurrentWatchVid();
    var now = Date.now();
    if (isAuto && curVid && curVid === lastAutoPlayedFromVid && (now - lastAutoPlayAt) < 3500) {
      return false;
    }

    var target = findNextVideoTarget();
    if (!target) return false;

    if (isAuto) {
      lastAutoPlayedFromVid = curVid;
      lastAutoPlayAt = now;
    }
    window.__stUserPaused = false;
    window.__stFocusPaused = false;
    if (window.__stInPopup || window.__stMiniAudio) {
      window.__stPopupWasPlaying = true;
    }

    if (target.button) {
      try {
        target.button.click();
        return true;
      } catch (e) {}
    }
    if (target.url) {
      try {
        if (typeof window.__stOpenVideoSpa === 'function' && window.__stOpenVideoSpa(target.url)) {
          return true;
        }
      } catch (e) {}
      if (target.link) {
        try {
          target.link.click();
          return true;
        } catch (e) {}
      }
      try {
        location.href = target.url;
        return true;
      } catch (e) {}
    }
    return false;
  }

  function scheduleAutoPlayNext(video) {
    clearAutoPlayTimer();
    if (!isWatchPage() || !window.__stAutoPlayNext || window.__stUserPaused || window.__stFocusPaused) return;
    var endedVid = getCurrentWatchVid();
    autoPlayTimer = setTimeout(function() {
      autoPlayTimer = null;
      if (!isWatchPage() || !window.__stAutoPlayNext || window.__stUserPaused || window.__stFocusPaused) return;
      if (endedVid && getCurrentWatchVid() !== endedVid) return;
      var activeVid = document.querySelector('video.html5-main-video') || document.querySelector('video') || video;
      if (activeVid && !activeVid.ended && !activeVid.paused) return;
      triggerNextVideo('autoplay');
    }, 750);
  }

  document.addEventListener('playing', function(e) {
    if (e.target && e.target.tagName === 'VIDEO') {
      window.__stUserPaused = false;
      window.__stFocusPaused = false;
      clearStallTimer();
      clearAutoPlayTimer();
      lastReportedErrorAt = 0;
      clearBgGuardTimers();
      if (window.__stClearPopupTimers) window.__stClearPopupTimers();
      lastPlayingAt = Date.now();
      window.__stLastPlayingAt = lastPlayingAt;
      if (isWatchPage()) {
        // Re-assert default quality and autonav state once per video after stream metadata settles
        applyAudioAndVideoState();
        syncPlayerAutonav();
        if (document.getElementById(OVERLAY_ID)) {
          syncMusicOverlay();
          startMusicSyncLoop();
        }
      }
    }
  }, true);
  document.addEventListener('waiting', function(e) {
    if (e.target && e.target.tagName === 'VIDEO') armStallTimer(e.target);
  }, true);
  document.addEventListener('stalled', function(e) {
    if (e.target && e.target.tagName === 'VIDEO') armStallTimer(e.target);
  }, true);
  document.addEventListener('ended', function(e) {
    if (e.target && e.target.tagName === 'VIDEO') {
      clearStallTimer();
      scheduleAutoPlayNext(e.target);
    }
  }, true);
  document.addEventListener('error', function(e) {
    if (e.target && e.target.tagName === 'VIDEO' && isWatchPage()) {
      var errCode = (e.target.error && e.target.error.code) ? e.target.error.code : 1;
      reportPlaybackError(errCode);
    }
  }, true);
  document.addEventListener('loadedmetadata', function(e) {
    if (e.target && e.target.tagName === 'VIDEO' && isWatchPage()) {
      lastQualityVid = '';
      applyAudioAndVideoState();
    }
  }, true);
  document.addEventListener('pause', function(e) {
    if (!e.target || e.target.tagName !== 'VIDEO') return;
    clearStallTimer();
    var keepInBg = window.__tfInBg && shouldKeepAliveNow();
    var keepInPopup = (window.__stInPopup || window.__stMiniAudio) && window.__stPopupWasPlaying;
    if (!keepInBg && !keepInPopup) return;
    if (window.__stUserPaused || window.__stFocusPaused || e.target.ended || e.target.error) return;
    clearBgGuardTimers();
    var targetVideo = e.target;
    bgGuardTimers = [160, 520].map(function(ms) {
      return setTimeout(function() {
        var stillBg = window.__tfInBg && shouldKeepAliveNow();
        var stillPopup = (window.__stInPopup || window.__stMiniAudio) && window.__stPopupWasPlaying;
        if (!stillBg && !stillPopup) return;
        if (window.__stUserPaused || window.__stFocusPaused || targetVideo.ended || targetVideo.error) return;
        if (targetVideo.paused) {
          try {
            var p = targetVideo.play();
            if (p && p.catch) p.catch(function() {});
          } catch (err) {}
        }
      }, ms);
    });
  }, true);
  document.addEventListener('timeupdate', function(e) {
    if (e.target && e.target.tagName === 'VIDEO' && !e.target.paused && !e.target.ended && !window.__stUserPaused) {
      clearStallTimer();
      lastPlayingAt = Date.now();
      window.__stLastPlayingAt = lastPlayingAt;
      reportWatchProgress(e.target);
      if (document.getElementById(OVERLAY_ID)) syncMusicOverlay(false);
    }
  }, true);

  window.__stSyncWatchUI = function() {
    updatePills();
    applyAudioAndVideoState();
    syncPlayerAutonav();
    if (window.__stEnsureWatchMounted) window.__stEnsureWatchMounted();
    else mountPills();
    reportMediaInfo();
  };

  scheduleMount();
  syncPlayerAutonav();
  reportMediaInfo();

  var mediaInfoTimer = null;
  function scheduleReportMediaInfo() {
    if (mediaInfoTimer) clearTimeout(mediaInfoTimer);
    mediaInfoTimer = setTimeout(function() {
      mediaInfoTimer = null;
      if (!window.__tfInBg) reportMediaInfo();
    }, 250);
  }

  ['yt-navigate-start', 'yt-navigate-finish', 'yt-page-data-updated', 'popstate', 'pageshow', 'hashchange', 'DOMContentLoaded', 'load'].forEach(function(ev) {
    window.addEventListener(ev, function() {
      clearStallTimer();
      clearAutoPlayTimer();
      lastReportedErrorAt = 0;
      lastHref = location.href;
      if (ev === 'yt-navigate-start' && isWatchPage()) {
        isVideoBuffering = true;
      }
      if (ev === 'yt-navigate-finish') {
        lastAutoPlayedFromVid = '';
        syncPlayerAutonav();
      }
      syncPlayerLoader();
      scheduleMount();
      scheduleReportMediaInfo();
    }, { passive: true });
  });
  var unstickScrollTimer = null;
  window.addEventListener('scroll', function() {
    if (window.__tfInBg || window.__stInFullscreen || window.__stInPopup || !isWatchPage()) return;
    if (unstickScrollTimer) clearTimeout(unstickScrollTimer);
    var scrollWait = (window.__tfCfg && window.__tfCfg.lite) ? 350 : 180;
    unstickScrollTimer = setTimeout(function() {
      unstickScrollTimer = null;
      unstickWatchFloatingRows();
    }, scrollWait);
  }, { passive: true });
  document.addEventListener('visibilitychange', function() {
    if (!document.hidden && window.__stEnsureWatchMounted) {
      window.__stEnsureWatchMounted();
    }
  }, { passive: true });
})();
