package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.AiSubtitleConfig
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.PlayerLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class AiTranslationOptions(
    val targetLang: PlayerLanguage = PlayerLanguage.ZH,
    val removeFillers: Boolean = true,
    val removeSdh: Boolean = true,
) {
    val targetLangPromptName: String
        get() = when (targetLang) {
            PlayerLanguage.ZH, PlayerLanguage.AUTO -> "简体中文"
            PlayerLanguage.EN -> "English"
            PlayerLanguage.JA -> "日本語"
            PlayerLanguage.KO -> "한국어"
        }
}

/**
 * 基于 OpenAI 兼容 `/chat/completions` 接口的字幕批量翻译器。
 * 规则清洗与提示词双重约束「去除语气词」与「去除听障词（SDH）」。
 */
object AiSubtitleTranslator {
    private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val versionedPathRegex = Regex("/v\\d+(?:[a-z0-9._-]*)?$", RegexOption.IGNORE_CASE)

    private val defaultClient: OkHttpClient by lazy {
        AppGraph.http.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .callTimeout(50, TimeUnit.SECONDS)
            .build()
    }

    internal fun normalizeChatCompletionsUrl(rawBaseUrl: String): String {
        val trimmed = rawBaseUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) throw ApiException("请先填写 AI 接口 Base URL")
        val lower = trimmed.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            throw ApiException("Base URL 需以 http:// 或 https:// 开头")
        }
        return when {
            lower.endsWith("/chat/completions") -> trimmed
            versionedPathRegex.containsMatchIn(lower) -> "$trimmed/chat/completions"
            else -> "$trimmed/v1/chat/completions"
        }
    }

    internal fun buildSystemPrompt(options: AiTranslationOptions): String {
        val fillerRule = if (options.removeFillers) {
            "2. 去除无实义的语气词、口吃和犹豫填充词（如 uh, um, er, hmm, well, 呃, 嗯, 啊, 哦, 唉 等）；若整句只包含语气词，对应输出为空字符串 \"\"。"
        } else {
            "2. 保留说话人的语气词、感叹词和犹豫停顿，尽量忠实还原原有口吻。"
        }
        val sdhRule = if (options.removeSdh) {
            "3. 去除所有听障辅助描述、音效说明、背景音乐符号及说话人名字标签（如 [music], (sighs), ♪, [开门声], （笑声）, JOHN: 等）；若整句仅为音效/听障描述，对应输出为空字符串 \"\"。"
        } else {
            "3. 保留听障辅助描述、音效说明、音乐符号及说话人标签，将其翻译为目标语言并保留原有括号/音符格式。"
        }
        return buildString {
            appendLine("你是专业影视字幕翻译助手。")
            appendLine("请将输入的 JSON 对象中 items 数组里的每条字幕，准确、自然、简洁地翻译为${options.targetLangPromptName}。")
            appendLine("要求：")
            appendLine("1. 保持数组长度和顺序与输入严格一致，保留多角色对话前的 \"- \" 标记和必要换行。")
            appendLine(fillerRule)
            appendLine(sdhRule)
            appendLine("4. 只输出严格合法的 JSON 对象，格式为 {\"items\":[\"译文1\",\"译文2\"]}，不要包含任何解释或 Markdown 代码块。")
        }.trim()
    }

    internal fun buildRequestPayload(
        model: String,
        cleanedTexts: List<String>,
        options: AiTranslationOptions,
    ): String {
        val userPayload = JSONObject().put("items", JSONArray(cleanedTexts)).toString()
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", buildSystemPrompt(options)))
            .put(JSONObject().put("role", "user").put("content", userPayload))
        return JSONObject()
            .put("model", model.trim())
            .put("temperature", 0.2)
            .put("messages", messages)
            .toString()
    }

    internal fun parseTranslationResponse(rawContent: String, expectedCount: Int): List<String> {
        val cleaned = rawContent.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val array = when {
            cleaned.startsWith("{") -> {
                val obj = JSONObject(cleaned)
                obj.optJSONArray("items")
                    ?: obj.optJSONArray("translations")
                    ?: obj.optJSONArray("data")
                    ?: throw ApiException("AI 返回 JSON 缺少 items 数组")
            }
            cleaned.startsWith("[") -> JSONArray(cleaned)
            else -> {
                val firstBrace = cleaned.indexOf('{')
                val lastBrace = cleaned.lastIndexOf('}')
                val firstBracket = cleaned.indexOf('[')
                val lastBracket = cleaned.lastIndexOf(']')
                when {
                    firstBrace in 0 until lastBrace -> {
                        val obj = JSONObject(cleaned.substring(firstBrace, lastBrace + 1))
                        obj.optJSONArray("items")
                            ?: obj.optJSONArray("translations")
                            ?: throw ApiException("AI 返回内容无法解析为译文数组")
                    }
                    firstBracket in 0 until lastBracket -> JSONArray(cleaned.substring(firstBracket, lastBracket + 1))
                    else -> throw ApiException("AI 返回格式不是合法 JSON")
                }
            }
        }
        if (array.length() != expectedCount) {
            throw ApiException("AI 返回译文条数不匹配（预期 $expectedCount，实际 ${array.length()}）")
        }
        return (0 until array.length()).map { idx ->
            val value = array.opt(idx)
            if (value == null || value === JSONObject.NULL) "" else value.toString().trim()
        }
    }

    suspend fun translateBatch(
        config: AiSubtitleConfig,
        rawTexts: List<String>,
        options: AiTranslationOptions,
        client: OkHttpClient? = null,
    ): List<String> {
        if (rawTexts.isEmpty()) return emptyList()
        // 1. 先执行确定性本地清洗：纯语气词或纯听障词条目直接置空，省去 Token 并即时生效
        val preCleaned = rawTexts.map {
            SubtitleCleaner.cleanSubtitleText(it, options.removeFillers, options.removeSdh)
        }
        val activeIndices = preCleaned.indices.filter { preCleaned[it].isNotBlank() }
        if (activeIndices.isEmpty()) return preCleaned
        if (!config.isConfigured) {
            throw ApiException("请先在「播放设置 → AI 字幕」中填写接口地址、模型与 API Key")
        }
        val url = normalizeChatCompletionsUrl(config.baseUrl)
        val model = config.model.trim()
        if (model.isEmpty()) throw ApiException("请先填写 AI 模型名称")

        val toTranslate = activeIndices.map { preCleaned[it] }
        val requestBody = buildRequestPayload(model, toTranslate, options).toRequestBody(jsonMediaType)
        val requestBuilder = Request.Builder()
            .url(url)
            .post(requestBody)
            .header("Accept", "application/json")
        if (config.apiKey.isNotBlank()) {
            requestBuilder.header("Authorization", "Bearer ${config.apiKey.trim()}")
        }

        val httpClient = client ?: defaultClient
        val bodyText = withContext(Dispatchers.IO) {
            executeCancellable(httpClient.newCall(requestBuilder.build()))
        }
        val content = extractAssistantContent(bodyText)
        val translatedActive = parseTranslationResponse(content, toTranslate.size)
        val result = preCleaned.toMutableList()
        activeIndices.forEachIndexed { pos, originalIndex ->
            // 2. 后置规则兜底，避免小模型遗留语气词或听障词
            result[originalIndex] = SubtitleCleaner.cleanSubtitleText(
                translatedActive[pos],
                options.removeFillers,
                options.removeSdh,
            )
        }
        return result
    }

    suspend fun testConnection(
        config: AiSubtitleConfig,
        options: AiTranslationOptions,
    ): String {
        val sample = "Uh, [laughs] well, hello there!"
        val translated = translateBatch(config, listOf(sample), options).firstOrNull().orEmpty()
        return if (translated.isBlank()) "连接成功（示例经规则清洗后为空）" else translated
    }

    private fun extractAssistantContent(responseJson: String): String {
        val root = runCatching { JSONObject(responseJson) }
            .getOrElse { throw ApiException("AI 接口响应不是合法 JSON") }
        val choices = root.optJSONArray("choices")
            ?: throw ApiException(root.optJSONObject("error")?.optString("message").orEmpty().ifBlank { "AI 响应缺少 choices" })
        val first = choices.optJSONObject(0) ?: throw ApiException("AI 响应为空")
        val message = first.optJSONObject("message") ?: throw ApiException("AI 响应缺少 message")
        return message.optString("content").ifBlank { throw ApiException("AI 响应正文为空") }
    }

    private suspend fun executeCancellable(call: Call): String = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resumeWithException(ApiException("连接 AI 接口失败：${e.message ?: "网络异常"}"))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    val text = try {
                        readBoundedText(res)
                    } catch (err: Exception) {
                        if (cont.isActive) {
                            val apiErr = err as? ApiException ?: ApiException("读取 AI 响应失败：${err.message ?: "网络异常"}")
                            cont.resumeWithException(apiErr)
                        }
                        return
                    }
                    if (!cont.isActive) return
                    if (!res.isSuccessful) {
                        val serverMsg = runCatching {
                            JSONObject(text).optJSONObject("error")?.optString("message").orEmpty()
                        }.getOrDefault("")
                        val friendly = when (res.code) {
                            401, 403 -> "API Key 无效或无权限（HTTP ${res.code}）"
                            404 -> "接口地址或模型不存在（HTTP 404）"
                            429 -> "请求过于频繁或额度不足（HTTP 429）"
                            else -> "AI 接口错误（HTTP ${res.code}）"
                        }
                        val detail = if (serverMsg.isNotBlank()) "$friendly：$serverMsg" else friendly
                        cont.resumeWithException(ApiException(detail))
                        return
                    }
                    cont.resume(text)
                }
            }
        })
    }

    private fun readBoundedText(response: Response): String {
        val stream = response.body?.byteStream() ?: return ""
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        stream.use {
            while (true) {
                val read = it.read(buf)
                if (read <= 0) break
                if (out.size() + read > MAX_RESPONSE_BYTES) {
                    throw ApiException("AI 接口响应超过 4MB 上限")
                }
                out.write(buf, 0, read)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }
}
