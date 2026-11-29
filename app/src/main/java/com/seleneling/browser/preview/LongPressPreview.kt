package com.seleneling.browser.preview

import com.seleneling.browser.contextmenu.HitKind
import com.seleneling.browser.contextmenu.PageHit

/**
 * 0.3.9：长按菜单顶部预览。数据模型与抓取策略；预览按原比例完整显示，最大宽 300dp、高为屏高 45%；视频 2 秒超时占位。
 * 图片用原始地址（大图由 UI 侧降采样，保持原比例）。
 * 视频优先用页面 poster；否则在后台抽首帧（可取消、有超时）；失败用视频图标占位。
 * 预览加载必须异步，不得挡住菜单出现。
 * 隐身窗口不做需要带 Cookie 出站的首帧抽取（避免额外联网把隐身请求带出去），只用 poster 或占位。
 */
sealed class MediaPreview {
    data class Image(val url: String, val width: Int? = null, val height: Int? = null) : MediaPreview()
    data class VideoPoster(val posterUrl: String, val videoUrl: String?) : MediaPreview()
    data class VideoFrameRequest(val videoUrl: String) : MediaPreview()
    data class Placeholder(val kind: Kind, val reason: String? = null) : MediaPreview() {
        enum class Kind { VIDEO, IMAGE, NONE }
    }
}

object LongPressPreview {
    const val FRAME_TIMEOUT_MS = 2_000L
    const val IMAGE_TIMEOUT_MS = 6_000L
    const val UNPREVIEWABLE = "无法预览"

    /**
     * 在触点用 elementFromPoint 沿祖先找 img / video（与 HitBridge 互补，给没有 HitTestResult 的视频用）。
     * 返回 JSON：{image,video,poster,w,h}
     */
    const val ELEMENT_FROM_POINT_JS: String = """(function(x,y){
  function abs(u){try{return u?new URL(u, document.baseURI).href:null;}catch(e){return u||null;}}
  var el = document.elementFromPoint(x,y);
  var image=null, video=null, poster=null, w=null, h=null;
  while (el) {
    var tag = (el.tagName||'').toLowerCase();
    if (!image && tag==='img') { image=abs(el.currentSrc||el.src); w=el.naturalWidth||el.width||null; h=el.naturalHeight||el.height||null; }
    if (!video && tag==='video') { video=abs(el.currentSrc||el.src); poster=abs(el.poster)||null; w=el.videoWidth||el.width||null; h=el.videoHeight||el.height||null; }
    el = el.parentElement;
  }
  return JSON.stringify({image:image,video:video,poster:poster,w:w,h:h});
})"""

    /**
     * 0.3.13：直接从页面已加载完成的 <img> 离屏缩放到 [maxDim] 像素导出 JPEG 缩略图，
     * 同源或已允许 CORS 的大图可在毫秒级出预览，避免二次下载整张原图；跨域受限时静默返回空串回退原生抓取。
     */
    fun captureImgThumbJs(imageUrl: String, maxDim: Int = 480): String {
        val quoted = org.json.JSONObject.quote(imageUrl)
        return """(function(){try{
  var target=$quoted;
  var imgs=document.images||[];
  var best=null;
  for(var i=0;i<imgs.length;i++){
    var im=imgs[i];
    if(!im.complete||!im.naturalWidth||!im.naturalHeight)continue;
    if(im.currentSrc===target||im.src===target){best=im;break;}
  }
  if(!best)return "";
  var w=best.naturalWidth,h=best.naturalHeight,m=$maxDim;
  var scale=Math.min(m/w,m/h,1);
  var cw=Math.max(1,Math.round(w*scale)),ch=Math.max(1,Math.round(h*scale));
  var c=document.createElement('canvas');
  c.width=cw;c.height=ch;
  var ctx=c.getContext('2d');
  if(!ctx)return "";
  ctx.drawImage(best,0,0,cw,ch);
  return c.toDataURL('image/jpeg',0.82);
}catch(e){return "";}})()"""
    }

    fun fromHit(hit: PageHit, incognito: Boolean = false): MediaPreview? = when (hit.kind) {
        HitKind.IMAGE, HitKind.IMAGE_LINK -> {
            val url = hit.imageUrl?.takeIf { it.isNotBlank() }
            if (url == null) MediaPreview.Placeholder(MediaPreview.Placeholder.Kind.IMAGE)
            else MediaPreview.Image(url, hit.imageWidth, hit.imageHeight)
        }
        HitKind.VIDEO -> videoPreview(hit.posterUrl, hit.mediaUrl, incognito)
        else -> null
    }

    fun fromJs(image: String?, video: String?, poster: String?, width: Int? = null, height: Int? = null, incognito: Boolean = false): MediaPreview? {
        if (!image.isNullOrBlank()) return MediaPreview.Image(image, width, height)
        if (!video.isNullOrBlank() || !poster.isNullOrBlank()) return videoPreview(poster, video, incognito)
        return null
    }

    fun videoPreview(poster: String?, videoUrl: String?, incognito: Boolean): MediaPreview {
        if (!poster.isNullOrBlank()) return MediaPreview.VideoPoster(poster, videoUrl)
        val url = videoUrl?.trim().orEmpty()
        if (url.isEmpty()) return MediaPreview.Placeholder(MediaPreview.Placeholder.Kind.VIDEO)
        if (isUnpreviewableVideo(url)) {
            return MediaPreview.Placeholder(MediaPreview.Placeholder.Kind.VIDEO, UNPREVIEWABLE)
        }
        if (!incognito && isExtractableVideo(url)) return MediaPreview.VideoFrameRequest(url)
        return MediaPreview.Placeholder(MediaPreview.Placeholder.Kind.VIDEO)
    }

    fun isHttp(url: String): Boolean =
        url.startsWith("http://", true) || url.startsWith("https://", true)

    fun isBlob(url: String): Boolean = url.startsWith("blob:", ignoreCase = true)

    /** HLS 播放列表：没有 poster 时无法抽帧。 */
    fun isHls(url: String): Boolean {
        val path = url.substringBefore('#').substringBefore('?').lowercase()
        return path.endsWith(".m3u8") || path.endsWith(".m3u") || ".m3u8" in path
    }

    fun isUnpreviewableVideo(url: String): Boolean = isBlob(url) || isHls(url)

    /** 仅对 http(s) 的 mp4/webm 抽首帧。 */
    fun isExtractableVideo(url: String): Boolean {
        if (!isHttp(url) || isUnpreviewableVideo(url)) return false
        val path = url.substringBefore('#').substringBefore('?').lowercase()
        return path.endsWith(".mp4") || path.endsWith(".webm")
    }

    /**
     * 抽帧结果。真正的 MediaMetadataRetriever 在 Android 层调用；这里只规定超时/取消/失败都落到占位。
     */
    sealed class FrameResult {
        data class BitmapReady(val bytes: ByteArray, val mime: String = "image/jpeg") : FrameResult()
        data class FrameReady(val bitmap: android.graphics.Bitmap) : FrameResult()
        data object TimedOut : FrameResult()
        data object Failed : FrameResult()
        data object Cancelled : FrameResult()
        data object SkippedIncognito : FrameResult()
    }

    fun finalizeFrame(result: FrameResult, videoUrl: String): MediaPreview = when (result) {
        is FrameResult.BitmapReady -> MediaPreview.VideoPoster("data:${result.mime};base64", videoUrl)
        is FrameResult.FrameReady -> MediaPreview.VideoPoster("frame", videoUrl)
        else -> MediaPreview.Placeholder(MediaPreview.Placeholder.Kind.VIDEO)
    }
}

/** 0.3.10：图片加载失败用图片图标，视频/音频失败才用播放图标。 */
object PreviewPlaceholder {
    fun icon(kind: com.seleneling.browser.contextmenu.HitKind, failed: Boolean = true): Int {
        return if (kind == com.seleneling.browser.contextmenu.HitKind.VIDEO ||
            kind == com.seleneling.browser.contextmenu.HitKind.AUDIO
        ) {
            com.seleneling.browser.ui.icons.LyIcons.Play
        } else {
            com.seleneling.browser.ui.icons.LyIcons.Image
        }
    }
}
