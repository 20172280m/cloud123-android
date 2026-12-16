package com.cloud123.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 签名固定向量：期望值由 Python 按鸿蒙端 ApiSigner 的同一算法独立计算，
 * 用来锁住 CRC32 映射、北京时间与毫秒时间戳的格式。
 */
class ApiSignerTest {

    @Test
    fun `android profile 整数秒向量`() {
        val signed = ApiSigner.signed(
            now = 1796295703000L,
            random = 123456L,
            path = "/api/file/list/new",
            platform = "android",
            signVersion = "3200",
            fractionalTimestamp = true,
        )
        assertEquals("1248449862", signed.key)
        assertEquals("1796295703-123456-3152723238", signed.value)
    }

    @Test
    fun `毫秒时间戳保留小数并去掉末尾零`() {
        val signed = ApiSigner.signed(
            now = 1796295703123L,
            random = 7654321L,
            path = "/api/user/sign_in",
            platform = "android",
            signVersion = "3200",
            fractionalTimestamp = true,
        )
        assertEquals("1248449862", signed.key)
        assertEquals("1796295703.123-7654321-299126532", signed.value)
    }

    @Test
    fun `web profile 登录签名向量`() {
        val signed = ApiSigner.signed(
            now = 1796295703123L,
            random = 7654321L,
            path = "/user/sign_in",
            platform = "web",
            signVersion = "3",
            fractionalTimestamp = true,
        )
        assertEquals("1211067167", signed.key)
        assertEquals("1796295703.123-7654321-4083418111", signed.value)
    }
}
