package com.scancade.scanner.desktop.camera

import java.io.Closeable
import java.io.IOException

/** [id] stays the same when the camera is plugged in again, [name] is what its maker calls it. */
data class CameraInfo(val id: String, val name: String)

/** The cameras of this computer: those of Windows, or pretend ones in the tests. */
interface Cameras {
    /** Those that can be used now. A USB camera is in it as soon as it is plugged in. */
    fun list(): List<CameraInfo>

    /** Switches a camera on. All of it is used and closed on the thread that opened it. */
    fun open(camera: CameraInfo): Frames

    /** For a computer that has none. */
    object None : Cameras {
        override fun list(): List<CameraInfo> = emptyList()
        override fun open(camera: CameraInfo): Frames = throw CameraProblem.Unplugged()
    }
}

/** The pictures of a camera that is on, one after the other, each [width] x [height] pixels. */
interface Frames : Closeable {
    val width: Int
    val height: Int

    /** Waits for the next picture and writes it over [into]. False when there are no more. */
    fun next(into: IntArray): Boolean
}

/** Why a camera can't be used, in words for the user. */
sealed class CameraProblem(message: String) : IOException(message) {
    class NotAllowed : CameraProblem("Windows doesn't let Scancade use the camera. In Windows' settings, allow desktop apps to use it.")
    class InUse : CameraProblem("Another program is using this camera. Close it there, then try again.")
    class Unplugged : CameraProblem("The camera isn't answering. If it is a USB camera, plug it in again.")
    class NoPicture : CameraProblem("The camera sends no picture. Unplug it and plug it in again, or restart the computer.")
    class NoMediaParts : CameraProblem("This edition of Windows comes without the parts that cameras need. Install Microsoft's free Media Feature Pack.")
}
