package com.scancade.scanner.desktop.camera

import java.awt.image.BufferedImage
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Webcams that show made-up pictures, and can be plugged in and unplugged. */
class PretendCameras(vararg first: Pair<String, BufferedImage>) : Cameras {
    private class Pretend(val info: CameraInfo, val pixels: IntArray, val w: Int, val h: Int)

    private fun pretend(name: String, picture: BufferedImage) =
        Pretend(CameraInfo("id of $name", name), picture.getRGB(0, 0, picture.width, picture.height, null, 0, picture.width), picture.width, picture.height)

    private val plugged = CopyOnWriteArrayList(first.map { (name, picture) -> pretend(name, picture) })
    /** What goes wrong when one is opened, if anything. */
    @Volatile var problem: Exception? = null
    /** Milliseconds from one picture to the next. */
    @Volatile var pace = 15L
    /** One picture in so many is sharp; the others are smeared, as if the hand moved. */
    @Volatile var sharpOneIn = 1
    val opened = AtomicInteger()
    val closed = AtomicInteger()

    fun plugIn(name: String, picture: BufferedImage) {
        plugged.add(pretend(name, picture))
    }

    fun unplug(name: String) {
        plugged.removeIf { it.info.name == name }
    }

    override fun list(): List<CameraInfo> = plugged.map { it.info }

    override fun open(camera: CameraInfo): Frames {
        problem?.let { throw it }
        val it = plugged.firstOrNull { it.info.id == camera.id } ?: throw CameraProblem.Unplugged()
        opened.incrementAndGet()
        return object : Frames {
            private var number = 0
            override val width = it.w
            override val height = it.h
            override fun next(into: IntArray): Boolean {
                Thread.sleep(pace)
                if (it !in plugged) return false
                it.pixels.copyInto(into)
                if (number++ % sharpOneIn != 0) for (y in 0 until height) for (x in 1 until width) into[y * width + x] = mix(into[y * width + x - 1], into[y * width + x])
                return true
            }
            override fun close() {
                closed.incrementAndGet()
            }
        }
    }

    /** Mostly the first one. */
    private fun mix(a: Int, b: Int): Int {
        fun part(shift: Int) = (((a shr shift) and 0xFF) * 7 + ((b shr shift) and 0xFF)) / 8 shl shift
        return (0xFF shl 24) or part(16) or part(8) or part(0)
    }
}
