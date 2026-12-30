package com.scancade.scanner.desktop

import com.scancade.scanner.export.CardSize
import com.scancade.scanner.export.PageLayout
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.export.Placement
import com.scancade.scanner.idphoto.SheetPlan
import com.scancade.scanner.ui.capture.MarkWidth
import java.io.IOException
import java.io.StringWriter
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
    /** The size of their own that people typed last, to choose it again. */
    val ownPaper: PaperSize? = null,
    /** How the last ID was laid out, and how large it was. */
    val idLayout: PageLayout = PageLayout.ID_STACKED,
    val card: CardSize = CardSize.CARD,
    /** Where the last ID went that was placed by hand. */
    val idPlacement: Placement? = null,
    /** What was chosen for the last sheet of ID photos. */
    val sheet: SheetPlan = SheetPlan(),
    /** The camera used last, as Windows knows it. */
    val camera: String? = null,
    /** Show the corners of the page, or the outline for a head, while the camera is on. */
    val showCorners: Boolean = true,
    val showGuide: Boolean = true,
    /** Show the place around a corner larger while it is dragged. */
    val zoomCorners: Boolean = true,
    /** How wide things that lie on a page are marked by hand, to each side. */
    val markWidth: Int = MarkWidth.USUAL,
    /** The folder pictures were last chosen from, and how they were sorted there. */
    val pictures: Path? = null,
    val picturesByName: Boolean = false,
    val historyOrder: HistoryOrder = HistoryOrder.NEWEST,
)

/**
 * Settings in %USERPROFILE%\.scancade\settings.properties. With "Remember this phone" on, the token
 * and key are kept there too, which is what lets the phone skip the QR code next time.
 */
class SettingsStore(private val file: Path) {

    class Saved(val prefs: Prefs, val token: String?, val key: String?, val port: Int?)

    fun load(): Saved {
        val props = Properties()
        OwnFile.read(file)?.let { text -> runCatching { props.load(text.reader()) } }
        val prefs = Prefs(
            name = props.getProperty("name")?.trim()?.takeIf { it.isNotEmpty() } ?: Platform.computerName(),
            folder = props.getProperty("folder")?.let { runCatching { Paths.get(it) }.getOrNull() } ?: defaultFolder(),
            remember = props.getProperty("remember") == "true",
            paper = PaperSize.of(props.getProperty("paper")),
            ownPaper = PaperSize.parse(props.getProperty("ownPaper"))?.takeIf { it.isOwn },
            idLayout = PageLayout.ofId(props.getProperty("idLayout")),
            card = CardSize.of(props.getProperty("card")),
            idPlacement = Placement.parse(props.getProperty("idPlacement")),
            sheet = SheetPlan.parse(props.getProperty("sheet")),
            camera = props.getProperty("camera"),
            showCorners = props.getProperty("showCorners") != "false",
            showGuide = props.getProperty("showGuide") != "false",
            zoomCorners = props.getProperty("zoomCorners") != "false",
            markWidth = props.getProperty("markWidth")?.toIntOrNull()?.takeIf { it in MarkWidth.THIN..MarkWidth.WIDE } ?: MarkWidth.USUAL,
            pictures = props.getProperty("pictures")?.let { runCatching { Paths.get(it) }.getOrNull() },
            picturesByName = props.getProperty("picturesByName") == "true",
            historyOrder = HistoryOrder.of(props.getProperty("historyOrder")),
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
        prefs.ownPaper?.let { props["ownPaper"] = it.name }
        props["idLayout"] = prefs.idLayout.name
        props["card"] = prefs.card.name
        prefs.idPlacement?.let { props["idPlacement"] = it.asText() }
        props["sheet"] = prefs.sheet.asText()
        prefs.camera?.let { props["camera"] = it }
        props["showCorners"] = prefs.showCorners.toString()
        props["showGuide"] = prefs.showGuide.toString()
        props["zoomCorners"] = prefs.zoomCorners.toString()
        props["markWidth"] = prefs.markWidth.toString()
        prefs.pictures?.let { props["pictures"] = it.toString() }
        props["picturesByName"] = prefs.picturesByName.toString()
        props["historyOrder"] = prefs.historyOrder.name
        if (prefs.remember && pairing != null) {
            props["token"] = pairing.token
            props["key"] = pairing.keyText
            if (port != null && port > 0) props["port"] = port.toString()
        }
        try {
            OwnFile.write(file, StringWriter().also { props.store(it, "Scancade desktop settings") }.toString())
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
