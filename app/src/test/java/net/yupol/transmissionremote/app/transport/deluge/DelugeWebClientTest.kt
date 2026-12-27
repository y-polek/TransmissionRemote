package net.yupol.transmissionremote.app.transport.deluge

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Credentials
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.assertThrows
import java.io.IOException

class DelugeWebClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: DelugeWebClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = DelugeWebClient(server.url("/json"), "test-password", OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun loginAndCallUseSessionCookie() {
        server.enqueue(response(1, "true").addHeader("Set-Cookie", "_session_id=abc; Path=/"))
        server.enqueue(response(2, """{"connected":true}"""))
        val result = client.call("web.update_ui", JsonArray())

        assertThat(result.asJsonObject.get("connected").asBoolean).isTrue()
        val login = server.takeRequest()
        val request = server.takeRequest()
        assertThat(JsonParser.parseString(login.body.readUtf8()).asJsonObject.get("method").asString)
            .isEqualTo("auth.login")
        assertThat(request.getHeader("Cookie")).isEqualTo("_session_id=abc")
        assertThat(JsonParser.parseString(request.body.readUtf8()).asJsonObject.get("method").asString)
            .isEqualTo("web.update_ui")
    }

    @Test
    fun expiredSessionIsAuthenticatedAgainBeforeRetry() {
        server.enqueue(response(1, "true").addHeader("Set-Cookie", "_session_id=old; Path=/"))
        server.enqueue(MockResponse().setBody("""{"id":2,"result":null,"error":{"code":1,"message":"Not authenticated"}}"""))
        server.enqueue(response(3, "true").addHeader("Set-Cookie", "_session_id=new; Path=/"))
        server.enqueue(response(4, "true"))

        assertThat(client.call("web.connected", JsonArray()).asBoolean).isTrue()
        server.takeRequest()
        assertThat(server.takeRequest().getHeader("Cookie")).isEqualTo("_session_id=old")
        assertThat(server.takeRequest().getHeader("Cookie")).isNull()
        assertThat(server.takeRequest().getHeader("Cookie")).isEqualTo("_session_id=new")
    }

    @Test
    fun failedLoginDoesNotSendRequestedOperation() {
        server.enqueue(response(1, "false"))
        assertThrows(IOException::class.java) { client.call("web.connected", JsonArray()) }
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun rpcFailureIsNotRetried() {
        server.enqueue(response(1, "true"))
        server.enqueue(MockResponse().setBody("""{"id":2,"result":null,"error":{"code":4,"message":"failure"}}"""))
        val error = assertThrows(DelugeWebClient.RpcException::class.java) {
            client.call("core.remove_torrent", JsonArray())
        }
        assertThat(error.code).isEqualTo(4)
        assertThat(server.requestCount).isEqualTo(2)
    }

    @Test
    fun mismatchedResponseIsRejected() {
        server.enqueue(response(1, "true"))
        server.enqueue(response(99, "true"))
        assertThrows(IOException::class.java) { client.call("web.connected", JsonArray()) }
    }

    @Test
    fun redirectDoesNotForwardPassword() {
        server.enqueue(MockResponse().setResponseCode(307).addHeader("Location", server.url("/other")))
        assertThrows(IOException::class.java) { client.call("web.connected", JsonArray()) }
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun sessionsAreIsolatedBetweenProfiles() {
        val otherClient = DelugeWebClient(server.url("/json"), "another-password", OkHttpClient())
        server.enqueue(response(1, "true").addHeader("Set-Cookie", "_session_id=first; Path=/"))
        server.enqueue(response(2, "true"))
        server.enqueue(response(1, "true").addHeader("Set-Cookie", "_session_id=second; Path=/"))
        server.enqueue(response(2, "true"))

        client.call("web.connected", JsonArray())
        otherClient.call("web.connected", JsonArray())
        assertThat(server.takeRequest().getHeader("Cookie")).isNull()
        assertThat(server.takeRequest().getHeader("Cookie")).isEqualTo("_session_id=first")
        assertThat(server.takeRequest().getHeader("Cookie")).isNull()
        assertThat(server.takeRequest().getHeader("Cookie")).isEqualTo("_session_id=second")
    }

    @Test
    fun reverseProxyCredentialsAreSeparateFromWebPassword() {
        val proxyClient = DelugeWebClient(
            server.url("/deluge/json"),
            "web-password",
            OkHttpClient(),
            DelugeWebClient.ProxyCredentials("proxy-user", "proxy-password")
        )
        server.enqueue(response(1, "true"))
        server.enqueue(response(2, "true"))
        proxyClient.call("web.connected", JsonArray())

        val login = server.takeRequest()
        val operation = server.takeRequest()
        assertThat(login.path).isEqualTo("/deluge/json")
        assertThat(login.getHeader("Authorization")).isEqualTo(Credentials.basic("proxy-user", "proxy-password"))
        assertThat(operation.getHeader("Authorization")).isEqualTo(login.getHeader("Authorization"))
        assertThat(JsonParser.parseString(login.body.readUtf8()).asJsonObject
            .getAsJsonArray("params")[0].asString).isEqualTo("web-password")
    }

    private fun response(id: Int, result: String): MockResponse =
        MockResponse().setBody("""{"id":$id,"result":$result,"error":null}""")
}
