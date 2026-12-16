package com.cloud123.app.ui.preview

import com.cloud123.app.core.fileExtOf

/**
 * 文本族预览格式：与鸿蒙 model/TextPreview.ets 的白名单一致。
 * 分类只决定图标；能不能预览由后缀白名单决定。
 */
enum class ReadingFormat(val label: String) {
    PLAIN("文本"),
    MARKDOWN("Markdown"),
    JSON("JSON"),
    STRUCTURED("结构化"),
    NFO("NFO"),
    CODE("代码"),
    UNSUPPORTED("不支持"),
}

private val MARKDOWN_EXTENSIONS = setOf(
    "md", "markdown", "mdown", "mkd", "mkdn", "mdwn", "mdtext", "mdtxt", "markdn",
)
private val JSON_EXTENSIONS = setOf("json", "jsonc", "json5", "jsonl", "ndjson", "geojson", "webmanifest")
private val XML_EXTENSIONS = setOf("xml")
private val YAML_EXTENSIONS = setOf("yaml", "yml")
private val NFO_EXTENSIONS = setOf("nfo")
private val PLAIN_EXTENSIONS = setOf("txt", "text", "lrc", "srt", "ass", "ssa", "vtt", "sub")

/** 源码后缀 → 高亮语言家族。与鸿蒙 CodeHighlight.ets 的 FAMILY_EXTENSIONS 同口径。 */
private val CODE_EXTENSIONS: Map<String, CodeLanguage> = buildMap {
    fun add(language: CodeLanguage, vararg extensions: String) {
        extensions.forEach { put(it, language) }
    }
    add(
        CodeLanguage.CLIKE,
        "c", "h", "cpp", "cc", "cxx", "hpp", "hh", "hxx", "cs", "java", "kt", "kts",
        "swift", "go", "rs", "js", "jsx", "mjs", "cjs", "ts", "tsx", "mts", "cts", "m",
        "mm", "scala", "groovy", "gradle", "dart", "php", "phtml", "zig", "d", "v", "sv",
        "proto", "thrift",
    )
    add(CodeLanguage.PYTHON, "py", "pyi", "pyw", "pyx")
    add(CodeLanguage.SHELL, "sh", "bash", "zsh", "fish", "ksh", "command", "ps1", "psm1")
    add(CodeLanguage.RUBY, "rb", "rake", "gemspec", "podspec", "cr", "ex", "exs", "coffee")
    add(CodeLanguage.SQL, "sql", "ddl", "dml", "psql", "pgsql", "mysql", "hql")
    add(CodeLanguage.LUA, "lua")
    add(CodeLanguage.CSS, "css", "scss", "sass", "less", "styl")
    add(CodeLanguage.MARKUP, "html", "htm", "xhtml", "vue", "svelte", "astro", "jsp", "erb")
    add(
        CodeLanguage.CONFIG,
        "toml", "ini", "cfg", "conf", "properties", "env", "editorconfig", "gitignore",
        "gitconfig", "npmrc", "yarnrc",
    )
}

private val CODE_FILENAMES = mapOf(
    "makefile" to CodeLanguage.SHELL,
    "gnumakefile" to CodeLanguage.SHELL,
    "dockerfile" to CodeLanguage.CONFIG,
    "containerfile" to CodeLanguage.CONFIG,
    "justfile" to CodeLanguage.SHELL,
    "rakefile" to CodeLanguage.RUBY,
    "gemfile" to CodeLanguage.RUBY,
    "podfile" to CodeLanguage.RUBY,
    "brewfile" to CodeLanguage.RUBY,
    "vagrantfile" to CodeLanguage.RUBY,
    "procfile" to CodeLanguage.SHELL,
    "cmakelists.txt" to CodeLanguage.CONFIG,
)

fun codeLanguageOf(fileName: String): CodeLanguage? {
    val name = fileName.trim().lowercase()
    CODE_FILENAMES[name]?.let { return it }
    return CODE_EXTENSIONS[fileExtOf(name)]
}

/** 文件名 → 阅读格式；UNSUPPORTED 表示不在自研白名单内。 */
fun readingFormatOf(fileName: String): ReadingFormat {
    val ext = fileExtOf(fileName)
    return when {
        ext in MARKDOWN_EXTENSIONS -> ReadingFormat.MARKDOWN
        ext in JSON_EXTENSIONS -> ReadingFormat.JSON
        ext in XML_EXTENSIONS || ext in YAML_EXTENSIONS -> ReadingFormat.STRUCTURED
        ext in NFO_EXTENSIONS -> ReadingFormat.NFO
        codeLanguageOf(fileName) != null -> ReadingFormat.CODE
        ext in PLAIN_EXTENSIONS -> ReadingFormat.PLAIN
        else -> ReadingFormat.UNSUPPORTED
    }
}

enum class CodeLanguage(val label: String) {
    CLIKE("C / JVM / JS"),
    PYTHON("Python"),
    SHELL("Shell"),
    RUBY("Ruby"),
    SQL("SQL"),
    LUA("Lua"),
    CSS("CSS"),
    MARKUP("Markup"),
    CONFIG("Config"),
}
