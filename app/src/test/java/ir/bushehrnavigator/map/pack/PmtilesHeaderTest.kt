package ir.bushehrnavigator.map.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class PmtilesHeaderTest {
    private val tiles = File(SamplePackageFixture.original, "tiles.pmtiles")
    private val headBytes = tiles.readBytes().copyOf(PmtilesHeader.HEADER_SIZE)

    @Test
    fun readsTheSampleArchiveHeader() {
        val header = PmtilesHeader.parse(headBytes, tiles.length())
        assertEquals(PmtilesHeader.TILE_TYPE_MVT, header.tileType)
        assertEquals(PmtilesHeader.COMPRESSION_GZIP, header.tileCompression)
        assertEquals(0, header.minZoom)
        assertEquals(10, header.maxZoom)
        assertTrue(header.addressedTiles > 0)
        assertTrue(header.bounds.isValid)
    }

    @Test
    fun rejectsWrongMagic() {
        val bad = headBytes.copyOf().also { it[0] = 'X'.code.toByte() }
        assertRejected(bad, tiles.length())
    }

    @Test
    fun rejectsUnsupportedVersion() {
        val bad = headBytes.copyOf().also { it[7] = 2 }
        assertRejected(bad, tiles.length())
    }

    @Test
    fun rejectsTruncatedHeader() {
        assertRejected(headBytes.copyOf(60), tiles.length())
    }

    @Test
    fun rejectsArchiveSmallerThanItsOwnDirectories() {
        assertRejected(headBytes, 200L)
    }

    private fun assertRejected(bytes: ByteArray, size: Long) {
        try {
            PmtilesHeader.parse(bytes, size)
            fail("expected PmtilesFormatException")
        } catch (_: PmtilesFormatException) {
        }
    }
}
