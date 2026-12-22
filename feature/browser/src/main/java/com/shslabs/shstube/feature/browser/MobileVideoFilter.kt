package com.shslabs.shstube.feature.browser

/** Only the top-level mobile player. Keep content, caption and media requests untouched. */
internal const val MOBILE_VIDEO_FILTER = """
(function(){
 if(window!==top || location.origin!=='https://m.youtube.com' || window.__qtMobileFilter ||
    !window.QtPlayback || !QtPlayback.filterMobileVideo()) return;
 window.__qtMobileFilter=true;
 function strip(response){
   for(const item of [response, response && response.playerResponse]){
      if(!item || typeof item!=='object')continue;
      delete item.adPlacements; delete item.playerAds; delete item.adSlots;
   }
   return response;
 }
 try {
   var initial=strip(window.ytInitialPlayerResponse);
   Object.defineProperty(window,'ytInitialPlayerResponse',{configurable:true,
     get:function(){return initial;},set:function(value){initial=strip(value);}});
 } catch(e){}
 // A player response may also arrive as serialized text in a page bootstrap or XHR.
 var parse=JSON.parse;
 JSON.parse=function(text){
   var value=parse.apply(this,arguments);
   if(typeof text==='string' && /"(adSlots|adPlacements|playerAds)"/.test(text) && value &&
      (value.playabilityStatus || value.streamingData || value.playerResponse)) strip(value);
   return value;
 };
 var json=Response.prototype.json;
 Response.prototype.json=function(){
   var result=json.apply(this,arguments);
   return /^https:\/\/m\.youtube\.com\/youtubei\/v1\/player(?:\?|$)/.test(this.url) ? result.then(strip) : result;
 };
 function install(){
   var style=document.createElement('style');
    style.textContent='ytm-promoted-sparkles-web-renderer,ytm-promoted-video-renderer,ytm-ad-slot-renderer,ytm-companion-slot-renderer,ytm-display-ad-renderer,ytm-banner-promo-renderer,.ytp-ad-overlay-container{display:none!important}';
   document.documentElement.appendChild(style);
   var scheduled=false;
   function skip(){
     scheduled=false;
     var button=document.querySelector('.ad-showing .ytp-skip-ad-button,.ad-showing .ytp-ad-skip-button-modern,.ad-showing .ytp-ad-skip-button');
     if(button && !button.disabled && button.offsetWidth) button.click();
   }
   new MutationObserver(function(){if(!scheduled){scheduled=true;requestAnimationFrame(skip);}})
     .observe(document.documentElement,{childList:true,subtree:true});
   skip();
 }
 if(document.documentElement) install(); else document.addEventListener('DOMContentLoaded',install,{once:true});
})();
"""
