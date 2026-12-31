package com.privatevault.app.security

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Apps with accessibility access can't read Nuvori's windows on Android 14+ because the app theme says so
 * (accessibilityDataSensitive in styles.xml). A new activity with another theme, or a new Autofill menu layout, would
 * leave that protection without anyone noticing. These tests catch it.
 */
class ScreenPrivacyTest {
    private val attribute = "android:accessibilityDataSensitive"

    private fun parse(path: String): Element {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }
            .flatMap { sequenceOf(File(it, "src/main/$path"), File(it, "app/src/main/$path")) }.first { it.exists() }
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
    }

    private fun Element.all(tag: String): List<Element> =
        getElementsByTagName(tag).let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }

    /** The app's styles by name, each with its value for [attribute], its own or its parent's. */
    private fun protectedStyles(): Set<String> {
        val styles = parse("res/values/styles.xml").all("style").associateBy { it.getAttribute("name") }
        fun value(name: String): String? {
            val style = styles[name] ?: return null
            return style.all("item").firstOrNull { it.getAttribute("name") == attribute }?.textContent?.trim()
                ?: value(style.getAttribute("parent").ifEmpty { name.substringBeforeLast('.', "") })
        }
        return styles.keys.filter { value(it) == "yes" }.toSet()
    }

    @Test fun everyScreenUsesAProtectedTheme() {
        val application = parse("AndroidManifest.xml").all("application").single()
        val activities = application.all("activity")
        assertTrue(activities.size >= 2)
        val protected = protectedStyles()
        val open = activities.filter { activity ->
            val theme = activity.getAttribute("android:theme").ifEmpty { application.getAttribute("android:theme") }
            // An activity without a window has nothing to read.
            theme != "@android:style/Theme.NoDisplay" && theme.removePrefix("@style/") !in protected
        }.map { it.getAttribute("android:name") }
        assertEquals("activities that other apps could read", emptyList<String>(), open)
    }

    @Test fun autofillMenuRowsAreProtected() {
        // Android draws these outside Nuvori's windows, so each layout says it itself.
        for (layout in listOf("autofill_suggestion", "autofill_sign_in_reminder"))
            assertEquals(layout, "yes", parse("res/layout/$layout.xml").getAttribute(attribute))
    }
}
