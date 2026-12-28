(function(){
  if (!/(^|\.)youtube\.com$/i.test(location.hostname)) return;
  if (document.getElementById('st-lite-engine-css')) return;
  var s = document.createElement('style');
  s.id = 'st-lite-engine-css';
  s.textContent = [
    '#cinematics,#cinematics-container,ytd-watch-flexy #cinematics,.ytp-cinematic-container{display:none !important;visibility:hidden !important;height:0 !important;}',
    'ytm-app-promo,ytm-open-app-button,a[href*="intent://"],ytm-pivot-bar-item-renderer .app-promo{display:none !important;}',
    'ytm-comment-thread-renderer,ytd-comment-thread-renderer{content-visibility:auto;contain-intrinsic-size:auto 160px;}',
    'ytm-rich-item-renderer,ytm-video-with-context-renderer,ytd-rich-item-renderer{contain:layout style paint;content-visibility:auto;contain-intrinsic-size:auto 280px;}',
    'ytm-reel-shelf-renderer,ytd-reel-shelf-renderer,ytm-reel-item-renderer,ytd-reel-item-renderer,ytm-shorts-lockup-view-model,ytm-shorts-lockup-view-model-v2,shorts-lockup-view-model,yt-shorts-lockup-view-model{position:relative !important;z-index:0 !important;isolation:isolate !important;}',
    'html:not([data-st-in-fs="1"]) #movie_player:not(.ytp-fullscreen):not(:fullscreen),html:not([data-st-in-fs="1"]) .html5-video-player:not(.ytp-fullscreen):not(:fullscreen){contain:layout style;}',
    'ytm-pivot-bar-renderer,ytm-mobile-topbar-renderer,#masthead-container,tp-yt-paper-dialog,.ytp-popup,.ytp-settings-menu{backdrop-filter:none !important;-webkit-backdrop-filter:none !important;filter:none !important;}',
    'ytm-video-preview video,ytd-video-preview video,.video-preview-container video,ytm-inline-muted-playback-renderer video{display:none !important;visibility:hidden !important;opacity:0 !important;}',
    'ytm-pivot-bar-item-renderer,ytm-chip-cloud-chip-renderer,yt-chip-cloud-chip-renderer,ytm-video-with-context-renderer,ytm-rich-item-renderer,tp-yt-paper-dialog,ytm-dialog,.ytp-popup,.ytp-settings-menu,button:not(.st-ctrl-btn){transition-duration:70ms !important;box-shadow:none !important;}',
    'ytm-video-with-context-renderer,ytm-rich-item-renderer,ytm-compact-video-renderer,ytd-rich-item-renderer{filter:none !important;}',
    '.media-item-thumbnail-container .video-thumbnail-container-large,.compact-media-item-image .video-thumbnail-container-compact,ytm-thumbnail-cover,ytd-thumbnail #thumbnail{position:relative !important;padding:0 !important;padding-top:0 !important;padding-bottom:0 !important;aspect-ratio:16 / 9 !important;overflow:hidden !important;}',
    '.media-item-thumbnail-container .video-thumbnail-container-large img,.compact-media-item-image .video-thumbnail-container-compact img,ytm-thumbnail-cover img,ytd-thumbnail a#thumbnail img{position:absolute !important;inset:0 !important;width:100% !important;height:100% !important;aspect-ratio:auto !important;object-fit:cover !important;object-position:center center !important;transform:none !important;}',
    'ytm-reel-item-renderer img,ytm-shorts-lockup-view-model img,ytm-shorts-lockup-view-model-v2 img,shorts-lockup-view-model img,yt-shorts-lockup-view-model img,ytd-reel-item-renderer img,ytm-reel-video-renderer video,ytd-reel-video-renderer video{aspect-ratio:auto !important;}',
    '.ytp-tooltip.ytp-preview,.ytp-storyboard-framepreview,.ytm-storyboard-preview,.seek-thumbnail-preview,ytm-media-item-thumbnail-overlay-storyboard-renderer,.player-controls-content .storyboard-frame{display:none !important;visibility:hidden !important;opacity:0 !important;}',
    'html,body{overscroll-behavior-y:contain;-webkit-overflow-scrolling:touch;scroll-behavior:auto !important;}'
  ].join('');
  var parent = document.head || document.documentElement;
  if (parent) parent.appendChild(s);
})();
