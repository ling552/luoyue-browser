package com.seleneling.browser.ui.chrome

import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DesktopPinchDispatchTest {
    private class Rig {
        val context = RuntimeEnvironment.getApplication()
        val frame = HandleZoneFrame(context)
        val seen = mutableListOf<Pair<Int, Int>>()
        var pulls = 0
        private val density = context.resources.displayMetrics.density
        init {
            val child = object : View(context) {
                override fun onTouchEvent(event: MotionEvent): Boolean {
                    seen += event.actionMasked to event.pointerCount
                    return true
                }
            }
            frame.addView(child, FrameLayout.LayoutParams(1000, 2000))
            frame.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY))
            frame.layout(0, 0, 1000, 2000)
            frame.zone = IslandRect(0f, 0f, 1000f, 44f * density)
            frame.canPull = { true }
            frame.canPullOnDown = { true }
            frame.pullReady = { true }
            frame.onPull = { pulls++ }
        }
        fun send(action: Int, count: Int = 1, y: Float = 10f) {
            val properties = Array(count) { i -> MotionEvent.PointerProperties().apply {
                id = i; toolType = MotionEvent.TOOL_TYPE_FINGER
            } }
            val coords = Array(count) { i -> MotionEvent.PointerCoords().apply {
                x = (100f + i * 80f) * density; this.y = y * density; pressure = 1f; size = 1f
            } }
            val e = MotionEvent.obtain(1L, 10L, action, count, properties, coords,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            frame.dispatchTouchEvent(e)
            e.recycle()
        }
    }
    @Test fun twoFingersPassThroughWithoutRefreshing() {
        val r = Rig()
        r.send(MotionEvent.ACTION_DOWN)
        r.send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2)
        r.send(MotionEvent.ACTION_MOVE, 2, 100f)
        r.send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, 100f)
        r.send(MotionEvent.ACTION_UP, 1, 100f)
        assertEquals(listOf(0 to 1, 5 to 2, 2 to 2, 6 to 2, 1 to 1), r.seen)
        assertEquals(0, r.pulls)
    }
    @Test fun secondFingerAfterLockedPullRestartsChildAndReleasesWholePinch() {
        val r = Rig()
        r.send(MotionEvent.ACTION_DOWN)
        r.send(MotionEvent.ACTION_MOVE, y = 100f)
        assertTrue(r.seen.contains(MotionEvent.ACTION_CANCEL to 1))
        r.send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, 100f)
        r.send(MotionEvent.ACTION_MOVE, 2, 140f)
        r.send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, 140f)
        r.send(MotionEvent.ACTION_UP, 1, 140f)
        assertEquals(listOf(0 to 1, 3 to 1, 0 to 1, 5 to 2, 2 to 2, 6 to 2, 1 to 1), r.seen)
        assertEquals(0, r.pulls)
    }
    @Test fun singleFingerPullStillRefreshes() {
        val r = Rig()
        r.send(MotionEvent.ACTION_DOWN)
        r.send(MotionEvent.ACTION_MOVE, y = 100f)
        r.send(MotionEvent.ACTION_UP, y = 100f)
        assertEquals(1, r.pulls)
    }
}
