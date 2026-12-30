package com.amesingularity.snipjpeg.jni

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.amesingularity.snipjpeg.jni.JpegTestSupport.Segment
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class NativeBridgeTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val testContext = instrumentation.context
    private val context = instrumentation.targetContext
    private val tempFiles = mutableListOf<File>()

    @After
    fun cleanup() {
        tempFiles.forEach { it.delete() }
        tempFiles.clear()
    }

    private fun asset(name: String): ByteArray =
        testContext.assets.open(name).use { it.readBytes() }

    private fun tempFile(name: String, bytes: ByteArray? = null): File {
        val dir = File(context.cacheDir, "native-test").apply { mkdirs() }
        val f = File(dir, name)
        if (bytes != null) f.writeBytes(bytes)
        tempFiles += f
        return f
    }

    private fun readOrientation(payload: ByteArray): Int {
        val jpeg = JpegTestSupport.injectSegments(
            asset("baseline_64x64.jpg"),
            Segment(0xE1, payload),
        )
        val f = tempFile("orientation.jpg", jpeg)
        val info = NativeBridge.readInfo(f.path)
        assertNotNull(info)
        return info!![5]
    }

    @Test
    fun readInfo_reportsBaselineHeader() {
        val f = tempFile("baseline.jpg", asset("baseline_64x64.jpg"))
        val info = NativeBridge.readInfo(f.path)
        assertNotNull(info)
        info!!
        assertEquals(64, info[0])
        assertEquals(64, info[1])
        assertEquals(16, info[2])
        assertEquals(16, info[3])
        assertEquals(0, info[4])
        assertEquals(1, info[5])
        assertEquals(0, info[6])
        assertTrue(info[7] >= 0)
    }

    @Test
    fun readInfo_reportsProgressiveFlag() {
        val f = tempFile("progressive.jpg", asset("progressive_64x64.jpg"))
        val info = NativeBridge.readInfo(f.path)
        assertNotNull(info)
        info!!
        assertEquals(64, info[0])
        assertEquals(64, info[1])
        assertEquals(1, info[4])
        assertEquals(1, info[5])
    }

    @Test
    fun readInfo_readsExifBetweenProgressiveScans() {
        val jpeg = JpegTestSupport.injectSegmentsBetweenScans(
            asset("progressive_64x64.jpg"),
            Segment(0xE1, JpegTestSupport.exifOrientationPayload(6)),
            Segment(0xFE, "between-scans".toByteArray(Charsets.US_ASCII)),
        )
        val f = tempFile("progressive_between_scans.jpg", jpeg)
        val info = NativeBridge.readInfo(f.path)
        assertNotNull(info)
        assertEquals(6, info!![5])
    }

    @Test
    fun readInfo_returnsNullForNonJpeg() {
        val f = tempFile("not.jpg", "not a jpeg".toByteArray())
        assertNull(NativeBridge.readInfo(f.path))
        assertNull(NativeBridge.readInfo(File(context.cacheDir, "missing.jpg").path))
    }

    @Test
    fun readInfo_parsesShortOrientationInBothByteOrders() {
        for (little in listOf(true, false)) {
            for (orientation in 1..8) {
                val payload = JpegTestSupport.exifOrientationPayload(
                    orientation.toLong(),
                    littleEndian = little,
                    type = 3,
                )
                assertEquals(
                    "little=$little orientation=$orientation",
                    orientation,
                    readOrientation(payload),
                )
            }
        }
    }

    @Test
    fun readInfo_parsesLongOrientationInBothByteOrders() {
        for (little in listOf(true, false)) {
            for (orientation in 1..8) {
                val payload = JpegTestSupport.exifOrientationPayload(
                    orientation.toLong(),
                    littleEndian = little,
                    type = 4,
                )
                assertEquals(
                    "little=$little orientation=$orientation",
                    orientation,
                    readOrientation(payload),
                )
            }
        }
    }

    @Test
    fun readInfo_normalizesOutOfRangeOrientationToOne() {
        for (value in listOf(0L, 9L, 65535L)) {
            assertEquals(
                "SHORT value=$value",
                1,
                readOrientation(JpegTestSupport.exifOrientationPayload(value, type = 3)),
            )
        }
        for (value in listOf(0L, 9L, 0x10000L)) {
            assertEquals(
                "LONG value=$value",
                1,
                readOrientation(JpegTestSupport.exifOrientationPayload(value, type = 4)),
            )
        }
    }

    @Test
    fun readInfo_malformedExifFallsBackToOne() {
        val malformed = listOf(
            "truncated" to JpegTestSupport.rawExif(0x49, 0x49, 42, 0, 8, 0),
            "bad-endian" to JpegTestSupport.rawExif(0x58, 0x58, 0, 0, 8, 0, 0, 0, 0, 0),
            "bad-magic" to JpegTestSupport.rawExif(0x49, 0x49, 43, 0, 8, 0, 0, 0, 0, 0),
            "header-only" to JpegTestSupport.rawExif(0x49, 0x49, 42, 0, 8, 0, 0, 0),
            "ifd0-overflow" to JpegTestSupport.exifOrientationPayload(
                6,
                ifd0Offset = 0xFFFFFFFFL,
            ),
            "ifd0-out-of-range" to JpegTestSupport.exifOrientationPayload(
                6,
                ifd0Offset = 1000,
            ),
            "truncated-entry" to JpegTestSupport.rawExif(
                0x49, 0x49, 42, 0, 8, 0, 0, 0,
                1, 0, 0xFF, 0xFF, 0, 0,
            ),
            "huge-count" to JpegTestSupport.rawExif(
                0x49, 0x49, 42, 0, 8, 0, 0, 0,
                0xFF, 0xFF,
                0x11, 0x01, 3, 0, 1, 0, 0, 0, 0, 0, 0, 0,
            ),
        )
        for ((name, payload) in malformed) {
            assertEquals(name, 1, readOrientation(payload))
        }
    }

    @Test
    fun readInfo_usesLastExifWhenMultipleApp1Exist() {
        val jpeg = JpegTestSupport.injectSegments(
            asset("baseline_64x64.jpg"),
            Segment(0xE1, JpegTestSupport.exifOrientationPayload(3)),
            Segment(0xE1, JpegTestSupport.exifOrientationPayload(6)),
        )
        val f = tempFile("multi_exif.jpg", jpeg)
        val info = NativeBridge.readInfo(f.path)
        assertNotNull(info)
        assertEquals(6, info!![5])
    }

    @Test
    fun crop_producesDecodableLosslessRegion() {
        // 4:4:4 (iMCU 8x8) を使い、クロマアップサンプリングの境界差を避けて復号画素を比較する
        val src = tempFile("crop_src.jpg", asset("baseline444_64x64.jpg"))
        val dst = tempFile("crop_dst.jpg")
        assertEquals(0, NativeBridge.crop(src.path, dst.path, 16, 16, 32, 32, true))

        val info = NativeBridge.readInfo(dst.path)
        assertNotNull(info)
        assertEquals(32, info!![0])
        assertEquals(32, info[1])
        assertEquals(1, info[4])

        val srcBmp = BitmapFactory.decodeFile(src.path)
        val dstBmp = BitmapFactory.decodeFile(dst.path)
        assertNotNull(srcBmp)
        assertNotNull(dstBmp)
        val expected = Bitmap.createBitmap(srcBmp!!, 16, 16, 32, 32)
        assertTrue("cropped pixels differ from source region", expected.sameAs(dstBmp!!))
    }

    @Test
    fun crop_emitsProgressiveJpeg() {
        val src = tempFile("prog_src.jpg", asset("baseline_64x64.jpg"))
        val dst = tempFile("prog_dst.jpg")
        assertEquals(0, NativeBridge.crop(src.path, dst.path, 0, 0, 32, 32, true))

        val segments = JpegTestSupport.parseSegments(dst.readBytes())
        assertTrue("output has no SOF2", segments.any { it.marker == 0xC2 })
    }

    @Test
    fun crop_preservesMetadataAndUpdatesExifDimensions() {
        val xmp = "http://ns.adobe.com/xap/1.0/".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(0) +
            "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/>".toByteArray(Charsets.UTF_8)
        val icc = "ICC_PROFILE".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(0, 1, 1) +
            ByteArray(16) { (it + 1).toByte() }
        val nonIccApp2 = "MPF".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(0) +
            "test-app2-payload".toByteArray(Charsets.US_ASCII)
        val com = "snipjpeg-comment".toByteArray(Charsets.US_ASCII)
        val exif = JpegTestSupport.exifWithDimensionsAndThumbnail(64, 64)

        val srcBytes = JpegTestSupport.injectSegments(
            asset("baseline_64x64.jpg"),
            Segment(0xE1, exif),
            Segment(0xE1, xmp),
            Segment(0xE2, icc),
            Segment(0xE2, nonIccApp2),
            Segment(0xFE, com),
        )
        val src = tempFile("meta_src.jpg", srcBytes)
        val dst = tempFile("meta_dst.jpg")
        assertEquals(0, NativeBridge.crop(src.path, dst.path, 16, 16, 32, 32, true))

        val out = dst.readBytes()
        val exifSegments = JpegTestSupport.segmentsWithMarker(out, 0xE1)
            .filter { JpegTestSupport.startsWith(it.payload, JpegTestSupport.exifPrefix) }
        assertEquals("Exif APP1 count", 1, exifSegments.size)
        val outExif = exifSegments.single().payload

        assertEquals(1L, JpegTestSupport.readExifTag(outExif, 0x0112))
        assertEquals(32L, JpegTestSupport.readExifTag(outExif, 0x0100))
        assertEquals(32L, JpegTestSupport.readExifTag(outExif, 0x0101))
        assertEquals(
            32L,
            JpegTestSupport.readExifTag(outExif, 0xA002, followExifIfd = true),
        )
        assertEquals(
            32L,
            JpegTestSupport.readExifTag(outExif, 0xA003, followExifIfd = true),
        )
        assertEquals(0L, JpegTestSupport.readExifNextIfdOffset(outExif))
        assertFalse(
            "thumbnail bytes remain",
            JpegTestSupport.containsBytes(outExif, JpegTestSupport.thumbnailMarker),
        )

        val app1 = JpegTestSupport.segmentsWithMarker(out, 0xE1)
        assertTrue("XMP APP1 not preserved", app1.any { it.payload.contentEquals(xmp) })
        val app2 = JpegTestSupport.segmentsWithMarker(out, 0xE2)
        assertTrue("ICC APP2 not preserved", app2.any { it.payload.contentEquals(icc) })
        assertTrue("non-ICC APP2 not preserved", app2.any { it.payload.contentEquals(nonIccApp2) })
        val comSegments = JpegTestSupport.segmentsWithMarker(out, 0xFE)
        assertTrue("COM not preserved", comSegments.any { it.payload.contentEquals(com) })
    }

    @Test
    fun crop_preservesMetadataBetweenProgressiveScans() {
        val exif = JpegTestSupport.exifWithDimensionsAndThumbnail(64, 64)
        val icc = "ICC_PROFILE".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(0, 1, 1) +
            ByteArray(16) { (it + 1).toByte() }
        val com = "between-scans-comment".toByteArray(Charsets.US_ASCII)
        val srcBytes = JpegTestSupport.injectSegmentsBetweenScans(
            asset("progressive_64x64.jpg"),
            Segment(0xE1, exif),
            Segment(0xE2, icc),
            Segment(0xFE, com),
        )
        val src = tempFile("progressive_meta_src.jpg", srcBytes)
        val dst = tempFile("progressive_meta_dst.jpg")
        assertEquals(0, NativeBridge.crop(src.path, dst.path, 16, 16, 32, 32, true))

        val out = dst.readBytes()
        val exifSegments = JpegTestSupport.segmentsWithMarker(out, 0xE1)
            .filter { JpegTestSupport.startsWith(it.payload, JpegTestSupport.exifPrefix) }
        assertEquals("Exif APP1 count", 1, exifSegments.size)
        val outExif = exifSegments.single().payload
        assertEquals(32L, JpegTestSupport.readExifTag(outExif, 0x0100))
        assertEquals(32L, JpegTestSupport.readExifTag(outExif, 0x0101))
        assertEquals(
            32L,
            JpegTestSupport.readExifTag(outExif, 0xA002, followExifIfd = true),
        )
        assertEquals(
            32L,
            JpegTestSupport.readExifTag(outExif, 0xA003, followExifIfd = true),
        )
        assertEquals(0L, JpegTestSupport.readExifNextIfdOffset(outExif))
        assertFalse(
            "thumbnail bytes remain",
            JpegTestSupport.containsBytes(outExif, JpegTestSupport.thumbnailMarker),
        )
        val app2 = JpegTestSupport.segmentsWithMarker(out, 0xE2)
        assertTrue("ICC APP2 between scans not preserved", app2.any { it.payload.contentEquals(icc) })
        val comSegments = JpegTestSupport.segmentsWithMarker(out, 0xFE)
        assertTrue("COM between scans not preserved", comSegments.any { it.payload.contentEquals(com) })
    }

    @Test
    fun crop_dropsAllMetadataWhenKeepMetadataFalse() {
        val xmp = "http://ns.adobe.com/xap/1.0/".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(0) +
            "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/>".toByteArray(Charsets.UTF_8)
        val icc = "ICC_PROFILE".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(0, 1, 1) +
            ByteArray(16) { (it + 1).toByte() }
        val com = "snipjpeg-comment".toByteArray(Charsets.US_ASCII)
        val exif = JpegTestSupport.exifWithDimensionsAndThumbnail(64, 64)

        val srcBytes = JpegTestSupport.injectSegments(
            asset("baseline_64x64.jpg"),
            Segment(0xE1, exif),
            Segment(0xE1, xmp),
            Segment(0xE2, icc),
            Segment(0xFE, com),
        )
        val src = tempFile("drop_meta_src.jpg", srcBytes)
        val dst = tempFile("drop_meta_dst.jpg")
        assertEquals(0, NativeBridge.crop(src.path, dst.path, 16, 16, 32, 32, false))

        // 注入した APP1（Exif / XMP）・APP2（ICC）・COM はすべて出力されない
        // （エンコーダ自体は APP1/APP2/COM を出力しないため 0 件で検証できる）
        val out = dst.readBytes()
        assertEquals("APP1 should be dropped", 0, JpegTestSupport.segmentsWithMarker(out, 0xE1).size)
        assertEquals("APP2 should be dropped", 0, JpegTestSupport.segmentsWithMarker(out, 0xE2).size)
        assertEquals("COM should be dropped", 0, JpegTestSupport.segmentsWithMarker(out, 0xFE).size)
    }

    @Test
    fun crop_failsForMissingSource() {
        val missing = File(context.cacheDir, "missing_source.jpg").apply { delete() }
        val dst = tempFile("missing_dst.jpg")
        assertNotEquals(0, NativeBridge.crop(missing.path, dst.path, 0, 0, 16, 16, true))
    }
}
