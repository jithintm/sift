package com.jithintm.sift.data

import com.jithintm.sift.core.Record
import com.jithintm.sift.core.Vault
import org.json.JSONArray
import org.json.JSONObject

/** A password-locked copy of every profile. Saved statement passwords are not part of it. */
object Backup {
    fun write(profiles: List<Profile>, records: Map<String, Map<String, Record>>, password: String): ByteArray {
        val all = JSONArray()
        for (p in profiles) {
            val list = JSONArray()
            records[p.id].orEmpty().values.forEach { r ->
                list.put(JSONObject().put("kind", r.kind).put("id", r.id).put("updated", r.updated).put("author", r.author)
                    .put("deleted", r.deleted).put("body", JSONObject(r.body)))
            }
            all.put(JSONObject().put("id", p.id).put("name", p.name).put("records", list))
        }
        return Vault.lock(all.toString().toByteArray(), password)
    }

    /** Null when the password is wrong or the file is not a backup. */
    fun read(bytes: ByteArray, password: String): List<Pair<Profile, List<Record>>>? {
        val plain = Vault.open(bytes, password) ?: return null
        return runCatching {
            val all = JSONArray(plain.decodeToString())
            List(all.length()) { i ->
                val p = all.getJSONObject(i)
                val list = p.getJSONArray("records")
                Profile(p.getString("id"), p.getString("name")) to List(list.length()) { j ->
                    val r = list.getJSONObject(j)
                    Record(r.getString("kind"), r.getString("id"), r.getLong("updated"), r.getString("author"),
                        Db.body(r.getJSONObject("body")), r.getBoolean("deleted"))
                }
            }
        }.getOrNull()
    }
}
