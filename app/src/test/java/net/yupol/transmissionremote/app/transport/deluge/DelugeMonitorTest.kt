package net.yupol.transmissionremote.app.transport.deluge

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonParser
import com.google.gson.JsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.IOException

class DelugeMonitorTest {
    private lateinit var server: MockWebServer
    private lateinit var monitor: DelugeMonitor

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        monitor = DelugeMonitor(DelugeWebClient(server.url("/json"), "password", OkHttpClient()))
        server.enqueue(response(1, "true"))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun snapshotUsesFullHashAndConvertsPercentage() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        server.enqueue(response(2, snapshot(hash)))

        val result = monitor.snapshot()
        val torrent = result.torrents.single()
        assertThat(torrent.id).isEqualTo(hash)
        assertThat(torrent.progress).isEqualTo(0.375)
        assertThat(torrent.taskProgressPercent).isEqualTo(37.5)
        assertThat(torrent.totalRemaining).isEqualTo(625)
        assertThat(torrent.state).isEqualTo("Downloading")
        val login = server.takeRequest()
        assertThat(login.path).isEqualTo("/json")
        val request = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertThat(request.get("method").asString).isEqualTo("web.update_ui")
        assertThat(request.getAsJsonArray("params")[0].asJsonArray.map { it.asString })
            .containsAtLeast("name", "state", "progress", "completed_time")
    }

    @Test
    fun snapshotDoesNotRequireGlobalTransferRates() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        val snapshot = JsonParser.parseString(snapshot(hash)).asJsonObject
        snapshot.add("stats", JsonObject())
        server.enqueue(response(2, snapshot.toString()))

        val torrent = monitor.snapshot().torrents.single()
        assertThat(torrent.id).isEqualTo(hash)
        assertThat(torrent.downloadRate).isEqualTo(125)
        assertThat(torrent.uploadRate).isEqualTo(25)
    }

    @Test
    fun directSnapshotUsesDaemonTorrentStatus() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        val entries = JsonParser.parseString(snapshot(hash)).asJsonObject.getAsJsonObject("torrents")
        val client = object : DelugeRpcClient {
            override val direct = true
            override fun call(method: String, params: com.google.gson.JsonArray): com.google.gson.JsonElement {
                assertThat(method).isEqualTo("core.get_torrents_status")
                assertThat(params[0].asJsonObject.size()).isEqualTo(0)
                assertThat(params[1].asJsonArray.map { it.asString }).contains("name")
                return entries
            }
        }
        assertThat(DelugeMonitor(client).snapshot().torrents.single().id).isEqualTo(hash)
    }

    @Test
    fun disconnectedDaemonIsAnErrorNotEmptyList() {
        server.enqueue(response(2, """{"connected":false,"torrents":null,"stats":{}}"""))
        val error = assertThrows(IOException::class.java) { monitor.snapshot() }
        assertThat(error).hasMessageThat().contains("not connected")
    }

    @Test
    fun missingFieldsAreRejected() {
        server.enqueue(response(2, """{"connected":true,"torrents":{"abc":{}},"stats":{}}"""))
        assertThrows(IOException::class.java) { monitor.snapshot() }
    }

    @Test
    fun emptyPauseDoesNotPauseAllTorrents() {
        assertThrows(IllegalArgumentException::class.java) { monitor.pause(emptyList()) }
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test
    fun pauseSendsCompleteHashes() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        server.enqueue(response(2, "null"))
        monitor.pause(listOf(hash))
        server.takeRequest()
        val request = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertThat(request.get("method").asString).isEqualTo("core.pause_torrent")
        assertThat(request.getAsJsonArray("params")[0].asJsonArray[0].asString).isEqualTo(hash)
    }

    @Test
    fun failedRemovalIsReported() {
        server.enqueue(response(2, "false"))
        assertThrows(IOException::class.java) { monitor.remove("hash", true) }
    }

    @Test
    fun missingTorrentStatusIsReported() {
        server.enqueue(response(2, "{}"))
        assertThrows(IOException::class.java) { monitor.torrentStatus("hash", listOf("name")) }
    }

    @Test
    fun addMagnetSendsOptionsAndReturnsHash() {
        server.enqueue(response(2, "\"torrent-hash\""))
        val options = JsonObject().apply { addProperty("add_paused", true) }
        assertThat(monitor.addMagnet("magnet:?xt=urn:btih:example", options)).isEqualTo("torrent-hash")
        server.takeRequest()
        val request = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertThat(request.get("method").asString).isEqualTo("core.add_torrent_magnet")
        assertThat(request.getAsJsonArray("params")[1].asJsonObject.get("add_paused").asBoolean).isTrue()
    }

    @Test
    fun failedAddIsReported() {
        server.enqueue(response(2, "null"))
        assertThrows(IOException::class.java) { monitor.addFile("file.torrent", "dGVzdA==", JsonObject()) }
    }

    @Test
    fun taskProgressIsNotMistakenForDownloadCompletion() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        server.enqueue(response(2, snapshot(hash).replace("\"state\":\"Downloading\"", "\"state\":\"Checking\"")
            .replace("\"progress\":37.5", "\"progress\":80.0")))
        val torrent = monitor.snapshot().torrents.single()
        assertThat(torrent.progress).isEqualTo(0.375)
        assertThat(torrent.taskProgressPercent).isEqualTo(80.0)
    }

    @Test
    fun torrentsWithCommonHashPrefixRemainDistinct() {
        val first = "0123456789abcdef0123456789abcdef01234567"
        val second = "0123456789abcdef0123456789abcdef01234568"
        val torrent = JsonParser.parseString(snapshot(first)).asJsonObject
        val entries = torrent.getAsJsonObject("torrents")
        entries.add(second, entries.get(first).deepCopy())
        server.enqueue(response(2, torrent.toString()))

        assertThat(monitor.snapshot().torrents.map { it.id }).containsExactly(first, second)
    }

    @Test
    fun unknownWantedSizeDoesNotReportCompletion() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        server.enqueue(response(2, snapshot(hash)
            .replace("\"total_wanted\":1000", "\"total_wanted\":0")
            .replace("\"total_remaining\":625", "\"total_remaining\":0")))

        assertThat(monitor.snapshot().torrents.single().progress).isNull()
    }

    @Test
    fun unsupportedFreeSpaceIsNotReportedAsAvailable() {
        server.enqueue(response(2, "-1"))
        assertThrows(IOException::class.java) { monitor.freeSpace("/downloads") }
    }

    @Test
    fun settingOptionsUsesCompleteTorrentHashes() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        server.enqueue(response(2, "null"))
        monitor.setOptions(listOf(hash), JsonObject().apply { addProperty("max_upload_speed", 20) })
        server.takeRequest()
        val request = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertThat(request.get("method").asString).isEqualTo("core.set_torrent_options")
        assertThat(request.getAsJsonArray("params")[0].asJsonArray[0].asString).isEqualTo(hash)
    }

    private fun response(id: Int, result: String): MockResponse =
        MockResponse().setBody("""{"id":$id,"result":$result,"error":null}""")

    private fun snapshot(hash: String): String = """
        {"connected":true,"torrents":{"$hash":{
          "name":"example","state":"Downloading","progress":37.5,"total_size":1200,
          "total_wanted":1000,"total_remaining":625,"download_payload_rate":125,
          "upload_payload_rate":25,"total_uploaded":20,"ratio":0.2,"eta":10,
          "time_added":100,"completed_time":0,"queue":0,"message":null,"is_finished":false
        }},"stats":{"download_rate":125.5,"upload_rate":25}}
    """.trimIndent()
}
