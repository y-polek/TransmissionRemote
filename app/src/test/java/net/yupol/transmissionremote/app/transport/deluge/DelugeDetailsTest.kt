package net.yupol.transmissionremote.app.transport.deluge

import com.google.api.client.json.JsonObjectParser
import com.google.api.client.json.jackson2.JacksonFactory
import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonParser
import net.yupol.transmissionremote.app.model.json.TorrentInfo
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.io.StringReader

class DelugeDetailsTest {
    private val status = """
        {"files":[{"index":0,"path":"folder/a","size":100}],"file_progress":[0.5],
        "file_priorities":[4],"download_location":"/downloads","private":true,"creator":"creator",
        "comment":"comment","num_pieces":10,"piece_length":16,"total_done":50,"total_wanted":100,
        "total_remaining":50,"all_time_download":55,"total_uploaded":30,"time_added":100,
        "active_time":30,"seeding_time":10,"peers":[{"ip":"127.0.0.1:42","client":"client",
        "progress":0.5,"down_speed":10,"up_speed":20}],"trackers":[{"url":"udp://example.test/a","tier":0}],
        "max_download_speed":25,"max_upload_speed":-1,"stop_at_ratio":true,"stop_ratio":2.5}
    """.trimIndent()

    @Test
    fun mapsToExistingTorrentInfoModel() {
        val json = DelugeDetails.map(JsonParser.parseString(status).asJsonObject, "magnet:?xt=test")
        val parser = JsonObjectParser.Builder(JacksonFactory.getDefaultInstance()).build()
        val info = parser.parseAndClose(StringReader(json.toString()), TorrentInfo::class.java)
        assertThat(info.isLimited).isTrue()
        assertThat(info.files.single().path).isEqualTo("folder/a")
        assertThat(info.fileStats.single().bytesCompleted).isEqualTo(50)
        assertThat(info.downloadDir).isEqualTo("/downloads")
        assertThat(info.isPrivate).isTrue()
        assertThat(info.peers.single().port).isEqualTo(42)
        assertThat(info.trackerStats.single().announce).isEqualTo("udp://example.test/a")
        assertThat(info.trackerStats.single().limited).isTrue()
        assertThat(info.isDownloadLimited).isTrue()
        assertThat(info.isUploadLimited).isFalse()
        assertThat(info.magnetLink).isEqualTo("magnet:?xt=test")
    }

    @Test
    fun missingFieldsAreRejected() {
        val input = JsonParser.parseString(status).asJsonObject
        input.remove("download_location")
        assertThrows(IOException::class.java) { DelugeDetails.map(input, "magnet:?xt=test") }
    }
}
