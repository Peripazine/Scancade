package com.scancade.scanner.idphoto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.media.FaceDetector
import com.scancade.scanner.imaging.Spot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

fun interface FaceFinder {
    /** The eyes of the person in an upright photo, or null if no face is seen. */
    fun find(photo: Bitmap): Eyes?
}

/**
 * The face search that is part of Android itself: it works offline and adds nothing to the app. It sees upright faces
 * that look into the camera, which is what ID photos show. On phones without it no face is found, and the frame
 * starts in the middle of the photo.
 */
object AndroidFaces : FaceFinder {

    override fun find(photo: Bitmap): Eyes? {
        val k = min(1f, SEARCH_DIM / max(photo.width, photo.height))
        // It wants an even width, and this kind of picture.
        val w = ((photo.width * k / 2).roundToInt() * 2).coerceAtLeast(2)
        val h = (photo.height * k).roundToInt().coerceAtLeast(2)
        val small = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
        try {
            Canvas(small).drawBitmap(photo, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
            val faces = arrayOfNulls<FaceDetector.Face>(FACES)
            val found = FaceDetector(w, h, FACES).findFaces(small, faces)
            // Someone in the background is smaller.
            val face = faces.take(found).filterNotNull().filter { it.confidence() >= FaceDetector.Face.CONFIDENCE_THRESHOLD }.maxByOrNull { it.eyesDistance() } ?: return null
            val middle = PointF().also(face::getMidPoint)
            return Eyes(Spot(middle.x / w, middle.y / h), face.eyesDistance() / w)
        } finally {
            small.recycle()
        }
    }

    private const val SEARCH_DIM = 640f
    private const val FACES = 4
}
