package com.privatevault.app.sync

import org.json.JSONObject
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * A Google account as a device's Drive account claim names it: [email] as Google returned it (trimmed),
 * [id] Drive's `user.permissionId` ("" when unknown) and [since], when that device connected this
 * account (RFC 3339 UTC, whole seconds, or ""). Its text never names the address, so a stray log
 * line can't leak it.
 */
internal data class DriveAccount(val email: String, val id: String = "", val since: String = "") {
    override fun toString() = "DriveAccount(…)"
}

/** What a device's newest `device_name` change says about its Google Drive account (shared spec 3.2). */
internal sealed interface DriveClaim {
    /** No claim: an older build, nothing published yet, or a malformed claim. Never a fault. */
    data object Absent : DriveClaim
    /** A claim this device can publish. */
    sealed interface Known : DriveClaim
    data object Off : Known
    data class Usable(val account: DriveAccount) : Known
}

/** S1 and S3/S4 of the spec's states for this device's Google Drive card (S0 is no view at all). */
internal enum class DriveAccountState { NONE, OFFER, MATCHES, DIFFERS }

/** The quiet line on the Devices & sync status card. */
internal enum class DriveAccountNote { NONE, THIS_DEVICE_DIFFERS, PEERS_DIFFER }

/** The Google Drive card's chip, in the spec's order of precedence. */
internal enum class DriveAccountChip { SYNCING, DIFFERENT, SIGN_IN, ATTENTION, ON }

/** What signing in with Google showed, compared with the account that was expected. */
internal enum class DriveSignInCheck { ACCEPT, NO_EMAIL, DIFFERENT }

/**
 * What the Google Drive card shows about the group's account on this device. Only the group's own
 * devices see it; other devices are named, never their addresses (except the group's account).
 */
internal data class DriveAccountView(
    val state: DriveAccountState,
    /** This device has Google Drive connected (including one that needs sign-in). */
    val connected: Boolean,
    /** The group's account (spec 4.1), or null. */
    val group: DriveAccount?,
    /** The account Connect preselects and requires here (spec 4.3), or null. */
    val expected: DriveAccount?,
    /** This device's own connected account with a usable address, or null. */
    val own: DriveAccount?,
    /** Names of the other active devices whose account differs from the group's. */
    val differing: List<String>,
    /** The managing device's name, or null when unknown. */
    val managerName: String?,
    val manages: Boolean,
    /** Another active device has a usable claim. */
    val othersConnected: Boolean,
) {
    override fun toString() = "DriveAccountView($state, differing=${differing.size})"
}

/** A device in the group with its claim; this device's entry carries its live connection. */
internal data class DriveMember(val deviceId: String, val name: String, val claim: DriveClaim)

/** The group's account and the device whose claim it is. */
internal data class GroupDriveAccount(val deviceId: String, val account: DriveAccount)

/** The answer to a pick in the system account list ("Use another Google account"). */
internal sealed interface DrivePick {
    /** This device already uses the picked account. */
    data class Already(val email: String) : DrivePick { override fun toString() = "Already(…)" }
    /** A move of the whole group that needs the person's confirmation first. */
    data class Confirm(val from: String, val to: String) : DrivePick { override fun toString() = "Confirm(…)" }
    data class Connect(val email: String) : DrivePick { override fun toString() = "Connect(…)" }
}

/**
 * How a Connect runs: the account Google preselects, the account it must end on ([expected], null =
 * any) and how to word the outcome. It survives Google's consent screen.
 */
internal data class DriveConnectPlan(val preselect: String?, val expected: DriveAccount?,
    val picked: Boolean = false, val move: Boolean = false, val othersAccount: Boolean = false) {
    override fun toString() = "DriveConnectPlan(picked=$picked, move=$move)"
}

/**
 * One Google account for Drive sync (shared spec `drive-account` phase 1, same rules as Windows
 * `drive_account.rs`, tested on the shared vectors `drive-account-v1.json`). Each device publishes its
 * own claim in the payload of its `device_name` change; the group's account is derived, never stored.
 * Pure Kotlin and `org.json`, so the JVM kit compiles and tests it.
 */
internal object DriveAccountRules {
    const val KEY = "driveAccount"
    const val VERSION = 1
    private const val MAX_EMAIL = 254
    private const val MAX_ID = 128
    private val SINCE = Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z""")

    /** Trim, then lowercase A to Z only, so Kotlin and Rust agree byte for byte. No Gmail dot or plus folding. */
    fun normalize(email: String): String = buildString {
        for (c in email.trim()) append(if (c in 'A'..'Z') c + ('a' - 'A') else c)
    }

    /** 1 to 254 characters, no whitespace or control characters, exactly one `@` with text on both sides. */
    fun validEmail(email: String): Boolean {
        val count = email.codePointCount(0, email.length)
        if (count !in 1..MAX_EMAIL) return false
        var i = 0
        while (i < email.length) {
            val cp = email.codePointAt(i)
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp) || Character.isISOControl(cp)) return false
            i += Character.charCount(cp)
        }
        val at = email.indexOf('@')
        return at > 0 && at == email.lastIndexOf('@') && at < email.length - 1
    }

    /** Drive's permissionId: at most 128 characters of `[A-Za-z0-9._-]`, or "". */
    fun validId(id: String): Boolean = id.length <= MAX_ID &&
        id.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '_' || it == '-' }

    /** Same account: equal ids when both have one, otherwise equal normalized emails (both non-empty). */
    fun sameAccount(a: DriveAccount, b: DriveAccount): Boolean =
        if (a.id.isNotEmpty() && b.id.isNotEmpty()) a.id == b.id
        else normalize(a.email).let { it.isNotEmpty() && it == normalize(b.email) }

    /** A `since` this rule can order, or null (empty or unreadable sorts last). */
    fun sinceInstant(since: String): Instant? =
        if (!SINCE.matches(since)) null else runCatching { Instant.parse(since) }.getOrNull()

    fun formatSince(now: Instant): String = now.truncatedTo(ChronoUnit.SECONDS).toString()

    // ---- The claim on the wire (spec 3.1, 3.2) ----

    /** The claim in a `device_name` payload. Never throws: a malformed claim only counts as absent. */
    fun claimOf(payload: JSONObject): DriveClaim = claimOfValue(payload.opt(KEY))

    /** [claimOf] for the payload's JSON text; unreadable text is absent. */
    fun claimOfText(payload: String): DriveClaim =
        runCatching { claimOf(JSONObject(payload)) }.getOrDefault(DriveClaim.Absent)

    /** Reads a `driveAccount` value. Unknown keys and `v` are ignored; a missing field reads as "". */
    fun claimOfValue(value: Any?): DriveClaim {
        if (value !is JSONObject) return DriveClaim.Absent
        fun text(key: String): String? = if (!value.has(key)) "" else value.opt(key) as? String
        val email = text("email") ?: return DriveClaim.Absent
        val id = text("id") ?: return DriveClaim.Absent
        val since = text("since") ?: return DriveClaim.Absent
        if (email.isEmpty()) return if (id.isEmpty()) DriveClaim.Off else DriveClaim.Absent
        if (!validEmail(email) || !validId(id)) return DriveClaim.Absent
        return DriveClaim.Usable(DriveAccount(email, id, since))
    }

    fun claimJson(claim: DriveClaim.Known): JSONObject {
        val account = (claim as? DriveClaim.Usable)?.account
        return JSONObject().put("v", VERSION).put("email", account?.email ?: "")
            .put("id", account?.id ?: "").put("since", account?.since ?: "")
    }

    /** The whole `device_name` payload: the device's name and its claim. Every writer of the change uses it. */
    fun deviceNamePayload(name: String, claim: DriveClaim.Known): JSONObject =
        JSONObject().put("name", name).put(KEY, claimJson(claim))

    /** The rule every reader applies to a device name ([IncomingEntryChangeApplier] and Windows). */
    fun validDeviceName(name: String): Boolean = name.isNotBlank() && name.length <= 40 && name.none { it.isISOControl() }

    // ---- Publishing (spec 3.5) ----

    /**
     * This device's claim from its saved connection. A saved account without a usable address (the
     * "Google account" fallback) is published as not connected, and never compared.
     */
    fun desired(enabled: Boolean, account: String, accountId: String, connectedAt: String): DriveClaim.Known {
        if (!enabled) return DriveClaim.Off
        val email = account.trim()
        if (!validEmail(email)) return DriveClaim.Off
        return DriveClaim.Usable(DriveAccount(email, accountId.takeIf(::validId).orEmpty(),
            connectedAt.takeIf { sinceInstant(it) != null }.orEmpty()))
    }

    /** True when the published claim is absent or differs in normalized email, id or connected. `since` alone never counts. */
    fun needsPublish(published: DriveClaim, desired: DriveClaim.Known): Boolean = when (published) {
        DriveClaim.Absent -> true
        DriveClaim.Off -> desired != DriveClaim.Off
        is DriveClaim.Usable -> desired !is DriveClaim.Usable ||
            normalize(published.account.email) != normalize(desired.account.email) || published.account.id != desired.account.id
    }

    /**
     * The payload of a rename to [name], or null when neither the name nor the claim changes (a plain
     * rename to the same name). It always carries [desired], so a rename never erases the claim.
     */
    fun renamePayload(currentName: String, name: String, published: DriveClaim, desired: DriveClaim.Known): JSONObject? =
        if (currentName == name && !needsPublish(published, desired)) null else deviceNamePayload(name, desired)

    /** The payload that publishes [desired] under the current name, or null when nothing needs writing. */
    fun publishPayload(currentName: String, published: DriveClaim, desired: DriveClaim.Known): JSONObject? =
        if (!validDeviceName(currentName) || !needsPublish(published, desired)) null
        else deviceNamePayload(currentName, desired)

    // ---- The group's account (spec 4) ----

    /** Spec 4.1, over the active members' [claims]. */
    fun groupAccount(manager: String?, claims: Map<String, DriveClaim>): GroupDriveAccount? {
        if (manager == null) return null
        return when (val own = claims[manager] ?: DriveClaim.Absent) {
            is DriveClaim.Usable -> GroupDriveAccount(manager, own.account)
            DriveClaim.Off -> claims.entries.filter { it.key != manager }
                .mapNotNull { (id, claim) -> (claim as? DriveClaim.Usable)?.let { GroupDriveAccount(id, it.account) } }
                .minWithOrNull(firstConnected)
            DriveClaim.Absent -> null
        }
    }

    /** Earliest `since` (empty or unreadable last), then the smaller device id in UTF-8 byte order. */
    private val firstConnected = Comparator<GroupDriveAccount> { a, b ->
        val x = sinceInstant(a.account.since)
        val y = sinceInstant(b.account.since)
        when {
            x != null && y != null && x != y -> x.compareTo(y)
            x != null && y == null -> -1
            x == null && y != null -> 1
            else -> compareUtf8(a.deviceId, b.deviceId)
        }
    }

    fun compareUtf8(a: String, b: String): Int {
        val x = a.toByteArray(Charsets.UTF_8)
        val y = b.toByteArray(Charsets.UTF_8)
        for (i in 0 until minOf(x.size, y.size)) {
            val d = (x[i].toInt() and 0xff) - (y[i].toInt() and 0xff)
            if (d != 0) return d
        }
        return x.size - y.size
    }

    /** Spec 4.2: the active members with a usable claim that isn't the group's account. */
    fun differing(group: GroupDriveAccount?, claims: Map<String, DriveClaim>): Set<String> {
        if (group == null) return emptySet()
        return claims.filter { (_, claim) -> claim is DriveClaim.Usable && !sameAccount(claim.account, group.account) }.keys
    }

    /** Spec 4.3: the account Connect on [device] preselects and requires, or null. */
    fun expectedAccount(device: String, manager: String?, claims: Map<String, DriveClaim>): DriveAccount? {
        if (device == manager) (claims[device] as? DriveClaim.Usable)?.let { return it.account }
        return groupAccount(manager, claims + (device to DriveClaim.Off))?.account
    }

    /**
     * Spec 4.3: a sign-in is accepted when nothing is expected or it is the same account. A sign-in where
     * Google returned no address is refused when an account is expected.
     */
    fun check(expected: DriveAccount?, email: String?, id: String): DriveSignInCheck {
        if (expected == null) return DriveSignInCheck.ACCEPT
        val address = email?.trim()?.takeIf(::validEmail) ?: return DriveSignInCheck.NO_EMAIL
        return if (sameAccount(DriveAccount(address, id), expected)) DriveSignInCheck.ACCEPT else DriveSignInCheck.DIFFERENT
    }

    /** `since` for a new sign-in: kept when it is the same account as [previous], otherwise [now]. */
    fun sinceFor(previous: DriveAccount?, signedIn: DriveAccount, now: Instant): String =
        previous?.takeIf { sinceInstant(it.since) != null && sameAccount(it, signedIn) }?.since ?: formatSince(now)

    /**
     * What this device shows, from the active [members] (this device's entry carries its live
     * connection). Null when this device isn't in a group with another active device (S0).
     */
    fun view(self: String, manager: String?, members: List<DriveMember>, connected: Boolean): DriveAccountView? {
        if (members.none { it.deviceId == self } || members.size < 2) return null
        val claims = members.associate { it.deviceId to it.claim }
        val group = groupAccount(manager, claims)
        val expected = expectedAccount(self, manager, claims)
        val own = if (connected) (claims[self] as? DriveClaim.Usable)?.account else null
        val differs = differing(group, claims)
        val state = when {
            !connected -> if (expected != null) DriveAccountState.OFFER else DriveAccountState.NONE
            own == null || group == null -> DriveAccountState.NONE
            self in differs -> DriveAccountState.DIFFERS
            else -> DriveAccountState.MATCHES
        }
        return DriveAccountView(state, connected, group?.account, expected, own,
            members.filter { it.deviceId != self && it.deviceId in differs }.map { it.name },
            members.firstOrNull { it.deviceId == manager }?.name?.takeIf { it.isNotBlank() },
            self == manager, members.any { it.deviceId != self && it.claim is DriveClaim.Usable })
    }

    // ---- What the card shows (spec 5) ----

    fun note(view: DriveAccountView?): DriveAccountNote = when {
        view == null -> DriveAccountNote.NONE
        view.state == DriveAccountState.DIFFERS -> DriveAccountNote.THIS_DEVICE_DIFFERS
        view.state == DriveAccountState.MATCHES && view.differing.isNotEmpty() -> DriveAccountNote.PEERS_DIFFER
        else -> DriveAccountNote.NONE
    }

    fun chip(syncing: Boolean, differs: Boolean, needsSignIn: Boolean, failed: Boolean): DriveAccountChip = when {
        syncing -> DriveAccountChip.SYNCING
        differs -> DriveAccountChip.DIFFERENT
        needsSignIn -> DriveAccountChip.SIGN_IN
        failed -> DriveAccountChip.ATTENTION
        else -> DriveAccountChip.ON
    }

    /** "Use another Google account": the move on the managing device, or a plain choice when nothing is expected. */
    fun offersOtherAccount(view: DriveAccountView?): Boolean = when {
        view == null -> false
        view.connected -> view.manages
        else -> view.manages || view.expected == null
    }

    /** Spec 6.4 steps 2 and 3, for an account picked in the system list. Null when the pick isn't an address. */
    fun pick(view: DriveAccountView?, picked: String): DrivePick? {
        val email = picked.trim().takeIf(::validEmail) ?: return null
        val chosen = DriveAccount(email)
        val own = view?.own
        if (view != null && view.connected && own != null && sameAccount(own, chosen)) return DrivePick.Already(own.email)
        val group = view?.group
        return if (isMove(view, chosen) && view?.othersConnected == true && group != null) DrivePick.Confirm(group.email, email)
            else DrivePick.Connect(email)
    }

    /** A pick on the managing device of another account than the group's moves the whole group. */
    private fun isMove(view: DriveAccountView?, chosen: DriveAccount): Boolean {
        val group = view?.group ?: return false
        return view.manages && !sameAccount(group, chosen)
    }

    /**
     * How Connect runs on this device. With a [picked] account: that account, preselected and required.
     * Otherwise the expected account; with none, this device's own saved account is preselected (sign in
     * again) and any account is accepted, as before.
     */
    fun connectPlan(view: DriveAccountView?, savedAccount: String, picked: String?): DriveConnectPlan {
        val pickedEmail = picked?.trim()?.takeIf(::validEmail)
        if (pickedEmail != null) {
            val chosen = DriveAccount(pickedEmail)
            return DriveConnectPlan(pickedEmail, chosen, picked = true, move = isMove(view, chosen))
        }
        val expected = view?.expected
        val ownIsExpected = view != null && view.manages && view.own != null
        return DriveConnectPlan(expected?.email ?: savedAccount.trim().takeIf(::validEmail), expected,
            othersAccount = expected != null && !ownIsExpected)
    }
}
