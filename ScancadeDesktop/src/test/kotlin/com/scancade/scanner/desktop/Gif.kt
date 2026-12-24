package com.scancade.scanner.desktop

import java.awt.image.BufferedImage
import java.awt.image.IndexColorModel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageTypeSpecifier
import javax.imageio.metadata.IIOMetadata
import javax.imageio.metadata.IIOMetadataNode

/** Moving pictures that go round for ever, with no colour changed: for the README. */
object Gif {

    private const val IMAGE = "javax_imageio_gif_image_1.0"

    /** All [frames] together may have 256 colours. After the first one, only the part that changed is stored. */
    fun of(frames: List<BufferedImage>, millis: Long): ByteArray {
        val (width, height) = frames[0].width to frames[0].height
        val pixels = frames.map { frame -> IntArray(width * height).also { frame.getRGB(0, 0, width, height, it, 0, width) } }
        for (frame in pixels) for (i in frame.indices) frame[i] = frame[i] and 0xFFFFFF
        val colours = LinkedHashMap<Int, Int>()
        for (frame in pixels) for (colour in frame) if (colour !in colours) colours[colour] = colours.size
        require(colours.size <= 256) { "${colours.size} colours are too many for a GIF" }
        val palette = IntArray(256).also { all -> colours.forEach { (colour, at) -> all[at] = colour } }
        val model = IndexColorModel(8, 256, palette, 0, false, -1, java.awt.image.DataBuffer.TYPE_BYTE)

        val out = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("gif").next()
        ImageIO.createImageOutputStream(out).use { stream ->
            writer.output = stream
            writer.prepareWriteSequence(null)
            var before: IntArray? = null
            for (frame in pixels) {
                val part = changed(before, frame, width)
                val picture = BufferedImage(part.width, part.height, BufferedImage.TYPE_BYTE_INDEXED, model)
                for (y in 0 until part.height) for (x in 0 until part.width) {
                    picture.raster.setSample(x, y, 0, colours.getValue(frame[(part.y + y) * width + part.x + x]))
                }
                val about = writer.getDefaultImageMetadata(ImageTypeSpecifier(picture), null)
                describe(about, part, millis, first = before == null)
                writer.writeToSequence(IIOImage(picture, null, about), null)
                before = frame
            }
            writer.endWriteSequence()
        }
        writer.dispose()
        return out.toByteArray()
    }

    /** Every picture of it as a browser shows it. */
    fun read(gif: ByteArray): List<BufferedImage> {
        val reader = ImageIO.getImageReadersByFormatName("gif").next()
        ImageIO.createImageInputStream(ByteArrayInputStream(gif)).use { stream ->
            reader.input = stream
            var shown: BufferedImage? = null
            return List(reader.getNumImages(true)) { i ->
                val part = reader.read(i)
                val at = reader.getImageMetadata(i).getAsTree(IMAGE).child("ImageDescriptor")
                val whole = BufferedImage(shown?.width ?: part.width, shown?.height ?: part.height, BufferedImage.TYPE_INT_RGB)
                whole.createGraphics().apply {
                    shown?.let { drawImage(it, 0, 0, null) }
                    drawImage(part, at.getAttribute("imageLeftPosition").toInt(), at.getAttribute("imageTopPosition").toInt(), null)
                    dispose()
                }
                whole.also { shown = it }
            }
        }
    }

    private fun changed(before: IntArray?, now: IntArray, width: Int): java.awt.Rectangle {
        val height = now.size / width
        if (before == null) return java.awt.Rectangle(0, 0, width, height)
        var (left, top) = width to height
        var (right, bottom) = -1 to -1
        for (i in now.indices) if (before[i] != now[i]) {
            left = minOf(left, i % width); right = maxOf(right, i % width)
            top = minOf(top, i / width); bottom = maxOf(bottom, i / width)
        }
        // At the turning points nothing changes, but the time still has to pass.
        return if (right < 0) java.awt.Rectangle(0, 0, 1, 1) else java.awt.Rectangle(left, top, right - left + 1, bottom - top + 1)
    }

    private fun describe(about: IIOMetadata, part: java.awt.Rectangle, millis: Long, first: Boolean) {
        val root = about.getAsTree(IMAGE) as IIOMetadataNode
        root.child("ImageDescriptor").apply {
            setAttribute("imageLeftPosition", part.x.toString())
            setAttribute("imageTopPosition", part.y.toString())
        }
        root.child("GraphicControlExtension").apply {
            setAttribute("disposalMethod", "doNotDispose")
            setAttribute("userInputFlag", "FALSE")
            setAttribute("transparentColorFlag", "FALSE")
            setAttribute("delayTime", ((millis + 5) / 10).toString())
            setAttribute("transparentColorIndex", "0")
        }
        if (first) root.child("ApplicationExtensions").appendChild(
            IIOMetadataNode("ApplicationExtension").apply {
                setAttribute("applicationID", "NETSCAPE")
                setAttribute("authenticationCode", "2.0")
                userObject = byteArrayOf(1, 0, 0)
            },
        )
        about.setFromTree(IMAGE, root)
    }

    private fun org.w3c.dom.Node.child(name: String): IIOMetadataNode {
        var at = firstChild
        while (at != null) {
            if (at.nodeName == name) return at as IIOMetadataNode
            at = at.nextSibling
        }
        return IIOMetadataNode(name).also { appendChild(it) }
    }
}
