package com.example.xrimageviewer

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import com.example.stereoviewer.Projection
import com.example.stereoviewer.StereoImages
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class ImageMetadata(val projection: Projection? = null, val mpo: Bitmap? = null)

private const val MAX_MPO_BYTES = 50 * 1024 * 1024
private val XMP_PREFIX = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray()
private val MPF_PREFIX = byteArrayOf(0x4d, 0x50, 0x46, 0)

internal fun readImageMetadata(resolver: ContentResolver, uri: Uri, mpo: Boolean): ImageMetadata {
    val source = resolver.openInputStream(uri) ?: return ImageMetadata()
    return source.buffered().use { raw ->
        try {
            if (mpo) {
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (output.size() <= MAX_MPO_BYTES) {
                    val read = raw.read(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                }
                val bytes = output.toByteArray()
                if (bytes.size > MAX_MPO_BYTES) return@use ImageMetadata()
                val pair = scanJpeg(DataInputStream(ByteArrayInputStream(bytes))).mpEntries ?: return@use ImageMetadata()
                val left = decodeMpoEye(bytes, pair.first) ?: return@use ImageMetadata()
                try {
                    val right = decodeMpoEye(bytes, pair.second) ?: return@use ImageMetadata()
                    try {
                        ImageMetadata(mpo = StereoImages.combine(left, right, 0, 0))
                    } finally { right.recycle() }
                } finally { left.recycle() }
            } else ImageMetadata(projection = scanJpeg(DataInputStream(raw)).projection)
        } catch (_: IOException) {
            ImageMetadata()
        } catch (_: IllegalArgumentException) {
            ImageMetadata()
        }
    }
}

private data class MpoEye(val offset: Int, val size: Int)
private data class JpegMetadata(val projection: Projection? = null, val mpEntries: Pair<MpoEye, MpoEye>? = null)

private fun decodeMpoEye(bytes: ByteArray, eye: MpoEye): Bitmap? {
    val (offset, size) = eye
    if (size < 2 || offset < 0 || offset.toLong() + size > bytes.size) return null
    if (bytes[offset] != 0xff.toByte() || bytes[offset + 1] != 0xd8.toByte()) return null
    return StereoImages.decode(ImageDecoder.createSource(ByteBuffer.wrap(bytes, offset, size).slice()), maxEdge = 1536)
}

private fun scanJpeg(input: DataInputStream): JpegMetadata {
    if (input.readUnsignedShort() != 0xffd8) return JpegMetadata()
    var position = 2
    var result = JpegMetadata()
    while (position < 1024 * 1024) {
        if (input.readUnsignedByte() != 0xff) break
        var marker = input.readUnsignedByte()
        position += 2
        while (marker == 0xff) { marker = input.readUnsignedByte(); position++ }
        if (marker == 0xda || marker == 0xd9 || marker == 0) break
        if (marker == 1 || marker in 0xd0..0xd7) continue
        val length = input.readUnsignedShort() - 2
        position += 2
        if (length < 0) break
        if (marker == 0xe1 || marker == 0xe2) {
            val field = ByteArray(length)
            input.readFully(field)
            when {
                marker == 0xe1 && field.startsWith(XMP_PREFIX) -> {
                    val xmp = field.decodeToString(XMP_PREFIX.size)
                    result = result.copy(projection = gpanoProjection(xmp) ?: result.projection)
                }
                marker == 0xe2 && field.startsWith(MPF_PREFIX) -> {
                    result = result.copy(mpEntries = mpEntries(field, position + MPF_PREFIX.size))
                }
            }
        } else {
            var remaining = length
            while (remaining > 0) {
                val skipped = input.skipBytes(remaining)
                if (skipped == 0) throw EOFException()
                remaining -= skipped
            }
        }
        position += length
    }
    return result
}

private fun ByteArray.startsWith(prefix: ByteArray) = size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

internal fun gpanoProjection(xmp: String): Projection? {
    if (!xmp.contains("http://ns.google.com/photos/1.0/panorama/")) return null
    fun field(name: String): String? {
        val key = "GPano:" + name
        return Regex("""\b$key\s*=\s*["']([^"']+)["']""").find(xmp)?.groupValues?.get(1)
            ?: Regex("<$key>([^<]+)</$key>").find(xmp)?.groupValues?.get(1)
    }
    if (field("ProjectionType")?.trim() != "equirectangular") return null
    val width = field("FullPanoWidthPixels")?.trim()?.toIntOrNull() ?: return null
    val height = field("FullPanoHeightPixels")?.trim()?.toIntOrNull() ?: return null
    if (width <= 0 || height <= 0 || width.toLong() != 2L * height) return null
    if (field("CroppedAreaImageWidthPixels")?.trim()?.toIntOrNull() != width ||
        field("CroppedAreaImageHeightPixels")?.trim()?.toIntOrNull() != height) return null
    if (field("CroppedAreaLeftPixels")?.trim()?.toIntOrNull() != 0 ||
        field("CroppedAreaTopPixels")?.trim()?.toIntOrNull() != 0) return null
    return Projection.VR360
}

private fun mpEntries(field: ByteArray, tiffFilePosition: Int): Pair<MpoEye, MpoEye>? {
    val tiff = ByteBuffer.wrap(field, MPF_PREFIX.size, field.size - MPF_PREFIX.size).slice()
    if (tiff.remaining() < 8) return null
    tiff.order(when (tiff.getShort(0).toInt()) {
        0x4949 -> ByteOrder.LITTLE_ENDIAN
        0x4d4d -> ByteOrder.BIG_ENDIAN
        else -> return null
    })
    if (tiff.getShort(2).toInt() != 42) return null
    val directory = tiff.getInt(4)
    if (directory !in 8..tiff.limit() - 2) return null
    val count = tiff.getShort(directory).toInt() and 0xffff
    if (directory + 2L + count * 12L > tiff.limit()) return null
    var imageCount = 0
    var table = -1
    for (i in 0 until count) {
        val offset = directory + 2 + i * 12
        val tag = tiff.getShort(offset).toInt() and 0xffff
        val type = tiff.getShort(offset + 2).toInt()
        val units = tiff.getInt(offset + 4)
        if (tag == 0xb001 && type == 4 && units == 1) imageCount = tiff.getInt(offset + 8)
        if (tag == 0xb002 && type == 7 && units == 32) table = tiff.getInt(offset + 8)
    }
    if (imageCount != 2 || table !in 0..tiff.limit() - 32) return null
    val firstSize = tiff.getInt(table + 4)
    if (firstSize <= 0 || tiff.getInt(table + 8) != 0) return null
    val secondOffset = tiffFilePosition.toLong() + (tiff.getInt(table + 24).toLong() and 0xffffffffL)
    if (secondOffset < firstSize || secondOffset > MAX_MPO_BYTES) return null
    return MpoEye(0, firstSize) to MpoEye(secondOffset.toInt(), tiff.getInt(table + 20))
}
