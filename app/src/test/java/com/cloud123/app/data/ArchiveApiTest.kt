package com.cloud123.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class ArchiveApiTest {
    private fun reject(block: () -> Unit) { try { block(); fail("must reject") } catch (_: Exception) { } }
    @Test fun rejectsMissingArchiveListInsteadOfTreatingItAsEmpty() {
        reject { ArchiveApi.parseArchiveNodes(JsonObject(emptyMap())) }
    }

    @Test fun acceptsExplicitEmptyArchiveListAsEmpty() {
        val result = ArchiveApi.parseArchiveNodes(JsonObject(mapOf("list" to JsonArray(emptyList()))))
        assertTrue(result.isEmpty())
    }

    @Test fun parsesNestedDirectoryAndPreservesServicePayload() {
        val json = Json.parseToJsonElement("""{"list":[{"fileName":"folder","fileType":1,"childFiles":[{"fileName":"a.txt","fileSize":12,"key":"opaque"}]}]}""").jsonObject
        val root = ArchiveApi.parseArchiveNodes(json).single()
        assertTrue(root.isFolder)
        assertEquals("folder/a.txt", root.children.single().key)
        assertEquals("\"opaque\"", root.children.single().payload["key"].toString())
    }
    @Test fun rejectsTraversalDuplicatesAndDeepTrees() {
        for (name in listOf("..", "a/b", "a\\b")) {
            val row = JsonObject(mapOf("fileName" to JsonPrimitive(name)))
            reject { ArchiveApi.parseArchiveNodes(JsonObject(mapOf("list" to JsonArray(listOf(row))))) }
        }
        val row = Json.parseToJsonElement("""{"fileName":"same"}""")
        reject { ArchiveApi.parseArchiveNodes(JsonObject(mapOf("list" to JsonArray(listOf(row, row))))) }
        var nested = JsonObject(mapOf("fileName" to JsonPrimitive("leaf")))
        repeat(33) { nested = JsonObject(mapOf("fileName" to JsonPrimitive("folder$it"), "childFiles" to JsonArray(listOf(nested)))) }
        reject { ArchiveApi.parseArchiveNodes(JsonObject(mapOf("list" to JsonArray(listOf(nested))))) }
    }
}
