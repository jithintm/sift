package com.jithintm.sift.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jithintm.sift.BuildConfig
import com.jithintm.sift.data.AppUpdater
import com.jithintm.sift.extras.UpdateCheck
import kotlinx.coroutines.launch

/** Opens the sheet by itself when a newer version is first seen. */
@Composable
fun UpdatePopup(model: AppModel) {
    val updater = model.updater
    val version = updater.release?.version ?: return
    // Once for each time the app is started, and never over an import.
    if (updater.announce && model.popped != version && model.importing == null) {
        UpdateSheet(model) { model.popped = version }
    }
}

/** A quiet card on Home when a newer version is out. */
@Composable
fun UpdateCard(model: AppModel) {
    val release = model.updater.release ?: return
    var open by remember { mutableStateOf(false) }
    Box16(onClick = { open = true }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Sift ${release.version}${if (release.beta && '-' !in release.version) " beta" else ""} is ready", fontWeight = FontWeight.Bold)
                Note("See what's new and update")
            }
            Button({ open = true }) { Text("Update") }
        }
    }
    if (open) UpdateSheet(model) { open = false }
}

/** What is new, and one button that turns into the progress of the download. */
@Composable
fun UpdateSheet(model: AppModel, close: () -> Unit) {
    val updater = model.updater
    val release = updater.release ?: return
    val step = updater.step
    val busy = step is AppUpdater.Step.Downloading || step == AppUpdater.Step.Installing
    Panel("Sift ${release.version}${if (release.beta && '-' !in release.version) " beta" else ""}", close) {
        Note("You have ${BuildConfig.VERSION_NAME} · %.1f MB download · your data stays".format(release.size / 1e6))
        if (release.notes.isNotEmpty()) Text(release.notes)
        Spacer(Modifier.height(8.dp))
        if (step is AppUpdater.Step.Downloading) {
            LinearProgressIndicator({ step.done }, Modifier.fillMaxWidth().height(8.dp))
            Text("Downloading ${(step.done * 100).toInt()}%", fontWeight = FontWeight.SemiBold)
        }
        if (step is AppUpdater.Step.Failed) Note(step.why, bad)
        Note("Sift closes once the update is installed. Open it again.")
        Button({ model.install() }, Modifier.fillMaxWidth().height(56.dp), enabled = !busy) {
            Text(when (step) { is AppUpdater.Step.Downloading -> "Downloading"; AppUpdater.Step.Installing -> "Installing"; is AppUpdater.Step.Failed -> "Try again"; else -> "Update now" })
        }
        if (!busy) Soft({ updater.later(); close() }, Modifier.fillMaxWidth().height(52.dp)) { Text("Not now") }
    }
}

/** About, in Settings: the version, a check for updates and which builds to get. */
@Composable
fun VersionCard(model: AppModel) {
    val updater = model.updater
    val scope = rememberCoroutineScope()
    var said by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf(false) }
    // A tap always asks GitHub again, and opens the sheet when there is something newer.
    fun look() = scope.launch { said = updater.check(asked = true); if (updater.release != null) open = true }
    Box16 {
        Label("About")
        Option("Check for updates", { look() }, enabled = !updater.checking, sub = "Sift ${BuildConfig.VERSION_NAME} · " +
            if (updater.checking) "checking…" else updater.release?.let { "${it.version} is ready" } ?: said ?: "tap to check")
        var notify by remember { mutableStateOf(model.prefs.notifyUpdates) }
        val context = androidx.compose.ui.platform.LocalContext.current
        val permission = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {}
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("Notify me", fontWeight = FontWeight.SemiBold); Note("When a new version is out") }
            Flip(notify) { on ->
                notify = on
                model.prefs.notifyUpdates = on
                UpdateCheck.schedule(context)
                if (on && android.os.Build.VERSION.SDK_INT >= 33) permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        Label("Update channel")
        Chips {
            Choice("Stable", !updater.beta) { updater.channel(false); look() }
            Choice("Beta", updater.beta) { updater.channel(true); look() }
        }
        Note(if (updater.beta) "New builds reach you first and may have rough edges. Switching back keeps this version until a newer stable one is out."
            else "Only versions that have been tried first.")
    }
    if (open) UpdateSheet(model) { open = false }
}
