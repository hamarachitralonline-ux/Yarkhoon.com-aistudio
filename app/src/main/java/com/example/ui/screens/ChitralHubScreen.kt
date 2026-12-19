package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.BloodCompatibility
import com.example.data.ChitralAreas
import com.example.data.ChitralRoute
import com.example.data.HelpCall
import com.example.data.HelpCallType
import com.example.data.HubMember
import com.example.data.LiteMode
import com.example.data.MarketplaceCategory
import com.example.data.NetworkMonitor
import com.example.data.OfflinePostOutbox
import com.example.data.PostLanguage
import com.example.data.RideKind
import com.example.data.RideOffer
import com.example.data.RidePlaces
import com.example.data.RoadCause
import com.example.data.RoadReport
import com.example.data.RoadStatus
import com.example.data.RoadStatusLogic
import com.example.data.RouteSummary
import com.example.data.User
import com.example.ui.ChitralHubUiState
import com.example.ui.ChitralHubViewModel
import com.example.ui.HubTab
import com.example.ui.components.VoiceNotePlayer
import com.example.ui.theme.FbBlue
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val StatusGreen = Color(0xFF2E7D32)
private val StatusAmber = Color(0xFFF9A825)
private val StatusRed = Color(0xFFC62828)

private fun statusColor(status: RoadStatus?): Color = when (status) {
    RoadStatus.OPEN -> StatusGreen
    RoadStatus.SLOW -> StatusAmber
    RoadStatus.CLOSED -> StatusRed
    null -> Color.Gray
}

/**
 * Chitral Hub: roads and weather, urgent help, seats, bazaar, Chitralis away from home,
 * Khowar voice posts and Lite mode, in one place built for weak internet.
 */
@Composable
fun ChitralHubScreen(
    currentUser: User,
    isAdmin: Boolean,
    initialTab: HubTab? = null,
    onDismiss: () -> Unit,
    onOpenBazaar: (MarketplaceCategory) -> Unit,
    onOpenBloodDonors: () -> Unit,
    onMessageUser: (User) -> Unit,
    onOpenVillageTag: (String) -> Unit,
    onRecordVoicePost: () -> Unit,
    onSendSavedPosts: () -> Unit,
    hubViewModel: ChitralHubViewModel = viewModel()
) {
    val state by hubViewModel.state.collectAsState()
    val isOnline by NetworkMonitor.isOnline.collectAsState()
    val outboxCount by OfflinePostOutbox.count.collectAsState()

    LaunchedEffect(currentUser.id) {
        hubViewModel.start(currentUser, isAdmin, initialTab)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("chitral_hub_screen"),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("chitral_hub_close")) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Chitral Hub · چترال", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = FbBlue)
                        Text("Made for our valleys, even on weak signal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { hubViewModel.refresh() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                }

                if (!isOnline || outboxCount > 0) {
                    Surface(color = if (isOnline) FbBlue.copy(alpha = 0.12f) else StatusAmber.copy(alpha = 0.25f)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(if (isOnline) Icons.Default.CloudUpload else Icons.Default.WifiOff, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    !isOnline && outboxCount > 0 -> "No signal. $outboxCount post(s) will go out when signal returns."
                                    !isOnline -> "No signal. You can still read what was loaded and write posts."
                                    else -> "$outboxCount saved post(s) waiting to send."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f)
                            )
                            if (isOnline && outboxCount > 0) {
                                TextButton(onClick = onSendSavedPosts) { Text("Send now") }
                            }
                        }
                    }
                }

                ScrollableTabRow(
                    selectedTabIndex = state.tab.ordinal,
                    edgePadding = 8.dp,
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    HubTab.values().forEach { tab ->
                        Tab(
                            selected = state.tab == tab,
                            onClick = { hubViewModel.selectTab(tab) },
                            modifier = Modifier.testTag("hub_tab_${tab.name.lowercase()}"),
                            text = {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(tab.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    Text(tab.urdu, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        )
                    }
                }

                (state.error ?: state.message)?.let { text ->
                    Surface(
                        color = if (state.error != null) MaterialTheme.colorScheme.errorContainer else StatusGreen.copy(alpha = 0.15f),
                        modifier = Modifier.fillMaxWidth().clickable { hubViewModel.clearMessage() }
                    ) {
                        Text(
                            text = "$text  (tap to close)",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }

                Box(Modifier.weight(1f)) {
                    when (state.tab) {
                        HubTab.ROADS -> RoadsTab(state, hubViewModel)
                        HubTab.HELP -> HelpTab(state, hubViewModel, onOpenBloodDonors)
                        HubTab.SEATS -> SeatsTab(state, hubViewModel, onMessageUser)
                        HubTab.BAZAAR -> BazaarTab(onOpenBazaar)
                        HubTab.AWAY -> AwayTab(state, hubViewModel, onMessageUser, onOpenVillageTag)
                        HubTab.VOICE -> VoiceTab(state, hubViewModel, onRecordVoicePost)
                        HubTab.LITE -> LiteTab(isOnline, outboxCount, onSendSavedPosts)
                    }
                }
            }
        }
    }
}

// ============================ Roads & weather ============================

@Composable
private fun RoadsTab(state: ChitralHubUiState, vm: ChitralHubViewModel) {
    var showReport by remember { mutableStateOf(false) }
    LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Button(
                onClick = { showReport = true },
                modifier = Modifier.fillMaxWidth().testTag("road_report_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = FbBlue)
            ) {
                Icon(Icons.Default.AddLocationAlt, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Report a road or weather update · رپورٹ کریں")
            }
        }
        if (state.isLoadingRoads && state.roadReports.isEmpty()) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
        item {
            Text(
                "Tap a road to see its reports. Reports older than 24 hours are hidden.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(state.routeSummaries, key = { it.route.name }) { summary ->
            RouteSummaryCard(summary, selected = state.selectedRoute == summary.route) {
                vm.selectRoute(if (state.selectedRoute == summary.route) null else summary.route)
            }
        }
        item {
            Text(
                text = state.selectedRoute?.let { "Reports for ${it.title}" } ?: "All recent reports",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        val reports = state.visibleRoadReports
        if (reports.isEmpty()) {
            item {
                EmptyNote("No reports in the last 24 hours. If you are on this road, please share what you see.")
            }
        }
        items(reports, key = { it.id }) { report ->
            RoadReportCard(
                report = report,
                currentUserId = state.currentUser.id,
                isAdmin = state.isAdmin,
                onConfirm = { vm.confirmRoad(report) },
                onDelete = { vm.deleteRoad(report) }
            )
        }
        item { Spacer(Modifier.height(40.dp)) }
    }

    if (showReport) {
        RoadReportDialog(
            isAdmin = state.isAdmin,
            initialRoute = state.selectedRoute,
            isSaving = state.isSaving,
            onDismiss = { showReport = false },
            onSubmit = { route, status, cause, place, note, official ->
                vm.reportRoad(route, status, cause, place, note, official)
                showReport = false
            }
        )
    }
}

@Composable
private fun RouteSummaryCard(summary: RouteSummary, selected: Boolean, onClick: () -> Unit) {
    val latest = summary.latest
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).testTag("route_${summary.route.name.lowercase()}"),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) FbBlue.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surface
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(14.dp)
                    .background(statusColor(latest?.status), CircleShape)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(summary.route.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(summary.route.urdu, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = if (latest == null) "No recent report"
                    else buildString {
                        append(latest.status.title)
                        if (latest.cause != RoadCause.NONE) append(" · ${latest.cause.title}")
                        append(" · ${RoadStatusLogic.ageLabel(latest.createdAt)}")
                        if (latest.isOfficial) append(" · OFFICIAL")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor(latest?.status)
                )
            }
            if (summary.reportsLast24h > 0) {
                Text("${summary.reportsLast24h}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RoadReportCard(report: RoadReport, currentUserId: String, isAdmin: Boolean, onConfirm: () -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(statusColor(report.status), CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(
                    "${report.status.title} · ${report.status.urdu}",
                    fontWeight = FontWeight.Bold,
                    color = statusColor(report.status),
                    modifier = Modifier.weight(1f)
                )
                if (report.isOfficial) {
                    Surface(color = FbBlue, shape = RoundedCornerShape(6.dp)) {
                        Text("OFFICIAL", color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
            }
            Text(report.route.title, style = MaterialTheme.typography.bodyMedium)
            if (report.cause != RoadCause.NONE) {
                Text("${report.cause.title} · ${report.cause.urdu}", style = MaterialTheme.typography.labelMedium)
            }
            if (report.place.isNotBlank()) Text("Near: ${report.place}", style = MaterialTheme.typography.labelMedium)
            if (report.note.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(report.note, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${report.reporterName.ifBlank { "Member" }} · ${RoadStatusLogic.ageLabel(report.createdAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                val mine = report.reporterId == currentUserId
                if (!mine) {
                    val already = currentUserId in report.confirmedBy
                    TextButton(onClick = onConfirm, enabled = !already) {
                        Text(if (already) "Confirmed (${report.confirmCount})" else "Still true (${report.confirmCount})")
                    }
                } else {
                    Text("Confirmed by ${report.confirmCount}", style = MaterialTheme.typography.labelSmall)
                }
                if (mine || isAdmin) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete report", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun RoadReportDialog(
    isAdmin: Boolean,
    initialRoute: ChitralRoute?,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (ChitralRoute, RoadStatus, RoadCause, String, String, Boolean) -> Unit
) {
    var route by remember { mutableStateOf(initialRoute ?: ChitralRoute.LOWARI_TUNNEL) }
    var status by remember { mutableStateOf(RoadStatus.OPEN) }
    var cause by remember { mutableStateOf(RoadCause.NONE) }
    var place by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var official by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Road or weather report") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FieldLabel("Road · سڑک")
                ChipRow(ChitralRoute.values().toList(), route, { it.title }) { route = it }
                FieldLabel("Status · حالت")
                ChipRow(RoadStatus.values().toList(), status, { "${it.title} · ${it.urdu}" }) { status = it }
                FieldLabel("Reason · وجہ")
                ChipRow(RoadCause.values().toList(), cause, { "${it.title} · ${it.urdu}" }) { cause = it }
                OutlinedTextField(
                    value = place, onValueChange = { place = it.take(80) },
                    label = { Text("Near which place? (optional)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = note, onValueChange = { note = it.take(300) },
                    label = { Text("What do you see? (optional)") },
                    modifier = Modifier.fillMaxWidth(), minLines = 2
                )
                if (isAdmin) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = official, onCheckedChange = { official = it })
                        Text("Post as official warning", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(
                    "Please report only what you see yourself. False reports can be removed.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSubmit(route, status, cause, place, note, official) }, enabled = !isSaving) { Text("Send report") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ============================ Urgent help ============================

@Composable
private fun HelpTab(state: ChitralHubUiState, vm: ChitralHubViewModel, onOpenBloodDonors: () -> Unit) {
    var showCall by remember { mutableStateOf(false) }
    var showProfile by remember { mutableStateOf(false) }
    val context = LocalContext.current
    LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = StatusRed.copy(alpha = 0.08f)), shape = RoundedCornerShape(12.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("In danger right now? Call first:", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Rescue 1122" to "1122", "Police 15" to "15", "Edhi 115" to "115").forEach { (label, number) ->
                            OutlinedButton(onClick = { dial(context, number) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                Text(label, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
        item {
            Button(
                onClick = { showCall = true },
                modifier = Modifier.fillMaxWidth().testTag("send_help_call_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = StatusRed)
            ) {
                Icon(Icons.Default.Campaign, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Send an urgent call to my area · فوری اپیل")
            }
        }
        item {
            OutlinedButton(onClick = onOpenBloodDonors, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Bloodtype, contentDescription = null, tint = StatusRed)
                Spacer(Modifier.width(8.dp))
                Text("Find blood donors by group and village")
            }
        }
        item {
            val member = state.myMember
            Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().clickable { showProfile = true }) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = FbBlue)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = when {
                            member == null || member.homeArea.isBlank() -> "Set your home area to get urgent alerts from people near you."
                            member.alertsForArea -> "You get urgent alerts for ${member.homeArea}. Tap to change."
                            else -> "Urgent alerts for ${member.homeArea} are off. Tap to change."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        if (state.isLoadingHelp && state.helpCalls.isEmpty()) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
        item { Text("Active urgent calls · فعال اپیلیں", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
        val active = state.activeHelpCalls
        if (active.isEmpty()) {
            item { EmptyNote("No urgent calls right now.") }
        }
        items(active, key = { it.id }) { call ->
            HelpCallCard(call, mine = call.requesterId == state.currentUser.id, onCall = { dial(context, call.contactPhone) }, onResolve = { vm.resolveHelpCall(call) })
        }
        item { Spacer(Modifier.height(40.dp)) }
    }

    if (showCall) {
        HelpCallDialog(
            defaultArea = state.myMember?.homeArea.orEmpty(),
            isSaving = state.isSaving,
            onDismiss = { showCall = false },
            onSubmit = { type, area, place, details, phone, group ->
                vm.sendHelpCall(type, area, place, details, phone, group)
                showCall = false
            }
        )
    }
    if (showProfile) {
        HubProfileDialog(state.myMember, state.isSaving, onDismiss = { showProfile = false }) { v, a, away, livingIn, prof, about, alerts ->
            vm.saveMember(v, a, away, livingIn, prof, about, alerts)
            showProfile = false
        }
    }
}

@Composable
private fun HelpCallCard(call: HelpCall, mine: Boolean, onCall: () -> Unit, onResolve: () -> Unit) {
    Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = StatusRed.copy(alpha = 0.06f))) {
        Column(Modifier.padding(12.dp)) {
            Text(
                buildString {
                    append("${call.type.title} · ${call.type.urdu}")
                    if (call.bloodGroup.isNotBlank()) append(" (${call.bloodGroup})")
                },
                fontWeight = FontWeight.Bold, color = StatusRed
            )
            Text("${call.area}${if (call.place.isNotBlank()) " · ${call.place}" else ""}", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(4.dp))
            Text(call.details, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${call.requesterName} · ${RoadStatusLogic.ageLabel(call.createdAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (call.contactPhone.isNotBlank()) {
                    Button(onClick = onCall, colors = ButtonDefaults.buttonColors(containerColor = StatusGreen), contentPadding = PaddingValues(horizontal = 10.dp)) {
                        Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Call")
                    }
                }
                if (mine) {
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = onResolve) { Text("Solved") }
                }
            }
        }
    }
}

@Composable
private fun HelpCallDialog(
    defaultArea: String,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (HelpCallType, String, String, String, String, String) -> Unit
) {
    var type by remember { mutableStateOf(HelpCallType.PATIENT_TRANSPORT) }
    var area by remember { mutableStateOf(defaultArea) }
    var place by remember { mutableStateOf("") }
    var details by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("O+") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Urgent call to your area") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FieldLabel("What is needed?")
                ChipRow(HelpCallType.values().toList(), type, { "${it.title} · ${it.urdu}" }) { type = it }
                if (type == HelpCallType.BLOOD) {
                    FieldLabel("Patient's blood group")
                    ChipRow(BloodCompatibility.groups, group, { it }) { group = it }
                }
                FieldLabel("Area · علاقہ")
                ChipRow(ChitralAreas.all, area.ifBlank { null }, { it }) { area = it }
                OutlinedTextField(value = place, onValueChange = { place = it.take(100) }, label = { Text("Exact place (hospital, village)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = details, onValueChange = { details = it.take(500) }, label = { Text("Details") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = phone, onValueChange = { phone = it.filter { c -> c.isDigit() || c == '+' || c == ' ' }.take(20) },
                    label = { Text("Phone number to call") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "Everyone on Yarkhoon can see this call and the phone number. People in this area who turned on alerts get a notification.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(type, area, place, details, phone, group) },
                enabled = !isSaving && area.isNotBlank() && details.isNotBlank() && phone.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = StatusRed)
            ) { Text("Send urgent call") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ============================ Seats ============================

@Composable
private fun SeatsTab(state: ChitralHubUiState, vm: ChitralHubViewModel, onMessageUser: (User) -> Unit) {
    var showPost by remember { mutableStateOf(false) }
    val context = LocalContext.current
    LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Button(onClick = { showPost = true }, modifier = Modifier.fillMaxWidth().testTag("post_ride_btn"), colors = ButtonDefaults.buttonColors(containerColor = FbBlue)) {
                Icon(Icons.Default.DirectionsCar, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Offer seats or ask for a seat · سیٹ")
            }
        }
        item {
            FieldLabel("From")
            ChipRow(listOf("Any") + RidePlaces.all, state.rideFromFilter ?: "Any", { it }) { vm.setRideFilters(if (it == "Any") null else it, state.rideToFilter) }
            FieldLabel("To")
            ChipRow(listOf("Any") + RidePlaces.all, state.rideToFilter ?: "Any", { it }) { vm.setRideFilters(state.rideFromFilter, if (it == "Any") null else it) }
        }
        if (state.isLoadingRides && state.rides.isEmpty()) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
        val rides = state.filteredRides
        if (rides.isEmpty()) {
            item { EmptyNote("No rides listed for this route yet.") }
        }
        items(rides, key = { it.id }) { ride ->
            RideCard(
                ride = ride,
                mine = ride.ownerId == state.currentUser.id,
                onCall = { dial(context, ride.contactPhone) },
                onMessage = { onMessageUser(User(id = ride.ownerId, name = ride.ownerName, handle = ride.ownerHandle, avatarUrl = ride.ownerAvatarUrl)) },
                onSetStatus = { vm.setRideStatus(ride, it) }
            )
        }
        item { Spacer(Modifier.height(40.dp)) }
    }

    if (showPost) {
        RideDialog(isSaving = state.isSaving, onDismiss = { showPost = false }) { kind, from, to, at, seats, fare, vehicle, phone, note ->
            vm.postRide(kind, from, to, at, seats, fare, vehicle, phone, note)
            showPost = false
        }
    }
}

private val rideDateFormat = SimpleDateFormat("EEE d MMM, h:mm a", Locale.getDefault())

@Composable
private fun RideCard(ride: RideOffer, mine: Boolean, onCall: () -> Unit, onMessage: () -> Unit, onSetStatus: (String) -> Unit) {
    Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = if (ride.kind == RideKind.OFFER) StatusGreen else FbBlue,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(ride.kind.title, color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text("${ride.fromPlace} → ${ride.toPlace}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(4.dp))
            Text(rideDateFormat.format(Date(ride.departAt)), style = MaterialTheme.typography.bodySmall)
            Text(
                buildString {
                    append("${ride.seats} seat(s)")
                    if (ride.vehicle.isNotBlank()) append(" · ${ride.vehicle}")
                    if (ride.farePerSeat.isNotBlank()) append(" · ${ride.farePerSeat} per seat")
                },
                style = MaterialTheme.typography.labelMedium
            )
            if (ride.note.isNotBlank()) Text(ride.note, style = MaterialTheme.typography.bodySmall)
            if (ride.status != "active") {
                Text(if (ride.status == "full") "Full" else "Cancelled", color = StatusRed, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(ride.ownerName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (mine) {
                    if (ride.status == "active") {
                        TextButton(onClick = { onSetStatus("full") }) { Text("Mark full") }
                        TextButton(onClick = { onSetStatus("cancelled") }) { Text("Cancel ride") }
                    }
                } else {
                    TextButton(onClick = onMessage) { Text("Message") }
                    if (ride.contactPhone.isNotBlank()) {
                        Button(onClick = onCall, colors = ButtonDefaults.buttonColors(containerColor = StatusGreen), contentPadding = PaddingValues(horizontal = 10.dp)) {
                            Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Call")
                        }
                    }
                }
            }
        }
    }
}

private val timeSlots = listOf(
    "Early morning (5 AM)" to 5, "Morning (8 AM)" to 8, "Noon (12 PM)" to 12,
    "Afternoon (3 PM)" to 15, "Evening (6 PM)" to 18, "Night (9 PM)" to 21
)

/** Start of a day [daysFromToday] days ahead, at [hour] o'clock, in the phone's time zone. */
fun departureMillis(daysFromToday: Int, hour: Int, now: Calendar = Calendar.getInstance()): Long {
    val cal = now.clone() as Calendar
    cal.add(Calendar.DAY_OF_YEAR, daysFromToday)
    cal.set(Calendar.HOUR_OF_DAY, hour)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

@Composable
private fun RideDialog(
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (RideKind, String, String, Long, Int, String, String, String, String) -> Unit
) {
    var kind by remember { mutableStateOf(RideKind.OFFER) }
    var from by remember { mutableStateOf("Chitral City") }
    var to by remember { mutableStateOf("Peshawar") }
    var day by remember { mutableStateOf(0) }
    var hour by remember { mutableStateOf(5) }
    var seats by remember { mutableStateOf(1) }
    var fare by remember { mutableStateOf("") }
    var vehicle by remember { mutableStateOf(RidePlaces.vehicles.first()) }
    var phone by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val dayFormat = remember { SimpleDateFormat("EEE d MMM", Locale.getDefault()) }
    val days = remember { (0..6).map { it to dayFormat.format(Date(departureMillis(it, 12))) } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Seats") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ChipRow(RideKind.values().toList(), kind, { "${it.title} · ${it.urdu}" }) { kind = it }
                FieldLabel("From")
                ChipRow(RidePlaces.all, from, { it }) { from = it }
                FieldLabel("To")
                ChipRow(RidePlaces.all, to, { it }) { to = it }
                FieldLabel("Day")
                ChipRow(days, days.first { it.first == day }, { if (it.first == 0) "Today" else if (it.first == 1) "Tomorrow" else it.second }) { day = it.first }
                FieldLabel("Time")
                ChipRow(timeSlots, timeSlots.first { it.second == hour }, { it.first }) { hour = it.second }
                FieldLabel(if (kind == RideKind.OFFER) "Seats free" else "Seats needed")
                ChipRow((1..10).toList(), seats, { "$it" }) { seats = it }
                if (kind == RideKind.OFFER) {
                    FieldLabel("Vehicle")
                    ChipRow(RidePlaces.vehicles, vehicle, { it }) { vehicle = it }
                    OutlinedTextField(value = fare, onValueChange = { fare = it.take(30) }, label = { Text("Fare per seat, e.g. Rs 3,500") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = phone, onValueChange = { phone = it.filter { c -> c.isDigit() || c == '+' || c == ' ' }.take(20) },
                    label = { Text("Phone number") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = note, onValueChange = { note = it.take(300) }, label = { Text("Note (pickup point, luggage)") }, modifier = Modifier.fillMaxWidth())
                Text("Your phone number is shown to everyone on Yarkhoon.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(kind, from, to, departureMillis(day, hour), seats, fare, if (kind == RideKind.OFFER) vehicle else "", phone, note) },
                enabled = !isSaving && phone.isNotBlank() && from != to
            ) { Text("List it") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ============================ Bazaar ============================

@Composable
private fun BazaarTab(onOpenBazaar: (MarketplaceCategory) -> Unit) {
    val entries = listOf(
        Triple(MarketplaceCategory.LIVESTOCK, "مال مویشی", Icons.Default.Pets),
        Triple(MarketplaceCategory.LAND, "زمین / جائیداد", Icons.Default.Landscape),
        Triple(MarketplaceCategory.AGRICULTURE, "زرعی اجناس", Icons.Default.Agriculture),
        Triple(MarketplaceCategory.FRUITS, "پھل / خشک میوہ", Icons.Default.Spa),
        Triple(MarketplaceCategory.VEGETABLES, "سبزیاں", Icons.Default.Eco),
        Triple(MarketplaceCategory.ALL, "سب کچھ", Icons.Default.Storefront)
    )
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Text(
                "Buy and sell livestock, land and goods. In Buy & Sell you can filter by your area.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(entries, key = { it.first.name }) { (category, urdu, icon) ->
            Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().clickable { onOpenBazaar(category) }.testTag("bazaar_${category.name.lowercase()}")) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, contentDescription = null, tint = FbBlue)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(category.displayName, fontWeight = FontWeight.SemiBold)
                        Text(urdu, style = MaterialTheme.typography.labelSmall)
                    }
                    Icon(Icons.Default.ChevronRight, contentDescription = null)
                }
            }
        }
    }
}

// ============================ Chitralis away from home ============================

@Composable
private fun AwayTab(state: ChitralHubUiState, vm: ChitralHubViewModel, onMessageUser: (User) -> Unit, onOpenVillageTag: (String) -> Unit) {
    var showProfile by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            val me = state.myMember
            Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("My Chitral profile", fontWeight = FontWeight.Bold)
                    Text(
                        text = if (me == null || me.homeArea.isBlank()) "Add your home village so people from home can find you."
                        else buildString {
                            append("Home: ${me.homeVillage.ifBlank { "-" }}, ${me.homeArea}")
                            if (me.livingAway) append("\nLiving in: ${me.livingIn.ifBlank { "-" }}")
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row {
                        TextButton(onClick = { showProfile = true }) { Text(if (me == null) "Add my profile" else "Edit") }
                        if (me != null && me.homeVillage.isNotBlank()) {
                            TextButton(onClick = { onOpenVillageTag(villageTag(me.homeVillage)) }) { Text("#${villageTag(me.homeVillage)} posts") }
                        }
                    }
                }
            }
        }
        item {
            OutlinedTextField(
                value = state.awayVillageFilter,
                onValueChange = { vm.setAwayVillageFilter(it) },
                label = { Text("Search by home village or area") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (state.isLoadingAway && state.membersAway.isEmpty()) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
        val grouped = state.filteredMembersAway.groupBy { it.homeVillage.ifBlank { it.homeArea }.ifBlank { "Other" } }
        if (grouped.isEmpty()) {
            item { EmptyNote("Nobody listed yet. Chitralis in Karachi, Islamabad or abroad can add themselves above.") }
        }
        grouped.toSortedMap(String.CASE_INSENSITIVE_ORDER).forEach { (village, members) ->
            item(key = "village_$village") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Text("$village (${members.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onOpenVillageTag(villageTag(village)) }) { Text("Village posts") }
                }
            }
            items(members, key = { "m_${it.userId}" }) { m ->
                MemberCard(m, isMe = m.userId == state.currentUser.id, onMessage = { onMessageUser(m.toUser()) })
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }

    if (showProfile) {
        HubProfileDialog(state.myMember, state.isSaving, onDismiss = { showProfile = false }) { v, a, away, livingIn, prof, about, alerts ->
            vm.saveMember(v, a, away, livingIn, prof, about, alerts)
            showProfile = false
        }
    }
}

/** Village name as a hashtag, e.g. "Mastuj Chuinj" -> "MastujChuinj". */
fun villageTag(village: String): String =
    village.split(" ", "-", "_", "/").filter { it.isNotBlank() }.joinToString("") { it.replaceFirstChar { c -> c.uppercase() } }

@Composable
private fun MemberCard(m: HubMember, isMe: Boolean, onMessage: () -> Unit) {
    Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Person, contentDescription = null, tint = FbBlue)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(m.name.ifBlank { "Member" }, fontWeight = FontWeight.SemiBold)
                Text(
                    listOf(m.livingIn.takeIf { it.isNotBlank() }?.let { "Lives in $it" }, m.profession.takeIf { it.isNotBlank() })
                        .filterNotNull().joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium
                )
                if (m.about.isNotBlank()) Text(m.about, style = MaterialTheme.typography.bodySmall)
            }
            if (!isMe) TextButton(onClick = onMessage) { Text("Message") }
        }
    }
}

@Composable
private fun HubProfileDialog(
    member: HubMember?,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean, String, String, String, Boolean) -> Unit
) {
    var village by remember { mutableStateOf(member?.homeVillage.orEmpty()) }
    var area by remember { mutableStateOf(member?.homeArea.orEmpty()) }
    var away by remember { mutableStateOf(member?.livingAway ?: false) }
    var livingIn by remember { mutableStateOf(member?.livingIn.orEmpty()) }
    var profession by remember { mutableStateOf(member?.profession.orEmpty()) }
    var about by remember { mutableStateOf(member?.about.orEmpty()) }
    var alerts by remember { mutableStateOf(member?.alertsForArea ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("My Chitral profile") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = village, onValueChange = { village = it.take(60) }, label = { Text("Home village · گاؤں") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                FieldLabel("Home area · علاقہ")
                ChipRow(ChitralAreas.all, area.ifBlank { null }, { it }) { area = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = alerts, onCheckedChange = { alerts = it })
                    Spacer(Modifier.width(8.dp))
                    Text("Get urgent help alerts for my area", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = away, onCheckedChange = { away = it })
                    Spacer(Modifier.width(8.dp))
                    Text("I live away from Chitral now", style = MaterialTheme.typography.bodySmall)
                }
                if (away) {
                    OutlinedTextField(value = livingIn, onValueChange = { livingIn = it.take(60) }, label = { Text("City or country now") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(value = profession, onValueChange = { profession = it.take(60) }, label = { Text("Work (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(value = about, onValueChange = { about = it.take(200) }, label = { Text("How you can help people from home (optional)") }, modifier = Modifier.fillMaxWidth())
                    Text("Your name, village and city are shown in the Chitralis away list.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(village, area, away, livingIn, profession, about, alerts) }, enabled = !isSaving && area.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ============================ Khowar voices ============================

@Composable
private fun VoiceTab(state: ChitralHubUiState, vm: ChitralHubViewModel, onRecordVoicePost: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Button(onClick = onRecordVoicePost, modifier = Modifier.fillMaxWidth().testTag("record_voice_post_btn"), colors = ButtonDefaults.buttonColors(containerColor = FbBlue)) {
                Icon(Icons.Default.Mic, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Record a voice post · آواز ریکارڈ کریں")
            }
        }
        item {
            val options: List<PostLanguage?> = listOf(PostLanguage.KHOWAR, PostLanguage.URDU, PostLanguage.ENGLISH, null)
            ChipRow(options, state.voiceLanguage, { it?.title ?: "All" }) { vm.setVoiceLanguage(it) }
        }
        if (state.isLoadingVoice && state.voicePosts.isEmpty()) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
        if (state.voicePosts.isEmpty()) {
            item { EmptyNote("No voice posts yet. Be the first to post one in Khowar.") }
        }
        items(state.voicePosts, key = { it.id }) { row ->
            Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(row.authorName.ifBlank { "Member" }, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        row.language?.let { Text(it.title, style = MaterialTheme.typography.labelSmall, color = FbBlue) }
                    }
                    if (row.text.isNotBlank()) Text(row.text, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    VoiceNotePlayer(audioUrl = row.audioUrl, durationSec = row.durationSec)
                    Text(RoadStatusLogic.ageLabel(row.timestamp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

// ============================ Lite mode ============================

@Composable
private fun LiteTab(isOnline: Boolean, outboxCount: Int, onSendSavedPosts: () -> Unit) {
    val lite by LiteMode.enabled.collectAsState()
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Card(shape = RoundedCornerShape(12.dp)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.DataSaverOn, contentDescription = null, tint = FbBlue)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Lite mode · لائٹ موڈ", fontWeight = FontWeight.Bold)
                    Text("For weak signal and small data packages", style = MaterialTheme.typography.labelSmall)
                }
                Switch(checked = lite, onCheckedChange = { LiteMode.setEnabled(it) }, modifier = Modifier.testTag("lite_mode_switch"))
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("When Lite mode is on:", fontWeight = FontWeight.Bold)
        listOf(
            "Photos in the feed load only when you tap them.",
            "Reels don't start playing by themselves.",
            "Your photos are made smaller before upload, and videos are changed to 480p.",
            "Voice notes play only when you tap play."
        ).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
        Spacer(Modifier.height(14.dp))
        Text("Always on, with or without Lite mode:", fontWeight = FontWeight.Bold)
        Text(
            "• If you post with no signal, your post is saved on the phone and goes out by itself when signal returns.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = if (isOnline) "Signal: connected" else "Signal: none right now",
            color = if (isOnline) StatusGreen else StatusRed,
            fontWeight = FontWeight.Bold
        )
        Text("Saved posts waiting: $outboxCount", style = MaterialTheme.typography.bodySmall)
        if (outboxCount > 0 && isOnline) {
            Spacer(Modifier.height(6.dp))
            Button(onClick = onSendSavedPosts) { Text("Send saved posts now") }
        }
    }
}

// ============================ Shared pieces ============================

@Composable
private fun FieldLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

@Composable
private fun <T> ChipRow(options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(options.size) { index ->
            val option = options[index]
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option), style = MaterialTheme.typography.labelSmall) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FbBlue, selectedLabelColor = Color.White)
            )
        }
    }
}

@Composable
private fun EmptyNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
    )
}

private fun dial(context: android.content.Context, number: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${number.filter { it.isDigit() || it == '+' }}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
