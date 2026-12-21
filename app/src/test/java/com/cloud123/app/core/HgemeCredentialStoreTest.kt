package com.cloud123.app.core

import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

class HgemeCredentialStoreTest {
    @Test
    fun autofillScriptEscapesCredentialsAndTargetsLoginInputs() {
        val user = "user\"name\\x"
        val pass = "p@ss\"word\\1\nline"
        val script = buildHgemeAutofillScript(user, pass)
        assertTrue(script.contains("input[name=\"username\"]"))
        assertTrue(script.contains("input[name=\"password\"],input[type=\"password\"]"))
        assertTrue(script.contains("var u=${JSONObject.quote(user)},p=${JSONObject.quote(pass)}"))
        assertTrue(script.contains("dispatchEvent(new Event('input'"))
        assertTrue(script.contains("dispatchEvent(new Event('change'"))
        assertTrue(script.contains("return fill()?'filled':'pending'"))
    }
}
