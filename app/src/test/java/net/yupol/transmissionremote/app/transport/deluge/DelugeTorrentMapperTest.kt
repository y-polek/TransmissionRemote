package net.yupol.transmissionremote.app.transport.deluge

import com.google.common.truth.Truth.assertThat
import net.yupol.transmissionremote.app.model.json.Torrent
import org.junit.Assert.assertThrows
import org.junit.Test

class DelugeTorrentMapperTest {
    private val source = DelugeTorrent(
        id = "0123456789abcdef0123456789abcdef01234567",
        name = "example",
        state = "Downloading",
        progress = 0.25,
        taskProgressPercent = 25.0,
        totalSize = 1200,
        totalWanted = 1000,
        totalRemaining = 750,
        downloadRate = 200,
        uploadRate = 100,
        uploaded = 800,
        ratio = 0.5,
        eta = 30,
        addedTime = 100,
        completedTime = 0,
        queue = 3,
        errorMessage = null
    )

    @Test
    fun preservesFullIdentityAndListValues() {
        val torrent = source.toTorrent()
        assertThat(torrent.stableId).isEqualTo(source.id)
        assertThrows(IllegalStateException::class.java) { torrent.id }
        assertThat(torrent.name).isEqualTo("example")
        assertThat(torrent.status).isEqualTo(Torrent.Status.DOWNLOAD)
        assertThat(torrent.percentDone).isEqualTo(0.25)
        assertThat(torrent.leftUntilDone).isEqualTo(750)
        assertThat(torrent.downloadRate).isEqualTo(200)
        assertThat(torrent.uploadRate).isEqualTo(100)
        assertThat(torrent.eta).isEqualTo(30)
        assertThat(torrent.isCompleted).isFalse()
    }

    @Test
    fun mapsQueueAndCheckWithoutConfusingCheckProgressWithDownloadProgress() {
        val checking = source.copy(state = "Checking", taskProgressPercent = 80.0).toTorrent()
        assertThat(checking.status).isEqualTo(Torrent.Status.CHECK)
        assertThat(checking.percentDone).isEqualTo(0.25)
        assertThat(checking.recheckProgress).isEqualTo(0.8)
        assertThat(source.copy(state = "Queued").toTorrent().status).isEqualTo(Torrent.Status.DOWNLOAD_WAIT)
        assertThat(source.copy(state = "Queued", totalRemaining = 0, progress = 1.0)
            .toTorrent().status).isEqualTo(Torrent.Status.SEED_WAIT)
    }

    @Test
    fun missingSizeDoesNotMarkTorrentComplete() {
        val torrent = source.copy(totalWanted = 0, totalRemaining = 0, progress = null, eta = 0).toTorrent()
        assertThat(torrent.isCompleted).isFalse()
        assertThat(torrent.eta).isEqualTo(-1)
    }

    @Test
    fun errorAndUnknownStatesAreNotReportedAsActiveDownloads() {
        val error = source.copy(state = "Error", errorMessage = "disk full").toTorrent()
        assertThat(error.error).isEqualTo(Torrent.Error.LOCAL_ERROR)
        assertThat(error.errorMessage).isEqualTo("disk full")
        assertThat(source.copy(state = "Moving").toTorrent().status).isEqualTo(Torrent.Status.UNKNOWN)
    }
}
