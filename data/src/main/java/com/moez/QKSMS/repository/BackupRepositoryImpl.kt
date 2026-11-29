/*
 * Copyright (C) 2017 Moez Bhatti <moez.bhatti@gmail.com>
 *
 * This file is part of QKSMS.
 *
 * QKSMS is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * QKSMS is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with QKSMS.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.octoshrimpy.quik.repository

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Telephony
import androidx.core.content.contentValuesOf
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.android.mms.dom.smil.parser.SmilXmlSerializer
import com.google.android.mms.ContentType
import com.google.android.mms.pdu_alt.CharacterSets
import com.google.android.mms.pdu_alt.EncodedStringValue
import com.google.android.mms.pdu_alt.PduBody
import com.google.android.mms.pdu_alt.PduPart
import com.google.android.mms.pdu_alt.PduPersister
import com.google.android.mms.pdu_alt.RetrieveConf
import com.google.android.mms.pdu_alt.SendReq
import com.google.android.mms.smil.SmilHelper
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import dev.octoshrimpy.quik.common.util.extensions.now
import dev.octoshrimpy.quik.model.BackupFile
import dev.octoshrimpy.quik.model.Conversation
import dev.octoshrimpy.quik.model.Message
import dev.octoshrimpy.quik.model.MmsPart
import dev.octoshrimpy.quik.util.Preferences
import dev.octoshrimpy.quik.util.tryOrNull
import dev.octoshrimpy.quik.db.FoxholeDatabase
import dev.octoshrimpy.quik.db.Relations
import okio.buffer
import okio.sink
import okio.source
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.Timer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.schedule

@Singleton
class BackupRepositoryImpl @Inject constructor(
    private val context: Context,
    private val moshi: Moshi,
    private val prefs: Preferences,
    private val syncRepo: SyncRepository,
    private val database: FoxholeDatabase,
    private val relations: Relations
) : BackupRepository {

    /**
     * The shape of a backup file. [BackupJson] reads and writes it one message at a time rather
     * than through this class, but the keys and order are the same.
     */
    @JsonClass(generateAdapter = true)
    data class Backup(
        val messageCount: Int = 0,
        val messages: List<BackupMessage> = listOf()
    )

    /**
     * Simpler version of [Backup] which allows us to read certain fields from the backup without
     * needing to parse the entire file
     */
    @JsonClass(generateAdapter = true)
    data class BackupMetadata(
        val messageCount: Int = 0
    )

    @JsonClass(generateAdapter = true)
    data class BackupMessage(
        val type: Int,
        val address: String,
        val date: Long,
        val dateSent: Long,
        val read: Boolean,
        val status: Int,
        val body: String,
        val protocol: Int,
        val serviceCenter: String?,
        val locked: Boolean,
        val subId: Int,
        // MMS only - absent/empty for SMS, in which case the fields above are used as before.
        val isMms: Boolean = false,
        val mmsSubject: String? = null,
        val mmsRecipients: List<String> = listOf(),
        val mmsParts: List<BackupPart> = listOf()
    )

    /**
     * One MMS attachment/text part. Binary parts (images, video, audio) carry their bytes
     * base64-encoded in [data]; text/SMIL parts carry their content in [text] instead, so the
     * (usually much larger) [data] field is left null for them. [data] needs the adapter from
     * [BackupJson.withPartData].
     */
    @JsonClass(generateAdapter = true)
    data class BackupPart(
        val contentType: String,
        val name: String?,
        val text: String?,
        val data: PartData?
    )

    // Where progress is reported. Progress classes aren't data classes, so each new value is distinct
    private val backupProgress = MutableStateFlow<BackupRepository.Progress>(BackupRepository.Progress.Idle())
    private val restoreProgress = MutableStateFlow<BackupRepository.Progress>(BackupRepository.Progress.Idle())

    @Volatile private var stopFlag: Boolean = false

    private fun getDefaultBackupPath(): String {
        return "${Environment.getExternalStorageDirectory()}/FoxholeMessages/Backups"
    }

    override fun getBackupDocumentTree(): DocumentFile? {
        return prefs.backupDirectory.get()
                .takeIf { uri -> uri != Uri.EMPTY }
                ?.let { uri -> DocumentFile.fromTreeUri(context, uri) }
                ?.takeIf { dir -> dir.exists() && dir.canRead() && dir.canWrite() }
    }

    override fun getBackupPathUriForPicker(): Uri {
        return prefs.backupDirectory.get().takeIf { uri -> uri != Uri.EMPTY }
                ?: getDefaultBackupPath().toUri()
    }

    override fun persistBackupDirectory(directory: Uri) {
        context.contentResolver.takePersistableUriPermission(directory,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        prefs.backupDirectory.set(directory)

        Timber.v("Updated backup directory: $directory")
    }

    override fun performBackup() {
        // If a backup or restore is already running, don't do anything
        if (isBackupOrRestoreRunning()) return

        var backupFile: DocumentFile? = null
        var failed = false
        try {
            val timestamp = SimpleDateFormat("yyyyMMddHHmmss", Locale.getDefault()).format(now())
            backupFile = getBackupDocumentTree()?.createFile("application/json", "backup-$timestamp.json")
            val outputStream = backupFile?.let { file -> context.contentResolver.openOutputStream(file.uri) }
                    ?: throw Exception("Failed to open output stream")

            outputStream.sink().buffer().use { sink ->
                run {
                    val messages = database.messageDao().allOldestFirst()
                    val messageCount = messages.size

                    // MMS doesn't track its own recipient list per-message (Message.address is just
                    // the sender), so fall back to the parent conversation's current recipients -
                    // same as how the rest of the app already treats "the conversation" as the group
                    // of people.
                    val conversationRecipients = relations.conversations(database.conversationDao().all())
                            .associate { conversation ->
                                conversation.id to conversation.recipients.map { recipient -> recipient.address }
                            }

                    // Lazy, so each message (and its attachments) is converted only as it's written
                    // and can be freed before the next one is read.
                    val backupMessages = messages.asSequence().mapIndexed { index, message ->
                        backupProgress.tryEmit(BackupRepository.Progress.Running(messageCount, index))
                        // Parts are loaded one message at a time, as the message is written
                        if (message.isMms()) message.parts = database.mmsPartDao().forMessage(message.contentId)
                        messageToBackupMessage(message, conversationRecipients[message.threadId] ?: listOf())
                    }

                    BackupJson(moshi).write(sink, messageCount, backupMessages)
                }

                // Indeterminate while the last of the file is flushed out
                backupProgress.tryEmit(BackupRepository.Progress.Saving())
            }
        } catch (e: Throwable) {
            // Throwable, not Exception: running out of memory is an Error, and missing it left a
            // half-written file and the screen stuck on "Backing up messages" (fork, 2026-11-29)
            Timber.w(e)
            // A half-written backup would only fail later, at restore time
            backupFile?.let { file -> tryOrNull { file.delete() } }
            failed = true
        }

        // Show the outcome, then go back to Idle. A failure stays up longer so it isn't missed.
        backupProgress.tryEmit(if (failed) BackupRepository.Progress.Failed() else BackupRepository.Progress.Finished())
        Timer().schedule(if (failed) 4000L else 1000L) { backupProgress.tryEmit(BackupRepository.Progress.Idle()) }
    }

    private fun messageToBackupMessage(message: Message, recipients: List<String>): BackupMessage = BackupMessage(
            type = message.boxId,
            address = message.address,
            date = message.date,
            dateSent = message.dateSent,
            read = message.read,
            status = message.deliveryStatus,
            body = message.body,
            protocol = 0,
            serviceCenter = null,
            locked = message.locked,
            subId = message.subId,
            isMms = message.isMms(),
            mmsSubject = message.subject.takeIf { it.isNotBlank() },
            mmsRecipients = recipients,
            mmsParts = message.parts
                    // The SMIL part is just a layout description for the parts below it - it's
                    // regenerated fresh from those parts on restore, same as when composing a
                    // new MMS, so there's no need to carry it through the backup file.
                    .filter { part -> part.type != ContentType.APP_SMIL }
                    .map(::mmsPartToBackupPart)
    )

    private fun mmsPartToBackupPart(part: MmsPart): BackupPart {
        val isBinary = part.type.startsWith("image")
                || part.type.startsWith("video")
                || part.type.startsWith("audio")

        // Opened only as the part is written, and copied into the file a piece at a time
        val data = if (isBinary) {
            PartData {
                context.contentResolver.openInputStream(part.getUri())
                        ?: throw FileNotFoundException("Can't open ${part.getUri()}")
            }
        } else null

        return BackupPart(
                contentType = part.type,
                name = part.name,
                text = part.text,
                data = data
        )
    }

    override fun getBackupProgress(): StateFlow<BackupRepository.Progress> = backupProgress

    @SuppressLint("Recycle") // InputStream is closed by Okio BufferedSource
    override fun parseBackup(uri: Uri): BackupFile {
        val adapter = moshi.adapter(BackupMetadata::class.java)

        val file = DocumentFile.fromSingleUri(context, uri)
                ?: throw IllegalArgumentException("Couldn't open backup file")

        val metadata = context.contentResolver.openInputStream(file.uri)
                ?.source()
                ?.buffer()
                ?.use(adapter::fromJson)
                ?: throw IllegalArgumentException("Couldn't parse backup file")

        return BackupFile(file.lastModified(), metadata.messageCount)
    }

    override fun performRestore(uri: Uri) {
        // If a backupFile or restore is already running, don't do anything
        if (isBackupOrRestoreRunning()) return

        restoreProgress.tryEmit(BackupRepository.Progress.Parsing())

        var messageCount = 0
        var errorCount = 0
        var skippedCount = 0
        var stopped = false

        // What's already on the phone, so restoring doesn't create a second copy of each message.
        // The app's own copy mirrors the system store (trashed messages included, since Trash
        // doesn't remove them from it), and the keys match what messageToBackupMessage writes.
        val alreadyPresent = RestoreDuplicates(database.messageDao().all().map { message ->
            RestoreDuplicates.key(message.isMms(), message.boxId, message.address, message.date, message.body)
        })

        // Each message is restored as soon as it's parsed, so only one is held in memory at a time
        try {
            DocumentFile.fromSingleUri(context, uri)
                    ?.let { file -> context.contentResolver.openInputStream(file.uri) }
                    ?.source()
                    ?.buffer()
                    ?.use { source ->
                        BackupJson(moshi).read(source) { message, index, declaredCount ->
                            if (stopFlag) {
                                stopFlag = false
                                stopped = true
                                return@read false
                            }

                            messageCount = index + 1
                            restoreProgress.tryEmit(BackupRepository.Progress.Running(
                                    maxOf(declaredCount, messageCount), index))

                            try {
                                val key = RestoreDuplicates.key(
                                        message.isMms, message.type, message.address, message.date, message.body)
                                if (alreadyPresent.isAlreadyPresent(key)) skippedCount++
                                else restoreMessage(message)
                            } catch (e: Throwable) {
                                // Including running out of memory on one huge attachment: skip
                                // that message rather than ending the whole restore
                                Timber.w(e)
                                errorCount++
                            }
                            true
                        }
                    }
        } catch (e: Throwable) {
            // The file is unreadable from this point on. Messages before it are already in the
            // system provider, so carry on to the sync below rather than leaving them out of the app.
            Timber.w(e, "Backup file unreadable after $messageCount messages")
        }

        if (stopped) {
            restoreProgress.tryEmit(BackupRepository.Progress.Idle())
            return
        }

        Timber.i("Restore: $messageCount messages in file, $skippedCount already on the phone and skipped")

        if (errorCount > 0) {
            Timber.w(Exception("Failed to backup $errorCount/$messageCount messages"))
        }

        // Sync the messages
        restoreProgress.tryEmit(BackupRepository.Progress.Syncing())
        syncRepo.syncMessages()

        // Mark the task finished, and set it as Idle a second later
        restoreProgress.tryEmit(BackupRepository.Progress.Finished())
        Timer().schedule(1000) { restoreProgress.tryEmit(BackupRepository.Progress.Idle()) }
    }

    private fun restoreMessage(message: BackupMessage) {
        if (message.isMms) {
            restoreMmsMessage(message)
            return
        }

        val values = contentValuesOf(
                Telephony.Sms.TYPE to message.type,
                Telephony.Sms.ADDRESS to message.address,
                Telephony.Sms.DATE to message.date,
                Telephony.Sms.DATE_SENT to message.dateSent,
                Telephony.Sms.READ to message.read,
                Telephony.Sms.SEEN to 1,
                Telephony.Sms.STATUS to message.status,
                Telephony.Sms.BODY to message.body,
                Telephony.Sms.PROTOCOL to message.protocol,
                Telephony.Sms.SERVICE_CENTER to message.serviceCenter,
                Telephony.Sms.LOCKED to message.locked
        )

        if (prefs.canUseSubId.get()) {
            values.put(Telephony.Sms.SUBSCRIPTION_ID, message.subId)
        }

        context.contentResolver.insert(Telephony.Sms.CONTENT_URI, values)
    }

    /**
     * Reconstructs and persists an MMS message via [PduPersister] - the same mechanism this app's
     * real incoming-MMS pipeline already relies on (see PushReceiver.java/DownloadManager.java) -
     * rather than hand-writing rows into the MMS content provider's tables directly.
     */
    private fun restoreMmsMessage(message: BackupMessage) {
        val subId = if (prefs.canUseSubId.get()) message.subId else -1
        val persister = PduPersister.getPduPersister(context)
        val body = buildPduBody(message.mmsParts)

        if (message.type == Telephony.Mms.MESSAGE_BOX_INBOX) {
            val pdu = RetrieveConf()
            pdu.setContentType(ContentType.MMS_MESSAGE.toByteArray())
            pdu.setFrom(EncodedStringValue(message.address))
            message.mmsRecipients.forEach { address -> pdu.addTo(EncodedStringValue(address)) }
            message.mmsSubject?.let { subject -> pdu.setSubject(EncodedStringValue(subject)) }
            pdu.setDate(message.date / 1000)
            pdu.setBody(body)

            persister.persist(pdu, Uri.parse("content://mms/inbox"), true, true, null, subId)
        } else {
            val pdu = SendReq()
            message.mmsRecipients.forEach { address -> pdu.addTo(EncodedStringValue(address)) }
            message.mmsSubject?.let { subject -> pdu.setSubject(EncodedStringValue(subject)) }
            pdu.setDate(message.date / 1000)
            pdu.setBody(body)

            val box = when (message.type) {
                Telephony.Mms.MESSAGE_BOX_DRAFTS -> "content://mms/drafts"
                Telephony.Mms.MESSAGE_BOX_OUTBOX -> "content://mms/outbox"
                else -> "content://mms/sent"
            }
            persister.persist(pdu, Uri.parse(box), true, true, null, subId)
        }
    }

    /**
     * Builds a fresh [PduBody] from backed-up parts, regenerating the SMIL layout part the same
     * way a new outgoing MMS is composed (see Transaction.java's buildPdu) rather than trying to
     * preserve the original SMIL, which isn't carried through the backup file.
     */
    private fun buildPduBody(parts: List<BackupPart>): PduBody {
        val body = PduBody()

        parts.forEachIndexed { index, part ->
            val pduPart = PduPart()
            pduPart.setContentType(part.contentType.toByteArray())

            val filename = part.name ?: "part$index"
            pduPart.setName(filename.toByteArray())
            pduPart.setContentLocation(filename.toByteArray())
            if (part.contentType.startsWith("text")) {
                pduPart.setCharset(CharacterSets.UTF_8)
            }

            val contentId = filename.substringBeforeLast(".", filename)
            pduPart.setContentId(contentId.toByteArray())

            val data = part.data?.bytes() ?: (part.text ?: "").toByteArray()
            pduPart.setData(data)

            body.addPart(pduPart)
        }

        val out = ByteArrayOutputStream()
        SmilXmlSerializer.serialize(SmilHelper.createSmilDocument(body), out)
        val smilPart = PduPart()
        smilPart.setContentId("smil".toByteArray())
        smilPart.setContentLocation("smil.xml".toByteArray())
        smilPart.setContentType(ContentType.APP_SMIL.toByteArray())
        smilPart.setData(out.toByteArray())
        body.addPart(0, smilPart)

        return body
    }

    override fun getRestoreProgress(): StateFlow<BackupRepository.Progress> = restoreProgress

    override fun stopRestore() {
        stopFlag = true
    }

    private fun isBackupOrRestoreRunning(): Boolean {
        return backupProgress.value.running || restoreProgress.value.running
    }

}