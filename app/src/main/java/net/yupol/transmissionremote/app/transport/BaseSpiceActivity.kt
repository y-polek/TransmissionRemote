package net.yupol.transmissionremote.app.transport

import android.os.Bundle
import net.yupol.transmissionremote.app.BaseActivity
import net.yupol.transmissionremote.app.TransmissionRemote
import net.yupol.transmissionremote.app.TransmissionRemote.OnActiveServerChangedListener
import net.yupol.transmissionremote.app.server.Server
import net.yupol.transmissionremote.app.transport.okhttp.OkHttpTransportManager
import net.yupol.transmissionremote.app.transport.deluge.DelugeTransportManager

abstract class BaseSpiceActivity : BaseActivity() {

    private var transportManager: TransportManager? = null
    private var started = false
    private val activeServerListener = OnActiveServerChangedListener { newServer: Server? ->
        val previous = transportManager
        val updated = updatedTransportManager(newServer)
        if (previous !== updated) {
            stopSpiceManager(previous)
            transportManager = updated
            if (started) (updated as? SpiceTransportManager)?.start(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val app = application as TransmissionRemote
        app.addOnActiveServerChangedListener(activeServerListener)
        transportManager = updatedTransportManager(app.getActiveServer())
        super.onCreate(savedInstanceState)
    }

    override fun onStart() {
        started = true
        (transportManager as? SpiceTransportManager)?.start(this)
        super.onStart()
    }

    override fun onStop() {
        started = false
        stopSpiceManager(transportManager)
        super.onStop()
    }

    private fun stopSpiceManager(manager: TransportManager?) {
        (manager as? SpiceTransportManager)?.apply {
            if (isStarted) {
                cancelAllRequests()
                shouldStop()
            }
        }
    }

    override fun onDestroy() {
        val app = application as TransmissionRemote
        app.removeOnActiveServerChangedListener(activeServerListener)
        super.onDestroy()
    }

    fun getTransportManager(): TransportManager {
        return checkNotNull(transportManager) { "Transport manager is not initialized yet" }
    }

    private fun updatedTransportManager(server: Server?): TransportManager? {
        val app = TransmissionRemote.instance
        return if (server?.backend == Server.Backend.DELUGE) {
            DelugeTransportManager(server)
        } else if (app.featureManager.useOkHttp()) {
            server?.let { OkHttpTransportManager(server) }
        } else {
            SpiceTransportManager().apply {
                setServer(server)
            }
        }
    }
}
