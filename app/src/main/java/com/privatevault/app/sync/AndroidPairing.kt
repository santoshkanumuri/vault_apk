package com.privatevault.app.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.InetAddresses
import android.net.NetworkCapabilities
import androidx.room.withTransaction
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.privatevault.app.data.SyncMembershipEntity
import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.security.EncryptedPhotoStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ConnectException
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.io.EOFException
import java.io.IOException
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/** [hotspotHint]: a failure where the devices likely couldn't reach each other, so a phone's hotspot may help (SYNC-6a). */
data class PairingUiState(val stage: String = "idle", val invitation: String = "",
    val confirmation: String = "", val message: String = "", val hotspotHint: Boolean = false)

internal data class PairingInvitation(val address: String, val port: Int, val session: String,
    val vault: String, val code: String) {
    fun encode(): String = "nuvori-pair://v3/" + Base64.getUrlEncoder().withoutPadding().encodeToString(
        JsonObject().apply {
            addProperty("address", address); addProperty("port", port); addProperty("session", session)
            addProperty("vault", vault); addProperty("code", code)
        }.toString().toByteArray(Charsets.UTF_8))

    companion object {
        fun decode(value: String): PairingInvitation {
            require(value.length <= 2048 && value.startsWith("nuvori-pair://v3/")) { "Invalid pairing link" }
            val json = JsonParser.parseString(Base64.getUrlDecoder().decode(value.removePrefix("nuvori-pair://v3/"))
                .toString(Charsets.UTF_8)).asJsonObject
            val result = PairingInvitation(json.get("address").asString, json.get("port").asInt,
                json.get("session").asString, json.get("vault").asString, json.get("code").asString)
            require(result.port in 1024..65535 && result.session.length in 1..128 && result.vault.length in 1..128 &&
                result.code.length == 24 && result.code.all { it in '0'..'9' }) { "Invalid pairing link" }
            require(InetAddresses.parseNumericAddress(result.address).let {
                isPrivateAddress(it) && !it.isLinkLocalAddress
            }) { "Pair using a reachable local network" }
            return result
        }
    }
}

internal data class ReversePairingInvitation(val addresses: List<String>, val port: Int,
    val session: String, val code: String) {
    companion object {
        fun decode(value: String): ReversePairingInvitation {
            require(value.length <= 4096 && value.startsWith("nuvori-pair-reverse://v2/")) {
                "Invalid Windows pairing QR"
            }
            val json = JsonParser.parseString(Base64.getUrlDecoder()
                .decode(value.removePrefix("nuvori-pair-reverse://v2/"))
                .toString(Charsets.UTF_8)).asJsonObject
            val result = ReversePairingInvitation(json.getAsJsonArray("addresses").map { it.asString },
                json.get("port").asInt, json.get("session").asString, json.get("code").asString)
            require(result.port in 1024..65535 && result.session.length in 1..128 &&
                result.code.length == 24 && result.code.all { it in '0'..'9' }) {
                "Invalid Windows pairing QR"
            }
            require(result.addresses.size in 1..16 && result.addresses.distinct().size == result.addresses.size &&
                result.addresses.all { value -> InetAddresses.parseNumericAddress(value).let {
                    isPrivateAddress(it) && it.address.size == 4 && !it.isLinkLocalAddress
                } }) { "Invalid Windows pairing QR" }
            return result
        }
    }
}

class AndroidPairing(private val context: Context) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow(PairingUiState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null
    @Volatile private var listener: ServerSocket? = null
    @Volatile private var connection: Socket? = null
    @Volatile private var approval: CompletableDeferred<Boolean>? = null

    fun host(database: VaultDatabase, localKey: ByteArray, masterPassword: CharArray,
             reverseLink: String? = null) {
        val previous = job
        cancel()
        val key = localKey.copyOf()
        val password = masterPassword.copyOf()
        job = scope.launch {
            var committedHost = false
            try {
                previous?.join()
                val address = pairingAddress()
                val reverse = reverseLink?.let(ReversePairingInvitation::decode)
                val identity = AndroidDeviceIdentityStore(context).getOrCreate()
                val vaultId = requireNotNull(database.dao().settings()).vaultId
                database.prepareSyncGroup(AndroidDeviceIdentityStore(context))
                val server = if (reverse == null) ServerSocket().apply {
                    bind(InetSocketAddress(address, 0))
                    soTimeout = 120_000
                } else null
                listener = server
                val random = SecureRandom()
                val invitation = PairingInvitation(reverse?.addresses?.first() ?: address.hostAddress!!,
                    reverse?.port ?: requireNotNull(server).localPort,
                    reverse?.session ?: UUID.randomUUID().toString(), vaultId,
                    reverse?.code ?: CharArray(24) { ('0'.code + random.nextInt(10)).toChar() }.concatToString())
                mutableState.value = if (reverse == null) PairingUiState("offering", invitation.encode(),
                    message = "Scan this QR on the new device, or copy its link to Windows, within two minutes.")
                else PairingUiState("connecting", message = "Connecting to Windows on the local networkâ€¦")
                val deadline = android.os.SystemClock.elapsedRealtime() + 120_000
                repeat(if (reverse == null) 3 else 1) {
                    ensureActive()
                    require(android.os.SystemClock.elapsedRealtime() < deadline) { "Pairing expired" }
                    val socket = if (reverse == null) {
                        requireNotNull(server).soTimeout = (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(1).toInt()
                        server.accept()
                    } else connectReverse(reverse)
                    connection = socket
                    try {
                        socket.use {
                            socket.soTimeout = 30_000
                            val frames = SyncFrames(socket.getInputStream(), socket.getOutputStream())
                            if (reverse != null) frames.send(vaultId.toByteArray(Charsets.UTF_8), 128)
                            val result = pairingHandshake(frames, identity, invitation.code.toCharArray(),
                                invitation.session, vaultId, true)
                            try {
                                verifyMasterPassword(frames, identity, password, invitation.session,
                                    vaultId, true, result.peer)
                                EncryptedSyncChannel(frames, result.key, true).use { channel ->
                                    socket.soTimeout = PAIRING_CONFIRMATION_TIMEOUT_MS
                                    confirm(channel, result.confirmation)
                                    socket.soTimeout = 300_000
                                    requireDeviceCapacity(database.syncDao().memberships(vaultId)
                                        .filter { it.status == MemberStatus.ACTIVE.name }.mapTo(hashSetOf()) { it.deviceId },
                                        LanSyncService.store(context).snapshot()?.clientOnlyPeers.orEmpty(),
                                        result.peer.deviceId, result.peerPlatform == "windows")
                                    val member = SyncMembershipEntity.from(DeviceMembership(vaultId, result.peer.deviceId,
                                        if (result.peerPlatform == "windows") "Windows device" else "Android device",
                                        result.peer.publicKeyBase64Url, MemberStatus.ACTIVE, identity.deviceId,
                                        database.syncDao().membershipEvents(vaultId).size + 1L,
                                        SyncMembershipManager.verify(database.syncDao().membershipEvents(vaultId)
                                            .map { it.toEvent() }).keyEpoch))
                                    mutableState.value = PairingUiState("transferring", message = "Sending the encrypted vault copy…")
                                    val output = SyncChannelOutput(channel)
                                    val admission = try {
                                        SyncSnapshot(context, database, EncryptedPhotoStore(context))
                                            .export(output, key, result.key, member,
                                                windowsPeer = result.peerPlatform == "windows",
                                                joinerFeatures = result.peerFeatures)
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (failure: Exception) {
                                        // Without this the receiver sees a clean, empty copy and reports a read error.
                                        runCatching { output.abort(exportFailureReason(failure)) }
                                        throw ExportFailure(failure)
                                    }
                                    output.close()
                                    require(channel.receive().contentEquals("ready".toByteArray())) { "Enrollment was not prepared" }
                                    ensureActive()
                                    if (admission != null) database.withTransaction {
                                        database.syncDao().insertMembershipEvent(admission)
                                        database.syncDao().upsertMembership(member)
                                    }
                                    committedHost = true
                                    channel.send("commit".toByteArray())
                                    require(channel.receive().contentEquals("committed".toByteArray()))
                                    runCatching {
                                        LanSyncService.store(context).publish(database)
                                        LanSyncService.store(context).recordPeerPlatform(result.peer.deviceId, result.peerPlatform)
                                        LanSyncService.store(context).recordPeerAddress(result.peer.deviceId,
                                            socket.inetAddress.hostAddress!!)
                                    }
                                    mutableState.value = PairingUiState("paired", message = "The new device has the vault copy.")
                                }
                            } finally { result.key.fill(0) }
                        }
                        return@launch
                    } catch (failure: CancellationException) { throw failure }
                    catch (failure: Exception) {
                        if (mutableState.value.stage != "offering") throw failure
                        mutableState.value = PairingUiState("offering", invitation.encode(),
                            message = "A connection closed before confirmation. Scan this QR again.")
                    } finally { connection = null }
                }
                error("Pairing attempts exhausted")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (committedHost) {
                    runCatching { LanSyncService.store(context).publish(database) }
                    mutableState.value = PairingUiState("enrolled_pending", message =
                        "Enrollment was saved, but final confirmation was lost. If the other device has the vault, use Sync now. If it is still empty, pair that same device again.")
                } else mutableState.value = PairingUiState("failed", message =
                    if (reverseLink != null && mutableState.value.stage == "connecting" &&
                        (failure is ConnectException || failure is PairingConnectTimeout ||
                            failure is java.net.NoRouteToHostException))
                        "Windows did not answer. Keep its QR open and allow Nuvori through the PC's firewall on this local network."
                    else pairingFailure(failure, mutableState.value.stage),
                    hotspotHint = PairingHotspotRules.suggest(failure, mutableState.value.stage))
            }
            finally { listener?.close(); listener = null; key.fill(0); password.fill('\u0000') }
        }
    }

    fun join(database: VaultDatabase, localKey: ByteArray, link: String, masterPassword: CharArray) {
        val previous = job
        cancel()
        mutableState.value = PairingUiState("connecting", message = "QR read. Checking the invitation…")
        val key = localKey.copyOf()
        val password = masterPassword.copyOf()
        job = scope.launch {
            var committedJoin = false
            try {
                previous?.join()
                val invitation = PairingInvitation.decode(link.trim())
                val populated = !(database.dao().allEntries().isEmpty() && database.dao().allPasskeys().isEmpty() &&
                    database.dao().allGroupsWithEntries().isEmpty())
                val currentVault = requireNotNull(database.dao().settings()).vaultId
                // A device still in a group whose managing device it marked as lost may join another group.
                val frozen = database.syncDao().lostManager(currentVault) != null
                require(frozen || database.syncDao().memberships(currentVault)
                    .none { it.deviceId != AndroidDeviceIdentityStore(context).getOrCreate().deviceId &&
                        it.status == MemberStatus.ACTIVE.name }) { "This vault is already paired" }
                val identity = AndroidDeviceIdentityStore(context).getOrCreate()
                mutableState.value = PairingUiState("connecting", message = "Connecting to the other phone…")
                val socket = Socket()
                connection = socket
                socket.use {
                    val address = InetAddresses.parseNumericAddress(invitation.address)
                    bindSyncSocket(context.getSystemService(ConnectivityManager::class.java), socket, address)
                    connectPairingSocket(socket, InetSocketAddress(address, invitation.port), 10_000)
                    socket.soTimeout = 30_000
                    val frames = SyncFrames(socket.getInputStream(), socket.getOutputStream())
                    val result = pairingHandshake(frames, identity, invitation.code.toCharArray(), invitation.session, invitation.vault, false)
                    // Items stay only with a host that merges by ID; an older host needs an empty vault.
                    val merge = populated && MergeJoinRules.FEATURE in result.peerFeatures
                    if (populated && !merge) { result.key.fill(0); throw IllegalArgumentException("Join from an empty vault") }
                    // lock-code-v1: an older build would show this phone's locked items open, as when it joins (SyncSnapshot).
                    if (merge && LockCodeRules.FEATURE !in result.peerFeatures && database.dao().hasLockedItems()) {
                        result.key.fill(0)
                        throw IllegalArgumentException("Update Nuvori on the other device first. This phone has locked items.")
                    }
                    try {
                        verifyMasterPassword(frames, identity, password, invitation.session,
                            invitation.vault, false, result.peer)
                        EncryptedSyncChannel(frames, result.key, false).use { channel ->
                            socket.soTimeout = PAIRING_CONFIRMATION_TIMEOUT_MS
                            confirm(channel, result.confirmation)
                            socket.soTimeout = 300_000
                            mutableState.value = PairingUiState("transferring", message = "Receiving the encrypted vault copy…")
                            val snapshot = SyncSnapshot(context, database, EncryptedPhotoStore(context))
                            var merged: Pair<MergeJoin.Summary, List<com.privatevault.app.data.VaultPhoto>>? = null
                            // Joining turns watch codes off, and the open vault then erases them from the watch.
                            val watchOn = database.dao().settings()?.watchSyncEnabled == true
                            snapshot.prepare(SyncChannelInput(channel), key, result.key, invitation.vault, identity.deviceId,
                                result.peer, result.peerFeatures).use { prepared ->
                                // A merge writes into a populated vault: a local backup comes first.
                                if (merge) {
                                    mutableState.value = PairingUiState("transferring", message = "Saving a backup of this device's items…")
                                    MergeJoin.keepUnappliedBeforeJoin(context, database, key)
                                    MergeJoin.backupBeforeJoin(context, database, password, key)
                                }
                                channel.send("ready".toByteArray())
                                require(channel.receive().contentEquals("commit".toByteArray()))
                                ensureActive()
                                merged = snapshot.commit(prepared, merge)
                                committedJoin = true
                                channel.send("committed".toByteArray())
                            }
                            merged?.let { (_, photos) -> runCatching { MergeJoin.publishPhotos(context, database, photos, key) } }
                            // A leave request this same identity signed must not remove it again later.
                            runCatching { LanSyncService.store(context).clearPendingLeaveOf(identity.deviceId) }
                            runCatching {
                                LanSyncService.store(context).publish(database)
                                LanSyncService.store(context).recordPeerAddress(result.peer.deviceId,
                                    invitation.address)
                            }
                            mutableState.value = PairingUiState("paired", message = listOfNotNull(
                                "Vault received. Both devices use the same master password.", merged?.first?.describe(),
                                if (watchOn) context.getString(com.privatevault.app.R.string.watch_group_joined) else null)
                                .joinToString(" "))
                        }
                    } finally { result.key.fill(0) }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { mutableState.value = if (committedJoin)
                PairingUiState("paired", message = "Vault received. The other phone may still be waiting for confirmation.")
                else PairingUiState("failed", message = pairingFailure(failure, mutableState.value.stage),
                    hotspotHint = PairingHotspotRules.suggest(failure, mutableState.value.stage)) }
            finally { connection = null; key.fill(0); password.fill('\u0000') }
        }
    }

    fun approve() { approval?.complete(true) }

    override fun close() { cancel(); scope.cancel() }

    fun cancel() {
        job?.cancel(); job = null
        approval?.cancel(); approval = null
        runCatching { connection?.close() }; connection = null
        runCatching { listener?.close() }; listener = null
        mutableState.value = PairingUiState()
    }

    private suspend fun confirm(channel: EncryptedSyncChannel, code: String) {
        val pending = CompletableDeferred<Boolean>()
        approval = pending
        mutableState.value = PairingUiState("confirm", confirmation = code,
            message = "Check that both devices show this code, then confirm on each device within two minutes.")
        try { awaitPairingApproval(pending, PAIRING_CONFIRMATION_TIMEOUT_MS.toLong()) }
        finally { approval = null }
        channel.send("approved".toByteArray())
        require(channel.receive().contentEquals("approved".toByteArray())) { "The other phone did not approve" }
    }

    private fun verifyMasterPassword(frames: SyncFrames, identity: DeviceIdentity, password: CharArray,
        session: String, vaultId: String, creator: Boolean, peer: DeviceIdentity) {
        try {
            pairingHandshake(frames, identity, password.copyOf(), "$session-master", vaultId,
                creator, expectedPeer = peer, masterPassword = true).key.fill(0)
        } catch (failure: IOException) { throw failure }
        catch (_: Exception) {
            throw IllegalArgumentException("The master passwords do not match. Use the same password on both devices.")
        }
    }

    private fun pairingAddress(): InetAddress {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        return localSyncRoutes(manager).firstOrNull()?.address ?: error("Connect to Wi-Fi to pair")
    }

    private suspend fun connectReverse(invitation: ReversePairingInvitation): Socket {
        var lastFailure: Exception = ConnectException("No Windows address answered")
        for (address in invitation.addresses) {
            currentCoroutineContext().ensureActive()
            val socket = Socket()
            connection = socket
            try {
                val peerAddress = InetAddresses.parseNumericAddress(address)
                bindSyncSocket(context.getSystemService(ConnectivityManager::class.java), socket, peerAddress)
                connectPairingSocket(socket, InetSocketAddress(peerAddress, invitation.port), 2_000)
                return socket
            } catch (failure: Exception) {
                socket.close()
                lastFailure = failure
            }
        }
        throw lastFailure
    }
}

/** Marks a failure while this phone prepared the vault copy, so the message names this phone. */
internal class ExportFailure(override val cause: Exception) : Exception(cause.message, cause)

/** The app's own short requirement messages are safe to show; others are named by type only. */
internal fun exportFailureReason(failure: Exception): String {
    val text = failure.message
    val own = (failure is IllegalArgumentException || failure is IllegalStateException) &&
        text != null && text.length < 160 && text != "Failed requirement." &&
        text != "Required value was null." && text != "Check failed."
    return if (own) text!! else "The phone could not prepare the vault copy (${failure.javaClass.simpleName})"
}

internal suspend fun awaitPairingApproval(pending: Deferred<Boolean>, timeoutMs: Long) {
    if (withTimeoutOrNull(timeoutMs) { pending.await() } != true)
        throw SocketTimeoutException("Matching-code confirmation expired")
}

private const val PAIRING_CONFIRMATION_TIMEOUT_MS = 120_000

internal class PairingConnectTimeout(cause: SocketTimeoutException) : IOException(cause)

private fun connectPairingSocket(socket: Socket, address: InetSocketAddress, timeoutMs: Int) {
    try { socket.connect(address, timeoutMs) }
    catch (failure: SocketTimeoutException) { throw PairingConnectTimeout(failure) }
}

internal fun pairingFailure(failure: Exception, stage: String): String = when {
    failure is ExportFailure && failure.cause is JoinerUpdateNeeded -> failure.cause.message!!
    failure is ExportFailure -> "This phone could not send the vault copy: ${exportFailureReason(failure.cause)}"
    failure is PeerSnapshotFailure -> "The other phone could not send the vault copy: ${failure.message}"
    failure.message == "Join from an empty vault" ->
        "This phone already has items. To keep them, update Nuvori on the other device first. Or join from an empty vault."
    failure.message == "This vault is already paired" ->
        "This vault is already paired. Use Sync now instead of scanning the QR again."
    failure.message == "Connect to Wi-Fi to pair" -> "Connect this phone to Wi-Fi and try again."
    failure.message?.startsWith("The master passwords do not match") == true -> failure.message!!
    failure.message == "Invalid pairing link" || failure.message == "Pair using a reachable local network" ->
        "The QR is not a valid local pairing invitation. Generate a new QR on the other phone."
    // Refused means the other phone answered but had stopped offering, usually because it locked.
    failure is ConnectException && failure.message?.contains("ECONNREFUSED") == true ->
        "QR read, but the other phone stopped offering pairing. Keep its pairing screen open and unlocked, then scan a new QR."
    failure is ConnectException || failure is java.net.NoRouteToHostException ||
        failure is PairingConnectTimeout ->
        "QR read, but this phone cannot reach the other phone. Put both on the same Wi-Fi network (not a guest network) and check that the router allows devices to connect to each other."
    failure is SocketTimeoutException && stage == "confirm" ->
        "Matching-code confirmation expired. Create a new QR and confirm on both devices within two minutes."
    failure is SocketTimeoutException && stage == "connecting" ->
        "The device connected, but the secure pairing handshake timed out. Keep both pairing screens open and try a new QR."
    failure is SocketTimeoutException ->
        "The $stage step timed out. Keep both devices unlocked and retry with a new QR."
    failure is EOFException ->
        "The $stage connection closed on the other phone. Check its pairing message and retry."
    failure.message?.contains("active devices") == true ||
        failure.message?.contains("active Windows devices") == true ||
        failure.message?.contains("active mobile devices") == true ||
        failure.message?.contains("sync needs recovery") == true -> failure.message!!
    else -> "Pairing stopped during $stage. Check the other phone's message and retry with a new QR."
}

internal fun isPrivateAddress(address: InetAddress): Boolean = !address.isLoopbackAddress &&
    (address.isSiteLocalAddress || address.isLinkLocalAddress ||
        (address.address.size == 16 && address.address[0].toInt() and 0xfe == 0xfc))

internal fun isLocalWifi(capabilities: NetworkCapabilities?): Boolean =
    capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
        !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)

internal fun peerSyncAddresses(addresses: List<InetAddress>): List<InetAddress> =
    addresses.filter { isPrivateAddress(it) && !it.isLinkLocalAddress }
        .distinct().sortedBy { if (it.address.size == 4) 0 else 1 }.take(16)
