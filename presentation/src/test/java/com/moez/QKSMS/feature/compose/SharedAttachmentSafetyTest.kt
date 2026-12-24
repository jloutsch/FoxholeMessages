package dev.octoshrimpy.quik.feature.compose

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.moez.QKSMS.contentproviders.MmsPartProvider
import dev.octoshrimpy.quik.common.util.SharedLinks
import dev.octoshrimpy.quik.common.util.mayAttachFromShare
import dev.octoshrimpy.quik.extensions.isSafeToAttachFromOtherApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What another app can make Compose attach. The app reads a shared link with its own permissions
 * (SMS, photos), and Android doesn't check the sending app when the receiver can already read it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SharedAttachmentSafetyTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun safe(uri: String) = Uri.parse(uri).isSafeToAttachFromOtherApp(context)

    @Test
    fun anotherAppsFilesCanBeAttached() {
        assertTrue(safe("content://com.example.files/shared/photo.jpg"))
    }

    @Test
    fun thisAppsOwnProvidersAreRefused() {
        assertFalse(safe("content://${context.packageName}.mmspart/part/1/photo.png"))
        assertFalse(safe("file:///data/data/${context.packageName}/databases/foxhole.db"))
    }

    @Test
    fun aUserIdPrefixDoesNotHideThisAppsProvider() {
        // "0@authority" opens the same provider for user 0, but didn't match the owner lookup
        assertFalse(safe("content://0@${context.packageName}.mmspart/part/1/photo.png"))
    }

    @Test
    fun picturesFromOtherConversationsAreRefused() {
        // Readable only with READ_SMS, which this app holds and the sending app may not
        assertFalse(safe("content://mms/part/42"))
        assertFalse(safe("content://sms/1"))
        assertFalse(safe("content://mms-sms/conversations"))
    }

    @Test
    fun anAttachmentNameCannotPointAtAnotherPart() {
        // The name comes from whoever sent the MMS; "1234/x.pdf" used to make the link serve part 1234
        val uri = MmsPartProvider().getUriForMmsPartId(context, 5, "1234/report.pdf")
        assertEquals(listOf("part", "5", "1234/report.pdf"), uri.pathSegments)
    }

    @After
    fun forgetSharedLinks() = SharedLinks.clear()

    private fun shareBack(uri: Uri, now: Long) = uri.mayAttachFromShare(context, now)

    @Test
    fun aPictureThisAppSharedCanComeBackThroughTheShareSheet() {
        // #215: Share → Foxhole Messages arrives as an outside share
        val shared = MmsPartProvider().getUriForMmsPartId(context, 5, "photo.jpg")
        SharedLinks.remember(shared, now = 1_000)
        assertTrue(shareBack(shared, now = 2_000))
    }

    @Test
    fun onlyTheExactLinkThisAppSharedIsLetBackIn() {
        SharedLinks.remember(MmsPartProvider().getUriForMmsPartId(context, 5, "photo.jpg"), now = 1_000)
        // Another part of the same provider, the same part under a different name, or a user prefix
        assertFalse(shareBack(MmsPartProvider().getUriForMmsPartId(context, 6, "photo.jpg"), now = 2_000))
        assertFalse(shareBack(MmsPartProvider().getUriForMmsPartId(context, 5, "other.jpg"), now = 2_000))
        assertFalse(shareBack(Uri.parse("content://0@${context.packageName}.mmspart/part/5/photo.jpg"), now = 2_000))
        assertFalse(shareBack(Uri.parse("content://mms/part/5"), now = 2_000))
        assertFalse(shareBack(Uri.parse("content://sms/1"), now = 2_000))
    }

    @Test
    fun aSharedLinkExpires() {
        val shared = MmsPartProvider().getUriForMmsPartId(context, 5, "photo.jpg")
        SharedLinks.remember(shared, now = 1_000)
        assertTrue(shareBack(shared, now = 1_000 + SharedLinks.VALID_MS))
        assertFalse(shareBack(shared, now = 1_001 + SharedLinks.VALID_MS))
    }

    @Test
    fun nothingIsLetInBeforeAnythingIsShared() {
        assertFalse(shareBack(MmsPartProvider().getUriForMmsPartId(context, 5, "photo.jpg"), now = 1_000))
        assertTrue(shareBack(Uri.parse("content://com.example.files/shared/photo.jpg"), now = 1_000))
    }
}
