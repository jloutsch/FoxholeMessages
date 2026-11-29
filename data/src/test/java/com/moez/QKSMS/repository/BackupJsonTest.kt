package dev.octoshrimpy.quik.repository

import com.squareup.moshi.Moshi
import dev.octoshrimpy.quik.repository.BackupRepositoryImpl.Backup
import dev.octoshrimpy.quik.repository.BackupRepositoryImpl.BackupMessage
import dev.octoshrimpy.quik.repository.BackupRepositoryImpl.BackupPart
import com.squareup.moshi.JsonDataException
import okio.Buffer
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import okio.ForwardingSink
import okio.blackholeSink
import okio.buffer
import java.io.InputStream
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Backups are streamed one message at a time (a whole backup in memory ran the app out of
 * memory). The streamed file must be exactly what the old whole-file Moshi adapter wrote, and the
 * streaming reader must accept what that adapter accepted, or old and new backups stop restoring.
 */
class BackupJsonTest {

    // AppModule.provideMoshi's configuration (generated adapters only, no reflection), plus the
    // attachment adapter every backup adapter adds. BackupJson is given the plain one, as in the app.
    private val appMoshi = Moshi.Builder().build()
    private val moshi = BackupJson.withPartData(appMoshi)
    private val backupJson = BackupJson(appMoshi)
    private val sample = javaClass.getResource("/backup/backup-format-v1.json")!!.readText()

    private val sms = BackupMessage(
        type = 2, address = "+15550100101", date = 1700000000000, dateSent = 1699999999000,
        read = true, status = -1, body = "Sent \"quoted\" text\nwith a newline", protocol = 0,
        serviceCenter = null, locked = false, subId = 1
    )
    private val mms = BackupMessage(
        type = 1, address = "+15550100102", date = 1700000100000, dateSent = 0,
        read = false, status = 0, body = "", protocol = 0, serviceCenter = null,
        locked = true, subId = -1, isMms = true, mmsSubject = "Photos",
        mmsRecipients = listOf("+15550100102", "+15550100103"),
        mmsParts = listOf(
            BackupPart("text/plain", null, "Look at this", null),
            BackupPart("image/jpeg", "IMG_0001.jpg", null, partData("/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgH"))
        )
    )

    private fun write(messages: List<BackupMessage>): String {
        val sink = Buffer()
        backupJson.write(sink, messages.size, messages.asSequence())
        return sink.readUtf8()
    }

    private fun read(json: String): Pair<Int, List<BackupMessage>> {
        var count = -1
        val messages = mutableListOf<BackupMessage>()
        backupJson.read(Buffer().writeUtf8(json)) { message, _, messageCount ->
            count = messageCount
            messages += message
            true
        }
        return count to messages
    }

    @Test
    fun streamedFileIsByteForByteWhatTheWholeFileAdapterWrote() {
        val messages = listOf(sms, mms)
        val wholeFile = moshi.adapter(Backup::class.java).indent("\t").toJson(Backup(messages.size, messages))
        assertEquals(wholeFile, write(messages))
    }

    @Test
    fun streamedFileParsesBackWithTheExistingAdapter() {
        val messages = listOf(sms, mms)
        assertEquals(Backup(2, messages), moshi.adapter(Backup::class.java).fromJson(write(messages)))
    }

    @Test
    fun emptyBackupMatchesToo() =
        assertEquals(moshi.adapter(Backup::class.java).indent("\t").toJson(Backup(0, listOf())), write(listOf()))

    @Test
    fun writerPullsOneMessageAtATime() {
        // Each message must already be in the sink before the next one is asked for; that's what
        // keeps memory bounded to one message instead of the whole backup.
        val sink = Buffer()
        val sizesWhenAsked = mutableListOf<Long>()
        val messages = sequenceOf(sms, mms, sms).map { message -> sizesWhenAsked += sink.size; message }
        backupJson.write(sink, 3, messages)
        assertTrue("sizes $sizesWhenAsked", sizesWhenAsked[1] > sizesWhenAsked[0])
        assertTrue("sizes $sizesWhenAsked", sizesWhenAsked[2] > sizesWhenAsked[1])
    }

    @Test
    fun readerHandlesTheSavedSample() {
        val (count, messages) = read(sample)
        assertEquals(2, count)
        assertEquals(moshi.adapter(Backup::class.java).fromJson(sample)!!.messages, messages)
        assertEquals("/9j/4AAQSkZJRg==", messages[1].mmsParts[1].data!!.bytes().toByteString().base64())
    }

    @Test
    fun readerRoundTripsWhatTheWriterWrote() =
        assertEquals(2 to listOf(sms, mms), read(write(listOf(sms, mms))))

    @Test
    fun readerDefaultsMissingMmsFieldsAndSkipsUnknownKeys() {
        // Backups from before MMS support (v1.3.0) have no MMS fields. Keys in a different order
        // or unknown to this version must not fail either; the whole-file adapter allowed both.
        val old = """{"extra":{"a":[1,2]},"messages":[{"type":2,"address":"5550100","date":1,"dateSent":2,
            "read":true,"status":-1,"body":"old","protocol":0,"serviceCenter":null,"locked":false,
            "subId":-1,"futureField":"x"}],"messageCount":1}"""
        val (count, messages) = read(old)
        assertEquals(0, count) // the count came after the messages, so it wasn't known yet
        val message = messages.single()
        assertEquals(false, message.isMms)
        assertEquals(null, message.mmsSubject)
        assertEquals(emptyList<String>(), message.mmsRecipients)
        assertEquals(emptyList<BackupPart>(), message.mmsParts)
        assertEquals("old", message.body)
    }

    @Test
    fun readerStopsWhenAsked() {
        val seen = mutableListOf<Int>()
        backupJson.read(Buffer().writeUtf8(write(listOf(sms, mms, sms)))) { _, index, _ ->
            seen += index
            index < 1
        }
        assertEquals(listOf(0, 1), seen)
    }

    @Test
    fun truncatedFileHandsOverTheMessagesBeforeTheBreakThenThrows() {
        val full = write(listOf(sms, mms))
        val truncated = full.substring(0, full.indexOf("IMG_0001.jpg"))
        val messages = mutableListOf<BackupMessage>()
        try {
            backupJson.read(Buffer().writeUtf8(truncated)) { message, _, _ -> messages += message; true }
            fail("expected a parse error")
        } catch (expected: Exception) {
        }
        assertEquals(listOf(sms), messages)
    }

    private fun partData(base64: String) = PartData.of(base64.decodeBase64()!!.toByteArray())

    private val partAdapter get() = moshi.adapter(BackupPart::class.java)

    @Test
    fun attachmentsOfEverySizeRoundTripInTheOldFormat() {
        // Sizes around the 48 KiB pieces the adapter writes and reads, including empty
        val piece = 3 * 16 * 1024
        for (size in listOf(0, 1, 2, 3, 4, piece - 1, piece, piece + 1, 2 * piece + 2, 5 * piece + 1)) {
            val bytes = Random(size).nextBytes(size)
            val json = partAdapter.toJson(BackupPart("image/jpeg", "a.jpg", null, PartData.of(bytes)))
            // The same single base64 string the whole-string version wrote
            assertEquals("size $size", "{\"contentType\":\"image/jpeg\",\"name\":\"a.jpg\",\"data\":\"${bytes.toByteString().base64()}\"}", json)
            assertTrue("size $size", bytes.contentEquals(partAdapter.fromJson(json)!!.data!!.bytes()))
        }
    }

    @Test
    fun escapedSlashesInAttachmentsAreRead() {
        val json = """{"contentType":"image/jpeg","name":null,"text":null,"data":"\/9j\/4AAQSkZJRg=="}"""
        assertEquals(partData("/9j/4AAQSkZJRg=="), partAdapter.fromJson(json)!!.data)
    }

    @Test(expected = JsonDataException::class)
    fun attachmentThatIsNotBase64IsRefused() {
        partAdapter.fromJson("""{"contentType":"image/jpeg","name":null,"text":null,"data":"not base64!"}""")
    }

    @Test
    fun attachmentThatCannotBeOpenedIsLeftOut() {
        val unreadable = PartData { throw java.io.FileNotFoundException("gone") }
        assertEquals("""{"contentType":"image/jpeg","name":null,"text":null,"data":null}""",
            partAdapter.serializeNulls().toJson(BackupPart("image/jpeg", null, null, unreadable)))
    }

    @Test
    fun largeAttachmentIsCopiedIntoTheFileWhileItIsRead() {
        // A 43 MB video ran the app out of memory when the whole attachment was turned into one
        // string before writing (fork, 2026-11-29). The file must grow as the attachment is read,
        // so only a small piece of it is ever held in memory.
        val size = 20L * 1024 * 1024
        var read = 0L
        val attachment = object : InputStream() {
            override fun read(): Int = if (read < size) { read++; 0 } else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (read >= size) return -1
                val n = minOf(len.toLong(), size - read).toInt()
                b.fill(0, off, off + n)
                read += n
                return n
            }
        }
        // How much of the attachment had been read but not yet reached the file, measured as
        // each write arrives (before counting it, since one write can carry everything)
        var written = 0L
        var largestHeld = 0L
        val file = object : ForwardingSink(blackholeSink()) {
            override fun write(source: Buffer, byteCount: Long) {
                largestHeld = maxOf(largestHeld, read - written * 3 / 4)
                written += byteCount
                super.write(source, byteCount)
            }
        }
        val message = mms.copy(mmsParts = listOf(BackupPart("video/mp4", "v.mp4", null, PartData { attachment })))
        file.buffer().use { sink -> backupJson.write(sink, 1, sequenceOf(message)) }

        assertEquals(size, read)
        assertTrue("written $written", written > size * 4 / 3)
        assertTrue("held up to $largestHeld bytes", largestHeld < 1024 * 1024)
    }
}
