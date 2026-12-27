package net.yupol.transmissionremote.app.transport.deluge

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonParser
import net.yupol.transmissionremote.app.server.Server
import okhttp3.Credentials
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class DelugeConnectionTest {
    private lateinit var web: MockWebServer

    @Before
    fun setUp() {
        web = MockWebServer()
        web.start()
    }

    @After
    fun tearDown() {
        web.shutdown()
    }

    @Test
    fun connectionUsesProfileEndpointAndIndependentCredentials() {
        val profile = Server("test", web.hostName, web.port, "proxy-user", "proxy-pass").apply {
            backend = Server.Backend.DELUGE
            rpcUrl = "/reverse/deluge/json/"
            delugeWebPassword = "web-pass"
        }
        web.enqueue(response(1, "true"))
        web.enqueue(response(2, """{"connected":true,"torrents":{},"stats":{"download_rate":0,"upload_rate":0}}"""))

        assertThat(delugeConnection(profile).snapshot().torrents).isEmpty()
        val login = web.takeRequest()
        assertThat(login.path).isEqualTo("/reverse/deluge/json")
        assertThat(login.getHeader("Authorization")).isEqualTo(Credentials.basic("proxy-user", "proxy-pass"))
        assertThat(JsonParser.parseString(login.body.readUtf8()).asJsonObject
            .getAsJsonArray("params")[0].asString).isEqualTo("web-pass")
    }

    @Test
    fun rejectsTransmissionProfile() {
        val profile = Server("test", web.hostName, web.port)
        assertThrows(IllegalArgumentException::class.java) { delugeConnection(profile) }
        assertThat(web.requestCount).isEqualTo(0)
    }

    @Test
    fun requiresExplicitWebPassword() {
        val profile = Server("test", web.hostName, web.port).apply { backend = Server.Backend.DELUGE }
        assertThrows(IllegalArgumentException::class.java) { delugeConnection(profile) }
        assertThat(web.requestCount).isEqualTo(0)
    }

    @Test
    fun directProfileSurvivesJsonAndRequiresDaemonCredentials() {
        val profile = Server("test", web.hostName, 58846).apply {
            backend = Server.Backend.DELUGE
            isDelugeDirect = true
        }
        val restored = Server.fromJson(profile.toJson())
        assertThat(restored.isDelugeDirect).isTrue()
        assertThrows(IllegalArgumentException::class.java) { delugeConnection(restored) }
        restored.userName = "daemon-user"
        restored.password = "daemon-password"
        delugeConnection(restored)
        assertThat(web.requestCount).isEqualTo(0)
    }

    private fun response(id: Int, result: String): MockResponse =
        MockResponse().setBody("""{"id":$id,"result":$result,"error":null}""")
}
