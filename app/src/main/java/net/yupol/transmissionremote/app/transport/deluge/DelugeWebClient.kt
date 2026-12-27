package net.yupol.transmissionremote.app.transport.deluge

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.logging.HttpLoggingInterceptor
import java.io.IOException

/**
 * A single profile's Deluge Web session. Calls are serialized so that concurrent requests
 * cannot race while establishing or refreshing the session.
 */
internal class DelugeWebClient(
    private val endpoint: HttpUrl,
    private val password: String,
    client: OkHttpClient,
    private val proxyCredentials: ProxyCredentials? = null
) : DelugeRpcClient {
    override val direct = false
    private val cookies = SessionCookies()
    private val httpClient = client.newBuilder()
        .cookieJar(cookies)
        .followRedirects(false)
        .followSslRedirects(false)
        .apply {
            interceptors().removeAll { it is HttpLoggingInterceptor }
            networkInterceptors().removeAll { it is HttpLoggingInterceptor }
        }
        .build()
    private var authenticated = false
    private var nextId = 0L

    @Synchronized
    @Throws(IOException::class)
    override fun call(method: String, params: JsonArray): JsonElement {
        if (!authenticated) login()
        try {
            return execute(method, params)
        } catch (e: RpcException) {
            if (e.code != NOT_AUTHENTICATED) throw e
        }
        authenticated = false
        cookies.clear()
        login()
        return execute(method, params)
    }

    private fun login() {
        val params = JsonArray().apply { add(password) }
        val result = execute("auth.login", params)
        if (!result.isJsonPrimitive || !result.asJsonPrimitive.isBoolean || !result.asBoolean) {
            cookies.clear()
            throw IOException("Deluge Web authentication failed")
        }
        authenticated = true
    }

    private fun execute(method: String, params: JsonArray): JsonElement {
        val id = ++nextId
        val body = JsonObject().apply {
            addProperty("method", method)
            add("params", params)
            addProperty("id", id)
        }
        val request = Request.Builder()
            .url(endpoint)
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .apply {
                proxyCredentials?.let {
                    header("Authorization", Credentials.basic(it.username, it.password))
                }
            }.build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Deluge Web HTTP error ${response.code}")
            }
            val text = response.body?.string() ?: throw IOException("Empty Deluge Web response")
            val json = try {
                JsonParser.parseString(text)
            } catch (e: com.google.gson.JsonParseException) {
                throw IOException("Invalid Deluge Web response", e)
            }
            if (!json.isJsonObject) throw IOException("Invalid Deluge Web response")
            val obj = json.asJsonObject
            val responseId = obj.get("id")
            if (responseId == null || !responseId.isJsonPrimitive ||
                !responseId.asJsonPrimitive.isNumber || responseId.toString() != id.toString()
            ) {
                throw IOException("Mismatched Deluge Web response ID")
            }
            val error = obj.get("error")
            if (error == null) throw IOException("Invalid Deluge Web response")
            if (!error.isJsonNull) {
                if (!error.isJsonObject || !error.asJsonObject.has("code")) {
                    throw IOException("Invalid Deluge Web error")
                }
                val value = error.asJsonObject.get("code")
                if (!value.isJsonPrimitive || !value.asJsonPrimitive.isNumber) {
                    throw IOException("Invalid Deluge Web error code")
                }
                val code = value.toString().toIntOrNull()
                    ?: throw IOException("Invalid Deluge Web error code")
                throw RpcException(code)
            }
            return obj.get("result") ?: throw IOException("Missing Deluge Web result")
        }
    }

    private class SessionCookies : CookieJar {
        private val cookies = mutableListOf<Cookie>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            for (cookie in cookies) {
                this.cookies.removeAll {
                    it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path
                }
                if (cookie.expiresAt > System.currentTimeMillis()) this.cookies.add(cookie)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            cookies.removeAll { it.expiresAt <= now }
            return cookies.filter { it.matches(url) }
        }

        fun clear() = cookies.clear()
    }

    internal class RpcException(val code: Int) : IOException("Deluge Web RPC error $code")

    internal class ProxyCredentials(val username: String, val password: String)

    private companion object {
        const val NOT_AUTHENTICATED = 1
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
