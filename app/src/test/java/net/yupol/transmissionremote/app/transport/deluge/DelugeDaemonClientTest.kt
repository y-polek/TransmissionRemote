package net.yupol.transmissionremote.app.transport.deluge

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertThrows
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

class DelugeDaemonClientTest {
    @Test
    fun rencodeMatchesProtocolVectorsAndRejectsMalformedData() {
        val value = JsonParser.parseString("""[1,-10,"foobar",true,null,{"a":1},1234.5]""")
        val encoded = Rencode.encode(value)
        assertThat(encoded.take(12).map { it.toInt() and 255 })
            .containsExactly(199, 1, 79, 134, 102, 111, 111, 98, 97, 114, 67, 69).inOrder()
        assertThat(Rencode.decode(encoded)).isEqualTo(value)
        assertThat(Rencode.decode(byteArrayOf(0xc3.toByte(), 1, 0, 0x85.toByte(), 50, 46, 50, 46, 48))
            .toString()).isEqualTo("""[1,0,"2.2.0"]""")
        assertThrows(IOException::class.java) { Rencode.decode(byteArrayOf(0x84.toByte(), 65)) }
        assertThrows(IOException::class.java) { Rencode.decode(byteArrayOf(1, 2)) }
        val extended = JsonParser.parseString("""{"name":"${"é".repeat(80)}","size":9223372036854775807,"items":[${(1..70).joinToString(",")}]}""")
        assertThat(Rencode.decode(Rencode.encode(extended))).isEqualTo(extended)
    }

    @Test
    fun authenticatesAndSendsDaemonRpcUsingVersionedFrames() {
        val streams = listOf(
            responses("""[1,0,"2.2.0"]"""),
            responses("""[1,0,"2.2.0"]""", """[1,1,10]""", """[1,2,{"result":42}]""")
        )
        val captured = mutableListOf<ByteArrayOutputStream>()
        ServerSocket(0).use { server ->
            val factory = fakeFactory(streams, captured)
            val client = DelugeDaemonClient("127.0.0.1", server.localPort, "user", "secret", factory, false)
            val result = client.call("core.example", JsonArray().apply { add("argument") })
            assertThat(result.asJsonObject.get("result").asInt).isEqualTo(42)
        }
        val probe = requests(captured[0].toByteArray())
        val calls = requests(captured[1].toByteArray())
        assertThat(probe.single()[1].asString).isEqualTo("daemon.info")
        assertThat(calls.map { it[1].asString }).containsExactly("daemon.info", "daemon.login", "core.example").inOrder()
        assertThat(calls[1][2].toString()).isEqualTo("""["user","secret"]""")
        assertThat(calls[1][3].asJsonObject.get("client_version").asString).isEqualTo("2.2.0")
        assertThat(calls[2][2].toString()).isEqualTo("""["argument"]""")
    }

    @Test
    fun authenticationFailureDoesNotSendRequestedOperation() {
        val streams = listOf(
            responses("""[1,0,"2.2.0"]"""),
            responses("""[1,0,"2.2.0"]""", """[2,1,"BadLoginError",[],{},""]""")
        )
        val captured = mutableListOf<ByteArrayOutputStream>()
        ServerSocket(0).use { server ->
            val client = DelugeDaemonClient("127.0.0.1", server.localPort, "user", "wrong", fakeFactory(streams, captured), false)
            assertThrows(IOException::class.java) { client.call("core.example", JsonArray()) }
        }
        assertThat(requests(captured[1].toByteArray()).map { it[1].asString })
            .containsExactly("daemon.info", "daemon.login").inOrder()
    }

    @Test
    fun supportsEarlierDeluge2Frame() {
        val streams = listOf(
            responses(68, """[1,0,"2.0.0"]"""),
            responses(68, """[1,0,"2.0.0"]"""),
            responses(68, """[1,0,"2.0.0"]""", """[1,1,10]""", """[1,2,true]""")
        )
        val captured = mutableListOf<ByteArrayOutputStream>()
        ServerSocket(0).use { server ->
            val client = DelugeDaemonClient("127.0.0.1", server.localPort, "user", "secret", fakeFactory(streams, captured), false)
            assertThat(client.call("core.example", JsonArray()).asBoolean).isTrue()
        }
        assertThat(requests(captured[0].toByteArray(), 1).single()[1].asString).isEqualTo("daemon.info")
        assertThat(requests(captured[1].toByteArray(), 68).single()[1].asString).isEqualTo("daemon.info")
        assertThat(requests(captured[2].toByteArray(), 68).last()[1].asString).isEqualTo("core.example")
    }

    @Test
    fun rejectsMismatchedResponseId() {
        val connection = DelugeDaemonClient.Connection(
            ByteArrayInputStream(responses("""[1,7,true]""")), ByteArrayOutputStream(), 1
        )
        assertThrows(IOException::class.java) { connection.request("core.example", JsonArray(), JsonObject()) }
    }

    private fun fakeFactory(inputs: List<ByteArray>, captured: MutableList<ByteArrayOutputStream>): SSLSocketFactory {
        val factory = Mockito.mock(SSLSocketFactory::class.java)
        var index = 0
        Mockito.`when`(factory.createSocket(any(Socket::class.java), anyString(), anyInt(), anyBoolean()))
            .thenAnswer { invocation ->
                val plain = invocation.getArgument<Socket>(0)
                val socket = Mockito.mock(SSLSocket::class.java)
                val output = ByteArrayOutputStream()
                captured.add(output)
                Mockito.`when`(socket.inputStream).thenReturn(ByteArrayInputStream(inputs[index++]))
                Mockito.`when`(socket.outputStream).thenReturn(output)
                Mockito.doAnswer { plain.close(); null }.`when`(socket).close()
                socket
            }
        return factory
    }

    private fun responses(vararg json: String): ByteArray {
        return responses(1, *json)
    }

    private fun responses(protocol: Int, vararg json: String): ByteArray {
        val output = ByteArrayOutputStream()
        val frame = DataOutputStream(output)
        json.forEach {
            val compressed = ByteArrayOutputStream()
            DeflaterOutputStream(compressed).use { z -> z.write(Rencode.encode(JsonParser.parseString(it))) }
            frame.writeByte(protocol)
            frame.writeInt(compressed.size())
            compressed.writeTo(frame)
        }
        return output.toByteArray()
    }

    private fun requests(bytes: ByteArray, protocol: Int = 1): List<JsonArray> {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val result = mutableListOf<JsonArray>()
        while (input.available() > 0) {
            assertThat(input.readUnsignedByte()).isEqualTo(protocol)
            val payload = ByteArray(input.readInt())
            input.readFully(payload)
            val data = InflaterInputStream(ByteArrayInputStream(payload)).readBytes()
            result.add(Rencode.decode(data).asJsonArray[0].asJsonArray)
        }
        return result
    }
}
