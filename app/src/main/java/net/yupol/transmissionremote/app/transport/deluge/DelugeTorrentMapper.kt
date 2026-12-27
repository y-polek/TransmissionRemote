package net.yupol.transmissionremote.app.transport.deluge

import net.yupol.transmissionremote.app.model.json.Torrent

internal fun DelugeTorrent.toTorrent(): Torrent {
    val status = when (state) {
        "Paused" -> Torrent.Status.STOPPED
        "Checking" -> Torrent.Status.CHECK
        "Downloading", "Allocating" -> Torrent.Status.DOWNLOAD
        "Seeding" -> Torrent.Status.SEED
        "Queued" -> if (totalWanted > 0 && totalRemaining == 0L) {
            Torrent.Status.SEED_WAIT
        } else {
            Torrent.Status.DOWNLOAD_WAIT
        }
        "Error" -> Torrent.Status.STOPPED
        else -> Torrent.Status.UNKNOWN
    }

    return Torrent.Builder()
        .backendId(id)
        .name(name)
        .status(status)
        .sizes(totalSize, totalWanted, totalRemaining)
        .progress(progress ?: 0.0, if (status == Torrent.Status.CHECK) taskProgressPercent / 100.0 else 0.0)
        .rates(downloadRate.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            uploadRate.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        .transfer(uploaded, ratio, if (eta <= 0) -1 else eta)
        .addedDate(addedTime)
        .doneDate(completedTime)
        .queuePosition(queue)
        .finished(finished)
        .apply {
            if (state == "Error") localError(errorMessage ?: "")
        }
        .build()
}
