package org.gapvault.view.dapp

import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RpcTransportTest {
    private fun withServer(status: Int, response: String, test: (String, AtomicInteger) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = AtomicInteger()
        server.createContext("/") { exchange ->
            requests.incrementAndGet()
            exchange.requestBody.use { it.readBytes() }
            if (status == 307) exchange.responseHeaders.set("Location", "/other")
            val bytes = response.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            test("http://127.0.0.1:${server.address.port}", requests)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun verifyTheSelectedNetworkAndResponseId() {
        withServer(200, """{"jsonrpc":"2.0","id":1,"result":"0x38"}""") { endpoint, count ->
            EvmRpc.verifyNetwork(endpoint, 56)
            assertFailsWith<IllegalStateException> { EvmRpc.verifyNetwork(endpoint, 1) }
            assertEquals(2, count.get())
        }
        withServer(200, """{"jsonrpc":"2.0","id":2,"result":"0x1"}""") { endpoint, _ ->
            assertFailsWith<IllegalStateException> { EvmRpc.verifyNetwork(endpoint, 1) }
        }
    }

    @Test
    fun postDoesNotReplayOrFollowRedirects() {
        for (status in listOf(307, 429, 503)) {
            withServer(status, """{"error":"unavailable"}""") { endpoint, count ->
                val error = assertFailsWith<RpcHttp.StatusException> {
                    RpcHttp.post(endpoint, JSONObject().put("message", "测试"))
                }
                assertEquals(status, error.status)
                assertEquals(1, count.get())
            }
        }
    }
}
