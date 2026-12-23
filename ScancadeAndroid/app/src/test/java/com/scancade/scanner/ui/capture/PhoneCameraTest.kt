package com.scancade.scanner.ui.capture

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Looper
import android.util.Range
import android.util.Size
import android.util.SizeF
import androidx.activity.ComponentActivity
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.TestApp
import com.scancade.scanner.data.PhotoQuality
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowCameraCharacteristics
import org.robolectric.shadows.StreamConfigurationMapBuilder
import java.time.Duration

/** What Android itself calls the format of a JPEG in the list of sizes. */
private const val JPEG_INSIDE = 0x21

/** Google's real CameraX on phones that are made up here, to see which sizes of photos it really uses. */
@RunWith(AndroidJUnit4::class)
class PhoneCameraTest {

    private val app: TestApp = ApplicationProvider.getApplicationContext()
    private val problems = mutableListOf<Throwable>()
    private var camera: LiveCamera? = null

    private fun addCamera(id: String, facing: Int, photos: List<Size>, light: Boolean) {
        val sizes = StreamConfigurationMapBuilder.newBuilder()
        for (size in photos) sizes.addOutputSize(JPEG_INSIDE, size)
        // What is shown and looked at while no photo is taken is never larger than this.
        for (size in listOf(Size(1920, 1440), Size(1920, 1080), Size(1440, 1080), Size(1280, 960), Size(1280, 720), Size(640, 480), Size(320, 240))) {
            for (format in listOf(ImageFormat.YUV_420_888, ImageFormat.PRIVATE)) sizes.addOutputSize(format, size)
            sizes.addOutputSize(size)
        }
        val facts = ShadowCameraCharacteristics.newCameraCharacteristics()
        with(shadowOf(facts)) {
            set(CameraCharacteristics.LENS_FACING, facing)
            set(CameraCharacteristics.SENSOR_ORIENTATION, if (facing == CameraMetadata.LENS_FACING_FRONT) 270 else 90)
            set(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL, CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL)
            set(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES, intArrayOf(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE))
            set(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP, sizes.build())
            set(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE, Rect(0, 0, 4080, 3060))
            set(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE, Size(4080, 3060))
            set(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE, SizeF(9.6f, 7.2f))
            set(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS, floatArrayOf(6.3f))
            set(CameraCharacteristics.FLASH_INFO_AVAILABLE, light)
            set(CameraCharacteristics.CONTROL_MAX_REGIONS_AF, 1)
            set(CameraCharacteristics.CONTROL_MAX_REGIONS_AE, 1)
            set(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES, intArrayOf(0, 1, 2, 3, 4))
            set(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES, intArrayOf(0, 1, 2, 3))
            set(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES, intArrayOf(0, 1))
            set(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES, arrayOf(Range(15, 30), Range(30, 30)))
            set(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE, CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_UNKNOWN)
        }
        shadowOf(app.getSystemService(CameraManager::class.java)).addCamera(id, facts)
    }

    private fun phone(vararg back: Size, front: List<Size> = listOf(Size(3264, 2448), Size(640, 480))) {
        with(shadowOf(app.packageManager)) {
            setSystemFeature(PackageManager.FEATURE_CAMERA, true)
            setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
            setSystemFeature(PackageManager.FEATURE_CAMERA_FRONT, front.isNotEmpty())
        }
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        addCamera("0", CameraMetadata.LENS_FACING_BACK, back.toList(), light = true)
        if (front.isNotEmpty()) addCamera("1", CameraMetadata.LENS_FACING_FRONT, front, light = false)
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!condition()) {
            assertTrue("$what: $problems", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
    }

    private fun open(use: CameraUse): LiveCamera {
        val screen = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val opened = PhoneCamera.open(screen, screen, use) { problems += it }
        camera = opened
        waitUntil("it opens") { opened.chosen.value != null || problems.isNotEmpty() }
        assertEquals(emptyList<Throwable>(), problems)
        return opened
    }

    private val LiveCamera.offered get() = choices.value.map { it.label }

    /** The library looks for cameras once for as long as the app runs. Here, every test is a phone of its own. */
    @Before
    fun startAnew() {
        val library = ProcessCameraProvider::class.java.getDeclaredField("sAppInstance").apply { isAccessible = true }.get(null) as ProcessCameraProvider
        val done = library.shutdownAsync()
        waitUntil("the library has shut down") { done.isDone }
    }

    @After
    fun forgetThePhone() {
        camera?.close()
        startAnew()
    }

    @Test
    fun aPhoneWith12Megapixels() {
        phone(Size(4080, 3060), Size(4032, 3024), Size(4000, 3000), Size(3840, 2160), Size(1920, 1440), Size(1920, 1080), Size(1440, 1080), Size(640, 480))
        val camera = open(CameraUse(onPicture = {}))
        assertEquals(listOf("HD · 1.6 MP", "FHD · 2.8 MP", "4K · 12 MP"), camera.offered)
        assertEquals("4K · 12 MP", camera.chosen.value!!.label)
        assertEquals("upright", 0.75f, camera.proportion.value, 0.001f)
        assertTrue(camera.hasLight.value)
        assertTrue(camera.hasOther.value)
        for ((quality, label) in listOf(PhotoQuality.HD to "HD · 1.6 MP", PhotoQuality.FULL_HD to "FHD · 2.8 MP", PhotoQuality.FOUR_K to "4K · 12 MP", PhotoQuality.MAX to "4K · 12 MP")) {
            camera.choose(quality)
            assertEquals("photos are really taken in this size", label, camera.chosen.value!!.label)
            assertEquals("all are still offered", 3, camera.offered.size)
        }
        assertEquals(emptyList<Throwable>(), problems)
    }

    @Test
    fun aPhoneWith50Megapixels() {
        phone(Size(8160, 6120), Size(4080, 3060), Size(1920, 1440), Size(1280, 960))
        val camera = open(CameraUse(onPicture = {}))
        assertEquals(listOf("HD · 1.2 MP", "FHD · 2.8 MP", "4K · 12 MP", "Max · 50 MP"), camera.offered)
        assertEquals("4K · 12 MP", camera.chosen.value!!.label)
        camera.choose(PhotoQuality.MAX)
        assertEquals("Max · 50 MP", camera.chosen.value!!.label)
    }

    @Test
    fun aSimplePhoneWithoutAFrontCamera() {
        phone(Size(2592, 1944), Size(1280, 960), Size(640, 480), front = emptyList())
        val camera = open(CameraUse(quality = PhotoQuality.MAX, onPicture = {}))
        assertEquals(listOf("HD · 1.2 MP", "Max · 5 MP"), camera.offered)
        assertEquals("Max · 5 MP", camera.chosen.value!!.label)
        assertFalse(camera.hasOther.value)
    }

    @Test
    fun theFrontCamera() {
        phone(Size(4080, 3060), Size(640, 480))
        val camera = open(CameraUse(front = true))
        assertEquals("the best it has", "Max · 8 MP", camera.chosen.value!!.label)
        assertFalse(camera.hasLight.value)
        assertTrue(camera.hasOther.value)
    }
}
