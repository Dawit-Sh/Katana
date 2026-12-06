package com.example.unifiedreader

/**
 * Where Back goes from a top-level screen, once the screen itself has nothing left to close (a
 * settings page, an open list, a book's marks, a sheet or the menu go first). Home has nowhere to go: Back there
 * leaves the app. The library and Notes step back to Home, the first screen, and so do My words and the Journal
 * where they are tabs of the phone's bottom bar ([tabs]); beside the rail they step back to the library, like the
 * menu's other screens. Lists, Bookmarks and Settings step back to the library they were opened over, the same
 * server's, since picking them in the menu keeps the library's source, or to Home when they were opened from it
 * ([openedOver]: Settings from Home's devices sheet).
 */
internal fun topLevelBackTarget(
    topLevel: TopLevelDestination,
    openedOver: TopLevelDestination? = null,
    tabs: Boolean = false,
): TopLevelDestination? = when (topLevel) {
    TopLevelDestination.Home -> null
    TopLevelDestination.Library,
    TopLevelDestination.Notes,
    -> TopLevelDestination.Home
    TopLevelDestination.MyWords,
    TopLevelDestination.Journal,
    -> if (tabs) TopLevelDestination.Home else TopLevelDestination.Library
    TopLevelDestination.Lists,
    TopLevelDestination.Bookmarks,
    TopLevelDestination.Settings,
    -> if (openedOver == TopLevelDestination.Home) TopLevelDestination.Home else TopLevelDestination.Library
}
