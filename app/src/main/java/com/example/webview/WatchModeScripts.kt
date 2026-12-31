package com.example.webview

import com.example.BuildConfig
import com.example.data.AppSettings
import org.json.JSONArray

/**
 * Generates lightweight DOM/JS helpers for watch mode pills, Music Mode overlay,
 * background audio behavior, and bookmark sync. Loads the main watch script from
 * `assets/js/youtube_watch.js`.
 */
object WatchModeScripts {

  fun buildStatePatch(settings: AppSettings): String {
    val q = if (BuildConfig.IS_W_BASE) settings.defaultVideoQuality.playerLevel else "medium"
    return """(function(){window.__stAudio=${settings.audioMode};window.__stBPlay=${settings.backgroundPlayback};window.__stAutoPlayNext=${settings.autoPlayNext};window.__stDataSaver=${settings.dataSaverMode};window.__stQuality='$q';if(window.__stSyncWatchUI)window.__stSyncWatchUI();})();"""
  }

  fun buildBackgroundTransition(inBackground: Boolean): String {
    return """(function(){if(window.__stApplyBgState)window.__stApplyBgState($inBackground);})();"""
  }

  fun buildMediaActionScript(action: String): String {
    val safe = action.replace("\\", "").replace("'", "").replace("\n", "").replace("\r", "")
    return """(function(){if(window.__stMediaAction)window.__stMediaAction('$safe');})();"""
  }

  fun buildPauseScript(): String {
    return """(function(){window.__stUserPaused=true;window.__stPopupWasPlaying=false;if(window.__stClearResumeGuard)window.__stClearResumeGuard();if(window.__stClearPopupTimers)window.__stClearPopupTimers();if(window.__stStopMiniProgress)window.__stStopMiniProgress();var vs=document.querySelectorAll('video');for(var i=0;i<vs.length;i++){if(!vs[i].paused){try{vs[i].pause();}catch(e){}}}})();"""
  }

  fun buildMiniBarAudioScript(enabled: Boolean): String {
    return if (enabled) {
      """(function(){
        if((location.pathname||'').indexOf('/shorts')===0){
          var sv=document.querySelectorAll('video');
          for(var si=0;si<sv.length;si++){try{sv[si].pause();}catch(e){}}
          return;
        }
        var v=document.querySelector('video.html5-main-video')||document.querySelector('video');
        var player=document.querySelector('#movie_player,.html5-video-player,#player-container-id');
        var livePlaying=!!(v&&!v.paused&&!v.ended);
        var recentlyPlaying=(Date.now()-(window.__stLastPlayingAt||0))<4000;
        var shouldResume=!!(livePlaying||recentlyPlaying||window.__stPopupWasPlaying===true);
        if(window.__stUserPaused||window.__stFocusPaused)shouldResume=false;
        window.__stPopupWasPlaying=shouldResume;
        window.__stInPopup=true;
        window.__stMiniAudio=true;
        if(window.__stClearResumeGuard)window.__stClearResumeGuard();
        var vs=document.querySelectorAll('video');
        for(var i=0;i<vs.length;i++){vs[i].classList.add('st-video-hidden');}
        if(player&&typeof player.setPlaybackQuality==='function'){
          try{
            if(player.setPlaybackQualityRange)player.setPlaybackQualityRange('tiny','tiny');
            player.setPlaybackQuality('tiny');
          }catch(e){}
        }
        window.__stStopMiniProgress=function(){
          if(window.__stMiniTimer){clearInterval(window.__stMiniTimer);window.__stMiniTimer=null;}
        };
        window.__stStopMiniProgress();
        var cachedMiniVid=v;
        function getMiniVid(){
          if(cachedMiniVid&&cachedMiniVid.isConnected)return cachedMiniVid;
          cachedMiniVid=document.querySelector('video.html5-main-video')||document.querySelector('video');
          return cachedMiniVid;
        }
        function reportProgress(){
          var cur=getMiniVid();
          if(!cur)return;
          var c=isFinite(cur.currentTime)&&cur.currentTime>=0?cur.currentTime:0;
          var d=isFinite(cur.duration)&&cur.duration>0?cur.duration:0;
          try{
            if(window.TubeFlowBridge&&window.TubeFlowBridge.onPlaybackProgressChanged){
              window.TubeFlowBridge.onPlaybackProgressChanged(c,d);
            }
          }catch(e){}
        }
        reportProgress();
        try{
          var vid='';
          var p=location.pathname||'';
          if(p.indexOf('/shorts/')===0){vid=p.split('/shorts/')[1].split('/')[0].split('?')[0]||'';}
          else{try{vid=new URL(location.href).searchParams.get('v')||'';}catch(e){}}
          var title='';
          var sels=['h2.slim-video-information-title','ytm-slim-video-metadata-section-renderer h2','ytd-watch-metadata h1 yt-formatted-string','h1.ytd-watch-metadata'];
          for(var si=0;si<sels.length;si++){
            var te=document.querySelector(sels[si]);
            if(te&&te.textContent&&te.textContent.trim()){title=te.textContent.trim();break;}
          }
          if(!title){
            var og=document.querySelector('meta[property="og:title"]');
            if(og&&og.content)title=og.content.trim();
          }
          if(!title){
            title=(document.title||'').replace(/\s*-\s*YouTube\s*$/i,'').trim();
          }
          if(/^youtube(\s+music)?$/i.test(title))title='';
          var thumb=vid?('https://i.ytimg.com/vi/'+vid+'/mqdefault.jpg'):'';
          if((vid||title)&&window.TubeFlowBridge&&window.TubeFlowBridge.onMediaInfoChanged){
            window.TubeFlowBridge.onMediaInfoChanged(vid,title,thumb);
          }
        }catch(e){}
        window.__stMiniTimer=setInterval(function(){
          if(!window.__stMiniAudio){window.__stStopMiniProgress();return;}
          if(window.__tfInBg)return;
          var cur=getMiniVid();
          if(!cur||cur.paused)return;
          reportProgress();
        },1000);
        window.__stClearPopupTimers=function(){
          var ts=window.__stPopupTimers||[];
          for(var i=0;i<ts.length;i++){clearTimeout(ts[i]);}
          window.__stPopupTimers=[];
        };
        window.__stClearPopupTimers();
        if(shouldResume){
          window.__stPopupTimers=[80,240,520,900].map(function(ms){
            return setTimeout(function(){
              if(!window.__stMiniAudio||window.__stUserPaused||window.__stFocusPaused||!window.__stPopupWasPlaying)return;
              var cur=document.querySelector('video.html5-main-video')||document.querySelector('video');
              if(cur&&cur.paused&&!cur.ended){
                try{var p=cur.play();if(p&&p.catch)p.catch(function(){});}catch(e){}
              }
            },ms);
          });
        }
      })();""".trimIndent()
    } else {
      """(function(){
        window.__stInPopup=false;
        window.__stMiniAudio=false;
        window.__stPopupWasPlaying=false;
        if(window.__stStopMiniProgress)window.__stStopMiniProgress();
        if(window.__stClearPopupTimers)window.__stClearPopupTimers();
        var player=document.querySelector('#movie_player,.html5-video-player,#player-container-id');
        if(!window.__stAudio){
          var vs=document.querySelectorAll('video');
          for(var i=0;i<vs.length;i++){vs[i].classList.remove('st-video-hidden');}
          if(player&&typeof player.setPlaybackQuality==='function'){
            try{
              var q=window.__stQuality||'medium';
              var lo=(window.__stDataSaver||q==='medium')?'tiny':'auto';
              if(player.setPlaybackQualityRange)player.setPlaybackQualityRange(lo,q);
              player.setPlaybackQuality(q);
            }catch(e){}
          }
        }
        if(window.__stSyncWatchUI)window.__stSyncWatchUI();
      })();""".trimIndent()
    }
  }

  fun buildBrowseMuteScript(enabled: Boolean): String {
    return if (enabled) {
      """(function(){
        var root=document.documentElement;
        if(!root)return;
        window.__stBrowseMuted=true;
        root.classList.add('st-browse-muted');
        var st=document.getElementById('st-browse-mute-css');
        if(!st){
          st=document.createElement('style');
          st.id='st-browse-mute-css';
          st.textContent='html.st-browse-muted video{display:none!important;visibility:hidden!important;}';
          (document.head||root).appendChild(st);
        }
        try{
          if(!window.__stOrigMediaPlay&&window.HTMLMediaElement&&HTMLMediaElement.prototype.play){
            window.__stOrigMediaPlay=HTMLMediaElement.prototype.play;
            HTMLMediaElement.prototype.play=function(){
              if(window.__stBrowseMuted){try{this.muted=true;this.pause();}catch(e){}return Promise.resolve();}
              return window.__stOrigMediaPlay.apply(this,arguments);
            };
          }
          var vs=document.querySelectorAll('video');
          for(var i=0;i<vs.length;i++){vs[i].muted=true;vs[i].pause();}
        }catch(e){}
      })();""".trimIndent()
    } else {
      """(function(){
        window.__stBrowseMuted=false;
        var root=document.documentElement;
        if(root)root.classList.remove('st-browse-muted');
        var st=document.getElementById('st-browse-mute-css');
        if(st)st.remove();
        try{
          if(window.__stOrigMediaPlay&&window.HTMLMediaElement){
            HTMLMediaElement.prototype.play=window.__stOrigMediaPlay;
            window.__stOrigMediaPlay=null;
          }
          var vs=document.querySelectorAll('video');
          for(var i=0;i<vs.length;i++){
            vs[i].muted=false;
            vs[i].removeAttribute('muted');
            if(vs[i].volume===0)vs[i].volume=1;
          }
        }catch(e){}
      })();""".trimIndent()
    }
  }

  fun buildWatchPillsScript(
    initialAudioMode: Boolean,
    initialBPlay: Boolean,
    initialDataSaver: Boolean = false,
    initialAutoPlayNext: Boolean = true,
  ): String {
    val unstickHelpers = JsScriptLoader.load("youtube_watch_unstick.js")
    return JsScriptLoader.loadWithReplacements(
      "youtube_watch.js",
      mapOf(
        "__INIT_AUDIO__" to initialAudioMode.toString(),
        "__INIT_BPLAY__" to initialBPlay.toString(),
        "__INIT_AUTOPLAY__" to initialAutoPlayNext.toString(),
        "__INIT_DATASAVER__" to initialDataSaver.toString(),
        "/*__ST_UNSTICK_HELPERS__*/" to unstickHelpers,
      ),
    )
  }

  fun buildBookmarkIdsPatch(videoIds: Collection<String>): String {
    val arr = JSONArray()
    videoIds.forEach { id -> if (id.isNotBlank()) arr.put(id) }
    val json = arr.toString()
    return """(function(){var ids=$json;if(window.__stSetBookmarkIds){window.__stSetBookmarkIds(ids);}else{var m={};for(var i=0;i<ids.length;i++){m[String(ids[i])]=true;}window.__stBookmarkedIds=m;}})();"""
  }
}
