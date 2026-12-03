package com.seleneling.browser

import com.seleneling.browser.tab.PopupOpenerPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupOpenerPolicyTest {
    @Test fun popupKeepsOnlyItsOpenerAwake() {
        assertTrue(PopupOpenerPolicy.keepsOpenerAwake(true, "source", "source"))
        assertFalse(PopupOpenerPolicy.keepsOpenerAwake(true, "source", "other"))
        assertFalse(PopupOpenerPolicy.keepsOpenerAwake(false, "source", "source"))
        assertFalse(PopupOpenerPolicy.keepsOpenerAwake(true, "", "source"))
    }
}
