package dev.octoshrimpy.quik.common.util

import android.location.LocationManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Sharing your location as a maps link (#172). */
class LocationShareTest {

    private val defaultLocale = Locale.getDefault()

    @After fun restoreLocale() = Locale.setDefault(defaultLocale)

    @Test fun linkHasTheCoordinates() =
        assertEquals("https://maps.google.com/?q=40.712800,-74.006000", LocationShare.mapsLink(40.7128, -74.006))

    // A German phone writes 40,7128; a comma would split the coordinates and the link would point elsewhere
    @Test fun linkUsesDecimalPointsInEveryLanguage() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("https://maps.google.com/?q=-33.868800,151.209300", LocationShare.mapsLink(-33.8688, 151.2093))
    }

    @Test fun prefersTheCombinedSourceThenNetworkThenGps() {
        val all = setOf(LocationShare.FUSED, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        assertEquals(LocationShare.FUSED, LocationShare.pickProvider(fine = true, enabled = all))
        assertEquals(LocationManager.NETWORK_PROVIDER, LocationShare.pickProvider(fine = true, enabled = all - LocationShare.FUSED))
        assertEquals(LocationManager.GPS_PROVIDER, LocationShare.pickProvider(fine = true, enabled = setOf(LocationManager.GPS_PROVIDER)))
    }

    // With only approximate location allowed, Android refuses GPS
    @Test fun approximateLocationNeverUsesGps() =
        assertNull(LocationShare.pickProvider(fine = false, enabled = setOf(LocationManager.GPS_PROVIDER)))

    @Test fun noSourceWhenLocationIsOff() = assertNull(LocationShare.pickProvider(fine = true, enabled = emptySet()))

    // Sharing where you were an hour ago as "here" would mislead the recipient
    @Test fun aSavedLocationIsUsedOnlyIfRecent() {
        val now = 10_000_000L
        assertTrue(LocationShare.recent(fixTime = now - 60_000, now = now))
        assertFalse(LocationShare.recent(fixTime = now - 3 * 60_000, now = now))
        assertFalse(LocationShare.recent(fixTime = null, now = now))
    }
}
