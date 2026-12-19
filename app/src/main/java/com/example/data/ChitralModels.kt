package com.example.data

/**
 * Chitral Hub data models.
 *
 * Built for villagers in remote Chitral on weak internet:
 *  - Road and weather status reported by the community (and official warnings by admins)
 *  - Urgent help calls sent to people who opted in for their area
 *  - Jeep / van seats between Chitral and Peshawar, Islamabad and the valleys
 *  - Chitralis living away from home, linked to their home village
 *
 * Everything here lives in Cloud Firestore only, so it works on the free Spark plan
 * (no Cloud Functions needed).
 */

/** Main roads and passes people ask about. */
enum class ChitralRoute(val title: String, val urdu: String) {
    LOWARI_TUNNEL("Lowari Tunnel (Dir – Chitral)", "لواری ٹنل"),
    CHITRAL_DROSH("Chitral – Drosh – Arandu road", "چترال دروش روڈ"),
    CHITRAL_BOONI("Chitral – Booni road", "چترال بونی روڈ"),
    BOONI_MASTUJ("Booni – Mastuj road", "بونی مستوج روڈ"),
    SHANDUR_PASS("Shandur Pass (Mastuj – Gilgit)", "شندور ٹاپ"),
    YARKHOON_BROGHIL("Mastuj – Yarkhoon – Broghil road", "یارخون بروغل روڈ"),
    TORKHOW_MULKHOW("Torkhow / Mulkhow road", "تورکھو موڑکھو روڈ"),
    GARAM_CHASHMA("Chitral – Garam Chashma (Lotkoh)", "گرم چشمہ روڈ"),
    KALASH_VALLEYS("Ayun – Kalash valleys road", "کالاش ویلی روڈ"),
    OTHER("Other road", "دوسری سڑک");

    companion object {
        fun fromName(name: String?): ChitralRoute =
            values().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: OTHER
    }
}

enum class RoadStatus(val title: String, val urdu: String) {
    OPEN("Open", "کھلی ہے"),
    SLOW("Slow / one-way", "آہستہ / یک طرفہ"),
    CLOSED("Closed", "بند ہے");

    companion object {
        fun fromName(name: String?): RoadStatus =
            values().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: OPEN
    }
}

enum class RoadCause(val title: String, val urdu: String) {
    NONE("Clear", "صاف"),
    SNOW("Snow", "برف"),
    LANDSLIDE("Landslide", "لینڈ سلائیڈ"),
    FLOOD("Flood / high water", "سیلاب"),
    ACCIDENT("Accident", "حادثہ"),
    REPAIR("Road works", "مرمت"),
    RAIN("Heavy rain", "تیز بارش"),
    OTHER("Other", "دیگر");

    companion object {
        fun fromName(name: String?): RoadCause =
            values().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: OTHER
    }
}

data class RoadReport(
    val id: String,
    val route: ChitralRoute,
    val status: RoadStatus,
    val cause: RoadCause,
    val note: String = "",
    val place: String = "",
    val reporterId: String,
    val reporterName: String,
    val isOfficial: Boolean = false,
    val confirmedBy: List<String> = emptyList(),
    val confirmCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

/** What the Roads screen shows for one route: the newest report that is still fresh. */
data class RouteSummary(
    val route: ChitralRoute,
    val latest: RoadReport?,
    val reportsLast24h: Int
)

object RoadStatusLogic {
    /** Reports older than this are treated as stale and the route shows "No recent report". */
    const val FRESH_WINDOW_MS: Long = 24L * 60 * 60 * 1000

    /**
     * Latest fresh report per route. An official report beats a community report made
     * in the same hour, so a warning from the admins is never hidden by one villager's post.
     */
    fun summarize(reports: List<RoadReport>, now: Long = System.currentTimeMillis()): List<RouteSummary> {
        val fresh = reports.filter { now - it.createdAt in 0..FRESH_WINDOW_MS }
        return ChitralRoute.values().map { route ->
            val forRoute = fresh.filter { it.route == route }
            val latest = forRoute.maxWithOrNull(
                compareBy<RoadReport> { it.createdAt / (60 * 60 * 1000) }
                    .thenBy { if (it.isOfficial) 1 else 0 }
                    .thenBy { it.createdAt }
            )
            RouteSummary(route = route, latest = latest, reportsLast24h = forRoute.size)
        }
    }

    fun ageLabel(createdAt: Long, now: Long = System.currentTimeMillis()): String {
        val minutes = ((now - createdAt) / 60_000L).coerceAtLeast(0)
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> "$minutes min ago"
            minutes < 24 * 60 -> "${minutes / 60} h ago"
            else -> "${minutes / (24 * 60)} days ago"
        }
    }
}

/** Areas of Chitral used for urgent help calls and for finding people from home. */
object ChitralAreas {
    val all: List<String> = listOf(
        "Chitral City",
        "Drosh",
        "Arandu",
        "Ayun",
        "Kalash Valleys",
        "Garam Chashma / Lotkoh",
        "Kosht / Mulkhow",
        "Torkhow",
        "Booni",
        "Reshun",
        "Mastuj",
        "Laspur",
        "Yarkhoon",
        "Broghil",
        "Lower Chitral (other)",
        "Upper Chitral (other)"
    )
}

enum class HelpCallType(val title: String, val urdu: String) {
    BLOOD("Blood needed", "خون کی ضرورت"),
    PATIENT_TRANSPORT("Patient needs transport", "مریض کے لیے گاڑی"),
    ACCIDENT("Accident", "حادثہ"),
    MISSING_PERSON("Missing person", "لاپتہ شخص"),
    FIRE("Fire", "آگ"),
    FLOOD("Flood / landslide", "سیلاب / لینڈ سلائیڈ"),
    OTHER("Other emergency", "دوسری ایمرجنسی");

    companion object {
        fun fromName(name: String?): HelpCallType =
            values().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: OTHER
    }
}

data class HelpCall(
    val id: String,
    val type: HelpCallType,
    val area: String,
    val place: String,
    val details: String,
    val contactPhone: String,
    val bloodGroup: String = "",
    val requesterId: String,
    val requesterName: String,
    val status: String = "active", // "active", "resolved"
    val notifiedCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
) {
    val isActive: Boolean
        get() = status == "active" && System.currentTimeMillis() - createdAt < HelpCallLogic.ACTIVE_WINDOW_MS
}

object HelpCallLogic {
    /** An urgent call stays on screen for 24 hours unless the requester marks it solved earlier. */
    const val ACTIVE_WINDOW_MS: Long = 24L * 60 * 60 * 1000

    /** A person can send one new urgent call every 30 minutes, to keep alerts meaningful. */
    const val COOLDOWN_MS: Long = 30L * 60 * 1000

    /** At most this many people are alerted per call. */
    const val MAX_ALERTS_PER_CALL: Int = 100

    fun canSendNewCall(lastCallAt: Long, now: Long = System.currentTimeMillis()): Boolean =
        lastCallAt <= 0L || now - lastCallAt >= COOLDOWN_MS
}

/** Blood group compatibility: which donor groups can give to a patient group. */
object BloodCompatibility {
    val groups = listOf("A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-")

    fun donorGroupsFor(patientGroup: String): List<String> = when (patientGroup.trim().uppercase()) {
        "O-" -> listOf("O-")
        "O+" -> listOf("O+", "O-")
        "A-" -> listOf("A-", "O-")
        "A+" -> listOf("A+", "A-", "O+", "O-")
        "B-" -> listOf("B-", "O-")
        "B+" -> listOf("B+", "B-", "O+", "O-")
        "AB-" -> listOf("AB-", "A-", "B-", "O-")
        "AB+" -> groups
        else -> emptyList()
    }

    fun canDonate(donorGroup: String, patientGroup: String): Boolean =
        donorGroup.trim().uppercase() in donorGroupsFor(patientGroup)
}

enum class RideKind(val title: String, val urdu: String) {
    OFFER("Seats available", "سیٹیں دستیاب"),
    REQUEST("Looking for a seat", "سیٹ چاہیے");

    companion object {
        fun fromName(name: String?): RideKind =
            values().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: OFFER
    }
}

object RidePlaces {
    val all: List<String> = listOf(
        "Chitral City", "Drosh", "Booni", "Mastuj", "Garam Chashma", "Ayun",
        "Yarkhoon", "Torkhow", "Mulkhow", "Laspur",
        "Peshawar", "Islamabad / Rawalpindi", "Dir", "Timergara", "Gilgit", "Karachi", "Lahore"
    )
    val vehicles: List<String> = listOf("Jeep", "Van / Hiace", "Car", "Coaster / Bus", "Pickup")
}

data class RideOffer(
    val id: String,
    val kind: RideKind,
    val fromPlace: String,
    val toPlace: String,
    val departAt: Long,
    val seats: Int,
    val farePerSeat: String = "",
    val vehicle: String = "",
    val contactPhone: String,
    val note: String = "",
    val ownerId: String,
    val ownerName: String,
    val ownerHandle: String = "",
    val ownerAvatarUrl: String = "",
    val status: String = "active", // "active", "full", "cancelled"
    val createdAt: Long = System.currentTimeMillis()
)

object RideLogic {
    /** Rides stay listed until 6 hours after departure, then drop off the list. */
    const val GRACE_AFTER_DEPARTURE_MS: Long = 6L * 60 * 60 * 1000

    fun isUpcoming(ride: RideOffer, now: Long = System.currentTimeMillis()): Boolean =
        ride.status == "active" && ride.departAt + GRACE_AFTER_DEPARTURE_MS >= now

    fun matches(ride: RideOffer, from: String?, to: String?): Boolean {
        val fromOk = from.isNullOrBlank() || ride.fromPlace.equals(from, ignoreCase = true)
        val toOk = to.isNullOrBlank() || ride.toPlace.equals(to, ignoreCase = true)
        return fromOk && toOk
    }
}

/**
 * A person's Chitral Hub profile: their home village and area, where they live now,
 * and whether they want urgent help alerts for their area.
 * Stored at hubMembers/{uid}.
 */
data class HubMember(
    val userId: String,
    val name: String,
    val handle: String = "",
    val avatarUrl: String = "",
    val homeVillage: String = "",
    val homeArea: String = "",
    val livingAway: Boolean = false,
    val livingIn: String = "",
    val profession: String = "",
    val about: String = "",
    val alertsForArea: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toUser(): User = User(
        id = userId,
        name = name,
        handle = handle,
        avatarUrl = avatarUrl,
        location = livingIn
    )
}

/** Languages a post can be tagged with, so people can find posts in their own language. */
enum class PostLanguage(val code: String, val title: String) {
    KHOWAR("khw", "Khowar"),
    URDU("ur", "Urdu"),
    ENGLISH("en", "English");

    companion object {
        fun fromCode(code: String?): PostLanguage? =
            values().firstOrNull { it.code.equals(code, ignoreCase = true) || it.name.equals(code, ignoreCase = true) }
    }
}
