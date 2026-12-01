package dev.octoshrimpy.quik.mapper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Android 17 removes the account columns from contact data for apps targeting SDK 37. Asking for
 * one makes the contacts query fail outright, and every conversation would show bare numbers
 * instead of names (fork issue #39).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContactProjectionTest {

    private val removedInAndroid17 = setOf("account_name", "account_type", "account_type_and_data_set")

    @Test
    fun contactsQueryAsksForNoAccountColumns() {
        val asked = CursorToContactImpl.PROJECTION.map { it.lowercase() }
        assertTrue("asks for ${asked.filter { it in removedInAndroid17 }}", asked.none { it in removedInAndroid17 })
    }

    @Test
    fun columnPositionsMatchTheQuery() {
        val p = CursorToContactImpl.PROJECTION
        val positions = mapOf(
            "_id" to CursorToContactImpl.COLUMN_ID,
            "lookup" to CursorToContactImpl.COLUMN_LOOKUP_KEY,
            "data1" to CursorToContactImpl.COLUMN_NUMBER,
            "data2" to CursorToContactImpl.COLUMN_TYPE,
            "data3" to CursorToContactImpl.COLUMN_LABEL,
            "display_name" to CursorToContactImpl.COLUMN_DISPLAY_NAME,
            "photo_uri" to CursorToContactImpl.COLUMN_PHOTO_URI,
            "starred" to CursorToContactImpl.COLUMN_STARRED,
            "contact_last_updated_timestamp" to CursorToContactImpl.CONTACT_LAST_UPDATED,
        )
        assertEquals(p.size, positions.size)
        positions.forEach { (column, index) -> assertEquals(column, p[index]) }
    }
}
