package com.example.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

/**
 * Firestore access for the Chitral Hub (roads, urgent help, seats, people away from home).
 * Only Cloud Firestore is used, so all of this works on the Spark plan.
 */
class FirestoreChitralRepository(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) {
    companion object {
        const val ROAD_REPORTS = "roadReports"
        const val HELP_CALLS = "helpCalls"
        const val RIDES = "rideOffers"
        const val HUB_MEMBERS = "hubMembers"
        const val BLOOD_DONORS = "madadBloodDonors"
        const val USERS = "users"
        const val NOTIFICATIONS = "notifications"
    }

    private val uid: String? get() = auth.currentUser?.uid

    // ---------------- Roads & weather ----------------

    suspend fun loadRoadReports(now: Long = System.currentTimeMillis()): Result<List<RoadReport>> = runCatching {
        val since = now - RoadStatusLogic.FRESH_WINDOW_MS * 2
        firestore.collection(ROAD_REPORTS)
            .whereGreaterThanOrEqualTo("createdAt", since)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(300)
            .get().await()
            .documents.mapNotNull { parseRoadReport(it) }
    }

    suspend fun addRoadReport(report: RoadReport): Result<RoadReport> = runCatching {
        val me = uid ?: error("Please sign in to report a road.")
        val ref = firestore.collection(ROAD_REPORTS).document()
        val saved = report.copy(id = ref.id, reporterId = me, confirmedBy = emptyList(), confirmCount = 0)
        ref.set(
            mapOf(
                "id" to ref.id,
                "route" to saved.route.name,
                "status" to saved.status.name,
                "cause" to saved.cause.name,
                "note" to saved.note.take(300),
                "place" to saved.place.take(80),
                "reporterId" to me,
                "reporterName" to saved.reporterName,
                "isOfficial" to saved.isOfficial,
                "confirmedBy" to emptyList<String>(),
                "confirmCount" to 0,
                "createdAt" to saved.createdAt
            )
        ).await()
        saved
    }

    /** "Still true": one confirmation per person. */
    suspend fun confirmRoadReport(reportId: String): Result<Unit> = runCatching {
        val me = uid ?: error("Please sign in first.")
        val ref = firestore.collection(ROAD_REPORTS).document(reportId)
        firestore.runTransaction { tx ->
            val snap = tx.get(ref)
            @Suppress("UNCHECKED_CAST")
            val confirmed = (snap.get("confirmedBy") as? List<String>).orEmpty()
            if (me !in confirmed) {
                val count = (snap.getLong("confirmCount") ?: 0L)
                tx.update(ref, mapOf("confirmedBy" to confirmed + me, "confirmCount" to count + 1))
            }
            null
        }.await()
    }

    suspend fun deleteRoadReport(reportId: String): Result<Unit> = runCatching {
        firestore.collection(ROAD_REPORTS).document(reportId).delete().await()
    }

    private fun parseRoadReport(doc: DocumentSnapshot): RoadReport? {
        val d = doc.data ?: return null
        val confirmed = (d["confirmedBy"] as? List<*>)?.filterIsInstance<String>().orEmpty()
        return RoadReport(
            id = doc.id,
            route = ChitralRoute.fromName(d["route"] as? String),
            status = RoadStatus.fromName(d["status"] as? String),
            cause = RoadCause.fromName(d["cause"] as? String),
            note = (d["note"] as? String).orEmpty(),
            place = (d["place"] as? String).orEmpty(),
            reporterId = (d["reporterId"] as? String).orEmpty(),
            reporterName = (d["reporterName"] as? String).orEmpty(),
            isOfficial = d["isOfficial"] as? Boolean ?: false,
            confirmedBy = confirmed,
            confirmCount = (d["confirmCount"] as? Number)?.toInt() ?: 0,
            createdAt = (d["createdAt"] as? Number)?.toLong() ?: 0L
        )
    }

    // ---------------- Urgent help calls ----------------

    suspend fun loadHelpCalls(now: Long = System.currentTimeMillis()): Result<List<HelpCall>> = runCatching {
        firestore.collection(HELP_CALLS)
            .whereGreaterThanOrEqualTo("createdAt", now - HelpCallLogic.ACTIVE_WINDOW_MS * 3)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(100)
            .get().await()
            .documents.mapNotNull { parseHelpCall(it) }
    }

    /**
     * Saves the call, then alerts people in the same area who switched on area alerts.
     * For a blood call it also alerts available donors in that area whose blood group fits.
     * Alerts are in-app notifications (no Cloud Functions on the Spark plan).
     */
    suspend fun createHelpCall(call: HelpCall, sender: User): Result<HelpCall> = runCatching {
        val me = uid ?: error("Please sign in to send an urgent call.")
        val recipients = linkedSetOf<String>()

        val members = firestore.collection(HUB_MEMBERS)
            .whereEqualTo("homeArea", call.area)
            .whereEqualTo("alertsForArea", true)
            .limit(HelpCallLogic.MAX_ALERTS_PER_CALL.toLong())
            .get().await()
        members.documents.forEach { doc -> doc.id.takeIf { it != me }?.let { recipients.add(it) } }

        if (call.type == HelpCallType.BLOOD && call.bloodGroup.isNotBlank()) {
            val donors = firestore.collection(BLOOD_DONORS)
                .whereEqualTo("isAvailable", true)
                .limit(300)
                .get().await()
            val areaKey = areaKeyword(call.area)
            donors.documents.forEach { doc ->
                val group = doc.getString("bloodGroup").orEmpty()
                val place = (doc.getString("city").orEmpty() + " " + doc.getString("area").orEmpty()).lowercase()
                val donorId = doc.getString("userId") ?: doc.id
                if (donorId != me && BloodCompatibility.canDonate(group, call.bloodGroup) &&
                    (areaKey.isBlank() || place.contains(areaKey))
                ) {
                    recipients.add(donorId)
                }
            }
        }

        val toAlert = recipients.take(HelpCallLogic.MAX_ALERTS_PER_CALL)
        val ref = firestore.collection(HELP_CALLS).document()
        val saved = call.copy(id = ref.id, requesterId = me, notifiedCount = toAlert.size)
        ref.set(
            mapOf(
                "id" to ref.id,
                "type" to saved.type.name,
                "area" to saved.area,
                "place" to saved.place.take(100),
                "details" to saved.details.take(500),
                "contactPhone" to saved.contactPhone.take(30),
                "bloodGroup" to saved.bloodGroup,
                "requesterId" to me,
                "requesterName" to saved.requesterName,
                "status" to "active",
                "notifiedCount" to saved.notifiedCount,
                "createdAt" to saved.createdAt
            )
        ).await()

        val message = buildString {
            append("URGENT in ${saved.area}: ${saved.type.title}")
            if (saved.bloodGroup.isNotBlank()) append(" (${saved.bloodGroup})")
            if (saved.place.isNotBlank()) append(" at ${saved.place}")
            append(". Open Chitral Hub > Help to respond.")
        }
        sendAlerts(toAlert, sender.copy(id = me), "help_call", message, "help_${ref.id}")
        saved
    }

    suspend fun resolveHelpCall(callId: String): Result<Unit> = runCatching {
        firestore.collection(HELP_CALLS).document(callId)
            .update(mapOf("status" to "resolved")).await()
    }

    private fun parseHelpCall(doc: DocumentSnapshot): HelpCall? {
        val d = doc.data ?: return null
        return HelpCall(
            id = doc.id,
            type = HelpCallType.fromName(d["type"] as? String),
            area = (d["area"] as? String).orEmpty(),
            place = (d["place"] as? String).orEmpty(),
            details = (d["details"] as? String).orEmpty(),
            contactPhone = (d["contactPhone"] as? String).orEmpty(),
            bloodGroup = (d["bloodGroup"] as? String).orEmpty(),
            requesterId = (d["requesterId"] as? String).orEmpty(),
            requesterName = (d["requesterName"] as? String).orEmpty(),
            status = (d["status"] as? String) ?: "active",
            notifiedCount = (d["notifiedCount"] as? Number)?.toInt() ?: 0,
            createdAt = (d["createdAt"] as? Number)?.toLong() ?: 0L
        )
    }

    /**
     * Alerts available donors whose blood group can give to the patient, in the request's city.
     * Used by the Madad Center blood request form. Returns how many donors were alerted.
     */
    suspend fun alertMatchingBloodDonors(
        patientGroup: String,
        city: String,
        hospital: String,
        sender: User
    ): Result<Int> = runCatching {
        val me = uid ?: error("Please sign in first.")
        val cityKey = areaKeyword(city)
        val donors = firestore.collection(BLOOD_DONORS)
            .whereEqualTo("isAvailable", true)
            .limit(300)
            .get().await()
        val recipients = donors.documents.mapNotNull { doc ->
            val group = doc.getString("bloodGroup").orEmpty()
            val place = (doc.getString("city").orEmpty() + " " + doc.getString("area").orEmpty()).lowercase()
            val donorId = doc.getString("userId") ?: doc.id
            donorId.takeIf {
                it != me && BloodCompatibility.canDonate(group, patientGroup) &&
                    (cityKey.isBlank() || place.contains(cityKey))
            }
        }.distinct().take(HelpCallLogic.MAX_ALERTS_PER_CALL)
        val message = "URGENT: $patientGroup blood needed at ${hospital.ifBlank { city }}. You are a matching donor. Open Madad Center > Blood Donors."
        sendAlerts(recipients, sender.copy(id = me), "blood_request", message, "blood_${System.currentTimeMillis()}")
        recipients.size
    }

    private fun areaKeyword(area: String): String =
        area.substringBefore("/").substringBefore("(").replace("City", "", ignoreCase = true).trim().lowercase()

    private suspend fun sendAlerts(
        recipientIds: List<String>,
        sender: User,
        type: String,
        message: String,
        idPrefix: String
    ) {
        if (recipientIds.isEmpty()) return
        val now = System.currentTimeMillis()
        recipientIds.chunked(9).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { recipientId ->
                val notificationId = "${idPrefix}_$recipientId"
                val ref = firestore.collection(USERS).document(recipientId)
                    .collection(NOTIFICATIONS).document(notificationId)
                batch.set(
                    ref,
                    mapOf(
                        "id" to notificationId,
                        "recipientId" to recipientId,
                        "senderId" to sender.id,
                        "senderName" to sender.name,
                        "senderUsername" to sender.handle,
                        "senderAvatarUrl" to sender.avatarUrl,
                        "type" to type,
                        "message" to message,
                        "targetPostId" to null,
                        "timestamp" to "Just now",
                        "timestampMs" to now,
                        "isRead" to false
                    )
                )
            }
            batch.commit().await()
        }
    }

    // ---------------- Seats (jeeps, vans) ----------------

    suspend fun loadRides(now: Long = System.currentTimeMillis()): Result<List<RideOffer>> = runCatching {
        firestore.collection(RIDES)
            .whereGreaterThanOrEqualTo("departAt", now - RideLogic.GRACE_AFTER_DEPARTURE_MS)
            .orderBy("departAt", Query.Direction.ASCENDING)
            .limit(200)
            .get().await()
            .documents.mapNotNull { parseRide(it) }
    }

    suspend fun createRide(ride: RideOffer): Result<RideOffer> = runCatching {
        val me = uid ?: error("Please sign in to post a ride.")
        val ref = firestore.collection(RIDES).document()
        val saved = ride.copy(id = ref.id, ownerId = me, status = "active")
        ref.set(
            mapOf(
                "id" to ref.id,
                "kind" to saved.kind.name,
                "fromPlace" to saved.fromPlace,
                "toPlace" to saved.toPlace,
                "departAt" to saved.departAt,
                "seats" to saved.seats,
                "farePerSeat" to saved.farePerSeat.take(30),
                "vehicle" to saved.vehicle,
                "contactPhone" to saved.contactPhone.take(30),
                "note" to saved.note.take(300),
                "ownerId" to me,
                "ownerName" to saved.ownerName,
                "ownerHandle" to saved.ownerHandle,
                "ownerAvatarUrl" to saved.ownerAvatarUrl,
                "status" to "active",
                "createdAt" to saved.createdAt
            )
        ).await()
        saved
    }

    suspend fun setRideStatus(rideId: String, status: String): Result<Unit> = runCatching {
        firestore.collection(RIDES).document(rideId).update(mapOf("status" to status)).await()
    }

    private fun parseRide(doc: DocumentSnapshot): RideOffer? {
        val d = doc.data ?: return null
        return RideOffer(
            id = doc.id,
            kind = RideKind.fromName(d["kind"] as? String),
            fromPlace = (d["fromPlace"] as? String).orEmpty(),
            toPlace = (d["toPlace"] as? String).orEmpty(),
            departAt = (d["departAt"] as? Number)?.toLong() ?: 0L,
            seats = (d["seats"] as? Number)?.toInt() ?: 1,
            farePerSeat = (d["farePerSeat"] as? String).orEmpty(),
            vehicle = (d["vehicle"] as? String).orEmpty(),
            contactPhone = (d["contactPhone"] as? String).orEmpty(),
            note = (d["note"] as? String).orEmpty(),
            ownerId = (d["ownerId"] as? String).orEmpty(),
            ownerName = (d["ownerName"] as? String).orEmpty(),
            ownerHandle = (d["ownerHandle"] as? String).orEmpty(),
            ownerAvatarUrl = (d["ownerAvatarUrl"] as? String).orEmpty(),
            status = (d["status"] as? String) ?: "active",
            createdAt = (d["createdAt"] as? Number)?.toLong() ?: 0L
        )
    }

    // ---------------- Hub profile & people away from home ----------------

    suspend fun getMember(userId: String): Result<HubMember?> = runCatching {
        val doc = firestore.collection(HUB_MEMBERS).document(userId).get().await()
        if (doc.exists()) parseMember(doc) else null
    }

    suspend fun saveMember(member: HubMember): Result<HubMember> = runCatching {
        val me = uid ?: error("Please sign in first.")
        val saved = member.copy(userId = me, updatedAt = System.currentTimeMillis())
        firestore.collection(HUB_MEMBERS).document(me).set(
            mapOf(
                "userId" to me,
                "name" to saved.name,
                "handle" to saved.handle,
                "avatarUrl" to saved.avatarUrl,
                "homeVillage" to saved.homeVillage.trim().take(60),
                "homeVillageKey" to saved.homeVillage.trim().lowercase().take(60),
                "homeArea" to saved.homeArea,
                "livingAway" to saved.livingAway,
                "livingIn" to saved.livingIn.trim().take(60),
                "profession" to saved.profession.trim().take(60),
                "about" to saved.about.trim().take(200),
                "alertsForArea" to saved.alertsForArea,
                "updatedAt" to saved.updatedAt
            ),
            SetOptions.merge()
        ).await()
        saved
    }

    suspend fun loadMembersAway(): Result<List<HubMember>> = runCatching {
        firestore.collection(HUB_MEMBERS)
            .whereEqualTo("livingAway", true)
            .limit(500)
            .get().await()
            .documents.mapNotNull { parseMember(it) }
            .sortedByDescending { it.updatedAt }
    }

    private fun parseMember(doc: DocumentSnapshot): HubMember? {
        val d = doc.data ?: return null
        return HubMember(
            userId = (d["userId"] as? String) ?: doc.id,
            name = (d["name"] as? String).orEmpty(),
            handle = (d["handle"] as? String).orEmpty(),
            avatarUrl = (d["avatarUrl"] as? String).orEmpty(),
            homeVillage = (d["homeVillage"] as? String).orEmpty(),
            homeArea = (d["homeArea"] as? String).orEmpty(),
            livingAway = d["livingAway"] as? Boolean ?: false,
            livingIn = (d["livingIn"] as? String).orEmpty(),
            profession = (d["profession"] as? String).orEmpty(),
            about = (d["about"] as? String).orEmpty(),
            alertsForArea = d["alertsForArea"] as? Boolean ?: true,
            updatedAt = (d["updatedAt"] as? Number)?.toLong() ?: 0L
        )
    }

    // ---------------- Voice posts in Khowar ----------------

    suspend fun loadVoicePosts(language: PostLanguage?): Result<List<VoicePostRow>> = runCatching {
        var q: Query = firestore.collection("posts").whereEqualTo("type", PostType.VOICE.name)
        if (language != null) q = q.whereEqualTo("language", language.code)
        q.limit(100).get().await().documents.mapNotNull { doc ->
            val d = doc.data ?: return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            val media = (d["mediaUrls"] as? List<String>).orEmpty()
            if (media.isEmpty() || d["isModeratedHidden"] == true) return@mapNotNull null
            VoicePostRow(
                id = doc.id,
                authorId = (d["authorId"] as? String).orEmpty(),
                authorName = (d["authorName"] as? String).orEmpty(),
                authorAvatarUrl = (d["authorAvatarUrl"] as? String).orEmpty(),
                text = (d["text"] as? String).orEmpty(),
                audioUrl = media.first(),
                durationSec = (d["voiceDurationSec"] as? Number)?.toInt() ?: 0,
                language = PostLanguage.fromCode(d["language"] as? String),
                timestamp = (d["timestamp"] as? Number)?.toLong() ?: 0L
            )
        }.sortedByDescending { it.timestamp }
    }
}

data class VoicePostRow(
    val id: String,
    val authorId: String,
    val authorName: String,
    val authorAvatarUrl: String,
    val text: String,
    val audioUrl: String,
    val durationSec: Int,
    val language: PostLanguage?,
    val timestamp: Long
)
