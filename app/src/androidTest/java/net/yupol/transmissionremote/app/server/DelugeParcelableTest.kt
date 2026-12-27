package net.yupol.transmissionremote.app.server

import android.os.Parcel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import net.yupol.transmissionremote.app.model.json.Torrent
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DelugeParcelableTest {
    @Test
    fun serverRetainsBackendAndIndependentCredentials() {
        val server = Server("Deluge", "example.test", 8112, "proxy-user", "proxy-pass").apply {
            backend = Server.Backend.DELUGE
            rpcUrl = "deluge/json"
            delugeWebPassword = "web-pass"
        }
        val parcel = Parcel.obtain()
        try {
            server.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            val restored = Server.CREATOR.createFromParcel(parcel)
            assertThat(restored.backend).isEqualTo(Server.Backend.DELUGE)
            assertThat(restored.rpcUrl).isEqualTo("deluge/json")
            assertThat(restored.password).isEqualTo("proxy-pass")
            assertThat(restored.delugeWebPassword).isEqualTo("web-pass")
        } finally {
            parcel.recycle()
        }
    }

    @Test
    fun torrentRetainsFullDelugeId() {
        val id = "0123456789abcdef0123456789abcdef01234567"
        val torrent = Torrent.Builder().backendId(id).name("example").build()
        val parcel = Parcel.obtain()
        try {
            torrent.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            val restored = Torrent.CREATOR.createFromParcel(parcel)
            assertThat(restored.stableId).isEqualTo(id)
            assertThat(restored.name).isEqualTo("example")
        } finally {
            parcel.recycle()
        }
    }
}
