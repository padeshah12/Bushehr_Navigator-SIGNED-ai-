package ir.bushehrnavigator.routing

import kotlin.math.roundToInt

/** Persian display text for route numbers, failures and maneuver rows. Pure functions, unit-tested on the JVM. */
object RouteFormat {
    fun digits(text: String): String = buildString {
        for (c in text) append(if (c in '0'..'9') '۰' + (c - '0') else if (c == '.') '٫' else c)
    }

    fun distance(meters: Double): String = digits(
        when {
            meters < 1.0 -> "0 متر"
            meters < 100.0 -> "${meters.roundToInt()} متر"
            meters < 1000.0 -> "${(meters / 10.0).roundToInt() * 10} متر"
            meters < 100_000.0 -> "${"%.1f".format(java.util.Locale.ROOT, meters / 1000.0)} کیلومتر"
            else -> "${(meters / 1000.0).roundToInt()} کیلومتر"
        }
    )

    fun duration(seconds: Double): String {
        if (seconds < 60.0) return digits("کمتر از 1 دقیقه")
        val minutes = (seconds / 60.0).roundToInt()
        if (minutes < 60) return digits("$minutes دقیقه")
        val hours = minutes / 60
        val rest = minutes % 60
        return digits(if (rest == 0) "$hours ساعت" else "$hours ساعت و $rest دقیقه")
    }

    fun failure(failure: RouteFailure): String = when (failure.kind) {
        RouteFailureKind.NO_GRAPH -> failure.detail.ifBlank { "گراف مسیریابی در دسترس نیست." }
        RouteFailureKind.INVALID_INPUT -> "ورودی مسیریابی معتبر نیست."
        RouteFailureKind.NO_ROAD_NEAR -> "نزدیک مبدأ یا مقصد جادهٔ شناخته‌شده‌ای در داده‌های آفلاین نیست."
        RouteFailureKind.NO_ROUTE -> "مسیری بین این دو نقطه پیدا نشد."
        RouteFailureKind.ENGINE_ERROR -> "موتور مسیریابی خطا داد؛ دوباره تلاش کنید."
    }

    private val ordinals = listOf("اول", "دوم", "سوم", "چهارم", "پنجم", "ششم", "هفتم", "هشتم", "نهم", "دهم")

    /** A Persian row for the route list. Not the voice text: the voice layer will build its own from the structured maneuver. */
    fun maneuver(m: Maneuver): String {
        val name = m.streetNames.firstOrNull()?.takeIf { it.isNotBlank() }
        val onName = if (name != null) " در «$name»" else ""
        val toName = if (name != null) " و در «$name» ادامه دهید" else ""
        return when (m.type) {
            ManeuverType.START, ManeuverType.START_RIGHT, ManeuverType.START_LEFT -> "حرکت کنید$onName"
            ManeuverType.DESTINATION -> "به مقصد رسیدید"
            ManeuverType.DESTINATION_RIGHT -> "به مقصد رسیدید؛ مقصد سمت راست است"
            ManeuverType.DESTINATION_LEFT -> "به مقصد رسیدید؛ مقصد سمت چپ است"
            ManeuverType.SLIGHT_RIGHT -> "کمی به راست بپیچید$toName"
            ManeuverType.RIGHT -> "به راست بپیچید$toName"
            ManeuverType.SHARP_RIGHT -> "به‌شدت به راست بپیچید$toName"
            ManeuverType.SLIGHT_LEFT -> "کمی به چپ بپیچید$toName"
            ManeuverType.LEFT -> "به چپ بپیچید$toName"
            ManeuverType.SHARP_LEFT -> "به‌شدت به چپ بپیچید$toName"
            ManeuverType.U_TURN_LEFT, ManeuverType.U_TURN_RIGHT -> "دوربرگردان کنید$onName"
            ManeuverType.ROUNDABOUT_ENTER -> {
                val exit = m.roundaboutExit
                if (exit == null) "وارد میدان شوید"
                else "وارد میدان شوید و از خروجی ${ordinals.getOrNull(exit - 1) ?: digits("شمارهٔ $exit")} خارج شوید"
            }
            ManeuverType.ROUNDABOUT_EXIT -> "از میدان خارج شوید" + if (name != null) " به «$name»" else ""
            ManeuverType.STAY_RIGHT -> "سمت راست بمانید$toName"
            ManeuverType.STAY_LEFT -> "سمت چپ بمانید$toName"
            ManeuverType.STAY_STRAIGHT -> "مستقیم بمانید$toName"
            ManeuverType.RAMP_STRAIGHT, ManeuverType.RAMP_RIGHT, ManeuverType.RAMP_LEFT -> "وارد رمپ شوید$onName"
            ManeuverType.EXIT_RIGHT -> "از خروجی سمت راست خارج شوید$onName"
            ManeuverType.EXIT_LEFT -> "از خروجی سمت چپ خارج شوید$onName"
            ManeuverType.MERGE -> "ادغام شوید$onName"
            ManeuverType.FERRY_ENTER, ManeuverType.FERRY_EXIT -> "عبور با کشتی"
            ManeuverType.BECOMES, ManeuverType.CONTINUE, ManeuverType.UNKNOWN -> "ادامه دهید$onName"
        }
    }
}
