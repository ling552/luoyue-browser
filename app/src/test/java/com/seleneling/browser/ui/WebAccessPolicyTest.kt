package com.seleneling.browser.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class WebAccessPolicyTest {
    @Test fun acceptsHttpsOriginAndNormalizesCaseAndDefaultPort() {
        assertEquals("https://example.com", WebPermissionPolicy.httpsOrigin("HTTPS://Example.COM:443/"))
        assertEquals("https://example.com:8443", WebPermissionPolicy.httpsOrigin("https://EXAMPLE.com:8443"))
    }

    @Test fun rejectsInsecureMalformedAndNonOriginInputs() {
        listOf("http://example.com", "ftp://example.com", "https://user@example.com", "https://example.com/path", "https://example.com?x=1", "about:blank", "", "https://bad host").forEach {
            assertNull("must reject $it", WebPermissionPolicy.httpsOrigin(it))
        }
    }

    @Test fun requiresExactCanonicalOriginIncludingPort() {
        assertTrue(WebPermissionPolicy.matchesCurrentOrigin("https://EXAMPLE.com:443", "https://example.com/route"))
        assertFalse(WebPermissionPolicy.matchesCurrentOrigin("https://example.com:8443", "https://example.com/"))
        assertFalse(WebPermissionPolicy.matchesCurrentOrigin("https://example.com.evil", "https://example.com/"))
        assertFalse(WebPermissionPolicy.matchesCurrentOrigin("http://example.com", "https://example.com/"))
    }

    @Test fun acceptsOnlyExactMediaWhitelistAndRejectsMixedUnknownResources() {
        assertEquals(setOf(WebPermissionPolicy.VIDEO_CAPTURE), WebPermissionPolicy.allowedMediaResources(listOf(WebPermissionPolicy.VIDEO_CAPTURE)))
        assertEquals(setOf(WebPermissionPolicy.AUDIO_CAPTURE, WebPermissionPolicy.VIDEO_CAPTURE), WebPermissionPolicy.allowedMediaResources(listOf(WebPermissionPolicy.AUDIO_CAPTURE, WebPermissionPolicy.VIDEO_CAPTURE)))
        assertNull(WebPermissionPolicy.allowedMediaResources(emptyList()))
        assertNull(WebPermissionPolicy.allowedMediaResources(listOf("android.webkit.resource.UNKNOWN")))
        assertNull(WebPermissionPolicy.allowedMediaResources(listOf(WebPermissionPolicy.VIDEO_CAPTURE, "android.webkit.resource.UNKNOWN")))
    }

    @Test fun acceptTypesNormalizeAndFallBackSafely() {
        assertEquals(listOf("image/png", "image/jpeg"), WebPermissionPolicy.normalizeMimeTypes(listOf(" IMAGE/PNG ", "image/jpeg; charset=utf-8", "image/png")))
        assertEquals(listOf("*/*"), WebPermissionPolicy.normalizeMimeTypes(listOf("not a mime")))
    }

    @Test fun completionAcceptsOnlyFirstGrantOrCancel() {
        val values = mutableListOf<String?>()
        val completion = OneShotCompletion<String?> { values += it }
        assertTrue(completion.complete(null))
        assertFalse(completion.complete("late-selection"))
        assertFalse(completion.complete(null))
        assertEquals(listOf<String?>(null), values)
        assertTrue(completion.isCompleted())
    }

    private data class Request(val id: Int, val finished: AtomicInteger = AtomicInteger())

    @Test fun latestPickerRequestCancelsPreviousCallbackAndWaitsForOldPickerResult() {
        val launched = mutableListOf<Request>()
        val delivered = mutableListOf<Pair<Int, Int?>>()
        val coordinator = LatestRequestCoordinator<Request, Int>(
            cancel = { it.finished.incrementAndGet() },
            launch = { launched += it },
            onResult = { request, result -> delivered += request.id to result },
        )
        val first = Request(1)
        val second = Request(2)
        coordinator.submit(first)
        coordinator.submit(second)
        assertEquals(listOf(first), launched)
        assertEquals(1, first.finished.get())
        coordinator.finish(10) // result belongs to the already-cancelled first picker
        assertEquals(listOf(first, second), launched)
        assertTrue(delivered.isEmpty())
        coordinator.cancelWhere { it === second }
        coordinator.finish(20)
        assertEquals(1, second.finished.get())
        assertTrue(delivered.isEmpty())
    }

    @Test fun lifecycleDisposalCancelsInFlightCallbackExactlyOnce() {
        val request = Request(7)
        val launched = mutableListOf<Request>()
        val delivered = mutableListOf<Pair<Int, Int?>>()
        val coordinator = LatestRequestCoordinator<Request, Int>(
            cancel = { it.finished.incrementAndGet() },
            launch = { launched += it },
            onResult = { item, result -> delivered += item.id to result },
        )
        coordinator.submit(request)
        coordinator.cancelAll()
        coordinator.finish(42) // a late result after the owning screen is disposed
        coordinator.cancelAll()
        assertEquals(1, request.finished.get())
        assertTrue(delivered.isEmpty())
    }

    @Test fun completionIsSafeAgainstConcurrentCancellationAndResult() {
        val calls = AtomicInteger()
        val completion = OneShotCompletion<Int> { calls.incrementAndGet() }
        val threads = (0 until 12).map { Thread { completion.complete(it) } }
        threads.forEach(Thread::start)
        threads.forEach(Thread::join)
        assertEquals(1, calls.get())
        assertTrue(completion.isCompleted())
    }
}
