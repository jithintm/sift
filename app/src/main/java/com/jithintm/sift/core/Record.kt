package com.jithintm.sift.core

/**
 * Everything a profile holds is a set of small records. Each is changed on its own, so two devices
 * editing different things never overwrite each other: for one record the newest change wins.
 */
data class Record(
    val kind: String,
    val id: String,
    val updated: Long,
    val author: String,
    val body: Map<String, Any> = emptyMap(),
    val deleted: Boolean = false,
) {
    val key: String get() = "$kind/$id"
    fun str(name: String): String = body[name] as? String ?: ""
    fun long(name: String): Long = (body[name] as? Number)?.toLong() ?: 0L
    fun flag(name: String): Boolean = body[name] as? Boolean ?: false
    fun list(name: String): List<String> = (body[name] as? List<*>)?.map { it.toString() } ?: emptyList()

    fun beats(other: Record?): Boolean =
        other == null || updated > other.updated || (updated == other.updated && author > other.author)
}

object Kind {
    const val TXN = "txn"
    const val STATEMENT = "statement"
    const val ACCOUNT = "account"
    const val CATEGORY_OF = "cat"
    const val NOTE = "note"
    const val TAGS = "tags"
    const val OUTSIDE = "outside"
    const val TRIP_OF = "tripOf"
    const val REFUND = "refund"
    const val SHARE = "share"
    const val REVIEWED = "reviewed"
    const val RULE = "rule"
    const val WORD = "word"
    const val ALIAS = "alias"
    const val CATEGORY = "category"
    const val BUDGET = "budget"
    const val SPLIT_RULE = "splitRule"
    /** A category whose spending is a fixed cost. */
    const val FIXED = "fixed"
    const val GOAL = "goal"
    /** Which goal a payment counts towards; "" for none. */
    const val GOAL_OF = "goalOf"
    /** One asset or loan on one day, id "name|day". */
    const val WORTH = "worth"
    const val TRIP = "trip"
    const val NOT_BILL = "notbill"
    /** A payment the user expects money back for. Not [REFUND], which links money that did come. */
    const val AWAIT = "awaitRefund"
    /** A budget for the Together view, kept in a profile so that it syncs with whoever shares it. */
    const val SHARED_BUDGET = "sharedBudget"
    /** The profile's own name, so that it travels with sync. */
    const val PROFILE = "profile"
}
