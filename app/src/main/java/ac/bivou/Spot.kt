package ac.bivou

import org.maplibre.android.geometry.LatLng

enum class Category {
    Shelter,
    Camping,
    Water,
    Toilet,
    Shower,
    Food,
    Fruit,
    Power,
    Wifi,
    Picnic,
    Parking,
    ;

    val id = name.lowercase()
}

data class Place(
    val categories: List<Category>,
    val water: String?,
    val shelter: String?,
    val free: Boolean?,
    val sources: String?,
)

data class Spot(
    val position: LatLng,
    val title: String? = null,
    val detail: String = "",
    val kind: String = "place",
    val place: Place? = null,
)
