package com.scancade.scanner.desktop

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UninstallTest {

    /** Whatever Scancade keeps in its own folder has to go when somebody chooses "Remove everything". */
    @Test
    fun nothingIsLeftBehind() {
        val sources = File("src/main/kotlin").walk().filter { it.extension == "kt" }.map { it.readText() }
        val kept = sources.flatMap { text -> Regex("""(?:homeFolder\(\)|\bhome)\.resolve\("([^"]+)"\)""").findAll(text).map { it.groupValues[1] } }.toSet() - "Downloads" // The user's own.
        assertTrue("$kept", kept.containsAll(listOf("signatures", "editing", "updates", "history.json", "settings.properties")))
        val removes = File("src/main/packaging/installer.iss").readText().substringAfter("procedure ForgetSettings").substringBefore("\nend;")
        for (name in kept) {
            val pattern = if (name.endsWith(".properties")) "*.properties" else name
            assertTrue("$name stays behind", "DataFolder + '\\$pattern'" in removes)
        }
    }
}
