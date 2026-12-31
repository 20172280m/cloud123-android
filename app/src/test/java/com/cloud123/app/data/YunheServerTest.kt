package com.cloud123.app.data

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class YunheServerTest {
    @Test fun acceptsLanAndReverseProxyWithoutCredentials() {
        assertEquals("http://192.168.0.8:8765", serverAddress(" 192.168.0.8:8765/ "))
        assertEquals("https://nas.example/yunhe", serverAddress("https://nas.example/yunhe/"))
        listOf("", "ftp://box", "https://a:b@box/", "http://box/?key=x", "http://box/#x", "http://box:90000").forEach {
            assertTrue(it, runCatching { serverAddress(it) }.isFailure)
        }
    }

    @Test fun parsesServerStatesAndOnlyOffersValidActions() {
        val tasks = parseServerTasks(JSONObject("""{"tasks":[
            {"id":"T-1","status":"running","progress":102,"speedBps":4000000000},
            {"id":"T-2","status":"done","results":[{"ed2k":"ed2k://|file|test|1|abc|/"}]},
            {"id":"T-3","status":"error","error":"失败"},
            {"id":"T-4","status":"cancelled"}, {"id":"T-5","status":"queued"},
            {"id":"T-6","status":"unknown"}
        ]}"""))
        assertEquals(100, tasks.first().progress)
        assertEquals(4000000000L, tasks.first().speed)
        assertTrue(tasks[1].links.single().startsWith("ed2k://"))
        assertEquals(listOf("cancel",null,"retry","retry","cancel",null), tasks.map { it.action })
        assertTrue(runCatching { parseServerTasks(JSONObject("{}")) }.isFailure)
    }

    @Test fun pairsOnceAndOnlyUsesBearerForProtectedRequests() = runBlocking {
        val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val calls = mutableListOf<String>()
        srv.createContext("/api/v1/") { ex ->
            val route = ex.requestURI.path.substringAfter("/api/v1/")
            calls += listOf(route, ex.requestHeaders.getFirst("Authorization").orEmpty(), ex.requestBody.bufferedReader().readText()).joinToString(" ").trim()
            val response = when (route) {
                "health" -> """{"ok":true,"adminRequired":true,"version":"1","nasMounted":true}"""
                "admin/pair" -> """{"token":"mobile-demo"}"""
                else -> """{"tasks":[]}"""
            }.toByteArray()
            ex.sendResponseHeaders(200, response.size.toLong())
            ex.responseBody.use { it.write(response) }
        }
        srv.start()
        try {
            val address = "http://127.0.0.1:" + srv.address.port
            val api = YunheServer(address, "old-token")
            assertTrue(api.health().adminRequired)
            assertTrue(runCatching { api.pair("123") }.isFailure)
            val token = api.pair("12345678")
            assertTrue(YunheServer(address, token).tasks().isEmpty())
            assertEquals(listOf("health", """admin/pair  {"code":"12345678"}""", "tasks Bearer mobile-demo"), calls)
        } finally { srv.stop(0) }
    }

    @Test fun connectsBrowsesAndEnqueues() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val calls = mutableListOf<String>()
        server.createContext("/box/api/v1/") { exchange ->
            val route = exchange.requestURI.path.substringAfter("/api/v1/")
            val body = exchange.requestBody.bufferedReader().use { it.readText() }
            val response = when (route) {
                "health" -> """{"ok":true,"version":"0.1.0","nasMounted":true}"""
                "nas/files" -> """{"mounted":true,"items":[{"name":"a.bin","path":"/a.bin","size":123,"isFolder":false}]}"""
                "tasks" -> if (exchange.requestMethod == "GET") """{"tasks":[]}""" else """{"task":{"id":"T-1"}}"""
                else -> """{"result":{"id":"T-1","status":"cancelled"}}"""
            }.toByteArray()
            calls.add(listOf(exchange.requestMethod, exchange.requestURI.toString(), body,
                exchange.requestHeaders.getFirst("Cookie").orEmpty(), exchange.requestHeaders.getFirst("Authorization").orEmpty()).joinToString(" ").trim())
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        try {
            val api = YunheServer("http://127.0.0.1:" + server.address.port + "/box")
            assertEquals("0.1.0", api.health().version)
            assertTrue(api.tasks().isEmpty())
            val file = api.files("/a & b").single()
            api.createEd2k(file.path)
            api.control("T-1", "cancel")
            assertEquals("GET /box/api/v1/health", calls[0])
            assertEquals("GET /box/api/v1/tasks", calls[1])
            assertTrue(calls[2].contains("path=%2Fa%20%26%20b"))
            val body = JSONObject(calls[3].substringAfter("tasks "))
            assertEquals("android", body.getString("createdBy"))
            assertEquals("ed2k", body.getString("type"))
            assertEquals("/a.bin", body.getJSONObject("payload").getJSONArray("paths").getString(0))
            assertEquals("""POST /box/api/v1/tasks/T-1/action {"action":"cancel"}""", calls[4])
        } finally { server.stop(0) }
    }
}
