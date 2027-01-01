package com.jithintm.sift.core

object Categories {
    const val SELF = "Self transfer"
    const val REPAID = "Repayment"
    const val INVEST = "Investments"
    const val OTHER = "Other"
    const val TRANSFERS = "Transfers"
    /** A loan to someone: owed back, so not spending. */
    const val LENT = "Lent"

    /** Money in these is neither spending nor income. */
    val ignored = setOf(SELF, REPAID, LENT)

    val builtIn = listOf("Food", "Groceries", "Transport", "Shopping", "Bills", "Rent", "Entertainment", "Health",
        "Travel", "Education", "EMI & loans", INVEST, "Cash", "Charges", "Salary", "Interest", TRANSFERS, LENT, SELF, REPAID, OTHER)

    // Keywords of four letters or fewer must be a whole word; longer ones may sit inside a word.
    private val keywords: List<Pair<String, String>> = listOf(
        "Food" to "swiggy zomato pizza burger domino kfc mcdonald donalds subway cafe coffee restaurant bakery biryani food foods dhaba eatery juice chai tea dosa shawarma starbucks chaayos kitchen chinese cuisine cusine deli brownie kopitiam truffles gourmet canteen cafeteria bakers bakes sweets biriyani mess juices refreshment snacks icecream",
        "Groceries" to "bigbasket blinkit zepto instamart dmart supermarket grocery grocer kirana vegetable fruits milk dairy provision provisions hypermarket vegetables stores mart chicken fish meat",
        "Transport" to "uber ola olacabs rapido metro petrol fuel fuels filling hpcl iocl bpcl fastag parking auto toll bmtc ksrtc",
        "Travel" to "irctc railways redbus makemytrip goibibo indigo airindia vistara akasa oyo airbnb cleartrip ixigo",
        "Shopping" to "amazon flipkart myntra ajio meesho nykaa decathlon croma ikea lenskart reliancedigital trends uniqlo onitsuka hamleys timex fashions bazaar retail",
        "Bills" to "airtel jio bsnl vodafone recharge broadband electricity kseb bescom tneb msedcl water gas postpaid dth asianet atria sanchar",
        "Entertainment" to "netflix spotify entertainment hotstar primevideo bookmyshow youtube sonyliv zee5 cinema pvr inox steam playstation",
        "Health" to "pharmacy pharma medical medicals medplus apollo hospital clinic diagnostic dental 1mg netmeds pharmeasy opticals",
        "Education" to "school college university udemy coursera tuition fees",
        "Rent" to "rent nobroker",
        "EMI & loans" to "emi loan bajajfinance bajajfin homecredit",
        INVEST to "zerodha groww kuvera mutual sip ppf nps upstox indmoney bsestarmf",
    ).flatMap { (category, words) -> words.split(" ").map { it to category } }

    private val ifsc = Regex("""\b[A-Za-z]{4}0[A-Za-z0-9]{6}\b""")
    private val handle = Regex("""@[A-Za-z]+""")

    /** Bank codes and the bank part of UPI ids say nothing about what was bought. */
    private fun words(s: String) =
        s.replace(ifsc, " ").replace(handle, " ").lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    private fun matches(keyword: String, words: List<String>) =
        if (keyword.length <= 4) keyword in words else words.any { keyword in it }

    private val brands = mapOf(
        "swiggy" to "Swiggy", "groww" to "Groww", "zomato" to "Zomato", "amazon" to "Amazon", "flipkart" to "Flipkart", "netflix" to "Netflix",
        "spotify" to "Spotify", "bigbasket" to "BigBasket", "blinkit" to "Blinkit", "zepto" to "Zepto", "uber" to "Uber",
        "olacabs" to "Ola", "rapido" to "Rapido", "irctc" to "IRCTC", "myntra" to "Myntra", "airtel" to "Airtel",
        "bookmyshow" to "BookMyShow", "dominos" to "Domino's", "mcdonald" to "McDonald's", "starbucks" to "Starbucks",
    )

    private val noise = setOf("upi", "dr", "cr", "p2a", "p2m", "mob", "imps", "neft", "rtgs", "pos", "ach", "d", "c", "payment", "transfer", "to", "by")

    private fun rawPayee(narration: String): String {
        val n = narration.trim().replace(Regex("\\s+"), " ")
        val up = n.uppercase()
        val dash = n.split("-").map { it.trim() }.filter { it.isNotEmpty() }
        val slash = n.split("/").map { it.trim() }.filter { it.isNotEmpty() }
        val name = when {
            // SBI, IDFC and Federal separate the parts with slashes.
            slash.size >= 3 && ("UPI" in up || "IMPS" in up) -> slash.firstOrNull { part ->
                part.count(Char::isLetter) >= 3 && part.lowercase().split(" ", "-").any { it !in noise } && "@" !in part && !ifsc.matches(part)
            }
            // "UPI-AUTOPAY-name-…" names the payee one part later.
            up.startsWith("UPI-AUTOPAY-") -> dash.getOrNull(2)
            up.startsWith("UPI-") -> dash.getOrNull(1)
            // Standing instructions on the debit card: "ME DC SI <card> name".
            up.startsWith("ME DC SI ") -> n.substring(9).replace(Regex("""^[\dXx*]{8,}\s*"""), "")
            up.startsWith("IMPS-") || up.startsWith("NEFT") || up.startsWith("RTGS") -> dash.getOrNull(2)
            up.startsWith("ACH") -> dash.getOrNull(1)
            up.startsWith("POS ") && '*' in n -> n.substringAfterLast('*')
            up.startsWith("POS ") -> n.substring(4).replace(Regex("""^[\dXx*]{8,}\s*"""), "")
            else -> null
        }
        return (name?.takeIf { it.isNotBlank() } ?: n).take(40).trim()
    }

    /** A readable name for the person or shop. */
    private val cashMachine = Regex("^(NWD|ATW|EAW)-|\\bATM\\b|\\bCASH (WDL|WITHDRAWAL)\\b", RegexOption.IGNORE_CASE)

    /** Bank entries that are the same thing every time: name and category. */
    private val known = listOf(
        Regex("^UPI-(AUTOPAY-)?GOOGLE ?(PLAY|INDIA ?DIGITAL)", RegexOption.IGNORE_CASE) to ("Google Play" to "Entertainment"),
        // A card payment where the bank printed only numbers for the shop.
        Regex("^POS [\\dXx]{8,} \\d{9,}[^*]*$", RegexOption.IGNORE_CASE) to ("Card payment" to "Other"),
        Regex("^ACH C- ?SAL-", RegexOption.IGNORE_CASE) to ("Salary" to "Salary"),
        Regex("^INTEREST PAID", RegexOption.IGNORE_CASE) to ("Interest" to "Interest"),
        Regex("^UPI-LITE-", RegexOption.IGNORE_CASE) to ("UPI Lite top-up" to "Cash"),
        Regex("^CC ?[\\dXx]{8,}.*AUTOPAY", RegexOption.IGNORE_CASE) to ("Credit card bill" to "Bills"),
        Regex("^RFX |^\\w+BTT\\w* ?DPO|DPO\\d+ [SCI]GST", RegexOption.IGNORE_CASE) to ("Forex charges" to "Charges"),
    )

    /** Wordings banks use for what they take themselves. */
    private val fee = Regex("\\b(CHG|CHGS|CHRG|CHRGS|(ANNUAL|LATE|JOINING|RENEWAL|LATE PAYMENT) FEES?|MARKUP|PENALTY|PENAL)\\b", RegexOption.IGNORE_CASE)
    /** Rows the user raised by paying someone, where the same words mean a school's or a shop's fee. */
    private val paidSomeone = Regex("^(UPI|IMPS|NEFT|RTGS|POS)\\b", RegexOption.IGNORE_CASE)
    private val cardBill = Regex("^CC ?[\\dXx]{8,}.*AUTOPAY|CRED[ .-]?CLUB|CREDIT ?CARD|BILLDESK.*CARD", RegexOption.IGNORE_CASE)
    /** A payment that settles a credit card. */
    fun isCardBill(narration: String) = cardBill.containsMatchIn(narration)

    fun payee(narration: String, aliases: Map<String, String> = emptyMap()): String {
        known.firstOrNull { it.first.containsMatchIn(narration) }?.let { return aliases[it.second.first] ?: it.second.first }
        val raw = if (cashMachine.containsMatchIn(narration) && !narration.startsWith("UPI", true)) "ATM withdrawal" else rawPayee(narration)
        if (raw == "ATM withdrawal") return aliases[raw] ?: raw
        val lower = raw.lowercase()
        // A company often trades under another name, which its UPI address gives: "…-BOOKMYSHOW@…".
        val address = narration.substringBefore('@', "").substringAfterLast('-').lowercase()
        val name = brands.entries.firstOrNull { matches(it.key, words(lower)) }?.value
            ?: brands[address].takeIf { narration.startsWith("UPI-", true) }
            ?: lower.split(" ").joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
        return aliases[name] ?: name
    }

    data class Result(val category: String, val tags: List<String>)

    /** [rules] are corrections, payee to category. [own] are the user's words, and beat the built-in list. */
    fun of(t: Txn, payee: String, rules: Map<String, String>, own: Map<String, String>): Result {
        val w = words(t.narration)
        val mine = own.entries.filter { matches(it.key.lowercase(), w) }
        val builtInHit = keywords.filter { matches(it.first, w) }
        val found = (mine.map { it.key.lowercase() } + builtInHit.map { it.first }).distinct()
        // "bajajfin" and "bajajfinance" are one name; the longer spelling stands for both.
        val tags = found.filterNot { a -> a !in own && found.any { it != a && it.startsWith(a) } }.take(3)
        val up = t.narration.uppercase()
        val out = t.amount < 0
        val category = rules[payee]
            ?: mine.firstOrNull()?.value
            ?: known.firstOrNull { it.first.containsMatchIn(t.narration) }?.second?.second
            ?: when {
                !out && "SALARY" in up -> "Salary"
                !out && ("INTEREST" in up || "INT.PD" in up) -> "Interest"
                // Before the cash rule: "ATM decline chg" takes no cash out.
                out && !paidSomeone.containsMatchIn(t.narration) && fee.containsMatchIn(t.narration) -> "Charges"
                out && w.any { it == "atm" || it == "atw" || it == "nwd" || it == "eaw" || it == "awb" } -> "Cash"
                out && ("CHARGE" in up || "CHGS" in up) -> "Charges"
                else -> builtInHit.firstOrNull()?.second
                    ?: if (listOf("UPI", "IMPS", "NEFT", "RTGS").any { it in up }) TRANSFERS else OTHER
            }
        return Result(category, tags)
    }
}
