package com.jithintm.sift.core

import org.json.JSONArray
import org.json.JSONObject

/** A newer version published on GitHub. A beta is a GitHub pre-release. [sha256] is "" when GitHub gave none. */
data class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String, val beta: Boolean = false) {
    companion object {
        private fun parts(v: String) = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

        fun newer(candidate: String, than: String): Boolean {
            val a = parts(candidate)
            val b = parts(than)
            for (i in 0 until maxOf(a.size, b.size)) {
                val d = (a.getOrNull(i) ?: 0) - (b.getOrNull(i) ?: 0)
                if (d != 0) return d > 0
            }
            return false
        }

        /** The highest version in GitHub's release list that is newer than [current], on this channel. */
        fun newest(list: String, current: String, beta: Boolean): Pair<Release, String>? {
            val all = JSONArray(list)
            var best: Pair<Release, String>? = null
            for (i in 0 until all.length()) {
                val json = all.getJSONObject(i).toString()
                val r = parse(json, current, beta) ?: continue
                if (best == null || newer(r.version, best.first.version)) best = r to json
            }
            return best
        }

        /** One release, when it is newer than [current], on this channel and carries an APK. */
        fun parse(json: String, current: String, beta: Boolean = false): Release? {
            val o = JSONObject(json)
            val version = o.optString("tag_name").removePrefix("v")
            val pre = o.optBoolean("prerelease")
            if (o.optBoolean("draft") || (pre && !beta) || !newer(version, current)) return null
            val assets = o.optJSONArray("assets") ?: return null
            val apk = (0 until assets.length()).map(assets::getJSONObject).firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
            val url = apk.optString("browser_download_url")
            if (!url.startsWith("https://github.com/")) return null
            val notes = o.optString("body").lines().joinToString("\n") { it.replace("**", "").replace(Regex("^#+ *"), "").replace(Regex("^[-*] +"), "•  ") }.trim()
            return Release(version, notes, url, apk.optLong("size"), apk.optString("digest").removePrefix("sha256:").takeIf { it.length == 64 }.orEmpty(), pre)
        }
    }
}
