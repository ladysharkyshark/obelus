package io.github.ladysharkyshark.obelus.ui

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.obelus
import java.io.File
import kotlinx.coroutines.launch

@Composable
fun AccessScreen() {
    val context = LocalContext.current
    SetupPage(
        icon = R.drawable.ic_album,
        title = stringResource(R.string.welcome),
        text = stringResource(R.string.access_reason),
    ) {
        Button(
            onClick = {
                // Android has no dialog for this permission, only a switch in its settings.
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        "package:${context.packageName}".toUri(),
                    )
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.allow_access))
        }
    }
}

@Composable
fun FolderScreen() {
    val app = LocalContext.current.obelus
    val chooseFolder = rememberFolderChooser()
    val music = remember {
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
    }
    SetupPage(
        icon = R.drawable.ic_folder_open,
        title = stringResource(R.string.choose_folder_title),
        text = stringResource(R.string.choose_folder_reason),
    ) {
        Button(
            onClick = { app.scope.launch { app.settings.libraryFolder.set(music.path) } },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.use_folder, music.name))
        }
        OutlinedButton(onClick = chooseFolder, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.choose_other_folder))
        }
    }
}

@Composable
private fun SetupPage(icon: Int, title: String, text: String, buttons: @Composable () -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        modifier =
            Modifier.fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(32.dp),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(64.dp),
        )
        Text(title, style = MaterialTheme.typography.headlineLarge)
        Text(text, style = MaterialTheme.typography.bodyLarge)
        buttons()
    }
}

/** Returns a function that opens Android's folder picker and makes the choice the library. */
@Composable
fun rememberFolderChooser(): () -> Unit {
    val context = LocalContext.current
    val app = context.obelus
    val picker =
        rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
            val folder = uri?.let(::folderPath)
            if (folder != null) {
                app.scope.launch { app.settings.libraryFolder.set(folder.path) }
            } else if (uri != null) {
                Toast.makeText(context, R.string.folder_unusable, Toast.LENGTH_LONG).show()
            }
        }
    return { picker.launch(null) }
}

/**
 * The path behind a picked folder. The picker only knows documents such as "primary:Music" or, on a
 * memory card, "1234-ABCD:Music". Cloud storage has no path.
 */
private fun folderPath(uri: Uri): File? {
    if (uri.authority != "com.android.externalstorage.documents") return null
    val (volume, path) =
        DocumentsContract.getTreeDocumentId(uri).split(':', limit = 2).takeIf { it.size == 2 }
            ?: return null
    val root =
        if (volume == "primary") Environment.getExternalStorageDirectory()
        else File("/storage/$volume")
    return File(root, path).takeIf { it.isDirectory }
}
