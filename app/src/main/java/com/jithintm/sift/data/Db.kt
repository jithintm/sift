package com.jithintm.sift.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Base64
import com.jithintm.sift.core.Link
import com.jithintm.sift.core.Record
import org.json.JSONArray
import org.json.JSONObject

data class Profile(val id: String, val name: String)

class Db(context: Context) : SQLiteOpenHelper(context.applicationContext, "sift.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE profiles (id TEXT PRIMARY KEY, name TEXT NOT NULL)")
        db.execSQL("CREATE TABLE records (profile TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL, updated INTEGER NOT NULL, " +
            "author TEXT NOT NULL, deleted INTEGER NOT NULL, body TEXT NOT NULL, PRIMARY KEY (profile, kind, id))")
        sync(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) sync(db)
    }

    /** What is still to be sent, and what this phone holds for each synced profile. */
    private fun sync(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE outbox (profile TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL, PRIMARY KEY (profile, kind, id))")
        db.execSQL("CREATE TABLE links (profile TEXT PRIMARY KEY, secret BLOB, cursor INTEGER NOT NULL, recovery TEXT NOT NULL)")
    }

    fun linked(): Set<String> = readableDatabase.rawQuery("SELECT profile FROM links", null).use { c ->
        buildSet { while (c.moveToNext()) add(c.getString(0)) }
    }

    fun link(profile: String): Link? = readableDatabase
        .rawQuery("SELECT secret, cursor, recovery FROM links WHERE profile = ?", arrayOf(profile)).use { c ->
            if (!c.moveToFirst()) null else Link(profile,
                if (c.isNull(0)) null else Keys.open(c.getBlob(0)), c.getLong(1),
                c.getString(2).let { if (it.isEmpty()) "" else String(Keys.open(Base64.decode(it, Base64.NO_WRAP))) })
        }

    fun saveLink(l: Link) {
        writableDatabase.insertWithOnConflict("links", null, ContentValues().apply {
            put("profile", l.profile); put("secret", l.key?.let(Keys::seal)); put("cursor", l.cursor)
            put("recovery", if (l.recovery.isEmpty()) "" else Base64.encodeToString(Keys.seal(l.recovery.toByteArray()), Base64.NO_WRAP))
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun removeLink(profile: String) {
        writableDatabase.delete("links", "profile = ?", arrayOf(profile))
        writableDatabase.delete("outbox", "profile = ?", arrayOf(profile))
    }

    private fun mark(db: SQLiteDatabase, profile: String, kind: String, id: String) {
        db.insertWithOnConflict("outbox", null, ContentValues().apply { put("profile", profile); put("kind", kind); put("id", id) },
            SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun markAll(profile: String) {
        writableDatabase.execSQL("INSERT OR IGNORE INTO outbox SELECT profile, kind, id FROM records WHERE profile = ?", arrayOf(profile))
    }

    fun dirty(profile: String): List<Pair<String, String>> = readableDatabase
        .rawQuery("SELECT kind, id FROM outbox WHERE profile = ?", arrayOf(profile)).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
        }

    fun unmark(profile: String, records: List<Record>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            records.forEach { db.delete("outbox", "profile = ? AND kind = ? AND id = ?", arrayOf(profile, it.kind, it.id)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun profiles(): List<Profile> = readableDatabase.rawQuery("SELECT id, name FROM profiles ORDER BY rowid", null).use { c ->
        buildList { while (c.moveToNext()) add(Profile(c.getString(0), c.getString(1))) }
    }

    fun saveProfile(p: Profile) {
        val v = ContentValues().apply { put("id", p.id); put("name", p.name) }
        if (writableDatabase.update("profiles", v, "id = ?", arrayOf(p.id)) == 0) writableDatabase.insert("profiles", null, v)
    }

    fun deleteProfile(id: String) {
        removeLink(id)
        writableDatabase.delete("records", "profile = ?", arrayOf(id))
        writableDatabase.delete("profiles", "id = ?", arrayOf(id))
    }

    /** Every record, by profile and then by key. */
    fun records(): Map<String, MutableMap<String, Record>> = readableDatabase
        .rawQuery("SELECT profile, kind, id, updated, author, deleted, body FROM records", null).use { c ->
            val out = mutableMapOf<String, MutableMap<String, Record>>()
            while (c.moveToNext()) {
                // Parsing the JSON is the slow part, so a body already parsed is used again.
                val text = c.getString(6)
                val id = "${c.getString(0)}/${c.getString(1)}/${c.getString(2)}"
                val kept = parsed[id]?.takeIf { it.first == text }?.second ?: body(JSONObject(text)).also { parsed[id] = text to it }
                val r = Record(c.getString(1), c.getString(2), c.getLong(3), c.getString(4), kept, c.getInt(5) == 1)
                out.getOrPut(c.getString(0)) { mutableMapOf() }[r.key] = r
            }
            out
        }

    fun save(profile: String, records: List<Record>, send: Boolean) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (r in records) {
                db.insertWithOnConflict("records", null, ContentValues().apply {
                    put("profile", profile); put("kind", r.kind); put("id", r.id); put("updated", r.updated)
                    put("author", r.author); put("deleted", if (r.deleted) 1 else 0); put("body", JSONObject(r.body).toString())
                }, SQLiteDatabase.CONFLICT_REPLACE)
                if (send) mark(db, profile, r.kind, r.id)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        private val parsed = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Map<String, Any>>>()

        fun body(o: JSONObject): Map<String, Any> = o.keys().asSequence().associateWith { key ->
            val v = o.get(key)
            if (v is JSONArray) List(v.length()) { v.getString(it) } else v
        }
    }
}
