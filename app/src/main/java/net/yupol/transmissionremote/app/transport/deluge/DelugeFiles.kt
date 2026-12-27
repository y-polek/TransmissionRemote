package net.yupol.transmissionremote.app.transport.deluge

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.IOException
import kotlin.math.roundToLong

internal object DelugeFiles {
    val statusKeys = listOf("files", "file_progress", "file_priorities")

    fun map(status: JsonObject): JsonObject {
        fun array(name: String): JsonArray {
            val value = status.get(name)
            if (value == null || !value.isJsonArray) throw IOException("Missing Deluge $name")
            return value.asJsonArray
        }

        val source = array("files")
        val progress = array("file_progress")
        val priorities = array("file_priorities")
        if (progress.size() != source.size() || priorities.size() != source.size()) {
            throw IOException("Inconsistent Deluge file data")
        }
        val files = JsonArray()
        val stats = JsonArray()
        source.forEachIndexed { index, value ->
            if (!value.isJsonObject) throw IOException("Invalid Deluge file")
            val file = value.asJsonObject
            val path = file.get("path")
            val size = file.get("size")
            val fileIndex = file.get("index")
            if (path == null || !path.isJsonPrimitive || !path.asJsonPrimitive.isString ||
                size == null || !size.isJsonPrimitive || !size.asJsonPrimitive.isNumber ||
                fileIndex == null || !fileIndex.isJsonPrimitive || !fileIndex.asJsonPrimitive.isNumber ||
                fileIndex.asInt != index || size.asLong < 0
            ) throw IOException("Invalid Deluge file")
            val fraction = progress[index]
            val priority = priorities[index]
            if (!fraction.isJsonPrimitive || !fraction.asJsonPrimitive.isNumber ||
                !priority.isJsonPrimitive || !priority.asJsonPrimitive.isNumber
            ) throw IOException("Invalid Deluge file status")
            val done = fraction.asDouble
            val priorityValue = priority.asInt
            if (!done.isFinite() || done !in 0.0..1.0 || priorityValue !in 0..7) {
                throw IOException("Invalid Deluge file status")
            }
            files.add(JsonObject().apply {
                addProperty("name", path.asString)
                addProperty("length", size.asLong)
            })
            stats.add(JsonObject().apply {
                addProperty("wanted", priorityValue != 0)
                addProperty("priority", when (priorityValue) {
                    0, 4, 5, 6 -> 0
                    1, 2, 3 -> -1
                    else -> 1
                })
                addProperty("bytesCompleted", (size.asLong * done).roundToLong())
            })
        }
        return JsonObject().apply {
            add("files", files)
            add("fileStats", stats)
        }
    }
}
