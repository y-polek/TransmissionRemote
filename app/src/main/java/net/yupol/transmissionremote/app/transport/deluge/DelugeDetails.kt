package net.yupol.transmissionremote.app.transport.deluge

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.IOException
import java.net.URI

internal object DelugeDetails {
    val keys = DelugeFiles.statusKeys + listOf(
        "download_location", "private", "creator", "comment", "num_pieces", "piece_length",
        "total_done", "total_wanted", "total_remaining", "all_time_download", "total_uploaded",
        "time_added", "active_time", "seeding_time", "peers", "trackers", "max_download_speed",
        "max_upload_speed", "stop_at_ratio", "stop_ratio"
    )

    fun map(status: JsonObject, magnet: String): JsonObject {
        fun field(name: String) = status.get(name) ?: throw IOException("Missing Deluge field: $name")
        fun number(name: String): Number {
            val v = field(name)
            if (!v.isJsonPrimitive || !v.asJsonPrimitive.isNumber) throw IOException("Invalid Deluge field: $name")
            return v.asNumber
        }
        fun string(name: String): String {
            val v = field(name)
            if (!v.isJsonPrimitive || !v.asJsonPrimitive.isString) throw IOException("Invalid Deluge field: $name")
            return v.asString
        }
        fun boolean(name: String): Boolean {
            val v = field(name)
            if (!v.isJsonPrimitive || !v.asJsonPrimitive.isBoolean) throw IOException("Invalid Deluge field: $name")
            return v.asBoolean
        }
        fun array(name: String): JsonArray {
            val v = field(name)
            if (!v.isJsonArray) throw IOException("Invalid Deluge field: $name")
            return v.asJsonArray
        }
        val result = DelugeFiles.map(status)
        val peers = JsonArray()
        array("peers").forEach { value ->
            if (!value.isJsonObject) throw IOException("Invalid Deluge peer")
            val peer = value.asJsonObject
            fun peerField(key: String) = peer.get(key) ?: throw IOException("Missing Deluge peer $key")
            val address = peerField("ip").asString
            val separator = address.lastIndexOf(':')
            val port = if (separator >= 0) address.substring(separator + 1).toIntOrNull() else null
            peers.add(JsonObject().apply {
                addProperty("address", if (port == null) address else address.substring(0, separator).trim('[', ']'))
                addProperty("port", port ?: 0)
                addProperty("clientName", peerField("client").asString)
                addProperty("progress", peerField("progress").asDouble)
                addProperty("rateToClient", peerField("down_speed").asLong)
                addProperty("rateToPeer", peerField("up_speed").asLong)
            })
        }
        val trackers = JsonArray()
        array("trackers").forEachIndexed { index, value ->
            if (!value.isJsonObject) throw IOException("Invalid Deluge tracker")
            val tracker = value.asJsonObject
            val url = tracker.get("url")?.asString ?: throw IOException("Missing Deluge tracker URL")
            val tier = tracker.get("tier")?.asInt ?: throw IOException("Missing Deluge tracker tier")
            val host = try { URI(url).host ?: url } catch (e: java.net.URISyntaxException) { url }
            trackers.add(JsonObject().apply {
                addProperty("limited", true)
                addProperty("id", index)
                addProperty("tier", tier)
                addProperty("announce", url)
                addProperty("host", host)
            })
        }
        val download = number("max_download_speed").toDouble()
        val upload = number("max_upload_speed").toDouble()
        val active = number("active_time").toLong()
        val seeding = number("seeding_time").toLong()
        result.apply {
            addProperty("limited", true)
            addProperty("downloadDir", string("download_location"))
            addProperty("isPrivate", boolean("private"))
            addProperty("creator", string("creator"))
            addProperty("comment", string("comment"))
            addProperty("pieceCount", number("num_pieces"))
            addProperty("pieceSize", number("piece_length"))
            addProperty("haveValid", number("total_done"))
            addProperty("sizeWhenDone", number("total_wanted"))
            addProperty("leftUntilDone", number("total_remaining"))
            addProperty("downloadedEver", number("all_time_download"))
            addProperty("uploadedEver", number("total_uploaded"))
            addProperty("addedDate", number("time_added"))
            addProperty("secondsDownloading", (active - seeding).coerceAtLeast(0))
            addProperty("secondsSeeding", seeding)
            addProperty("downloadLimited", download >= 0)
            addProperty("downloadLimit", download.coerceAtLeast(0.0).toLong())
            addProperty("uploadLimited", upload >= 0)
            addProperty("uploadLimit", upload.coerceAtLeast(0.0).toLong())
            addProperty("seedRatioMode", if (boolean("stop_at_ratio")) 1 else 2)
            addProperty("seedRatioLimit", number("stop_ratio"))
            addProperty("magnetLink", magnet)
            add("peers", peers)
            add("trackerStats", trackers)
        }
        return JsonObject().apply { add("torrents", JsonArray().apply { add(result) }) }
    }
}
