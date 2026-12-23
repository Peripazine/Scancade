package com.scancade.scanner.desktop

import com.scancade.scanner.update.UpdateNotes
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Properties

/**
 * What the update check remembers, in %USERPROFILE%\.scancade\updates.properties. A missing or damaged file
 * means it hasn't looked yet.
 */
class UpdateFile(private val file: Path) : UpdateNotes {

    private val props = Properties().apply { runCatching { Files.newBufferedReader(file, Charsets.UTF_8).use(::load) } }

    override var automatic: Boolean
        get() = props.getProperty("automatic") != "false"
        set(value) = keep("automatic", value.toString())

    override var lookedAt: Long
        get() = props.getProperty("lookedAt")?.toLongOrNull() ?: 0
        set(value) = keep("lookedAt", value.toString())

    override var newest: String?
        get() = props.getProperty("newest")
        set(value) = keep("newest", value)

    override var news: String?
        get() = props.getProperty("news")
        set(value) = keep("news", value)

    override var seen: String?
        get() = props.getProperty("seen")
        set(value) = keep("seen", value)

    override var quietUntil: Long
        get() = props.getProperty("quietUntil")?.toLongOrNull() ?: 0
        set(value) = keep("quietUntil", value.toString())

    @Synchronized
    private fun keep(name: String, value: String?) {
        if (value == null) props.remove(name) else props[name] = value
        try {
            Files.createDirectories(file.parent)
            val temp = file.resolveSibling(file.fileName.toString() + ".new")
            Files.newBufferedWriter(temp, Charsets.UTF_8).use { props.store(it, "Scancade update check") }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) {
            // It only looks again sooner than it had to.
        }
    }

    companion object {
        fun defaultFile(): Path = SettingsStore.homeFolder().resolve("updates.properties")

        /** The whats-new.txt that is packed into the app. */
        fun ownNews(): String = UpdateFile::class.java.getResourceAsStream("/whats-new.txt")?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
    }
}
