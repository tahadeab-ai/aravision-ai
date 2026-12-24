package ai.tahadeab.aravision.core.common

/**
 * Pure-Kotlin LCS line diff engine for comparing any two saved documents or PDFs locally.
 */
object DocumentDiff {
    enum class Kind { SAME, ADDED, REMOVED }

    data class Line(
        val kind: Kind,
        val text: String,
        val oldLineNumber: Int? = null,
        val newLineNumber: Int? = null,
    )

    data class Summary(
        val unchanged: Int,
        val added: Int,
        val removed: Int,
        val similarityPercent: Int,
    )

    data class Result(
        val lines: List<Line>,
        val summary: Summary,
    )

    fun compare(oldText: String, newText: String, maxLines: Int = 600): Result {
        val a = oldText.split(Regex("\\r?\\n")).take(maxLines)
        val b = newText.split(Regex("\\r?\\n")).take(maxLines)
        val m = a.size
        val n = b.size

        // Standard DP table for LCS over lines (capped at maxLines to keep memory < 1.5 MB).
        val dp = Array(m + 1) { IntArray(n + 1) }
        for (i in m - 1 downTo 0) {
            for (j in n - 1 downTo 0) {
                dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1
                else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }

        val out = mutableListOf<Line>()
        var i = 0
        var j = 0
        var unchanged = 0
        var added = 0
        var removed = 0
        while (i < m && j < n) {
            when {
                a[i] == b[j] -> {
                    out.add(Line(Kind.SAME, a[i], i + 1, j + 1))
                    unchanged++
                    i++
                    j++
                }
                dp[i + 1][j] >= dp[i][j + 1] -> {
                    out.add(Line(Kind.REMOVED, a[i], i + 1, null))
                    removed++
                    i++
                }
                else -> {
                    out.add(Line(Kind.ADDED, b[j], null, j + 1))
                    added++
                    j++
                }
            }
        }
        while (i < m) {
            out.add(Line(Kind.REMOVED, a[i], i + 1, null))
            removed++
            i++
        }
        while (j < n) {
            out.add(Line(Kind.ADDED, b[j], null, j + 1))
            added++
            j++
        }

        val total = maxOf(1, unchanged + added + removed)
        val similarity = ((unchanged * 100.0) / total).toInt().coerceIn(0, 100)
        return Result(out, Summary(unchanged, added, removed, similarity))
    }
}
