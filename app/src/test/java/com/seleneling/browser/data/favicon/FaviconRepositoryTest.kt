package com.seleneling.browser.data.favicon

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Collections

class FaviconRepositoryTest {
    private val image = byteArrayOf(1, 2, 3, 4)
    private val page = "https://site.test/article?q=1#frag"
    private val html = """<html><head><link rel="icon" href="/icon.png"></head></html>"""

    private fun repo(
        dir: File?,
        transport: FaviconTransport,
        clock: () -> Long = { 1_000L },
        positiveTtl: Long = 10_000L,
        negativeTtl: Long = 1_000L,
        maxDownloadBytes: Int = 64,
        pinnedDir: File? = null,
    ) = FaviconRepository(
        cacheDir = dir,
        pinnedCacheDir = pinnedDir,
        transport = transport,
        clock = clock,
        imageInspector = { bytes -> if (bytes.contentEquals(image)) FaviconImageInfo(32, 32) else null },
        positiveTtlMs = positiveTtl,
        negativeTtlMs = negativeTtl,
        maxDownloadBytes = maxDownloadBytes,
    )

    private class FakeTransport(private val handler: suspend (String, Int) -> FaviconTransportResponse) : FaviconTransport {
        val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())
        override suspend fun request(url: String, maxBytes: Int): FaviconTransportResponse {
            requests += url
            return handler(url, maxBytes)
        }
    }

    private fun tempDir(): File = Files.createTempDirectory("favicon-test").toFile()

    @Test fun success_isCachedInMemoryAndOnDisk_withoutQueryOrFragment() = runBlocking {
        val dir = tempDir()
        try {
            val transport = FakeTransport { url, _ ->
                when (url) {
                    "https://site.test/" -> FaviconTransportResponse(200, html.toByteArray())
                    "https://site.test/icon.png" -> FaviconTransportResponse(200, image)
                    else -> FaviconTransportResponse(404)
                }
            }
            val first = repo(dir, transport)
            assertArrayEquals(image, first.load(page))
            assertEquals(listOf("https://site.test/", "https://site.test/icon.png"), transport.requests.toList())
            assertTrue(transport.requests.none { it.contains("?") || it.contains("#") })

            // 内存命中，不再发请求
            assertArrayEquals(image, first.load(page))
            assertEquals(2, transport.requests.size)

            // 新实例只靠磁盘正缓存
            val offline = FakeTransport { _, _ -> FaviconTransportResponse(500) }
            assertArrayEquals(image, repo(dir, offline).load(page))
            assertTrue(offline.requests.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun positiveTtl_expiresThenRefetches() = runBlocking {
        val dir = tempDir()
        try {
            var now = 1_000L
            val transport = FakeTransport { url, _ ->
                when (url) {
                    "https://site.test/" -> FaviconTransportResponse(200, html.toByteArray())
                    "https://site.test/icon.png" -> FaviconTransportResponse(200, image)
                    else -> FaviconTransportResponse(404)
                }
            }
            val repository = repo(dir, transport, clock = { now }, positiveTtl = 100L)
            assertArrayEquals(image, repository.load(page))
            assertEquals(2, transport.requests.size)
            now = 1_099L
            assertArrayEquals(image, repository.load(page))
            assertEquals(2, transport.requests.size)
            now = 1_100L
            assertArrayEquals(image, repository.load(page))
            assertEquals(4, transport.requests.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun permanentBookmarkIconSurvivesTtlAndRepositoryRecreation() = runBlocking {
        val cacheDir = tempDir()
        val pinnedDir = tempDir()
        try {
            var now = 1_000L
            val online = FakeTransport { url, _ ->
                when (url) {
                    "https://site.test/" -> FaviconTransportResponse(200, html.toByteArray())
                    "https://site.test/icon.png" -> FaviconTransportResponse(200, image)
                    else -> FaviconTransportResponse(404)
                }
            }
            assertArrayEquals(image, repo(cacheDir, online, clock = { now }, positiveTtl = 10L, pinnedDir = pinnedDir)
                .load(page, permanent = true))
            now = 10_000L
            val offline = FakeTransport { _, _ -> FaviconTransportResponse(500) }
            assertArrayEquals(image, repo(cacheDir, offline, clock = { now }, positiveTtl = 10L, pinnedDir = pinnedDir)
                .load(page, permanent = true))
            assertTrue("pinned bookmark icon should be read from persistent storage", offline.requests.isEmpty())
        } finally {
            cacheDir.deleteRecursively()
            pinnedDir.deleteRecursively()
        }
    }

    @Test fun negativeMiss_isCachedAndExpires() = runBlocking {
        val dir = tempDir()
        try {
            var now = 1_000L
            var iconAvailable = false
            val transport = FakeTransport { url, _ ->
                when (url) {
                    "https://site.test/" -> FaviconTransportResponse(200, byteArrayOf())
                    "https://site.test/favicon.ico" ->
                        if (iconAvailable) FaviconTransportResponse(200, image) else FaviconTransportResponse(404)
                    else -> FaviconTransportResponse(404)
                }
            }
            val repository = repo(dir, transport, clock = { now }, negativeTtl = 100L)
            assertNull(repository.load(page))
            assertEquals(2, transport.requests.size)
            assertNull(repository.load(page))
            assertEquals(2, transport.requests.size)

            now = 1_100L
            iconAvailable = true
            assertArrayEquals(image, repository.load(page))
            assertEquals(4, transport.requests.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun concurrentRequests_areCoalesced() = runBlocking {
        val dir = tempDir()
        try {
            val iconStarted = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val transport = FakeTransport { url, _ ->
                when (url) {
                    "https://site.test/" -> FaviconTransportResponse(200, html.toByteArray())
                    "https://site.test/icon.png" -> {
                        iconStarted.complete(Unit)
                        release.await()
                        FaviconTransportResponse(200, image)
                    }
                    else -> FaviconTransportResponse(404)
                }
            }
            val repository = repo(dir, transport)
            val jobs = (1..8).map { async(Dispatchers.Default) { repository.load(page) } }
            withTimeout(2_000) { iconStarted.await() }
            delay(100)
            assertEquals(2, transport.requests.size)
            release.complete(Unit)
            jobs.awaitAll().forEach { assertArrayEquals(image, it) }
            assertEquals(2, transport.requests.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun crossSiteRedirect_isNotFollowed() = runBlocking {
        val dir = tempDir()
        try {
            val transport = FakeTransport { url, _ ->
                when (url) {
                    "https://site.test/" -> FaviconTransportResponse(200, html.toByteArray())
                    "https://site.test/icon.png" -> FaviconTransportResponse(302, location = "https://evil.test/icon.png")
                    else -> FaviconTransportResponse(404)
                }
            }
            assertNull(repo(dir, transport).load(page))
            assertTrue(transport.requests.none { it.contains("evil.test") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun sameSiteRedirect_isFollowed() = runBlocking {
        val dir = tempDir()
        try {
            val transport = FakeTransport { url, _ ->
                when (url) {
                    "https://site.test/" -> FaviconTransportResponse(200, html.toByteArray())
                    "https://site.test/icon.png" -> FaviconTransportResponse(302, location = "/real-icon.png")
                    "https://site.test/real-icon.png" -> FaviconTransportResponse(200, image)
                    else -> FaviconTransportResponse(404)
                }
            }
            assertArrayEquals(image, repo(dir, transport).load(page))
            assertTrue(transport.requests.contains("https://site.test/real-icon.png"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun truncatedOrOversizeDownloads_fallBackWithoutDecoding() = runBlocking {
        val dir = tempDir()
        try {
            val truncated = FakeTransport { url, _ ->
                if (url == "https://site.test/") FaviconTransportResponse(200, html.toByteArray())
                else FaviconTransportResponse(200, image, truncated = true)
            }
            assertNull(repo(dir, truncated).load(page))

            val oversize = FakeTransport { url, _ ->
                if (url == "https://site.test/") FaviconTransportResponse(200, html.toByteArray())
                else FaviconTransportResponse(200, ByteArray(32))
            }
            assertNull(repo(dir, oversize, maxDownloadBytes = 16).load(page))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun unsupportedImage_fallsBackToLetter() = runBlocking {
        val dir = tempDir()
        try {
            val transport = FakeTransport { url, _ ->
                if (url == "https://site.test/") FaviconTransportResponse(200, html.toByteArray())
                else FaviconTransportResponse(200, byteArrayOf(9, 9, 9))
            }
            assertNull(repo(dir, transport).load(page))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun damagedDiskCache_isDeletedAndTreatedAsMiss() {
        val dir = tempDir()
        try {
            val cache = FaviconDiskCache(dir, maxBytes = 1_024)
            cache.write("https://site.test/", 1_000, image)
            val file = dir.listFiles()!!.single { it.name.endsWith(".fav") }
            file.writeBytes(byteArrayOf(1, 2, 3))
            assertNull(cache.read("https://site.test/"))
            assertFalse(file.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun damagedDiskCache_recoversByRefetching() = runBlocking {
        val dir = tempDir()
        try {
            val seed = FakeTransport { url, _ ->
                when (url) {
                    "https://site.test/" -> FaviconTransportResponse(200, html.toByteArray())
                    "https://site.test/icon.png" -> FaviconTransportResponse(200, image)
                    else -> FaviconTransportResponse(404)
                }
            }
            assertArrayEquals(image, repo(dir, seed).load(page))
            val file = dir.listFiles()!!.single { it.name.endsWith(".fav") }
            file.writeBytes(byteArrayOf(9, 8, 7))

            val recovered = FakeTransport { url, _ ->
                when (url) {
                    "https://site.test/" -> FaviconTransportResponse(200, html.toByteArray())
                    "https://site.test/icon.png" -> FaviconTransportResponse(200, image)
                    else -> FaviconTransportResponse(404)
                }
            }
            assertArrayEquals(image, repo(dir, recovered).load(page))
            assertEquals(2, recovered.requests.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun diskCache_respectsEntrySizeLimit() {
        val dir = tempDir()
        try {
            val cache = FaviconDiskCache(dir, maxBytes = 24)
            cache.write("https://site.test/", 1_000, ByteArray(64))
            assertTrue(dir.listFiles().isNullOrEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }
}
