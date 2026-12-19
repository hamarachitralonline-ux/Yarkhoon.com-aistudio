package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ChitralRoute
import com.example.data.FirestoreChitralRepository
import com.example.data.HelpCall
import com.example.data.HelpCallLogic
import com.example.data.HelpCallType
import com.example.data.HubMember
import com.example.data.PostLanguage
import com.example.data.RideKind
import com.example.data.RideLogic
import com.example.data.RideOffer
import com.example.data.RoadCause
import com.example.data.RoadReport
import com.example.data.RoadStatus
import com.example.data.RoadStatusLogic
import com.example.data.RouteSummary
import com.example.data.User
import com.example.data.VoicePostRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class HubTab(val title: String, val urdu: String) {
    ROADS("Roads & weather", "سڑکیں اور موسم"),
    HELP("Urgent help", "فوری مدد"),
    SEATS("Seats", "سیٹیں"),
    BAZAAR("Bazaar", "بازار"),
    AWAY("Chitralis away", "پردیس میں چترالی"),
    VOICE("Khowar voices", "کھوار آوازیں"),
    LITE("Lite mode", "لائٹ موڈ")
}

data class ChitralHubUiState(
    val tab: HubTab = HubTab.ROADS,
    val currentUser: User = User(id = "", name = "", handle = ""),
    val isAdmin: Boolean = false,
    // Roads
    val roadReports: List<RoadReport> = emptyList(),
    val routeSummaries: List<RouteSummary> = emptyList(),
    val selectedRoute: ChitralRoute? = null,
    val isLoadingRoads: Boolean = false,
    // Help
    val helpCalls: List<HelpCall> = emptyList(),
    val isLoadingHelp: Boolean = false,
    // Seats
    val rides: List<RideOffer> = emptyList(),
    val rideFromFilter: String? = null,
    val rideToFilter: String? = null,
    val isLoadingRides: Boolean = false,
    // Profile and people away
    val myMember: HubMember? = null,
    val membersAway: List<HubMember> = emptyList(),
    val awayVillageFilter: String = "",
    val isLoadingAway: Boolean = false,
    // Voice posts
    val voicePosts: List<VoicePostRow> = emptyList(),
    val voiceLanguage: PostLanguage? = PostLanguage.KHOWAR,
    val isLoadingVoice: Boolean = false,
    // Shared
    val isSaving: Boolean = false,
    val message: String? = null,
    val error: String? = null
) {
    val filteredRides: List<RideOffer>
        get() = rides.filter { RideLogic.isUpcoming(it) && RideLogic.matches(it, rideFromFilter, rideToFilter) }

    val visibleRoadReports: List<RoadReport>
        get() = roadReports
            .filter { System.currentTimeMillis() - it.createdAt <= RoadStatusLogic.FRESH_WINDOW_MS }
            .filter { selectedRoute == null || it.route == selectedRoute }

    val activeHelpCalls: List<HelpCall> get() = helpCalls.filter { it.isActive }

    val filteredMembersAway: List<HubMember>
        get() = membersAway.filter {
            awayVillageFilter.isBlank() ||
                it.homeVillage.contains(awayVillageFilter.trim(), ignoreCase = true) ||
                it.homeArea.contains(awayVillageFilter.trim(), ignoreCase = true)
        }
}

class ChitralHubViewModel(
    private val repository: FirestoreChitralRepository = FirestoreChitralRepository()
) : ViewModel() {

    private val _state = MutableStateFlow(ChitralHubUiState())
    val state: StateFlow<ChitralHubUiState> = _state.asStateFlow()

    fun start(user: User, isAdmin: Boolean, initialTab: HubTab?) {
        val firstStart = _state.value.currentUser.id != user.id
        _state.update { it.copy(currentUser = user, isAdmin = isAdmin, tab = initialTab ?: it.tab) }
        if (firstStart) {
            loadMember()
        }
        loadTab(initialTab ?: _state.value.tab)
    }

    fun selectTab(tab: HubTab) {
        _state.update { it.copy(tab = tab, error = null) }
        loadTab(tab)
    }

    fun clearMessage() = _state.update { it.copy(message = null, error = null) }

    fun refresh() = loadTab(_state.value.tab)

    private fun loadTab(tab: HubTab) {
        when (tab) {
            HubTab.ROADS -> loadRoads()
            HubTab.HELP -> loadHelp()
            HubTab.SEATS -> loadRides()
            HubTab.AWAY -> loadAway()
            HubTab.VOICE -> loadVoice()
            HubTab.BAZAAR, HubTab.LITE -> Unit
        }
    }

    // ---------------- Roads ----------------

    fun loadRoads() {
        _state.update { it.copy(isLoadingRoads = true) }
        viewModelScope.launch {
            val result = repository.loadRoadReports()
            _state.update {
                val reports = result.getOrNull() ?: it.roadReports
                it.copy(
                    isLoadingRoads = false,
                    roadReports = reports,
                    routeSummaries = RoadStatusLogic.summarize(reports),
                    error = result.exceptionOrNull()?.let { e -> "Could not load road reports: ${e.message}" }
                )
            }
        }
    }

    fun selectRoute(route: ChitralRoute?) = _state.update { it.copy(selectedRoute = route) }

    fun reportRoad(route: ChitralRoute, status: RoadStatus, cause: RoadCause, place: String, note: String, asOfficial: Boolean) {
        val user = _state.value.currentUser
        if (_state.value.isSaving) return
        _state.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            val result = repository.addRoadReport(
                RoadReport(
                    id = "",
                    route = route,
                    status = status,
                    cause = cause,
                    note = note.trim(),
                    place = place.trim(),
                    reporterId = user.id,
                    reporterName = user.name,
                    isOfficial = asOfficial && _state.value.isAdmin
                )
            )
            _state.update { s ->
                val reports = result.getOrNull()?.let { listOf(it) + s.roadReports } ?: s.roadReports
                s.copy(
                    isSaving = false,
                    roadReports = reports,
                    routeSummaries = RoadStatusLogic.summarize(reports),
                    message = if (result.isSuccess) "Thank you. Your road report is live for everyone." else null,
                    error = result.exceptionOrNull()?.let { "Could not send the report: ${it.message}" }
                )
            }
        }
    }

    fun confirmRoad(report: RoadReport) {
        val me = _state.value.currentUser.id
        if (me in report.confirmedBy || report.reporterId == me) return
        viewModelScope.launch {
            val result = repository.confirmRoadReport(report.id)
            if (result.isSuccess) {
                _state.update { s ->
                    val updated = s.roadReports.map {
                        if (it.id == report.id) it.copy(confirmedBy = it.confirmedBy + me, confirmCount = it.confirmCount + 1) else it
                    }
                    s.copy(roadReports = updated, routeSummaries = RoadStatusLogic.summarize(updated))
                }
            } else {
                _state.update { it.copy(error = "Could not confirm: ${result.exceptionOrNull()?.message}") }
            }
        }
    }

    fun deleteRoad(report: RoadReport) {
        viewModelScope.launch {
            val result = repository.deleteRoadReport(report.id)
            _state.update { s ->
                if (result.isSuccess) {
                    val updated = s.roadReports.filterNot { it.id == report.id }
                    s.copy(roadReports = updated, routeSummaries = RoadStatusLogic.summarize(updated))
                } else {
                    s.copy(error = "Could not delete: ${result.exceptionOrNull()?.message}")
                }
            }
        }
    }

    // ---------------- Urgent help ----------------

    fun loadHelp() {
        _state.update { it.copy(isLoadingHelp = true) }
        viewModelScope.launch {
            val result = repository.loadHelpCalls()
            _state.update {
                it.copy(
                    isLoadingHelp = false,
                    helpCalls = result.getOrNull() ?: it.helpCalls,
                    error = result.exceptionOrNull()?.let { e -> "Could not load urgent calls: ${e.message}" }
                )
            }
        }
    }

    fun sendHelpCall(type: HelpCallType, area: String, place: String, details: String, phone: String, bloodGroup: String) {
        val s = _state.value
        if (s.isSaving) return
        if (area.isBlank() || details.isBlank() || phone.isBlank()) {
            _state.update { it.copy(error = "Please choose the area and add details and a phone number.") }
            return
        }
        val myLast = s.helpCalls.filter { it.requesterId == s.currentUser.id }.maxOfOrNull { it.createdAt } ?: 0L
        if (!HelpCallLogic.canSendNewCall(myLast)) {
            _state.update { it.copy(error = "You sent an urgent call a few minutes ago. Please wait 30 minutes before sending another.") }
            return
        }
        _state.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            val result = repository.createHelpCall(
                HelpCall(
                    id = "",
                    type = type,
                    area = area,
                    place = place.trim(),
                    details = details.trim(),
                    contactPhone = phone.trim(),
                    bloodGroup = if (type == HelpCallType.BLOOD) bloodGroup else "",
                    requesterId = s.currentUser.id,
                    requesterName = s.currentUser.name
                ),
                s.currentUser
            )
            _state.update { st ->
                val call = result.getOrNull()
                st.copy(
                    isSaving = false,
                    helpCalls = call?.let { listOf(it) + st.helpCalls } ?: st.helpCalls,
                    message = call?.let {
                        if (it.notifiedCount > 0) "Urgent call sent. ${it.notifiedCount} people in ${it.area} were alerted."
                        else "Urgent call posted. Nobody in ${it.area} has turned on alerts yet, so please also call 1122 if needed."
                    },
                    error = result.exceptionOrNull()?.let { "Could not send the urgent call: ${it.message}" }
                )
            }
        }
    }

    fun resolveHelpCall(call: HelpCall) {
        viewModelScope.launch {
            val result = repository.resolveHelpCall(call.id)
            _state.update { s ->
                if (result.isSuccess) s.copy(helpCalls = s.helpCalls.map { if (it.id == call.id) it.copy(status = "resolved") else it }, message = "Marked as solved. Thank you.")
                else s.copy(error = "Could not update: ${result.exceptionOrNull()?.message}")
            }
        }
    }

    // ---------------- Seats ----------------

    fun loadRides() {
        _state.update { it.copy(isLoadingRides = true) }
        viewModelScope.launch {
            val result = repository.loadRides()
            _state.update {
                it.copy(
                    isLoadingRides = false,
                    rides = result.getOrNull() ?: it.rides,
                    error = result.exceptionOrNull()?.let { e -> "Could not load seats: ${e.message}" }
                )
            }
        }
    }

    fun setRideFilters(from: String?, to: String?) = _state.update { it.copy(rideFromFilter = from, rideToFilter = to) }

    fun postRide(kind: RideKind, from: String, to: String, departAt: Long, seats: Int, fare: String, vehicle: String, phone: String, note: String) {
        val user = _state.value.currentUser
        if (_state.value.isSaving) return
        if (from.isBlank() || to.isBlank() || phone.isBlank()) {
            _state.update { it.copy(error = "Please choose from, to, and add a phone number.") }
            return
        }
        if (from == to) {
            _state.update { it.copy(error = "From and To can't be the same place.") }
            return
        }
        _state.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            val result = repository.createRide(
                RideOffer(
                    id = "",
                    kind = kind,
                    fromPlace = from,
                    toPlace = to,
                    departAt = departAt,
                    seats = seats.coerceIn(1, 30),
                    farePerSeat = fare.trim(),
                    vehicle = vehicle,
                    contactPhone = phone.trim(),
                    note = note.trim(),
                    ownerId = user.id,
                    ownerName = user.name,
                    ownerHandle = user.handle,
                    ownerAvatarUrl = user.avatarUrl
                )
            )
            _state.update { s ->
                s.copy(
                    isSaving = false,
                    rides = result.getOrNull()?.let { (s.rides + it).sortedBy { r -> r.departAt } } ?: s.rides,
                    message = if (result.isSuccess) "Your ride is listed." else null,
                    error = result.exceptionOrNull()?.let { "Could not list the ride: ${it.message}" }
                )
            }
        }
    }

    fun setRideStatus(ride: RideOffer, status: String) {
        viewModelScope.launch {
            val result = repository.setRideStatus(ride.id, status)
            _state.update { s ->
                if (result.isSuccess) s.copy(rides = s.rides.map { if (it.id == ride.id) it.copy(status = status) else it })
                else s.copy(error = "Could not update: ${result.exceptionOrNull()?.message}")
            }
        }
    }

    // ---------------- My profile & Chitralis away ----------------

    private fun loadMember() {
        val uid = _state.value.currentUser.id
        if (uid.isBlank()) return
        viewModelScope.launch {
            val member = repository.getMember(uid).getOrNull()
            _state.update { it.copy(myMember = member) }
        }
    }

    fun saveMember(homeVillage: String, homeArea: String, livingAway: Boolean, livingIn: String, profession: String, about: String, alertsForArea: Boolean) {
        val user = _state.value.currentUser
        if (_state.value.isSaving) return
        if (homeArea.isBlank()) {
            _state.update { it.copy(error = "Please choose your home area.") }
            return
        }
        _state.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            val result = repository.saveMember(
                HubMember(
                    userId = user.id,
                    name = user.name,
                    handle = user.handle,
                    avatarUrl = user.avatarUrl,
                    homeVillage = homeVillage,
                    homeArea = homeArea,
                    livingAway = livingAway,
                    livingIn = livingIn,
                    profession = profession,
                    about = about,
                    alertsForArea = alertsForArea
                )
            )
            _state.update { s ->
                val saved = result.getOrNull()
                s.copy(
                    isSaving = false,
                    myMember = saved ?: s.myMember,
                    membersAway = if (saved != null) {
                        val others = s.membersAway.filterNot { it.userId == saved.userId }
                        if (saved.livingAway) listOf(saved) + others else others
                    } else s.membersAway,
                    message = if (saved != null) "Your Chitral profile is saved." else null,
                    error = result.exceptionOrNull()?.let { "Could not save: ${it.message}" }
                )
            }
        }
    }

    fun loadAway() {
        _state.update { it.copy(isLoadingAway = true) }
        viewModelScope.launch {
            val result = repository.loadMembersAway()
            _state.update {
                it.copy(
                    isLoadingAway = false,
                    membersAway = result.getOrNull() ?: it.membersAway,
                    error = result.exceptionOrNull()?.let { e -> "Could not load the list: ${e.message}" }
                )
            }
        }
    }

    fun setAwayVillageFilter(value: String) = _state.update { it.copy(awayVillageFilter = value) }

    // ---------------- Voice posts ----------------

    fun setVoiceLanguage(language: PostLanguage?) {
        _state.update { it.copy(voiceLanguage = language) }
        loadVoice()
    }

    fun loadVoice() {
        _state.update { it.copy(isLoadingVoice = true) }
        viewModelScope.launch {
            val result = repository.loadVoicePosts(_state.value.voiceLanguage)
            _state.update {
                it.copy(
                    isLoadingVoice = false,
                    voicePosts = result.getOrNull() ?: it.voicePosts,
                    error = result.exceptionOrNull()?.let { e -> "Could not load voice posts: ${e.message}" }
                )
            }
        }
    }
}
