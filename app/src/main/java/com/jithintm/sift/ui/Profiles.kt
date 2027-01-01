package com.jithintm.sift.ui

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jithintm.sift.core.*
import com.jithintm.sift.core.State
import com.jithintm.sift.data.Cloud
import com.jithintm.sift.data.Profile
import com.jithintm.sift.data.Shared
import kotlinx.coroutines.launch

private fun status(model: AppModel, s: Shared?): String {
    if (s == null) return "This phone only"
    if (s.state == State.WAITING) return "Waiting to be allowed"
    val others = s.cloud?.emails?.filterKeys { it != model.hub.me?.uid }?.values.orEmpty()
    return if (others.isEmpty()) "Synced" else "Shared with ${others.joinToString()}"
}

@Composable
fun ProfilesScreen(model: AppModel) {
    val hub = model.hub
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<String?>(null) }
    val signIn = rememberSignIn(model)

    Column(Modifier.fillMaxSize()) {
        Header("Profiles and sharing", model) { Soft("New", { adding = true }) }
        LazyColumn(contentPadding = listPadding, verticalArrangement = listGap) {
            items(model.profiles, key = { it.id }) { p ->
                val records = model.library.records[p.id].orEmpty().values.filter { !it.deleted }
                val accounts = records.count { it.kind == Kind.ACCOUNT }
                Box16(onClick = { open = p.id }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (model.viewId == p.id) Tag("Showing")
                    }
                    Note("$accounts account${if (accounts == 1) "" else "s"} · ${records.count { it.kind == Kind.TXN }} transactions")
                    Note(status(model, hub.profiles[p.id]), accent)
                }
            }
            // A phone of mine, or a spouse's, that wants the key.
            items(hub.profiles.values.flatMap { it.asks }, key = { "ask" + it.profile + it.device.id }) { ask ->
                Box16 {
                    Label("New phone wants access")
                    Text("${ask.device.name} · ${ask.email}", fontWeight = FontWeight.SemiBold)
                    Note("Allow it only if that phone shows the code ${ask.code}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ scope.launch { hub.allow(ask) } }) { Text("Allow") }
                        Soft("Refuse", { scope.launch { hub.refuse(ask) } })
                    }
                }
            }
            item {
                Box16 {
                    Label("Sync and share")
                    val me = hub.me
                    if (!Cloud.available) Note("This build has no cloud project, so everything stays on this phone.")
                    else if (me == null) {
                        Note("Sign in to use your data on another phone or share a profile with your spouse. It is encrypted on this phone first; PDFs and passwords are never uploaded.")
                        Button(signIn, Modifier.fillMaxWidth().height(52.dp)) { Text("Sign in with Google") }
                    } else {
                        Text(me.email, fontWeight = FontWeight.SemiBold)
                        Note(hub.problem ?: if (hub.busy) "Syncing…" else hub.synced?.let { "Synced at ${java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(it)}" } ?: "Signed in")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Soft("Sync now", { scope.launch { hub.run() } }, enabled = !hub.busy)
                            Soft("Sign out", { hub.signOut() })
                        }
                        if (hub.hidden) Soft("Bring back removed profiles", { hub.bringBack(); scope.launch { hub.run() } })
                    }
                }
            }
        }
    }
    if (adding) AskText("New profile", "Name", save = model::addProfile) { adding = false }
    model.profiles.firstOrNull { it.id == open }?.let { ProfileSheet(model, it, signIn) { open = null } }
}

/** Starts Google sign-in, and says so when it doesn't work. */
@Composable
fun rememberSignIn(model: AppModel): () -> Unit {
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current as Activity
    var testing by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    if (testing) AskText("Test sign-in", "Email", save = { Cloud.signInForTest(activity, it); scope.launch { model.awaitSignIn() } }) { testing = false }
    note?.let { Message("Sign-in", it) { note = null } }
    return {
        if (Cloud.testing) testing = true
        else scope.launch {
            try { Cloud.signIn(activity); model.awaitSignIn() }
            catch (e: androidx.credentials.exceptions.GetCredentialCancellationException) { }
            catch (e: Exception) { android.util.Log.w("Sift", "sign in", e); note = "Google sign-in didn't work. Check the connection and that a Google account is on this phone." }
        }
    }
}

/** Everything that can be done with one profile. */
@Composable
private fun ProfileSheet(model: AppModel, p: Profile, signIn: () -> Unit, close: () -> Unit) {
    val hub = model.hub
    val scope = rememberCoroutineScope()
    val shared = hub.profiles[p.id]
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }
    var inviting by remember { mutableStateOf(false) }
    var recovering by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }
    var wrong by remember { mutableStateOf(false) }
    val me = hub.me
    // Who owns it is only known once the cloud has answered; until then nothing that depends on it is offered.
    val known = me != null && shared?.cloud != null && !hub.otherAccount
    val mine = known && shared?.cloud?.owner == me?.uid

    Panel(p.name, close) {
        Option("Show this profile", { model.show(p.id); close() }, chosen = model.viewId == p.id)
        if (shared == null) {
            Option("Sync and share", {
                if (me == null) { close(); signIn() } else scope.launch { hub.turnOn(p) }
            }, sub = if (hub.busy) "Working…" else "Keep it on your other phones and share it", enabled = !hub.busy)
        } else if (shared.state == State.WAITING) {
            Text("This phone's code is ${hub.code}", fontWeight = FontWeight.Bold)
            Note("Open Sift on a phone that already has this profile and allow it. No other phone? Use the recovery code.")
            Option("Check again", { scope.launch { hub.run() } })
            Option("Enter recovery code", { recovering = true })
            if (wrong) Note("That code didn't open it.", bad)
        } else if (!known) {
            if (me == null) Option("Sign in to manage sync", { close(); signIn() })
            else if (hub.otherAccount) Note("Signed in with a different account from the one this profile syncs with.")
            else Option("Sync first", { scope.launch { hub.run() } }, sub = "Sharing and stopping need the cloud to answer", enabled = !hub.busy)
        } else {
            if (mine) Option("Share with someone", { inviting = true }, sub = "By the Google email on their phone")
            shared.cloud?.let { cloud ->
                cloud.invited.forEach { email ->
                    val joined = email in cloud.emails.values
                    Option(email, { if (mine) removing = email }, sub = if (joined) "Has this profile" else "Invited. They sign in on their phone, then open Sift here once.", trailing = if (mine) "Remove" else "")
                }
            }
            if (shared.recovery.isNotEmpty()) {
                Note("Recovery code, for when no phone of yours has the data. Write it down.")
                Text(shared.recovery, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            }
        }
        if (known) Option(if (mine) "Stop syncing" else "Leave this profile", { stopping = true }, sub = "Back to this phone only")
        Option("Rename", { renaming = true })
        if (model.profiles.size > 1 && (shared == null || known)) Option("Delete", { deleting = true })
        hub.problem?.let { Note(it, bad) }
    }
    if (renaming) AskText("Rename profile", "Name", p.name, save = { model.renameProfile(p, it) }) { renaming = false }
    if (inviting) AskText("Share ${p.name}", "Their Google email", note = "They get everything in this profile and can change it.",
        valid = { "@" in it && "." in it }, save = { scope.launch { hub.invite(p.id, it) } }) { inviting = false }
    if (recovering) AskText("Recovery code", "Code", save = { code -> scope.launch { wrong = hub.recover(p.id, code) == false } }) { recovering = false }
    removing?.let { email ->
        Ask("Remove $email?", "They get nothing new from now on. What is already on their phone stays there.", "Remove", { scope.launch { hub.remove(p.id, email) } }) { removing = null }
    }
    if (stopping) Ask(if (mine) "Stop syncing ${p.name}?" else "Leave ${p.name}?",
        if (mine) "The cloud copy is deleted. Every phone keeps what it has, on that phone only." else "This phone keeps what it has. Nothing new arrives.",
        if (mine) "Delete cloud copy" else "Leave", { scope.launch { hub.turnOff(p.id) } }) { stopping = false }
    if (deleting) {
        if (shared == null) Ask("Delete ${p.name}?", "Its transactions, splits and notes will be removed. This can't be undone.", "Delete", { model.deleteProfile(p.id); close() }) { deleting = false }
        else Panel("Delete ${p.name}?", { deleting = false }) {
            Option("Remove from this phone", { scope.launch { hub.forget(p.id) { model.deleteProfile(p.id) }; close() } }, sub = "Other phones keep it, and you can bring it back")
            Option(if (mine) "Delete everywhere" else "Leave and delete here", {
                scope.launch { if (hub.turnOff(p.id)) { model.deleteProfile(p.id); close() } }
            }, sub = if (mine) "Removes the cloud copy. This can't be undone." else "The owner keeps it")
        }
    }
}
