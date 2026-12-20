package dev.jin.coder.proot

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

data class AnsiStyledSegment(
    val text: String,
    val fgColorHex: Long? = null,
    val isBold: Boolean = false
)

data class AnsiScreenLine(
    val id: Long,
    val segments: List<AnsiStyledSegment>,
    val isError: Boolean = false,
    val isSystem: Boolean = false
) {
    val plainText: String get() = segments.joinToString("") { it.text }
}

/**
 * Lightweight VT100/ANSI terminal emulator supporting cursor movement, screen clear,
 * progress-bar carriage return (\r), SGR 16/256 color attributes, and alternate screen buffers
 * (used by apt, pip, vim, htop, and TUI tools inside Debian PRoot).
 */
class AnsiTerminalBuffer(
    private val maxScrollback: Int = 600
) {
    private val scrollback = mutableListOf<AnsiScreenLine>()
    private val activeLines = mutableListOf<MutableList<StyledChar>>()
    private var cursorRow = 0
    private var cursorCol = 0
    private var currentFg: Long? = null
    private var currentBold = false
    private var inAltScreen = false
    private var savedMainLines: List<MutableList<StyledChar>> = emptyList()
    private var nextId = 1L

    private val escBuf = StringBuilder()
    private var parsingEsc = false
    private var parsingCsi = false
    private var parsingOsc = false

    private data class StyledChar(
        val ch: Char,
        val fgColorHex: Long? = null,
        val isBold: Boolean = false
    )

    @Synchronized
    fun appendSystemLine(text: String, isError: Boolean = false) {
        val clean = text.replace(Regex("\u001B\\[[;\\d]*[ -/]*[@-~]"), "")
        if (clean.isEmpty()) return
        scrollback.add(
            AnsiScreenLine(
                id = nextId++,
                segments = listOf(AnsiStyledSegment(clean)),
                isError = isError,
                isSystem = !isError
            )
        )
        trimScrollback()
    }

    @Synchronized
    fun feedOutput(chunk: String) {
        for (c in chunk) {
            when {
                parsingOsc -> {
                    if (c == '\u0007' || c == '\\') {
                        parsingOsc = false
                        parsingEsc = false
                    }
                }
                parsingCsi -> {
                    if (c in '@'..'~') {
                        handleCsi(escBuf.toString(), c)
                        escBuf.clear()
                        parsingCsi = false
                        parsingEsc = false
                    } else {
                        escBuf.append(c)
                    }
                }
                parsingEsc -> {
                    when (c) {
                        '[' -> {
                            parsingCsi = true
                            escBuf.clear()
                        }
                        ']' -> {
                            parsingOsc = true
                            escBuf.clear()
                        }
                        '(', ')' -> {
                            parsingEsc = false
                        }
                        else -> {
                            parsingEsc = false
                        }
                    }
                }
                c == '\u001B' -> {
                    parsingEsc = true
                }
                c == '\r' -> {
                    cursorCol = 0
                }
                c == '\n' -> {
                    if (!inAltScreen) {
                        commitCurrentLineToScrollback()
                    } else {
                        cursorRow++
                        ensureRow(cursorRow)
                        cursorCol = 0
                    }
                }
                c == '\b' -> {
                    if (cursorCol > 0) cursorCol--
                }
                c == '\t' -> {
                    val spaces = 4 - (cursorCol % 4)
                    repeat(spaces) { putChar(' ') }
                }
                c.code >= 32 -> {
                    putChar(c)
                }
            }
        }
    }

    @Synchronized
    fun clear() {
        scrollback.clear()
        activeLines.clear()
        cursorRow = 0
        cursorCol = 0
    }

    @Synchronized
    fun snapshotLines(): List<AnsiScreenLine> {
        val result = ArrayList<AnsiScreenLine>(scrollback.size + activeLines.size)
        if (!inAltScreen) {
            result.addAll(scrollback)
        }
        activeLines.forEachIndexed { idx, row ->
            if (row.isNotEmpty()) {
                result.add(
                    AnsiScreenLine(
                        id = -(idx + 1L),
                        segments = compactRow(row)
                    )
                )
            }
        }
        return result.takeLast(maxScrollback)
    }

    private fun putChar(ch: Char) {
        ensureRow(cursorRow)
        val row = activeLines[cursorRow]
        while (row.size <= cursorCol) {
            row.add(StyledChar(' '))
        }
        row[cursorCol] = StyledChar(ch, currentFg, currentBold)
        cursorCol++
    }

    private fun ensureRow(rowIdx: Int) {
        while (activeLines.size <= rowIdx) {
            activeLines.add(mutableListOf())
        }
    }

    private fun commitCurrentLineToScrollback() {
        ensureRow(cursorRow)
        val row = activeLines[cursorRow]
        val segs = if (row.isEmpty()) listOf(AnsiStyledSegment(" ")) else compactRow(row)
        scrollback.add(AnsiScreenLine(id = nextId++, segments = segs))
        trimScrollback()
        row.clear()
        cursorCol = 0
    }

    private fun trimScrollback() {
        while (scrollback.size > maxScrollback) {
            scrollback.removeAt(0)
        }
    }

    private fun handleCsi(params: String, cmd: Char) {
        when (cmd) {
            'm' -> handleSgr(params)
            'K' -> {
                ensureRow(cursorRow)
                val row = activeLines[cursorRow]
                val mode = params.toIntOrNull() ?: 0
                when (mode) {
                    0 -> if (cursorCol < row.size) row.subList(cursorCol, row.size).clear()
                    1 -> for (i in 0 until minOf(cursorCol + 1, row.size)) row[i] = StyledChar(' ')
                    2 -> row.clear()
                }
            }
            'J' -> {
                val mode = params.toIntOrNull() ?: 0
                if (mode == 2 || mode == 3) {
                    activeLines.clear()
                    cursorRow = 0
                    cursorCol = 0
                }
            }
            'H', 'f' -> {
                val parts = params.split(';')
                val r = (parts.getOrNull(0)?.toIntOrNull() ?: 1).coerceAtLeast(1) - 1
                val c = (parts.getOrNull(1)?.toIntOrNull() ?: 1).coerceAtLeast(1) - 1
                cursorRow = r.coerceAtMost(80)
                cursorCol = c.coerceAtMost(240)
                ensureRow(cursorRow)
            }
            'A' -> cursorRow = (cursorRow - (params.toIntOrNull() ?: 1)).coerceAtLeast(0)
            'B' -> {
                cursorRow = (cursorRow + (params.toIntOrNull() ?: 1)).coerceAtMost(80)
                ensureRow(cursorRow)
            }
            'C' -> cursorCol = (cursorCol + (params.toIntOrNull() ?: 1)).coerceAtMost(240)
            'D' -> cursorCol = (cursorCol - (params.toIntOrNull() ?: 1)).coerceAtLeast(0)
            'h' -> {
                if (params == "?1049" || params == "?47") {
                    savedMainLines = activeLines.map { it.toMutableList() }
                    activeLines.clear()
                    inAltScreen = true
                    cursorRow = 0
                    cursorCol = 0
                }
            }
            'l' -> {
                if (params == "?1049" || params == "?47") {
                    activeLines.clear()
                    savedMainLines.forEach { activeLines.add(it.toMutableList()) }
                    inAltScreen = false
                }
            }
        }
    }

    private fun handleSgr(params: String) {
        if (params.isBlank()) {
            currentFg = null
            currentBold = false
            return
        }
        val codes = params.split(';').mapNotNull { it.toIntOrNull() }
        var i = 0
        while (i < codes.size) {
            when (val code = codes[i]) {
                0 -> {
                    currentFg = null
                    currentBold = false
                }
                1 -> currentBold = true
                22 -> currentBold = false
                39 -> currentFg = null
                in 30..37 -> currentFg = ansiBasicColor(code - 30, bright = false)
                in 90..97 -> currentFg = ansiBasicColor(code - 90, bright = true)
                38 -> {
                    // 38;5;n extended palette or 38;2;r;g;b truecolor
                    if (i + 2 < codes.size && codes[i + 1] == 5) {
                        val idx = codes[i + 2]
                        currentFg = if (idx < 16) ansiBasicColor(idx % 8, bright = idx >= 8) else 0xFFD9DEE7
                        i += 2
                    } else if (i + 4 < codes.size && codes[i + 1] == 2) {
                        val r = codes[i + 2].coerceIn(0, 255).toLong()
                        val g = codes[i + 3].coerceIn(0, 255).toLong()
                        val b = codes[i + 4].coerceIn(0, 255).toLong()
                        currentFg = (0xFFL shl 24) or (r shl 16) or (g shl 8) or b
                        i += 4
                    }
                }
            }
            i++
        }
    }

    private fun ansiBasicColor(idx: Int, bright: Boolean): Long = when (idx) {
        0 -> if (bright) 0xFF6E7681 else 0xFF484F58
        1 -> if (bright) 0xFFFF7B72 else 0xFFF85149
        2 -> if (bright) 0xFF7EE787 else 0xFF3FB950
        3 -> if (bright) 0xFFFFD580 else 0xFFD29922
        4 -> if (bright) 0xFF79C0FF else 0xFF58A6FF
        5 -> if (bright) 0xFFD2A8FF else 0xFFBC8CFF
        6 -> if (bright) 0xFFA5D6FF else 0xFF39C5CF
        else -> if (bright) 0xFFF0F6FC else 0xFFD9DEE7
    }

    private fun compactRow(row: List<StyledChar>): List<AnsiStyledSegment> {
        if (row.isEmpty()) return emptyList()
        val result = mutableListOf<AnsiStyledSegment>()
        val sb = StringBuilder()
        var activeFg = row.first().fgColorHex
        var activeBold = row.first().isBold
        for (cell in row) {
            if (cell.fgColorHex != activeFg || cell.isBold != activeBold) {
                result.add(AnsiStyledSegment(sb.toString(), activeFg, activeBold))
                sb.clear()
                activeFg = cell.fgColorHex
                activeBold = cell.isBold
            }
            sb.append(cell.ch)
        }
        if (sb.isNotEmpty()) {
            result.add(AnsiStyledSegment(sb.toString().trimEnd(), activeFg, activeBold))
        }
        return result
    }

    companion object {
        fun toAnnotatedString(line: AnsiScreenLine, defaultColor: Color): AnnotatedString = buildAnnotatedString {
            line.segments.forEach { seg ->
                val color = seg.fgColorHex?.let { Color(it) } ?: defaultColor
                withStyle(
                    SpanStyle(
                        color = color,
                        fontWeight = if (seg.isBold) FontWeight.Bold else FontWeight.Normal
                    )
                ) {
                    append(seg.text)
                }
            }
        }
    }
}
