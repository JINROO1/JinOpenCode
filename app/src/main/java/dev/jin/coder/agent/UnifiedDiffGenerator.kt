package dev.jin.coder.agent

import kotlin.math.max

enum class DiffLineType {
    CONTEXT,
    ADDED,
    REMOVED,
    HUNK_HEADER
}

data class DiffLine(
    val type: DiffLineType,
    val oldLineNumber: Int?,
    val newLineNumber: Int?,
    val content: String
)

data class DiffComputation(
    val unifiedDiff: String,
    val lines: List<DiffLine>,
    val additions: Int,
    val deletions: Int
)

object UnifiedDiffGenerator {

    fun compute(
        filePath: String,
        before: String,
        after: String
    ): DiffComputation {
        val oldLines = if (before.isEmpty()) emptyList() else before.lines()
        val newLines = if (after.isEmpty()) emptyList() else after.lines()

        val lcsMatrix = Array(oldLines.size + 1) { IntArray(newLines.size + 1) }
        for (i in oldLines.indices.reversed()) {
            for (j in newLines.indices.reversed()) {
                lcsMatrix[i][j] = if (oldLines[i] == newLines[j]) {
                    lcsMatrix[i + 1][j + 1] + 1
                } else {
                    max(lcsMatrix[i + 1][j], lcsMatrix[i][j + 1])
                }
            }
        }

        val rawDiff = mutableListOf<DiffLine>()
        var i = 0
        var j = 0
        var oldNum = 1
        var newNum = 1
        var additions = 0
        var deletions = 0

        while (i < oldLines.size && j < newLines.size) {
            when {
                oldLines[i] == newLines[j] -> {
                    rawDiff.add(DiffLine(DiffLineType.CONTEXT, oldNum++, newNum++, oldLines[i]))
                    i++
                    j++
                }
                lcsMatrix[i + 1][j] >= lcsMatrix[i][j + 1] -> {
                    rawDiff.add(DiffLine(DiffLineType.REMOVED, oldNum++, null, oldLines[i]))
                    deletions++
                    i++
                }
                else -> {
                    rawDiff.add(DiffLine(DiffLineType.ADDED, null, newNum++, newLines[j]))
                    additions++
                    j++
                }
            }
        }
        while (i < oldLines.size) {
            rawDiff.add(DiffLine(DiffLineType.REMOVED, oldNum++, null, oldLines[i]))
            deletions++
            i++
        }
        while (j < newLines.size) {
            rawDiff.add(DiffLine(DiffLineType.ADDED, null, newNum++, newLines[j]))
            additions++
            j++
        }

        val header = "@@ -1,${oldLines.size} +1,${newLines.size} @@ $filePath"
        val displayLines = buildList {
            add(DiffLine(DiffLineType.HUNK_HEADER, null, null, header))
            addAll(rawDiff)
        }

        val textBuilder = StringBuilder()
        textBuilder.appendLine("--- a/$filePath")
        textBuilder.appendLine("+++ b/$filePath")
        textBuilder.appendLine(header)
        for (line in rawDiff) {
            val prefix = when (line.type) {
                DiffLineType.ADDED -> "+"
                DiffLineType.REMOVED -> "-"
                DiffLineType.CONTEXT -> " "
                DiffLineType.HUNK_HEADER -> ""
            }
            textBuilder.appendLine("$prefix${line.content}")
        }

        return DiffComputation(
            unifiedDiff = textBuilder.toString().trimEnd(),
            lines = displayLines,
            additions = additions,
            deletions = deletions
        )
    }

    fun parseUnifiedDiff(unifiedDiff: String): List<DiffLine> {
        val result = mutableListOf<DiffLine>()
        var oldLine = 1
        var newLine = 1
        for (raw in unifiedDiff.lines()) {
            when {
                raw.startsWith("--- ") || raw.startsWith("+++ ") -> Unit
                raw.startsWith("@@") -> {
                    result.add(DiffLine(DiffLineType.HUNK_HEADER, null, null, raw))
                }
                raw.startsWith("+") -> {
                    result.add(DiffLine(DiffLineType.ADDED, null, newLine++, raw.drop(1)))
                }
                raw.startsWith("-") -> {
                    result.add(DiffLine(DiffLineType.REMOVED, oldLine++, null, raw.drop(1)))
                }
                else -> {
                    val content = if (raw.startsWith(" ")) raw.drop(1) else raw
                    result.add(DiffLine(DiffLineType.CONTEXT, oldLine++, newLine++, content))
                }
            }
        }
        return result
    }
}
