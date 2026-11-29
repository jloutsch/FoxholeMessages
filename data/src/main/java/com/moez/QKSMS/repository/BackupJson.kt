package dev.octoshrimpy.quik.repository

import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import com.squareup.moshi.Moshi
import dev.octoshrimpy.quik.repository.BackupRepositoryImpl.Backup
import dev.octoshrimpy.quik.repository.BackupRepositoryImpl.BackupMessage
import dev.octoshrimpy.quik.repository.BackupRepositoryImpl.BackupPart
import dev.octoshrimpy.quik.util.tryOrNull
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.ByteString.Companion.decodeBase64
import okio.buffer
import okio.source
import java.io.InputStream

/**
 * The bytes of a binary MMS part (picture, video, audio). In the backup file they're one base64
 * string, which [BackupJson] writes and reads a piece at a time. Built as one string, a 43 MB
 * video needed about 115 MB of memory, ran the app out of memory and cut the backup short.
 *
 * [open] is called only when the part is written, so a backup reads each attachment straight
 * from the phone's message store into the file.
 */
class PartData(internal val open: () -> InputStream) {

    fun bytes(): ByteArray = open().use(InputStream::readBytes)

    // Compared by content, so [BackupPart] equality works as it did with a string
    override fun equals(other: Any?): Boolean = other is PartData && bytes().contentEquals(other.bytes())
    override fun hashCode(): Int = bytes().contentHashCode()
    override fun toString(): String = "PartData(${bytes().size} bytes)"

    companion object {
        fun of(bytes: ByteArray): PartData = PartData { bytes.inputStream() }
    }
}

/** Writes and reads [PartData] as a base64 JSON string without holding the whole string. */
internal object PartDataAdapter : JsonAdapter<PartData>() {

    // A multiple of 3 bytes encodes to whole base64 groups, so the pieces join into one valid string
    private const val BYTES_PER_PIECE = 3 * 16 * 1024L
    private const val CHARS_PER_PIECE = BYTES_PER_PIECE / 3 * 4
    private const val QUOTE = '"'.code.toByte()
    private const val BACKSLASH = '\\'.code.toByte()

    override fun toJson(writer: JsonWriter, value: PartData?) {
        // An attachment that can't be opened is left out, as before, rather than failing the backup
        val input = value?.let { data -> tryOrNull { data.open() } }
        if (input == null) {
            writer.nullValue()
            return
        }

        input.source().buffer().use { source ->
            writer.valueSink().use { sink ->
                sink.writeByte(QUOTE.toInt())
                while (!source.exhausted()) {
                    // request() is false only when what's buffered is the last of the stream
                    val size = if (source.request(BYTES_PER_PIECE)) BYTES_PER_PIECE else source.buffer.size
                    sink.writeUtf8(source.readByteString(size).base64())
                }
                sink.writeByte(QUOTE.toInt())
            }
        }
    }

    override fun fromJson(reader: JsonReader): PartData {
        val path = reader.path
        val base64 = Buffer()
        val bytes = Buffer()

        fun decode(byteCount: Long) {
            val piece = base64.readUtf8(byteCount).decodeBase64()
                    ?: throw JsonDataException("Attachment isn't base64 at $path")
            bytes.write(piece)
        }

        // The raw JSON value, quotes included
        reader.nextSource().use { raw ->
            if (raw.readByte() != QUOTE) throw JsonDataException("Expected a string at $path")
            while (!raw.exhausted()) {
                val piece = raw.readByteArray(minOf(raw.buffer.size.coerceAtLeast(1), BYTES_PER_PIECE))
                // Base64 has nothing that needs escaping, but a writer may still escape "/" as "\/"
                piece.forEach { byte -> if (byte != BACKSLASH) base64.writeByte(byte.toInt()) }
                // Keep at least the closing quote back until the end
                while (base64.size > CHARS_PER_PIECE) decode(CHARS_PER_PIECE)
            }
        }

        if (base64.size == 0L || base64[base64.size - 1] != QUOTE) {
            throw JsonDataException("Unterminated string at $path")
        }
        decode(base64.size - 1)
        return PartData.of(bytes.readByteArray())
    }
}

/**
 * Reads and writes a backup file one message at a time, so a backup holding hundreds of MB of
 * photos never has to fit in memory at once (building it whole ran the app out of memory).
 *
 * The file is the same [Backup] JSON as before: writing produces exactly what
 * `moshi.adapter(Backup::class.java).indent("\t")` produced for the whole file, and reading
 * accepts anything that adapter accepted. Each message still goes through Moshi's own
 * [BackupMessage] adapter, so its keys and its defaults for missing fields are unchanged.
 * BackupJsonTest pins both directions.
 */
internal class BackupJson(moshi: Moshi) {

    private val messageAdapter = withPartData(moshi).adapter(BackupMessage::class.java)

    /** Writes the whole file, pulling each message from [messages] only when it's written. */
    fun write(sink: BufferedSink, messageCount: Int, messages: Sequence<BackupMessage>) {
        val writer = JsonWriter.of(sink)
        writer.indent = "\t"
        writer.beginObject()
        writer.name(KEY_MESSAGE_COUNT).value(messageCount.toLong())
        writer.name(KEY_MESSAGES).beginArray()
        messages.forEach { message -> messageAdapter.toJson(writer, message) }
        writer.endArray()
        writer.endObject()
        writer.flush()
    }

    /**
     * Calls [onMessage] for each message as soon as it's parsed, with its position and the
     * file's stated message count (0 if the file doesn't state one before its messages). Return
     * false from [onMessage] to stop reading. Unknown top-level keys are skipped, as before.
     * Throws on malformed JSON, after the messages before the bad spot have been handed over.
     */
    fun read(source: BufferedSource, onMessage: (message: BackupMessage, index: Int, messageCount: Int) -> Boolean) {
        val reader = JsonReader.of(source)
        var messageCount = 0
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                KEY_MESSAGE_COUNT -> messageCount = reader.nextInt()
                KEY_MESSAGES -> {
                    reader.beginArray()
                    var index = 0
                    while (reader.hasNext()) {
                        val message = messageAdapter.fromJson(reader)
                                ?: throw JsonDataException("Null message at ${reader.path}")
                        if (!onMessage(message, index++, messageCount)) return
                    }
                    reader.endArray()
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
    }

    companion object {
        // Property names of [Backup], which the whole-file adapter used as its keys.
        private const val KEY_MESSAGE_COUNT = "messageCount"
        private const val KEY_MESSAGES = "messages"

        /** [moshi] plus the adapter for [BackupPart.data], which any adapter for backup messages needs. */
        fun withPartData(moshi: Moshi): Moshi =
            moshi.newBuilder().add(PartData::class.java, PartDataAdapter.nullSafe()).build()
    }
}
