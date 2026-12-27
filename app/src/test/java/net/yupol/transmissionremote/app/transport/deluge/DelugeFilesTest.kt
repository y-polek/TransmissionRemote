package net.yupol.transmissionremote.app.transport.deluge

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonParser
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class DelugeFilesTest {
    private fun json(value: String) = JsonParser.parseString(value).asJsonObject

    @Test
    fun mapsFilesProgressAndPrioritiesByIndex() {
        val result = DelugeFiles.map(json("""
            {"files":[{"index":0,"path":"folder/a","size":100},{"index":1,"path":"folder/b","size":200}],
             "file_progress":[0.25,1.0],"file_priorities":[7,0]}
        """))
        assertThat(result.getAsJsonArray("files")[0].asJsonObject.get("name").asString).isEqualTo("folder/a")
        val stats = result.getAsJsonArray("fileStats")
        assertThat(stats[0].asJsonObject.get("bytesCompleted").asLong).isEqualTo(25)
        assertThat(stats[0].asJsonObject.get("priority").asInt).isEqualTo(1)
        assertThat(stats[1].asJsonObject.get("wanted").asBoolean).isFalse()
    }

    @Test
    fun rejectsMissingOrMisalignedData() {
        assertThrows(IOException::class.java) {
            DelugeFiles.map(json("""{"files":[{"index":0,"path":"a","size":1}],"file_progress":[],"file_priorities":[4]}"""))
        }
        assertThrows(IOException::class.java) {
            DelugeFiles.map(json("""{"files":[{"index":1,"path":"a","size":1}],"file_progress":[0],"file_priorities":[4]}"""))
        }
    }
}
