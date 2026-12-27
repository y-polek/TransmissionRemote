package net.yupol.transmissionremote.app.server

import android.app.Activity
import android.graphics.Rect
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.widget.EditText
import android.widget.Spinner
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.google.android.material.textfield.TextInputLayout
import net.yupol.transmissionremote.app.R
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DelugeProfileTest {
    @Test
    fun passwordVisibilityAndFormButtonsWorkForBothBackends() {
        ActivityScenario.launch(AddServerActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val cancel = activity.findViewById<View>(R.id.cancel_button)
                val ok = activity.findViewById<View>(R.id.ok_button)
                val cancelBounds = Rect()
                val okBounds = Rect()
                assertThat(cancel.getGlobalVisibleRect(cancelBounds)).isTrue()
                assertThat(ok.getGlobalVisibleRect(okBounds)).isTrue()
                assertThat(Rect.intersects(cancelBounds, okBounds)).isFalse()

                val proxyLayout = activity.findViewById<TextInputLayout>(R.id.password_layout)
                assertThat(proxyLayout.isEnabled).isFalse()
                activity.findViewById<View>(R.id.aunthentication_checkbox).performClick()
                assertThat(proxyLayout.isEnabled).isTrue()
                assertPasswordToggle(proxyLayout, activity.findViewById(R.id.password_edit_text))
                activity.findViewById<Spinner>(R.id.backend_spinner).setSelection(1)
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                val webLayout = activity.findViewById<TextInputLayout>(R.id.deluge_password_layout)
                assertThat(webLayout.visibility).isEqualTo(View.VISIBLE)
                assertPasswordToggle(webLayout, activity.findViewById(R.id.deluge_password_edit_text))
                activity.findViewById<View>(R.id.aunthentication_checkbox).performClick()
                assertThat(activity.findViewById<TextInputLayout>(R.id.password_layout).isEnabled).isFalse()
            }
        }
    }

    private fun assertPasswordToggle(layout: TextInputLayout, field: EditText) {
        field.setText("test-password")
        field.setSelection(4)
        assertThat(field.transformationMethod).isInstanceOf(PasswordTransformationMethod::class.java)
        val toggle = layout.findViewById<View>(com.google.android.material.R.id.text_input_end_icon)
        assertThat(toggle.isEnabled).isTrue()
        toggle.performClick()
        assertThat(field.transformationMethod).isNotInstanceOf(PasswordTransformationMethod::class.java)
        assertThat(field.text.toString()).isEqualTo("test-password")
        assertThat(field.selectionStart).isEqualTo(4)
        toggle.performClick()
        assertThat(field.transformationMethod).isInstanceOf(PasswordTransformationMethod::class.java)
        assertThat(field.text.toString()).isEqualTo("test-password")
    }

    @Test
    fun createsGenericDelugeProfileAndPreservesValuesAfterRecreation() {
        ActivityScenario.launchActivityForResult(AddServerActivity::class.java).use { scenario ->
            scenario.onActivity { it.findViewById<Spinner>(R.id.backend_spinner).setSelection(1) }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                assertThat(activity.findViewById<EditText>(R.id.port_edit_text).text.toString()).isEqualTo("8112")
                assertThat(activity.findViewById<EditText>(R.id.rpc_url_edit_text).text.toString()).isEqualTo("json")
                activity.findViewById<EditText>(R.id.server_name_edit_text).setText("Home")
                activity.findViewById<EditText>(R.id.host_edit_text).setText("example.test")
                activity.findViewById<EditText>(R.id.port_edit_text).setText("8123")
                activity.findViewById<EditText>(R.id.rpc_url_edit_text).setText("deluge/json")
                activity.findViewById<EditText>(R.id.deluge_password_edit_text).setText("web-password")
            }
            scenario.recreate()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                activity.findViewById<android.view.View>(R.id.ok_button).performClick()
            }
            val result = scenario.result
            assertThat(result.resultCode).isEqualTo(Activity.RESULT_OK)
            val data = result.resultData!!
            data.setExtrasClassLoader(Server::class.java.classLoader)
            val server = data.getParcelableExtra<Server>(AddServerActivity.EXTRA_SEVER)!!
            assertThat(server.backend).isEqualTo(Server.Backend.DELUGE)
            assertThat(server.host).isEqualTo("example.test")
            assertThat(server.port).isEqualTo(8123)
            assertThat(server.rpcUrl).isEqualTo("deluge/json")
            assertThat(server.delugeWebPassword).isEqualTo("web-password")
        }

        @Test
        fun createsDirectDaemonProfileWithDaemonCredentials() {
            ActivityScenario.launchActivityForResult(AddServerActivity::class.java).use { scenario ->
                scenario.onActivity { it.findViewById<Spinner>(R.id.backend_spinner).setSelection(2) }
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.onActivity { activity ->
                    assertThat(activity.findViewById<EditText>(R.id.port_edit_text).text.toString()).isEqualTo("58846")
                    assertThat(activity.findViewById<View>(R.id.rpc_url_layout).visibility).isEqualTo(View.GONE)
                    assertThat(activity.findViewById<View>(R.id.deluge_password_layout).visibility).isEqualTo(View.GONE)
                    activity.findViewById<EditText>(R.id.server_name_edit_text).setText("Daemon")
                    activity.findViewById<EditText>(R.id.host_edit_text).setText("example.test")
                    activity.findViewById<EditText>(R.id.user_name_edit_text).setText("daemon-user")
                    activity.findViewById<EditText>(R.id.password_edit_text).setText(" password ")
                }
                scenario.recreate()
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.onActivity { it.findViewById<View>(R.id.ok_button).performClick() }
                val result = scenario.result
                assertThat(result.resultCode).isEqualTo(Activity.RESULT_OK)
                result.resultData!!.setExtrasClassLoader(Server::class.java.classLoader)
                val server = result.resultData!!.getParcelableExtra<Server>(AddServerActivity.EXTRA_SEVER)!!
                assertThat(server.backend).isEqualTo(Server.Backend.DELUGE)
                assertThat(server.isDelugeDirect).isTrue()
                assertThat(server.isAuthenticationEnabled).isTrue()
                assertThat(server.userName).isEqualTo("daemon-user")
                assertThat(server.password).isEqualTo(" password ")
                assertThat(Server.fromJson(server.toJson()).isDelugeDirect).isTrue()
            }
        }
    }
}
