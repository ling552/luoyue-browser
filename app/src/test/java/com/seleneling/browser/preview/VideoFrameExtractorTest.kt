package com.seleneling.browser.preview

import android.graphics.Bitmap
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class VideoFrameExtractorTest {

    @Test fun grabRunsExtractionOnBackgroundThread() = runBlocking {
        val caller = Thread.currentThread()
        var worker: Thread? = null
        val result = VideoFrameExtractor.grab(
            "https://cdn.example/v.mp4",
            emptyMap(),
            timeoutMs = 2_000,
        ) { _, _, _, _ ->
            worker = Thread.currentThread()
            Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        }
        assertTrue(result is LongPressPreview.FrameResult.FrameReady)
        assertNotNull(worker)
        assertNotEquals("extraction must not run on the caller thread", caller, worker)
        assertTrue(
            "worker thread should be luoyue-video-frame-*",
            worker!!.name.startsWith("luoyue-video-frame-"),
        )
    }

    @Test fun grabTimesOutPromptlyWhenRetrieverBlocks() = runBlocking {
        val t0 = System.nanoTime()
        val result = VideoFrameExtractor.grab(
            "https://cdn.example/v.mp4",
            emptyMap(),
            timeoutMs = 150L,
        ) { _, _, _, _ ->
            Thread.sleep(2_000)
            Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        }
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        assertEquals(LongPressPreview.FrameResult.TimedOut, result)
        assertTrue(
            "grab must return at timeoutMs even if the worker is still blocked, was ${elapsedMs}ms",
            elapsedMs < 1_000.0,
        )
    }
}
