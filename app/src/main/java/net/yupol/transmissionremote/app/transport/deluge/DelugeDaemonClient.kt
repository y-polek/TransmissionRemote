package net.yupol.transmissionremote.app.transport.deluge

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

internal class DelugeDaemonClient(
    private val host: String,
    private val port: Int,
    private val username: String,
    private val password: String,
    private val socketFactory: SSLSocketFactory,
    private val verifyHostname: Boolean = true
) : DelugeRpcClient {
    override val direct = true
    private var protocol: Int? = null

    @Synchronized
    override fun call(method: String, params: JsonArray): JsonElement {
        val frame = protocol ?: detectProtocol().also { protocol = it }
        open().use { socket ->
            val io = Connection(socket.inputStream, socket.outputStream, frame)
            val version = io.request("daemon.info", JsonArray(), JsonObject())
            if (!version.isJsonPrimitive || !version.asJsonPrimitive.isString ||
                !version.asString.startsWith("2.")
            ) throw IOException("Only Deluge 2.x daemons are supported")
            val auth = io.request("daemon.login", JsonArray().apply {
                add(username)
                add(password)
            }, JsonObject().apply { addProperty("client_version", version.asString) })
            if (!auth.isJsonPrimitive || !auth.asJsonPrimitive.isNumber || auth.asInt <= 0) {
                throw IOException("Deluge daemon authentication failed")
            }
            return io.request(method, params, JsonObject())
        }
    }

    private fun detectProtocol(): Int {
        var firstFailure: IOException? = null
        for (frame in intArrayOf(1, 68)) {
            val socket = open()
            try {
                socket.use {
                    val version = Connection(socket.inputStream, socket.outputStream, frame)
                        .request("daemon.info", JsonArray(), JsonObject())
                    if (!version.isJsonPrimitive || !version.asJsonPrimitive.isString ||
                        !version.asString.startsWith("2.")
                    ) throw IOException("Only Deluge 2.x daemons are supported")
                }
                return frame
            } catch (e: IOException) {
                if (firstFailure == null) firstFailure = e else e.addSuppressed(firstFailure)
                if (frame == 68) throw e
            }
        }
        throw IOException("Cannot connect to Deluge daemon", firstFailure)
    }

    private fun open(): SSLSocket {
        val plain = Socket()
        var connected = false
        try {
            plain.connect(InetSocketAddress(host, port), TIMEOUT_MS)
            plain.soTimeout = TIMEOUT_MS
            val socket = socketFactory.createSocket(plain, host, port, true) as SSLSocket
            socket.soTimeout = TIMEOUT_MS
            if (verifyHostname) {
                val parameters = socket.sslParameters
                parameters.endpointIdentificationAlgorithm = "HTTPS"
                socket.sslParameters = parameters
            }
            socket.startHandshake()
            connected = true
            return socket
        } finally {
            if (!connected) plain.close()
        }
    }

    internal class Connection(input: InputStream, output: OutputStream, private val frame: Int) {
        private val input = DataInputStream(input)
        private val output = DataOutputStream(output)
        private var nextId = 0

        fun request(method: String, params: JsonArray, kwargs: JsonObject): JsonElement {
            val id = nextId++
            val body = Rencode.encode(JsonArray().apply {
                add(JsonArray().apply {
                    add(id)
                    add(method)
                    add(params)
                    add(kwargs)
                })
            })
            val compressed = ByteArrayOutputStream()
            DeflaterOutputStream(compressed).use { it.write(body) }
            output.writeByte(frame)
            output.writeInt(compressed.size())
            compressed.writeTo(output)
            output.flush()

            if (input.readUnsignedByte() != frame) throw IOException("Invalid Deluge protocol version")
            val size = input.readInt()
            if (size <= 0 || size > MAX_COMPRESSED) throw IOException("Invalid Deluge message size")
            val payload = ByteArray(size)
            input.readFully(payload)
            val decoded = ByteArrayOutputStream()
            InflaterInputStream(ByteArrayInputStream(payload)).use { inflater ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = inflater.read(buffer)
                    if (count < 0) break
                    if (decoded.size() + count > MAX_DECOMPRESSED) throw IOException("Deluge message too large")
                    decoded.write(buffer, 0, count)
                }
            }
            val response = Rencode.decode(decoded.toByteArray())
            if (!response.isJsonArray || response.asJsonArray.size() < 3) throw IOException("Invalid Deluge response")
            val values = response.asJsonArray
            if (integer(values[1]) != id.toLong()) throw IOException("Invalid Deluge response ID")
            when (integer(values[0])) {
                1L -> return values[2]
                2L -> throw IOException("Deluge daemon RPC error: ${if (values[2].isJsonPrimitive) values[2].asString else "unknown"}")
                else -> throw IOException("Unexpected Deluge response")
            }
        }

        private fun integer(value: JsonElement): Long? {
            if (!value.isJsonPrimitive || !value.asJsonPrimitive.isNumber) return null
            return try {
                value.asBigDecimal.longValueExact()
            } catch (_: ArithmeticException) {
                null
            } catch (_: NumberFormatException) {
                null
            }
        }
    }

    private companion object {
        const val TIMEOUT_MS = 5000
        const val MAX_COMPRESSED = 16 * 1024 * 1024
        const val MAX_DECOMPRESSED = 64 * 1024 * 1024
    }
}
