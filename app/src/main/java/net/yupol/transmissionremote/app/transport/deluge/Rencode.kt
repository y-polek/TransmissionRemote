package net.yupol.transmissionremote.app.transport.deluge

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

internal object Rencode {
    fun encode(value: JsonElement): ByteArray {
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        write(out, value, 0)
        return bytes.toByteArray()
    }

    fun decode(bytes: ByteArray): JsonElement {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val result = read(input, 0)
        if (input.available() != 0) throw IOException("Trailing rencode data")
        return result
    }

    private fun write(out: DataOutputStream, value: JsonElement, depth: Int) {
        if (depth > MAX_DEPTH) throw IOException("Rencode nesting too deep")
        when {
            value.isJsonNull -> out.writeByte(69)
            value.isJsonArray -> {
                val array = value.asJsonArray
                if (array.size() < 64) out.writeByte(192 + array.size()) else out.writeByte(59)
                array.forEach { write(out, it, depth + 1) }
                if (array.size() >= 64) out.writeByte(127)
            }
            value.isJsonObject -> {
                val obj = value.asJsonObject
                if (obj.size() < 25) out.writeByte(102 + obj.size()) else out.writeByte(60)
                obj.entrySet().forEach { (key, item) ->
                    writeString(out, key)
                    write(out, item, depth + 1)
                }
                if (obj.size() >= 25) out.writeByte(127)
            }
            value.isJsonPrimitive -> {
                val primitive = value.asJsonPrimitive
                when {
                    primitive.isString -> writeString(out, primitive.asString)
                    primitive.isBoolean -> out.writeByte(if (primitive.asBoolean) 67 else 68)
                    primitive.isNumber -> {
                        val decimal = primitive.asBigDecimal
                        val integer = try { decimal.longValueExact() } catch (_: ArithmeticException) { null }
                        if (integer != null) {
                            when {
                                integer in 0..43 -> out.writeByte(integer.toInt())
                                integer in -32..-1 -> out.writeByte(69 - integer.toInt())
                                else -> { out.writeByte(65); out.writeLong(integer) }
                            }
                        } else {
                            val number = decimal.toDouble()
                            if (!number.isFinite()) throw IOException("Invalid rencode number")
                            out.writeByte(44)
                            out.writeDouble(number)
                        }
                    }
                    else -> throw IOException("Invalid rencode value")
                }
            }
            else -> throw IOException("Invalid rencode value")
        }
    }

    private fun writeString(out: DataOutputStream, value: String) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        if (bytes.size < 64) out.writeByte(128 + bytes.size) else {
            out.write(bytes.size.toString().toByteArray(StandardCharsets.US_ASCII))
            out.writeByte(58)
        }
        out.write(bytes)
    }

    private fun read(input: DataInputStream, depth: Int, code: Int = input.readUnsignedByte()): JsonElement {
        if (depth > MAX_DEPTH) throw IOException("Rencode nesting too deep")
        return when {
            code < 44 -> JsonPrimitive(code)
            code == 44 -> number(input.readDouble())
            code in 48..57 -> {
                val length = StringBuilder().append((code - 48).toString())
                while (true) {
                    val next = input.readUnsignedByte()
                    if (next == 58) break
                    if (next !in 48..57 || length.length >= 9) throw IOException("Invalid rencode string length")
                    length.append((next - 48).toString())
                }
                readString(input, length.toString().toIntOrNull() ?: throw IOException("Invalid rencode string length"))
            }
            code == 59 -> readArray(input, depth, null)
            code == 60 -> readObject(input, depth, null)
            code == 61 -> {
                val text = StringBuilder()
                while (true) {
                    val next = input.readUnsignedByte()
                    if (next == 127) break
                    if (text.length >= 64 || next !in 45..57) throw IOException("Invalid rencode integer")
                    text.append(next.toChar())
                }
                JsonPrimitive(text.toString().toLongOrNull() ?: throw IOException("Invalid rencode integer"))
            }
            code == 62 -> JsonPrimitive(input.readByte())
            code == 63 -> JsonPrimitive(input.readShort())
            code == 64 -> JsonPrimitive(input.readInt())
            code == 65 -> JsonPrimitive(input.readLong())
            code == 66 -> number(input.readFloat().toDouble())
            code == 67 -> JsonPrimitive(true)
            code == 68 -> JsonPrimitive(false)
            code == 69 -> JsonNull.INSTANCE
            code in 70..101 -> JsonPrimitive(69 - code)
            code in 102..126 -> readObject(input, depth, code - 102)
            code in 128..191 -> readString(input, code - 128)
            code in 192..255 -> readArray(input, depth, code - 192)
            else -> throw IOException("Invalid rencode type")
        }
    }

    private fun readArray(input: DataInputStream, depth: Int, count: Int?): JsonArray {
        val result = JsonArray()
        if (count != null) repeat(count) { result.add(read(input, depth + 1)) }
        else while (true) {
            val code = input.readUnsignedByte()
            if (code == 127) break
            result.add(read(input, depth + 1, code))
        }
        return result
    }

    private fun readObject(input: DataInputStream, depth: Int, count: Int?): JsonObject {
        val result = JsonObject()
        fun entry(code: Int) {
            val key = read(input, depth + 1, code)
            if (!key.isJsonPrimitive || !key.asJsonPrimitive.isString) throw IOException("Invalid rencode dictionary key")
            result.add(key.asString, read(input, depth + 1))
        }
        if (count != null) repeat(count) { entry(input.readUnsignedByte()) }
        else while (true) {
            val code = input.readUnsignedByte()
            if (code == 127) break
            entry(code)
        }
        return result
    }

    private fun readString(input: DataInputStream, length: Int): JsonPrimitive {
        if (length < 0 || length > input.available()) throw IOException("Invalid rencode string length")
        val bytes = ByteArray(length)
        input.readFully(bytes)
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        return JsonPrimitive(decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString())
    }

    private fun number(value: Double): JsonPrimitive {
        if (!value.isFinite()) throw IOException("Invalid rencode number")
        return JsonPrimitive(value)
    }

    private const val MAX_DEPTH = 64
}
