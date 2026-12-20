package dev.jin.coder.ui.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString

enum class SyntaxTokenKind {
    KEYWORD,
    STRING,
    COMMENT,
    NUMBER
}

data class SyntaxSpan(
    val start: Int,
    val endExclusive: Int,
    val kind: SyntaxTokenKind
)

/**
 * Lightweight, zero-dependency syntax tokenizer for mobile code viewing across
 * Kotlin, Java, JS/TS, Python, Go, Rust, JSON, HTML/CSS, and Shell.
 */
object SyntaxHighlighter {
    private val CODE_KEYWORDS = setOf(
        "fun", "val", "var", "class", "object", "interface", "enum", "data", "sealed", "open",
        "override", "private", "public", "internal", "protected", "suspend", "inline", "return",
        "if", "else", "when", "for", "while", "do", "try", "catch", "finally", "throw", "import",
        "package", "null", "true", "false", "this", "super", "is", "in", "as", "break", "continue",
        "function", "const", "let", "export", "default", "async", "await", "new", "typeof", "void",
        "def", "from", "elif", "except", "pass", "None", "True", "False", "lambda", "with", "yield",
        "fn", "pub", "struct", "impl", "trait", "match", "mut", "use", "mod", "func", "go", "defer",
        "chan", "select", "type", "static", "final", "extends", "implements", "switch", "case"
    )
    private val NUMBER_REGEX = Regex("\\b\\d+(?:\\.\\d+)?\\b")
    private val WORD_REGEX = Regex("\\b[A-Za-z_][A-Za-z0-9_]*\\b")

    fun tokenizeLine(line: String, fileExtension: String): List<SyntaxSpan> {
        val ext = fileExtension.lowercase()
        val spans = mutableListOf<SyntaxSpan>()
        val hashComments = ext in setOf("py", "sh", "yaml", "yml", "toml", "rb", "ini", "env")
        val slashComments = ext in setOf("kt", "kts", "java", "js", "jsx", "ts", "tsx", "mjs", "cjs", "go", "rs", "c", "h", "cpp", "hpp", "cs", "css", "php", "swift")

        var commentStart = line.length
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (ch == '"' || ch == '\'' || (ch == '`' && ext in setOf("js", "jsx", "ts", "tsx", "mjs"))) {
                val quote = ch
                val start = i
                i++
                while (i < line.length) {
                    if (line[i] == '\\' && i + 1 < line.length) {
                        i += 2
                        continue
                    }
                    if (line[i] == quote) {
                        i++
                        break
                    }
                    i++
                }
                spans.add(SyntaxSpan(start, i, SyntaxTokenKind.STRING))
                continue
            }
            if (slashComments && ch == '/' && i + 1 < line.length && line[i + 1] == '/') {
                commentStart = i
                spans.add(SyntaxSpan(i, line.length, SyntaxTokenKind.COMMENT))
                break
            }
            if (hashComments && ch == '#') {
                commentStart = i
                spans.add(SyntaxSpan(i, line.length, SyntaxTokenKind.COMMENT))
                break
            }
            i++
        }

        val codeSlice = line.substring(0, commentStart)
        fun insideString(pos: Int): Boolean =
            spans.any { it.kind == SyntaxTokenKind.STRING && pos >= it.start && pos < it.endExclusive }

        if (ext != "json") {
            WORD_REGEX.findAll(codeSlice).forEach { m ->
                if (!insideString(m.range.first) && m.value in CODE_KEYWORDS) {
                    spans.add(SyntaxSpan(m.range.first, m.range.last + 1, SyntaxTokenKind.KEYWORD))
                }
            }
        }
        NUMBER_REGEX.findAll(codeSlice).forEach { m ->
            if (!insideString(m.range.first)) {
                spans.add(SyntaxSpan(m.range.first, m.range.last + 1, SyntaxTokenKind.NUMBER))
            }
        }
        return spans.sortedBy { it.start }
    }

    fun highlightLine(
        line: String,
        fileExtension: String,
        baseColor: Color,
        keywordColor: Color,
        stringColor: Color,
        commentColor: Color,
        numberColor: Color
    ): AnnotatedString = buildAnnotatedString {
        append(line)
        if (line.isEmpty()) return@buildAnnotatedString
        addStyle(SpanStyle(color = baseColor), 0, line.length)
        for (span in tokenizeLine(line, fileExtension)) {
            if (span.start < 0 || span.endExclusive > line.length || span.start >= span.endExclusive) continue
            val color = when (span.kind) {
                SyntaxTokenKind.KEYWORD -> keywordColor
                SyntaxTokenKind.STRING -> stringColor
                SyntaxTokenKind.COMMENT -> commentColor
                SyntaxTokenKind.NUMBER -> numberColor
            }
            addStyle(SpanStyle(color = color), span.start, span.endExclusive)
        }
    }
}
