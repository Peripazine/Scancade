package com.scancade.scanner.licenses

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.TestApp
import com.scancade.scanner.ui.licenses.licenses
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException

/** The Licenses page has to name everything that is in the app, and hold every text it promises. */
@RunWith(AndroidJUnit4::class)
class LicensesTest {

    private val app: TestApp = ApplicationProvider.getApplicationContext()
    private val all = licenses(app)

    private fun read(file: String) = try {
        app.assets.open(file).bufferedReader().use { it.readText() }
    } catch (e: FileNotFoundException) {
        throw AssertionError("$file is named in licenses.txt, but isn't in the app", e)
    }

    /** Gradle's task listLibraries writes down what the released app contains. */
    @Test
    fun everyLibraryInTheAppIsListed() {
        val inTheApp = File(System.getProperty("scancade.libraries")!!).readLines().toSortedSet()
        assertTrue("the list of libraries is empty", inTheApp.size > 50)
        val listed = all.flatMap { it.libraries }
        assertEquals("listed twice", emptyList<String>(), listed.groupBy { it }.filterValues { it.size > 1 }.keys.toList())
        val missing = inTheApp - listed.toSet()
        val gone = listed.toSet() - inTheApp
        assertTrue(
            "src/main/assets/licenses/licenses.txt doesn't fit the libraries in the app. Look up the license of each one in its POM.\n" +
                "In the app, but not listed:\n${missing.joinToString("\n") { "- $it" }}\nListed, but not in the app:\n${gone.joinToString("\n") { "- $it" }}",
            missing.isEmpty() && gone.isEmpty(),
        )
    }

    @Test
    fun everyEntryIsCompleteAndEveryTextIsInTheApp() {
        for (one in all) {
            assertTrue("${one.name} says by whom, under which license and what it is", listOf(one.by, one.license, one.about).none(String::isBlank))
            assertTrue("${one.name} has a text, or a page that has it", one.texts.isNotEmpty() || one.web != null)
            for (text in one.texts) assertTrue("${text.file} is empty", Licenses.paragraphs(read(text.file)).isNotEmpty())
        }
        val shown = all.flatMap { it.texts }.map { it.file }.toSet()
        val kept = File("src/main/assets/licenses").list()!!.map { "licenses/$it" } + app.assets.list("licenses/google")!!.map { "licenses/google/$it" }
        val lists = setOf("licenses/licenses.txt", "licenses/google/index.txt")
        assertEquals("texts that nobody can open", emptyList<String>(), kept.filter { it !in shown && it !in lists })
    }

    @Test
    fun scancadesOwnLicenseIsTheOneInTheProject() {
        assertEquals("Scancade", all.first().name)
        val text = read(all.first().texts.single().file)
        assertEquals(File("../../LICENSE").readText().replace("\r\n", "\n"), text.replace("\r\n", "\n"))
        assertTrue(text, text.startsWith("MIT License\n\nCopyright (c) 2026 Peripazine"))
    }

    /** They are taken out of Google's libraries while the app is built. */
    @Test
    fun googlesNoticesAreThere() {
        val texts = all.single { it.name == "Open-source parts in Google's libraries" }.texts
        assertTrue("only ${texts.size}", texts.size > 150)
        assertEquals("each name once", texts.size, texts.map { it.title }.toSet().size)
        assertTrue(read(texts.single { it.title == "Leptonica" }.file).contains("Leptonica"))
        assertTrue(read(texts.single { it.title == "Skia" }.file).startsWith("Copyright (c) 2011 Google Inc."))
    }

    @Test
    fun everyWordStaysWhenLinesAreJoined() {
        fun words(text: String) = text.split(Regex("\\s+")).filter { word -> word.any(Char::isLetterOrDigit) && word !in setOf("<pre>", "</pre>") }
        for (text in all.flatMap { it.texts }.map { it.file }.distinct()) {
            val whole = read(text)
            assertEquals(text, words(whole), words(Licenses.paragraphs(whole).joinToString("\n")))
        }
    }

    @Test
    fun onlyLinesBrokenForTheirLengthAreJoined() {
        val text = """
            |## Sample License
            |
            |Copyright (c) 2011-2026 The Sample Project Authors. All rights reserved.
            |Copyright (c) 2026 Another Sample
            |
            |   Redistribution and use in source and binary forms, with or without
            |   modification, are permitted:
            |   1. Redistributions of source code must retain the above copyright notice,
            |      this list of conditions and the following disclaimer.
            |   2. Short.
            |-----------------------------------------------------------------------------
            |THE END
        """.trimMargin()
        assertEquals(
            listOf(
                "Sample License",
                "Copyright (c) 2011-2026 The Sample Project Authors. All rights reserved.\nCopyright (c) 2026 Another Sample",
                "Redistribution and use in source and binary forms, with or without modification, are permitted:\n" +
                    "1. Redistributions of source code must retain the above copyright notice, this list of conditions and the following disclaimer.\n" +
                    "2. Short.\n--------------------\nTHE END",
            ),
            Licenses.paragraphs(text),
        )
    }

    @Test
    fun readsTheListAndLeavesOutWhatItDoesntKnow() {
        val list = "\uFEFF# note\nby: nobody\n[A]\nby: B\nlicense: C 1.0\nabout: D: E\nweb: https://example.com/a?b=c\ntext: F = G = h.txt\nmore: i\nlater: j\n- k:l:1.0\n- k:m:1.0\n[N]"
        val read = Licenses.read(list) { listOf(LicenseText("From $it", "x.txt")) }
        assertEquals(
            Licensed(
                "A", "B", "C 1.0", "D: E", "https://example.com/a?b=c",
                listOf(LicenseText("F = G", "h.txt"), LicenseText("From i", "x.txt")), listOf("k:l:1.0", "k:m:1.0"),
            ),
            read.first(),
        )
        assertEquals(listOf("A", "N"), read.map { it.name })
    }
}
