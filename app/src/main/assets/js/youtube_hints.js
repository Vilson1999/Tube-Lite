(function(){
  if (!/(^|\.)youtube\.com$/i.test(location.hostname)) return;
  var isLite = !!(window.__tfCfg && window.__tfCfg.lite);

  // Lightweight DNS prefetch & preconnect hints for faster layout, player JS, avatars & thumbnails
  if (document.head && !document.getElementById('st-preconnect-yt')) {
    var hints = [
      ['st-preconnect-yt', 'preconnect', 'https://i.ytimg.com', ''],
      ['', 'preconnect', 'https://m.youtube.com', ''],
      ['', 'preconnect', 'https://youtubei.googleapis.com', 'anonymous'],
      ['', 'preconnect', 'https://www.gstatic.com', 'anonymous'],
      ['', 'preconnect', 'https://yt3.ggpht.com', ''],
      ['', 'preconnect', 'https://jnn-pa.googleapis.com', 'anonymous'],
      ['', 'preconnect', 'https://redirector.googlevideo.com', 'anonymous'],
      ['', 'dns-prefetch', 'https://i.ytimg.com', ''],
      ['', 'dns-prefetch', 'https://i9.ytimg.com', ''],
      ['', 'dns-prefetch', 'https://www.youtube.com', ''],
      ['', 'dns-prefetch', 'https://jnn-pa.googleapis.com', ''],
      ['', 'dns-prefetch', 'https://redirector.googlevideo.com', ''],
      ['', 'dns-prefetch', 'https://fonts.gstatic.com', '']
    ];
    if (!isLite) {
      hints.splice(2, 0, ['', 'preconnect', 'https://www.youtube.com', ''], ['', 'preconnect', 'https://i9.ytimg.com', '']);
    }
    for (var hi = 0; hi < hints.length; hi++) {
      var lk = document.createElement('link');
      if (hints[hi][0]) lk.id = hints[hi][0];
      lk.rel = hints[hi][1];
      lk.href = hints[hi][2];
      if (hints[hi][3]) lk.crossOrigin = hints[hi][3];
      document.head.appendChild(lk);
    }
  }

  // Shared off-screen feed & comment skipping for BOTH Lite and Standard variants
  if (!document.getElementById('st-feed-cv-css')) {
    var cvStyle = document.createElement('style');
    cvStyle.id = 'st-feed-cv-css';
    cvStyle.textContent = [
      'ytm-rich-item-renderer,ytm-video-with-context-renderer{content-visibility:auto;contain-intrinsic-size:auto 280px;}',
      'ytm-comment-thread-renderer{content-visibility:auto;contain-intrinsic-size:auto 160px;}'
    ].join('');
    (document.head || document.documentElement).appendChild(cvStyle);
  }

  // Async poster decoding & lazy below-the-fold loading (including infinite-scroll cards)
  var decodedImgCount = 0;
  function markAsyncPosterDecoding(rootNode) {
    try {
      var imgs = null;
      if (rootNode && rootNode.tagName === 'IMG') {
        imgs = [rootNode];
      } else if (rootNode && rootNode !== document && rootNode.childElementCount === 0) {
        return;
      } else {
        var scope = (rootNode && rootNode.querySelectorAll) ? rootNode : document;
        imgs = scope.querySelectorAll('img');
      }
      for (var i = 0; i < imgs.length; i++) {
        var im = imgs[i];
        if (!im || im.getAttribute('data-st-img-opt') === '1') continue;
        im.setAttribute('data-st-img-opt', '1');
        if (!im.decoding || im.decoding !== 'async') {
          im.decoding = 'async';
        }
        if (decodedImgCount >= 4 && !im.complete && !im.getAttribute('loading')) {
          if (!im.closest || !im.closest('#st-home-skeleton')) {
            im.loading = 'lazy';
          }
        }
        decodedImgCount++;
      }
    } catch (e) {}
  }
  if (document.readyState !== 'loading') {
    markAsyncPosterDecoding(document);
  } else {
    document.addEventListener('DOMContentLoaded', function() {
      markAsyncPosterDecoding(document);
    }, { once: true, passive: true });
  }
  if (!window.__stImgObsInstalled && typeof MutationObserver !== 'undefined') {
    window.__stImgObsInstalled = true;
    var pendingImgNodes = [];
    var imgFlushScheduled = false;
    function flushPendingImgs() {
      imgFlushScheduled = false;
      if (window.__tfInBg) {
        pendingImgNodes.length = 0;
        return;
      }
      var batch = pendingImgNodes.splice(0, 24);
      for (var bi = 0; bi < batch.length; bi++) {
        markAsyncPosterDecoding(batch[bi]);
      }
      if (pendingImgNodes.length > 0 && !imgFlushScheduled) {
        imgFlushScheduled = true;
        if (window.requestAnimationFrame) window.requestAnimationFrame(flushPendingImgs);
        else setTimeout(flushPendingImgs, 16);
      }
    }
    var onImgMutations = function(mutations) {
      if (window.__tfInBg || document.hidden) return;
      for (var mi = 0; mi < mutations.length; mi++) {
        if (pendingImgNodes.length >= 96) break;
        var added = mutations[mi].addedNodes;
        if (!added || !added.length) continue;
        for (var ai = 0; ai < added.length; ai++) {
          var n = added[ai];
          if (n && n.nodeType === 1 && n.id !== 'st-home-skeleton' && n.id !== 'st-related-skeleton') {
            pendingImgNodes.push(n);
            if (pendingImgNodes.length >= 96) break;
          }
        }
      }
      if (pendingImgNodes.length > 0 && !imgFlushScheduled) {
        imgFlushScheduled = true;
        if (window.requestAnimationFrame) window.requestAnimationFrame(flushPendingImgs);
        else setTimeout(flushPendingImgs, 16);
      }
    };
    if (window.__stRegisterFeedObserver) {
      window.__stRegisterFeedObserver(onImgMutations);
    } else {
      var attachImgObs = function() {
        try {
          var target = document.body || document.documentElement;
          if (!target) return;
          var imgObs = new MutationObserver(onImgMutations);
          imgObs.observe(target, { childList: true, subtree: true });
        } catch (e) {}
      };
      if (document.body) attachImgObs();
      else document.addEventListener('DOMContentLoaded', attachImgObs, { once: true, passive: true });
    }
  }

  // Note: forward/back slide-fade animation runs exclusively in Compose graphicsLayer
  // to avoid double animation and forced layout reflow on WebView switches.

  // Smart link & thumbnail prefetch (delayed on touchstart & cancelled on scroll to avoid wasted requests)
  if (!window.__stPrefetchInstalled) {
    window.__stPrefetchInstalled = true;
    var prefetched = new Set();
    var prefetchNodes = [];
    var prefetchCursor = 0;
    var prefetchTimer = null;
    var touchStartX = 0;
    var touchStartY = 0;
    var posterRetryTimer = null;

    function cancelPendingPrefetch() {
      if (prefetchTimer) {
        clearTimeout(prefetchTimer);
        prefetchTimer = null;
      }
    }
    function recordWatchPoster(rawHref) {
      try {
        if (!rawHref) return;
        var u = new URL(rawHref, location.href);
        if (!/(^|\.)youtube\.com$/i.test(u.hostname) || u.pathname !== '/watch') return;
        var vid = u.searchParams.get('v');
        if (vid && /^[a-zA-Z0-9_-]{6,20}$/.test(vid)) {
          window.__stLastTappedVid = vid;
          window.__stLastTappedPoster = 'https://i.ytimg.com/vi/' + vid + '/mqdefault.jpg';
        }
      } catch (e) {}
    }
    function warmUrl(rawHref) {
      try {
        if (!rawHref || window.__stDataSaver || window.__tfInBg) return;
        var u = new URL(rawHref, location.href);
        if (!/(^|\.)youtube\.com$/i.test(u.hostname)) return;
        var key = u.pathname + u.search;
        if (key === (location.pathname + location.search)) return;
        if (prefetched.has(key)) return;
        if (prefetched.size >= 12) {
          var first = prefetched.values().next().value;
          if (first) prefetched.delete(first);
        }
        prefetched.add(key);

        if (u.pathname === '/watch') {
          var vid = u.searchParams.get('v');
          if (vid && /^[a-zA-Z0-9_-]{6,20}$/.test(vid)) {
            var posterUrl = 'https://i.ytimg.com/vi/' + vid + '/mqdefault.jpg';
            window.__stLastTappedVid = vid;
            window.__stLastTappedPoster = posterUrl;
            var img = new Image();
            img.decoding = 'async';
            img.src = posterUrl;
          }
        }

        if (!document.head) return;
        var maxSlots = (document.documentElement && document.documentElement.getAttribute('data-st-lite') === '1') ? 1 : 2;
        var slot = prefetchCursor % maxSlots;
        prefetchCursor++;
        var node = prefetchNodes[slot];
        if (!node) {
          node = document.createElement('link');
          node.rel = 'prefetch';
          node.as = 'document';
          prefetchNodes[slot] = node;
          document.head.appendChild(node);
        }
        node.href = u.href;
      } catch (e) {}
    }
    function getAnchorHref(e) {
      var t = e && e.target;
      if (!t || !t.closest) return '';
      var a = t.closest('a[href]');
      return (a && a.href) ? a.href : '';
    }
    document.addEventListener('touchstart', function(e) {
      var href = getAnchorHref(e);
      if (!href) return;
      recordWatchPoster(href);
      var pt = (e.touches && e.touches[0]) ? e.touches[0] : null;
      touchStartX = pt ? pt.clientX : 0;
      touchStartY = pt ? pt.clientY : 0;
      cancelPendingPrefetch();
      prefetchTimer = setTimeout(function() {
        prefetchTimer = null;
        warmUrl(href);
      }, 120);
    }, { passive: true, capture: true });
    document.addEventListener('touchmove', function(e) {
      if (!prefetchTimer) return;
      var pt = (e.touches && e.touches[0]) ? e.touches[0] : null;
      if (!pt) {
        cancelPendingPrefetch();
        return;
      }
      var dx = Math.abs(pt.clientX - touchStartX);
      var dy = Math.abs(pt.clientY - touchStartY);
      if (dx > 10 || dy > 10) cancelPendingPrefetch();
    }, { passive: true, capture: true });
    document.addEventListener('touchcancel', cancelPendingPrefetch, { passive: true, capture: true });
    window.addEventListener('scroll', cancelPendingPrefetch, { passive: true });
    document.addEventListener('pointerover', function(e) {
      if (e && e.pointerType === 'touch') return;
      var href = getAnchorHref(e);
      if (!href) return;
      recordWatchPoster(href);
      cancelPendingPrefetch();
      prefetchTimer = setTimeout(function() {
        prefetchTimer = null;
        warmUrl(href);
      }, 80);
    }, { passive: true, capture: true });

    window.__stApplyTappedPoster = function() {
      if (posterRetryTimer) {
        clearTimeout(posterRetryTimer);
        posterRetryTimer = null;
      }
      if ((location.pathname || '') !== '/watch') return;
      var curVid = '';
      try { curVid = new URLSearchParams(location.search || '').get('v') || ''; } catch (e) {}
      if (!curVid || curVid !== window.__stLastTappedVid || !window.__stLastTappedPoster) return;
      var expectedHref = location.pathname + location.search;
      var poster = window.__stLastTappedPoster;
      var attempts = 0;
      function trySet() {
        if ((location.pathname + location.search) !== expectedHref) return;
        try {
          var v = document.querySelector('video.html5-main-video') || document.querySelector('video');
          if (v) {
            if (v.readyState >= 2) return;
            if (!v.getAttribute('poster')) {
              v.setAttribute('poster', poster);
              return;
            }
          }
        } catch (e) {}
        if (attempts < 4) {
          attempts++;
          posterRetryTimer = setTimeout(trySet, 120);
        } else {
          posterRetryTimer = null;
        }
      }
      trySet();
    };
  }

  // Bounded 2-page cache (strictly previous + current) for fast back & forward browsing
  if (!window.__stScrollMemoryInstalled) {
    window.__stScrollMemoryInstalled = true;
    var CACHE_KEY = 'st_page_cache_v1';
    var scrollKeyPrefix = 'st_scroll_v1:';
    var scrollSaveTimer = null;
    window.__stNavDirection = 'forward';

    function getCurrentUrlKey() {
      return (location.pathname || '/') + (location.search || '');
    }
    function getScrollKey() {
      var p = location.pathname || '/';
      if (p === '/watch' || p === '/watch/' || p.indexOf('/shorts') === 0 || p.indexOf('/live/') === 0) return null;
      return scrollKeyPrefix + p + (location.search || '');
    }
    function readPageCache() {
      try {
        var raw = sessionStorage.getItem(CACHE_KEY);
        if (!raw) return { prev: null, cur: null };
        var parsed = JSON.parse(raw);
        return {
          prev: parsed && parsed.prev ? parsed.prev : null,
          cur: parsed && parsed.cur ? parsed.cur : null
        };
      } catch (e) {
        return { prev: null, cur: null };
      }
    }
    function writePageCache(cache) {
      try {
        sessionStorage.setItem(CACHE_KEY, JSON.stringify({
          prev: cache.prev || null,
          cur: cache.cur || null
        }));
      } catch (e) {}
    }
    function getScrollY() {
      return Math.round(window.scrollY || (document.documentElement ? document.documentElement.scrollTop : 0) || 0);
    }
    function savePageSnapshot() {
      try {
        var urlKey = getCurrentUrlKey();
        var y = getScrollY();
        var sKey = getScrollKey();
        if (sKey) {
          if (y > 40) sessionStorage.setItem(sKey, String(y));
          else sessionStorage.removeItem(sKey);
        }
        if (isLite) return;
        var cache = readPageCache();
        var entry = {
          url: urlKey,
          title: (document.title || '').slice(0, 120),
          scrollY: y,
          ts: Date.now()
        };
        if (cache.cur && cache.cur.url === urlKey) {
          cache.cur = entry;
        } else {
          if (cache.cur) cache.prev = cache.cur;
          cache.cur = entry;
        }
        writePageCache(cache);
      } catch (e) {}
    }
    function findCachedScrollY() {
      var urlKey = getCurrentUrlKey();
      var cache = readPageCache();
      if (cache.cur && cache.cur.url === urlKey && cache.cur.scrollY > 40) return cache.cur.scrollY;
      if (cache.prev && cache.prev.url === urlKey && cache.prev.scrollY > 40) return cache.prev.scrollY;
      var sKey = getScrollKey();
      if (!sKey) return 0;
      try {
        var raw = sessionStorage.getItem(sKey);
        var parsed = raw ? parseInt(raw, 10) : 0;
        return parsed > 40 ? parsed : 0;
      } catch (e) {
        return 0;
      }
    }
    function restoreScroll() {
      try {
        var target = findCachedScrollY();
        if (!target || target <= 40) return;
        var expectedUrl = getCurrentUrlKey();
        var tries = 0;
        function apply() {
          if (getCurrentUrlKey() !== expectedUrl) return;
          var maxY = Math.max(0, (document.documentElement ? document.documentElement.scrollHeight : 0) - window.innerHeight);
          if (maxY >= target - 80 || tries >= 5) {
            window.scrollTo(0, Math.min(target, maxY || target));
            return;
          }
          tries++;
          setTimeout(apply, 180);
        }
        setTimeout(apply, 90);
      } catch (e) {}
    }
    window.addEventListener('scroll', function() {
      if (scrollSaveTimer) clearTimeout(scrollSaveTimer);
      scrollSaveTimer = setTimeout(savePageSnapshot, 400);
    }, { passive: true });
    window.addEventListener('yt-navigate-start', function() {
      savePageSnapshot();
      window.__stNavDirection = 'forward';
    }, { passive: true });
    window.addEventListener('yt-navigate-finish', function() {
      savePageSnapshot();
      decodedImgCount = 0;
      markAsyncPosterDecoding(document);
      restoreScroll();
      if (window.__stApplyTappedPoster) window.__stApplyTappedPoster();
    }, { passive: true });
    window.addEventListener('popstate', function() {
      window.__stNavDirection = 'back';
      restoreScroll();
    }, { passive: true });
    window.addEventListener('pageshow', function(e) {
      if (e && e.persisted) {
        window.__stNavDirection = 'back';
        restoreScroll();
      }
    }, { passive: true });
    savePageSnapshot();
    restoreScroll();
  }
})();
