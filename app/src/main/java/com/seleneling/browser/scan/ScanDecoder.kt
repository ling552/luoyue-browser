package com.seleneling.browser.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.Result
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.common.StringUtils
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.InvertedLuminanceSource
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** 一处码的解码结果（图片里可能有多个，由界面标出供用户点选）。 */
data class ScanHit(
    val text: String,
    val format: String,
    /** 相对图片宽高的中心点，0–1。 */
    val nx: Float,
    val ny: Float,
)

/**
 * 离线解码：zxing-core，不依赖 Google Play 服务。
 * 支持二维码和常见一维条形码。大图会缩小，并尝试旋转 / 反色。
 */
object ScanDecoder {
    const val MAX_DIMENSION = 1600

    private val formats = listOf(
        BarcodeFormat.QR_CODE,
        BarcodeFormat.DATA_MATRIX,
        BarcodeFormat.AZTEC,
        BarcodeFormat.PDF_417,
        BarcodeFormat.UPC_A,
        BarcodeFormat.UPC_E,
        BarcodeFormat.EAN_13,
        BarcodeFormat.EAN_8,
        BarcodeFormat.CODE_39,
        BarcodeFormat.CODE_93,
        BarcodeFormat.CODE_128,
        BarcodeFormat.ITF,
        BarcodeFormat.CODABAR,
    )

    private val hintsBase: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to formats,
        DecodeHintType.TRY_HARDER to true,
    )

    fun decodeBitmap(bitmap: Bitmap): List<ScanHit> {
        val src = downscale(bitmap)
        val made = mutableListOf<Bitmap>()
        if (src != bitmap) made += src
        return try {
            val seen = linkedSetOf<String>()
            val hits = mutableListOf<ScanHit>()
            for (deg in listOf(0, 90, 180, 270)) {
                val bmp = if (deg == 0) src else rotate(src, deg.toFloat()).also { made += it }
                val source = rgbSource(bmp)
                for (variant in listOf(source, InvertedLuminanceSource(source))) {
                    tryDecode(variant)?.let { r ->
                        if (seen.add(r.text)) {
                            val h0 = hit(r, bmp.width, bmp.height)
                            val (nx, ny) = ScanLayout.mapNormalizedFromRotated(h0.nx, h0.ny, deg)
                            hits += h0.copy(nx = nx, ny = ny)
                        }
                    }
                }
                if (hits.isNotEmpty()) break // 同一内容在旋转后会重复，取第一个成功朝向即可
            }
            if (hits.size <= 1) {
                findMore(src, seen, hits)
            }
            hits
        } finally {
            made.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    fun decodeUri(resolver: android.content.ContentResolver, uri: Uri): List<ScanHit> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val sample = sampleSize(bounds.outWidth, bounds.outHeight, MAX_DIMENSION)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return emptyList()
        return try { decodeBitmap(bmp) } finally { if (!bmp.isRecycled) bmp.recycle() }
    }

    /** 给界面展示用：按屏幕尺寸 inSampleSize 缩小，避免 48MP 原图进内存。 */
    fun decodeDisplayBitmap(resolver: android.content.ContentResolver, uri: Uri, maxWidth: Int, maxHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val sample = displaySampleSize(bounds.outWidth, bounds.outHeight, maxWidth, maxHeight)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    fun displaySampleSize(width: Int, height: Int, maxWidth: Int, maxHeight: Int): Int {
        val maxW = maxWidth.coerceAtLeast(1)
        val maxH = maxHeight.coerceAtLeast(1)
        var s = 1
        var w = width.coerceAtLeast(1)
        var h = height.coerceAtLeast(1)
        while (w / s > maxW || h / s > maxH) s *= 2
        return s.coerceAtLeast(1)
    }

    /** 相机预览 YUV 帧（NV21 / Y 平面）。 */
    fun decodeYuv(y: ByteArray, width: Int, height: Int, rowStride: Int = width): ScanHit? {
        val source = PlanarYUVLuminanceSource(y, rowStride, height, 0, 0, width, height, false)
        return tryDecode(source)?.let { hit(it, width, height) }
    }

    private fun findMore(bmp: Bitmap, seen: MutableSet<String>, hits: MutableList<ScanHit>) {
        // 2x2 切块，捕捉同一张图里空间分开的多个码
        val w = bmp.width
        val h = bmp.height
        if (w < 80 || h < 80) return
        val midX = w / 2
        val midY = h / 2
        val rects = listOf(
            0 to 0, midX / 2 to 0, 0 to midY / 2, midX / 2 to midY / 2,
        )
        val rw = (w * 0.7f).toInt().coerceAtLeast(80)
        val rh = (h * 0.7f).toInt().coerceAtLeast(80)
        for ((x0, y0) in rects) {
            val x = x0.coerceAtMost(w - 40)
            val y = y0.coerceAtMost(h - 40)
            val cw = rw.coerceAtMost(w - x)
            val ch = rh.coerceAtMost(h - y)
            if (cw < 40 || ch < 40) continue
            val piece = Bitmap.createBitmap(bmp, x, y, cw, ch)
            val source = rgbSource(piece)
            tryDecode(source)?.let { r ->
                if (seen.add(r.text)) {
                    val nx = ((r.resultPoints?.firstOrNull()?.x ?: cw / 2f) + x) / w
                    val ny = ((r.resultPoints?.firstOrNull()?.y ?: ch / 2f) + y) / h
                    hits += ScanHit(r.text, r.barcodeFormat.toString(), nx.coerceIn(0f, 1f), ny.coerceIn(0f, 1f))
                }
            }
            if (piece != bmp) piece.recycle()
        }
    }

    private fun tryDecode(source: LuminanceSource): Result? {
        // 只解一次。zxing 对无 ECI 的 GBK 二维码会按 ISO-8859-1 给出乱码且不抛错，
        // 所以只在「zxing 自己也没认出字符集」的字节段上做 UTF-8 / GBK 修正，其余文本一律保留 zxing 的结果。
        val reader = MultiFormatReader().apply { setHints(hintsBase) }
        for (bin in listOf(HybridBinarizer(source), GlobalHistogramBinarizer(source))) {
            try {
                val r = reader.decodeWithState(BinaryBitmap(bin))
                return withDecodedText(r, repairedText(r))
            } catch (_: ReaderException) {
                reader.reset()
            }
        }
        return null
    }

    /**
     * 二维码是否带 ECI：zxing 把 ISO 18004 的符号标识写进 SYMBOLOGY_IDENTIFIER（`]Q` + 修饰符），
     * 修饰符 1 / 3 / 5 = 无 ECI（无 FNC1 / FNC1 第一位 / FNC1 第二位），2 / 4 / 6 = 有 ECI。
     * 带 ECI 时字符集由码本身声明，绝不重新解码。
     */
    internal fun hasEci(result: Result): Boolean {
        val id = result.resultMetadata?.get(ResultMetadataType.SYMBOLOGY_IDENTIFIER) as? String ?: return false
        if (!id.startsWith("]Q") || id.length < 3) return false
        val modifier = id.substring(2).toIntOrNull() ?: return false
        return modifier == 2 || modifier == 4 || modifier == 6
    }

    /**
     * 修正无 ECI 字节段的文本。保持 zxing 的完整文本（数字 / 字母数字 / 汉字模式的段、ECI 文本都不动），
     * 只替换 zxing 没把握的字节段——它在认不出字符集时回落 ISO-8859-1，或把 GBK 字节误当 Shift_JIS 半角片假名：
     * 先严格 UTF-8，再严格 GBK（见 [fixFallbackBytes]），否则保留 zxing 原文。
     * zxing 已识别出 UTF-8、或识别为含平假名 / 片假名的 Shift_JIS 的段不动。
     */
    internal fun repairedText(result: Result): String {
        val original = result.text
        if (hasEci(result)) return original
        val segments = (result.resultMetadata?.get(ResultMetadataType.BYTE_SEGMENTS) as? Iterable<*>)
            ?.filterIsInstance<ByteArray>() ?: return original
        var text = original
        var cursor = 0
        for (seg in segments) {
            if (seg.isEmpty() || seg.all { it >= 0 }) continue // 纯 ASCII 不会解错
            val guessed = StringUtils.guessCharset(seg, hintsBase)
            val zxingText = String(seg, guessed)
            val fixed = fixFallbackBytes(seg, guessed) ?: continue
            if (fixed == zxingText) continue
            val at = text.indexOf(zxingText, cursor)
            if (at < 0) return original // 对不上位置就不冒险改写
            text = text.replaceRange(at, at + zxingText.length, fixed)
            cursor = at + fixed.length
        }
        return text
    }

    /**
     * 对 zxing 没把握的字节段给出修正文本；不该动时返回 null（保留 zxing 原文）。
     * - 严格 UTF-8（无非法序列）→ 采用；
     * - 否则只有 [guessed] 是 ISO-8859-1（zxing 的兜底）/ 平台默认 / Shift_JIS 才考虑 GBK：
     *   所有高位字节必须成对落在 0xA1–0xFE，且多数双字节的首字节落在 0xB0–0xD7（GB2312 一级汉字区，
     *   避免 Latin-1 的 créé / éè / ã 等被当成二级区汉字），严格解码无非法序列，且多数非 ASCII 是汉字；
     *   对 Shift_JIS 猜测还要求 zxing 的结果不含平假名 / 片假名（有就是真日文，不动）。
     */
    internal fun fixFallbackBytes(bytes: ByteArray, guessed: Charset = StandardCharsets.ISO_8859_1): String? {
        strictDecode(bytes, StandardCharsets.UTF_8)?.let { return it }
        val isSjis = guessed == StringUtils.SHIFT_JIS_CHARSET
        val isFallback = guessed == StandardCharsets.ISO_8859_1 || guessed == Charset.defaultCharset()
        if (!isSjis && !isFallback) return null
        if (isSjis && String(bytes, guessed).any { it.code in 0x3040..0x30FF }) return null
        if (!gb2312Level1Majority(bytes)) return null
        val gbk = strictDecode(bytes, Charset.forName("GBK")) ?: return null
        var nonAscii = 0
        var han = 0
        var i = 0
        while (i < gbk.length) {
            val cp = gbk.codePointAt(i)
            i += Character.charCount(cp)
            if (cp < 0x80) continue
            nonAscii++
            if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN) han++
        }
        return if (nonAscii > 0 && han * 2 > nonAscii) gbk else null
    }

    /**
     * 高位字节必须成对落在 GB2312 区（0xA1–0xFE），且多数对的首字节在一级汉字区 0xB0–0xD7。
     * 这样 créé / éè / ã / ñ 这类 Latin-1 双高位字节不会被当成汉字。
     */
    internal fun gb2312Level1Majority(bytes: ByteArray): Boolean {
        var pairs = 0
        var level1 = 0
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            if (b < 0x80) { i++; continue }
            if (b !in 0xA1..0xFE || i + 1 >= bytes.size) return false
            val n = bytes[i + 1].toInt() and 0xFF
            if (n !in 0xA1..0xFE) return false
            pairs++
            if (b in 0xB0..0xD7) level1++
            i += 2
        }
        return pairs > 0 && level1 * 2 > pairs
    }

    private fun strictDecode(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    private fun withDecodedText(result: Result, text: String): Result {
        if (text == result.text) return result
        val copy = Result(text, result.rawBytes, result.resultPoints, result.barcodeFormat, result.timestamp)
        result.resultMetadata?.forEach { (k, v) -> copy.putMetadata(k, v) }
        return copy
    }

    private fun hit(r: Result, w: Int, h: Int): ScanHit {
        val pts = r.resultPoints
        val x = pts?.mapNotNull { it?.x }?.average()?.toFloat() ?: (w / 2f)
        val y = pts?.mapNotNull { it?.y }?.average()?.toFloat() ?: (h / 2f)
        return ScanHit(r.text, r.barcodeFormat.toString(), (x / w).coerceIn(0f, 1f), (y / h).coerceIn(0f, 1f))
    }

    private fun rgbSource(bmp: Bitmap): RGBLuminanceSource {
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        return RGBLuminanceSource(w, h, pixels)
    }

    private fun downscale(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val max = maxOf(w, h)
        if (max <= MAX_DIMENSION) return bitmap
        val scale = MAX_DIMENSION / max.toFloat()
        return Bitmap.createScaledBitmap(bitmap, (w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), true)
    }

    private fun rotate(bitmap: Bitmap, degrees: Float): Bitmap {
        if (degrees == 0f) return bitmap
        val m = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
    }

    private fun sampleSize(w: Int, h: Int, max: Int): Int {
        var s = 1
        var mw = maxOf(w, h)
        while (mw / 2 >= max) { s *= 2; mw /= 2 }
        return s.coerceAtLeast(1)
    }
}
