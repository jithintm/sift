package com.jithintm.sift.data

import com.jithintm.sift.core.Link
import com.jithintm.sift.core.Record

data class Profile(val id: String, val name: String)

class Db {
    private val profiles = LinkedHashMap<String, Profile>()
    private val saved = LinkedHashMap<String, LinkedHashMap<String, Record>>()
    private val links = LinkedHashMap<String, Link>()
    private val outbox = LinkedHashMap<String, LinkedHashSet<String>>()

    fun profiles() = profiles.values.toList()
    fun saveProfile(p: Profile) { profiles[p.id] = p }
    fun records() = saved.mapValues { it.value.toMutableMap() }
    fun save(profile: String, records: List<Record>, send: Boolean) {
        for (r in records) {
            saved.getOrPut(profile) { LinkedHashMap() }[r.key] = r
            if (send) outbox.getOrPut(profile) { LinkedHashSet() }.add(r.key)
        }
    }
    fun linked(): Set<String> = links.keys.toSet()
    fun link(profile: String) = links[profile]
    fun saveLink(l: Link) { links[l.profile] = l }
    fun removeLink(profile: String) { links.remove(profile); outbox.remove(profile) }
    fun markAll(profile: String) { outbox.getOrPut(profile) { LinkedHashSet() }.addAll(saved[profile]?.keys.orEmpty()) }
    fun dirty(profile: String) = outbox[profile].orEmpty().map { it.substringBefore('/') to it.substringAfter('/') }
    fun unmark(profile: String, records: List<Record>) { records.forEach { outbox[profile]?.remove(it.key) } }
    fun deleteProfile(id: String) { removeLink(id); saved.remove(id); profiles.remove(id) }
}
