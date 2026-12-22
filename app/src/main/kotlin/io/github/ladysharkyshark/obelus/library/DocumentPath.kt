package io.github.ladysharkyshark.obelus.library

import android.os.Environment
import java.io.File

/**
 * The path behind what Android's file picker calls a document: "primary:Music" or, on a memory card,
 * "1234-ABCD:Music". Null for anything else, such as cloud storage.
 */
fun documentPath(id: String): File? {
    val (volume, path) = id.split(':', limit = 2).takeIf { it.size == 2 } ?: return null
    val root =
        if (volume == "primary") Environment.getExternalStorageDirectory()
        else File("/storage/$volume")
    return File(root, path)
}
