(function(){
  if (!/(^|\.)youtube\.com$/i.test(location.hostname)) return;

  var STYLE_ID = 'st-skeleton-css';
  var HOME_SKEL_ID = 'st-home-skeleton';
  var RELATED_SKEL_ID = 'st-related-skeleton';
  var BLUEPRINT_KEY = 'st_layout_blueprint_v1';
  var SNAPSHOT_KEY = 'st_home_snapshot_v1';

  var homeSafetyTimer = null;
  var relatedSafetyTimer = null;
  var obsTimer = null;
  var lastPathKey = '';
  var lastSnapshotSaveAt = 0;
  var lastSnapshotSig = '';

  function isLite() {
    return !!(window.__tfCfg && window.__tfCfg.lite);
  }

  function isWatchPath() {
    var p = location.pathname || '';
    return p === '/watch' || p === '/watch/' || p.indexOf('/live/') === 0;
  }

  function isShortsPath() {
    return (location.pathname || '').indexOf('/shorts') === 0;
  }

  function isBrowseFeedPath() {
    var p = location.pathname || '/';
    return p === '/' || p === '' || p === '/feed/subscriptions' || p === '/feed/trending' || p === '/results';
  }

  function readBlueprint() {
    var fallback = {
      cols: getGridCols(),
      hasChips: true,
      shortsCount: 3,
      cardCount: 4
    };
    try {
      var raw = localStorage.getItem(BLUEPRINT_KEY);
      if (!raw) return fallback;
      var parsed = JSON.parse(raw);
      if (!parsed || typeof parsed !== 'object') return fallback;
      var cols = Math.min(3, Math.max(1, parseInt(parsed.cols, 10) || fallback.cols));
      var shortsCount = Math.min(5, Math.max(0, parseInt(parsed.shortsCount, 10)));
      if (isNaN(shortsCount)) shortsCount = 3;
      var cardCount = Math.min(6, Math.max(2, parseInt(parsed.cardCount, 10) || 4));
      return {
        cols: cols,
        hasChips: parsed.hasChips !== false,
        shortsCount: shortsCount,
        cardCount: cardCount
      };
    } catch (e) {
      return fallback;
    }
  }

  function saveBlueprint() {
    try {
      if (!isBrowseFeedPath()) return;
      var realCards = document.querySelectorAll(
        'ytm-video-with-context-renderer, ytm-rich-item-renderer, yt-lockup-view-model, ytm-lockup-view-model'
      );
      if (!realCards || realCards.length < 2) return;
      var hasChips = !!document.querySelector(
        'ytm-chip-cloud-renderer, ytm-feed-filter-chip-bar-renderer, chip-bar-view-model'
      );
      var shortItems = document.querySelectorAll(
        'ytm-reel-item-renderer, ytm-shorts-lockup-view-model, ytm-shorts-lockup-view-model-v2, shorts-lockup-view-model'
      );
      var bp = {
        cols: getGridCols(),
        hasChips: hasChips,
        shortsCount: shortItems ? Math.min(5, shortItems.length) : 0,
        cardCount: Math.min(6, Math.max(3, realCards.length))
      };
      localStorage.setItem(BLUEPRINT_KEY, JSON.stringify(bp));
    } catch (e) {}
  }

  function sanitizeAvatarUrl(raw) {
    if (!raw || typeof raw !== 'string' || raw.length > 280) return '';
    try {
      var u = new URL(raw, location.origin);
      if (u.protocol !== 'https:') return '';
      var h = (u.hostname || '').toLowerCase();
      if (h === 'yt3.ggpht.com' || h === 'yt3.googleusercontent.com' || h === 'lh3.googleusercontent.com') {
        return u.href;
      }
    } catch (e) {}
    return '';
  }

  function extractVideoIdFromHref(href) {
    if (!href) return '';
    try {
      var u = new URL(href, location.origin);
      if (u.pathname === '/watch') {
        var v = u.searchParams.get('v') || '';
        return /^[a-zA-Z0-9_-]{6,20}$/.test(v) ? v : '';
      }
    } catch (e) {}
    return '';
  }

  function saveHomeSnapshot() {
    try {
      var p = location.pathname || '/';
      if (p !== '/' && p !== '') return;
      var now = Date.now();
      if (now - lastSnapshotSaveAt < 5000) return;
      var cards = document.querySelectorAll(
        'ytm-video-with-context-renderer, ytm-rich-item-renderer'
      );
      if (!cards || cards.length < 2) return;
      var items = [];
      var seen = {};
      for (var i = 0; i < cards.length && items.length < 12; i++) {
        var card = cards[i];
        if (!card || (card.closest && card.closest('#' + HOME_SKEL_ID + ', #' + RELATED_SKEL_ID))) continue;
        if (card.getAttribute && card.getAttribute('data-st-ad') === '1') continue;
        var link = card.querySelector('a[href*="/watch?v="]');
        var vid = link ? extractVideoIdFromHref(link.getAttribute('href') || link.href) : '';
        if (!vid || seen[vid]) continue;
        var titleEl = card.querySelector('h3, h4, .media-item-headline, #video-title, .yt-lockup-metadata-view-model__title');
        var title = titleEl && titleEl.textContent ? titleEl.textContent.trim().slice(0, 110) : '';
        if (!title) continue;
        var metaEl = card.querySelector('.subhead, #metadata-line, .ytm-badge-and-byline-renderer, .yt-content-metadata-view-model__metadata-text');
        var meta = metaEl && metaEl.textContent ? metaEl.textContent.replace(/\s+/g, ' ').trim().slice(0, 80) : '';
        var avatarEl = card.querySelector(
          '.channel-thumbnail-icon img, #channel-thumbnail img, ytm-profile-icon img, yt-avatar-shape img, .decorated-avatar-view-model img, img.channel-icon'
        );
        var rawAvatar = avatarEl ? (avatarEl.currentSrc || avatarEl.getAttribute('src') || '') : '';
        var avatar = sanitizeAvatarUrl(rawAvatar);
        seen[vid] = true;
        items.push({
          vid: vid,
          title: title,
          meta: meta,
          thumb: 'https://i.ytimg.com/vi/' + vid + '/mqdefault.jpg',
          avatar: avatar
        });
      }
      if (items.length < 2) return;
      var sig = items[0].vid + ':' + items[1].vid + ':' + items.length + ':' + (items[0].avatar ? '1' : '0');
      if (sig === lastSnapshotSig && (now - lastSnapshotSaveAt < 30000)) return;
      lastSnapshotSig = sig;
      lastSnapshotSaveAt = now;
      localStorage.setItem(SNAPSHOT_KEY, JSON.stringify({ ts: now, items: items }));
    } catch (e) {}
  }

  function readHomeSnapshot() {
    try {
      var raw = localStorage.getItem(SNAPSHOT_KEY);
      if (!raw) return [];
      var parsed = JSON.parse(raw);
      if (!parsed || !parsed.items || !parsed.items.length) return [];
      var out = [];
      for (var i = 0; i < parsed.items.length && out.length < 12; i++) {
        var it = parsed.items[i];
        if (!it || !it.vid || !/^[a-zA-Z0-9_-]{6,20}$/.test(String(it.vid))) continue;
        if (!it.title || typeof it.title !== 'string') continue;
        out.push({
          vid: String(it.vid),
          title: it.title.slice(0, 110),
          meta: typeof it.meta === 'string' ? it.meta.slice(0, 80) : '',
          thumb: 'https://i.ytimg.com/vi/' + String(it.vid) + '/mqdefault.jpg',
          avatar: sanitizeAvatarUrl(it.avatar)
        });
      }
      return out;
    } catch (e) {
      return [];
    }
  }

  function getGridCols() {
    var attr = document.documentElement ? document.documentElement.getAttribute('data-st-grid-cols') : null;
    if (attr === '3' || attr === '2' || attr === '1') return parseInt(attr, 10);
    var w = window.innerWidth || (document.documentElement ? document.documentElement.clientWidth : 0) || 360;
    if (w >= 600) return 3;
    if (w >= 490) return 2;
    return 1;
  }

  function ensureStyles() {
    if (document.getElementById(STYLE_ID)) return;
    var s = document.createElement('style');
    s.id = STYLE_ID;
    s.textContent = [
      '@keyframes st-skel-shimmer{0%{background-position:-200% 0;}100%{background-position:200% 0;}}',
      ':root{--st-sk-bg:#e8e8e8;--st-sk-hi:#f5f5f5;--st-sk-surf:#ffffff;--st-sk-txt:#0f0f0f;--st-sk-sub:#606060;}',
      'html[data-st-theme="dark"],html[dark]{--st-sk-bg:#222222;--st-sk-hi:#303030;--st-sk-surf:#0f0f0f;--st-sk-txt:#f1f1f1;--st-sk-sub:#aaaaaa;}',
      '#st-home-skeleton{position:fixed;left:0;right:0;top:48px;bottom:52px;z-index:20;background:var(--st-sk-surf);overflow:hidden;pointer-events:none;box-sizing:border-box;display:none;opacity:0;transition:opacity 160ms ease-out;}',
      '#st-home-skeleton.st-skel-visible{display:block;opacity:1;}',
      'html[data-st-hide-watch-topbar="1"] #st-home-skeleton,html[data-st-in-fs="1"] #st-home-skeleton,html.st-popup-mode #st-home-skeleton{display:none !important;}',
      '#st-related-skeleton{display:none;width:100%;box-sizing:border-box;padding:8px 0 18px 0;background:var(--st-sk-surf);pointer-events:none;position:relative;z-index:0;}',
      '#st-related-skeleton.st-skel-visible{display:block;}',
      'html[data-st-in-fs="1"] #st-related-skeleton,html.st-popup-mode #st-related-skeleton{display:none !important;}',
      '.st-sk-chips{display:flex;gap:8px;padding:10px 12px;overflow:hidden;box-sizing:border-box;}',
      '.st-sk-chip{height:32px;border-radius:8px;flex:0 0 auto;background:var(--st-sk-bg);}',
      '.st-sk-grid{display:grid;gap:14px 0;padding:0;box-sizing:border-box;}',
      '.st-sk-grid[data-cols="2"]{grid-template-columns:repeat(2,minmax(0,1fr));gap:14px 12px;padding:0 12px;}',
      '.st-sk-grid[data-cols="3"]{grid-template-columns:repeat(3,minmax(0,1fr));gap:16px 12px;padding:0 12px;}',
      '.st-sk-card{display:flex;flex-direction:column;width:100%;box-sizing:border-box;}',
      '.st-sk-thumb{position:relative;width:100%;aspect-ratio:16 / 9;background:var(--st-sk-bg);overflow:hidden;}',
      '.st-sk-thumb img{position:absolute;top:0;right:0;bottom:0;left:0;inset:0;width:100%;height:100%;object-fit:cover;display:block;}',
      '.st-sk-meta{display:flex;gap:10px;padding:10px 12px 4px 12px;align-items:flex-start;box-sizing:border-box;}',
      '.st-sk-avatar{position:relative;width:36px;height:36px;border-radius:50%;flex:0 0 36px;background:var(--st-sk-bg);overflow:hidden;}',
      '.st-sk-avatar img{position:absolute;top:0;right:0;bottom:0;left:0;inset:0;width:100%;height:100%;object-fit:cover;display:block;}',
      '.st-sk-lines{flex:1;min-width:0;display:flex;flex-direction:column;gap:7px;padding-top:2px;}',
      '.st-sk-line{height:12px;border-radius:4px;background:var(--st-sk-bg);}',
      '.st-sk-line.st-short{width:62%;height:10px;}',
      '.st-sk-title{font-family:Roboto,Arial,sans-serif;font-size:14px;font-weight:500;line-height:1.28;color:var(--st-sk-txt);display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden;}',
      '.st-sk-sub{font-family:Roboto,Arial,sans-serif;font-size:12px;line-height:1.25;color:var(--st-sk-sub);white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}',
      '.st-sk-shorts-row{display:flex;gap:10px;padding:10px 12px 14px 12px;overflow:hidden;box-sizing:border-box;}',
      '.st-sk-short-card{flex:0 0 148px;width:148px;aspect-ratio:9 / 16;border-radius:10px;background:var(--st-sk-bg);}',
      '@supports not (aspect-ratio: 16 / 9){.st-sk-thumb{height:0;padding-top:56.25%;}.st-sk-short-card{height:0;padding-top:177.7778%;}}',
      '.st-skel-anim .st-sk-thumb,.st-skel-anim .st-sk-avatar,.st-skel-anim .st-sk-line,.st-skel-anim .st-sk-chip,.st-skel-anim .st-sk-short-card{background:linear-gradient(90deg,var(--st-sk-bg) 25%,var(--st-sk-hi) 50%,var(--st-sk-bg) 75%);background-size:200% 100%;animation:st-skel-shimmer 1.2s ease-in-out infinite;}'
    ].join('');
    (document.head || document.documentElement).appendChild(s);
  }

  function makeEl(tag, className) {
    var el = document.createElement(tag);
    if (className) el.className = className;
    return el;
  }

  function buildCardEl() {
    var card = makeEl('div', 'st-sk-card');
    card.appendChild(makeEl('div', 'st-sk-thumb'));
    var meta = makeEl('div', 'st-sk-meta');
    meta.appendChild(makeEl('div', 'st-sk-avatar'));
    var lines = makeEl('div', 'st-sk-lines');
    lines.appendChild(makeEl('div', 'st-sk-line'));
    lines.appendChild(makeEl('div', 'st-sk-line st-short'));
    meta.appendChild(lines);
    card.appendChild(meta);
    return card;
  }

  function buildSnapshotCardEl(item) {
    var card = makeEl('div', 'st-sk-card');
    var thumb = makeEl('div', 'st-sk-thumb');
    var img = document.createElement('img');
    img.src = item.thumb;
    img.alt = '';
    img.decoding = 'async';
    img.loading = 'eager';
    img.addEventListener('error', function() { img.style.display = 'none'; });
    thumb.appendChild(img);
    card.appendChild(thumb);
    var meta = makeEl('div', 'st-sk-meta');
    var avatar = makeEl('div', 'st-sk-avatar');
    if (item.avatar) {
      var avImg = document.createElement('img');
      avImg.src = item.avatar;
      avImg.alt = '';
      avImg.decoding = 'async';
      avImg.loading = 'eager';
      avImg.addEventListener('error', function() { avImg.style.display = 'none'; });
      avatar.appendChild(avImg);
    }
    meta.appendChild(avatar);
    var lines = makeEl('div', 'st-sk-lines');
    var t = makeEl('div', 'st-sk-title');
    t.textContent = item.title;
    lines.appendChild(t);
    if (item.meta) {
      var sub = makeEl('div', 'st-sk-sub');
      sub.textContent = item.meta;
      lines.appendChild(sub);
    }
    meta.appendChild(lines);
    card.appendChild(meta);
    return card;
  }

  function getOrCreateHomeSkeleton() {
    var el = document.getElementById(HOME_SKEL_ID);
    if (el) {
      var grids = el.querySelectorAll('.st-sk-grid');
      var colsStr = String(getGridCols());
      for (var gi = 0; gi < grids.length; gi++) {
        if (grids[gi].getAttribute('data-cols') !== colsStr) {
          grids[gi].setAttribute('data-cols', colsStr);
        }
      }
      var hasRealSnap = el.getAttribute('data-st-snap') === '1';
      var wantAnim = !isLite() && !hasRealSnap;
      if (wantAnim && !el.classList.contains('st-skel-anim')) el.classList.add('st-skel-anim');
      else if (!wantAnim && el.classList.contains('st-skel-anim')) el.classList.remove('st-skel-anim');
      return el;
    }
    var bp = readBlueprint();
    var p = location.pathname || '/';
    var snapItems = (p === '/' || p === '') ? readHomeSnapshot() : [];
    var useSnap = snapItems.length >= 2;
    el = makeEl('div', (!isLite() && !useSnap) ? 'st-skel-anim' : '');
    el.id = HOME_SKEL_ID;
    el.setAttribute('aria-hidden', 'true');
    if (useSnap) el.setAttribute('data-st-snap', '1');

    if (bp.hasChips) {
      var chips = makeEl('div', 'st-sk-chips');
      var widths = [46, 68, 84, 72, 92];
      for (var c = 0; c < widths.length; c++) {
        var ch = makeEl('div', 'st-sk-chip');
        ch.style.width = widths[c] + 'px';
        chips.appendChild(ch);
      }
      el.appendChild(chips);
    }

    var grid = makeEl('div', 'st-sk-grid');
    grid.setAttribute('data-cols', String(getGridCols()));
    if (useSnap) {
      for (var si = 0; si < snapItems.length && si < 6; si++) {
        grid.appendChild(buildSnapshotCardEl(snapItems[si]));
      }
      el.appendChild(grid);
    } else {
      grid.appendChild(buildCardEl());
      el.appendChild(grid);

      if (bp.shortsCount > 0 && p === '/') {
        var sRow = makeEl('div', 'st-sk-shorts-row');
        for (var sh = 0; sh < Math.min(4, bp.shortsCount); sh++) {
          sRow.appendChild(makeEl('div', 'st-sk-short-card'));
        }
        el.appendChild(sRow);
      }

      var grid2 = makeEl('div', 'st-sk-grid');
      grid2.setAttribute('data-cols', String(getGridCols()));
      for (var i = 1; i < Math.min(4, bp.cardCount); i++) {
        grid2.appendChild(buildCardEl());
      }
      el.appendChild(grid2);
    }

    (document.body || document.documentElement).appendChild(el);
    return el;
  }

  function getOrCreateRelatedSkeleton() {
    var el = document.getElementById(RELATED_SKEL_ID);
    var host = findRelatedHost();
    if (!host) return el;
    if (!el) {
      el = makeEl('div', isLite() ? '' : 'st-skel-anim');
      el.id = RELATED_SKEL_ID;
      el.setAttribute('aria-hidden', 'true');
      var grid = makeEl('div', 'st-sk-grid');
      grid.setAttribute('data-cols', String(getGridCols()));
      for (var i = 0; i < 3; i++) {
        grid.appendChild(buildCardEl());
      }
      el.appendChild(grid);
    } else {
      var g = el.querySelector('.st-sk-grid');
      var colsStr = String(getGridCols());
      if (g && g.getAttribute('data-cols') !== colsStr) g.setAttribute('data-cols', colsStr);
      var wantAnim = !isLite();
      if (wantAnim && !el.classList.contains('st-skel-anim')) el.classList.add('st-skel-anim');
      else if (!wantAnim && el.classList.contains('st-skel-anim')) el.classList.remove('st-skel-anim');
    }
    if (el.parentNode !== host.parent || (host.before && el.nextSibling !== host.before)) {
      if (host.before && host.parent.insertBefore) host.parent.insertBefore(el, host.before);
      else host.parent.appendChild(el);
    }
    return el;
  }

  function findRelatedHost() {
    var secondary = document.querySelector('ytm-watch-next-secondary-results-renderer, #related');
    if (secondary && secondary.parentNode) {
      return { parent: secondary.parentNode, before: secondary };
    }
    var meta = document.querySelector('ytm-slim-video-metadata-section-renderer, ytm-watch-metadata');
    if (meta && meta.parentNode) {
      return { parent: meta.parentNode, before: meta.nextSibling };
    }
    return null;
  }

  function hasRenderedFeedCards() {
    var cards = document.querySelectorAll(
      'ytm-video-with-context-renderer, ytm-rich-item-renderer, ytm-compact-video-renderer, yt-lockup-view-model, ytm-lockup-view-model'
    );
    for (var i = 0; i < cards.length; i++) {
      var c = cards[i];
      if (!c) continue;
      if (c.closest && c.closest('#' + HOME_SKEL_ID + ', #' + RELATED_SKEL_ID)) continue;
      if (c.offsetHeight >= 40) return true;
    }
    return false;
  }

  function hasRenderedRelatedCards() {
    var container = document.querySelector('ytm-watch-next-secondary-results-renderer, #related');
    if (!container) return false;
    var cards = container.querySelectorAll(
      'ytm-compact-video-renderer, ytm-video-with-context-renderer, ytm-compact-radio-renderer, ytm-compact-playlist-renderer, yt-lockup-view-model, ytm-lockup-view-model'
    );
    for (var i = 0; i < cards.length; i++) {
      if (cards[i] && cards[i].offsetHeight >= 36) return true;
    }
    return false;
  }

  var skelObserver = null;
  var skelObserverActive = false;

  function needsSkeletonObserver() {
    if (isLite() || window.__tfInBg) return false;
    var h = document.getElementById(HOME_SKEL_ID);
    var r = document.getElementById(RELATED_SKEL_ID);
    if (h && h.classList.contains('st-skel-visible')) return true;
    if (r && r.classList.contains('st-skel-visible')) return true;
    if (!r && isWatchPath() && !isShortsPath() && !window.__stInFullscreen && !window.__stInPopup && !hasRenderedRelatedCards()) {
      return true;
    }
    return false;
  }

  function stopSkeletonObserver() {
    if (obsTimer) { clearTimeout(obsTimer); obsTimer = null; }
    if (skelObserver && skelObserverActive) {
      try { skelObserver.disconnect(); } catch (e) {}
      skelObserverActive = false;
    }
  }

  function ensureSkeletonObserver() {
    if (skelObserverActive || typeof MutationObserver === 'undefined') return;
    if (!needsSkeletonObserver()) return;
    var root = document.documentElement;
    if (!root) return;
    try {
      if (!skelObserver) {
        skelObserver = new MutationObserver(function() {
          if (window.__tfInBg) {
            stopSkeletonObserver();
            return;
          }
          if (obsTimer) return;
          obsTimer = setTimeout(function() {
            obsTimer = null;
            if (window.__tfInBg) {
              stopSkeletonObserver();
              return;
            }
            var h = document.getElementById(HOME_SKEL_ID);
            var r = document.getElementById(RELATED_SKEL_ID);
            var hVis = h && h.classList.contains('st-skel-visible');
            var rVis = r && r.classList.contains('st-skel-visible');
            if (hVis && hasRenderedFeedCards()) {
              hideHomeSkeleton();
              saveBlueprint();
              saveHomeSnapshot();
            } else if (rVis && hasRenderedRelatedCards()) {
              hideRelatedSkeleton();
            } else if (!r && isWatchPath() && !isShortsPath() && !hasRenderedRelatedCards() && findRelatedHost()) {
              showRelatedSkeleton(false);
            }
            if (!needsSkeletonObserver()) {
              stopSkeletonObserver();
            }
          }, 160);
        });
      }
      skelObserver.observe(root, { childList: true, subtree: true });
      skelObserverActive = true;
    } catch (e) {}
  }

  function showHomeSkeleton(forceShow) {
    if (isLite()) {
      hideHomeSkeleton();
      return;
    }
    ensureStyles();
    if (!document.body || !isBrowseFeedPath() || window.__stInFullscreen || window.__stInPopup) {
      hideHomeSkeleton();
      return;
    }
    var el = getOrCreateHomeSkeleton();
    if (!forceShow && hasRenderedFeedCards()) {
      hideHomeSkeleton();
      return;
    }
    if (!el.classList.contains('st-skel-visible')) {
      el.classList.add('st-skel-visible');
    }
    ensureSkeletonObserver();
    if (homeSafetyTimer) clearTimeout(homeSafetyTimer);
    homeSafetyTimer = setTimeout(function() {
      homeSafetyTimer = null;
      hideHomeSkeleton();
    }, 4500);
  }

  function hideHomeSkeleton() {
    if (homeSafetyTimer) { clearTimeout(homeSafetyTimer); homeSafetyTimer = null; }
    var el = document.getElementById(HOME_SKEL_ID);
    if (el && el.classList.contains('st-skel-visible')) {
      el.classList.remove('st-skel-visible');
    }
    if (!needsSkeletonObserver()) stopSkeletonObserver();
  }

  function showRelatedSkeleton(forceShow) {
    if (isLite()) {
      hideRelatedSkeleton();
      return;
    }
    ensureStyles();
    if (!document.body || !isWatchPath() || isShortsPath() || window.__stInFullscreen || window.__stInPopup) {
      hideRelatedSkeleton();
      return;
    }
    if (!forceShow && hasRenderedRelatedCards()) {
      hideRelatedSkeleton();
      return;
    }
    var el = getOrCreateRelatedSkeleton();
    if (el && !el.classList.contains('st-skel-visible')) {
      el.classList.add('st-skel-visible');
    }
    ensureSkeletonObserver();
    if (relatedSafetyTimer) clearTimeout(relatedSafetyTimer);
    relatedSafetyTimer = setTimeout(function() {
      relatedSafetyTimer = null;
      hideRelatedSkeleton();
    }, 4500);
  }

  function hideRelatedSkeleton() {
    if (relatedSafetyTimer) { clearTimeout(relatedSafetyTimer); relatedSafetyTimer = null; }
    var el = document.getElementById(RELATED_SKEL_ID);
    if (el && el.classList.contains('st-skel-visible')) {
      el.classList.remove('st-skel-visible');
    }
    if (!needsSkeletonObserver()) stopSkeletonObserver();
  }

  function syncSkeletons() {
    if (isLite() || window.__tfInBg) {
      hideHomeSkeleton();
      hideRelatedSkeleton();
      stopSkeletonObserver();
      return;
    }
    ensureStyles();
    if (isWatchPath() && !isShortsPath()) {
      hideHomeSkeleton();
      if (hasRenderedRelatedCards()) {
        hideRelatedSkeleton();
      } else {
        showRelatedSkeleton(false);
        ensureSkeletonObserver();
      }
      return;
    }
    hideRelatedSkeleton();
    if (isBrowseFeedPath()) {
      if (hasRenderedFeedCards()) {
        hideHomeSkeleton();
        saveBlueprint();
        saveHomeSnapshot();
      } else {
        showHomeSkeleton(false);
      }
    } else {
      hideHomeSkeleton();
    }
    if (!needsSkeletonObserver()) stopSkeletonObserver();
  }

  // Safe in-place SPA navigation for reusing the Watch slot shell without destroying layout/CSS/JS
  window.__stOpenVideoSpa = function(rawUrl) {
    try {
      if (!rawUrl || typeof rawUrl !== 'string') return false;
      var parsed = new URL(rawUrl, location.origin);
      if (parsed.protocol !== 'https:' || !/(^|\.)youtube\.com$/i.test(parsed.hostname)) return false;
      var isSameOrigin = parsed.origin === location.origin;
      var targetHref = parsed.href;
      if (isSameOrigin && (isWatchPath() || isBrowseFeedPath())) {
        showRelatedSkeleton(true);
        var a = document.getElementById('st-spa-nav-link');
        if (!a) {
          a = document.createElement('a');
          a.id = 'st-spa-nav-link';
          a.style.cssText = 'position:fixed;left:-9999px;top:-9999px;width:1px;height:1px;opacity:0;pointer-events:none;';
          a.setAttribute('aria-hidden', 'true');
          (document.body || document.documentElement).appendChild(a);
        }
        a.href = targetHref;
        a.click();
        setTimeout(syncSkeletons, 180);
        setTimeout(syncSkeletons, 650);
        return true;
      }
      location.href = targetHref;
      return true;
    } catch (e) {
      return false;
    }
  };

  window.__stSyncSkeletons = syncSkeletons;

  if (!window.__stSkeletonInstalled) {
    window.__stSkeletonInstalled = true;
    window.addEventListener('yt-navigate-start', function() {
      var p = location.pathname || '/';
      if (p === '/watch' || p === '/watch/' || p.indexOf('/live/') === 0) {
        showRelatedSkeleton(false);
      }
    }, { passive: true });
    ['yt-navigate-finish', 'yt-page-data-updated', 'DOMContentLoaded', 'load', 'popstate'].forEach(function(ev) {
      window.addEventListener(ev, function() {
        var key = (location.pathname || '') + (location.search || '');
        if (key !== lastPathKey) {
          lastPathKey = key;
          if (isWatchPath() && !isShortsPath()) showRelatedSkeleton(false);
          else if (isBrowseFeedPath() && !hasRenderedFeedCards()) showHomeSkeleton(false);
        }
        setTimeout(syncSkeletons, 120);
        setTimeout(syncSkeletons, 600);
      }, { passive: true });
    });

    ensureSkeletonObserver();
  }

  syncSkeletons();
})();
