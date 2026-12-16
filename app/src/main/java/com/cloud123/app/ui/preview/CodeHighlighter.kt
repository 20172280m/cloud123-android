package com.cloud123.app.ui.preview

/** 源码按行着色：纯 Kotlin 词法，不依赖 Compose，便于单测。 */
enum class CodeTokenRole {
    KEYWORD, TYPE, STRING, COMMENT, NUMBER, FUNCTION, ANNOTATION, PUNCT, TEXT
}

data class CodeToken(val text: String, val role: CodeTokenRole)

private val COMMON_KEYWORDS = setOf(
    "abstract", "as", "async", "await", "base", "break", "case", "catch", "class", "const",
    "constexpr", "continue", "crate", "debugger", "declare", "default", "defer", "delete", "do",
    "else", "enum", "event", "explicit", "export", "extends", "extern", "final", "finally", "fn",
    "for", "foreach", "friend", "func", "function", "get", "go", "goto", "if", "impl", "implements",
    "import", "in", "inline", "instanceof", "interface", "internal", "is", "let", "match", "mod",
    "move", "mut", "namespace", "new", "operator", "out", "override", "package", "params",
    "private", "protected", "pub", "public", "readonly", "record", "ref", "return", "sealed",
    "self", "set", "sizeof", "static", "struct", "super", "switch", "synchronized", "template",
    "this", "throw", "throws", "trait", "transient", "try", "type", "typealias", "typedef",
    "typename", "typeof", "union", "use", "using", "var", "virtual", "volatile", "where", "while",
    "with", "yield", "true", "false", "null", "nullptr", "nil", "undefined", "let", "val", "when",
    "by", "companion", "constructor", "data", "field", "file", "fun", "init", "inner", "lateinit",
    "object", "open", "reified", "sealed", "suspend", "tailrec", "vararg", "actual", "expect",
)

private val TYPES = setOf(
    "bool", "boolean", "byte", "char", "double", "float", "int", "long", "short", "signed",
    "unsigned", "uint", "ulong", "void", "string", "String", "i8", "i16", "i32", "i64", "i128",
    "u8", "u16", "u32", "u64", "u128", "f32", "f64", "isize", "usize", "Vec", "Option", "Result",
    "Box", "HashMap", "HashSet", "Array", "List", "Map", "Set", "Promise", "Date", "RegExp",
    "Error", "Int", "Double", "Float", "Boolean", "Byte", "Short", "Long", "Char", "Any", "Self",
    "Any", "Unit", "Nothing", "Number", "Object", "Integer", "Character",
)

private val PYTHON_KEYWORDS = setOf(
    "and", "as", "assert", "async", "await", "break", "class", "continue", "def", "del", "elif",
    "else", "except", "finally", "for", "from", "global", "if", "import", "in", "is", "lambda",
    "nonlocal", "not", "or", "pass", "raise", "return", "try", "while", "with", "yield", "None",
    "True", "False", "self", "match", "case",
)

private val SHELL_KEYWORDS = setOf(
    "if", "then", "else", "elif", "fi", "for", "while", "do", "done", "case", "esac", "function",
    "in", "select", "until", "time", "coproc", "return", "exit", "local", "export", "readonly",
    "declare", "typeset", "unset", "shift", "source", "alias", "unalias", "set", "trap", "wait",
    "echo", "printf", "read", "cd", "pwd", "test", "true", "false",
)

private val RUBY_KEYWORDS = setOf(
    "BEGIN", "END", "alias", "and", "begin", "break", "case", "class", "def", "defined?", "do",
    "else", "elsif", "end", "ensure", "false", "for", "if", "in", "module", "next", "nil", "not",
    "or", "redo", "rescue", "retry", "return", "self", "super", "then", "true", "undef", "unless",
    "until", "when", "while", "yield", "require", "require_relative", "attr_accessor", "puts",
)

private val SQL_KEYWORDS = setOf(
    "select", "from", "where", "and", "or", "not", "null", "insert", "into", "values", "update",
    "set", "delete", "create", "table", "alter", "drop", "index", "view", "join", "left", "right",
    "inner", "outer", "on", "group", "by", "order", "having", "limit", "offset", "as", "distinct",
    "union", "all", "case", "when", "then", "else", "end", "exists", "in", "like", "between",
    "primary", "key", "foreign", "references", "default", "count", "sum", "avg", "min", "max",
)

private val LUA_KEYWORDS = setOf(
    "and", "break", "do", "else", "elseif", "end", "false", "for", "function", "goto", "if", "in",
    "local", "nil", "not", "or", "repeat", "return", "then", "true", "until", "while",
)

private val CSS_KEYWORDS = setOf(
    "important", "media", "import", "keyframes", "font-face", "supports", "charset", "inherit",
    "initial", "unset", "none", "auto", "block", "flex", "grid", "absolute", "relative", "fixed",
)

private val CONFIG_KEYWORDS = setOf("true", "false", "null", "yes", "no", "on", "off")

private fun keywordsOf(language: CodeLanguage): Set<String> = when (language) {
    CodeLanguage.PYTHON -> PYTHON_KEYWORDS
    CodeLanguage.SHELL -> SHELL_KEYWORDS
    CodeLanguage.RUBY -> RUBY_KEYWORDS
    CodeLanguage.SQL -> SQL_KEYWORDS
    CodeLanguage.LUA -> LUA_KEYWORDS
    CodeLanguage.CSS -> COMMON_KEYWORDS + CSS_KEYWORDS
    CodeLanguage.CONFIG -> CONFIG_KEYWORDS
    else -> COMMON_KEYWORDS
}

private fun lineCommentOf(language: CodeLanguage): List<String> = when (language) {
    CodeLanguage.PYTHON, CodeLanguage.SHELL, CodeLanguage.RUBY, CodeLanguage.CONFIG -> listOf("#")
    CodeLanguage.SQL, CodeLanguage.LUA -> listOf("--", "//")
    CodeLanguage.CSS -> listOf("//")
    else -> listOf("//")
}

private fun supportsBlockComment(language: CodeLanguage): Boolean =
    language in setOf(CodeLanguage.CLIKE, CodeLanguage.CSS, CodeLanguage.SQL, CodeLanguage.MARKUP)

class CodeHighlighter(private val language: CodeLanguage) {
    private var inBlockComment = false
    private val keywords = keywordsOf(language)
    private val lineComments = lineCommentOf(language)
    private val blockComments = supportsBlockComment(language)

    fun highlight(line: String): List<CodeToken> {
        if (line.isEmpty()) return emptyList()
        val out = mutableListOf<CodeToken>()
        val buffer = StringBuilder()
        var index = 0

        fun flush(role: CodeTokenRole = CodeTokenRole.TEXT) {
            if (buffer.isEmpty()) return
            append(out, buffer.toString(), role)
            buffer.clear()
        }

        while (index < line.length) {
            if (inBlockComment) {
                val end = line.indexOf("*/", index)
                if (end < 0) {
                    flush()
                    append(out, line.substring(index), CodeTokenRole.COMMENT)
                    index = line.length
                } else {
                    flush()
                    append(out, line.substring(index, end + 2), CodeTokenRole.COMMENT)
                    index = end + 2
                    inBlockComment = false
                }
                continue
            }

            if (blockComments && line.startsWith("/*", index)) {
                flush()
                val end = line.indexOf("*/", index + 2)
                if (end < 0) {
                    append(out, line.substring(index), CodeTokenRole.COMMENT)
                    inBlockComment = true
                    index = line.length
                } else {
                    append(out, line.substring(index, end + 2), CodeTokenRole.COMMENT)
                    index = end + 2
                }
                continue
            }

            val comment = lineComments.firstOrNull { line.startsWith(it, index) }
            if (comment != null) {
                flush()
                append(out, line.substring(index), CodeTokenRole.COMMENT)
                break
            }

            val ch = line[index]
            if (ch == '"' || ch == '\'' || ch == '`') {
                flush()
                val end = stringEnd(line, index, ch)
                append(out, line.substring(index, end), CodeTokenRole.STRING)
                index = end
                continue
            }

            if (ch.isDigit() && (index == 0 || !isIdentPart(line[index - 1]))) {
                flush()
                var end = index + 1
                while (end < line.length && (line[end].isLetterOrDigit() || line[end] in ".xX_")) end++
                append(out, line.substring(index, end), CodeTokenRole.NUMBER)
                index = end
                continue
            }

            if (ch == '@' && index + 1 < line.length && isIdentStart(line[index + 1])) {
                flush()
                var end = index + 2
                while (end < line.length && isIdentPart(line[end])) end++
                append(out, line.substring(index, end), CodeTokenRole.ANNOTATION)
                index = end
                continue
            }

            if (isIdentStart(ch)) {
                flush()
                var end = index + 1
                while (end < line.length && isIdentPart(line[end])) end++
                val word = line.substring(index, end)
                val role = when {
                    word in keywords -> CodeTokenRole.KEYWORD
                    word in TYPES -> CodeTokenRole.TYPE
                    nextNonSpaceIsCall(line, end) -> CodeTokenRole.FUNCTION
                    else -> CodeTokenRole.TEXT
                }
                append(out, word, role)
                index = end
                continue
            }

            if (ch in "{}[]()<>,;.:=+-*/%&|!?~^$") {
                buffer.append(ch)
                index++
                continue
            }

            buffer.append(ch)
            index++
        }
        flush()
        return out
    }

    private fun nextNonSpaceIsCall(line: String, start: Int): Boolean {
        var i = start
        while (i < line.length && line[i].isWhitespace()) i++
        return i < line.length && line[i] == '('
    }

    private fun stringEnd(line: String, start: Int, quote: Char): Int {
        var i = start + 1
        while (i < line.length) {
            if (line[i] == '\\' && i + 1 < line.length) {
                i += 2
                continue
            }
            if (line[i] == quote) return i + 1
            i++
        }
        return line.length
    }

    private fun isIdentStart(ch: Char): Boolean = ch.isLetter() || ch == '_' || ch == '$'

    private fun isIdentPart(ch: Char): Boolean = isIdentStart(ch) || ch.isDigit()

    private fun append(out: MutableList<CodeToken>, text: String, role: CodeTokenRole) {
        if (text.isEmpty()) return
        val last = out.lastOrNull()
        if (last != null && last.role == role) {
            out[out.lastIndex] = last.copy(text = last.text + text)
        } else {
            out += CodeToken(text, role)
        }
    }
}

/** JSON 格式化行复用 C 系词法：字符串、数字、true/false/null 已覆盖。 */
fun highlightJsonLine(line: String): List<CodeToken> = CodeHighlighter(CodeLanguage.CLIKE).highlight(line)
