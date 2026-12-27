package net.yupol.transmissionremote.app.transport.deluge

import android.annotation.SuppressLint
import net.yupol.transmissionremote.app.server.Server
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

internal fun delugeConnection(server: Server): DelugeMonitor {
    require(server.backend == Server.Backend.DELUGE) { "Profile is not a Deluge server" }
    if (server.isDelugeDirect) {
        require(server.port in 1..65535) { "Deluge daemon port is required" }
        val username = requireNotNull(server.userName) { "Deluge daemon username is required" }
        val password = requireNotNull(server.password) { "Deluge daemon password is required" }
        require(username.isNotBlank()) { "Deluge daemon username is required" }
        require(password.isNotEmpty()) { "Deluge daemon password is required" }
        val factory = if (server.trustSelfSignedSslCert) {
            SSLContext.getInstance("TLS").apply {
                init(null, arrayOf(trustAllCertificates()), SecureRandom())
            }.socketFactory
        } else javax.net.ssl.SSLSocketFactory.getDefault() as javax.net.ssl.SSLSocketFactory
        return DelugeMonitor(DelugeDaemonClient(
            server.host.trim('/', '\\'), server.port,
            username, password, factory, !server.trustSelfSignedSslCert
        ))
    }
    val password = requireNotNull(server.delugeWebPassword) { "Deluge Web password is required" }
    val endpoint = HttpUrl.Builder().apply {
        scheme(if (server.useHttps()) "https" else "http")
        host(server.host.trim('/', '\\'))
        if (server.port > 0) port(server.port)
        val path = server.rpcUrl.trim('/', '\\')
        require(path.isNotBlank()) { "Deluge Web JSON-RPC path is required" }
        addPathSegments(path)
    }.build()
    val proxy = if (server.isAuthenticationEnabled) {
        DelugeWebClient.ProxyCredentials(
            requireNotNull(server.userName) { "Proxy username is required" },
            requireNotNull(server.password) { "Proxy password is required" }
        )
    } else null
    val client = OkHttpClient.Builder().apply {
        if (server.trustSelfSignedSslCert) {
            val trustManager = trustAllCertificates()
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, arrayOf(trustManager), SecureRandom())
            sslSocketFactory(sslContext.socketFactory, trustManager)
            hostnameVerifier { _, _ -> true }
        }
    }.build()
    return DelugeMonitor(DelugeWebClient(endpoint, password, client, proxy))
}

@SuppressLint("CustomX509TrustManager")
private fun trustAllCertificates() = object : X509TrustManager {
    @SuppressLint("TrustAllX509TrustManager")
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}

    @SuppressLint("TrustAllX509TrustManager")
    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}
