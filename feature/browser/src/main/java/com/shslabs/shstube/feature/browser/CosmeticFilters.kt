package com.shslabs.shstube.feature.browser

import org.json.JSONObject

/** Only class names and IDs reach the on-device generic selector lookup. */
internal const val PAGE_TOKENS = """
(function(){
 const tokens = new Set(), nodes = document.querySelectorAll('[id],[class]');
 for(let i=0; i<nodes.length && i<12000 && tokens.size<4096; ++i){
   const node=nodes[i];
   if(node.id && node.id.length<128) tokens.add('#'+node.id);
   for(const name of node.classList) if(name.length<128) tokens.add(name);
 }
 return Array.from(tokens).join('\n').slice(0,65536);
})();
"""

/** Engine-supplied selectors are data. Only the native resource catalog can supply script bodies. */
internal fun cosmeticScript(url: String, rules: String): String? {
    val result = runCatching { JSONObject(rules) }.getOrNull() ?: return null
    val selectors = result.optJSONArray("selectors") ?: return null
    val script = result.optString("script")
    if (selectors.length() == 0 && script.isEmpty()) return null
    return """
    (function(){
      if(window!==top || location.href!==${JSONObject.quote(url)}) return;
      if(!window.__qtSiteScripts){
        window.__qtSiteScripts=true;
        try { $script } catch(e){}
      }
      function hide(){
        let style=window.__qtFilterStyle;
        if(!style || !style.isConnected){
          style=window.__qtFilterStyle=document.createElement('style');
          (document.head||document.documentElement).appendChild(style);
          window.__qtHiddenSelectors=new Set();
        }
        if(!style.sheet)return;
        const seen=window.__qtHiddenSelectors||(window.__qtHiddenSelectors=new Set());
        for(const selector of $selectors){
          if(seen.has(selector) || /[{}@]/.test(selector))continue;
          try{style.sheet.insertRule(selector+'{display:none!important}');seen.add(selector);}catch(e){}
        }
      }
      if(document.documentElement) hide(); else document.addEventListener('DOMContentLoaded',hide,{once:true});
    })();
    """.trimIndent()
}
