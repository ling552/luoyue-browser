package com.seleneling.browser

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.common.BitMatrix
import com.seleneling.browser.scan.ScanAction
import com.seleneling.browser.scan.ScanClassifier
import com.seleneling.browser.scan.ScanDecoder
import com.seleneling.browser.scan.ScanLayout
import com.seleneling.browser.scan.ScanKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Scan038Test {
    @Test fun classifierNeverAutoOpensAndSplitsActions() {
        val url = ScanClassifier.classify("https://seleneling.app/download")
        assertEquals(ScanKind.URL, url.kind)
        assertEquals(ScanClassifier.TITLE_URL, url.title)
        assertEquals("seleneling.app/download", url.display)
        assertEquals(listOf(ScanAction.COPY, ScanAction.OPEN), url.actions)
        assertEquals("https://seleneling.app/download", url.openUrl)

        val http = ScanClassifier.classify("http://example.com/a")
        assertTrue(http.actions.contains(ScanAction.OPEN))

        val text = ScanClassifier.classify("落月浏览器")
        assertEquals(ScanKind.TEXT, text.kind)
        assertEquals(listOf(ScanAction.COPY, ScanAction.SEARCH), text.actions)
        assertEquals("落月浏览器", text.searchQuery)

        for (raw in listOf("javascript:alert(1)", "intent://scan/#Intent;end", "file:///sdcard/a.png", "content://media/1")) {
            val v = ScanClassifier.classify(raw)
            assertEquals(raw, v.copyText)
            assertEquals(listOf(ScanAction.COPY), v.actions)
            assertEquals(ScanKind.OTHER, v.kind)
            assertNullOpen(v)
        }

        val wifi = ScanClassifier.classify("WIFI:S:LuoYue;T:WPA;P:secret42;;")
        assertEquals(ScanKind.WIFI, wifi.kind)
        assertEquals(listOf(ScanAction.COPY), wifi.actions)
        assertEquals("secret42", wifi.copyText)
        assertTrue(wifi.display.contains("LuoYue"))
        assertEquals(ScanClassifier.COPY_PASSWORD, ScanClassifier.actionLabel(ScanAction.COPY, ScanKind.WIFI))
    }

    private fun assertNullOpen(v: com.seleneling.browser.scan.ScanVerdict) {
        org.junit.Assert.assertNull(v.openUrl)
        org.junit.Assert.assertFalse(v.actions.contains(ScanAction.OPEN))
    }

    @Test fun decodesGeneratedQrAndInvertedAndReportsContent() {
        val bmp = qr("https://example.com/app", size = 256)
        val hits = ScanDecoder.decodeBitmap(bmp)
        assertTrue("应解码出二维码", hits.isNotEmpty())
        assertEquals("https://example.com/app", hits.first().text)
        val inv = invert(bmp)
        val invertedHits = ScanDecoder.decodeBitmap(inv)
        assertTrue(invertedHits.any { it.text == "https://example.com/app" })
    }

    @Test fun decodesPlainTextQr() {
        val hits = ScanDecoder.decodeBitmap(qr("hello 落月", size = 256))
        assertEquals("hello 落月", hits.first().text)
        assertEquals(ScanKind.TEXT, ScanClassifier.classify(hits.first().text).kind)
    }

    private fun qr(text: String, size: Int): Bitmap {
        val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "UTF-8")
        val matrix: BitMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        for (x in 0 until size) for (y in 0 until size) {
            bmp.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
        }
        return bmp
    }

    private fun invert(src: Bitmap): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        for (x in 0 until out.width) for (y in 0 until out.height) {
            val c = src.getPixel(x, y)
            out.setPixel(x, y, Color.argb(Color.alpha(c), 255 - Color.red(c), 255 - Color.green(c), 255 - Color.blue(c)))
        }
        return out
    }

    @Test fun urlWithWhitespaceIsTextNotOpen() {
        val v = ScanClassifier.classify("https://bank.com\n.evil.com")
        assertEquals(ScanKind.TEXT, v.kind)
        assertFalse(v.actions.contains(ScanAction.OPEN))
        org.junit.Assert.assertNull(v.openUrl)
        assertTrue(v.actions.contains(ScanAction.SEARCH))
        val ok = ScanClassifier.classify("https://bank.com/ok")
        assertEquals(ScanKind.URL, ok.kind)
        assertTrue(ok.actions.contains(ScanAction.OPEN))
        val invisibles = listOf('\u200B', '\u200C', '\u200D', '\u2060', '\uFEFF', '\u202A', '\u202E', '\u2066',
            '\u00A0', '\u00AD', '\u3000', '\u2028', '\u2029', '\u0000', '\u0001', '\u001F', '\u007F', '\u0085', '\u009F')
        for (ch in invisibles) {
            val z = ScanClassifier.classify("https://bank.com/ok${ch}x")
            assertEquals("disqualify U+" + ch.code.toString(16), ScanKind.TEXT, z.kind)
            assertFalse(z.actions.contains(ScanAction.OPEN))
        }
    }

    @Test fun schemeOfRejectsChineseLabelAndLocalhostPort() {
        assertNull(ScanClassifier.schemeOf("姓名:张三"))
        assertEquals(ScanKind.TEXT, ScanClassifier.classify("姓名:张三").kind)
        assertNull(ScanClassifier.schemeOf("localhost:3000"))
        assertEquals(ScanKind.TEXT, ScanClassifier.classify("localhost:3000").kind)
        assertEquals("https", ScanClassifier.schemeOf("https://example.com"))
        assertEquals("javascript", ScanClassifier.schemeOf("javascript:alert(1)"))
    }

    @Test fun displaySampleSizeShrinksHugeBitmapsToScreen() {
        assertEquals(1, ScanDecoder.displaySampleSize(800, 600, 1080, 2400))
        val s = ScanDecoder.displaySampleSize(8000, 6000, 1080, 2400)
        assertTrue(s >= 4)
        assertTrue(8000 / s <= 1080 || 6000 / s <= 2400)
        assertTrue(8000 / s <= 1080 * 2) // power-of-two may slightly exceed one side until next step
    }

    @Test fun fitLetterboxMapsMarkersIntoImageRect() {
        // 盒 200x100，图 100x100 → 居中左右各留 50
        val fitted = ScanLayout.fit(200f, 100f, 100, 100)
        assertEquals(50f, fitted.left, 0.01f)
        assertEquals(0f, fitted.top, 0.01f)
        assertEquals(100f, fitted.width, 0.01f)
        val (x, y) = ScanLayout.markerCenter(fitted, 0.5f, 0.5f)
        assertEquals(100f, x, 0.01f)
        assertEquals(50f, y, 0.01f)
        // 若忽略信箱，会把中心算到 100,50 以外（满盒 0.5*200=100 碰巧 x 相同，用角落验证）
        val (x0, y0) = ScanLayout.markerCenter(fitted, 0f, 0f)
        assertEquals(50f, x0, 0.01f)
        assertEquals(0f, y0, 0.01f)
    }

    @Test fun decodesGbkQrWithoutForcedUtf8() {
        val text = "落月浏览器"
        val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "GBK")
        val matrix: BitMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 256, 256, hints)
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        for (x in 0 until 256) for (y in 0 until 256) {
            bmp.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
        }
        val hits = ScanDecoder.decodeBitmap(bmp)
        assertTrue(hits.isNotEmpty())
        assertEquals(text, hits.first().text)
    }

    @Test fun decodesGbkQrWithoutEciFromRawBytes() {
        val text = "落月浏览器"
        val gbk = text.toByteArray(charset("GBK"))
        // 不设 CHARACTER_SET，按 ISO-8859-1 写入同样的字节，二维码不含 GBK ECI。
        val latin1 = String(gbk, Charsets.ISO_8859_1)
        val hints = mapOf(EncodeHintType.MARGIN to 1)
        val matrix: BitMatrix = QRCodeWriter().encode(latin1, BarcodeFormat.QR_CODE, 256, 256, hints)
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        for (x in 0 until 256) for (y in 0 until 256) {
            bmp.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
        }
        val hits = ScanDecoder.decodeBitmap(bmp)
        assertTrue(hits.isNotEmpty())
        assertEquals(text, hits.first().text)
    }

    @Test fun mapNormalizedFromRotatedBackToOriginal() {
        // 原图左上 (0,0) 顺时针 90° 后到右上 (1,0)；逆变换应回到 (0,0)
        val (x90, y90) = ScanLayout.mapNormalizedFromRotated(1f, 0f, 90)
        assertEquals(0f, x90, 0.001f)
        assertEquals(0f, y90, 0.001f)
        val (x180, y180) = ScanLayout.mapNormalizedFromRotated(1f, 1f, 180)
        assertEquals(0f, x180, 0.001f)
        assertEquals(0f, y180, 0.001f)
        val (x270, y270) = ScanLayout.mapNormalizedFromRotated(0f, 1f, 270)
        assertEquals(0f, x270, 0.001f)
        assertEquals(0f, y270, 0.001f)
        val (x0, y0) = ScanLayout.mapNormalizedFromRotated(0.25f, 0.75f, 0)
        assertEquals(0.25f, x0, 0.001f)
        assertEquals(0.75f, y0, 0.001f)
    }

    @Test fun decodeMapsMarkerToOriginalWhenRotationNeeded() {
        // 可读二维码在左上；整图顺时针转 90° 后码在右上。解码会在再转 270° 时成功，坐标必须映回右上。
        val qr = qr("marker-rot", 120)
        val canvas = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        canvas.eraseColor(Color.WHITE)
        for (x in 0 until qr.width) for (y in 0 until qr.height) {
            canvas.setPixel(x, y, qr.getPixel(x, y))
        }
        // Robolectric 的 Matrix.createBitmap 不填充像素，按与解码相同的顺时针 90° 公式手写旋转。
        val rotated = Bitmap.createBitmap(canvas.height, canvas.width, Bitmap.Config.ARGB_8888)
        for (x in 0 until canvas.width) for (y in 0 until canvas.height) {
            rotated.setPixel(canvas.height - 1 - y, x, canvas.getPixel(x, y))
        }
        val hits = ScanDecoder.decodeBitmap(rotated)
        assertTrue(hits.isNotEmpty())
        assertEquals("marker-rot", hits.first().text)
        assertTrue("nx=${hits.first().nx}", hits.first().nx > 0.5f)
        assertTrue("ny=${hits.first().ny}", hits.first().ny < 0.5f)
    }

    // ---------- 真实二维码回归：zxing 编码器生成，经 ScanDecoder.decodeBitmap 解码 ----------

    private fun qrOf(content: String, size: Int = 420, vararg hints: Pair<EncodeHintType, Any>): Bitmap {
        val map = HashMap<EncodeHintType, Any>()
        map[EncodeHintType.MARGIN] = 2
        hints.forEach { (k, v) -> map[k] = v }
        val matrix: BitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, map)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        for (x in 0 until size) for (y in 0 until size) bmp.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
        return bmp
    }

    /** 无 ECI：把字节按 ISO-8859-1 原样写进字节模式（不带 CHARACTER_SET 提示就不会写 ECI）。 */
    private fun raw(bytes: ByteArray) = String(bytes, Charsets.ISO_8859_1)
    private fun noEci(text: String, cs: String) = raw(text.toByteArray(charset(cs)))
    private val compact = EncodeHintType.QR_COMPACT to true
    private fun eci(cs: String) = EncodeHintType.CHARACTER_SET to cs

    private fun assertDecodes(expected: String, bmp: Bitmap, label: String) {
        val hits = ScanDecoder.decodeBitmap(bmp)
        assertTrue("$label: 没解出来", hits.isNotEmpty())
        assertEquals(label, expected, hits.first().text)
    }

    @Test fun regressionMixedNumericAndByteSegmentsKeepFullText() {
        val urlText = "https://example.com/item/12345678901234 你好"
        assertDecodes(urlText, qrOf(urlText, 420, eci("UTF-8"), compact), "URL 长数字 + 汉字 (ECI UTF-8)")
        assertDecodes(urlText, qrOf(noEci(urlText, "UTF-8"), 420, compact), "URL 长数字 + 汉字 (无 ECI UTF-8 字节)")
        val num = "123456789012你好"
        assertDecodes(num, qrOf(num, 420, eci("UTF-8"), compact), "数字 + 汉字 (ECI)")
        assertDecodes(num, qrOf(noEci(num, "UTF-8"), 420, compact), "数字 + 汉字 (无 ECI UTF-8)")
        assertDecodes(num, qrOf(noEci(num, "GBK"), 420, compact), "数字 + 汉字 (无 ECI GBK)")
        val order = "ORDER-NO 12345你好98765"
        assertDecodes(order, qrOf(order, 420, eci("UTF-8"), compact), "字母数字 + 字节 + 数字 (ECI)")
        assertDecodes(order, qrOf(noEci(order, "UTF-8"), 420, compact), "字母数字 + 字节 + 数字 (无 ECI UTF-8)")
        assertDecodes(order, qrOf(noEci(order, "GBK"), 420, compact), "字母数字 + 字节 + 数字 (无 ECI GBK)")
    }

    @Test fun regressionLatin1WithAndWithoutEciIsUntouched() {
        val s = "Müller café"
        assertDecodes(s, qrOf(s, 420, eci("ISO-8859-1")), "Latin-1 带 ECI")
        assertDecodes(s, qrOf(noEci(s, "ISO-8859-1"), 420), "Latin-1 无 ECI")
        val mixed = "ORDER 12345 Müller 98765"
        assertDecodes(mixed, qrOf(noEci(mixed, "ISO-8859-1"), 420, compact), "Latin-1 混合模式无 ECI")
    }

    @Test fun regressionShiftJisAndKanjiModeAreNotMangled() {
        val jp = "こんにちは"
        assertDecodes(jp, qrOf(noEci(jp, "Shift_JIS"), 420), "Shift_JIS 无 ECI")
        assertDecodes(jp, qrOf(jp, 420, eci("Shift_JIS")), "Shift_JIS 带 ECI")
        val kanji = "漢字テスト"
        assertDecodes(kanji, qrOf(kanji, 420, eci("Shift_JIS")), "汉字模式 Kanji")
    }

    @Test fun regressionGbkAndUtf8ChineseAndPlainContent() {
        val zh = "落月浏览器"
        assertDecodes(zh, qrOf(noEci(zh, "GBK"), 420), "GBK 无 ECI")
        assertDecodes(zh, qrOf(zh, 420, eci("GBK")), "GBK 带 ECI")
        assertDecodes(zh, qrOf(noEci(zh, "UTF-8"), 420), "UTF-8 无 ECI")
        assertDecodes(zh, qrOf(zh, 420, eci("UTF-8")), "UTF-8 带 ECI")
        val zh2 = "你好，世界"
        assertDecodes(zh2, qrOf(noEci(zh2, "GBK"), 420), "GBK 无 ECI（标点）")
        assertDecodes("https://example.com/a?b=1", qrOf("https://example.com/a?b=1", 420), "纯 ASCII")
        assertDecodes("0123456789012345", qrOf("0123456789012345", 420), "纯数字")
        assertDecodes("HELLO WORLD 123", qrOf("HELLO WORLD 123", 420), "字母数字模式")
    }

    @Test fun fixFallbackBytesOnlyAdoptsHanGbk() {
        assertEquals("落月", ScanDecoder.fixFallbackBytes("落月".toByteArray(Charsets.UTF_8)))
        assertEquals("落月浏览器", ScanDecoder.fixFallbackBytes("落月浏览器".toByteArray(charset("GBK"))))
        // Latin-1 文本：UTF-8 严格解码失败、GBK 不是合法汉字 → 保留 zxing 原文
        assertNull(ScanDecoder.fixFallbackBytes("Müller café".toByteArray(Charsets.ISO_8859_1)))
        assertNull(ScanDecoder.fixFallbackBytes("café".toByteArray(Charsets.ISO_8859_1)))
        assertNull(ScanDecoder.fixFallbackBytes(" Müller ".toByteArray(Charsets.ISO_8859_1)))
        // zxing 把 GBK 字节猜成 Shift_JIS 半角片假名时，仍应修成汉字
        val sjis = com.google.zxing.common.StringUtils.SHIFT_JIS_CHARSET
        assertEquals("你好", ScanDecoder.fixFallbackBytes("你好".toByteArray(charset("GBK")), sjis))
        // 真正的 Shift_JIS 日文（含平假名）不动
        assertNull(ScanDecoder.fixFallbackBytes("こんにちは".toByteArray(charset("Shift_JIS")), sjis))
    }

    @Test fun latin1NoEciIsNotMisfixedToHan() {
        // zxing 默认 Latin-1、无 ECI。这些字符串的双高位字节若按旧规则会变成汉字。
        for (s in listOf("créé", "éè", "informação", "ñó")) {
            assertDecodes(s, qrOf(noEci(s, "ISO-8859-1"), 420), "Latin-1 无 ECI: $s")
            assertNull("fixFallback $s", ScanDecoder.fixFallbackBytes(s.toByteArray(Charsets.ISO_8859_1)))
        }
        assertFalse(ScanDecoder.gb2312Level1Majority("créé".toByteArray(Charsets.ISO_8859_1)))
        assertFalse(ScanDecoder.gb2312Level1Majority("éè".toByteArray(Charsets.ISO_8859_1)))
        assertFalse(ScanDecoder.gb2312Level1Majority("informação".toByteArray(Charsets.ISO_8859_1)))
        assertFalse(ScanDecoder.gb2312Level1Majority("ñó".toByteArray(Charsets.ISO_8859_1)))
        // 现有 GBK 用例仍是一级汉字占多数
        assertTrue(ScanDecoder.gb2312Level1Majority("落月浏览器".toByteArray(charset("GBK"))))
        assertTrue(ScanDecoder.gb2312Level1Majority("你好".toByteArray(charset("GBK"))))
        assertTrue(ScanDecoder.gb2312Level1Majority("你好，世界".toByteArray(charset("GBK"))))
    }

    @Test fun flagEmojiUrlWithTagCharactersIsNotOpen() {
        // 英格兰旗：黑旗 + 标签字符（U+E0067 等，Cf，UTF-16 代理对）+ 取消标签
        val flag = "https://a.com/\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F"
        val v = ScanClassifier.classify(flag)
        assertEquals(ScanKind.TEXT, v.kind)
        assertFalse(v.actions.contains(ScanAction.OPEN))
        assertTrue(v.actions.contains(ScanAction.COPY))
        org.junit.Assert.assertNull(v.openUrl)
        // 普通 emoji 是 So，不算取消资格，仍可「打开」
        val emoji = ScanClassifier.classify("https://a.com/\uD83D\uDE00")
        assertEquals(ScanKind.URL, emoji.kind)
        assertTrue(emoji.actions.contains(ScanAction.OPEN))
    }
}
