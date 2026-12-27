package com.privatevault.app.security

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.UiAutomation
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.privatevault.app.MainActivity
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Reads Nuvori's screen the way another app with accessibility access does, once as an accessibility tool (as TalkBack
 * is) and once as any other app. Only the tool may see what is on it. Android 14+.
 */
class ScreenPrivacyUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Before fun needsAndroid14() = assumeTrue(Build.VERSION.SDK_INT >= 34)

    /** The other tests read the screen as a tool, which is the default. */
    @After fun readAsAToolAgain() { instrumentation.uiAutomation }

    /** 4 is UiAutomation.FLAG_NOT_ACCESSIBILITY_TOOL, which the public SDK leaves out. */
    @SuppressLint("WrongConstant")
    private fun reader(tool: Boolean): UiAutomation =
        if (tool) instrumentation.uiAutomation else instrumentation.getUiAutomation(4)

    private fun nuvoriWindow(reader: UiAutomation): AccessibilityNodeInfo? =
        reader.rootInActiveWindow?.takeIf { it.packageName?.toString() == instrumentation.targetContext.packageName }

    private fun showsText(node: AccessibilityNodeInfo): Boolean =
        !node.text.isNullOrEmpty() || !node.contentDescription.isNullOrEmpty() ||
            (0 until node.childCount).any { index -> node.getChild(index)?.let(::showsText) == true }

    private fun waitFor(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) { if (condition()) return true; SystemClock.sleep(100) }
        return false
    }

    private fun onlyAToolReads(window: String) {
        assertTrue("$window: an accessibility tool reads it",
            waitFor(15_000) { nuvoriWindow(reader(tool = true))?.let(::showsText) == true })
        val other = reader(tool = false)
        assertTrue("$window: another app finds the window", waitFor(15_000) { nuvoriWindow(other) != null })
        assertFalse("$window: another app reads nothing in it",
            waitFor(2_000) { nuvoriWindow(other)?.let(::showsText) == true })
    }

    @Test fun onlyAccessibilityToolsReadNuvori() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            onlyAToolReads("screen")
            var dialog: AlertDialog? = null
            scenario.onActivity { dialog = AlertDialog.Builder(it).setMessage("Example text").show() }
            onlyAToolReads("dialog")
            scenario.onActivity {
                val message = requireNotNull(dialog).findViewById<View>(android.R.id.message)
                assertTrue(message.isAccessibilityDataSensitive)
                requireNotNull(dialog).dismiss()
            }
        }
    }
}
