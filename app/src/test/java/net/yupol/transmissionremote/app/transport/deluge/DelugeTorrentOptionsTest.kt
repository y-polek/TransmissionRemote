package net.yupol.transmissionremote.app.transport.deluge

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonParser
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class DelugeTorrentOptionsTest {
    private fun json(value: String) = JsonParser.parseString(value).asJsonObject

    @Test
    fun preservesOtherPrioritiesAndKeepsSkippedFilesSkipped() {
        val result = DelugeTorrentOptions.translate(
            json("""{"ids":["hash"],"files-wanted":[0],"files-unwanted":[1],"priority-high":[0,1]}"""),
            json("""{"file_priorities":[0,4,1]}""")
        )
        assertThat(result.getAsJsonArray("file_priorities").map { it.asInt })
            .containsExactly(7, 0, 1).inOrder()
    }

    @Test
    fun translatesSpeedAndRatioLimits() {
        val result = DelugeTorrentOptions.translate(
            json("""{"downloadLimited":true,"downloadLimit":64,"uploadLimited":false,"seedRatioMode":1,"seedRatioLimit":2.5}"""),
            json("""{"max_download_speed":-1,"max_upload_speed":30}""")
        )
        assertThat(result.get("max_download_speed").asDouble).isEqualTo(64.0)
        assertThat(result.get("max_upload_speed").asDouble).isEqualTo(-1.0)
        assertThat(result.get("stop_at_ratio").asBoolean).isTrue()
        assertThat(result.get("stop_ratio").asDouble).isEqualTo(2.5)
    }

    @Test
    fun markingAlreadyWantedFilesDoesNotResetPriorities() {
        val result = DelugeTorrentOptions.translate(
            json("""{"files-wanted":[0,1]}"""), json("""{"file_priorities":[7,0]}""")
        )
        assertThat(result.getAsJsonArray("file_priorities").map { it.asInt })
            .containsExactly(7, 4).inOrder()
    }

    @Test
    fun rejectsUnsupportedAndOutOfRangeChanges() {
        assertThrows(IOException::class.java) {
            DelugeTorrentOptions.translate(json("""{"seedIdleMode":1}"""), json("{}"))
        }
        assertThrows(IOException::class.java) {
            DelugeTorrentOptions.translate(
                json("""{"files-unwanted":[3]}"""), json("""{"file_priorities":[4]}""")
            )
        }
        assertThrows(IOException::class.java) {
            DelugeTorrentOptions.translate(json("""{"seedRatioMode":0}"""), json("{}"))
        }
    }
}
