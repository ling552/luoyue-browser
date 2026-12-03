package com.seleneling.browser.tab

/** A popup may run an OAuth callback through window.opener; keep only its actual opener awake. */
object PopupOpenerPolicy {
    fun keepsOpenerAwake(isPopupWindow: Boolean, popupOpenerId: String, currentTabId: String): Boolean =
        isPopupWindow && popupOpenerId.isNotBlank() && popupOpenerId == currentTabId
}
