package net.montoyo.wd.client.browser;

import com.cinemamod.mcef.MCEFBrowser;
import net.montoyo.wd.utilities.Log;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;

/**
 * Force in-world browser content (YouTube, HTML5 video, etc.) to stretch and fill the
 * screen texture — no letterboxing on non-16:9 walls.
 */
public final class BrowserFillManager {
    private static final String ORIGIN = "webdisplays://fill-stretch";

    private static final String INSTALL_SCRIPT = """
            (function(){
              if(window.__wdFillStretch) return;
              window.__wdFillStretch=true;
              var css=
                'html,body{margin:0!important;padding:0!important;width:100%!important;height:100%!important;overflow:hidden!important;background:#000!important}'+
                'video{width:100%!important;height:100%!important;object-fit:fill!important;object-position:center!important;position:absolute!important;inset:0!important;max-width:none!important;max-height:none!important}'+
                'iframe,canvas{width:100%!important;height:100%!important;position:absolute!important;inset:0!important;border:0!important}'+
                '#movie_player,.html5-video-player,.html5-video-container,.video-stream,.ytp-embed,#player,#ytd-player,'+
                '#player-container-inner,.player-container,.html5-main-video,.ytp-embed-player'+
                '{width:100%!important;height:100%!important;max-width:none!important;max-height:none!important;position:absolute!important;inset:0!important;left:0!important;top:0!important;transform:none!important}'+
                '.html5-video-container video,.html5-video-player video{object-fit:fill!important;width:100%!important;height:100%!important}';
              if(location.hostname.indexOf('youtube')>=0){
                css+=
                  '#masthead-container,#secondary,#comments,#related,#chat,#below,#panels,ytd-browse,ytd-shorts{display:none!important}'+
                  'ytd-watch-flexy,#page-manager,#content,#player-full-bleed-container,#full-bleed-container,'+
                  '#player-container,.watch-active,#player-theater-container'+
                  '{width:100%!important;height:100%!important;max-width:none!important;margin:0!important;padding:0!important}'+
                  '#movie_player,.html5-video-player{position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;z-index:2147483646!important}';
              }
              function stretchVideos(){
                document.querySelectorAll('video').forEach(function(v){
                  v.style.setProperty('object-fit','fill','important');
                  v.style.setProperty('width','100%','important');
                  v.style.setProperty('height','100%','important');
                  v.style.setProperty('position','absolute','important');
                  v.style.setProperty('left','0','important');
                  v.style.setProperty('top','0','important');
                  v.style.setProperty('transform','none','important');
                  if(v.videoWidth>0&&v.videoHeight>0&&v.parentElement){
                    var p=v.parentElement;
                    p.style.setProperty('width','100%','important');
                    p.style.setProperty('height','100%','important');
                    p.style.setProperty('overflow','hidden','important');
                  }
                });
              }
              function installStyle(){
                var st=document.getElementById('wd-fill-style');
                if(!st){st=document.createElement('style');st.id='wd-fill-style';(document.head||document.documentElement).appendChild(st);}
                st.textContent=css;
              }
              installStyle();
              stretchVideos();
              try{
                var pending=false;
                new MutationObserver(function(){
                  if(pending) return;
                  pending=true;
                  setTimeout(function(){pending=false;stretchVideos();},250);
                }).observe(document.documentElement,{childList:true,subtree:true});
              }catch(e){}
            })();""";

    private BrowserFillManager() {
    }

    public static void initialize(CefBrowser browser) {
        apply(browser);
    }

    public static void apply(CefBrowser browser) {
        if (browser == null)
            return;

        try {
            executeOnAllFrames(browser, INSTALL_SCRIPT);
        } catch (Exception e) {
            Log.error("Failed to apply browser fill stretch: %s", e.getMessage());
        }
    }

    private static void executeOnAllFrames(CefBrowser browser, String script) {
        try {
            browser.executeJavaScript(script, ORIGIN, 0);
        } catch (Exception ignored) {
        }

        try {
            for (Long id : browser.getFrameIdentifiers()) {
                try {
                    CefFrame frame = browser.getFrame(id);
                    if (frame != null && frame.isValid())
                        frame.executeJavaScript(script, ORIGIN, 0);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }
}
