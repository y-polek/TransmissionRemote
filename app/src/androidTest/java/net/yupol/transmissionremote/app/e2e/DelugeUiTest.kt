package net.yupol.transmissionremote.app.e2e

import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import net.yupol.transmissionremote.app.MainActivity
import net.yupol.transmissionremote.app.R
import net.yupol.transmissionremote.app.TransmissionRemote
import net.yupol.transmissionremote.app.e2e.robots.TorrentDetailsRobot.Companion.torrentDetails
import net.yupol.transmissionremote.app.e2e.robots.TorrentListRobot.Companion.torrentList
import net.yupol.transmissionremote.app.filtering.Filters
import net.yupol.transmissionremote.app.server.Server
import net.yupol.transmissionremote.mockserver.MockServer
import net.yupol.transmissionremote.mockserver.model.Torrent
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class DelugeUiTest {
    @Test
    fun filtersViewsDetailsAndSwitchesBetweenBackends() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        val pausedHash = "abcdef0123456789abcdef0123456789abcdef01"
        val web = MockWebServer()
        val transmission = MockServer()
        val resumeCalled = CountDownLatch(1)
        val resumedId = AtomicReference<String>()
        web.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val call = JSONObject(request.body.readUtf8())
                val result = when (call.getString("method")) {
                    "auth.login" -> "true"
                    "web.update_ui" -> """{"connected":true,"torrents":{
                        "$hash":${torrent("Active", "Downloading", false)},
                        "$pausedHash":${torrent("Paused", "Paused", false)}
                    },"stats":{"download_rate":10,"upload_rate":1}}"""
                    "core.get_config" -> """{"download_location":"/downloads"}"""
                    "core.get_free_space" -> "1000000"
                    "core.get_torrent_status" -> """{"files":[{"index":0,"path":"folder/a","size":100}],
                        "file_progress":[0.5],"file_priorities":[4],"download_location":"/downloads",
                        "private":false,"creator":"","comment":"","num_pieces":1,"piece_length":100,
                        "total_done":50,"total_wanted":100,"total_remaining":50,"all_time_download":50,
                        "total_uploaded":5,"time_added":100,"active_time":30,"seeding_time":0,"peers":[],
                        "trackers":[],"max_download_speed":-1,"max_upload_speed":-1,"stop_at_ratio":false,
                        "stop_ratio":2.0}"""
                    "core.get_magnet_uri" -> "\"magnet:?xt=urn:btih:$hash\""
                    "core.resume_torrent" -> {
                        resumedId.set(call.getJSONArray("params").getJSONArray(0).getString(0))
                        resumeCalled.countDown()
                        "null"
                    }
                    else -> return MockResponse().setResponseCode(500)
                }
                return MockResponse().setBody("""{"id":${call.getLong("id")},"error":null,"result":$result}""")
            }
        }
        web.start()
        transmission.start()
        transmission.addTorrent(name = "Transmission item", size = Torrent.Size(totalSize = 100))
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TransmissionRemote
        val deluge = Server("Deluge", web.hostName, web.port).apply {
            backend = Server.Backend.DELUGE
            rpcUrl = "json"
            delugeWebPassword = "test-password"
        }
        val other = Server("Transmission", transmission.hostName, transmission.port)
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                app.addServer(deluge)
                app.addServer(other)
                app.setActiveServer(deluge)
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                torrentList { assertTorrentCount(2) }
                scenario.onActivity { app.setActiveFilter(Filters.PAUSED) }
                torrentList { assertTorrentCount(1) }
                onView(withId(R.id.pause_resume_button)).perform(click())
                assertThat(resumeCalled.await(10, TimeUnit.SECONDS)).isTrue()
                assertThat(resumedId.get()).isEqualTo(pausedHash)
                scenario.onActivity { app.setActiveFilter(Filters.ALL) }
                torrentList { assertTorrentCount(2); clickTorrentAtPosition(0) }
                torrentDetails {
                    assertInfoPageOpen()
                    scrollToFilesPage()
                    scrollToTrackersPage()
                    scrollToPeersPage()
                    scrollToOptionsPage()
                    exit()
                }
                scenario.onActivity { it.onServerSelected(other) }
                torrentList { assertTorrentCount(1) }
                onView(withText("Transmission item")).check(matches(isDisplayed()))
                scenario.onActivity { it.onServerSelected(deluge) }
                torrentList { assertTorrentCount(2) }
                onView(withText("Active")).check(matches(isDisplayed()))
            }
        } finally {
            web.shutdown()
            transmission.shutdown()
        }
    }

    private fun torrent(name: String, state: String, finished: Boolean) =
        """{"name":"$name","state":"$state","progress":50,"total_size":100,"total_wanted":100,
            "total_remaining":50,"download_payload_rate":10,"upload_payload_rate":1,"total_uploaded":5,
            "ratio":0.1,"eta":5,"time_added":100,"completed_time":0,"queue":0,"message":"OK",
            "is_finished":$finished}"""
}
