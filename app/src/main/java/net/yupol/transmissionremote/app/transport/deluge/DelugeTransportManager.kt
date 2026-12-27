package net.yupol.transmissionremote.app.transport.deluge

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.google.api.client.json.JsonObjectParser
import com.google.api.client.json.jackson2.JacksonFactory
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.octo.android.robospice.persistence.exception.SpiceException
import com.octo.android.robospice.request.listener.RequestListener
import net.yupol.transmissionremote.app.model.json.AddTorrentResult
import net.yupol.transmissionremote.app.TransmissionRemote
import net.yupol.transmissionremote.app.R
import net.yupol.transmissionremote.app.model.json.Torrents
import net.yupol.transmissionremote.app.server.Server
import net.yupol.transmissionremote.app.transport.TransportManager
import net.yupol.transmissionremote.app.transport.request.Request
import net.yupol.transmissionremote.app.transport.request.TorrentInfoGetRequest
import org.json.JSONObject
import java.io.IOException
import java.io.StringReader
import java.util.concurrent.Executors

class DelugeTransportManager(private val server: Server) : TransportManager {
    private val main = Handler(Looper.getMainLooper())
    private val monitor by lazy { delugeConnection(server) }
    private val requests = SerialExecutor(executor)
    private val optionsLock = Any()

    override fun <T : Any?> doRequest(request: Request<T>, listener: RequestListener<T>?) {
        request.server = server
        requests.execute {
            if (request.isCancelled) return@execute
            try {
                val body = JSONObject(request.createBody())
                val arguments = body.optJSONObject("arguments") ?: JSONObject()
                val result: Any? = when (val method = body.getString("method")) {
                    "torrent-get" -> {
                        if (request is TorrentInfoGetRequest) {
                            val ids = arguments.getJSONArray("ids")
                            if (ids.length() != 1) throw IOException("Expected one Deluge torrent")
                            val id = ids.getString(0)
                            parseResult(DelugeDetails.map(monitor.torrentStatus(id, DelugeDetails.keys), monitor.magnet(id)).toString(), request.resultType)
                        } else {
                            val ids = arguments.optJSONArray("ids")
                            val snapshot = monitor.snapshot()
                            val selected = if (ids == null) snapshot.torrents else {
                                val wanted = (0 until ids.length()).map { ids.getString(it) }.toSet()
                                snapshot.torrents.filter { it.id in wanted }
                            }
                            Torrents(selected.map { it.toTorrent() }.toTypedArray())
                        }
                    }
                    "torrent-start", "torrent-stop", "torrent-verify", "torrent-reannounce" -> {
                        val ids = arguments.getJSONArray("ids")
                        val selected = (0 until ids.length()).map { ids.getString(it) }
                        if (selected.isNotEmpty()) when (method) {
                            "torrent-start" -> monitor.resume(selected)
                            "torrent-stop" -> monitor.pause(selected)
                            "torrent-verify" -> monitor.verify(selected)
                            else -> monitor.reannounce(selected)
                        }
                        null
                    }
                    "torrent-remove" -> {
                        val ids = arguments.getJSONArray("ids")
                        for (i in 0 until ids.length()) {
                            monitor.remove(ids.getString(i), arguments.getBoolean("delete-local-data"))
                        }
                        null
                    }
                    "torrent-set" -> {
                        val ids = arguments.getJSONArray("ids")
                        if (ids.length() != 1) throw IOException("Expected one torrent for Deluge options")
                        val id = ids.getString(0)
                        synchronized(optionsLock) {
                            if (arguments.has("trackerAdd") || arguments.has("trackerRemove") || arguments.has("trackerReplace")) {
                                val status = monitor.torrentStatus(id, listOf("trackers"))
                                val trackers = status.getAsJsonArray("trackers")
                                    ?: throw IOException("Missing Deluge trackers")
                                if (arguments.has("trackerAdd")) {
                                    val urls = arguments.getJSONArray("trackerAdd")
                                    val nextTier = trackers.maxOfOrNull { it.asJsonObject.get("tier").asInt + 1 } ?: 0
                                    for (i in 0 until urls.length()) trackers.add(JsonObject().apply {
                                        addProperty("url", urls.getString(i))
                                        addProperty("tier", nextTier + i)
                                    })
                                } else {
                                    val values = arguments.getJSONArray(if (arguments.has("trackerRemove")) "trackerRemove" else "trackerReplace")
                                    val index = values.getInt(0)
                                    if (index !in 0 until trackers.size() ||
                                        trackers[index].asJsonObject.get("url").asString != arguments.getString("delugeTrackerUrl")) {
                                        throw IOException("Tracker list changed; refresh before editing")
                                    }
                                    if (arguments.has("trackerRemove")) trackers.remove(index)
                                    else trackers[index].asJsonObject.addProperty("url", values.getString(1))
                                }
                                monitor.setTrackers(id, trackers)
                            } else {
                                val status = monitor.torrentStatus(id, DelugeTorrentOptions.statusKeys)
                                val options = DelugeTorrentOptions.translate(
                                    JsonParser.parseString(arguments.toString()).asJsonObject, status
                                )
                                monitor.setOptions(listOf(id), options)
                            }
                        }
                        null
                    }
                    "torrent-rename-path" -> {
                        val ids = arguments.getJSONArray("ids")
                        if (ids.length() != 1) throw IOException("Expected one torrent to rename")
                        val id = ids.getString(0)
                        val name = arguments.getString("name")
                        if (name.isBlank()) throw IOException("Torrent name must not be empty")
                        monitor.setOptions(listOf(id), JsonObject().apply { addProperty("name", name) })
                        null
                    }
                    "torrent-set-location" -> {
                        val ids = arguments.getJSONArray("ids")
                        val selected = (0 until ids.length()).map { ids.getString(it) }
                        if (selected.isEmpty()) throw IOException("No torrents selected")
                        val location = arguments.getString("location")
                        if (location.isBlank()) throw IOException("Location must not be empty")
                        if (!arguments.getBoolean("move")) throw IOException("Deluge requires moving torrent data")
                        monitor.moveStorage(selected, location)
                        null
                    }
                    "torrent-add" -> {
                        val options = JsonObject().apply {
                            if (arguments.has("download-dir")) {
                                addProperty("download_location", arguments.getString("download-dir"))
                            }
                            addProperty("add_paused", arguments.optBoolean("paused"))
                        }
                        if (arguments.has("metainfo")) {
                            monitor.addFile("upload.torrent", arguments.getString("metainfo").replace("\n", ""), options)
                        } else {
                            val url = arguments.getString("filename")
                            if (url.startsWith("magnet:", true)) monitor.addMagnet(url, options)
                            else monitor.addUrl(url, options)
                        }
                        AddTorrentResult()
                    }
                    "free-space" -> parseResult(
                        """{"size-bytes":${monitor.freeSpace(arguments.getString("path"))}}""",
                        request.resultType
                    )
                    "session-get" -> {
                        val config = monitor.config()
                        val path = config.get("download_location")?.asString
                            ?: throw IOException("Missing Deluge download location")
                        val settings = JsonObject().apply {
                            addProperty("download-dir", path)
                            addProperty("download-dir-free-space", monitor.freeSpace(path))
                        }
                        parseResult(settings.toString(), request.resultType)
                    }
                    else -> throw IOException("Unsupported Deluge operation: $method")
                }
                val typed = if (result == null) null else request.resultType.cast(result)
                @Suppress("UNCHECKED_CAST")
                main.post { if (!request.isCancelled) listener?.onRequestSuccess(typed as T) }
            } catch (e: Exception) {
                request.error = e
                main.post {
                    if (request.isCancelled) return@post
                    if (listener != null) {
                        listener.onRequestFailure(SpiceException("Deluge request failed", e))
                    } else {
                        Log.e("DelugeTransportManager", "Deluge request failed", e)
                        Toast.makeText(TransmissionRemote.instance, R.string.deluge_request_failed, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    override fun <T : Any?> doRequest(request: Request<T>, listener: RequestListener<T>?, delay: Long) {
        main.postDelayed({ doRequest(request, listener) }, delay)
    }

    override fun isStarted() = true

    private fun <T> parseResult(json: String, resultType: Class<T>): T =
        parser.parseAndClose(StringReader(json), resultType)

    private companion object {
        val executor = Executors.newFixedThreadPool(4)
        val parser = JsonObjectParser.Builder(JacksonFactory.getDefaultInstance()).build()
    }
}
