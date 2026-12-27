package net.yupol.transmissionremote.app.transport

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.octo.android.robospice.persistence.exception.SpiceException
import com.octo.android.robospice.request.listener.RequestListener
import net.yupol.transmissionremote.app.model.json.TorrentInfo
import net.yupol.transmissionremote.app.model.json.Torrents
import net.yupol.transmissionremote.app.model.json.AddTorrentResult
import net.yupol.transmissionremote.app.server.Server
import net.yupol.transmissionremote.app.transport.deluge.DelugeTransportManager
import net.yupol.transmissionremote.app.transport.request.StartTorrentRequest
import net.yupol.transmissionremote.app.transport.request.TorrentGetRequest
import net.yupol.transmissionremote.app.transport.request.TorrentInfoGetRequest
import net.yupol.transmissionremote.app.transport.request.AddTorrentByUrlRequest
import net.yupol.transmissionremote.app.transport.request.TorrentRemoveRequest
import net.yupol.transmissionremote.app.transport.request.TorrentSetRequest
import net.yupol.transmissionremote.app.transport.request.TrackerReplaceRequest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class DelugeWorkflowTest {
    @Test
    fun addsChangesFilesEditsTrackerAndRemoves() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        MockWebServer().use { web ->
            web.start()
            val server = Server("Deluge", web.hostName, web.port).apply {
                backend = Server.Backend.DELUGE
                rpcUrl = "json"
                delugeWebPassword = "test-password"
            }
            val manager = DelugeTransportManager(server)
            fun response(id: Int, result: String) = MockResponse().setBody("""{"id":$id,"error":null,"result":$result}""")
            web.enqueue(response(1, "true"))
            web.enqueue(response(2, "\"$hash\""))
            execute<AddTorrentResult> {
                manager.doRequest(AddTorrentByUrlRequest("magnet:?xt=urn:btih:$hash", "/downloads", true), it)
            }
            web.enqueue(response(3, """{"file_priorities":[7,4],"max_download_speed":-1,"max_upload_speed":-1}"""))
            web.enqueue(response(4, "null"))
            execute<Void?> {
                manager.doRequest(TorrentSetRequest.builder(hash).filesUnwanted(1).build(), it)
            }
            web.enqueue(response(5, """{"trackers":[{"url":"udp://old.example","tier":0}]}"""))
            web.enqueue(response(6, "null"))
            execute<Void?> {
                manager.doRequest(TrackerReplaceRequest(hash, 0, "udp://new.example", "udp://old.example"), it)
            }
            web.enqueue(response(7, "true"))
            execute<Void?> { manager.doRequest(TorrentRemoveRequest(arrayOf(hash), false), it) }
            val calls = (1..7).map { JSONObject(web.takeRequest(5, TimeUnit.SECONDS)!!.body.readUtf8()) }
            assertThat(calls.map { it.getString("method") }).containsExactly(
                "auth.login", "core.add_torrent_magnet", "core.get_torrent_status",
                "core.set_torrent_options", "core.get_torrent_status", "core.set_torrent_trackers",
                "core.remove_torrent"
            ).inOrder()
            assertThat(calls[3].getJSONArray("params").getJSONObject(1).getJSONArray("file_priorities").getInt(1)).isEqualTo(0)
            assertThat(calls[5].getJSONArray("params").getJSONArray(1).getJSONObject(0).getString("url")).isEqualTo("udp://new.example")
            assertThat(calls[6].getJSONArray("params").getString(0)).isEqualTo(hash)
            assertThat(calls[6].getJSONArray("params").getBoolean(1)).isFalse()
        }
    }

    @Test
    fun listsDetailsAndStartsUsingFullHash() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        MockWebServer().use { web ->
            web.start()
            val server = Server("Deluge", web.hostName, web.port).apply {
                backend = Server.Backend.DELUGE
                rpcUrl = "json"
                delugeWebPassword = "test-password"
            }
            val manager = DelugeTransportManager(server)
            fun response(id: Int, result: String) = MockResponse().setBody("""{"id":$id,"error":null,"result":$result}""")
            web.enqueue(response(1, "true"))
            web.enqueue(response(2, """{"connected":true,"torrents":{"$hash":{
                "name":"example","state":"Downloading","progress":50,"total_size":100,"total_wanted":100,
                "total_remaining":50,"download_payload_rate":10,"upload_payload_rate":1,"total_uploaded":5,
                "ratio":0.1,"eta":5,"time_added":100,"completed_time":0,"queue":0,"message":"OK",
                "is_finished":false}},"stats":{}}"""))
            val torrents = execute<Torrents> { manager.doRequest(TorrentGetRequest(), it) }
            assertThat(torrents.single().stableId).isEqualTo(hash)

            web.enqueue(response(3, """{"files":[{"index":0,"path":"folder/a","size":100}],"file_progress":[0.5],
                "file_priorities":[4],"download_location":"/downloads","private":false,"creator":"","comment":"",
                "num_pieces":1,"piece_length":100,"total_done":50,"total_wanted":100,"total_remaining":50,
                "all_time_download":50,"total_uploaded":5,"time_added":100,"active_time":30,"seeding_time":0,
                "peers":[],"trackers":[],"max_download_speed":-1,"max_upload_speed":-1,"stop_at_ratio":false,
                "stop_ratio":2.0}"""))
            web.enqueue(response(4, "\"magnet:?xt=test\""))
            val details = execute<TorrentInfo> { manager.doRequest(TorrentInfoGetRequest(hash), it) }
            assertThat(details.files.single().path).isEqualTo("folder/a")
            assertThat(details.fileStats.single().bytesCompleted).isEqualTo(50)

            web.enqueue(response(5, "null"))
            execute<Void?> { manager.doRequest(StartTorrentRequest(arrayOf(hash), false), it) }
            val methods = (1..5).map { JSONObject(web.takeRequest(5, TimeUnit.SECONDS)!!.body.readUtf8()) }
            assertThat(methods.map { it.getString("method") })
                .containsExactly("auth.login", "web.update_ui", "core.get_torrent_status", "core.get_magnet_uri", "core.resume_torrent").inOrder()
            assertThat(methods.last().getJSONArray("params").getJSONArray(0).getString(0)).isEqualTo(hash)
        }
    }

    private fun <T> execute(block: (RequestListener<T>) -> Unit): T {
        val done = CountDownLatch(1)
        val result = AtomicReference<T>()
        val failure = AtomicReference<SpiceException>()
        block(object : RequestListener<T> {
            override fun onRequestSuccess(value: T) { result.set(value); done.countDown() }
            override fun onRequestFailure(error: SpiceException) { failure.set(error); done.countDown() }
        })
        check(done.await(10, TimeUnit.SECONDS)) { "Request timed out" }
        failure.get()?.let { throw AssertionError(it) }
        return result.get()
    }
}
