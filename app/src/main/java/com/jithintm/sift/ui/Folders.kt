package com.jithintm.sift.ui

import androidx.compose.material3.Text
import androidx.compose.material.icons.filled.Email
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class Pdf(val uri: Uri, val name: String, val size: Long, val changed: Long)

/** What a file is remembered by, to mark the ones already added. */
fun fileKey(name: String, size: Long) = "$name|$size"

fun Context.fileKey(uri: Uri): String? = runCatching {
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
        if (it.moveToFirst()) fileKey(it.getString(0), it.getLong(1)) else null
    }
}.getOrNull()

/** The PDFs directly in a chosen folder. A folder since deleted or moved simply has none. */
private fun Context.pdfs(tree: Uri): List<Pdf> = runCatching {
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_MIME_TYPE)
    contentResolver.query(children, columns, null, null, null)?.use { c ->
        buildList {
            while (c.moveToNext()) if (c.getString(4) == "application/pdf")
                add(Pdf(DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)), c.getString(1), c.getLong(2), c.getLong(3)))
        }
    }
}.getOrNull().orEmpty()

private fun folderName(tree: Uri) = DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifEmpty { "Storage" }

/** Google Pay puts the dates it covers in the file's name. */
private val gpay = Regex("""gpay_statement_(\d{8})_(\d{8}).*""", RegexOption.IGNORE_CASE)

private fun describe(file: Pdf): String {
    val stamp = DateTimeFormatter.BASIC_ISO_DATE
    gpay.matchEntire(file.name)?.destructured?.let { (from, to) ->
        runCatching { return "Google Pay · ${shortDay(LocalDate.parse(from, stamp))} – ${day(LocalDate.parse(to, stamp))}" }
    }
    return "Saved ${day(Instant.ofEpochMilli(file.changed).atZone(ZoneId.systemDefault()).toLocalDate())}"
}

/** Adds a folder to look in, keeping the right to read it after a restart. */
@Composable
fun rememberFolderPicker(model: AppModel): () -> Unit {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let {
            context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            model.changeFolders(model.folders + it.toString())
        }
    }
    return { pick.launch(null) }
}

/** The statements in the chosen folders, newest first, and nothing else. */
@Composable
fun FilesPanel(model: AppModel, browse: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val add = rememberFolderPicker(model)
    var files by remember { mutableStateOf<List<Pdf>?>(null) }
    // Read again on coming back, so a statement just downloaded in the bank's app is there.
    var visit by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { visit++; onPauseOrDispose {} }
    LaunchedEffect(model.folders, visit) {
        files = withContext(Dispatchers.IO) { model.folders.flatMap { context.pdfs(Uri.parse(it)) }.sortedByDescending { it.changed } }
    }
    Panel("Add a statement", close) {
        if (model.mailFound.isNotEmpty()) {
            Label("From your email")
            model.mailFound.take(12).forEach { a ->
                Option(a.name, { close(); model.openMail(a) }, sub = "${a.from} · ${day(a.date)}", icon = Icons.Default.Email)
            }
            Soft({ model.clearMail() }) { Text("Clear this list") }
        }
        // Above the list, so a full folder doesn't bury them.
        val reading = files == null
        if (model.folders.isNotEmpty()) Option(if (reading) "Reading folders…" else "Refresh", { files = null; visit++ }, icon = Icons.Default.Refresh)
        Option("Browse all files", { close(); browse() }, icon = Icons.Default.FolderOpen)
        Option("Add another folder", add, icon = Icons.Default.CreateNewFolder)
        if (model.folders.isNotEmpty()) files?.let { found ->
            if (found.isEmpty()) Note("No PDFs in your folders yet.")
            val seen = model.prefs.seen
            found.take(40).forEach { f ->
                val added = fileKey(f.name, f.size) in seen
                Option(f.name, { close(); model.read(f.uri) }, sub = describe(f) + if (added) " · added" else "", icon = Icons.Default.PictureAsPdf)
            }
        }
    }
}

/** The newest file in the folders that hasn't been added and is newer than anything imported. */
@Composable
fun newInFolder(model: AppModel): Pdf? {
    val context = LocalContext.current
    val since = model.view.coverage.end ?: return null
    var found by remember { mutableStateOf<Pdf?>(null) }
    var visit by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { visit++; onPauseOrDispose {} }
    LaunchedEffect(model.folders, model.view, visit) {
        found = withContext(Dispatchers.IO) {
            val seen = model.prefs.seen
            model.folders.flatMap { context.pdfs(Uri.parse(it)) }
                .filter { fileKey(it.name, it.size) !in seen && Instant.ofEpochMilli(it.changed).atZone(ZoneId.systemDefault()).toLocalDate().isAfter(since) }
                .maxByOrNull { it.changed }
        }
    }
    return found
}

/** The folders, as shown in Settings. */
@Composable
fun FolderSettings(model: AppModel) {
    val add = rememberFolderPicker(model)
    Label("Statement folders")
    Note("Pick where your bank app saves statements, and Add PDF lists just those. Android doesn't allow the Download folder itself.")
    model.folders.forEach { Option(folderName(Uri.parse(it)), { model.changeFolders(model.folders - it) }, sub = "Tap to remove", icon = Icons.Default.Folder) }
    Option("Add a folder", add, icon = Icons.Default.CreateNewFolder)
}
