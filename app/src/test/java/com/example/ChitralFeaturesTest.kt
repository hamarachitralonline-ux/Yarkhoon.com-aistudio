package com.example

import com.example.data.BloodCompatibility
import com.example.data.ChitralRoute
import com.example.data.HelpCallLogic
import com.example.data.MarketplaceCategory
import com.example.data.MediaCompressor
import com.example.data.PostLanguage
import com.example.data.PostType
import com.example.data.RideKind
import com.example.data.RideLogic
import com.example.data.RideOffer
import com.example.data.RoadCause
import com.example.data.RoadReport
import com.example.data.RoadStatus
import com.example.data.RoadStatusLogic
import com.example.data.HubMember
import com.example.ui.ChitralHubUiState
import com.example.ui.screens.departureMillis
import com.example.ui.screens.villageTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ChitralFeaturesTest {

    private val hour = 60L * 60 * 1000
    private val now = 1_800_000_000_000L

    private fun report(
        id: String,
        route: ChitralRoute = ChitralRoute.LOWARI_TUNNEL,
        status: RoadStatus = RoadStatus.OPEN,
        createdAt: Long = now,
        official: Boolean = false
    ) = RoadReport(
        id = id, route = route, status = status, cause = RoadCause.NONE,
        reporterId = "u_$id", reporterName = "Member", isOfficial = official, createdAt = createdAt
    )

    // ---------------- Roads ----------------

    @Test
    fun routeSummaryUsesNewestFreshReport() {
        val reports = listOf(
            report("old", status = RoadStatus.CLOSED, createdAt = now - 5 * hour),
            report("new", status = RoadStatus.OPEN, createdAt = now - 1 * hour)
        )
        val lowari = RoadStatusLogic.summarize(reports, now).first { it.route == ChitralRoute.LOWARI_TUNNEL }
        assertEquals("new", lowari.latest?.id)
        assertEquals(2, lowari.reportsLast24h)
    }

    @Test
    fun reportsOlderThanADayAreIgnored() {
        val reports = listOf(report("stale", status = RoadStatus.CLOSED, createdAt = now - 30 * hour))
        val lowari = RoadStatusLogic.summarize(reports, now).first { it.route == ChitralRoute.LOWARI_TUNNEL }
        assertNull(lowari.latest)
        assertEquals(0, lowari.reportsLast24h)
    }

    @Test
    fun officialWarningWinsOverCommunityReportInSameHour() {
        val base = now - (now % hour) // start of the hour
        val reports = listOf(
            report("official", status = RoadStatus.CLOSED, createdAt = base + 10 * 60_000L, official = true),
            report("villager", status = RoadStatus.OPEN, createdAt = base + 20 * 60_000L)
        )
        val lowari = RoadStatusLogic.summarize(reports, base + 30 * 60_000L).first { it.route == ChitralRoute.LOWARI_TUNNEL }
        assertEquals("official", lowari.latest?.id)
    }

    @Test
    fun summaryHasEveryRoute() {
        assertEquals(ChitralRoute.values().size, RoadStatusLogic.summarize(emptyList(), now).size)
    }

    @Test
    fun ageLabels() {
        assertEquals("just now", RoadStatusLogic.ageLabel(now, now))
        assertEquals("15 min ago", RoadStatusLogic.ageLabel(now - 15 * 60_000L, now))
        assertEquals("3 h ago", RoadStatusLogic.ageLabel(now - 3 * hour, now))
        assertEquals("2 days ago", RoadStatusLogic.ageLabel(now - 49 * hour, now))
    }

    @Test
    fun unknownRouteAndStatusFallBackSafely() {
        assertEquals(ChitralRoute.OTHER, ChitralRoute.fromName("NOT_A_ROAD"))
        assertEquals(RoadStatus.OPEN, RoadStatus.fromName(null))
        assertEquals(RoadStatus.CLOSED, RoadStatus.fromName("closed"))
    }

    // ---------------- Blood and urgent help ----------------

    @Test
    fun bloodCompatibility() {
        assertTrue(BloodCompatibility.canDonate("O-", "AB+"))
        assertTrue(BloodCompatibility.canDonate("O+", "A+"))
        assertFalse(BloodCompatibility.canDonate("A+", "O+"))
        assertFalse(BloodCompatibility.canDonate("AB+", "AB-"))
        assertEquals(listOf("O-"), BloodCompatibility.donorGroupsFor("O-"))
        assertEquals(8, BloodCompatibility.donorGroupsFor("AB+").size)
        assertTrue(BloodCompatibility.donorGroupsFor("unknown").isEmpty())
    }

    @Test
    fun urgentCallCooldown() {
        assertTrue(HelpCallLogic.canSendNewCall(0L, now))
        assertFalse(HelpCallLogic.canSendNewCall(now - 10 * 60_000L, now))
        assertTrue(HelpCallLogic.canSendNewCall(now - 31 * 60_000L, now))
    }

    // ---------------- Seats ----------------

    private fun ride(from: String, to: String, departAt: Long, status: String = "active") = RideOffer(
        id = "$from-$to-$departAt", kind = RideKind.OFFER, fromPlace = from, toPlace = to, departAt = departAt,
        seats = 2, contactPhone = "0300", ownerId = "o", ownerName = "Owner", status = status
    )

    @Test
    fun ridesDropOffAfterDepartureAndWhenFull() {
        assertTrue(RideLogic.isUpcoming(ride("Chitral City", "Peshawar", now + hour), now))
        assertTrue(RideLogic.isUpcoming(ride("Chitral City", "Peshawar", now - 2 * hour), now))
        assertFalse(RideLogic.isUpcoming(ride("Chitral City", "Peshawar", now - 7 * hour), now))
        assertFalse(RideLogic.isUpcoming(ride("Chitral City", "Peshawar", now + hour, status = "full"), now))
    }

    @Test
    fun rideRouteFilter() {
        val r = ride("Booni", "Islamabad / Rawalpindi", now)
        assertTrue(RideLogic.matches(r, null, null))
        assertTrue(RideLogic.matches(r, "booni", null))
        assertFalse(RideLogic.matches(r, "Chitral City", null))
        assertTrue(RideLogic.matches(r, "Booni", "Islamabad / Rawalpindi"))
    }

    @Test
    fun departureTimeIsSetToChosenDayAndHour() {
        val start = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 31, 22, 15, 40) }
        val millis = departureMillis(1, 5, start)
        val result = Calendar.getInstance().apply { timeInMillis = millis }
        assertEquals(2027, result.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, result.get(Calendar.MONTH))
        assertEquals(1, result.get(Calendar.DAY_OF_MONTH))
        assertEquals(5, result.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, result.get(Calendar.MINUTE))
    }

    // ---------------- Chitralis away ----------------

    @Test
    fun awayListFiltersByVillageOrArea() {
        val state = ChitralHubUiState(
            membersAway = listOf(
                HubMember(userId = "1", name = "A", homeVillage = "Brep", homeArea = "Yarkhoon", livingAway = true),
                HubMember(userId = "2", name = "B", homeVillage = "Kuragh", homeArea = "Booni", livingAway = true)
            ),
            awayVillageFilter = "yark"
        )
        assertEquals(listOf("1"), state.filteredMembersAway.map { it.userId })
        assertEquals(2, state.copy(awayVillageFilter = "").filteredMembersAway.size)
    }

    @Test
    fun villageHashtag() {
        assertEquals("MastujChuinj", villageTag("mastuj chuinj"))
        assertEquals("Brep", villageTag("Brep"))
        assertEquals("GaramChashmaLotkoh", villageTag("Garam Chashma / Lotkoh"))
    }

    // ---------------- Lite mode ----------------

    @Test
    fun photoShrinkKeepsAspectAndNeverUpscales() {
        assertEquals(1280 to 960, MediaCompressor.targetSize(4000, 3000, 1280))
        assertEquals(720 to 1280, MediaCompressor.targetSize(1080, 1920, 1280))
        assertEquals(800 to 600, MediaCompressor.targetSize(800, 600, 1280))
    }

    @Test
    fun photoDecodeSampleSize() {
        assertEquals(2, MediaCompressor.sampleSizeFor(4000, 3000, 1280))
        assertEquals(1, MediaCompressor.sampleSizeFor(1600, 1200, 1280))
        assertEquals(4, MediaCompressor.sampleSizeFor(8000, 6000, 1280))
    }

    // ---------------- Voice posts, languages and bazaar ----------------

    @Test
    fun voicePostTypeAndLanguages() {
        assertEquals(PostType.VOICE, PostType.valueOf("VOICE"))
        assertEquals(PostLanguage.KHOWAR, PostLanguage.fromCode("khw"))
        assertEquals(PostLanguage.URDU, PostLanguage.fromCode("UR"))
        assertNull(PostLanguage.fromCode("xx"))
    }

    @Test
    fun bazaarHasLivestockAndLand() {
        assertEquals("Livestock & Animals", MarketplaceCategory.LIVESTOCK.displayName)
        assertEquals("Land & Property", MarketplaceCategory.LAND.displayName)
    }
}
