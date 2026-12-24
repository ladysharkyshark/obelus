package io.github.ladysharkyshark.obelus.backup

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import io.github.ladysharkyshark.obelus.AutoBackupPeriod
import io.github.ladysharkyshark.obelus.Log
import io.github.ladysharkyshark.obelus.Settings
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What automatic backups remember. Times are in milliseconds since 1970. */
@Serializable
data class AutoBackupState(
    /** Where the rest is about. Everything starts over in another folder. */
    val folder: String? = null,
    val savedAt: Long? = null,
    /** Later than [savedAt] if there was nothing new to save. */
    val checkedAt: Long? = null,
    /** Null once it works again. */
    val failedAt: Long? = null,
    /** Identifies what the newest file holds. */
    val content: String = "",
    /**
     * The files that this installation made, oldest first. No others are ever deleted, because they
     * can be from another phone, or saved by hand.
     */
    val files: List<String> = emptyList(),
    /** The file that is being written, or was when something went wrong. */
    val unfinished: String? = null,
)

/** Saves backups by itself, in a folder chosen with Android's folder picker. */
class AutoBackup(
    private val resolver: ContentResolver,
    private val backups: Backups,
    private val settings: Settings,
    stateFile: File,
) {
    val state: DataStore<AutoBackupState> =
        DataStoreFactory.create(
            StateSerializer,
            ReplaceFileCorruptionHandler { AutoBackupState() },
        ) {
            stateFile
        }

    /** Whether backups are switched on, but don't work. */
    val needsAttention: Flow<Boolean> =
        combine(settings.autoBackup, settings.autoBackupFolder, state.data) { period, folder, state ->
            period != AutoBackupPeriod.Never && (folder == null || state.failedAt != null)
        }

    /** One at a time. */
    private val mutex = Mutex()

    suspend fun runIfDue(today: LocalDate = LocalDate.now()) = mutex.withLock {
        val folder = settings.autoBackupFolder.first() ?: return@withLock
        val last = state.data.first()
        val lastDay =
            last.checkedAt?.let {
                Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
            }
        val isNew = last.folder != folder || last.failedAt != null
        if (settings.autoBackup.first().isDue(if (isNew) null else lastDay, today)) backUp(folder)
    }

    suspend fun run() = mutex.withLock { settings.autoBackupFolder.first()?.let { backUp(it) } }

    private suspend fun backUp(folder: String) =
        withContext(Dispatchers.IO) {
            val bytes = ByteArrayOutputStream()
            val backup = backups.write(bytes)
            val content =
                MessageDigest.getInstance("SHA-256")
                    .digest(Json.encodeToString(backup.copy(createdAt = 0)).toByteArray())
                    .toHexString()
            val old = state.data.first().takeIf { it.folder == folder } ?: AutoBackupState(folder)
            old.unfinished?.let(::delete)

            val isSaved = content == old.content && old.files.lastOrNull()?.let(::exists) == true
            if (isSaved) {
                state.updateData {
                    old.copy(checkedAt = backup.createdAt, failedAt = null, unfinished = null)
                }
                return@withContext
            }

            val file = create(folder, "obelus-auto-${LocalDate.now()}.json.gz")
            if (file != null) state.updateData { old.copy(unfinished = file) }
            if (file == null || !write(file, bytes.toByteArray())) {
                file?.let(::delete)
                state.updateData { old.copy(failedAt = backup.createdAt, unfinished = file) }
                return@withContext
            }
            // A deleted file can come back under the same address.
            val files = old.files - file + file
            val keep = settings.autoBackupKeep.first()
            val extra = if (keep == 0) emptyList() else files.dropLast(keep)
            state.updateData {
                AutoBackupState(
                    folder = folder,
                    savedAt = backup.createdAt,
                    checkedAt = backup.createdAt,
                    content = content,
                    files = files - extra.toSet(),
                )
            }
            extra.forEach(::delete)
        }

    private fun create(folder: String, name: String): String? =
        attempt("create $name") {
            DocumentsContract.createDocument(
                    resolver,
                    folderDocument(folder),
                    "application/gzip",
                    name,
                )
                ?.toString()
        }

    private fun write(file: String, bytes: ByteArray): Boolean =
        attempt("write") {
            val output =
                resolver.openOutputStream(file.toUri(), "wt") ?: throw FileNotFoundException()
            output.use { it.write(bytes) }
            true
        } ?: false

    private fun exists(file: String): Boolean =
        attempt("find the last file") { resolver.displayName(file.toUri()) } != null

    private fun delete(file: String) {
        attempt("delete an old file") { DocumentsContract.deleteDocument(resolver, file.toUri()) }
    }

    /** The folder belongs to another app, which can throw almost anything. */
    private fun <T> attempt(what: String, block: () -> T): T? =
        try {
            block()
        } catch (e: IOException) {
            Log.w("AutoBackup", "Can't $what", e)
            null
        } catch (e: RuntimeException) {
            Log.w("AutoBackup", "Can't $what", e)
            null
        }
}

/** The document behind a [folder] from Android's folder picker. */
fun folderDocument(folder: String): Uri {
    val tree = folder.toUri()
    return DocumentsContract.buildDocumentUriUsingTree(
        tree,
        DocumentsContract.getTreeDocumentId(tree),
    )
}

/** Null if there is no such document. */
fun ContentResolver.displayName(document: Uri): String? =
    query(document, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }

private object StateSerializer : Serializer<AutoBackupState> {
    private val json = Json { ignoreUnknownKeys = true }

    override val defaultValue = AutoBackupState()

    override suspend fun readFrom(input: InputStream): AutoBackupState =
        try {
            json.decodeFromString(input.readBytes().decodeToString())
        } catch (e: SerializationException) {
            throw CorruptionException("Not a state", e)
        }

    override suspend fun writeTo(t: AutoBackupState, output: OutputStream) =
        output.write(json.encodeToString(t).encodeToByteArray())
}
