package io.github.ladysharkyshark.obelus

import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android's log, with a copy in a file for the page that shows it, because all apps share Android's own
 * and soon overwrite it. Never pass anything secret to it.
 */
object Log {
    /** There are two files, so that half of the log is left when a new one begins. */
    private const val MAX_BYTES = 256 * 1024L

    /** Null in tests on the PC. */
    private var directory: File? = null
    private val file
        get() = File(directory, "log.txt")

    private val olderFile
        get() = File(directory, "older log.txt")

    private val mutableChanges = MutableStateFlow(0)

    /** A different number after every change of the log. */
    val changes: StateFlow<Int> = mutableChanges.asStateFlow()

    /** Keeps a copy in [directory] from now on, also of the error when the app crashes. */
    fun start(directory: File) {
        directory.mkdirs()
        this.directory = directory
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Android writes it to its own log.
            write('E', "Crash", error.stackTraceToString())
            next?.uncaughtException(thread, error)
        }
    }

    fun i(tag: String, message: String) {
        android.util.Log.i(tag, message)
        write('I', tag, message)
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        android.util.Log.w(tag, message, error)
        write('W', tag, listOfNotNull(message, error?.stackTraceToString()).joinToString("\n"))
    }

    @Synchronized
    private fun write(level: Char, tag: String, message: String) {
        if (directory == null) return
        val time = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
        val line = "${DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(time)} $level $tag: "
        try {
            if (file.length() > MAX_BYTES) file.renameTo(olderFile)
            // Indented, so that every entry is a line that starts with a digit.
            file.appendText(line + message.trimEnd().replace("\n", "\n  ") + "\n")
        } catch (_: IOException) {
            // Such as when the phone is full. The message is still in Android's log.
        }
        mutableChanges.value++
    }

    /** Everything that is left, oldest first. An entry can have several lines. */
    @Synchronized
    fun entries(): List<String> {
        val entries = mutableListOf<String>()
        for (line in listOf(olderFile, file).filter { it.exists() }.flatMap { it.readLines() }) {
            if (line.startsWith("  ") && entries.isNotEmpty()) entries += entries.removeLast() + "\n$line"
            else entries += line
        }
        return entries
    }

    @Synchronized
    fun clear() {
        olderFile.delete()
        file.delete()
        mutableChanges.value++
    }
}
