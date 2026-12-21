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


data class SplitDiffRow(
    val left: DiffLine?,
    val right: DiffLine?
)

data class DiffChangeHunk(
    val index: Int,
    val additions: Int,
    val deletions: Int,
    val lines: List<DiffLine>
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

    /**
     * Groups contiguous ADDED/REMOVED runs into independently revertible hunks.
     */
    fun splitChangeHunks(unifiedDiff: String): List<DiffChangeHunk> {
        val parsed = parseUnifiedDiff(unifiedDiff).filter { it.type != DiffLineType.HUNK_HEADER }
        val hunks = mutableListOf<DiffChangeHunk>()
        var current = mutableListOf<DiffLine>()
        var adds = 0
        var dels = 0
        fun flush() {
            if (current.isNotEmpty()) {
                hunks.add(DiffChangeHunk(index = hunks.size, additions = adds, deletions = dels, lines = current.toList()))
                current = mutableListOf()
                adds = 0
                dels = 0
            }
        }
        for (line in parsed) {
            if (line.type == DiffLineType.ADDED || line.type == DiffLineType.REMOVED) {
                current.add(line)
                if (line.type == DiffLineType.ADDED) adds++ else dels++
            } else {
                flush()
            }
        }
        flush()
        return hunks
    }

    /**
     * Reconstructs the file content from a full unified diff with only [targetHunkIndex] reverted.
     */
    fun revertSingleHunk(unifiedDiff: String, targetHunkIndex: Int): String? {
        val parsed = parseUnifiedDiff(unifiedDiff).filter { it.type != DiffLineType.HUNK_HEADER }
        if (parsed.isEmpty()) return null
        val out = mutableListOf<String>()
        var hunkIdx = -1
        var inChange = false
        var found = false
        for (line in parsed) {
            when (line.type) {
                DiffLineType.CONTEXT -> {
                    inChange = false
                    out.add(line.content)
                }
                DiffLineType.ADDED -> {
                    if (!inChange) {
                        inChange = true
                        hunkIdx++
                        if (hunkIdx == targetHunkIndex) found = true
                    }
                    if (hunkIdx != targetHunkIndex) out.add(line.content)
                }
                DiffLineType.REMOVED -> {
                    if (!inChange) {
                        inChange = true
                        hunkIdx++
                        if (hunkIdx == targetHunkIndex) found = true
                    }
                    if (hunkIdx == targetHunkIndex) out.add(line.content)
                }
                DiffLineType.HUNK_HEADER -> Unit
            }
        }
        return if (found) out.joinToString("\n") else null
    }

    /**
     * Pairs REMOVED and ADDED runs line-by-line within each hunk, inserting null filler cells
     * on the shorter side so side-by-side split diff columns stay vertically aligned.
     */
    fun buildAlignedSplitRows(lines: List<DiffLine>): List<SplitDiffRow> {
        val rows = mutableListOf<SplitDiffRow>()
        var i = 0
        while (i < lines.size) {
            val cur = lines[i]
            when (cur.type) {
                DiffLineType.HUNK_HEADER, DiffLineType.CONTEXT -> {
                    rows.add(SplitDiffRow(left = cur, right = cur))
                    i++
                }
                DiffLineType.REMOVED -> {
                    val removedRun = mutableListOf<DiffLine>()
                    while (i < lines.size && lines[i].type == DiffLineType.REMOVED) {
                        removedRun.add(lines[i])
                        i++
                    }
                    val addedRun = mutableListOf<DiffLine>()
                    while (i < lines.size && lines[i].type == DiffLineType.ADDED) {
                        addedRun.add(lines[i])
                        i++
                    }
                    val maxLen = maxOf(removedRun.size, addedRun.size)
                    for (k in 0 until maxLen) {
                        rows.add(
                            SplitDiffRow(
                                left = removedRun.getOrNull(k),
                                right = addedRun.getOrNull(k)
                            )
                        )
                    }
                }
                DiffLineType.ADDED -> {
                    rows.add(SplitDiffRow(left = null, right = cur))
                    i++
                }
            }
        }
        return rows
    }
}
