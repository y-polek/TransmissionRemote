package net.yupol.transmissionremote.app.transport.deluge

import com.google.gson.JsonArray
import com.google.gson.JsonElement

internal interface DelugeRpcClient {
    val direct: Boolean
    fun call(method: String, params: JsonArray): JsonElement
}
