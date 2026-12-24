package com.scancade.scanner.licenses

/** Something to read, and the file it is in: a license, or a notice that has to go along with it. */
data class LicenseText(val title: String, val file: String)

/** A part of the app: who made it, on which terms, and the libraries that belong to it, such as "com.google.zxing:core:3.5.3". */
data class Licensed(
    val name: String,
    val by: String,
    val license: String,
    val about: String,
    val web: String?,
    val texts: List<LicenseText>,
    val libraries: List<String>,
)

/**
 * Everything the app is made of. Each app has its own licenses.txt; LicensesTest fails when it lacks something that is
 * in the app. This file is the same in both apps.
 */
object Licenses {
    /** Reads licenses.txt, whose first lines say how it is written. [more] gives the texts that are listed elsewhere. */
    fun read(list: String, more: (String) -> List<LicenseText> = { emptyList() }): List<Licensed> {
        val all = ArrayList<Licensed>()
        for (line in list.lines().map { it.trim().removePrefix("\uFEFF") }) {
            if (line.startsWith("[") && line.endsWith("]")) {
                all += Licensed(line.substring(1, line.length - 1), "", "", "", null, emptyList(), emptyList())
                continue
            }
            val one = all.lastOrNull() ?: continue
            val value = line.substringAfter(": ", "").trim()
            all[all.lastIndex] = when {
                line.startsWith("- ") -> one.copy(libraries = one.libraries + line.drop(2).trim())
                line.startsWith("by: ") -> one.copy(by = value)
                line.startsWith("license: ") -> one.copy(license = value)
                line.startsWith("about: ") -> one.copy(about = value)
                line.startsWith("web: ") -> one.copy(web = value)
                line.startsWith("text: ") -> one.copy(texts = one.texts + texts(value))
                line.startsWith("more: ") -> one.copy(texts = one.texts + more(value))
                else -> one
            }
        }
        return all
    }

    /** Lines like "MIT License = licenses/scancade.txt". */
    fun texts(index: String): List<LicenseText> = index.lines().filter { " = " in it }.map { line ->
        LicenseText(line.substringBeforeLast(" = ").trim(), line.substringAfterLast(" = ").trim())
    }

    private const val TORN = 50
    private const val RULE = 20
    private val marks = setOf("<pre>", "</pre>", "```")
    private val comment = Regex("^(#+|//+)(\\s+|$)")
    private val item = Regex("^([-*•]|\\(?[0-9]{1,2}[.)]|\\(?[a-zA-Z][.)]|©|\\([cC]\\)|Copyright\\b)(\\s.*|$)")

    /**
     * A license in paragraphs. Nearly all have a line break after some 75 letters, which looks torn on a narrow screen,
     * so lines that were only broken for their length are joined again. Every word stays, in its order.
     */
    fun paragraphs(text: String): List<String> {
        val all = ArrayList<String>()
        val open = StringBuilder()
        var torn = false
        fun close() {
            if (open.isNotEmpty()) all += open.toString()
            open.clear()
            torn = false
        }
        for (whole in text.lines()) {
            val line = whole.trim().removePrefix("\uFEFF").replace(comment, "")
            if (line in marks) continue
            if (line.isEmpty()) {
                close()
                continue
            }
            // A line drawn with signs would be wider than the screen.
            val isRule = line.length > 3 && line.none(Char::isLetterOrDigit)
            if (open.isNotEmpty()) open.append(if (torn && !isRule && !item.matches(line)) ' ' else '\n')
            open.append(if (isRule) line.take(RULE) else line)
            torn = !isRule && whole.trimEnd().length >= TORN
        }
        close()
        return all
    }
}
