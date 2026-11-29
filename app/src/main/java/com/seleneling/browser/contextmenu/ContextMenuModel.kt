package com.seleneling.browser.contextmenu

/**
 * 0.3.4 长按菜单：分组与文案（纯逻辑，图标在 UI 层对照 [icon]）。
 * 设计稿 37 / 37b / 37c：行高 44dp，文字在左、蓝色图标在右，分组间距 8dp。
 */
enum class MenuAction(val label: String, val icon: String) {
    OPEN_NEW_TAB("在新标签页打开", "new_tab"),
    OPEN_BACKGROUND("在后台标签页打开", "background"),
    OPEN_INCOGNITO("在隐身窗口打开", "incognito"),
    COPY_LINK("复制链接", "link"),
    COPY_LINK_TEXT("复制链接文字", "notes"),
    SHARE_LINK("分享链接", "share"),
    ADD_BOOKMARK("添加到书签", "star"),
    DOWNLOAD_LINK("下载链接内容", "download"),
    SAVE_IMAGE("保存图片", "download"),
    COPY_IMAGE("复制图片", "copy"),
    SHARE_IMAGE("分享图片", "share"),
    VIEW_IMAGE("在新标签页查看图片", "new_tab"),
    COPY_IMAGE_URL("复制图片地址", "link"),
    SEARCH_IMAGE("用搜索引擎搜图", "image_search"),
    OPEN_LINK_FROM_IMAGE("在新标签页打开链接", "new_tab"),
    SAVE_VIDEO("保存视频", "download"),
    PIP("画中画播放", "pip"),
    PLAY_NEW_TAB("在新标签页播放", "new_tab"),
    COPY_MEDIA_URL("复制视频地址", "link"),
    SHARE_MEDIA("分享视频", "share"),
    PLAYBACK_SPEED("播放速度", "text_size"),
    SAVE_AUDIO("保存音频", "download"),
    PLAY_AUDIO_NEW_TAB("在新标签页播放", "new_tab"),
    COPY_AUDIO_URL("复制音频地址", "link"),
    SHARE_AUDIO("分享音频", "share"),
    CALL("拨打电话", "call"),
    EMAIL("写邮件", "mail"),
    OPEN_MAP("在地图中打开", "place"),
    SMS("发送短信", "sms"),
    COPY_SPECIAL("复制", "copy"),
}

data class MenuItem(
    val action: MenuAction,
    val enabled: Boolean = true,
    /** 不可用时的一行原因（如「暂不支持保存」）。 */
    val reason: String? = null,
    /** 行尾灰色小字（如播放速度「1.0×」）。 */
    val trailing: String? = null,
    val label: String = action.label,
) {
    val title: String get() = label
}

data class ContextMenuModel(
    val hit: PageHit,
    val groups: List<List<MenuItem>>,
)

object ContextMenus {
    const val STREAM_SAVE_REASON = "流媒体暂不支持保存"
    const val PIP_UNAVAILABLE_REASON = "当前页面不支持画中画"
    val PLAYBACK_RATES = listOf(0.5, 1.0, 1.25, 1.5, 2.0)

    const val BACKGROUND_HINT = "已在后台打开 · 查看"

    fun build(
        hit: PageHit,
        incognito: Boolean = false,
        imageSearchAvailable: Boolean = false,
        pipAvailable: Boolean = true,
        playbackRate: Double? = 1.0,
    ): ContextMenuModel {
        val groups = when (hit.kind) {
            HitKind.LINK -> linkGroups(hit, incognito)
            HitKind.IMAGE -> imageGroups(hit, imageSearchAvailable)
            HitKind.IMAGE_LINK -> imageGroups(hit, imageSearchAvailable) + imageLinkTail(hit)
            HitKind.VIDEO -> videoGroups(hit, pipAvailable, playbackRate)
            HitKind.AUDIO -> audioGroups(hit)
            HitKind.PHONE -> listOf(listOf(item(MenuAction.CALL), item(MenuAction.COPY_SPECIAL)))
            HitKind.EMAIL -> listOf(listOf(item(MenuAction.EMAIL), item(MenuAction.COPY_SPECIAL)))
            HitKind.GEO -> listOf(listOf(item(MenuAction.OPEN_MAP), item(MenuAction.COPY_SPECIAL)))
            HitKind.SMS -> listOf(listOf(item(MenuAction.SMS), item(MenuAction.COPY_SPECIAL)))
            HitKind.NONE -> emptyList()
        }
        return ContextMenuModel(hit, groups.filter { it.isNotEmpty() })
    }

    fun actionsOf(model: ContextMenuModel): List<MenuAction> = model.groups.flatten().map { it.action }

    fun item(model: ContextMenuModel, action: MenuAction): MenuItem? = model.groups.flatten().find { it.action == action }

    private fun item(action: MenuAction, enabled: Boolean = true, reason: String? = null, trailing: String? = null) =
        MenuItem(action, enabled, reason, trailing)

    private fun linkGroups(hit: PageHit, incognito: Boolean): List<List<MenuItem>> = listOf(
        listOfNotNull(
            item(MenuAction.OPEN_NEW_TAB).takeIf { SafeUrls.canOpenInTab(hit.linkUrl) },
            item(MenuAction.OPEN_BACKGROUND).takeIf { SafeUrls.canOpenInTab(hit.linkUrl) },
            item(MenuAction.OPEN_INCOGNITO).takeIf { !incognito && SafeUrls.canOpenInTab(hit.linkUrl) },
        ),
        listOfNotNull(
            item(MenuAction.COPY_LINK),
            item(MenuAction.COPY_LINK_TEXT).takeIf { !hit.linkText.isNullOrBlank() },
            item(MenuAction.SHARE_LINK),
        ),
        listOfNotNull(
            item(MenuAction.ADD_BOOKMARK).takeIf { SafeUrls.canOpenInTab(hit.linkUrl) },
            item(MenuAction.DOWNLOAD_LINK).takeIf { SafeUrls.canDownload(hit.linkUrl) },
        ),
    )

    private fun imageGroups(hit: PageHit, imageSearchAvailable: Boolean): List<List<MenuItem>> {
        val save = when (val s = PageHits.saveability(hit.imageUrl)) {
            MediaSaveability.SAVABLE, MediaSaveability.NO_URL -> item(MenuAction.SAVE_IMAGE, enabled = s == MediaSaveability.SAVABLE, reason = if (s == MediaSaveability.NO_URL) STREAM_SAVE_REASON else null)
            MediaSaveability.STREAM -> item(MenuAction.SAVE_IMAGE, enabled = false, reason = STREAM_SAVE_REASON)
        }
        return listOf(
            listOf(save, item(MenuAction.COPY_IMAGE), item(MenuAction.SHARE_IMAGE)),
            listOfNotNull(
                item(MenuAction.VIEW_IMAGE).takeIf { SafeUrls.canViewImage(hit.imageUrl) },
                item(MenuAction.COPY_IMAGE_URL).takeIf { PageHits.canCopyAddress(hit.imageUrl) },
                item(MenuAction.SEARCH_IMAGE).takeIf { imageSearchAvailable && PageHits.canCopyAddress(hit.imageUrl) },
            ),
        )
    }

    private fun imageLinkTail(hit: PageHit): List<List<MenuItem>> = listOf(
        listOfNotNull(
            item(MenuAction.OPEN_LINK_FROM_IMAGE).takeIf { SafeUrls.canOpenInTab(hit.linkUrl) },
            item(MenuAction.COPY_LINK),
        ),
    )

    private fun videoGroups(hit: PageHit, pipAvailable: Boolean, playbackRate: Double?): List<List<MenuItem>> {
        val save = when (PageHits.saveability(hit.mediaUrl)) {
            MediaSaveability.SAVABLE -> item(MenuAction.SAVE_VIDEO)
            MediaSaveability.STREAM, MediaSaveability.NO_URL -> item(MenuAction.SAVE_VIDEO, enabled = false, reason = STREAM_SAVE_REASON)
        }
        val rate = playbackRate ?: 1.0
        val rateLabel = formatRate(rate)
        return listOf(
            listOfNotNull(
                save,
                item(MenuAction.PIP, enabled = pipAvailable, reason = if (pipAvailable) null else PIP_UNAVAILABLE_REASON),
                item(MenuAction.PLAY_NEW_TAB).takeIf { SafeUrls.canOpenInTab(hit.mediaUrl ?: hit.pageUrl) },
            ),
            listOfNotNull(
                item(MenuAction.COPY_MEDIA_URL).takeIf { PageHits.canCopyAddress(hit.mediaUrl) },
                item(MenuAction.SHARE_MEDIA),
            ),
            listOf(item(MenuAction.PLAYBACK_SPEED, trailing = rateLabel)),
        )
    }

    private fun audioGroups(hit: PageHit): List<List<MenuItem>> {
        val save = when (PageHits.saveability(hit.mediaUrl)) {
            MediaSaveability.SAVABLE -> item(MenuAction.SAVE_AUDIO)
            else -> item(MenuAction.SAVE_AUDIO, enabled = false, reason = STREAM_SAVE_REASON)
        }
        return listOf(
            listOfNotNull(save, item(MenuAction.PLAY_AUDIO_NEW_TAB).takeIf { SafeUrls.canOpenInTab(hit.mediaUrl ?: hit.pageUrl) }),
            listOfNotNull(
                item(MenuAction.COPY_AUDIO_URL).takeIf { PageHits.canCopyAddress(hit.mediaUrl) },
                item(MenuAction.SHARE_AUDIO),
            ),
        )
    }

    fun formatRate(rate: Double): String {
        val v = PLAYBACK_RATES.minBy { kotlin.math.abs(it - rate) }
        return if (v == v.toInt().toDouble()) "${v.toInt()}.0×" else "${v}×"
    }

    fun previewFileLine(hit: PageHit, sizeBytes: Long? = null): String? {
        val sizeLabel = sizeBytes?.takeIf { it > 0 }?.let { com.seleneling.browser.preview.PreviewDecoder.formatBytes(it) }
        return when (hit.kind) {
            HitKind.IMAGE, HitKind.IMAGE_LINK -> {
                val name = filenameLabel(hit.displayTitle, hit.imageUrl)
                val size = listOfNotNull(
                    dimensions(hit.imageWidth, hit.imageHeight),
                    sizeLabel,
                ).joinToString(" · ")
                if (size.isBlank()) name else "$name · $size"
            }
            HitKind.VIDEO, HitKind.AUDIO -> {
                val name = filenameLabel(hit.displayTitle, hit.mediaUrl)
                val bits = listOfNotNull(
                    formatDuration(hit.durationSec),
                    dimensions(hit.mediaWidth, hit.mediaHeight)?.let { if (hit.mediaHeight != null && hit.mediaHeight >= 720) "${hit.mediaHeight}p" else it },
                )
                if (bits.isEmpty()) name else (name + " · " + bits.joinToString(" · ")).trim(' ', '·')
            }
            else -> null
        }
    }

    private fun filenameLabel(title: String, url: String?): String {
        val t = title.trim()
        if (t.contains('.') && !t.contains(' ') || t.contains('.')) {
            // 优先用「发布会回放.mp4」这类标题，而不是 URL 里的 keynote.mp4
            if ('.' in t.substringAfterLast('/')) return t.substringAfterLast('/')
        }
        return PageHits.fileNameOf(url) ?: t.ifBlank { url.orEmpty() }
    }

    private fun dimensions(w: Int?, h: Int?): String? =
        if (w != null && h != null && w > 0 && h > 0) "${w}×${h}" else null

    fun formatDuration(sec: Double?): String? {
        if (sec == null || sec <= 0) return null
        val s = sec.toInt()
        val m = s / 60
        val r = s % 60
        return "%d:%02d".format(m, r)
    }
}

/** 触点 JS：从 elementFromPoint 沿祖先收集链接 / 图 / 音视频。 */
object HitSniffer {
    const val SOURCE = """
(function(x,y){
  function abs(u){ if(!u) return null; try { return new URL(u, document.baseURI).href; } catch(e){ return u; } }
  function srcOf(v){
    if(!v) return null;
    var s = v.currentSrc || v.src || "";
    if(!s){ var q=v.querySelector && v.querySelector("source"); if(q) s=q.src||q.getAttribute("src")||""; }
    return abs(s);
  }
  var el=document.elementFromPoint(x,y);
  var out={link:null,linkText:null,image:null,imageAlt:null,imageWidth:0,imageHeight:0,imageFileName:null,
           video:null,audio:null,poster:null,mediaTitle:null,durationSec:0,mediaWidth:0,mediaHeight:0};
  while(el){
    var tag=(el.tagName||"").toUpperCase();
    if(!out.link && tag==="A" && el.href && el.href.indexOf("javascript:")!==0){
      out.link=el.href;
      out.linkText=((el.innerText||el.getAttribute("title")||"").trim()).slice(0,200);
    }
    if(!out.image && tag==="IMG"){
      out.image=abs(el.currentSrc||el.src);
      out.imageAlt=el.alt||"";
      out.imageWidth=el.naturalWidth||el.width||0;
      out.imageHeight=el.naturalHeight||el.height||0;
      try{ out.imageFileName=new URL(out.image).pathname.split("/").pop(); }catch(e){}
    }
    if(!out.image && el.style && el.style.backgroundImage && el.style.backgroundImage.indexOf("url(")===0){
      var m=el.style.backgroundImage.match(/url\(["']?(.+?)["']?\)/);
      if(m) out.image=abs(m[1]);
    }
    var media=null;
    if(tag==="VIDEO") media=el;
    else if(tag==="SOURCE" && el.parentElement && el.parentElement.tagName==="VIDEO") media=el.parentElement;
    if(media && !out.video){
      out.video=srcOf(media);
      out.poster=abs(media.poster||"");
      out.mediaTitle=media.getAttribute("title")||media.getAttribute("aria-label")||"";
      out.durationSec=isFinite(media.duration)?media.duration:0;
      out.mediaWidth=media.videoWidth||0;
      out.mediaHeight=media.videoHeight||0;
    }
    var audio=null;
    if(tag==="AUDIO") audio=el;
    else if(tag==="SOURCE" && el.parentElement && el.parentElement.tagName==="AUDIO") audio=el.parentElement;
    if(audio && !out.audio){ out.audio=srcOf(audio); out.mediaTitle=out.mediaTitle||audio.getAttribute("title")||""; out.durationSec=out.durationSec||(isFinite(audio.duration)?audio.duration:0); }
    el=el.parentElement;
  }
  return JSON.stringify(out);
})
"""
}
