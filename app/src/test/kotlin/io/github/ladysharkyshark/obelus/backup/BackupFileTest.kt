package io.github.ladysharkyshark.obelus.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupFileTest {
    @get:Rule val folder = TemporaryFolder()

    /** Files like this one exist, so it has to stay readable as it is. */
    private val version1 =
        """
        {"obelusBackup":1,"createdAt":5,"libraryFolder":"/music","plays":[{"songKey":"key",
        "startedAt":1,"listenedMs":2,"durationMs":3,"title":"†††","artist":"Artist",
        "album":"Album","albumArtist":"Album Artist"}],"favorites":[{"songKey":"key","addedAt":4}]}
        """

    private fun gzip(text: String): ByteArray {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(text.toByteArray()) }
        return bytes.toByteArray()
    }

    private fun read(bytes: ByteArray) = readBackup(ByteArrayInputStream(bytes))

    @Test
    fun readsVersion1() {
        val expected =
            Backup(
                version = 1,
                createdAt = 5,
                libraryFolder = "/music",
                plays = listOf(SavedPlay("key", 1, 2, 3, "†††", "Artist", "Album", "Album Artist")),
                favorites = listOf(SavedFavorite("key", 4)),
            )
        assertEquals(expected, read(gzip(version1)))
    }

    @Test
    fun readsSettings() {
        val text = """{"obelusBackup":1,"createdAt":5,"settings":{"a":true,"b":-1.5,"c":"†"}}"""
        val expected =
            mapOf("a" to JsonPrimitive(true), "b" to JsonPrimitive(-1.5), "c" to JsonPrimitive("†"))
        val settings = read(gzip(text)).settings
        assertEquals(expected.mapValues { it.value.content }, settings.mapValues { it.value.content })
    }

    @Test
    fun skipsWhatLaterVersionsAdd() {
        val later = """{"obelusBackup":1,"createdAt":5,"playlists":[{"name":"Mine"}]}"""
        assertEquals(Backup(version = 1, createdAt = 5), read(gzip(later)))
    }

    @Test
    fun refusesWhatItWouldMisunderstand() {
        val newer = """{"obelusBackup":2,"createdAt":"another format"}"""
        assertThrows(NewerBackupException::class.java) { read(gzip(newer)) }
    }

    @Test
    fun refusesOtherFiles() {
        assertThrows(IOException::class.java) { read("a text".toByteArray()) }
        assertThrows(EOFException::class.java) { read(ByteArray(0)) }
        assertThrows(IllegalArgumentException::class.java) { read(gzip("a text")) }
        assertThrows(IllegalArgumentException::class.java) { read(gzip("""{"plays":[]}""")) }
    }

    @Test
    fun followsPathsToAnotherMusicFolder() {
        val old = folder.newFolder("Music").path
        val still = File(old, "still here.opus").apply { createNewFile() }.path
        assertEquals("/sd/a/b.opus", movedKey("$old/a/b.opus", old, "/sd"))
        assertEquals("the file is still there", still, movedKey(still, old, "/sd"))
        assertEquals("a MusicBrainz ID", "0b9ab1c5", movedKey("0b9ab1c5", old, "/sd"))
        assertEquals("only a similar folder", "$old 2/b.opus", movedKey("$old 2/b.opus", old, "/sd"))
        assertEquals("the same folder", "$old/b.opus", movedKey("$old/b.opus", old, old))
        assertEquals("no folder yet", "$old/b.opus", movedKey("$old/b.opus", old, null))
    }
}
