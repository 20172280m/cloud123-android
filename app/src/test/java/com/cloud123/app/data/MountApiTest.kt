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
    @Test fun parsesNumericStringAndAliasAuthorizationIdsWithoutPrecisionLoss() {
        val data = Json.parseToJsonElement(
            """{"oauthAppPermissionInfos":[
                {"appId":42,"appName":"numeric"},
                {"appId":"client-42","appName":"string"},
                {"appID":"legacy-43","appName":"alias"},
                {"app_id":"legacy-44","appName":"snake"},
                {"oauthAppId":"oauth-45","appName":"oauth"},
                {"client_id":"client-46","appName":"client"},
                {"appId":900719925474099312345,"appName":"large numeric"}
            ]}""",
        ).jsonObject
        val tools = MountApi.parseTools(data)
        assertEquals(listOf("42", "client-42", "legacy-43", "legacy-44", "oauth-45", "client-46", "900719925474099312345"), tools.map { it.appId })
        assertEquals("numeric", tools.first().appName)
        assertEquals("client-42", requireAuthorizationRevokeId(tools[1].appId))
        assertEquals("https://host/icon", MountApi.parseTools(
            Json.parseToJsonElement("""{"oauthAppPermissionInfos":[{"appId":42,"appName":"numeric","logo":"https://host/icon"}]}""").jsonObject,
        ).single().logo)
    }

    @Test fun keepsRowsWithoutUsableIdVisibleButMarksThemNotRevocable() {
        val data = Json.parseToJsonElement(
            """{"oauthAppPermissionInfos":[
                {"appName":"missing"},
                {"appId":true,"appName":"boolean-id"},
                {"clientId":"client-9","appName":"usable"}
            ]}""",
        ).jsonObject
        val tools = MountApi.parseTools(data, page = 3)
        assertEquals(3, tools.size)
        assertEquals(listOf("", "", "client-9"), tools.map { it.appId })
        assertEquals(3, tools.map { it.rowKey }.toSet().size)
        assertEquals("missing:3:0", tools[0].rowKey)
    }

    @Test fun rejectsOnlyBlankRevocationIds() {
        for (id in listOf("", "   ")) {
            try { requireAuthorizationRevokeId(id); fail("blank ID must not be revocable") }
            catch (_: IllegalArgumentException) { }
        }
    }
}
