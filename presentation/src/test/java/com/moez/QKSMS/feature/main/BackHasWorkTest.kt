package dev.octoshrimpy.quik.feature.main

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Back from a conversation beside the inbox clears the inbox's drawer or selection first (#166). */
class BackHasWorkTest {
    @Test fun nothingOpenHasNoWork() = assertFalse(MainState().backHasWork())

    @Test fun drawerIsWork() = assertTrue(MainState(drawerOpen = true).backHasWork())

    @Test fun inboxSelectionIsWork() = assertTrue(MainState(page = Inbox(selected = 1)).backHasWork())

    @Test fun archivedSelectionIsWork() = assertTrue(MainState(page = Archived(selected = 2)).backHasWork())

    @Test fun searchAndArchivedPagesAreWorkOnlyWithNoConversationOpen() {
        assertFalse(MainState(page = Searching()).backHasWork())
        assertFalse(MainState(page = Archived()).backHasWork())
        assertTrue(MainState(page = Searching()).backHasWork(includePages = true))
        assertTrue(MainState(page = Archived()).backHasWork(includePages = true))
    }
}
