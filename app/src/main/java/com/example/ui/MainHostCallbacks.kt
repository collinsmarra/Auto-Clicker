package com.example.ui

/**
 * Host navigation and permission action contract implemented by [com.example.MainActivity]
 * so page fragments remain lightweight and decoupled.
 */
interface MainHostCallbacks {
    fun navigateToPage(pageIndex: Int)
    fun launchOverlay(quickMode: Boolean)
    fun closeOverlay()
    fun requestAccessibilitySetup()
    fun requestOverlaySetup()
    fun requestNotificationPermission()

    companion object {
        const val PAGE_HOME = 0
        const val PAGE_SETUP = 1
        const val PAGE_CONTROLS = 2
    }
}
