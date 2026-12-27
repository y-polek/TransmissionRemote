package net.yupol.transmissionremote.app.transport

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import net.yupol.transmissionremote.app.server.Server
import net.yupol.transmissionremote.app.transport.request.StartTorrentRequest
import net.yupol.transmissionremote.app.transport.request.TorrentGetRequest
import net.yupol.transmissionremote.app.transport.request.TorrentRemoveRequest
import net.yupol.transmissionremote.app.transport.request.TorrentInfoGetRequest
import net.yupol.transmissionremote.app.transport.request.TorrentSetRequest
import net.yupol.transmissionremote.app.transport.request.RenameRequest
import net.yupol.transmissionremote.app.transport.request.TrackerAddRequest
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TorrentIdsTest {
    @Test
    fun transmissionRequestsPreserveNumericIds() {
        val server = Server("Transmission", "example.test", 9091)
        val requests = listOf(
            TorrentRemoveRequest(arrayOf("12", "31"), true),
            TorrentInfoGetRequest("12"),
            TorrentSetRequest.builder("12").downloadLimit(12).build(),
            RenameRequest("12", "old", "new"),
            TrackerAddRequest("12", "https://example.test")
        )
        for (request in requests) {
            request.setServer(server)
            val ids = JSONObject(request.createBody()).getJSONObject("arguments").getJSONArray("ids")
            assertThat(ids.get(0)).isEqualTo(12)
        }
    }

    @Test
    fun delugeRequestsPreserveWholeHashes() {
        val id = "0123456789abcdef0123456789abcdef01234567"
        val server = Server("Deluge", "example.test", 8112).apply { backend = Server.Backend.DELUGE }
        val start = StartTorrentRequest(arrayOf(id), false).apply { setServer(server) }
        val get = TorrentGetRequest(arrayOf(id)).apply { setServer(server) }
        val details = TorrentInfoGetRequest(id).apply { setServer(server) }
        val options = TorrentSetRequest.builder(id).downloadLimit(12).build().apply { setServer(server) }
        val rename = RenameRequest(id, "old", "new").apply { setServer(server) }
        val tracker = TrackerAddRequest(id, "https://example.test").apply { setServer(server) }
        for (request in listOf(start, get, details, options, rename, tracker)) {
            val ids = JSONObject(request.createBody()).getJSONObject("arguments").getJSONArray("ids")
            assertThat(ids.getString(0)).isEqualTo(id)
        }
    }
}
