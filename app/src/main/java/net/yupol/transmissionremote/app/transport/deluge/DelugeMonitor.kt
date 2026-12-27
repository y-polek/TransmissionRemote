package net.yupol.transmissionremote.app.transport.deluge

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.io.IOException

internal data class DelugeTorrent(
    val id: String,
    val name: String,
    val state: String,
    val progress: Double?,
    val taskProgressPercent: Double,
    val totalSize: Long,
    val totalWanted: Long,
    val totalRemaining: Long,
    val downloadRate: Long,
    val uploadRate: Long,
    val uploaded: Long,
    val ratio: Double,
    val eta: Long,
    val addedTime: Long,
    val completedTime: Long,
    val queue: Int,
    val errorMessage: String?,
    val finished: Boolean = false
)

internal data class DelugeSnapshot(val torrents: List<DelugeTorrent>)

internal class DelugeMonitor(private val client: DelugeRpcClient) {
    @Throws(IOException::class)
    fun snapshot(): DelugeSnapshot {
        val keys = JsonArray().apply { TORRENT_KEYS.forEach(::add) }
        val entries = if (client.direct) {
            client.call("core.get_torrents_status", JsonArray().apply {
                add(JsonObject())
                add(keys)
            }).objectValue("torrents")
        } else {
            val result = client.call("web.update_ui", JsonArray().apply {
                add(keys)
                add(JsonObject())
            }).objectValue("update_ui result")
            if (!result.boolean("connected")) {
                throw IOException("Deluge Web is not connected to a daemon")
            }
            result.required("torrents").objectValue("torrents")
        }
        val torrents = entries.entrySet().map { (id, value) ->
            if (id.isBlank()) throw IOException("Invalid Deluge torrent ID")
            val torrent = value.objectValue("torrent")
            val wanted = torrent.nonNegativeLong("total_wanted")
            val remaining = torrent.nonNegativeLong("total_remaining")
            if (remaining > wanted) throw IOException("Invalid Deluge torrent remaining size")
            DelugeTorrent(
                id = id,
                name = torrent.string("name"),
                state = torrent.string("state"),
                progress = if (wanted == 0L) null else (wanted - remaining).toDouble() / wanted,
                taskProgressPercent = torrent.double("progress"),
                totalSize = torrent.nonNegativeLong("total_size"),
                totalWanted = wanted,
                totalRemaining = remaining,
                downloadRate = torrent.nonNegativeLong("download_payload_rate"),
                uploadRate = torrent.nonNegativeLong("upload_payload_rate"),
                uploaded = torrent.nonNegativeLong("total_uploaded"),
                ratio = torrent.double("ratio"),
                eta = torrent.long("eta"),
                addedTime = torrent.long("time_added"),
                completedTime = torrent.long("completed_time"),
                queue = torrent.int("queue"),
                errorMessage = torrent.nullableString("message"),
                finished = torrent.boolean("is_finished")
            )
        }
        return DelugeSnapshot(torrents)
    }

    fun pause(ids: Collection<String>) = torrentAction("core.pause_torrent", ids)
    fun resume(ids: Collection<String>) = torrentAction("core.resume_torrent", ids)
    fun verify(ids: Collection<String>) = torrentAction("core.force_recheck", ids)
    fun reannounce(ids: Collection<String>) = torrentAction("core.force_reannounce", ids)
    fun queueTop(ids: Collection<String>) = torrentAction("core.queue_top", ids)
    fun queueUp(ids: Collection<String>) = torrentAction("core.queue_up", ids)
    fun queueDown(ids: Collection<String>) = torrentAction("core.queue_down", ids)
    fun queueBottom(ids: Collection<String>) = torrentAction("core.queue_bottom", ids)

    @Throws(IOException::class)
    fun torrentStatus(id: String, keys: Collection<String>): JsonObject {
        require(id.isNotBlank()) { "Torrent ID must not be blank" }
        require(keys.isNotEmpty() && keys.none(String::isBlank)) { "Status keys must not be empty" }
        val result = client.call("core.get_torrent_status", JsonArray().apply {
            add(id)
            add(JsonArray().apply { keys.forEach(::add) })
        }).objectValue("torrent status")
        if (result.size() == 0) throw IOException("Deluge torrent was not found")
        return result
    }

    fun magnet(id: String): String {
        require(id.isNotBlank()) { "Torrent ID must not be blank" }
        val value = client.call("core.get_magnet_uri", JsonArray().apply { add(id) })
        if (!value.isJsonPrimitive || !value.asJsonPrimitive.isString) throw IOException("Invalid Deluge magnet URI")
        return value.asString
    }

    @Throws(IOException::class)
    fun addMagnet(uri: String, options: JsonObject): String {
        require(uri.startsWith("magnet:", ignoreCase = true)) { "Expected a magnet URI" }
        return add("core.add_torrent_magnet", JsonArray().apply {
            add(uri)
            add(options)
        })
    }

    @Throws(IOException::class)
    fun addFile(name: String, base64Contents: String, options: JsonObject): String {
        require(name.isNotBlank() && base64Contents.isNotBlank()) { "Torrent file must not be empty" }
        return add("core.add_torrent_file", JsonArray().apply {
            add(name)
            add(base64Contents)
            add(options)
        })
    }

    @Throws(IOException::class)
    fun addUrl(url: String, options: JsonObject): String {
        require(url.startsWith("http://", true) || url.startsWith("https://", true)) {
            "Expected an HTTP(S) URL"
        }
        return add("core.add_torrent_url", JsonArray().apply {
            add(url)
            add(options)
        })
    }

    @Throws(IOException::class)
    fun setOptions(ids: Collection<String>, options: JsonObject) {
        require(ids.isNotEmpty() && ids.none(String::isBlank)) { "Torrent IDs must not be empty" }
        require(options.size() > 0) { "Torrent options must not be empty" }
        client.call("core.set_torrent_options", JsonArray().apply {
            add(JsonArray().apply { ids.forEach(::add) })
            add(options)
        })
    }

    @Throws(IOException::class)
    fun setTrackers(id: String, trackers: JsonArray) {
        require(id.isNotBlank()) { "Torrent ID must not be blank" }
        client.call("core.set_torrent_trackers", JsonArray().apply {
            add(id)
            add(trackers)
        })
    }

    @Throws(IOException::class)
    fun moveStorage(ids: Collection<String>, destination: String) {
        require(ids.isNotEmpty() && ids.none(String::isBlank)) { "Torrent IDs must not be empty" }
        require(destination.isNotBlank()) { "Destination must not be blank" }
        client.call("core.move_storage", JsonArray().apply {
            add(JsonArray().apply { ids.forEach(::add) })
            add(destination)
        })
    }

    @Throws(IOException::class)
    fun config(): JsonObject = client.call("core.get_config", JsonArray()).objectValue("configuration")

    @Throws(IOException::class)
    fun freeSpace(path: String): Long {
        require(path.isNotBlank()) { "Path must not be blank" }
        val result = client.call("core.get_free_space", JsonArray().apply { add(path) })
        val wrapped = JsonObject().apply { add("size", result) }
        val size = wrapped.long("size")
        if (size < 0) throw IOException("Deluge could not determine free space")
        return size
    }

    @Throws(IOException::class)
    fun remove(id: String, removeData: Boolean) {
        require(id.isNotBlank()) { "Torrent ID must not be blank" }
        val result = client.call("core.remove_torrent", JsonArray().apply {
            add(id)
            add(removeData)
        })
        if (!result.isJsonPrimitive || !result.asJsonPrimitive.isBoolean || !result.asBoolean) {
            throw IOException("Deluge did not remove the torrent")
        }
    }

    private fun torrentAction(method: String, ids: Collection<String>) {
        require(ids.isNotEmpty() && ids.none(String::isBlank)) { "Torrent IDs must not be empty" }
        val idArray = JsonArray().apply { ids.forEach(::add) }
        client.call(method, JsonArray().apply { add(idArray) })
    }

    private fun add(method: String, params: JsonArray): String {
        val result = client.call(method, params)
        if (!result.isJsonPrimitive || !result.asJsonPrimitive.isString || result.asString.isBlank()) {
            throw IOException("Deluge did not add the torrent")
        }
        return result.asString
    }

    private companion object {
        val TORRENT_KEYS = listOf(
            "name", "state", "progress", "total_size", "total_wanted", "total_remaining",
            "download_payload_rate", "upload_payload_rate", "total_uploaded", "ratio", "eta",
            "time_added", "completed_time", "queue", "message", "is_finished"
        )
    }
}

private fun JsonElement.objectValue(name: String): JsonObject {
    if (!isJsonObject) throw IOException("Invalid Deluge $name")
    return asJsonObject
}

private fun JsonObject.required(name: String): JsonElement =
    get(name) ?: throw IOException("Missing Deluge field: $name")

private fun JsonObject.string(name: String): String {
    val value = required(name)
    if (!value.isJsonPrimitive || !value.asJsonPrimitive.isString) {
        throw IOException("Invalid Deluge field: $name")
    }
    return value.asString
}

private fun JsonObject.boolean(name: String): Boolean {
    val value = required(name)
    if (!value.isJsonPrimitive || !value.asJsonPrimitive.isBoolean) {
        throw IOException("Invalid Deluge field: $name")
    }
    return value.asBoolean
}

private fun JsonObject.nullableString(name: String): String? {
    val value = required(name)
    return if (value.isJsonNull) null else string(name)
}

private fun JsonObject.double(name: String): Double {
    val value = required(name)
    if (!value.isJsonPrimitive || !value.asJsonPrimitive.isNumber) {
        throw IOException("Invalid Deluge field: $name")
    }
    val number = value.asDouble
    if (!number.isFinite()) throw IOException("Invalid Deluge field: $name")
    return number
}

private fun JsonObject.long(name: String): Long {
    val value = required(name)
    if (!value.isJsonPrimitive || !value.asJsonPrimitive.isNumber) {
        throw IOException("Invalid Deluge field: $name")
    }
    return try {
        value.asBigDecimal.longValueExact()
    } catch (e: ArithmeticException) {
        throw IOException("Invalid Deluge field: $name", e)
    } catch (e: NumberFormatException) {
        throw IOException("Invalid Deluge field: $name", e)
    }
}

private fun JsonObject.nonNegativeLong(name: String): Long {
    val value = long(name)
    if (value < 0) throw IOException("Invalid Deluge field: $name")
    return value
}

private fun JsonObject.int(name: String): Int {
    val value = long(name)
    if (value !in Int.MIN_VALUE..Int.MAX_VALUE) throw IOException("Invalid Deluge field: $name")
    return value.toInt()
}
