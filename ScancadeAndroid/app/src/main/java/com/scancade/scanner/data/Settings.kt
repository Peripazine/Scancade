package com.scancade.scanner.data

import android.content.Context
import com.scancade.scanner.export.CardSize
import com.scancade.scanner.export.PageLayout
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.export.Placement
import com.scancade.scanner.idphoto.SheetPlan
import com.scancade.scanner.smart.NamingLanguage
import com.scancade.scanner.transfer.PairingInfo
import com.scancade.scanner.update.UpdateNotes
import com.scancade.scanner.ui.capture.MarkWidth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class Settings(context: Context) {

    private val prefs = context.getSharedPreferences("scancade_settings", Context.MODE_PRIVATE)

    private val _autoName = MutableStateFlow(prefs.getBoolean(KEY_AUTO_NAME, true))
    val autoName: StateFlow<Boolean> = _autoName.asStateFlow()

    /** The languages whose words Smart naming uses to put misread titles right. */
    private val _namingLanguages = MutableStateFlow(languagesFrom(prefs.getStringSet(KEY_NAMING_LANGUAGES, null)))
    val namingLanguages: StateFlow<Set<NamingLanguage>> = _namingLanguages.asStateFlow()

    /** On: Google's scanner takes the picture by itself. Off: the user does. */
    private val _autoCapture = MutableStateFlow(prefs.getBoolean(KEY_AUTO_CAPTURE, false))
    val autoCapture: StateFlow<Boolean> = _autoCapture.asStateFlow()

    /** Whether the user takes pictures in Scancade's own live view, or else with the phone's camera app. */
    private val _liveCamera = MutableStateFlow(prefs.getBoolean(KEY_LIVE_CAMERA, true))
    val liveCamera: StateFlow<Boolean> = _liveCamera.asStateFlow()

    /** Whether the live view draws the page's corners. */
    private val _liveCorners = MutableStateFlow(prefs.getBoolean(KEY_LIVE_CORNERS, true))
    val liveCorners: StateFlow<Boolean> = _liveCorners.asStateFlow()

    /** Whether the place around a corner is shown larger while it is moved. */
    private val _zoomCorners = MutableStateFlow(prefs.getBoolean(KEY_ZOOM_CORNERS, true))
    val zoomCorners: StateFlow<Boolean> = _zoomCorners.asStateFlow()

    /** How large the photos taken in the live view are, as far as the phone's camera allows. */
    private val _photoQuality = MutableStateFlow(PhotoQuality.of(prefs.getString(KEY_PHOTO_QUALITY, null)))
    val photoQuality: StateFlow<PhotoQuality> = _photoQuality.asStateFlow()

    /** Whether ID photos are taken with the camera beside the screen, or else with the one on the back. */
    private val _idPhotoFront = MutableStateFlow(prefs.getBoolean(KEY_ID_PHOTO_FRONT, true))
    val idPhotoFront: StateFlow<Boolean> = _idPhotoFront.asStateFlow()

    /** Whether the camera for ID photos shows an outline for the head and shoulders. */
    private val _idPhotoGuide = MutableStateFlow(prefs.getBoolean(KEY_ID_PHOTO_GUIDE, true))
    val idPhotoGuide: StateFlow<Boolean> = _idPhotoGuide.asStateFlow()

    /** Whether the tips for sweeping over a large sheet have been read. */
    var knowsSweep: Boolean
        get() = prefs.getBoolean(KEY_KNOWS_SWEEP, false)
        set(value) = prefs.edit().putBoolean(KEY_KNOWS_SWEEP, value).apply()

    /** How wide things that lie on a page are marked by hand, in dp to each side. */
    private val _markWidth = MutableStateFlow(prefs.getInt(KEY_MARK_WIDTH, MarkWidth.USUAL).coerceIn(MarkWidth.THIN, MarkWidth.WIDE))
    val markWidth: StateFlow<Int> = _markWidth.asStateFlow()

    /** Whether the camera for books shows a frame around the book and where its pages are. */
    private val _bookGuide = MutableStateFlow(prefs.getBoolean(KEY_BOOK_GUIDE, true))
    val bookGuide: StateFlow<Boolean> = _bookGuide.asStateFlow()

    private val _defaultFilter = MutableStateFlow(PageFilter.of(prefs.getString(KEY_FILTER, PageFilter.MAGIC.name)))
    val defaultFilter: StateFlow<PageFilter> = _defaultFilter.asStateFlow()

    /** The paper chosen for the last PDF. */
    private val _paperSize = MutableStateFlow(PaperSize.of(prefs.getString(KEY_PAPER, null)))
    val paperSize: StateFlow<PaperSize> = _paperSize.asStateFlow()

    /** The paper size of their own that people typed last, to choose it again. */
    private val _ownPaper = MutableStateFlow(PaperSize.parse(prefs.getString(KEY_OWN_PAPER, null))?.takeIf { it.isOwn })
    val ownPaper: StateFlow<PaperSize?> = _ownPaper.asStateFlow()

    /** How the last ID was laid out, and how large it was. */
    private val _idLayout = MutableStateFlow(PageLayout.ofId(prefs.getString(KEY_ID_LAYOUT, null)))
    val idLayout: StateFlow<PageLayout> = _idLayout.asStateFlow()
    private val _cardSize = MutableStateFlow(CardSize.of(prefs.getString(KEY_CARD, null)))
    val cardSize: StateFlow<CardSize> = _cardSize.asStateFlow()

    /** Where the last ID went that was placed by hand. */
    private val _idPlacement = MutableStateFlow(Placement.parse(prefs.getString(KEY_ID_PLACEMENT, null)))
    val idPlacement: StateFlow<Placement?> = _idPlacement.asStateFlow()

    /** The sheet that the last ID photos were printed on. */
    private val _sheetPlan = MutableStateFlow(SheetPlan.parse(prefs.getString(KEY_SHEET, null)))
    val sheetPlan: StateFlow<SheetPlan> = _sheetPlan.asStateFlow()

    private val _pairedComputer = MutableStateFlow(PairingInfo.fromJson(prefs.getString(KEY_PAIRED, null)))
    val pairedComputer: StateFlow<PairingInfo?> = _pairedComputer.asStateFlow()

    /** Which version of text reading the saved scans were last read with. */
    var readingVersion: Int
        get() = prefs.getInt(KEY_READING, 1)
        set(value) = prefs.edit().putInt(KEY_READING, value).apply()

    /** Whether the home screen lists the scans below each other, or else shows them as large pictures. */
    private val _scansAsList = MutableStateFlow(prefs.getBoolean(KEY_SCANS_AS_LIST, false))
    val scansAsList: StateFlow<Boolean> = _scansAsList.asStateFlow()

    /** How the home screen sorts the scans. */
    private val _scanSorting = MutableStateFlow(ScanSorting.of(prefs.getString(KEY_SCAN_ORDER, null), prefs.getString(KEY_OWN_ORDER, null)))
    val scanSorting: StateFlow<ScanSorting> = _scanSorting.asStateFlow()

    /** What the update check remembers. */
    val updates = object : UpdateNotes {
        override var automatic: Boolean
            get() = prefs.getBoolean(KEY_UPDATE_AUTOMATIC, true)
            set(value) = prefs.edit().putBoolean(KEY_UPDATE_AUTOMATIC, value).apply()
        override var lookedAt: Long
            get() = prefs.getLong(KEY_UPDATE_LOOKED, 0)
            set(value) = prefs.edit().putLong(KEY_UPDATE_LOOKED, value).apply()
        override var newest: String?
            get() = prefs.getString(KEY_UPDATE_NEWEST, null)
            set(value) = prefs.edit().putString(KEY_UPDATE_NEWEST, value).apply()
        override var news: String?
            get() = prefs.getString(KEY_UPDATE_NEWS, null)
            set(value) = prefs.edit().putString(KEY_UPDATE_NEWS, value).apply()
        override var seen: String?
            get() = prefs.getString(KEY_UPDATE_SEEN, null)
            set(value) = prefs.edit().putString(KEY_UPDATE_SEEN, value).apply()
        override var quietUntil: Long
            get() = prefs.getLong(KEY_UPDATE_QUIET, 0)
            set(value) = prefs.edit().putLong(KEY_UPDATE_QUIET, value).apply()
    }

    fun setScansAsList(value: Boolean) {
        prefs.edit().putBoolean(KEY_SCANS_AS_LIST, value).apply()
        _scansAsList.value = value
    }

    fun setScanSorting(value: ScanSorting) {
        prefs.edit().putString(KEY_SCAN_ORDER, value.order.name).putString(KEY_OWN_ORDER, value.own.joinToString(",")).apply()
        _scanSorting.value = value
    }

    fun setAutoName(value: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_NAME, value).apply()
        _autoName.value = value
    }

    fun setNamingLanguages(value: Set<NamingLanguage>) {
        prefs.edit().putStringSet(KEY_NAMING_LANGUAGES, value.map { it.name }.toSet()).apply()
        _namingLanguages.value = value
    }

    private fun languagesFrom(names: Set<String>?): Set<NamingLanguage> =
        if (names == null) setOf(NamingLanguage.ENGLISH) else NamingLanguage.entries.filter { it.name in names }.toSet()

    fun setAutoCapture(value: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CAPTURE, value).apply()
        _autoCapture.value = value
    }

    fun setLiveCamera(value: Boolean) {
        prefs.edit().putBoolean(KEY_LIVE_CAMERA, value).apply()
        _liveCamera.value = value
    }

    fun setLiveCorners(value: Boolean) {
        prefs.edit().putBoolean(KEY_LIVE_CORNERS, value).apply()
        _liveCorners.value = value
    }

    fun setZoomCorners(value: Boolean) {
        prefs.edit().putBoolean(KEY_ZOOM_CORNERS, value).apply()
        _zoomCorners.value = value
    }

    fun setPhotoQuality(value: PhotoQuality) {
        prefs.edit().putString(KEY_PHOTO_QUALITY, value.name).apply()
        _photoQuality.value = value
    }

    fun setIdPhotoFront(value: Boolean) {
        prefs.edit().putBoolean(KEY_ID_PHOTO_FRONT, value).apply()
        _idPhotoFront.value = value
    }

    fun setIdPhotoGuide(value: Boolean) {
        prefs.edit().putBoolean(KEY_ID_PHOTO_GUIDE, value).apply()
        _idPhotoGuide.value = value
    }

    fun setMarkWidth(value: Int) {
        prefs.edit().putInt(KEY_MARK_WIDTH, value).apply()
        _markWidth.value = value
    }

    fun setBookGuide(value: Boolean) {
        prefs.edit().putBoolean(KEY_BOOK_GUIDE, value).apply()
        _bookGuide.value = value
    }

    fun setDefaultFilter(value: PageFilter) {
        prefs.edit().putString(KEY_FILTER, value.name).apply()
        _defaultFilter.value = value
    }

    fun setPaperSize(value: PaperSize) {
        prefs.edit().putString(KEY_PAPER, value.name).apply { if (value.isOwn) putString(KEY_OWN_PAPER, value.name) }.apply()
        _paperSize.value = value
        if (value.isOwn) _ownPaper.value = value
    }

    fun setIdLayout(value: PageLayout) {
        prefs.edit().putString(KEY_ID_LAYOUT, value.name).apply()
        _idLayout.value = value
    }

    fun setCardSize(value: CardSize) {
        prefs.edit().putString(KEY_CARD, value.name).apply()
        _cardSize.value = value
    }

    fun setIdPlacement(value: Placement) {
        prefs.edit().putString(KEY_ID_PLACEMENT, value.asText()).apply()
        _idPlacement.value = value
    }

    fun setSheetPlan(value: SheetPlan) {
        prefs.edit().putString(KEY_SHEET, value.asText()).apply()
        _sheetPlan.value = value
    }

    /** Only stored when the computer said it trusts this phone for later transfers. */
    fun setPairedComputer(value: PairingInfo?) {
        prefs.edit().putString(KEY_PAIRED, value?.toJson()).apply()
        _pairedComputer.value = value
    }

    private companion object {
        const val KEY_AUTO_NAME = "auto_name"
        const val KEY_NAMING_LANGUAGES = "naming_languages"
        const val KEY_AUTO_CAPTURE = "auto_capture"
        const val KEY_LIVE_CAMERA = "live_camera"
        const val KEY_LIVE_CORNERS = "live_corners"
        const val KEY_ZOOM_CORNERS = "zoom_corners"
        const val KEY_PHOTO_QUALITY = "photo_quality"
        const val KEY_ID_PHOTO_FRONT = "id_photo_front"
        const val KEY_ID_PHOTO_GUIDE = "id_photo_guide"
        const val KEY_BOOK_GUIDE = "book_guide"
        const val KEY_MARK_WIDTH = "mark_width"
        const val KEY_KNOWS_SWEEP = "knows_sweep"
        const val KEY_FILTER = "default_filter"
        const val KEY_PAPER = "paper_size"
        const val KEY_OWN_PAPER = "own_paper_size"
        const val KEY_ID_LAYOUT = "id_layout"
        const val KEY_CARD = "id_card_size"
        const val KEY_ID_PLACEMENT = "id_placement"
        const val KEY_SHEET = "id_photo_sheet"
        const val KEY_PAIRED = "paired_computer"
        const val KEY_SCANS_AS_LIST = "scans_as_list"
        const val KEY_SCAN_ORDER = "scan_order"
        const val KEY_OWN_ORDER = "own_order"
        const val KEY_READING = "reading_version"
        const val KEY_UPDATE_AUTOMATIC = "update_automatic"
        const val KEY_UPDATE_LOOKED = "update_looked_at"
        const val KEY_UPDATE_NEWEST = "update_newest"
        private const val KEY_UPDATE_NEWS = "update_news"
        private const val KEY_UPDATE_SEEN = "update_seen"
        const val KEY_UPDATE_QUIET = "update_quiet_until"
    }
}
