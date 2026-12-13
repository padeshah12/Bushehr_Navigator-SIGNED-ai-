package ir.bushehrnavigator.map.pack

import java.nio.ByteBuffer
import java.nio.ByteOrder

class PmtilesFormatException(message: String) : Exception(message)

/** The fixed 127-byte header of a PMTiles v3 archive. */
data class PmtilesHeader(
    val rootDirOffset: Long,
    val rootDirLength: Long,
    val metadataOffset: Long,
    val metadataLength: Long,
    val tileDataOffset: Long,
    val tileDataLength: Long,
    val addressedTiles: Long,
    val internalCompression: Int,
    val tileCompression: Int,
    val tileType: Int,
    val minZoom: Int,
    val maxZoom: Int,
    val bounds: GeoBounds
) {
    companion object {
        const val HEADER_SIZE = 127
        const val COMPRESSION_NONE = 1
        const val COMPRESSION_GZIP = 2
        const val TILE_TYPE_MVT = 1

        private val MAGIC = "PMTiles".toByteArray(Charsets.US_ASCII)

        /** Parses and sanity-checks the header against the real archive size. */
        fun parse(bytes: ByteArray, archiveSize: Long): PmtilesHeader {
            if (bytes.size < HEADER_SIZE) throw PmtilesFormatException("file is shorter than a PMTiles header")
            if (!bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
                throw PmtilesFormatException("missing PMTiles magic bytes")
            }
            val version = bytes[7].toInt() and 0xFF
            if (version != 3) throw PmtilesFormatException("unsupported PMTiles version $version (need 3)")

            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val header = PmtilesHeader(
                rootDirOffset = buffer.getLong(8),
                rootDirLength = buffer.getLong(16),
                metadataOffset = buffer.getLong(24),
                metadataLength = buffer.getLong(32),
                tileDataOffset = buffer.getLong(56),
                tileDataLength = buffer.getLong(64),
                addressedTiles = buffer.getLong(72),
                internalCompression = bytes[97].toInt() and 0xFF,
                tileCompression = bytes[98].toInt() and 0xFF,
                tileType = bytes[99].toInt() and 0xFF,
                minZoom = bytes[100].toInt() and 0xFF,
                maxZoom = bytes[101].toInt() and 0xFF,
                bounds = GeoBounds(
                    west = buffer.getInt(102) / E7,
                    south = buffer.getInt(106) / E7,
                    east = buffer.getInt(110) / E7,
                    north = buffer.getInt(114) / E7
                )
            )
            header.requireWithin(archiveSize)
            return header
        }

        private const val E7 = 10_000_000.0
    }

    private fun requireWithin(archiveSize: Long) {
        fun check(name: String, offset: Long, length: Long) {
            if (offset < 0 || length < 0 || offset > archiveSize || length > archiveSize - offset) {
                throw PmtilesFormatException("$name lies outside the file")
            }
        }
        check("root directory", rootDirOffset, rootDirLength)
        check("metadata", metadataOffset, metadataLength)
        check("tile data", tileDataOffset, tileDataLength)
        if (rootDirLength == 0L) throw PmtilesFormatException("empty root directory")
        if (addressedTiles <= 0L) throw PmtilesFormatException("archive addresses no tiles")
        if (minZoom > maxZoom) throw PmtilesFormatException("min zoom exceeds max zoom")
    }
}
