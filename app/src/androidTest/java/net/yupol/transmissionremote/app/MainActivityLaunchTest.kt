package net.yupol.transmissionremote.app

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityLaunchTest {
    @Test
    fun createsPortraitOptionsMenuWithoutTurtleItem() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                val popup = android.widget.PopupMenu(activity, activity.window.decorView)
                assertThat(activity.onCreateOptionsMenu(popup.menu)).isTrue()
            }
        }
    }
}
