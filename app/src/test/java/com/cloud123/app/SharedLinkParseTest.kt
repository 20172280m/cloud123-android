package com.cloud123.app

import com.cloud123.app.data.parseSharedLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedLinkParseTest {
    @Test
    fun parsesKeyAndPwd() {
        val ref = parseSharedLink("https://www.123pan.com/s/oec7Vv-CIYWh?pwd=abcd")
        assertEquals("oec7Vv-CIYWh", ref?.shareKey)
        assertEquals("abcd", ref?.sharePwd)
    }

    @Test
    fun parsesTextPwd() {
        val ref = parseSharedLink("分享链接：https://www.123865.com/s/abc123-DEF456 提取码：9x8y")
        assertEquals("abc123-DEF456", ref?.shareKey)
        assertEquals("9x8y", ref?.sharePwd)
    }

    @Test
    fun rejectsNonShareUrl() {
        assertNull(parseSharedLink("https://evil123pan.com/s/abc"))
    }
}
