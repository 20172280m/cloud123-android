package com.cloud123.app.data.pan115

import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom

data class Pan115BroadcastOutcome(
    val successIds: List<String>,
    val failed: Map<String, String>,
    val abortedByRiskControl: Boolean = false,
    val riskReason: String = "",
    val resolvedFiles: List<Pan115LocalGroupFileItem>? = null,
)

/**
 * 115 本地群发防风控节流、随机抖动、一次性预解析与风控自动熔断引擎。
 */
object Pan115BroadcastThrottle {
    const val RISK_ABORTED_NOTE = "触发风控已中止，请冷却后重试"

    private val RISK_KEYWORDS = listOf(
        "风控",
        "频繁",
        "太快",
        "稍后再试",
        "稍后重试",
        "受限",
        "限制",
        "验证码",
        "安全验证",
        "滑块",
        "异常",
        "禁言",
        "封禁",
        "拒绝",
        "冷却",
        "上限",
        "超限",
        "登录已失效",
        "挤出",
        "http 403",
        "http 429",
        "rate limit",
        "too many",
        "frequent",
        "captcha",
        "verify",
        "risk",
        "forbidden",
        "blocked",
        "spam",
        "错误码 911",
        "错误码 403",
        "错误码 429",
        "错误码 990001",
        "错误码 40101035",
    )

    fun jitterSpanMs(baseSeconds: Int): Long {
        val safeSec = baseSeconds.coerceIn(
            Pan115LocalGroup.MIN_INTERVAL_SECONDS,
            Pan115LocalGroup.MAX_INTERVAL_SECONDS,
        )
        return (safeSec * 400L).coerceIn(1_000L, 2_500L)
    }

    /**
     * 计算下一位成员的等待时长：在选定基础秒数上叠加正向随机抖动，确保实际间隔不低于设定值。
     * 例如默认 5 秒 → 5.0~7.0 秒随机，2 秒 → 2.0~3.0 秒，3 秒 → 3.0~4.2 秒，10 秒 → 10.0~12.5 秒。
     */
    fun computeMemberDelayMs(
        baseSeconds: Int,
        randomFraction: Double = ThreadLocalRandom.current().nextDouble(),
    ): Long {
        val safeSec = baseSeconds.coerceIn(
            Pan115LocalGroup.MIN_INTERVAL_SECONDS,
            Pan115LocalGroup.MAX_INTERVAL_SECONDS,
        )
        val baseMs = safeSec * 1_000L
        val spanMs = jitterSpanMs(safeSec)
        val clamped = randomFraction.coerceIn(0.0, 1.0)
        return baseMs + (spanMs * clamped).toLong()
    }

    fun formatIntervalRange(baseSeconds: Int): String {
        val safeSec = baseSeconds.coerceIn(
            Pan115LocalGroup.MIN_INTERVAL_SECONDS,
            Pan115LocalGroup.MAX_INTERVAL_SECONDS,
        )
        val maxSec = safeSec + jitterSpanMs(safeSec) / 1000.0
        val maxLabel = if (maxSec % 1.0 == 0.0) maxSec.toInt().toString() else String.format(Locale.US, "%.1f", maxSec)
        return "$safeSec~${maxLabel}秒"
    }

    fun isRiskControlError(error: Throwable, message: String = error.message.orEmpty()): Boolean {
        if (error is AuthExpiredException) return true
        val combined = "$message ${error.message.orEmpty()}".lowercase(Locale.ROOT)
        return RISK_KEYWORDS.any { combined.contains(it) }
    }

    suspend fun execute(
        targets: List<Pan115LocalGroupMember>,
        baseSuccessIds: Set<String>,
        preservedFailures: Map<String, String>,
        intervalSeconds: Int,
        files: List<PanFile> = emptyList(),
        resolveFiles: suspend (List<PanFile>) -> List<Pair<PanFile, String>> = { list -> list.map { it to it.s3KeyFlag } },
        formatError: (Throwable) -> String = { it.message?.takeIf { msg -> msg.isNotBlank() } ?: "发送失败" },
        sendOne: suspend (Pan115LocalGroupMember, List<Pair<PanFile, String>>?) -> Unit,
        onProgress: (text: String, fraction: Float) -> Unit = { _, _ -> },
        onSnapshot: (successIds: Set<String>, failed: Map<String, String>, resolvedFiles: List<Pan115LocalGroupFileItem>?) -> Unit = { _, _, _ -> },
        delayProvider: (Int) -> Long = { computeMemberDelayMs(it) },
        delayStepMs: Long = 250L,
        sleep: suspend (Long) -> Unit = { delay(it) },
    ): Pan115BroadcastOutcome {
        val successIds = baseSuccessIds.toMutableSet()
        val failedMap = linkedMapOf<String, String>()
        preservedFailures.forEach { (id, reason) ->
            if (targets.none { it.contactId == id }) failedMap[id] = reason
        }
        if (targets.isEmpty()) {
            return Pan115BroadcastOutcome(successIds.toList(), failedMap.toMap())
        }

        // 1. 群发文件前一次性预解析所有文件的 pickCode，避免对每个成员重复查详情
        var resolvedPairs: List<Pair<PanFile, String>>? = null
        var resolvedItems: List<Pan115LocalGroupFileItem>? = null
        if (files.isNotEmpty()) {
            onProgress("正在预解析 ${files.size} 项文件信息…", 0f)
            try {
                val resolved = resolveFiles(files)
                resolvedPairs = resolved
                resolvedItems = resolved.map { (file, pc) ->
                    Pan115LocalGroupFileItem.fromPanFile(file.copy(s3KeyFlag = pc))
                }
                onSnapshot(successIds.toSet(), failedMap.toMap(), resolvedItems)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                val reason = formatError(err)
                val risk = isRiskControlError(err, reason)
                targets.forEach { member -> failedMap[member.contactId] = reason }
                return Pan115BroadcastOutcome(
                    successIds = successIds.toList(),
                    failed = failedMap.toMap(),
                    abortedByRiskControl = risk,
                    riskReason = if (risk) reason else "",
                )
            }
        }

        var abortedByRisk = false
        var riskReason = ""
        var nextIndexToProcess = 0
        try {
            for ((idx, member) in targets.withIndex()) {
                nextIndexToProcess = idx
                onProgress(
                    "正在发送 ${idx + 1}/${targets.size}：${member.name}",
                    idx.toFloat() / targets.size.toFloat(),
                )
                try {
                    sendOne(member, resolvedPairs)
                    successIds += member.contactId
                    failedMap.remove(member.contactId)
                    onSnapshot(successIds.toSet(), failedMap.toMap(), resolvedItems)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (err: Exception) {
                    val reason = formatError(err)
                    failedMap[member.contactId] = reason
                    if (isRiskControlError(err, reason)) {
                        abortedByRisk = true
                        riskReason = reason
                        for (j in (idx + 1) until targets.size) {
                            val skipped = targets[j]
                            if (skipped.contactId !in successIds) {
                                failedMap[skipped.contactId] = RISK_ABORTED_NOTE
                            }
                        }
                        onSnapshot(successIds.toSet(), failedMap.toMap(), resolvedItems)
                        break
                    }
                    onSnapshot(successIds.toSet(), failedMap.toMap(), resolvedItems)
                }
                nextIndexToProcess = idx + 1

                if (idx < targets.lastIndex) {
                    val waitMs = delayProvider(intervalSeconds).coerceAtLeast(0L)
                    if (waitMs > 0L) {
                        val nextMember = targets[idx + 1]
                        val progressAfterDone = (idx + 1).toFloat() / targets.size.toFloat()
                        var remaining = waitMs
                        val stepSize = delayStepMs.coerceAtLeast(50L)
                        while (remaining > 0L) {
                            val secText = String.format(Locale.US, "%.1f", remaining / 1000.0)
                            onProgress(
                                "已发 ${idx + 1}/${targets.size}，等待 ${secText}s 后发给 ${nextMember.name}",
                                progressAfterDone,
                            )
                            val chunk = minOf(stepSize, remaining)
                            sleep(chunk)
                            remaining -= chunk
                        }
                    }
                }
            }
        } catch (cancel: CancellationException) {
            for (j in nextIndexToProcess.coerceAtLeast(0) until targets.size) {
                val m = targets[j]
                if (m.contactId !in successIds && m.contactId !in failedMap) {
                    failedMap[m.contactId] = "已取消"
                }
            }
            onSnapshot(successIds.toSet(), failedMap.toMap(), resolvedItems)
            throw cancel
        }

        return Pan115BroadcastOutcome(
            successIds = successIds.toList(),
            failed = failedMap.toMap(),
            abortedByRiskControl = abortedByRisk,
            riskReason = riskReason,
            resolvedFiles = resolvedItems,
        )
    }
}
