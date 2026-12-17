package ir.bushehrnavigator.data

/** One Explore row: a Persian title and the raw OSM category keys it stands for (as written by the importer). */
data class ExploreItem(val titleFa: String, val keys: List<String>)

data class ExploreGroup(val titleFa: String, val items: List<ExploreItem>)

object PlaceCategories {
    val groups: List<ExploreGroup> = listOf(
        ExploreGroup("غذا و نوشیدنی", listOf(
            ExploreItem("رستوران و فست‌فود", listOf("amenity:restaurant", "amenity:fast_food", "amenity:food_court")),
            ExploreItem("کافه و قهوه‌خانه", listOf("amenity:cafe")),
            ExploreItem("نانوایی و شیرینی", listOf("shop:bakery", "shop:pastry", "shop:confectionery"))
        )),
        ExploreGroup("خرید", listOf(
            ExploreItem("خواربار و سوپرمارکت", listOf("shop:supermarket", "shop:convenience", "shop:greengrocer", "shop:grocery", "shop:butcher")),
            ExploreItem("مراکز خرید و بازار", listOf("shop:mall", "shop:department_store", "amenity:marketplace")),
            ExploreItem("پوشاک", listOf("shop:clothes", "shop:shoes", "shop:fabric")),
            ExploreItem("موبایل و لوازم برقی", listOf("shop:mobile_phone", "shop:electronics", "shop:computer"))
        )),
        ExploreGroup("خدمات", listOf(
            ExploreItem("پمپ بنزین", listOf("amenity:fuel")),
            ExploreItem("بیمارستان و درمانگاه", listOf("amenity:hospital", "amenity:clinic", "amenity:doctors", "healthcare:hospital", "healthcare:clinic")),
            ExploreItem("داروخانه", listOf("amenity:pharmacy", "healthcare:pharmacy")),
            ExploreItem("پارکینگ", listOf("amenity:parking")),
            ExploreItem("بانک و خودپرداز", listOf("amenity:bank", "amenity:atm")),
            ExploreItem("هتل و اقامتگاه", listOf("tourism:hotel", "tourism:guest_house", "tourism:motel", "tourism:hostel", "tourism:apartment")),
            ExploreItem("کارواش و تعمیرگاه", listOf("amenity:car_wash", "shop:car_repair", "shop:car")),
            ExploreItem("پست", listOf("amenity:post_office", "amenity:post_box"))
        )),
        ExploreGroup("گردش و تفریح", listOf(
            ExploreItem("پارک و فضای سبز", listOf("leisure:park", "leisure:garden", "leisure:playground")),
            ExploreItem("جاذبه و موزه", listOf("tourism:attraction", "tourism:museum", "tourism:viewpoint", "tourism:artwork")),
            ExploreItem("ورزش", listOf("leisure:pitch", "leisure:sports_centre", "leisure:stadium", "leisure:fitness_centre")),
            ExploreItem("مسجد و اماکن مذهبی", listOf("amenity:place_of_worship"))
        )),
        ExploreGroup("آموزش و دولتی", listOf(
            ExploreItem("مدرسه و دانشگاه", listOf("amenity:school", "amenity:university", "amenity:college", "amenity:kindergarten")),
            ExploreItem("اداره و نهاد دولتی", listOf("office:government", "amenity:townhall", "amenity:police", "amenity:fire_station"))
        )),
        ExploreGroup("حمل‌ونقل", listOf(
            ExploreItem("فرودگاه و ترمینال", listOf("aeroway:aerodrome", "amenity:bus_station", "railway:station", "public_transport:station")),
            ExploreItem("بندر و اسکله", listOf("amenity:ferry_terminal", "leisure:marina"))
        ))
    )

    private val labels = mapOf(
        "place:city" to "شهر", "place:town" to "شهر کوچک", "place:village" to "روستا", "place:hamlet" to "آبادی",
        "place:suburb" to "محله", "place:island" to "جزیره", "place:neighbourhood" to "محله", "road" to "جاده یا خیابان", "other" to "مکان"
    )

    /** Persian label for a raw category key; falls back to the Explore title that contains it, then the raw key. */
    fun labelFa(key: String): String =
        labels[key]
            ?: groups.flatMap { it.items }.firstOrNull { key in it.keys }?.titleFa
            ?: prefixLabels[key.substringBefore(':')]
            ?: "مکان"

    // Never show a raw English tag to the user: an unlisted category falls back to its family.
    private val prefixLabels = mapOf(
        "place" to "محل", "amenity" to "خدمات", "shop" to "فروشگاه", "tourism" to "گردشگری", "leisure" to "تفریح",
        "office" to "اداره و دفتر", "craft" to "کارگاه", "aeroway" to "فرودگاه", "railway" to "راه‌آهن",
        "emergency" to "اورژانس", "healthcare" to "درمانی", "public_transport" to "حمل‌ونقل"
    )
}
