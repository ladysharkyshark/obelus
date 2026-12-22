package io.github.ladysharkyshark.obelus.ui

import android.content.res.Resources
import androidx.annotation.RawRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.ui.compose.m3.LibrariesContainer
import io.github.ladysharkyshark.obelus.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Most licenses ask for their text to come with the app. */
@Composable
fun LicensesScreen(back: () -> Unit) {
    val resources = LocalResources.current
    val libraries by
        produceState<Libs?>(null) {
            value = withContext(Dispatchers.IO) { loadLibraries(resources) }
        }

    Column {
        BackHeader(back, stringResource(R.string.licenses))
        LibrariesContainer(libraries, contentPadding = PaddingValues(bottom = pagePadding))
    }
}

/** What is inside the app: the libraries found by Gradle, and those listed by licenses.sh. */
fun loadLibraries(resources: Resources): Libs {
    fun read(@RawRes list: Int) =
        Libs.Builder()
            .withJson(resources.openRawResource(list).bufferedReader().use { it.readText() })
            .build()
            .libraries

    val libraries =
        (read(R.raw.aboutlibraries) + read(R.raw.rust_libraries))
            .map { library ->
                // Gradle only knows the names of licenses. The texts are from licenses/gradle.
                library.copy(
                    licenses =
                        library.licenses.filterTo(mutableSetOf()) {
                            !it.licenseContent.isNullOrBlank()
                        }
                )
            }
            .sortedBy { it.name.lowercase() }
    return Libs(libraries, libraries.flatMapTo(mutableSetOf()) { it.licenses })
}
