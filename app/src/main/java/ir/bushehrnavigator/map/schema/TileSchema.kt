package ir.bushehrnavigator.map.schema

/**
 * Contract between the street package builder (Planetiler's OpenMapTiles profile) and the app.
 *
 * Search and routing will read roads and places from the rendered vector tiles through these
 * types, so the layer and property names live in one place. Nothing here invents data: a
 * feature that lacks a recognised class maps to null or OTHER instead of a guess.
 */
object TileSchema {
    const val LAYER_TRANSPORTATION = "transportation"
    const val LAYER_TRANSPORTATION_NAME = "transportation_name"
    const val LAYER_PLACE = "place"
    const val LAYER_POI = "poi"

    const val KEY_CLASS = "class"
    const val KEY_NAME = "name"
    const val KEY_NAME_EN = "name_en"
    const val KEY_NAME_LATIN = "name:latin"
    const val KEY_ONEWAY = "oneway"
    const val KEY_BRUNNEL = "brunnel"
    const val KEY_RANK = "rank"
    const val KEY_REF = "ref"
}

/** Road classes as published in the OpenMapTiles `transportation` layer. */
enum class RoadClass(val wire: String, val carAccessible: Boolean) {
    MOTORWAY("motorway", true),
    TRUNK("trunk", true),
    PRIMARY("primary", true),
    SECONDARY("secondary", true),
    TERTIARY("tertiary", true),
    MINOR("minor", true),
    SERVICE("service", true),
    TRACK("track", false),
    PATH("path", false),
    OTHER("other", false);

    companion object {
        fun fromWire(value: String?): RoadClass = entries.firstOrNull { it.wire == value } ?: OTHER
    }
}

enum class Brunnel { BRIDGE, TUNNEL, FORD }

/** A road segment read from a tile. Not a routing edge: routing needs the separate graph layer. */
data class RoadFeature(
    val roadClass: RoadClass,
    val name: String?,
    val latinName: String?,
    val ref: String?,
    val oneway: Boolean,
    val brunnel: Brunnel?
)

/** Settlement kinds as published in the OpenMapTiles `place` layer. */
enum class PlaceKind(val wire: String) {
    CITY("city"),
    TOWN("town"),
    VILLAGE("village"),
    HAMLET("hamlet"),
    SUBURB("suburb"),
    NEIGHBOURHOOD("neighbourhood"),
    ISLAND("island");

    companion object {
        fun fromWire(value: String?): PlaceKind? = entries.firstOrNull { it.wire == value }
    }
}

data class PlaceFeature(
    val kind: PlaceKind,
    val name: String,
    val latinName: String?,
    val rank: Int?
)

/** Converts raw tile feature properties into domain objects. Pure, so it is unit tested. */
object TileFeatureMapper {

    fun road(properties: Map<String, Any?>): RoadFeature? {
        val rawClass = properties.text(TileSchema.KEY_CLASS) ?: return null
        return RoadFeature(
            roadClass = RoadClass.fromWire(rawClass),
            name = properties.text(TileSchema.KEY_NAME),
            latinName = properties.text(TileSchema.KEY_NAME_LATIN) ?: properties.text(TileSchema.KEY_NAME_EN),
            ref = properties.text(TileSchema.KEY_REF),
            oneway = properties.flag(TileSchema.KEY_ONEWAY),
            brunnel = when (properties.text(TileSchema.KEY_BRUNNEL)) {
                "bridge" -> Brunnel.BRIDGE
                "tunnel" -> Brunnel.TUNNEL
                "ford" -> Brunnel.FORD
                else -> null
            }
        )
    }

    /** Places without a recognised kind or a name are dropped: they cannot be searched or shown. */
    fun place(properties: Map<String, Any?>): PlaceFeature? {
        val kind = PlaceKind.fromWire(properties.text(TileSchema.KEY_CLASS)) ?: return null
        val name = properties.text(TileSchema.KEY_NAME) ?: return null
        return PlaceFeature(
            kind = kind,
            name = name,
            latinName = properties.text(TileSchema.KEY_NAME_LATIN) ?: properties.text(TileSchema.KEY_NAME_EN),
            rank = (properties[TileSchema.KEY_RANK] as? Number)?.toInt()
        )
    }

    private fun Map<String, Any?>.text(key: String): String? =
        (this[key] as? String)?.trim()?.takeIf { it.isNotEmpty() }

    private fun Map<String, Any?>.flag(key: String): Boolean = when (val value = this[key]) {
        is Boolean -> value
        is Number -> value.toInt() == 1
        is String -> value == "1" || value.equals("true", ignoreCase = true)
        else -> false
    }
}
