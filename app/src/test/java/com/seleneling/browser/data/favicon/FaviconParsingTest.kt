package com.seleneling.browser.data.favicon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaviconParsingTest {
    @Test fun normalize_rejectsNonHttpAndCredentials() {
        assertEquals("https://example.com/a", FaviconUrls.normalizeHttpUrl("https://Example.com/a?q=1#frag"))
        assertEquals("http://example.com/", FaviconUrls.normalizeHttpUrl("http://example.com"))
        assertEquals("https://example.com/a%20b", FaviconUrls.normalizeHttpUrl("https://example.com/a%20b?q=1"))
        assertNull(FaviconUrls.normalizeHttpUrl("ftp://example.com/favicon.ico"))
        assertNull(FaviconUrls.normalizeHttpUrl("javascript:alert(1)"))
        assertNull(FaviconUrls.normalizeHttpUrl("https://user:pass@example.com/"))
        assertNull(FaviconUrls.normalizeHttpUrl("//example.com/favicon.ico"))
        assertNull(FaviconUrls.normalizeHttpUrl("https://exa mple.com/"))
    }

    @Test fun normalize_stripsQueryFragmentFromIconAndOrigin() {
        assertEquals("https://example.com/favicon.ico", FaviconUrls.normalizeHttpUrl("https://example.com/favicon.ico?a=1#x"))
        assertEquals("https://example.com/", FaviconUrls.pageOrigin("https://example.com/path?q=1#x"))
        assertEquals("https://www.example.com:8443/", FaviconUrls.pageOrigin("https://www.example.com:8443/a"))
    }

    @Test fun sameSite_treatsWwwAsSameButRejectsOtherHostAndPort() {
        assertTrue(FaviconUrls.isSameSite("https://example.com/a", "https://www.example.com/b"))
        assertTrue(FaviconUrls.isSameSite("https://example.com/a", "https://example.com:443/b"))
        assertFalse(FaviconUrls.isSameSite("https://example.com/a", "https://cdn.example.com/b"))
        assertFalse(FaviconUrls.isSameSite("https://example.com/a", "https://example.com:8443/b"))
        assertFalse(FaviconUrls.isSameSite("https://example.com/a", "http://example.com/b"))
    }

    @Test fun resolveIcon_rejectsCrossSiteAndDowngrade() {
        assertEquals(
            "https://example.com/assets/icon.png",
            FaviconUrls.resolveIconUrl("https://example.com/page", "/assets/icon.png?v=2#frag"),
        )
        assertNull(FaviconUrls.resolveIconUrl("https://example.com/page", "https://cdn.example.net/icon.png"))
        assertNull(FaviconUrls.resolveIconUrl("https://example.com/page", "http://example.com/icon.png"))
        assertNull(FaviconUrls.resolveIconUrl("https://example.com/page", "javascript:alert(1)"))
    }

    @Test fun html_parsesAttributeOrderQuotesAndRelativeUrls() {
        val href = "https://example.com/page/index.html?x=1"
        val html = """
            <html><head>
              <!-- <link rel="icon" href="/commented-out.png"> -->
              <link sizes="180x180" href="/apple.png" rel="apple-touch-icon">
              <link href='../icons/shortcut.png?cache=1#frag' rel = 'shortcut icon'>
              <link rel=icon href=/icons/plain.png>
              <link rel="icon" href="https://cdn.example.net/cdn.png">
              <link rel="icon" href="https://example.com/icons/last.png" sizes="32x32">
            </head></html>
        """.trimIndent()
        val candidates = FaviconHtml.iconCandidates(href, html)
        assertEquals(
            listOf(
                "https://example.com/icons/shortcut.png",
                "https://example.com/icons/plain.png",
                "https://example.com/icons/last.png",
                "https://example.com/favicon.ico",
            ),
            candidates,
        )
        assertFalse(candidates.any { it.contains("cdn.example.net") || it.contains("commented-out") })
        assertFalse(candidates.any { it.contains("?") || it.contains("#") })
    }

    @Test fun html_handlesUnquotedAppleAndEntityAndFallback() {
        val html = """
            <LINK REL=apple-touch-icon HREF='/touch.png?a=1&amp;b=2'>
            <link rel="icon" href="/a.png">
        """.trimIndent()
        assertEquals(
            listOf("https://site.test/a.png", "https://site.test/touch.png", "https://site.test/favicon.ico"),
            FaviconHtml.iconCandidates("https://site.test/", html),
        )
        assertEquals(
            listOf("https://site.test/favicon.ico"),
            FaviconHtml.iconCandidates("https://site.test/", "<html><head><title>无图标</title></head></html>"),
        )
    }

    @Test fun html_honorsSameSiteBaseHref() {
        val html = """
            <head>
              <base href="/assets/sub/">
              <link rel="icon" href="icon.png">
              <link rel="icon" href="https://cdn.example.net/x.png">
            </head>
        """.trimIndent()
        assertEquals(
            listOf("https://site.test/assets/sub/icon.png", "https://site.test/favicon.ico"),
            FaviconHtml.iconCandidates("https://site.test/", html),
        )
    }

    @Test fun fallbackLetter_usesLatinUppercaseThenHostThenQuestionMark() {
        assertEquals("G", faviconFallbackLetter("github", "https://github.com/"))
        assertEquals("知", faviconFallbackLetter("知乎", "https://www.zhihu.com/"))
        assertEquals("E", faviconFallbackLetter("", "https://Example.com/path"))
        assertEquals("W", faviconFallbackLetter("   ", "https://www.example.com/path"))
        assertEquals("?", faviconFallbackLetter("", "not a url"))
    }

    @Test fun imageLimits_rejectBombs() {
        assertTrue(faviconImageWithinLimits(48, 48))
        assertFalse(faviconImageWithinLimits(0, 48))
        assertFalse(faviconImageWithinLimits(513, 48))
        assertFalse(faviconImageWithinLimits(512, 512, maxEdge = 512, maxPixels = 512L * 512L - 1))
    }
}
