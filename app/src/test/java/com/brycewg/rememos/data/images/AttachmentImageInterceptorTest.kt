package com.brycewg.rememos.data.images

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

class AttachmentImageInterceptorTest {
    private fun sendRedirect(exchange: HttpExchange, location: String) {
        exchange.responseHeaders.add("Location", location)
        exchange.sendResponseHeaders(302, -1)
        exchange.close()
    }

    private fun sendOk(exchange: HttpExchange) {
        val body = "ok".toByteArray()
        exchange.sendResponseHeaders(200, body.size.toLong())
        exchange.responseBody.use { it.write(body) }
    }

    @Test
    fun bearerTokenIsStrippedOnCrossOriginRedirectAndReattachedWhenRedirectReturnsToServer() {
        val sameOriginAuth = CopyOnWriteArrayList<String?>()
        val crossOriginAuth = CopyOnWriteArrayList<String?>()
        lateinit var serverA: HttpServer
        lateinit var serverB: HttpServer
        serverA = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        serverB = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val portA = serverA.address.port
        val portB = serverB.address.port
        serverA.createContext("/") { exchange ->
            sameOriginAuth += exchange.requestHeaders.getFirst("Authorization")
            when (exchange.requestURI.path) {
                "/start" -> sendRedirect(exchange, "http://127.0.0.1:$portB/next")
                "/final" -> sendOk(exchange)
                else -> exchange.sendResponseHeaders(404, -1)
            }
            exchange.close()
        }
        serverB.createContext("/") { exchange ->
            crossOriginAuth += exchange.requestHeaders.getFirst("Authorization")
            sendRedirect(exchange, "http://127.0.0.1:$portA/final")
            exchange.close()
        }
        serverA.start()
        serverB.start()
        try {
            val authStore = ImageAuthStore().apply {
                update("http://127.0.0.1:$portA", "secret-token")
            }
            val client = OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .addInterceptor(AttachmentImageInterceptor(authStore))
                .build()
            val response = client.newCall(
                Request.Builder().url("http://127.0.0.1:$portA/start").build(),
            ).execute()
            response.use { assertEquals(200, it.code) }

            assertEquals(listOf("Bearer secret-token", "Bearer secret-token"), sameOriginAuth)
            assertEquals(1, crossOriginAuth.size)
            assertNull(crossOriginAuth.single())
            assertTrue(sameOriginAuth.all { it == "Bearer secret-token" })
        } finally {
            serverA.stop(0)
            serverB.stop(0)
        }
    }
}
