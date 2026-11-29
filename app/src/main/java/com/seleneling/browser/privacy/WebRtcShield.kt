package com.seleneling.browser.privacy

/**
 * 0.3.9：禁用 WebRTC。默认关。设置路径：隐私与防护。
 * 用 document-start 脚本（`*`，含 iframe）拆掉常见 WebRTC 接口，并在开启时拒绝
 * 网页的摄像头 / 麦克风权限请求。不宣称「完全禁用」。
 *
 * 切换后：已打开的页面需要重新加载才生效（document-start 只在新文档运行）；
 * 新标签立即带上脚本。WebViewFeature.DOCUMENT_START_SCRIPT 不可用时，
 * 退回到主框架 onPageStarted 的 evaluateJavascript（子框架可能赶不上，属降级）。
 */
object WebRtcShield {
    const val SETTING_LABEL = "禁用 WebRTC"
    const val SETTING_CAPTION = "拦截网页的 WebRTC 接口和摄像头、麦克风请求，可减少真实 IP 泄露；网页视频通话将不可用"
    const val SETTING_DEFAULT = false
    const val CAPTION_SIZE_SP = 12

    /** 资源常量与 WebChromeClient.PermissionRequest 对齐，避免本对象依赖 Android 才能单测。 */
    const val RESOURCE_AUDIO_CAPTURE = "android.webkit.resource.AUDIO_CAPTURE"
    const val RESOURCE_VIDEO_CAPTURE = "android.webkit.resource.VIDEO_CAPTURE"

    const val SCRIPT: String = """(function(){
  if (window.__lyWebrtcShield) return;
  window.__lyWebrtcShield = 1;
  function block(name, root){
    try {
      if (!root) return;
      var deny = function(){ throw new Error('WebRTC is blocked'); };
      deny.prototype = function(){};
      try { Object.defineProperty(root, name, {configurable:false, writable:false, value:deny}); }
      catch(e){ try { root[name] = deny; } catch(_){} }
    } catch(_){}
  }
  var r = typeof window !== 'undefined' ? window : self;
  block('RTCPeerConnection', r);
  block('webkitRTCPeerConnection', r);
  block('mozRTCPeerConnection', r);
  block('RTCDataChannel', r);
  block('RTCSessionDescription', r);
  block('RTCIceCandidate', r);
  try {
    var md = r.navigator && r.navigator.mediaDevices;
    if (md) {
      var reject = function(){ return Promise.reject(new Error('WebRTC is blocked')); };
      try { Object.defineProperty(md, 'getUserMedia', {configurable:false, writable:false, value:reject}); } catch(e){ md.getUserMedia = reject; }
      try { Object.defineProperty(md, 'getDisplayMedia', {configurable:false, writable:false, value:reject}); } catch(e){ md.getDisplayMedia = reject; }
      try { Object.defineProperty(md, 'enumerateDevices', {configurable:false, writable:false, value:function(){ return Promise.resolve([]); }}); } catch(e){ md.enumerateDevices = function(){ return Promise.resolve([]); }; }
    }
    if (r.navigator && r.navigator.getUserMedia) {
      r.navigator.getUserMedia = function(c, s, err){ if (err) err(new Error('WebRTC is blocked')); };
    }
  } catch(_){}
})();"""

    fun shouldDenyPermission(enabled: Boolean, resources: Array<out String>?): Boolean {
        if (!enabled || resources.isNullOrEmpty()) return false
        return resources.any { it == RESOURCE_AUDIO_CAPTURE || it == RESOURCE_VIDEO_CAPTURE }
    }

    /** 权限请求里若还含其它资源：开启时整单拒绝（含音视频的那次）。 */
    fun deniedResources(enabled: Boolean, resources: Array<out String>?): Set<String> {
        if (!shouldDenyPermission(enabled, resources)) return emptySet()
        return resources!!.toSet()
    }
}
