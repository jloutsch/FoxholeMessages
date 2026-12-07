package dev.octoshrimpy.quik.feature.compose

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pane beside the inbox closes only when the thread really lost all its messages (#166). */
class ThreadEmptiedTrackerTest {
    @Test fun emptyThreadFromTheStartDoesNotClose() {
        val tracker = ThreadEmptiedTracker()
        assertFalse(tracker.update(null))
    }

    @Test fun threadThatLosesItsLastMessageClosesOnce() {
        val tracker = ThreadEmptiedTracker()
        assertFalse(tracker.update(5))
        assertTrue(tracker.update(null))
        assertFalse(tracker.update(null))
    }

    @Test fun lastMessageIdStillSetWhileItsRowIsBeingDeletedDoesNotClose() {
        // Cancelling a delayed send: the id points at the deleted row until updateConversations runs
        val tracker = ThreadEmptiedTracker()
        assertFalse(tracker.update(5))
        assertFalse(tracker.update(5))
        assertFalse(tracker.update(4))
    }

    @Test fun threadThatFillsAgainCanCloseAgain() {
        val tracker = ThreadEmptiedTracker()
        tracker.update(5)
        assertTrue(tracker.update(null))
        assertFalse(tracker.update(6))
        assertTrue(tracker.update(null))
    }
}
