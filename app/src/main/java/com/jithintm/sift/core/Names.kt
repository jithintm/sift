package com.jithintm.sift.core

/** Finds a person already on file, so that one friend is not saved under two spellings. */
object Names {
    private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    /** Known people who may be who is meant: "Ravi K" and "Ravi Kumar" find each other. */
    fun suggest(known: List<String>, typed: String): List<String> {
        val t = words(typed)
        if (t.isEmpty()) return known
        return known.filter { name ->
            val n = words(name)
            t.all { w -> n.any { it.startsWith(w) } } || n.all { w -> t.any { it.startsWith(w) } }
        }
    }

    /** [typed] in the spelling already on file, if it is the same name but for capitals and spaces. */
    fun canonical(known: List<String>, typed: String): String =
        known.firstOrNull { words(it) == words(typed) } ?: typed.trim()
}
