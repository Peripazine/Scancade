package com.scancade.scanner.desktop

import com.scancade.scanner.licenses.LicenseText
import com.scancade.scanner.licenses.Licensed
import com.scancade.scanner.licenses.Licenses
import java.io.File
import java.io.IOException

/**
 * The texts for the Licenses page: those inside the app, and those of the Java that comes with it, from Java's own
 * "legal" folder. That has a folder for each part of Java, and is made together with it, so it always fits.
 */
object LicenseFiles {
    private const val JAVA = "java:"

    /** The three that are about Java as a whole, by the names of their files. */
    private val general = listOf(
        "LICENSE" to "GNU General Public License 2 with the Classpath Exception",
        "ASSEMBLY_EXCEPTION" to "OpenJDK Assembly Exception",
        "ADDITIONAL_LICENSE_INFO" to "Additional information about licensing",
    )

    fun all(): List<Licensed> = Licenses.read(read("licenses/licenses.txt").orEmpty()) { if (it == "java") java() else emptyList() }

    fun read(file: String): String? = try {
        if (file.startsWith(JAVA)) File(legal(), file.removePrefix(JAVA)).readText()
        else LicenseFiles::class.java.classLoader.getResourceAsStream(file)?.use { it.readBytes().decodeToString() }
    } catch (e: IOException) {
        null
    }

    internal fun legal() = File(System.getProperty("java.home"), "legal")

    /** What Java's folder has to say. A part whose text is the same as another's only points there, and is left out. */
    internal fun java(legal: File = legal()): List<LicenseText> {
        val main = general.filter { (name, _) -> File(legal, "java.base/$name").isFile }.map { (name, title) -> LicenseText(title, "${JAVA}java.base/$name") }
        val parts = legal.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }.flatMap { part ->
            part.listFiles { file -> file.extension == "md" }.orEmpty().sortedBy { it.name }.mapNotNull { file ->
                val first = try {
                    file.useLines { lines -> lines.firstOrNull(String::isNotBlank) }.orEmpty()
                } catch (e: IOException) {
                    ""
                }
                if (first.startsWith("Please see ")) null
                else LicenseText(first.trimStart('#', ' ').trim().ifEmpty { file.nameWithoutExtension }, "$JAVA${part.name}/${file.name}")
            }
        }
        return main + parts.sortedBy { it.title.lowercase() }
    }
}
