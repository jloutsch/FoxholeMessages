package dev.octoshrimpy.quik.manager

import dev.octoshrimpy.quik.manager.ChangelogManagerImpl.Changeset
import org.junit.Assert.assertEquals
import org.junit.Test

class ChangelogManagerImplTest {

    private val changesets = listOf(
        Changeset(added = listOf("old feature"), improved = null, removed = null, fixed = listOf("old fix"),
            versionName = "2.14.0", versionCode = 2290),
        Changeset(added = null, improved = null, removed = null, fixed = listOf("middle fix"),
            versionName = "2.14.1", versionCode = 2291),
        Changeset(added = listOf("new feature"), improved = listOf("new improvement"), removed = null, fixed = null,
            versionName = "2.15.0", versionCode = 2292),
    )

    // Settings → About → What's new reopens the box for this version only, whatever was seen before
    @Test
    fun currentVersionOnly() {
        val changes = ChangelogManagerImpl.combine(changesets, 2292..2292)
        assertEquals(listOf("new feature"), changes.added)
        assertEquals(listOf("new improvement"), changes.improved)
        assertEquals(emptyList<String>(), changes.fixed)
    }

    // After an update the box covers every version since the one last seen, oldest first
    @Test
    fun everythingSinceTheLastSeenVersion() {
        val changes = ChangelogManagerImpl.combine(changesets.reversed(), 2291..2292)
        assertEquals(listOf("new feature"), changes.added)
        assertEquals(listOf("middle fix"), changes.fixed)
    }
}
