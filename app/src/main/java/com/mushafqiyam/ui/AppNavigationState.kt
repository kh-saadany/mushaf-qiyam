package com.mushafqiyam.ui

/**
 * AppScreen: Primary top-level screen destinations in Mushaf Qiyam.
 */
sealed interface AppScreen {
    object Welcome : AppScreen
    object Reading : AppScreen
    object Bookmarks : AppScreen
    object Search : AppScreen
    object UserGuide : AppScreen
}
