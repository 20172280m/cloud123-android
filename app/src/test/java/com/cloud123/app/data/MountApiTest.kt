package com.cloud123.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class MountApiTest {
    @Test fun pendingCreateKeyIsStablePerAccountAction() {
        val key = mountCreatePendingKey("  Infuse  ", 34, 2)
        assertEquals(key, mountCreatePendingKey("Infuse", 34, 2))
        assertNotEquals(key, mountCreatePendingKey("Infuse", 35, 2))
        assertNotEquals(key, mountCreatePendingKey("Infuse", 34, 1))
    }

    @Test fun editorUsesExactDirectoryAndReadOnlyPermission() {
        val body = MountApi.accountBody(12L, "  Infuse  ", 34, 2)
        assertEquals("12", body["id"].toString())
        assertEquals("34", body["fileID"].toString())
        assertEquals("2", body["permission"].toString())
        assertEquals("\"Infuse\"", body["app"].toString())
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsLongAppName() { MountApi.accountBody(null, "a".repeat(26), 0, 1) }
    @Test(expected = IllegalArgumentException::class) fun rejectsInvalidPermission() { MountApi.accountBody(null, "app", 0, 0) }
    @Test(expected = IllegalArgumentException::class) fun rejectsNegativeDirectory() { MountApi.accountBody(null, "app", -1, 1) }
    @Test fun parsesLastAuthorizedFolderIdAndDoesNotInventRootForMissingPath() {
        val account = MountApi.parseAccount(Json.parseToJsonElement("""{"id":12,"filePath":[{"fileID":0,"name":"根"},{"fileID":34,"name":"Movies"}],"permission":2,"password":"secret"}""").jsonObject)
        assertEquals(34L, account.folderId)
        assertEquals(2, account.permission)
        assertEquals("secret", account.password)
        assertNull(MountApi.parseAccount(Json.parseToJsonElement("""{"id":12}""").jsonObject).folderId)
        assertEquals(0L, MountApi.parseAccount(Json.parseToJsonElement("""{"id":12,"filePath":[]}""").jsonObject).folderId)
    }
    @Test fun parsesOnlyKnownAuthorizationFields() {
        val data = Json.parseToJsonElement("""{"oauthAppPermissionInfos":[{"appId":42,"appName":"tool","logo":"https://host/icon"}]}""").jsonObject
        assertEquals(listOf(ToolAuthorization(42, "tool", "https://host/icon")), MountApi.parseTools(data))
    }
}
