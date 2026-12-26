@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.privatevault.app

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.sync.AttentionCause
import com.privatevault.app.sync.DeviceSyncPhase
import com.privatevault.app.sync.MemberStatus
import com.privatevault.app.sync.OverallSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// Sync state for Home, and acknowledgement of a user-started sync.
// ---------------------------------------------------------------------------------------------

/** Remembers that the user asked for a sync, so its finish or failure can be acknowledged. */
internal object SyncRequests {
    private val state = MutableStateFlow(0L)
    val requestedAt = state.asStateFlow()
    fun request() { state.value = System.currentTimeMillis() }
    fun clear() { state.value = 0L }
}

/** What a finished Sync now says, from the one sync status over every device and both transports. */
internal fun syncNowResult(viewModel: VaultViewModel): Pair<StatusKind, String> {
    val members = viewModel.pairedDevices.value.filter { it.status == MemberStatus.ACTIVE.name }
    val facts = viewModel.syncFacts(members, viewModel.deviceSyncStatus.value, viewModel.devicePeerStatus.value,
        viewModel.cloudSyncStatus.value, viewModel.syncConflicts.value.size, viewModel.rejectedSyncChanges.value)
    val overview = facts?.let { com.privatevault.app.sync.SyncOverviewRules.overview(it) }
        ?: return StatusKind.SUCCESS to "Synced."
    return when (overview.state) {
        OverallSync.UP_TO_DATE, OverallSync.NOT_YET -> StatusKind.SUCCESS to "Synced. Everything's up to date."
        OverallSync.WAITING -> StatusKind.INFO to "Synced. ${overview.waitingFor.joinToString { it.name }} still " +
            "${if (overview.waitingFor.size == 1) "needs" else "need"} your latest changes."
        OverallSync.WAITING_HERE -> StatusKind.WARNING to if (overview.missingFrom.isNotEmpty())
            "Synced. Some changes from ${overview.missingFrom.joinToString { it.name }} haven't arrived here yet."
            else "Synced. Some changes are still waiting to apply."
        OverallSync.CONFLICTS -> StatusKind.WARNING to "Synced. Some conflicts need your review."
        else -> StatusKind.WARNING to "Synced, but sync needs attention. Open Devices & sync."
    }
}

/** Shows a notice when a user-started sync finishes or fails. Automatic syncs stay quiet. */
@Composable
internal fun SyncAcknowledgementEffect(viewModel: VaultViewModel) {
    val requested by SyncRequests.requestedAt.collectAsStateWithLifecycle()
    val status by viewModel.deviceSyncStatus.collectAsStateWithLifecycle()
    var sawActivity by remember(requested) { mutableStateOf(false) }
    LaunchedEffect(requested, status.phase) {
        if (requested == 0L) return@LaunchedEffect
        when (status.phase) {
            DeviceSyncPhase.SEARCHING, DeviceSyncPhase.FOUND, DeviceSyncPhase.CONNECTING,
            DeviceSyncPhase.TRANSFERRING -> sawActivity = true
            DeviceSyncPhase.CHECKED -> if (sawActivity) {
                SyncRequests.clear()
                // "Up to date" only when the one status says so: one device answering is not all of them (H1).
                val (kind, message) = withContext(Dispatchers.IO) { syncNowResult(viewModel) }
                viewModel.notify(message, kind)
            }
            DeviceSyncPhase.RECEIVED -> if (sawActivity) {
                SyncRequests.clear(); viewModel.notify("Synced. Some changes are still waiting to apply.", StatusKind.WARNING)
            }
            DeviceSyncPhase.ATTENTION -> {
                SyncRequests.clear()
                // Sync now also runs a Google Drive pass: a Wi-Fi miss is no failure while Drive works.
                val cloud = viewModel.cloudSyncStatus.value
                if (com.privatevault.app.sync.SyncOverviewRules.isReachFailure(status.detail) && cloud.connected &&
                    !cloud.needsSignIn && cloud.lastError == null)
                    viewModel.notify("Wi-Fi couldn't reach your devices. Sync continues through Google Drive.", StatusKind.INFO)
                else viewModel.notify("Sync didn't finish. ${status.detail}".trim(), StatusKind.ERROR)
            }
            else -> Unit
        }
    }
    LaunchedEffect(requested) {
        if (requested == 0L) return@LaunchedEffect
        delay(90_000)
        if (SyncRequests.requestedAt.value == requested) {
            SyncRequests.clear()
            viewModel.notify("Still looking for your devices. Sync keeps trying in the background.", StatusKind.INFO)
        }
    }
}

internal data class HomeSync(
    val pairedDevices: Int = 0,
    val phase: DeviceSyncPhase = DeviceSyncPhase.OFF,
    val detail: String = "",
    val lastChecked: Long = 0L,
    val waiting: String? = null,
    val conflicts: Int = 0,
    val rejected: Int = 0,
    val transferOfferedHere: Boolean = false,
    val transferReadyToComplete: Boolean = false,
    val managerName: String = "",
    val driveConnected: Boolean = false,
    /** One status over Wi-Fi and Google Drive ([com.privatevault.app.sync.SyncOverviewRules]); null until read. */
    val overview: com.privatevault.app.sync.SyncOverview? = null,
    val overviewText: SyncOverviewText? = null,
    /** The Google Play build checks on Wi-Fi in the background at sync windows ([com.privatevault.app.sync.SyncWindowScheduler]). */
    val backgroundChecks: Boolean = false,
)

/** Collects what Home needs to know about sync. Disk reads for timestamps happen off the main thread. */
@Composable
internal fun rememberHomeSync(viewModel: VaultViewModel): HomeSync {
    val status by viewModel.deviceSyncStatus.collectAsStateWithLifecycle()
    val peerStatus by viewModel.devicePeerStatus.collectAsStateWithLifecycle()
    val members by viewModel.pairedDevices.collectAsStateWithLifecycle()
    val conflicts by viewModel.syncConflicts.collectAsStateWithLifecycle()
    val rejected by viewModel.rejectedSyncChanges.collectAsStateWithLifecycle()
    val transfer by viewModel.authorityTransfer.collectAsStateWithLifecycle()
    val managerId by viewModel.syncManagerDeviceId.collectAsStateWithLifecycle()
    val local by viewModel.localSyncDevice.collectAsStateWithLifecycle()
    val cloud by viewModel.cloudSyncStatus.collectAsStateWithLifecycle()
    val active = members.filter { it.status == MemberStatus.ACTIVE.name }
    val ids = active.map { it.deviceId }
    val context = androidx.compose.ui.platform.LocalContext.current
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); tick++ } }
    // A Drive pass records signed contact times and progress too, so its state is a key next to the Wi-Fi phase.
    val details by produceState(Pair(null as String?, null as com.privatevault.app.sync.SyncFacts?),
        status, peerStatus, active, cloud, conflicts.size, rejected, tick) {
        value = withContext(Dispatchers.IO) {
            val waiting = if (ids.isEmpty()) null else runCatching { viewModel.deviceSyncQueueStatus() }.getOrNull()
            val facts = if (ids.isEmpty()) null
                else viewModel.syncFacts(active, status, peerStatus, cloud, conflicts.size, rejected)
            waiting to facts
        }
    }
    val words = rememberSyncWords()
    val facts = details.second
    val overview = facts?.let { com.privatevault.app.sync.SyncOverviewRules.overview(it) }
    val me = local?.deviceId
    return HomeSync(
        pairedDevices = active.size, phase = status.phase, detail = status.detail,
        lastChecked = overview?.lastSynced ?: 0L, waiting = details.first, conflicts = conflicts.size, rejected = rejected,
        transferOfferedHere = transfer?.let { it.targetDeviceId == me && !it.accepted } == true,
        transferReadyToComplete = transfer?.accepted == true && managerId != null && managerId == me,
        managerName = (members + listOfNotNull(local)).firstOrNull { it.deviceId == managerId }?.displayName.orEmpty(),
        driveConnected = cloud.connected,
        overview = overview,
        overviewText = if (facts != null && overview != null) syncOverviewText(facts, overview, words) else null,
        backgroundChecks = com.privatevault.app.sync.SyncWindowScheduler.enabled(context),
    )
}

internal data class AttentionItem(val kind: StatusKind, val title: String, val detail: String? = null, val onClick: () -> Unit)

internal data class CalmLine(val kind: StatusKind, val text: String)

private fun syncAttention(sync: HomeSync, now: Long, openDevices: () -> Unit): List<AttentionItem> = buildList {
    if (sync.transferOfferedHere) add(AttentionItem(StatusKind.INFO, "Accept managing role?",
        "${sync.managerName.ifBlank { "The managing device" }} offered this device the role", openDevices))
    if (sync.transferReadyToComplete) add(AttentionItem(StatusKind.SUCCESS, "Complete the managing-role transfer",
        "The other device accepted", openDevices))
    if (sync.pairedDevices == 0) return@buildList
    if (sync.conflicts > 0) add(AttentionItem(StatusKind.ERROR,
        "${sync.conflicts} sync ${if (sync.conflicts == 1) "conflict" else "conflicts"} to review", null, openDevices))
    if (sync.rejected > 0) add(AttentionItem(StatusKind.WARNING,
        "${sync.rejected} ${if (sync.rejected == 1) "change" else "changes"} couldn't apply", "Retry from Devices & sync", openDevices))
    val overview = sync.overview
    val text = sync.overviewText
    // One status over Wi-Fi and Google Drive: a Wi-Fi miss while Drive delivers is not a problem here.
    if (overview != null && text != null) when (overview.state) {
        OverallSync.ATTENTION -> if (overview.cause != AttentionCause.REJECTED)
            add(AttentionItem(StatusKind.ERROR, text.title, text.detail.takeIf { it.isNotBlank() }, openDevices))
        OverallSync.KEYS, OverallSync.STALE -> add(AttentionItem(text.kind, text.title, text.detail, openDevices))
        OverallSync.WAITING_HERE -> add(AttentionItem(StatusKind.WARNING, sync.waiting ?: "Changes are waiting to apply", null, openDevices))
        else -> Unit
    } else when {
        sync.phase == DeviceSyncPhase.ATTENTION -> add(AttentionItem(StatusKind.ERROR, "Sync needs attention",
            sync.detail.takeIf { it.isNotBlank() }, openDevices))
        sync.phase == DeviceSyncPhase.RECEIVED -> add(AttentionItem(StatusKind.WARNING, "Changes are waiting to apply", null, openDevices))
        sync.waiting != null && sync.phase == DeviceSyncPhase.CHECKED -> add(AttentionItem(StatusKind.WARNING, sync.waiting, null, openDevices))
    }
}

private fun calmLine(sync: HomeSync, itemCount: Int, now: Long): CalmLine = when {
    sync.pairedDevices == 0 -> CalmLine(StatusKind.SUCCESS, "Unlocked. Stored on this device only.")
    sync.phase == DeviceSyncPhase.TRANSFERRING || sync.phase == DeviceSyncPhase.CONNECTING ->
        CalmLine(StatusKind.PROGRESS, "Syncing with your devices…")
    sync.overview?.state == OverallSync.WAITING && sync.overviewText != null ->
        CalmLine(StatusKind.INFO, sync.overviewText.title)
    sync.overview?.state == OverallSync.UP_TO_DATE && sync.lastChecked > 0 ->
        CalmLine(StatusKind.SUCCESS, "Everything's in sync · ${relativeTimeShort(sync.lastChecked, now)}")
    sync.phase == DeviceSyncPhase.SEARCHING || sync.phase == DeviceSyncPhase.FOUND ->
        CalmLine(StatusKind.PROGRESS, "Looking for your devices…")
    sync.phase == DeviceSyncPhase.PAUSED -> CalmLine(StatusKind.NEUTRAL,
        when {
            com.privatevault.app.sync.LanSyncService.autoSyncAvailable -> "Automatic sync is paused"
            sync.backgroundChecks -> "Checks on Wi-Fi in the background"
            else -> "Syncs when you open Nuvori"
        })
    sync.phase == DeviceSyncPhase.WAITING -> CalmLine(StatusKind.NEUTRAL, "Waiting for Wi-Fi to sync")
    sync.phase == DeviceSyncPhase.OFF -> CalmLine(StatusKind.NEUTRAL, "Device sync is off")
    // A state other than up to date never reads as in sync (H1).
    sync.overview != null && sync.overviewText != null && sync.overview.state != OverallSync.UP_TO_DATE ->
        CalmLine(sync.overviewText.kind, sync.overviewText.title)
    sync.lastChecked > 0 -> CalmLine(StatusKind.SUCCESS, "Everything's in sync · ${relativeTimeShort(sync.lastChecked, now)}")
    else -> CalmLine(StatusKind.SUCCESS, "Everything's in sync")
}

// ---------------------------------------------------------------------------------------------
// Header
// ---------------------------------------------------------------------------------------------

/** Greeting, item count and lock. The round search button searches everything, so Home has no field. */
@Composable
internal fun HomeHeader(itemCount: Int, onLock: () -> Unit, modifier: Modifier = Modifier) {
    // Read again each time the screen comes back, so "Good morning" doesn't last into the evening.
    var hour by remember { mutableIntStateOf(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) }
    val headerLifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(headerLifecycle) {
        headerLifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    }
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        NuvoriLogo(Modifier.size(32.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(greeting(hour), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            Text(androidx.compose.ui.platform.LocalContext.current.resources.getQuantityString(R.plurals.sc_home_item_count, itemCount, itemCount),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onLock, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Lock, contentDescription = stringResource(R.string.lock_vault), modifier = Modifier.size(22.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Home content
// ---------------------------------------------------------------------------------------------

@Composable
internal fun HomeScreen(
    entries: List<EntryWithDetails>,
    open: (String) -> Unit,
    openCategory: (EntryType) -> Unit,
    modifier: Modifier,
    passkeyCount: Int = 0,
    openPasskeys: () -> Unit = {},
    groupCount: Int = 0,
    openGroups: () -> Unit = {},
    signInCount: Int = 0,
    openSignIns: () -> Unit = {},
    sync: HomeSync = HomeSync(),
    membershipNotice: MembershipNotice? = null,
    dismissMembershipNotice: () -> Unit = {},
    listState: LazyListState? = null,
    openDevices: () -> Unit = {},
    onAdd: () -> Unit = {},
    onSyncNow: () -> Unit = {},
    onScanImport: () -> Unit = {},
    /** A switch to the managing device's new master password, when one is owed. */
    switchBanner: @Composable () -> Unit = {},
    /** How many PINs there are; [entries] never holds one. */
    pinCount: Int = 0,
    /** What the person chose to see here (Settings > Home & bottom bar). */
    layout: HomeLayout = HomeLayout(),
    /** The section to mark "Most used" ([rememberMostUsedPlace]). It gets a tile even when [layout] hides it. */
    mostUsed: HomePlace? = null,
    onEdit: (() -> Unit)? = null,
    openMore: () -> Unit = {},
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    val expiring = remember(entries) {
        entries.filter { it.entry.type == EntryType.CARD && cardExpiryKind(it.entry.tertiaryValue) != null }
    }
    val attention = buildList {
        addAll(syncAttention(sync, now, openDevices))
        // Someone who took Cards off Home doesn't want a card at its top either.
        if (HomePlace.CARDS !in layout.hidden) expiring.take(3).forEach { item ->
            val kind = cardExpiryKind(item.entry.tertiaryValue) ?: return@forEach
            add(AttentionItem(kind, "${item.entry.title} ${if (kind == StatusKind.ERROR) "has expired" else "expires soon"}",
                "Card ending ${item.entry.primaryValue.filter(Char::isDigit).takeLast(4)}") { open(item.entry.id) })
        }
    }
    val counts = remember(entries, pinCount, passkeyCount, groupCount, signInCount) {
        val types = homeCounts(entries.map { it.entry.type }, pinCount)
        HomePlace.entries.associateWith { place ->
            when (place) {
                HomePlace.PASSKEYS -> passkeyCount
                HomePlace.GROUPS -> groupCount
                HomePlace.SIGN_INS -> signInCount
                else -> types.getValue(place.type!!)
            }
        }
    }
    val onlyInMore = HomeLayoutRules.onlyInMore(layout, counts, mostUsed)
    val state = listState ?: androidx.compose.foundation.lazy.rememberLazyListState()
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 760.dp).fillMaxWidth(), state = state,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = searchButtonPadding(24.dp)),
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item(key = "status") {
                Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    membershipNotice?.let { MembershipNoticeBanner(it, onDismiss = dismissMembershipNotice, onOpenDevices = openDevices) }
                    switchBanner()
                    if (attention.isEmpty()) CalmStatusLine(calmLine(sync, entries.size, now))
                    else attention.forEach { AttentionRow(it) }
                }
            }
            item(key = "categories") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(stringResource(R.string.your_vault), action = onEdit?.let { stringResource(R.string.hl_edit) },
                        actionSpoken = stringResource(R.string.hl_edit_spoken), onAction = onEdit)
                    // Sign-in methods come from Nuvori for Windows; More > Sign-ins reaches them when there are none.
                    val shown = HomeLayoutRules.tiles(layout, mostUsed).filter { it != HomePlace.SIGN_INS || signInCount > 0 }
                    if (shown.isNotEmpty()) CategoryGrid(shown.map { place ->
                        CategoryTile(place.label(), counts.getValue(place), place.icon, place.tintIndex?.let { tint(it) } ?: neutralTint(),
                            place == mostUsed,
                            when (place) {
                                HomePlace.PASSKEYS -> openPasskeys
                                HomePlace.GROUPS -> openGroups
                                HomePlace.SIGN_INS -> openSignIns
                                else -> {{ openCategory(place.type!!) }}
                            })
                    })
                    // Hidden items never look lost: this says how many there are and leads to them.
                    if (onlyInMore > 0) OnlyInMoreRow(onlyInMore, openMore)
                }
            }
            if (layout.quickActions) item(key = "actions") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(stringResource(R.string.quick_actions))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val syncing = sync.phase == DeviceSyncPhase.TRANSFERRING || sync.phase == DeviceSyncPhase.CONNECTING
                        QuickActionTile(NuvoriIcons.Add, stringResource(R.string.add), Modifier.weight(1f), onClick = onAdd)
                        QuickActionTile(NuvoriIcons.Sync, if (syncing) "Syncing" else "Sync now", Modifier.weight(1f),
                            busy = syncing, onClick = onSyncNow)
                        QuickActionTile(NuvoriIcons.Scan, stringResource(R.string.scan_or_import), Modifier.weight(1f), onClick = onScanImport)
                    }
                }
            }
        }
    }
}

@Composable
private fun OnlyInMoreRow(count: Int, openMore: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().clip(NuvoriShapes.Card).tappable(pressedScale = .99f, onClick = openMore)
        .heightIn(min = 48.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(pluralStringResource(R.plurals.hl_only_in_more, count, count), Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium, color = muted)
        Icon(NuvoriIcons.ChevronRight, contentDescription = null, tint = muted, modifier = Modifier.size(18.dp))
    }
}

/** Kept for existing callers and tests; Home is now [HomeScreen]. */
@Composable
internal fun Dashboard(entries: List<EntryWithDetails>, select: (String) -> Unit,
    openCategory: (EntryType) -> Unit, modifier: Modifier, passkeyCount: Int = 0,
    openPasskeys: () -> Unit = {}, groupCount: Int = 0, openGroups: () -> Unit = {}) =
    HomeScreen(entries, select, openCategory, modifier, passkeyCount, openPasskeys, groupCount, openGroups)

/** Expired cards are errors; cards expiring within 90 days are warnings. */
internal fun cardExpiryKind(value: String): StatusKind? {
    val parts = value.trim().split('/', '-', ' ')
    val month = parts.getOrNull(0)?.toIntOrNull() ?: return null
    var year = parts.getOrNull(1)?.toIntOrNull() ?: return null
    if (year < 100) year += 2000
    if (month !in 1..12) return null
    val end = Calendar.getInstance(Locale.US).apply { clear(); set(year, month, 1); add(Calendar.MILLISECOND, -1) }.timeInMillis
    val now = System.currentTimeMillis()
    return when {
        end < now -> StatusKind.ERROR
        end - now <= 90L * 24 * 60 * 60 * 1000 -> StatusKind.WARNING
        else -> null
    }
}

@Composable
private fun neutralTint() = Tint(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun CalmStatusLine(line: CalmLine) {
    val colors = statusColors(line.kind)
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusIcon(line.kind, colors.accent, size = 16.dp)
        Text(line.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AttentionRow(item: AttentionItem) {
    val colors = statusColors(item.kind)
    Surface(Modifier.fillMaxWidth().clip(NuvoriShapes.Card).tappable(onClick = item.onClick),
        color = colors.container, contentColor = colors.content, shape = NuvoriShapes.Card) {
        // The same row heights as everywhere: 56 dp for one line, 72 dp with a detail line.
        Row(Modifier.heightIn(min = if (item.detail == null) 56.dp else 72.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatusIcon(item.kind, colors.accent)
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                item.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            Icon(NuvoriIcons.ChevronRight, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
        }
    }
}

private data class CategoryTile(val label: String, val count: Int, val icon: ImageVector, val tint: Tint, val mostUsed: Boolean,
    val onClick: () -> Unit)

@Composable
private fun CategoryGrid(tiles: List<CategoryTile>) {
    val hairline = MaterialTheme.colorScheme.hairline
    HairlineCard(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = when {
                maxWidth >= 640.dp -> tiles.size
                maxWidth >= 280.dp -> minOf(4, tiles.size)
                else -> minOf(2, tiles.size)
            }
            Column {
                tiles.chunked(columns).forEachIndexed { rowIndex, row ->
                    if (rowIndex > 0) HorizontalDivider(color = hairline)
                    Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                        row.forEachIndexed { index, tile ->
                            if (index > 0) VerticalDivider(color = hairline)
                            CategoryCell(tile, Modifier.weight(1f))
                        }
                        repeat(columns - row.size) {
                            VerticalDivider(color = hairline)
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryCell(tile: CategoryTile, modifier: Modifier) {
    val spoken = if (tile.mostUsed) "${tile.label}, ${tile.count}, $MOST_USED_SPOKEN" else "${tile.label}, ${tile.count}"
    Box(modifier.tappable(pressedScale = .96f, onClick = tile.onClick)
        .semantics(mergeDescendants = true) { contentDescription = spoken }) {
        Column(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            TintedIcon(tile.icon, tile.tint, size = 28.dp)
            Text(tile.count.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                lineHeight = 20.sp)
            Text(tile.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
        if (tile.mostUsed) MostUsedBadge(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp))
    }
}

@Composable
private fun QuickActionTile(icon: ImageVector, label: String, modifier: Modifier, busy: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(modifier.clip(NuvoriShapes.Card).tappable(onClick = onClick), shape = NuvoriShapes.Card,
        color = scheme.raised, border = androidx.compose.foundation.BorderStroke(1.dp, scheme.hairline)) {
        Column(Modifier.heightIn(min = 76.dp).padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (busy) StatusIcon(StatusKind.PROGRESS, scheme.primary, size = 22.dp)
            else Icon(icon, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(22.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Sheets
// ---------------------------------------------------------------------------------------------

/**
 * Pick what to add. Every item type, with its shared icon and color. Other cards wait, with the reason and an (i),
 * while [otherCardsWaiting] names devices that must update first (WALL-1); PINs the same way with [pinsWaiting].
 */
@Composable
internal fun AddTypeSheet(onDismiss: () -> Unit, otherCardsWaiting: String? = null, pinsWaiting: String? = null, onPick: (EntryType) -> Unit) {
    val types = listOf(
        EntryType.PASSWORD to "Website or app sign-in",
        EntryType.CARD to "Credit or debit card",
        EntryType.PASS to (otherCardsWaiting ?: stringResource(R.string.oc_add_hint)),
        EntryType.AUTHENTICATOR to "Two-step verification code",
        EntryType.PIN to (pinsWaiting ?: stringResource(R.string.pins_add_hint)),
        EntryType.NOTE to "Private text",
        EntryType.QUESTION to "Question and answer",
        EntryType.AUTOFILL to "Name, email, phone, address",
    )
    NuvoriSheet(stringResource(R.string.add_to_your_vault), onDismiss) {
        types.forEachIndexed { index, (type, hint) ->
            if (type == EntryType.PASS && otherCardsWaiting != null)
                SheetRow(type.icon, tint(type.tintIndex), type.itemLabel, hint, index, types.size, enabled = false,
                    info = SettingsInfo(stringResource(R.string.oc_info_title), stringResource(R.string.oc_wait_info))) {}
            else if (type == EntryType.PIN && pinsWaiting != null)
                SheetRow(type.icon, tint(type.tintIndex), type.itemLabel, hint, index, types.size, enabled = false,
                    info = SettingsInfo(stringResource(R.string.pins_wait_title), stringResource(R.string.pins_wait_info))) {}
            else SheetRow(type.icon, tint(type.tintIndex), type.itemLabel, hint, index, types.size) { onPick(type) }
        }
    }
}

/** Scanning and import shortcuts. */
@Composable
internal fun ScanImportSheet(onDismiss: () -> Unit, scanCode: () -> Unit, importCodes: () -> Unit, importPasswords: () -> Unit,
    restoreBackup: () -> Unit) {
    val rows = listOf(
        Triple(NuvoriIcons.Scan, "Scan a setup QR", "Add a two-step code with the camera") to scanCode,
        Triple(NuvoriIcons.Code, "Import authenticator codes", "From Google Authenticator or OneAuth") to importCodes,
        Triple(NuvoriIcons.Import, "Import passwords", "Browser or password manager export") to importPasswords,
        Triple(NuvoriIcons.History, "Restore a backup", "Google Drive or .pvault file") to restoreBackup,
    )
    NuvoriSheet(stringResource(R.string.scan_or_import), onDismiss) {
        rows.forEachIndexed { index, (row, action) ->
            SheetRow(row.first, tint(if (index == 0) 0 else 1), row.second, row.third, index, rows.size, onClick = action)
        }
    }
}

@Composable
internal fun NuvoriSheet(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = NuvoriShapes.Sheet, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 12.dp).semantics { heading() })
            content()
        }
    }
}

@Composable
private fun SheetRow(icon: ImageVector, tint: Tint, title: String, hint: String, index: Int, count: Int,
    enabled: Boolean = true, info: SettingsInfo? = null, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    // A row that can't be used yet keeps its place, reads as unavailable, and says why; its (i) says more.
    Row(Modifier.fillMaxWidth().groupedSegment(index, count, scheme.raised, scheme.hairline)
        .clip(segmentShape(index, count))
        .then(if (enabled) Modifier.tappable(pressedScale = .985f, onClick = onClick) else Modifier.semantics { disabled() })
        .heightIn(min = 72.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TintedIcon(icon, tint, size = 36.dp, modifier = if (enabled) Modifier else Modifier.alpha(.5f))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        if (info != null) InfoButton(info)
        else Icon(NuvoriIcons.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

/** A row of a [NuvoriSheet] on another screen (note templates), drawn like the Add sheet's rows. */
@Composable
internal fun NuvoriSheetRow(icon: ImageVector, tint: Tint, title: String, hint: String, index: Int, count: Int, onClick: () -> Unit) =
    SheetRow(icon, tint, title, hint, index, count, onClick = onClick)
