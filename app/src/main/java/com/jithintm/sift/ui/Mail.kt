package com.jithintm.sift.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType

/** The Settings block. Off until someone sets it up. */
@Composable
fun MailSettings(model: AppModel) {
    var setting by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    Box16 {
        Label("Statements from email")
        if (model.mailAddress.isEmpty()) {
            Note("Off. Sift can look in your Gmail once a day for bank statements and tell you when one arrives.")
            Soft({ setting = true }) { Text("Set up") }
        } else {
            Text(model.mailAddress)
            model.mailStatus?.let { Note(it) }
            Chips {
                Soft({ model.lookInMail() }, enabled = !model.mailBusy) { Text(if (model.mailBusy) "Checking…" else "Check now") }
                Soft({ setting = true }) { Text("Change") }
                Soft({ leaving = true }) { Text("Turn off") }
            }
        }
    }
    if (setting) MailSheet(model) { setting = false }
    if (leaving) Ask("Turn off email statements?", "Sift forgets the address and password. Also delete the app password in your Google account, which still works until you do.",
        "Turn off", { model.mailOff() }) { leaving = false }
}

@Composable
private fun MailSheet(model: AppModel, close: () -> Unit) {
    val context = LocalContext.current
    var address by remember { mutableStateOf(model.mailAddress) }
    var password by remember { mutableStateOf("") }
    var sender by remember { mutableStateOf(model.prefs.mailSender) }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { close() }
    val ready = !model.mailBusy && address.contains('@') && password.count { !it.isWhitespace() } >= 16
    Sheet("Statements from Gmail", if (model.mailBusy) "Checking…" else "Turn on", ready, {
        model.mailOn(address, password, sender) {
            if (Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS) else close()
        }
    }, close) {
        model.mailError?.let { Note(it, bad) }
        Note("An app password opens your whole mailbox, not only statements. Sift only reads, and only looks for PDFs from banks. The password stays encrypted on this phone.")
        Note("It needs 2-Step Verification on your Google account. Work accounts usually can't make one.")
        Soft({ runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://myaccount.google.com/apppasswords"))) } }) { Text("Create an app password") }
        Field(address, { address = it }, label = "Gmail address", keyboard = KeyboardOptions(keyboardType = KeyboardType.Email))
        Field(password, { password = it }, label = "App password, 16 letters", secret = true)
        Field(sender, { sender = it }, label = "Another sender to look for (optional)", keyboard = KeyboardOptions(keyboardType = KeyboardType.Email))
    }
}
