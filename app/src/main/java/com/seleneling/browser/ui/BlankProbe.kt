package com.seleneling.browser.ui

/**
 * 0.3.22：真正的空白探针——判断页面是不是白页 / 空壳。
 *
 * 根因：0.3.21 的 visualMissed 自愈只是「再申请一次 postVisualStateCallback 并等 1 秒」，
 * 回调来了就当内容已画好。但白页 / 空壳页照样能产出帧、照样触发回调（白色本身就是合法的
 * 视觉状态），探针分不清「有内容」和「白页」。这里改成用 JS 直接查页面内容是否存在。
 *
 * 判定取多个信号的「或」（防误判）：
 * - 可见文本：body 的 innerText 去空白后长度 ≥ [MIN_TEXT_LEN]（SPA 的 skeleton / loading
 *   文案通常很短，低于阈值仍算空白；给 SPA 留宽限，调用方揭开后 1.5 秒左右再探）。
 * - 滚动高度：scrollHeight 超过视口高度（有可滚动的内容）。
 * - 已加载的图片 / canvas / video 任一存在（canvas / WebGL 全屏应用 body 文本为空但有画面；
 *   图片懒加载时首屏图片未到，但文字信号通常已在）。
 * - 内容高度：documentElement.scrollHeight > 视口高度时也算有内容（与 scrollHeight 信号重叠，
 *   单独保留是为页面未布局完成时 contentHeight 仍可能为 0 的情况留一条路——只在它
 *   确实大于视口时才采信，等于 0 时不采信）。
 *
 * JS 返回逗号分隔的数字串 "文本长度,滚动高度,视口高度,已加载图片数,canvas 数,video 数"；
 * evaluateJavascript 的返回值包在引号里、带转义，[parse] 负责剥掉这层包装。
 * [isBlank] 是纯函数，可单测；evaluateJavascript 本身在 Robolectric 下测不到。
 */
object BlankProbe {
    /** 可见文本达到这个长度即算有内容（低于它可能是 skeleton / loading 文案）。 */
    const val MIN_TEXT_LEN = 30

    /**
     * 探针 JS。只读 DOM，不改页面；图片只数 complete 且 naturalWidth > 0 的（已加载出来的），
     * 懒加载未到的图不算，避免「图没到就判空白」反过来误判成有内容。
     */
    const val PROBE_JS = """(function(){
  var b=document.body;
  if(!b) return '0,0,0,0,0,0';
  var t=(b.innerText||'').replace(/\s+/g,' ').trim().length;
  var sh=Math.max(b.scrollHeight||0,document.documentElement.scrollHeight||0);
  var vh=window.innerHeight||0;
  var imgs=0;
  var list=document.images||[];
  for(var i=0;i<list.length;i++){if(list[i].complete&&list[i].naturalWidth>0)imgs++;}
  var cv=document.querySelectorAll('canvas').length;
  var vd=document.querySelectorAll('video').length;
  return t+','+sh+','+vh+','+imgs+','+cv+','+vd;
})()"""

    data class Signals(
        val textLength: Int,
        val scrollHeight: Int,
        val viewportHeight: Int,
        val loadedImages: Int,
        val canvasCount: Int,
        val videoCount: Int,
    )

    /** 解析 evaluateJavascript 的返回值；格式不对 / 拿不到时返回 null（调用方按「未知」处理，别重载）。 */
    fun parse(raw: String?): Signals? {
        if (raw.isNullOrBlank()) return null
        val stripped = raw.trim().trim('"').replace("\\\"", "\"").replace("\\\\", "\\")
        val parts = stripped.split(",")
        if (parts.size != 6) return null
        val nums = parts.map { it.trim().toIntOrNull() ?: return null }
        return Signals(nums[0], nums[1], nums[2], nums[3], nums[4], nums[5])
    }

    /** 多个信号取「或」：任一信号证明有内容即不算空白。 */
    fun isBlank(s: Signals): Boolean {
        if (s.textLength >= MIN_TEXT_LEN) return false
        if (s.viewportHeight > 0 && s.scrollHeight > s.viewportHeight) return false
        if (s.loadedImages > 0) return false
        if (s.canvasCount > 0) return false
        if (s.videoCount > 0) return false
        return true
    }
}
