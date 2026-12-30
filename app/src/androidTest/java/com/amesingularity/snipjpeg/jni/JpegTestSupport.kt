package com.amesingularity.snipjpeg.jni

import java.io.ByteArrayOutputStream

/**
 * ネイティブテスト用の JPEG セグメント操作ヘルパー。
 * 最小の JPEG フィクスチャへ APPn/COM を注入し、出力セグメントを解析する。
 */
internal object JpegTestSupport {

    data class Segment(val marker: Int, val payload: ByteArray)

    val exifPrefix: ByteArray = byteArrayOf(0x45, 0x78, 0x69, 0x66, 0, 0)

    val thumbnailMarker: ByteArray = "THUMBNAIL-DATA!!".toByteArray(Charsets.US_ASCII)

    private fun u8(b: ByteArray, i: Int): Int = b[i].toInt() and 0xFF

    private fun insertSegments(
        jpeg: ByteArray,
        insertAt: Int,
        segments: Array<out Segment>,
    ): ByteArray {
        val out = ByteArrayOutputStream(jpeg.size + segments.sumOf { it.payload.size + 4 })
        out.write(jpeg, 0, insertAt)
        for (seg in segments) {
            out.write(0xFF)
            out.write(seg.marker)
            val len = seg.payload.size + 2
            out.write((len shr 8) and 0xFF)
            out.write(len and 0xFF)
            out.write(seg.payload)
        }
        out.write(jpeg, insertAt, jpeg.size - insertAt)
        return out.toByteArray()
    }

    /** SOI の直後（先頭が APP0 ならその直後）に APPn/COM セグメントを挿入する。 */
    fun injectSegments(jpeg: ByteArray, vararg segments: Segment): ByteArray {
        require(jpeg.size >= 4 && u8(jpeg, 0) == 0xFF && u8(jpeg, 1) == 0xD8)
        var insertAt = 2
        // JFIF APP0 がある場合はその直後に入れ、APP0 を先頭に保つ
        if (jpeg.size >= 6 && u8(jpeg, 2) == 0xFF && u8(jpeg, 3) == 0xE0) {
            val len = (u8(jpeg, 4) shl 8) or u8(jpeg, 5)
            if (len >= 2 && 4 + len <= jpeg.size) insertAt = 4 + len
        }
        return insertSegments(jpeg, insertAt, segments)
    }

    /** 最初のスキャンと2番目のスキャンの間に APPn/COM セグメントを挿入する。 */
    fun injectSegmentsBetweenScans(jpeg: ByteArray, vararg segments: Segment): ByteArray {
        require(jpeg.size >= 4 && u8(jpeg, 0) == 0xFF && u8(jpeg, 1) == 0xD8)
        val scanOffsets = mutableListOf<Int>()
        for (i in 2 until (jpeg.size - 1)) {
            // 有効な JPEG のエントロピーデータでは FF は FF00 に stuffing される
            if (u8(jpeg, i) == 0xFF && u8(jpeg, i + 1) == 0xDA) scanOffsets += i
        }
        require(scanOffsets.size >= 2) { "2 scans are required" }
        return insertSegments(jpeg, scanOffsets[1], segments)
    }

    /** SOI 以降、SOS (0xDA) までに現れるマーカーセグメントを列挙する。 */
    fun parseSegments(jpeg: ByteArray): List<Segment> {
        val result = mutableListOf<Segment>()
        var pos = 2
        while (pos < jpeg.size) {
            if (u8(jpeg, pos) != 0xFF) break
            while (pos < jpeg.size && u8(jpeg, pos) == 0xFF) pos++
            if (pos >= jpeg.size) break
            val marker = u8(jpeg, pos++)
            if (marker == 0x00) continue
            if (marker == 0xD9 || marker == 0xDA) break
            if (marker == 0x01 || marker in 0xD0..0xD7) continue
            if (pos + 2 > jpeg.size) break
            val len = (u8(jpeg, pos) shl 8) or u8(jpeg, pos + 1)
            if (len < 2 || pos + len > jpeg.size) break
            result += Segment(marker, jpeg.copyOfRange(pos + 2, pos + len))
            pos += len
        }
        return result
    }

    fun segmentsWithMarker(jpeg: ByteArray, marker: Int): List<Segment> =
        parseSegments(jpeg).filter { it.marker == marker }

    fun startsWith(data: ByteArray, prefix: ByteArray): Boolean =
        data.size >= prefix.size && prefix.indices.all { data[it] == prefix[it] }

    fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty()) return true
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }

    fun exifFromTiff(tiff: ByteArray): ByteArray = exifPrefix + tiff

    fun rawExif(vararg bytes: Int): ByteArray = exifPrefix + ByteArray(bytes.size) { bytes[it].toByte() }

    private fun ByteArrayOutputStream.writeU16(v: Int, little: Boolean) {
        if (little) {
            write(v and 0xFF)
            write((v shr 8) and 0xFF)
        } else {
            write((v shr 8) and 0xFF)
            write(v and 0xFF)
        }
    }

    private fun ByteArrayOutputStream.writeU32(v: Long, little: Boolean) {
        if (little) {
            write((v and 0xFF).toInt())
            write(((v shr 8) and 0xFF).toInt())
            write(((v shr 16) and 0xFF).toInt())
            write(((v shr 24) and 0xFF).toInt())
        } else {
            write(((v shr 24) and 0xFF).toInt())
            write(((v shr 16) and 0xFF).toInt())
            write(((v shr 8) and 0xFF).toInt())
            write((v and 0xFF).toInt())
        }
    }

    /** Orientation タグのみを持つ最小の Exif APP1 ペイロードを生成する。 */
    fun exifOrientationPayload(
        orientation: Long,
        littleEndian: Boolean = true,
        type: Int = 3,
        ifd0Offset: Long = 8,
    ): ByteArray {
        val tiff = ByteArrayOutputStream()
        if (littleEndian) {
            tiff.write('I'.code)
            tiff.write('I'.code)
        } else {
            tiff.write('M'.code)
            tiff.write('M'.code)
        }
        tiff.writeU16(42, littleEndian)
        tiff.writeU32(ifd0Offset, littleEndian)
        tiff.writeU16(1, littleEndian)
        tiff.writeU16(0x0112, littleEndian)
        tiff.writeU16(type, littleEndian)
        tiff.writeU32(1, littleEndian)
        if (type == 3) {
            tiff.writeU16(orientation.toInt(), littleEndian)
            tiff.writeU16(0, littleEndian)
        } else {
            tiff.writeU32(orientation, littleEndian)
        }
        tiff.writeU32(0, littleEndian)
        return exifFromTiff(tiff.toByteArray())
    }

    /**
     * IFD0（Orientation / ImageWidth / ImageLength / ExifIFD ポインタ）、
     * ExifIFD（PixelXDimension / PixelYDimension）、任意で IFD1 サムネイルを持つ EXIF。
     */
    fun exifWithDimensionsAndThumbnail(
        width: Int,
        height: Int,
        orientation: Int = 1,
        littleEndian: Boolean = true,
        withThumbnail: Boolean = true,
    ): ByteArray {
        val ifd0Offset = 8
        val ifd0Size = 2 + 4 * 12 + 4
        val exifIfdOffset = ifd0Offset + ifd0Size
        val exifIfdSize = 2 + 2 * 12 + 4
        val ifd1Offset = exifIfdOffset + exifIfdSize
        val ifd1Size = 2 + 3 * 12 + 4
        val thumbOffset = ifd1Offset + ifd1Size

        val tiff = ByteArrayOutputStream()
        if (littleEndian) {
            tiff.write('I'.code)
            tiff.write('I'.code)
        } else {
            tiff.write('M'.code)
            tiff.write('M'.code)
        }
        tiff.writeU16(42, littleEndian)
        tiff.writeU32(ifd0Offset.toLong(), littleEndian)

        fun entry(tag: Int, type: Int, count: Long, valueShort: Int? = null, valueLong: Long? = null) {
            tiff.writeU16(tag, littleEndian)
            tiff.writeU16(type, littleEndian)
            tiff.writeU32(count, littleEndian)
            if (type == 3) {
                tiff.writeU16(valueShort ?: 0, littleEndian)
                tiff.writeU16(0, littleEndian)
            } else {
                tiff.writeU32(valueLong ?: 0L, littleEndian)
            }
        }

        // IFD0
        tiff.writeU16(4, littleEndian)
        entry(0x0112, 3, 1, valueShort = orientation)
        entry(0x0100, 3, 1, valueShort = width)
        entry(0x0101, 3, 1, valueShort = height)
        entry(0x8769, 4, 1, valueLong = exifIfdOffset.toLong())
        tiff.writeU32(if (withThumbnail) ifd1Offset.toLong() else 0L, littleEndian)

        // ExifIFD
        tiff.writeU16(2, littleEndian)
        entry(0xA002, 3, 1, valueShort = width)
        entry(0xA003, 3, 1, valueShort = height)
        tiff.writeU32(0L, littleEndian)

        // IFD1 (thumbnail)
        if (withThumbnail) {
            tiff.writeU16(3, littleEndian)
            entry(0x0103, 3, 1, valueShort = 6)
            entry(0x0201, 4, 1, valueLong = thumbOffset.toLong())
            entry(0x0202, 4, 1, valueLong = thumbnailMarker.size.toLong())
            tiff.writeU32(0L, littleEndian)
            tiff.write(thumbnailMarker)
        }
        return exifFromTiff(tiff.toByteArray())
    }

    private fun readU16(b: ByteArray, off: Int, little: Boolean): Int =
        if (little) (u8(b, off)) or (u8(b, off + 1) shl 8)
        else (u8(b, off) shl 8) or u8(b, off + 1)

    private fun readU32(b: ByteArray, off: Int, little: Boolean): Long =
        if (little) {
            (u8(b, off).toLong()) or
                (u8(b, off + 1).toLong() shl 8) or
                (u8(b, off + 2).toLong() shl 16) or
                (u8(b, off + 3).toLong() shl 24)
        } else {
            (u8(b, off).toLong() shl 24) or
                (u8(b, off + 1).toLong() shl 16) or
                (u8(b, off + 2).toLong() shl 8) or
                u8(b, off + 3).toLong()
        }

    private fun tiffOf(payload: ByteArray): ByteArray = payload.copyOfRange(6, payload.size)

    private fun isLittle(tiff: ByteArray): Boolean =
        tiff.size >= 2 && tiff[0] == 'I'.code.toByte() && tiff[1] == 'I'.code.toByte()

    /** EXIF ペイロードの IFD0（followExifIfd=true なら ExifIFD も）からタグ値を読む。 */
    fun readExifTag(payload: ByteArray, tag: Int, followExifIfd: Boolean = false): Long? {
        val tiff = tiffOf(payload)
        if (tiff.size < 14) return null
        val little = isLittle(tiff)
        val ifd0 = readU32(tiff, 4, little).toInt()
        if (ifd0 < 0 || ifd0 + 2 > tiff.size) return null
        var exifIfd = 0L

        fun scan(offset: Int): Long? {
            val count = readU16(tiff, offset, little)
            for (i in 0 until count) {
                val e = offset + 2 + i * 12
                if (e + 12 > tiff.size) return null
                val t = readU16(tiff, e, little)
                if (t == 0x8769) exifIfd = readU32(tiff, e + 8, little)
                if (t != tag) continue
                return when (readU16(tiff, e + 2, little)) {
                    3 -> readU16(tiff, e + 8, little).toLong()
                    4 -> readU32(tiff, e + 8, little)
                    else -> null
                }
            }
            return null
        }

        scan(ifd0)?.let { return it }
        if (followExifIfd && exifIfd != 0L && exifIfd + 2 <= tiff.size) {
            return scan(exifIfd.toInt())
        }
        return null
    }

    /** EXIF ペイロードの IFD0 に記録された next IFD オフセットを返す。 */
    fun readExifNextIfdOffset(payload: ByteArray): Long {
        val tiff = tiffOf(payload)
        val little = isLittle(tiff)
        val ifd0 = readU32(tiff, 4, little).toInt()
        val count = readU16(tiff, ifd0, little)
        return readU32(tiff, ifd0 + 2 + count * 12, little)
    }
}
