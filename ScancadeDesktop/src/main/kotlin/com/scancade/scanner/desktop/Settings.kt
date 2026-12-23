package com.scancade.scanner.desktop

import com.scancade.scanner.export.PaperSize
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Properties

data class Prefs(
    /** Shown on the phone: "Sending to …". */
    val name: String,
    val folder: Path,
    /** Keep the same code after a restart (protocol section 5). */
    val remember: Boolean,
    /** The paper chosen for the last PDF saved in the editor. */
    val paper: PaperSize = PaperSize.A4,
)

/**
 * Settings in %USERPROFILE%\.scancade\settings.properties. With "Remember this phone" on, the token
 * and key are kept there too, which is what lets the phone skip the QR code next time.
 */
class SettingsStore(private val file: Path) {

    class Saved(val prefs: Prefs, val token: String?, val key: String?, val port: Int?)

    fun load(): Saved {
        val props = Properties()
        runCatching { Files.newBufferedReader(file, Charsets.UTF_8).use(props::load) }
        val prefs = Prefs(
            name = props.getProperty("name")?.trim()?.takeIf { it.isNotEmpty() } ?: Platform.computerName(),
            folder = props.getProperty("folder")?.let { runCatching { Paths.get(it) }.getOrNull() } ?: defaultFolder(),
            remember = props.getProperty("remember") == "true",
            paper = PaperSize.of(props.getProperty("paper")),
        )
        return Saved(
            prefs,
            token = props.getProperty("token").takeIf { prefs.remember },
            key = props.getProperty("key").takeIf { prefs.remember },
            port = props.getProperty("port")?.toIntOrNull()?.takeIf { prefs.remember && it in 1..65535 },
        )
    }

    /** Writes everything at once; [pairing] and [port] are only kept while [Prefs.remember] is on. */
    fun save(prefs: Prefs, pairing: Pairing?, port: Int?) {
        val props = Properties()
        props["name"] = prefs.name
        props["folder"] = prefs.folder.toString()
        props["remember"] = prefs.remember.toString()
        props["paper"] = prefs.paper.name
        if (prefs.remember && pairing != null) {
            props["token"] = pairing.token
            props["key"] = pairing.keyText
            if (port != null && port > 0) props["port"] = port.toString()
        }
        try {
            Files.createDirectories(file.parent)
            val temp = file.resolveSibling(file.fileName.toString() + ".new")
            Files.newBufferedWriter(temp, Charsets.UTF_8).use { props.store(it, "Scancade desktop settings") }
            Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) {
            // Settings only; receiving keeps working with what is in memory.
        }
    }

    companion object {
        /** %USERPROFILE%\.scancade, or -Dscancade.home. */
        fun homeFolder(): Path = System.getProperty("scancade.home")?.let { Paths.get(it) }
            ?: Paths.get(System.getProperty("user.home"), ".scancade")

        fun defaultFile(): Path = homeFolder().resolve("settings.properties")

        /** Downloads\Scancade, so received scans are easy to find and stay together. */
        fun defaultFolder(): Path = Platform.downloadsFolder().resolve("Scancade")
    }
}
