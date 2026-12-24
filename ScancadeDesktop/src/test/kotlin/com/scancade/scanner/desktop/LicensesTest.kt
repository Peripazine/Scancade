package com.scancade.scanner.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.runComposeUiTest
import com.scancade.scanner.desktop.ui.LicensesScreen
import com.scancade.scanner.desktop.ui.ScancadeApp
import com.scancade.scanner.licenses.Licenses
import com.scancade.scanner.ui.theme.ScancadeTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The Licenses page has to name everything that is in the app, and hold every text it promises. */
@OptIn(ExperimentalTestApi::class)
class LicensesTest {

    private val all = LicenseFiles.all()

    /** Gradle's task listLibraries writes down what the app contains. */
    @Test
    fun everyLibraryInTheAppIsListed() {
        val inTheApp = File(System.getProperty("scancade.libraries")!!).readLines().toSortedSet()
        assertTrue(inTheApp.size > 20, "the list of libraries is empty")
        val listed = all.flatMap { it.libraries }
        assertEquals(emptyList(), listed.groupBy { it }.filterValues { it.size > 1 }.keys.toList(), "listed twice")
        val missing = inTheApp - listed.toSet()
        val gone = listed.toSet() - inTheApp
        assertTrue(
            missing.isEmpty() && gone.isEmpty(),
            "src/main/resources/licenses/licenses.txt doesn't fit the libraries in the app. Look up the license of each one in its POM.\n" +
                "In the app, but not listed:\n${missing.joinToString("\n") { "- $it" }}\nListed, but not in the app:\n${gone.joinToString("\n") { "- $it" }}",
        )
    }

    @Test
    fun everyEntryIsCompleteAndEveryTextIsInTheApp() {
        for (one in all) {
            assertTrue(listOf(one.by, one.license, one.about).none(String::isBlank), "${one.name} says by whom, under which license and what it is")
            assertTrue(one.texts.isNotEmpty() || one.web != null, "${one.name} has a text, or a page that has it")
            for (text in one.texts) assertTrue(Licenses.paragraphs(assertNotNull(LicenseFiles.read(text.file), "${text.file} is missing")).isNotEmpty(), "${text.file} is empty")
        }
        val shown = all.flatMap { it.texts }.map { it.file }
        val kept = File("src/main/resources/licenses").list()!!.map { "licenses/$it" }
        assertEquals(listOf("licenses/licenses.txt"), kept.filter { it !in shown }, "texts that nobody can open")
    }

    @Test
    fun scancadesOwnLicenseIsTheOneInTheProject() {
        assertEquals("Scancade", all.first().name)
        val text = LicenseFiles.read(all.first().texts.single().file)!!.replace("\r\n", "\n")
        assertEquals(File("../LICENSE").readText().replace("\r\n", "\n"), text)
        assertTrue(text.startsWith("MIT License\n\nCopyright (c) 2026 Peripazine"), text)
    }

    /** They are read from the Java that runs this, as the app reads them from the one it brings. */
    @Test
    fun javasOwnTextsAreThere() {
        val texts = all.single { it.name == "Java" }.texts
        assertEquals("GNU General Public License 2 with the Classpath Exception", texts.first().title)
        val gpl = LicenseFiles.read(texts.first().file)!!
        assertTrue("GNU General Public License" in gpl && "\"CLASSPATH\" EXCEPTION TO THE GPL" in gpl.uppercase(), "both the license and its exception")
        for (part in listOf("zlib", "FreeType", "Unicode", "Xerces")) assertTrue(texts.any { part in it.title }, "$part is in ${texts.map { it.title }}")
        assertEquals(texts.size, texts.map { it.file }.toSet().size)
    }

    @Test
    fun aJavaWithoutItsTextsIsNoCrash() {
        val empty = Files.createTempDirectory("scancade-no-legal").toFile()
        try {
            assertEquals(emptyList(), LicenseFiles.java(empty))
            assertEquals(emptyList(), LicenseFiles.java(File(empty, "missing")))
        } finally {
            empty.deleteRecursively()
        }
        assertEquals(null, LicenseFiles.read("licenses/missing.txt"))
        assertEquals(null, LicenseFiles.read("java:java.base/missing.md"))
    }

    @Test
    fun everyWordStaysWhenLinesAreJoined() {
        fun words(text: String) = text.split(Regex("\\s+")).filter { word -> word.any(Char::isLetterOrDigit) && word !in setOf("<pre>", "</pre>") }
        for (file in all.flatMap { it.texts }.map { it.file }.distinct()) {
            val whole = LicenseFiles.read(file)!!
            assertEquals(words(whole), words(Licenses.paragraphs(whole).joinToString("\n")), file)
        }
    }

    private fun ComposeUiTest.find(text: String) {
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))
        onNode(hasText(text, substring = true)).assertIsDisplayed()
    }

    private fun ComposeUiTest.waitFor(text: String) =
        waitUntil("\"$text\" is shown", 20_000) { onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun opensFromTheSettings() = runComposeUiTest {
        val home = Files.createTempDirectory("scancade-licenses")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val model = ReceiverModel(SettingsStore(home.resolve("settings.properties")), HistoryStore(home.resolve("history.json")), scope, loopbackOnly = true)
        val opened = ArrayList<String>()
        try {
            setContent { ScancadeApp(model, null, openWeb = { address, _ -> opened += address }) }
            onNodeWithContentDescription("Settings").performClick()
            onNodeWithText("Show the licenses").performScrollTo().performClick()

            onNodeWithText("Scancade").performClick()
            waitFor("Copyright (c) 2026 Peripazine")
            onNodeWithText("Open its web page").performClick()
            assertEquals(listOf("https://github.com/Peripazine/Scancade"), opened)
            onNodeWithContentDescription("Back").performClick()

            find("ZXing")
            onNode(hasText("ZXing") and hasClickAction()).performClick()
            waitFor("TERMS AND CONDITIONS")
            onNodeWithText("Show its library").performClick()
            onNodeWithText("com.google.zxing : core  3.5.3").assertExists()
            onNodeWithContentDescription("Back").performClick()

            find("Skiko and Skia")
            onNode(hasText("Skiko and Skia") and hasClickAction()).performClick()
            find("libpng")
            onNode(hasText("libpng") and hasClickAction()).performClick()
            waitFor("PNG Reference Library License version 2")
            // Back, step by step, to where Settings were left.
            onNodeWithContentDescription("Back").performClick()
            onNode(hasText("libpng") and hasClickAction()).assertIsDisplayed()
            onNodeWithContentDescription("Back").performClick()
            onNode(hasText("Skiko and Skia") and hasClickAction()).assertIsDisplayed()
            onNodeWithContentDescription("Back").performClick()
            onNodeWithText("Show the licenses").assertIsDisplayed()

            onNodeWithText("Support on Ko-fi").performScrollTo().performClick()
            assertEquals("https://ko-fi.com/peripazine", opened.last())
        } finally {
            scope.cancel()
            home.toFile().deleteRecursively()
        }
    }

    /** Pictures of the page in the usual window and in the smallest one: build/screens/50-*.png. */
    @Test
    fun drawsThePage() {
        fun draw(name: String, width: Int, height: Int, density: Float, content: @Composable () -> Unit) =
            ScreenRender.save(ScreenRender.render(density, width, height, settled = { false }, settleMs = 800) { ScancadeTheme(content) }, name)
        for ((size, width, height) in listOf(Triple("usual", ScreenRender.WIDTH_DP, ScreenRender.HEIGHT_DP), Triple("smallest", 886, 602))) {
            for (density in listOf(1f, 1.5f)) {
                val name = "$size@${(density * 100).toInt()}"
                draw("50-licenses-$name", width, height, density) { LicensesScreen({}, {}) }
                for (entry in listOf("Scancade", "Java", "Skiko and Skia", "JNA (Java Native Access)")) {
                    draw("50-licenses-${entry.substringBefore(' ').lowercase()}-$name", width, height, density) { LicensesScreen({}, {}, startAt = entry) }
                }
            }
        }
    }
}
