package io.github.mirageyep.personalagent.core.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Writes text to a document the user picked. False when that fails. */
suspend fun Context.writeText(uri: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
    try {
        contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } != null
    } catch (e: IOException) {
        false
    } catch (e: SecurityException) {
        false
    }
}

fun Context.shareText(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, null))
}

/**
 * A text on its way into a file that the user is still choosing. It is written here and not in the page, because the page
 * may be gone when Android comes back with the file: after a rotation, or behind the app lock.
 */
class PendingText : ViewModel() {
    var text: String? = null

    /** Writes the text to [uri]. Without it, Android ended Cupcake meanwhile: the file is empty and is deleted again. */
    fun save(context: Context, uri: Uri, onResult: (Boolean) -> Unit) {
        val waiting = text
        text = null
        val app = context.applicationContext
        viewModelScope.launch {
            if (waiting == null) app.deleteDocument(uri)
            onResult(waiting != null && app.writeText(uri, waiting))
        }
    }
}

/** Deletes a document that the user just created and that stayed empty. Not every place allows it. */
suspend fun Context.deleteDocument(uri: Uri): Boolean = withContext(Dispatchers.IO) {
    runCatching { DocumentsContract.deleteDocument(contentResolver, uri) }.getOrDefault(false)
}

/** Returns a function that asks where to save a text file and writes it there. */
@Composable
fun rememberTextExport(mimeType: String, onResult: (Boolean) -> Unit): (fileName: String, text: String) -> Unit {
    val context = LocalContext.current
    val currentOnResult by rememberUpdatedState(onResult)
    val pending = viewModel<PendingText>(key = mimeType)
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mimeType)) { uri ->
            if (uri == null) pending.text = null else pending.save(context, uri) { currentOnResult(it) }
        }
    return { fileName, text ->
        pending.text = text
        launcher.launch(fileName)
    }
}
