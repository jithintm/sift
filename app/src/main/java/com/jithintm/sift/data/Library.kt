package com.jithintm.sift.data

import java.time.YearMonth
import com.jithintm.sift.core.*
import java.time.LocalDate
import java.util.UUID

const val TOGETHER = "together"

/** A bank account in view, with its latest known balance. */
data class Account(val key: String, val profile: String, val info: AccountInfo, val balance: Long, val asOf: LocalDate, val label: String)

/** What the screens show: one profile, or all of them together. */
class View(
    val items: List<Item>,
    val coverage: Coverage,
    val accounts: List<Account>,
    val budgets: Map<String, Long>,
    val trips: List<Trip>,
    val words: Map<String, String>,
    val rules: Map<String, String>,
    val aliases: Map<String, String>,
    val custom: Map<String, String>,
    val notBills: Set<String>,
    val rolls: Map<String, Roll> = emptyMap(),
    val splitRules: Map<String, SplitRule> = emptyMap(),
    val fixed: Set<String> = emptySet(),
    val cardDues: List<CardDue> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val goalOf: Map<String, String> = emptyMap(),
    val worth: List<Worth> = emptyList(),
    val icons: Map<String, String> = emptyMap(),
    /** The order categories were put in on this phone, if any. */
    val categoryOrder: List<String> = emptyList(),
    val sharedBudgets: Map<String, SharedBudget> = emptyMap(),
) {
    val categories: List<String> = arrange(categoryOrder, Categories.builtIn + custom.keys.filter { it !in Categories.builtIn }.sorted())
    /** Group names that are not categories themselves, which can still have a budget. */
    val groups: List<String> = custom.values.filter { it.isNotEmpty() && it !in categories }.distinct().sorted()
    val recurring: List<Recurring> by lazy { Insights.recurring(items, coverage, notBills) }

    /** What is free until the next salary, when there is enough to say. */
    fun free(today: LocalDate): Free? {
        val asOf = accounts.minOfOrNull { it.asOf } ?: return null
        return Plan.free(accounts.sumOf { it.balance }, asOf, today, items, recurring, coverage, cardDues)
    }

    /** What [name] has spent against its budget in [month]. */
    fun used(name: String, month: YearMonth): Long = items.filter { it.month == month }
        .let { list -> if (name == "Total") list.sumOf { it.budgeted } else Insights.used(list, name, custom) }

    /** Money left over from earlier months, for a budget that keeps it. */
    fun carry(name: String, month: YearMonth): Long {
        val limit = budgets[name] ?: return 0
        val roll = rolls[name] ?: return 0
        return Budgets.carry(limit, roll, month, { used(name, it) }, coverage::whole)
    }

    fun limit(name: String, month: YearMonth): Long? = budgets[name]?.let { it + carry(name, month) }

    companion object {
        fun of(view: String, profiles: List<Profile>, records: Map<String, Map<String, Record>>, categoryOrder: List<String> = emptyList()): View {
            val shown = profiles.filter { view == TOGETHER || it.id == view }
            val snaps = shown.associate { it.id to Snapshot(records[it.id].orEmpty().values) }
            // A joint account uploaded into two profiles has the same ids in both: count it once.
            val items = Resolve.markTransfers(
                snaps.flatMap { (id, s) -> Resolve.items(id, s, snaps.values) }.distinctBy { it.id }.sortedByDescending { it.txn.date })
            val spans = snaps.flatMap { (id, s) -> s.spansFor(id) }
            val accounts = items.filterNot { GPay.own(it.txn.account) }.groupBy { it.accountKey }.map { (key, list) ->
                val profile = list.first().profile
                val info = snaps.getValue(profile).accounts[list.first().txn.account] ?: AccountInfo(list.first().txn.account, "", "")
                val last = Ledger.ordered(list.map { it.txn }).last()
                val owner = shown.first { it.id == profile }.name
                Account(key, profile, info, last.balance, last.date, if (view == TOGETHER) "$owner ${info.label}" else info.label)
            }.sortedBy { it.label }
            fun <T> merged(pick: (Snapshot) -> Map<String, T>) = snaps.values.fold(emptyMap<String, T>()) { m, s -> m + pick(s) }
            val own = if (view == TOGETHER) Snapshot(records[TOGETHER].orEmpty().values) else snaps.values.firstOrNull()
            // Shared budgets belong to Together. On a phone with one profile, that profile is all there is of it.
            // If two profiles hold one of the same name, the newest counts.
            val shared = if (view != TOGETHER && profiles.size > 1) emptyMap() else snaps.flatMap { (id, s) -> s.sharedBudgets.map { id to it } }
                .sortedBy { it.second.updated }.associate { (id, r) -> r.id to SharedBudget(id, r) }
            val budgets = own?.budgets.orEmpty() + shared.mapValues { it.value.limit }
            return View(items, Coverage(spans), accounts, budgets, snaps.values.flatMap { it.trips }.distinctBy { it.id },
                merged { it.words }, merged { it.rules }, merged { it.aliases }, merged { it.categories },
                snaps.values.flatMap { it.notBills }.toSet(), own?.rolls.orEmpty().filterKeys { it !in shared } + shared.mapNotNull { (name, b) -> b.roll?.let { name to it } }, merged { it.splitRules }, snaps.values.flatMap { it.fixed }.toSet(), Plan.cardDues(items, spans),
                snaps.values.flatMap { it.goals }.distinctBy { it.id }.sortedBy { it.name.lowercase() }, merged { it.goalOf },
                snaps.values.flatMap { it.worth }, merged { it.icons }, categoryOrder, shared)
        }
    }
}

/** A Together budget held in [profile]. [covers] are the profiles it counted where it was last saved. */
data class SharedBudget(val profile: String, val limit: Long, val roll: Roll?, val covers: List<String>) {
    constructor(profile: String, r: Record) : this(profile, r.long("v"),
        if ("since" in r.body) Roll(Budgets.monthAt(r.long("since")), r.long("carry")) else null, r.list("covers"))
}

/** A change to one record. A null body deletes it. */
data class Change(val profile: String, val kind: String, val id: String, val body: Map<String, Any>?)

/** The records of every profile, kept in memory and written through to the database. */
class Library(private val db: Db, val device: String) {
    var profiles: List<Profile> = db.profiles().ifEmpty {
        listOf(Profile(UUID.randomUUID().toString(), "Me").also(db::saveProfile))
    }
        private set
    val records: MutableMap<String, MutableMap<String, Record>> = db.records().toMutableMap()

    fun view(view: String, categoryOrder: List<String> = emptyList()) = View.of(view, profiles, records, categoryOrder)

    private fun stamp(old: Record?) = maxOf(System.currentTimeMillis(), (old?.updated ?: 0) + 1)

    /** Applies the changes and returns what would undo them. */
    fun apply(changes: List<Change>): List<Change> {
        val undo = mutableListOf<Change>()
        for ((profile, list) in changes.groupBy { it.profile }) {
            val map = records.getOrPut(profile) { mutableMapOf() }
            val written = list.map { c ->
                val old = map["${c.kind}/${c.id}"]
                undo.add(Change(profile, c.kind, c.id, old?.takeUnless { it.deleted }?.body))
                Record(c.kind, c.id, stamp(old), device, c.body ?: emptyMap(), c.body == null).also { map[it.key] = it }
            }
            db.save(profile, written, profile in db.linked())
        }
        return undo.asReversed()
    }

    /** Adds records that already carry their own times, as from an import or a backup. The newest wins. */
    /** Adds the shares that repeating splits call for, and returns them. */
    fun applySplitRules(): List<Record> {
        val added = mutableListOf<Record>()
        for (profile in profiles) {
            val mine = records[profile.id] ?: continue
            if (mine.values.none { it.kind == Kind.SPLIT_RULE && !it.deleted }) continue
            val snap = Snapshot(mine.values)
            val new = SplitRules.shares(Resolve.items(profile.id, snap, listOf(snap)), snap.splitRules, mine, device)
            if (new.isNotEmpty()) { merge(profile.id, new); added += new }
        }
        return added
    }

    fun merge(profile: String, incoming: List<Record>, fromCloud: Boolean = false) {
        val map = records.getOrPut(profile) { mutableMapOf() }
        val winners = incoming.filter { it.beats(map[it.key]) }
        winners.forEach { map[it.key] = it }
        db.save(profile, winners, !fromCloud && profile in db.linked())
        // A name changed on another phone shows here too.
        val name = winners.firstOrNull { it.kind == Kind.PROFILE && it.id == "name" }?.str("v")
        if (!name.isNullOrEmpty() && profiles.any { it.id == profile }) {
            db.saveProfile(Profile(profile, name))
            profiles = db.profiles()
        }
    }

    fun saveProfile(p: Profile) {
        db.saveProfile(p)
        profiles = db.profiles()
        name(p)
    }

    /** Records the name, so that other phones get it. */
    fun name(p: Profile) {
        if (records[p.id]?.get("${Kind.PROFILE}/name")?.str("v") != p.name)
            apply(listOf(Change(p.id, Kind.PROFILE, "name", mapOf("v" to p.name))))
    }

    /** A profile whose contents are still on their way: its placeholder name must not be sent out. */
    fun placeholder(id: String) {
        db.saveProfile(Profile(id, "Shared profile"))
        profiles = db.profiles()
    }

    /** Nothing of the person's own in it yet. */
    fun empty(profile: String) = records[profile].orEmpty().values.all { it.kind == Kind.PROFILE }

    fun addProfile(name: String) = Profile(UUID.randomUUID().toString(), name).also(::saveProfile)

    fun deleteProfile(id: String) {
        db.deleteProfile(id)
        records.remove(id)
        profiles = db.profiles().ifEmpty { listOf(addProfile("Me")) }
    }
}
