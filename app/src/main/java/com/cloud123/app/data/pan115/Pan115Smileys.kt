package com.cloud123.app.data.pan115

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// The name survives across 115 clients even when the code is missing or from a different set.
internal val pan115Smileys = linkedMapOf(
    "开心" to "😄", "微笑" to "😊", "大笑" to "😆", "偷笑" to "🤭", "可爱" to "🥰", "调皮" to "😜",
    "害羞" to "☺️", "呲牙" to "😁", "捂脸" to "🤦", "笑哭" to "😂", "流泪" to "😢", "大哭" to "😭",
    "发呆" to "😶", "惊讶" to "😮", "疑问" to "🤔", "尴尬" to "😅", "流汗" to "😓", "生气" to "😠",
    "酷" to "😎", "色" to "😍", "亲亲" to "😘", "爱心" to "❤️", "玫瑰" to "🌹", "抱抱" to "🤗",
    "赞" to "👍", "强" to "👍", "握手" to "🤝", "鼓掌" to "👏", "胜利" to "✌️", "再见" to "👋",
    "坏笑" to "😏", "愉快" to "😄", "睡" to "😴", "困" to "🥱", "发怒" to "😡", "白眼" to "🙄",
    "OK" to "👌", "谢谢" to "🙏", "抱拳" to "🤝", "心碎" to "💔", "嘘" to "🤫", "吐" to "🤮",
)
// Public 115 default smiley catalog. ChatFaceCache uses the versioned filenames below.
internal val default115Faces = linkedMapOf(
    "开心" to "https://yun.115.com/0/face/1bd4061373e13420b5eb46b083922aba.png?t=1475121908",
    "大笑" to "https://yun.115.com/0/face/d9e9dd9cb27214a82022ec3ef2fe855f.png?t=1475121899",
    "偷笑" to "https://yun.115.com/0/face/fb7fbc763d54cda400bf460f4ec762ab.png?t=1475121901",
    "傻笑" to "https://yun.115.com/0/face/adf965ea0af39d20efd67c89754b17d3.png?t=1475121908",
    "拜拜" to "https://yun.115.com/0/face/1dcbcb1f3110609a85d42516849aae8d.png?t=1475121900",
    "心动" to "https://yun.115.com/0/face/a87756f75b9ddcb317ae1d78e063fd54.png?t=1475121902",
    "飞吻" to "https://yun.115.com/0/face/05a4f117ea588925ca4319d9d8aaac81.png?t=1475121901",
    "撒娇" to "https://yun.115.com/0/face/120c4609adb4a96821e4619f65fec0b0.png?t=1475121908",
    "礼物" to "https://yun.115.com/0/face/dc03cd9ca550dc57284116d39f5ad194.png?t=1475121905",
    "想哭" to "https://yun.115.com/0/face/f51068a94d2e153f99ed4948c5c5a4e6.png?t=1475121908",
    "拥抱" to "https://yun.115.com/0/face/35cd2ec6b4e0aad82faaf6aa80e4640e.png?t=1475121901",
    "害羞" to "https://yun.115.com/0/face/25b067defdc851004a22e065a5585f30.png?t=1475121900",
    "酷" to "https://yun.115.com/0/face/116aed6c27ecb35236c18cc2947ecd6a.png?t=1475121908",
    "疑问" to "https://yun.115.com/0/face/5fbb3212cde67bdb37605ae65a43f1f4.png?t=1475121899",
    "惊讶" to "https://yun.115.com/0/face/d16bf93a289b9474562242206dc161fb.png?t=1475121900",
    "我晕" to "https://yun.115.com/0/face/29caf6f8e6141767ba002d89aaf8e38f.png?t=1475121899",
    "愤怒" to "https://yun.115.com/0/face/b6971f4fe026b1686662424d8d7258e4.png?t=1475121903",
    "泪奔" to "https://yun.115.com/0/face/13e722514c7fc568151a08c0429ef01a.png?t=1475121904",
    "囧" to "https://yun.115.com/0/face/1eb4dc271f6d21e65517e261560bc275.png?t=1475121901",
    "叹气" to "https://yun.115.com/0/face/0b31c8e65ebeeefbf4d04b00ae3ff50f.png?t=1475121905",
    "恐惧" to "https://yun.115.com/0/face/f8a1a42cc4f5a5fb8dca6d5a9140421d.png?t=1475121899",
    "明白" to "https://yun.115.com/0/face/2adc549eb07743fc0e5d57b760ce34cb.png?t=1475121902",
    "加油" to "https://yun.115.com/0/face/cfb7d7e2065d4ebb45ffef9ab9c98756.png?t=1475121905",
    "鼓掌" to "https://yun.115.com/0/face/966f2f047506bc379925e88827ea4062.png?t=1475121899",
    "努力" to "https://yun.115.com/0/face/4ea839ec909d69e4034e4887f13b8932.png?t=1475121902",
    "吃惊" to "https://yun.115.com/0/face/639d15b5eb27ddfc6f7d1353d91c5cff.png?t=1475121904",
    "流汗" to "https://yun.115.com/0/face/c87fe4c7cc995492ecfec5e80d3c5d5b.png?t=1475121902",
    "无语" to "https://yun.115.com/0/face/7700e80b27a72b9d895cea83bb01f17a.png?t=1475121906",
    "鄙视" to "https://yun.115.com/0/face/190b2cd0f055a67db09b21b09dc27127.png?t=1475121906",
    "饿了" to "https://yun.115.com/0/face/0e3822a220767aef11114e7ef00b7cc7.png?t=1475121903",
    "吃饭" to "https://yun.115.com/0/face/96d8bbd663b5ce009cf168c65a66ec2c.png?t=1475121900",
    "睡觉" to "https://yun.115.com/0/face/cb0a5e5e6c62c226534e533290a8375f.png?t=1475121901",
    "唱歌" to "https://yun.115.com/0/face/c589f53ee3064dc7b8bf0630ae00cbee.png?t=1475121902",
    "爱心" to "https://yun.115.com/0/face/5f6875e94d26e91a479a84b8486419a5.png?t=1475121905",
    "心碎" to "https://yun.115.com/0/face/4f58af6936f10b73277c98fbbf7322bf.png?t=1475121901",
    "猪头" to "https://yun.115.com/0/face/8020bd9697fe52b15ce13a943291edf4.png?t=1475121902",
    "便便" to "https://yun.115.com/0/face/dbe11856484b740504818090ada18624.png?t=1475121902",
)
private val draftFace = Regex("""\[([^\[\]\n]{1,20})\]""")
internal fun encode115Faces(text: String): String = draftFace.replace(text) {
    val name = it.groupValues[1]
    if (name in default115Faces) "{/:$name}" else it.value
}
internal val smileyToken = Regex("""\{/([^:{}\n]{0,48}):([^{}\n]{1,48})\}""")
internal fun displaySmileys(value: String): String = smileyToken.replace(value) {
    val name = it.groupValues[2].trim()
    pan115Smileys[name] ?: "[$name]"
}

private fun JsonObject.field(vararg keys: String) = keys.firstNotNullOfOrNull { Pan115Mappers.directString(this, it) }.orEmpty()
private fun JsonElement?.firstValue() = if (this is JsonArray) firstOrNull() else this
private fun remoteImage(value: String, host: String = ""): String {
    val path = when {
        value.isBlank() -> return ""
        value.startsWith("//") -> "https:$value"
        host.isNotBlank() && !value.startsWith("http", true) -> host.trimEnd('/') + "/" + value.trimStart('/')
        else -> value
    }
    val url = path.toHttpUrlOrNull() ?: return ""
    return url.takeIf { it.username.isEmpty() && it.password.isEmpty() }?.toString().orEmpty()
}

internal fun chatImage(element: JsonElement?): String {
    val first = element.firstValue()
    if (first is JsonPrimitive) return remoteImage(first.contentOrNull.orEmpty())
    val obj = first as? JsonObject ?: return ""
    return remoteImage(obj.field("url", "url_medium", "url_big", "url_large", "url_raw", "url_small", "src", "thumb", "img", "image", "icon"),
        obj.field("url_host").let { if (it.startsWith("//")) "https:$it" else it })
}

internal data class ChatSmiley(val url: String, val id: String, val label: String)
internal fun chatSmiley(body: JsonObject, text: String): ChatSmiley? {
    val token = smileyToken.matchEntire(text)
    if (token != null) return ChatSmiley(default115Faces[token.groupValues[2]].orEmpty(), token.groupValues[1], displaySmileys(text))
    val keys = listOf("smiley", "emoji", "face", "sticker", "expression", "emoticon", "e")
    val value = keys.firstNotNullOfOrNull { body[it] }.firstValue()
    val obj = value as? JsonObject
    val raw = (value as? JsonPrimitive)?.contentOrNull.orEmpty()
    val url = chatImage(value).ifBlank { remoteImage(body.field("emoji_url", "face_url", "sticker_url")) }
        .ifBlank { if (body.field("type").lowercase() in keys) chatImage(body) else "" }
    val id = body.field("emoji_id", "face_id", "emoticon_id").ifBlank { obj?.field("id", "code", "smiley_id").orEmpty() }
        .ifBlank { raw.takeIf { url.isBlank() && it.length <= 48 && '/' !in it }.orEmpty() }
    val name = obj?.field("name", "alt", "title").orEmpty().ifBlank { id }
    if (value == null && id.isEmpty() && url.isEmpty()) return null
    val label = pan115Smileys[name] ?: when {
        name.isBlank() || name.all(Char::isDigit) -> "[表情]"
        else -> displaySmileys(name)
    }
    return ChatSmiley(url.ifBlank { default115Faces[name].orEmpty() }, id, label)
}
