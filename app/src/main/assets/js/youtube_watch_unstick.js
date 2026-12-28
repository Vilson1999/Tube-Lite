  function clearWatchUnstickMarks() {
    try {
      var marked = document.querySelectorAll('[data-st-watch-unstick="1"]');
      for (var i = 0; i < marked.length; i++) {
        marked[i].removeAttribute('data-st-watch-unstick');
      }
    } catch (e) {}
  }

  function isOverlayOrPlayerNode(el) {
    if (!el || !el.tagName) return true;
    var tag = el.tagName.toLowerCase();
    if (tag === 'html' || tag === 'body' || tag === 'ytm-app' || tag === 'ytd-app' || tag === 'ytm-watch' || tag === 'ytd-watch-flexy') return true;
    if (el.closest && el.closest('#movie_player, #player-container-id, .html5-video-player, ytm-player, #player, #st-audio-overlay, #st-player-loader, ytm-engagement-panel-section-list-renderer, ytm-dialog, tp-yt-paper-dialog, ytm-bottom-sheet-renderer, ytm-menu-popup-renderer, ytm-pivot-bar-renderer, [role="dialog"], [role="menu"]')) {
      return true;
    }
    if (el.querySelector && el.querySelector('#movie_player, #player-container-id, ytm-player, video.html5-main-video')) {
      return true;
    }
    return false;
  }

  function unstickWatchFloatingRows() {
    try {
      if (!isWatchPage()) {
        clearWatchUnstickMarks();
        return;
      }
      if (window.__stInFullscreen || window.__stInPopup || window.__tfInBg) return;
      var targets = document.querySelectorAll(
        '#' + WRAP_ID + ', ytm-slim-owner-renderer, ytm-slim-video-metadata-section-renderer, ytm-slim-video-information-renderer, ytm-slim-video-action-bar-renderer, ytm-watch-metadata, ytd-watch-metadata, ytm-chip-cloud-renderer, yt-chip-cloud-renderer, ytm-related-chip-cloud-renderer, yt-related-chip-cloud-renderer, ytm-feed-filter-chip-bar-renderer, ytd-feed-filter-chip-bar-renderer, chip-bar-view-model, .chip-bar, .chip-bar-contents, .related-chips-slot-wrapper, .related-chips, #chips-wrapper'
      );
      var toMark = [];
      for (var i = 0; i < targets.length; i++) {
        var t = targets[i];
        if (!t || isOverlayOrPlayerNode(t)) continue;
        var isChipBar = !!(t.matches && t.matches('ytm-chip-cloud-renderer, yt-chip-cloud-renderer, ytm-related-chip-cloud-renderer, yt-related-chip-cloud-renderer, ytm-feed-filter-chip-bar-renderer, ytd-feed-filter-chip-bar-renderer, chip-bar-view-model, .chip-bar, .chip-bar-contents, .related-chips-slot-wrapper, .related-chips, #chips-wrapper'));
        var cur = t;
        for (var depth = 0; depth < 6 && cur && cur !== document.body; depth++) {
          if (isOverlayOrPlayerNode(cur)) break;
          if (cur.getAttribute && cur.getAttribute('data-st-watch-unstick') !== '1') {
            var pos = getComputedStyle(cur).position;
            if (pos === 'sticky' || pos === 'fixed' || (isChipBar && depth <= 1 && pos === 'absolute')) {
              toMark.push(cur);
            }
          }
          cur = cur.parentElement;
        }
        if (isChipBar && t.children) {
          for (var c = 0; c < t.children.length; c++) {
            var ch = t.children[c];
            if (!ch || ch.nodeType !== 1 || isOverlayOrPlayerNode(ch)) continue;
            if (ch.getAttribute && ch.getAttribute('data-st-watch-unstick') !== '1') {
              var cPos = getComputedStyle(ch).position;
              if (cPos === 'sticky' || cPos === 'fixed' || cPos === 'absolute') {
                toMark.push(ch);
              }
            }
          }
        }
      }
      for (var m = 0; m < toMark.length; m++) {
        toMark[m].setAttribute('data-st-watch-unstick', '1');
      }
      // Also catch any other unnamed sticky/fixed bar floating in the watch-next zone below the player
      var isLiteWatch = !!(window.__tfCfg && window.__tfCfg.lite);
      if (document.elementsFromPoint && (!isLiteWatch || (window.__stUnstickProbes || 0) < 2)) {
        if (isLiteWatch) window.__stUnstickProbes = (window.__stUnstickProbes || 0) + 1;
        var player = document.querySelector('#player-container-id, ytm-player, .player-container, #movie_player');
        var pBottom = (player && player.getBoundingClientRect) ? player.getBoundingClientRect().bottom : 0;
        var vw = window.innerWidth || 360;
        var vh = window.innerHeight || 800;
        if (pBottom > 40 && pBottom < vh - 120) {
          var probeYs = [Math.round(pBottom + 18), Math.round(pBottom + 56), Math.round(pBottom + 96)];
          var probeX = Math.round(vw * 0.5);
          for (var py = 0; py < probeYs.length; py++) {
            if (probeYs[py] >= vh - 80) continue;
            var stack = document.elementsFromPoint(probeX, probeYs[py]) || [];
            for (var si = 0; si < stack.length; si++) {
              var se = stack[si];
              if (!se || isOverlayOrPlayerNode(se)) continue;
              if (se.getAttribute && se.getAttribute('data-st-watch-unstick') === '1') continue;
              var sp = getComputedStyle(se).position;
              if (sp !== 'sticky' && sp !== 'fixed') continue;
              var sr = se.getBoundingClientRect();
              if (sr.width >= vw * 0.7 && sr.height >= 24 && sr.height <= 120) {
                if (se.closest('ytm-watch-next-secondary-results-renderer, #related, ytm-watch, ytd-watch-flexy') ||
                    (se.querySelector && se.querySelector('ytm-chip-cloud-renderer, yt-chip-cloud-renderer, ytm-slim-owner-renderer, #' + WRAP_ID + ', button[aria-label*="Subscribe" i]'))) {
                  se.setAttribute('data-st-watch-unstick', '1');
                }
              }
            }
          }
        }
      }
    } catch (e) {}
  }