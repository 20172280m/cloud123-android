package com.cloud123.app.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject

/** 只导入可无损执行的字段；未知字段和未支持模板不能靠 ignoreUnknownKeys 悄悄丢掉。 */
internal object HarmonyRenameRule {
    private val json = Json { encodeDefaults = true }
    private val types = mapOf("replace" to "REPLACE", "folder" to "FOLDER", "setname" to "SETNAME", "separator" to "SEPARATOR", "add" to "ADD", "delete" to "DELETE", "move" to "MOVE", "case" to "CASE", "chsc" to "CHSC", "width" to "WIDTH", "datetime" to "DATETIME", "stripAffix" to "STRIP_AFFIX", "space" to "SPACE", "stripReleaseGroup" to "STRIP_RELEASE_GROUP")
    private val allKeys = JSONObject(json.encodeToString(RenameRule(RenameRuleType.REPLACE))).keys().asSequence().toSet()
    private val requiredLegacyKeys = setOf(
        "type", "findMode", "find", "replaceWith", "caseSensitive", "firstOnly",
        "replaceScope", "replaceIncludeFiles", "replaceIncludeFolders", "textCase", "newName",
        "seqTarget", "position", "start", "digits", "separator", "at", "text", "delLetters",
        "delDigits", "delSpecial", "delNumbering", "delPunct", "delUnits", "delArrows",
        "delDrawing", "delRange", "delFrom", "delFromDir", "delTo", "delToDir", "caseMode",
        "chscMode", "widthMode", "spaceMode", "dateSource", "dateParts", "folderLevel",
        "moveStart", "moveTo", "stripPrefix", "stripSuffix", "syncCompanions",
    )
    fun convert(source: JSONObject): RenameRule? {
        val rawType = source.opt("type") as? String ?: return null
        val type = types[rawType] ?: return null
        if (source.keys().asSequence().any { it !in allKeys } || requiredLegacyKeys.any { !source.has(it) }) return null
        val row = JSONObject(source.toString()).put("type", type)
        val rule = json.decodeFromString<RenameRule>(row.toString())
        if (RenameEngine.validate(rule).isNotEmpty()) return null
        if (rule.type == RenameRuleType.REPLACE && (Regex("[{}]").containsMatchIn(rule.replaceWith) || rule.findMode == "regex")) return null
        // ICU 港台异体与鸿蒙词典尚不能证明一致；释放组和繁简规则保留平台差异说明。
        if (rule.type in setOf(RenameRuleType.CHSC, RenameRuleType.STRIP_RELEASE_GROUP)) return null
        if (rule.type == RenameRuleType.REPLACE && (rule.findMode !in setOf("normal", "regex") || rule.replaceScope !in setOf("name", "extension", "full"))) return null
        if (rule.type == RenameRuleType.WIDTH && rule.widthMode !in setOf("full2halfEn", "full2halfZh", "half2fullEn", "half2fullZh")) return null
        if (rule.type == RenameRuleType.SETNAME && (rule.seqTarget !in setOf("new", "existing") || rule.position !in setOf("prefix", "suffix"))) return null
        if (rule.type == RenameRuleType.FOLDER && (rule.folderLevel !in setOf("parent", "grandparent") || rule.position !in setOf("prefix", "suffix"))) return null
        if (rule.type == RenameRuleType.CASE && rule.caseMode !in setOf("lower", "upper", "title", "first", "capitalized", "")) return null
        if (rule.type == RenameRuleType.REPLACE && rule.textCase !in setOf("lower", "upper", "title", "first", "capitalized", "")) return null
        if (rule.type == RenameRuleType.SPACE && rule.spaceMode !in setOf("trim", "collapse", "all")) return null
        if (rule.type == RenameRuleType.DATETIME && rule.dateSource !in setOf("created", "modified", "now")) return null
        if (rule.dateParts.any { it !in setOf("name", "year", "month", "day", "hour", "minute") }) return null
        return rule
    }
}
