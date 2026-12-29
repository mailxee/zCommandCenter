package com.example.xcommandcenter.domain

/** Where a decision is (§2.105). */
enum class DecisionStatus(val label: String) {
    OPEN("Open"),
    DECIDED("Decided"),
    REVIEWED("Reviewed"),
    /** A later decision revisited it and was made. */
    SUPERSEDED("Superseded"),
    ;

    /** Decided, reviewed or superseded: what was thought then is kept as it was. */
    val frozen: Boolean get() = this != OPEN
}

/** At the review: was it a good decision, given what was known then (not only how it turned out)? */
enum class DecisionVerdict(val label: String) {
    NONE("Not judged"),
    GOOD("Good decision"),
    MIXED("Partly"),
    POOR("Poor decision"),
}

/** The weighted matrix (§2.105): each option's total, out of the most it could have. */
object DecisionMatrix {
    const val MIN = 1
    const val MAX = 5

    /**
     * Each option's total as a share of the best possible, 0 to 1, by option position; null for an
     * option with no scores. [weights] are by criterion position; [scores] by (option, criterion).
     */
    fun totals(options: Int, weights: List<Int>, scores: Map<Pair<Int, Int>, Int>): List<Double?> =
        (0 until options).map { o ->
            val scored = weights.indices.filter { (o to it) in scores }
            if (scored.isEmpty() || weights.isEmpty()) null
            else weights.indices.sumOf { c -> weights[c] * (scores[o to c] ?: 0) }.toDouble() / (weights.sum() * MAX)
        }

    /** The option with the highest total, if one is clearly ahead (no tie). */
    fun best(totals: List<Double?>): Int? {
        val top = totals.filterNotNull().maxOrNull() ?: return null
        val at = totals.indices.filter { totals[it] == top }
        return at.singleOrNull()
    }

    /**
     * Prompts from WRAP (Heath brothers) and the pre-mortem (Klein), shown while a decision is open;
     * a two-way door gets the first two only.
     */
    val prompts = listOf(
        "Widen: is there a third option, or a way to do both?",
        "What would make you change your mind? Look for evidence against your favourite.",
        "10/10/10: how will you feel about this in 10 minutes, 10 months and 10 years?",
        "What would you tell a friend in your place to do?",
        "Prepare to be wrong: what will tell you it isn't working, and when will you check?",
    )
}
