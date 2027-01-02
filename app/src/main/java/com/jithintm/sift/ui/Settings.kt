package com.jithintm.sift.ui

import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Category
import androidx.compose.ui.text.font.FontWeight
import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jithintm.sift.core.*
import com.jithintm.sift.data.Backup
import com.jithintm.sift.data.CrashLog
import com.jithintm.sift.extras.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Toggle(name: String, sub: String?, on: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(name); sub?.let { Note(it) } }
        Flip(on, change)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(model: AppModel, applyWindowFlags: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = model.prefs
    var lock by remember { mutableStateOf(prefs.lock) }
    var hide by remember { mutableStateOf(prefs.hideRecents) }
    var remind by remember { mutableStateOf(prefs.remindBills) }
    var keep by remember { mutableStateOf(prefs.rememberPasswords) }
    var message by remember { mutableStateOf<String?>(null) }
    var backupPassword by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<ByteArray?>(null) }
    var word by remember { mutableStateOf("") }
    var wordCategory by remember { mutableStateOf("Food") }
    var showRules by remember { mutableStateOf(false) }
    var findRule by remember { mutableStateOf("") }

    fun write(uri: android.net.Uri, bytes: () -> ByteArray, done: String) = scope.launch {
        val data = bytes()
        val ok = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(data) } }.isSuccess }
        message = if (ok) done else "The file could not be saved."
    }
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) write(uri, { model.backup(backupPassword) }, "Backup saved.")
    }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) write(uri, {
            val accounts = model.view.accounts.associate { it.info.id to it.info }
            ("\uFEFF" + Insights.csv(model.view.items, accounts)).toByteArray()
        }, "Exported. The file is not password protected.")
    }
    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) picked = runCatching { context.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }.getOrNull()
    }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        remind = granted; prefs.remindBills = granted; Reminders.schedule(context)
        if (!granted) message = "Notifications are blocked for this app."
    }

    Column(Modifier.fillMaxSize()) {
        Header("Settings", model)
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(listPadding), listGap) {
            Box16 {
                Label("Safety")
                Toggle("App lock", "Fingerprint or phone PIN", lock) { on ->
                    if (on && !(context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure) message = "Set a screen lock on the phone first."
                    else { lock = on; prefs.lock = on; applyWindowFlags(); model.refresh() }
                }
                Toggle("Hide in recent apps", null, hide) { hide = it; prefs.hideRecents = it; applyWindowFlags() }
                Toggle("Remember PDF passwords", "Encrypted, on this phone only", keep) { keep = it; prefs.rememberPasswords = it; if (!it) prefs.forgetPasswords() }
                var alerts by remember { mutableStateOf(prefs.budgetAlerts) }
                Toggle("Budget alerts", "At 80% of a budget and when over", alerts) { alerts = it; prefs.budgetAlerts = it; model.refresh() }
                var doubled by remember { mutableStateOf(prefs.doubleAlerts) }
                Toggle("Double charge alerts", "The same amount, to the same place, twice in a day", doubled) { doubled = it; prefs.doubleAlerts = it; model.refresh() }
                val pin = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                    model.pin(granted)
                    if (!granted) message = "Notifications are blocked for this app."
                }
                Toggle("Keep in notifications", "This month's spend and balance, always there", model.pinned) { on ->
                    if (on && Build.VERSION.SDK_INT >= 33) pin.launch(Manifest.permission.POST_NOTIFICATIONS) else model.pin(on)
                }
                Toggle("Bill reminders", "A notification up to 2 days before", remind) { on ->
                    if (on && Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else { remind = on; prefs.remindBills = on; Reminders.schedule(context) }
                }
            }
            MailSettings(model)
            Box16 {
                Label("Getting paid back")
                var upi by remember { mutableStateOf(prefs.upiId) }
                var editing by remember { mutableStateOf(false) }
                Option("Your UPI ID", { editing = true }, sub = upi.ifEmpty { "Add it to put a payment link in reminders" })
                if (editing) AskText("Your UPI ID", "name@bank, empty to remove", upi, allowEmpty = true,
                    valid = { it.isEmpty() || Regex("[A-Za-z0-9._-]{2,}@[A-Za-z][A-Za-z0-9.-]+").matches(it) },
                    save = { upi = it; prefs.upiId = it }) { editing = false }
                var name by remember { mutableStateOf(prefs.payeeName) }
                var naming by remember { mutableStateOf(false) }
                Option("Your name on payments", { naming = true }, sub = name.ifEmpty { "Shown to a friend who scans your QR code" })
                if (naming) AskText("Your name on payments", "Name", name, allowEmpty = true, save = { name = it; prefs.payeeName = it }) { naming = false }
            }
            Box16 { FolderSettings(model) }
            Box16 {
                Label("Your data")
                Note(if (model.hub.profiles.isEmpty()) "Stored only on this phone. Uninstalling the app deletes it, so keep a backup."
                    else "Synced profiles also have an encrypted copy in the cloud. PDFs and passwords never leave this phone.")
                Option("Back up to a file", { asking = true }, sub = "Locked with a password you choose", icon = Icons.Default.SaveAlt)
                Option("Restore a backup", { pickBackup.launch(arrayOf("*/*")) }, icon = Icons.Default.Restore)
                Option("Export CSV for Excel", { saveCsv.launch("expenses.csv") }, sub = model.viewName, icon = Icons.Default.TableChart)
                if (CrashLog.exists(context)) Option("Share last crash", { CrashLog.share(context) }, sub = "Plain text, no payment data. Shared only when you tap it")
            }
            Box16 {
                Option("Categories and groups", { model.open(Screen.Categories) }, sub = "Pictures, groups and your own", icon = Icons.Default.Category)
            }
            Box16 {
                Label("Auto-tag words")
                Note("A payment containing the word gets it as a tag and goes into the category.")
                model.view.words.forEach { (w, c) -> Pair2("$w → $c", "Remove", accent) { model.setWord(w, null) } }
                Field(word, { word = it }, label = "Word")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Pick(wordCategory, model.view.categories) { wordCategory = model.view.categories[it] }
                    Soft("Add word", { model.setWord(word.trim().lowercase(), wordCategory); word = "" }, enabled = word.trim().length >= 2)
                }
            }
            if (model.view.rules.isNotEmpty()) Box16 {
                // One row here; the list itself can run to hundreds, so it opens on its own.
                Option("Remembered categories", { showRules = true }, sub = "${model.view.rules.size} payees · view, search or forget")
            }
            Box16 {
                Label("Look")
                Chips { listOf("system" to "Phone setting", "light" to "Light", "dark" to "Dark").forEach { (k, v) -> Choice(v, model.dark == k) { model.changeDark(k) } } }
                ThemePicker(model.palette, model::changePalette)
                Chips { Choice("Comfortable", !model.grid && !model.compact) { model.changeCompact(false) }; Choice("Compact", !model.grid && model.compact) { model.changeCompact(true) }; Choice("Grid", model.grid) { model.changeGrid(true) } }
                Label("App icon")
                IconPicker()
                Note("Some launchers drop the home screen shortcut when the icon changes.")
                var arranging by remember { mutableStateOf(false) }
                Option("Home cards", { arranging = true }, sub = "Choose and order", icon = Icons.Default.Dashboard)
                if (arranging) HomeCardsPanel(model) { arranging = false }
            }
            VersionCard(model)
        }
    }
    if (showRules) Panel("Remembered categories", { showRules = false; findRule = "" }) {
        Field(findRule, { findRule = it }, hint = "Search payee or category", pill = true)
        model.view.rules.entries.filter { (p, c) -> p.contains(findRule.trim(), true) || c.contains(findRule.trim(), true) }.sortedBy { it.key.lowercase() }.forEach { (p, c) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(p, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis); Note(c) }
                Soft("Forget", { model.forgetRule(p) })
            }
        }
    }
    if (asking) AskText("Lock the backup", "Password, 6 or more characters", secret = true, valid = { it.length >= 6 },
        note = "If you forget it, the backup cannot be opened.", save = { backupPassword = it; saveBackup.launch("expenses-backup.sift") }) { asking = false }
    picked?.let { bytes ->
        AskText("Open backup", "Password", secret = true, save = { password ->
            scope.launch {
                val content = withContext(Dispatchers.Default) { Backup.read(bytes, password) }
                message = if (content == null) "Wrong password, or not a backup file." else { model.restore(content); "Restored." }
            }
        }) { picked = null }
    }
    message?.let { Message("Settings", it) { message = null } }
}
