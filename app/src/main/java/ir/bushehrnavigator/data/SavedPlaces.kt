package ir.bushehrnavigator.data

import org.json.JSONArray
import org.json.JSONObject

/** Saved places are stored with their coordinates, so they open on the map without the index. */
data class SavedPlace(
    val osmId: String,
    val name: String,
    val categoryKey: String,
    val city: String,
    val latitude: Double,
    val longitude: Double
) {
    /** Stable identity: the OSM id, or name plus rounded position for records without one. */
    val id: String get() = osmId.ifBlank { "$name@${"%.5f".format(java.util.Locale.ROOT, latitude)},${"%.5f".format(java.util.Locale.ROOT, longitude)}" }

    fun toPlace() = OfflinePlace(
        name = name, category = categoryKey, city = city, latitude = latitude, longitude = longitude,
        osmId = osmId, categoryKey = categoryKey
    )

    companion object {
        fun from(place: OfflinePlace): SavedPlace? {
            val lat = place.latitude ?: return null
            val lon = place.longitude ?: return null
            return SavedPlace(place.osmId, place.name, place.categoryKey, place.city, lat, lon)
        }
    }
}

object SavedPlacesCodec {
    fun encode(list: List<SavedPlace>): String = JSONArray().also { array ->
        list.forEach {
            array.put(JSONObject().put("osmId", it.osmId).put("name", it.name).put("categoryKey", it.categoryKey)
                .put("city", it.city).put("lat", it.latitude).put("lon", it.longitude))
        }
    }.toString()

    fun decode(text: String?): List<SavedPlace> {
        if (text.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                if (!o.has("lat") || !o.has("lon") || o.optString("name").isBlank()) return@mapNotNull null
                SavedPlace(o.optString("osmId"), o.getString("name"), o.optString("categoryKey"), o.optString("city"), o.getDouble("lat"), o.getDouble("lon"))
            }
        }.getOrDefault(emptyList())
    }

    /** Adds the place, or removes it when it is already saved. */
    fun toggle(list: List<SavedPlace>, place: SavedPlace): List<SavedPlace> =
        if (list.any { it.id == place.id }) list.filterNot { it.id == place.id } else list + place
}
