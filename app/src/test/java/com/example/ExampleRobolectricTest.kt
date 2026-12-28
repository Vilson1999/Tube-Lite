package com.example

import android.content.Context
import android.graphics.Color
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.example.adblock.YouTubeAdBlocker
import com.example.data.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun `variant label, package name, and launcher icon background match configuration`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val expectedBg = if (BuildConfig.IS_W_BASE) Color.WHITE else Color.BLACK
    val expectedPkg = if (BuildConfig.IS_W_BASE) "com.sontube.vilson" else "com.sontubelite.vilson"
    assertEquals(expectedPkg, BuildConfig.APPLICATION_ID)
    assertEquals(expectedBg, ContextCompat.getColor(context, R.color.launcher_icon_bg))
    assertEquals("SonTube", context.getString(R.string.launcher_app_name))
  }

  @Test
  fun `MainActivity launches and cycles through full lifecycle cleanly`() {
    val controller = Robolectric.buildActivity(MainActivity::class.java)
    controller.create().start().resume()
    val activity = controller.get()
    assertTrue("Activity should not be finishing after launch", !activity.isFinishing)
    controller.pause().stop().destroy()
  }

  @Test
  fun `ad blocker script replaces hexadecimal PREF f6 theme flags`() {
    val script = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(), effectiveDarkTheme = true)
    assertTrue("Expected hex f6 regex in setPrefDark", script.contains("/f6=[0-9a-fA-F]+/"))
  }
}
