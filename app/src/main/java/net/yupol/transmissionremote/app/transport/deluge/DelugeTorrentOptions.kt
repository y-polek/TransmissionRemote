package net.yupol.transmissionremote.app.transport.deluge

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.IOException

internal object DelugeTorrentOptions {
    val statusKeys = listOf("file_priorities", "max_download_speed", "max_upload_speed")

    fun translate(arguments: JsonObject, status: JsonObject): JsonObject {
        val supported = setOf(
            "ids", "files-wanted", "files-unwanted", "priority-high", "priority-normal",
            "priority-low", "downloadLimited", "downloadLimit", "uploadLimited", "uploadLimit",
            "seedRatioMode", "seedRatioLimit"
        )
        val unsupported = arguments.keySet() - supported
        if (unsupported.isNotEmpty()) throw IOException("Unsupported Deluge torrent options: $unsupported")
        val options = JsonObject()
        val fileKeys = listOf("files-wanted", "files-unwanted", "priority-high", "priority-normal", "priority-low")
        if (fileKeys.any(arguments::has)) {
            val current = status.get("file_priorities")
            if (current == null || !current.isJsonArray) throw IOException("Missing Deluge file priorities")
            val priorities = current.asJsonArray.map { it.asInt }.toMutableList()
            fun applyIndices(key: String, value: Int, keepWanted: Boolean = false) {
                if (!arguments.has(key)) return
                val indices = arguments.get(key)
                if (!indices.isJsonArray) throw IOException("Invalid file indices")
                for (indexValue in indices.asJsonArray) {
                    val index = indexValue.asInt
                    if (index !in priorities.indices) throw IOException("Invalid file index: $index")
                    if (!keepWanted || priorities[index] != 0) priorities[index] = value
                }
            }
            if (arguments.has("files-wanted")) {
                val indices = arguments.get("files-wanted")
                if (!indices.isJsonArray) throw IOException("Invalid file indices")
                for (indexValue in indices.asJsonArray) {
                    val index = indexValue.asInt
                    if (index !in priorities.indices) throw IOException("Invalid file index: $index")
                    if (priorities[index] == 0) priorities[index] = 4
                }
            }
            applyIndices("files-unwanted", 0)
            applyIndices("priority-high", 7, true)
            applyIndices("priority-normal", 4, true)
            applyIndices("priority-low", 1, true)
            options.add("file_priorities", JsonArray().apply { priorities.forEach(::add) })
        }

        fun speed(enabledKey: String, limitKey: String, delugeKey: String) {
            if (!arguments.has(enabledKey) && !arguments.has(limitKey)) return
            val current = status.get(delugeKey)
                ?: throw IOException("Missing Deluge speed limit: $delugeKey")
            val enabled = if (arguments.has(enabledKey)) arguments.get(enabledKey).asBoolean else current.asDouble >= 0
            val limit = if (arguments.has(limitKey)) arguments.get(limitKey).asDouble else current.asDouble
            if (enabled && limit < 0) throw IOException("Missing enabled Deluge speed limit")
            options.addProperty(delugeKey, if (enabled) limit else -1.0)
        }
        speed("downloadLimited", "downloadLimit", "max_download_speed")
        speed("uploadLimited", "uploadLimit", "max_upload_speed")
        if (arguments.has("seedRatioMode")) {
            when (arguments.get("seedRatioMode").asInt) {
                1 -> options.addProperty("stop_at_ratio", true)
                2 -> options.addProperty("stop_at_ratio", false)
                else -> throw IOException("Deluge has no per-torrent global ratio mode")
            }
        }
        if (arguments.has("seedRatioLimit")) {
            options.addProperty("stop_ratio", arguments.get("seedRatioLimit").asDouble)
        }
        if (options.size() == 0) throw IOException("No supported Deluge torrent options")
        return options
    }
}
