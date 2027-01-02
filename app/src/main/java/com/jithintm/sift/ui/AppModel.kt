package com.jithintm.sift.ui

import com.jithintm.sift.extras.budgetAlerts
import com.jithintm.sift.extras.doubleAlerts
import com.jithintm.sift.extras.splitAlert
import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jithintm.sift.core.*
import com.jithintm.sift.data.*
import com.jithintm.sift.extras.refreshOutside
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

sealed interface ImportState {
    data object Reading : ImportState
    data class Password(val uri: Uri, val wrong: Boolean) : ImportState
    data class Preview(val statement: Statement, val profile: String, val bank: String, val digits: String) : ImportState
    data class Wallet(val statement: GPayStatement, val profile: String) : ImportState
    data class Card(val statement: CardStatement, val profile: String) : ImportState
    data class Failed(val message: String) : ImportState
}

sealed interface Screen {
    data object Home : Screen
    data object Spends : Screen
    data object Calendar : Screen
    data object Insights : Screen
    data object Owes : Screen
    data class Detail(val id: String, val list: List<String>) : Screen
    data object Review : Screen
    data object Bills : Screen
    data object Budgets : Screen
    data object Recap : Screen
    data object Trips : Screen
    data class Trip(val id: String) : Screen
    data object Profiles : Screen
    data object Settings : Screen
    data object Goals : Screen
    data object Worth : Screen
    data object Balance : Screen
    data object Categories : Screen
    data class Subject(val name: String, val place: Boolean) : Screen
    data object Leaks : Screen
    data object WhatIf : Screen
}

class AppModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    private val db = Db(app)
    val library = Library(db, prefs.device)
    val hub = SyncHub(app, library, db, prefs) { refresh() }
    private var soon: Job? = null

    val updater = AppUpdater(app, prefs).also { u -> InstallResult.failed = { u.step = AppUpdater.Step.Failed("Android didn't install it. Try again.") } }
    /** Runs with the app, so that closing the sheet does not stop the download. */
    fun install() { viewModelScope.launch { updater.install() } }
    /** The version whose sheet has already been shown and closed. */
    var popped by mutableStateOf("")
    fun lookForUpdate() { viewModelScope.launch { updater.check() } }

    /** Sends what has changed a moment later, so that a burst of edits goes together. */
    private fun syncSoon() {
        if (hub.me == null || hub.profiles.isEmpty()) return
        soon?.cancel()
        soon = viewModelScope.launch { delay(3_000); hub.run() }
    }

    /** Runs while the app is on screen, so that what a spouse changes turns up. */
    suspend fun keepSynced() {
        while (true) {
            if (hub.me != null) hub.run()
            delay(45_000)
        }
    }

    /** Google's answer arrives a moment after the sheet closes. */
    suspend fun awaitSignIn() {
        repeat(40) {
            hub.signedIn()
            if (hub.me != null) { hub.run(); return }
            delay(250)
        }
        hub.problem = "Sign-in didn't finish. Try again."
    }

    var profiles by mutableStateOf(library.profiles)
        private set
    var viewId by mutableStateOf(prefs.view.takeIf { v -> v == TOGETHER && library.profiles.size > 1 || library.profiles.any { it.id == v } } ?: library.profiles.first().id)
        private set
    var view by mutableStateOf(library.view(viewId, prefs.categoryOrder))
        private set
    var account by mutableStateOf<String?>(null)
    var adding by mutableStateOf(false)
    var folders by mutableStateOf(prefs.folders)
        private set
    fun changeFolders(v: Set<String>) { prefs.folders = v; folders = v }
    /** The file being imported, remembered once it is saved. */
    private var reading: String? = null
    /** Tighter payment rows, so that more fit on a screen. */
    var compact by mutableStateOf(prefs.compact)
        private set
    fun changeCompact(v: Boolean) { prefs.compact = v; compact = v; changeGrid(false) }
    var grid by mutableStateOf(prefs.grid)
        private set
    fun changeGrid(v: Boolean) { prefs.grid = v; grid = v }
    var homeOrder by mutableStateOf(prefs.homeOrder)
        private set
    var homeHidden by mutableStateOf(prefs.homeHidden)
        private set
    fun arrangeHome(order: List<String>) { prefs.homeOrder = order; homeOrder = order }
    fun showCard(key: String, on: Boolean) { val hidden = if (on) homeHidden - key else homeHidden + key; prefs.homeHidden = hidden; homeHidden = hidden }
    var month by mutableStateOf(latestMonth())
    var importing by mutableStateOf<ImportState?>(null)
    var dark by mutableStateOf(prefs.dark)
        private set
    var palette by mutableIntStateOf(prefs.palette)
        private set
    var locked by mutableStateOf(prefs.lock)

    val stack = mutableStateListOf<Screen>(Screen.Home)
    fun open(screen: Screen) { stack.add(screen) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun tab(screen: Screen) { stack.clear(); stack.add(Screen.Home); if (screen != Screen.Home) stack.add(screen) }
    var search by mutableStateOf("")
    /** Several payments are being picked, and their actions take the bottom of the screen. */
    var selecting by mutableStateOf(false)

    /** The last change that can be undone, with what to call it. */
    var undo by mutableStateOf<Pair<String, List<Change>>?>(null)

    val items: List<Item> get() = account?.let { key -> view.items.filter { it.accountKey == key } } ?: view.items
    val together: Boolean get() = viewId == TOGETHER
    val viewName: String get() = if (together) "Together" else profiles.first { it.id == viewId }.name
    /** Where things that belong to the view, such as budgets, are written. */
    private val home: String get() = viewId

    fun item(id: String) = view.items.firstOrNull { it.id == id }
    fun latestMonth(): YearMonth {
        val end = view.coverage.end ?: return YearMonth.now()
        val month = YearMonth.from(end)
        val hasEarlier = view.items.any { it.month == month.minusMonths(1) }
        return if (end.dayOfMonth <= 5 && hasEarlier) month.minusMonths(1) else month
    }
    fun today(): LocalDate = LocalDate.now()

    /** Also run on coming to the front: permission to notify may only just have been given. */
    fun checkBudgets() = budgetAlerts(getApplication(), view, prefs, today())

    fun refresh() {
        profiles = library.profiles
        if (viewId != TOGETHER && profiles.none { it.id == viewId } || viewId == TOGETHER && profiles.size < 2) viewId = profiles.first().id
        val split = library.applySplitRules()
        if (split.isNotEmpty()) syncSoon()
        view = library.view(viewId, prefs.categoryOrder)
        chosenIcons = view.icons
        if (view.accounts.none { it.key == account }) account = null
        refreshOutside(getApplication())
        budgetAlerts(getApplication(), view, prefs, today())
        doubleAlerts(getApplication(), view, prefs, today())
        // Only for recent payments: turning a rule on must not announce a year of them.
        splitAlert(getApplication(), split.mapNotNull { share ->
            val item = view.items.firstOrNull { it.id == share.str("txn") } ?: return@mapNotNull null
            if (item.txn.date.isBefore(today().minusDays(45))) null else share.str("person") to share.long("amount")
        }, prefs)
    }

    var notDoubles by mutableStateOf(prefs.notDoubles)
        private set
    fun notDouble(key: String) { prefs.notDoubles = prefs.notDoubles + key; notDoubles = prefs.notDoubles }
    var pinned by mutableStateOf(prefs.pinned)
        private set
    var askedPinned by mutableStateOf(prefs.askedPinned)
        private set
    fun pin(on: Boolean) {
        prefs.pinned = on; pinned = on; prefs.askedPinned = true; askedPinned = true
        com.jithintm.sift.extras.pinned(getApplication())
    }

    fun show(id: String) {
        viewId = id
        prefs.view = id
        account = null
        undo = null
        refresh()
        month = latestMonth()
    }

    private fun change(changes: List<Change>, label: String? = null) {
        if (changes.isEmpty()) return
        val back = library.apply(changes)
        undo = label?.let { it to back }
        refresh()
        syncSoon()
    }

    fun doUndo() {
        undo?.let { library.apply(it.second) }
        undo = null
        refresh()
        syncSoon()
    }

    private fun value(v: Any) = mapOf("v" to v)
    private fun each(ids: Collection<String>, kind: String, label: String, body: (Item) -> Map<String, Any>?) =
        change(ids.mapNotNull(::item).map { Change(it.profile, kind, it.id, body(it)) }, label)

    /** Skipped payments stay uncategorised but are not asked about again. */
    fun skip(ids: Collection<String>) = each(ids, Kind.REVIEWED, "Skipped") { mapOf("v" to true, "skipped" to true) }
    fun unskip(ids: Collection<String>) = each(ids, Kind.REVIEWED, "Back in review") { null }

    /** With [always], later and earlier payments to the same place follow too. */
    fun setCategory(ids: Collection<String>, category: String, always: Boolean = false) {
        val picked = ids.mapNotNull(::item)
        // A loan turned back into something else is no longer owed.
        val unlent = picked.filter { it.category == Categories.LENT }.flatMap { i -> i.shares.map { Change(i.profile, Kind.SHARE, it.id, null) } }
        if (!always) return change(picked.map { Change(it.profile, Kind.CATEGORY_OF, it.id, value(category)) } + unlent, "Category set")
        val changes = picked.map { it.profile to it.payee }.distinct().flatMap { (profile, payee) ->
            listOf(Change(profile, Kind.RULE, payee, value(category))) +
                view.items.filter { it.profile == profile && it.payee == payee && it.chosen }.map { Change(profile, Kind.CATEGORY_OF, it.id, null) }
        }
        change(changes + unlent, "Category set for every payment there")
    }

    /** The whole of each payment is owed back by one person. Never remembered for the payee. */
    fun lend(ids: Collection<String>, person: String) = change(ids.mapNotNull(::item).filter { it.txn.amount < 0 }.flatMap { i ->
        i.shares.map { Change(i.profile, Kind.SHARE, it.id, null) } + listOf(
            Change(i.profile, Kind.CATEGORY_OF, i.id, value(Categories.LENT)),
            Change(i.profile, Kind.SHARE, UUID.randomUUID().toString(), shareBody(Share("", i.id, person.trim(), -i.txn.amount, false))))
    }, "Lent to ${person.trim()}")

    /** People already owed by or owing, to pick from. */
    val people: List<String> get() = Insights.debts(view.items).map { it.person }

    fun markReviewed(ids: Collection<String>) = each(ids, Kind.REVIEWED, "Marked as checked") { value(true) }
    fun setNote(id: String, note: String) {
        if (item(id)?.note != note) each(listOf(id), Kind.NOTE, "Note saved") { if (note.isEmpty()) null else value(note) }
    }
    fun addTag(ids: Collection<String>, tag: String) = change(ids.mapNotNull(::item).map { i ->
        val old = library.records[i.profile]?.get("${Kind.TAGS}/${i.id}")?.takeUnless { it.deleted }?.list("v").orEmpty()
        Change(i.profile, Kind.TAGS, i.id, value((old + tag.trim().removePrefix("#").lowercase()).distinct()))
    }, "Tag added")
    fun removeTag(id: String, tag: String) = each(listOf(id), Kind.TAGS, "Tag removed") { i ->
        value(library.records[i.profile]?.get("${Kind.TAGS}/${i.id}")?.list("v").orEmpty() - tag)
    }
    fun setOutside(ids: Collection<String>, outside: Boolean) =
        each(ids, Kind.OUTSIDE, if (outside) "Moved outside budget" else "Back in budget") { value(outside) }
    fun setTrip(ids: Collection<String>, trip: String?) = each(ids, Kind.TRIP_OF, "Trip updated") { trip?.let(::value) }
    fun expectRefund(item: Item, on: Boolean) = each(listOf(item.id), Kind.AWAIT, if (on) "Waiting for the refund" else "No longer waiting") { if (on) value(true) else null }
    fun linkRefund(credit: String, debit: String?) = each(listOf(credit), Kind.REFUND, "Refund updated") { debit?.let(::value) }

    fun rename(item: Item, name: String) {
        // The alias is keyed by the automatic name, so renaming twice still works.
        val original = Categories.payee(item.txn.narration)
        val changes = mutableListOf(Change(item.profile, Kind.ALIAS, original, name.trim().takeIf { it.isNotEmpty() && it != original }?.let(::value)))
        view.rules[item.payee]?.let { changes.add(Change(item.profile, Kind.RULE, name.trim().ifEmpty { original }, value(it))) }
        change(changes, "Renamed")
    }

    private fun shareBody(s: Share) = mapOf("txn" to s.txn, "person" to s.person, "amount" to s.amount, "paid" to s.paid)
    private fun shareChange(s: Share, body: Map<String, Any>?) = item(s.txn)?.let { Change(it.profile, Kind.SHARE, s.id, body) }

    fun addShares(item: Item, shares: List<Pair<String, Long>>) = change(shares.map { (person, amount) ->
        Change(item.profile, Kind.SHARE, UUID.randomUUID().toString(), shareBody(Share("", item.id, person, amount, false)))
    }, "Split saved")
    /** Replaces what is still owed on a payment. Shares already paid back stay as they are. */
    fun setShares(item: Item, shares: List<Pair<String, Long>>, repeat: SplitRule? = null) {
        val owing = item.shares.filter { !it.paid }.toMutableList()
        val changes = shares.map { (person, amount) ->
            val old = owing.firstOrNull { it.person.equals(person, true) }?.also { owing.remove(it) }
            Change(item.profile, Kind.SHARE, old?.id ?: UUID.randomUUID().toString(), shareBody(Share("", item.id, person, amount, false)))
        }
        val rule = when {
            repeat != null -> listOf(Change(item.profile, Kind.SPLIT_RULE, item.payee, repeat.body()))
            item.payee in view.splitRules -> listOf(Change(item.profile, Kind.SPLIT_RULE, item.payee, null))
            else -> emptyList()
        }
        change(changes + owing.map { Change(item.profile, Kind.SHARE, it.id, null) } + rule, "Split saved")
    }

    /** Splits each payment that has no shares yet equally between you and [people]. */
    fun splitAll(items: List<Item>, people: List<String>) = change(items.filter { it.shares.isEmpty() }.flatMap { item ->
        Split.shares(item.spend, people, Split.Mode.EQUAL, emptyMap()).orEmpty().map { (person, amount) ->
            Change(item.profile, Kind.SHARE, UUID.randomUUID().toString(), shareBody(Share("", item.id, person, amount, false)))
        }
    }, "Trip split")

    fun setFixed(category: String, on: Boolean) = change(listOf(Change(home, Kind.FIXED, category, if (on) value(true) else null)), "Saved")
    /** The profile that has this record now. */
    fun holds(kind: String, id: String) = library.records.entries.firstOrNull { it.value["$kind/$id"]?.deleted == false }?.key
    private fun holder(kind: String, id: String) = library.records.entries.firstOrNull { "$kind/$id" in it.value }?.key ?: owners().first()
    fun saveGoal(goal: Goal, keepIn: String? = null) =
        change(listOf(Change(if (keepIn != null && holds(Kind.GOAL, goal.id) == null) keepIn else holder(Kind.GOAL, goal.id), Kind.GOAL, goal.id, goal.body())), "Goal saved")
    fun deleteGoal(id: String) = change(listOf(Change(holder(Kind.GOAL, id), Kind.GOAL, id, null)), "Goal deleted")
    /** [goal] "" keeps a payment out of every goal. */
    fun setGoal(item: Item, goal: String) = change(listOf(Change(item.profile, Kind.GOAL_OF, item.id, value(goal))), "Saved")
    fun saveWorth(w: Worth) {
        val id = "${w.name}|${w.day.toEpochDay()}"
        change(listOf(Change(holder(Kind.WORTH, id), Kind.WORTH, id, mapOf("day" to w.day.toEpochDay(), "value" to w.value, "loan" to w.loan))), "Saved")
    }
    fun deleteWorth(name: String) = change(library.records.flatMap { (profile, records) ->
        records.values.filter { it.kind == Kind.WORTH && !it.deleted && it.id.substringBeforeLast('|').equals(name, true) }.map { Change(profile, Kind.WORTH, it.id, null) }
    }, "Deleted")
    fun mergePeople(from: String, into: String) = change(library.records.flatMap { (profile, records) ->
        SplitRules.merge(records.values, from, into).map { (kind, id, body) -> Change(profile, kind, id, body) }
    }, "Now one person")
    fun setPaid(share: Share, paid: Boolean) = change(listOfNotNull(shareChange(share, shareBody(share.copy(paid = paid)))), "Split updated")
    fun removeShare(share: Share) = change(listOfNotNull(shareChange(share, null)), "Share removed")
    fun repay(debt: Debt, amount: Long, credit: String? = null) {
        val changes = Insights.repay(debt, amount) { UUID.randomUUID().toString() }.mapNotNull { shareChange(it, shareBody(it)) }.toMutableList()
        credit?.let(::item)?.let { changes.add(Change(it.profile, Kind.CATEGORY_OF, it.id, value(Categories.REPAID))) }
        change(changes, "Payment recorded")
    }

    /** With [roll], what is unused moves to the next month; what has built up so far is kept. */
    /** In Together, [share] is the synced profile to keep the budget in, or null to keep it on this phone. */
    fun setBudget(name: String, limit: Long?, roll: Boolean = false, share: String? = null) {
        val month = java.time.YearMonth.from(today())
        val body = limit?.let {
            value(it) + if (roll) mapOf("since" to Budgets.monthIndex(month), "carry" to view.carry(name, month)) else emptyMap()
        }
        if (!together && name !in view.sharedBudgets) return change(listOf(Change(home, Kind.BUDGET, name, body)), "Budget saved")
        val changes = mutableListOf<Change>()
        // Whatever else holds this budget is cleared, so that only one figure is left.
        library.records.forEach { (profile, records) ->
            if (profile != share && records["${Kind.SHARED_BUDGET}/$name"]?.deleted == false) changes += Change(profile, Kind.SHARED_BUDGET, name, null)
        }
        if (share == null) changes += Change(home, Kind.BUDGET, name, body)
        else {
            changes += Change(share, Kind.SHARED_BUDGET, name, body?.plus("covers" to profiles.map { it.id }))
            if (library.records[home]?.get("${Kind.BUDGET}/$name")?.deleted == false) changes += Change(home, Kind.BUDGET, name, null)
        }
        change(changes, "Budget saved")
    }

    private fun owners() = if (together) profiles.map { it.id } else listOf(viewId)
    fun saveTrip(trip: Trip, profile: String = owners().first()) {
        val owner = library.records.entries.firstOrNull { "${Kind.TRIP}/${trip.id}" in it.value }?.key ?: profile
        change(listOf(Change(owner, Kind.TRIP, trip.id, mapOf("name" to trip.name, "from" to (trip.from?.toEpochDay() ?: 0L),
            "to" to (trip.to?.toEpochDay() ?: 0L), "budget" to trip.budget, "inBudget" to trip.inBudget))), "Trip saved")
    }
    fun deleteTrip(id: String) = change(owners().map { Change(it, Kind.TRIP, id, null) }, "Trip deleted")

    private fun everywhere(kind: String, id: String, body: Map<String, Any>?, label: String) =
        change(owners().map { Change(it, kind, id, body) }, label)
    fun setWord(word: String, category: String?) = everywhere(Kind.WORD, word, category?.let(::value), "Word updated")
    fun forgetRule(payee: String) = everywhere(Kind.RULE, payee, null, "Rule removed")
    fun saveCategory(name: String, group: String, icon: String) {
        // A built-in category with nothing chosen needs no record of its own.
        val plain = name in Categories.builtIn && group.isEmpty() && icon.isEmpty()
        everywhere(Kind.CATEGORY, name, if (plain) null else mapOf("parent" to group, "icon" to icon), "Categories updated")
    }
    fun arrangeCategories(order: List<String>) { prefs.categoryOrder = order; refresh() }
    fun removeCategory(name: String) = everywhere(Kind.CATEGORY, name, null, "Category removed")
    fun notABill(payee: String) = everywhere(Kind.NOT_BILL, payee, value(true), "Removed from bills")

    fun renameAccount(a: Account, name: String) =
        change(listOf(Change(a.profile, Kind.ACCOUNT, a.info.id, mapOf("name" to name.trim(), "holder" to a.info.holder))), "Account renamed")

    fun addProfile(name: String) { library.addProfile(name); refresh() }
    fun renameProfile(p: Profile, name: String) { library.saveProfile(p.copy(name = name)); refresh(); syncSoon() }
    fun deleteProfile(id: String) { library.deleteProfile(id); undo = null; refresh() }

    fun changeDark(v: String) { prefs.dark = v; dark = v }
    fun changePalette(v: Int) { prefs.palette = v; palette = v; refreshOutside(getApplication()) }

    // Statements from email

    var mailAddress by mutableStateOf(prefs.mailAddress)
        private set
    var mailFound by mutableStateOf(com.jithintm.sift.data.Mail.read(prefs.mailFound))
        private set
    var mailBusy by mutableStateOf(false)
        private set
    var mailError by mutableStateOf<String?>(null)
        private set
    var mailStatus by mutableStateOf<String?>(null)
        private set
    /** The downloaded file being imported, and which attachment it is. */
    private var mailFile: Pair<Uri, String>? = null
    private var mailing: String? = null

    /** The daily check may have found something while the app was away. */
    fun reloadMail() {
        mailAddress = prefs.mailAddress
        mailFound = com.jithintm.sift.data.Mail.read(prefs.mailFound)
        if (prefs.mailRefused) mailStatus = "Gmail refused the app password. Tap Change to enter it again."
        com.jithintm.sift.extras.MailCheck.schedule(getApplication())
    }

    private fun mailProblem(e: Exception) = when (e) {
        is com.jithintm.sift.core.LoginRefused -> "Gmail refused that address and app password."
        else -> "Couldn't reach Gmail. Check the connection and try again."
    }

    /** Tries the login before anything is kept. */
    fun mailOn(address: String, password: String, sender: String, done: () -> Unit) {
        val user = address.trim()
        val secret = password.filterNot { it.isWhitespace() }
        if ((user + secret).any { it.code !in 33..126 }) { mailError = "Use plain letters, without spaces in the address."; return }
        mailBusy = true
        mailError = null
        viewModelScope.launch {
            try {
                val found = withContext(Dispatchers.IO) { com.jithintm.sift.data.Mail.find(user, secret, sender) }
                if (user != prefs.mailAddress) prefs.forgetMail()
                prefs.mailPassword = secret
                prefs.mailSender = sender.trim()
                prefs.mailAddress = user
                prefs.mailRefused = false
                // What is already there is listed without a notification.
                val waiting = found.filter { it.id !in prefs.mailDone }
                prefs.mailFound = com.jithintm.sift.data.Mail.write(waiting)
                prefs.mailTold = waiting.map { it.id }.toSet()
                mailStatus = if (waiting.isEmpty()) "No statements found yet." else "${waiting.size} waiting, under Add PDF."
                reloadMail()
                done()
            } catch (e: Exception) {
                mailError = mailProblem(e)
            } finally {
                mailBusy = false
            }
        }
    }

    fun lookInMail() {
        mailBusy = true
        viewModelScope.launch {
            mailStatus = try {
                withContext(Dispatchers.IO) { com.jithintm.sift.extras.checkMail(prefs) }
                val n = com.jithintm.sift.data.Mail.read(prefs.mailFound).size
                if (n == 0) "Nothing new." else "$n waiting, under Add PDF."
            } catch (e: Exception) {
                mailProblem(e)
            }
            mailBusy = false
            reloadMail()
        }
    }

    fun mailOff() {
        prefs.forgetMail()
        java.io.File(getApplication<Application>().cacheDir, "mail").deleteRecursively()
        mailStatus = null
        mailError = null
        mailFile = null
        reloadMail()
    }

    fun openMail(a: com.jithintm.sift.core.Attachment) {
        importing = ImportState.Reading
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) { com.jithintm.sift.data.Mail.download(getApplication(), prefs, a) }
                val uri = Uri.fromFile(file)
                mailFile = uri to a.id
                read(uri)
            } catch (e: Exception) {
                importing = ImportState.Failed(mailProblem(e))
            }
        }
    }

    fun clearMail() {
        prefs.mailDone = prefs.mailDone + mailFound.map { it.id }
        prefs.mailFound = ""
        reloadMail()
    }

    // Import

    fun read(uri: Uri, typed: String = "") {
        mailing = mailFile?.takeIf { it.first == uri }?.second
        importing = ImportState.Reading
        viewModelScope.launch {
            reading = withContext(Dispatchers.IO) { getApplication<Application>().fileKey(uri) }
            importing = withContext(Dispatchers.Default) {
                val app = getApplication<Application>()
                try {
                    var used = typed
                    fun words(password: String) = app.contentResolver.openInputStream(uri)!!.use { PdfReader.words(app, it, password) }
                    val pages = try {
                        words(typed)
                    } catch (e: PasswordNeeded) {
                        // Try the passwords that opened earlier statements.
                        if (typed.isNotEmpty()) throw e
                        prefs.passwords().firstNotNullOfOrNull { p -> runCatching { words(p).also { used = p } }.getOrNull() } ?: throw e
                    }
                    val lines = GPay.lines(pages)
                    if (GPay.matches(lines)) return@withContext ImportState.Wallet(GPay.parse(lines), if (together) profiles.first().id else viewId)
                    if (Cards.matches(lines)) {
                        val card = Cards.parse(lines)
                        prefs.remember(used)
                        val key = "${Kind.ACCOUNT}/${Cards.PREFIX}${card.digits}"
                        val owner = profiles.firstOrNull { key in library.records[it.id].orEmpty() }
                        return@withContext ImportState.Card(card, if (together) (owner ?: profiles.first()).id else viewId)
                    }
                    val statement = Parser.parse(pages)
                    prefs.remember(used)
                    // Offer the profile that already has this account, else the one in view.
                    val id = "${statement.bank}:${statement.account}"
                    val owner = profiles.firstOrNull { "${Kind.ACCOUNT}/$id" in library.records[it.id].orEmpty() }
                    ImportState.Preview(statement, if (together) (owner ?: profiles.first()).id else viewId, statement.bank, statement.account)
                } catch (e: PasswordNeeded) {
                    ImportState.Password(uri, typed.isNotEmpty())
                } catch (e: UnreadableStatement) {
                    ImportState.Failed(e.message!!)
                } catch (e: Exception) {
                    ImportState.Failed("The file could not be read (${e.javaClass.simpleName}).")
                }
            }
        }
    }

    fun plan(p: ImportState.Preview): com.jithintm.sift.core.Import =
        Importer.plan(p.statement, "${p.bank}:${p.digits}", library.records[p.profile].orEmpty(), prefs.device, System.currentTimeMillis())

    fun plan(p: ImportState.Wallet) = GPay.plan(p.statement, library.records[p.profile].orEmpty(), prefs.device, System.currentTimeMillis())

    fun confirm(p: ImportState.Wallet) = save(p.profile, plan(p).records)
    fun plan(p: ImportState.Card) = Cards.plan(p.statement, library.records[p.profile].orEmpty(), prefs.device, System.currentTimeMillis())
    fun confirm(p: ImportState.Card) = save(p.profile, plan(p).records)

    fun confirm(p: ImportState.Preview) = save(p.profile, plan(p).records)

    private fun save(profile: String, records: List<Record>) {
        reading?.let { prefs.seen = prefs.seen + it; reading = null }
        mailing?.let { id ->
            prefs.mailDone = prefs.mailDone + id
            prefs.mailFound = com.jithintm.sift.data.Mail.write(mailFound.filter { it.id != id })
            mailing = null
            reloadMail()
        }
        library.merge(profile, records)
        syncSoon()
        importing = null
        undo = null
        if (!together && viewId != profile) show(profile) else refresh()
        month = latestMonth()
    }

    // Backup

    fun backup(password: String): ByteArray = Backup.write(library.profiles, library.records, password)

    /** Merges a backup in; for each record the newer copy is kept. */
    fun restore(content: List<Pair<Profile, List<Record>>>) {
        // A fresh install has one empty profile of its own, which the backup replaces.
        val empty = library.profiles.filter { library.empty(it.id) }
        content.forEach { (p, records) ->
            if (p.id != TOGETHER) library.saveProfile(p)
            library.merge(p.id, records)
        }
        empty.filter { e -> content.none { it.first.id == e.id } }.forEach { library.deleteProfile(it.id) }
        refresh()
        month = latestMonth()
    }
}
