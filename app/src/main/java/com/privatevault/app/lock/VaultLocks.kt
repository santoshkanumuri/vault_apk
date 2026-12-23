package com.privatevault.app.lock

import android.app.Application
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.KdfParams
import com.privatevault.app.security.MasterPasswordProof
import com.privatevault.app.security.PasswordCrypto
import com.privatevault.app.sync.AndroidDeviceIdentityStore
import com.privatevault.app.sync.LockCodeRecord
import com.privatevault.app.sync.LockCodeRules
import com.privatevault.app.sync.LockCodeSync
import com.privatevault.app.sync.LockedSyncStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.security.SecureRandom

/** What the screens may know of the lock code. Never the code, its salt or its check value. */
internal data class LockView(
    val state: LockState = LockState.UNKNOWN,
    /** 4 or 6 while it is on. */
    val digits: Int = 4,
    val scramble: Boolean = true,
    /** This phone sets it: it manages the group, or is on its own. */
    val manages: Boolean = false,
    val managerDeviceId: String? = null,
    /** Devices that must update first ([LockCodeRules.waitingLine]). */
    val waitingOn: List<String> = emptyList(),
    /** Five wrong codes on this phone: only the master password opens locked items. */
    val masterPasswordOnly: Boolean = false,
    /** Read since the vault opened. Until then nothing is known, and locked items stay shut. */
    val loaded: Boolean = false,
) {
    /** What a locked item asks for now. */
    val need: LockNeed get() = when {
        state == LockState.OFF -> LockNeed.NOTHING
        state == LockState.UNKNOWN || masterPasswordOnly -> LockNeed.MASTER_PASSWORD
        else -> LockNeed.CODE
    }
}

/** What the check of the open vault's master password answered, for PINs and the lock code alike. */
internal sealed interface MasterPasswordCheck {
    class Right(val proof: MasterPasswordProof) : MasterPasswordCheck
    /** The vault locks after [left] more. */
    class Wrong(val left: Int) : MasterPasswordCheck
    /** One wrong password too many: the vault is locked. */
    data object Locked : MasterPasswordCheck
    /** Too many wrong passwords here or on the lock screen: [time] left before the next try ("30 seconds"). */
    class Wait(val time: String) : MasterPasswordCheck
    /** The check couldn't run, or the vault locked meanwhile. */
    data object NotChecked : MasterPasswordCheck
}

/** What the master password check for the lock code answered. */
internal sealed interface LockPasswordAnswer {
    class Passed(val pass: LockPass) : LockPasswordAnswer
    class Refused(val check: MasterPasswordCheck) : LockPasswordAnswer
}

/**
 * The lock code while the vault is open: which record counts, the check, and the one item that is open because of it. The
 * lists hold covered copies ([coverLocked]); what an opened item holds is only in [opened], and every save, delete and
 * photo of a locked item asks here first ([requireOpen]). Main thread only, but for [isOpenNow].
 */
internal class VaultLocks(private val app: Application, private val host: Host, private val store: LockedSyncStore,
    private val identity: AndroidDeviceIdentityStore) {

    /** The open vault, from the view model. */
    interface Host {
        val database: VaultDatabase?
        /** The open vault's key array; null while it is locked. A lock wipes and drops it. */
        val session: ByteArray?
        suspend fun checkMasterPassword(password: CharArray): MasterPasswordCheck
    }

    private val preferences = app.getSharedPreferences("vault_preferences", Application.MODE_PRIVATE)
    private val tries = LockTries(object : LockTryStore {
        override fun read() = preferences.getInt(WRONG_CODES, 0)
        override fun write(count: Int) = preferences.edit().putInt(WRONG_CODES, count).commit()
    }) { code, salt, iterations -> PasswordCrypto.derive(code, salt, KdfParams.LEGACY.copy(iterations = iterations)) }
    private val grants = LockGrants()
    private val passes = mutableListOf<LockPass>()
    @Volatile private var record: LockCodeRecord? = null
    private var shut: Set<String> = emptySet()
    /** The notes and questions that aren't locked. */
    private var free: Set<String> = emptySet()

    private val _view = MutableStateFlow(LockView())
    val view = _view.asStateFlow()
    private val openedState = mutableStateOf<EntryWithDetails?>(null)
    /** The opened note or question with all it holds. Compose state, so a screen never draws it once it is closed. */
    val opened: State<EntryWithDetails?> get() = openedState
    /** Changes with every grant, so what [isOpen] answered is asked again. */
    private val changes = mutableIntStateOf(0)

    // Reading

    /** [load]'s answer: [read] null when it couldn't be read, and then no code is known. */
    class Loaded(val read: LockCodeSync.Read?, val waitingOn: List<String>) {
        val state: LockState get() = read?.state ?: LockState.UNKNOWN
    }

    /** Reads the record from [database], and lets a new managing device sign it. Changes nothing on screen: [publish] does. */
    suspend fun load(database: VaultDatabase, vaultKey: ByteArray): Loaded = withContext(Dispatchers.IO) {
        try {
            val read = LockCodeSync.refresh(app, database, store, vaultKey)
            Loaded(read, if (read.others == 0) emptyList() else store.devicesWithoutLockCode() ?: listOf("your other devices"))
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { Loaded(null, emptyList()) }
    }

    /** The opened item as the vault holds it now, for [publish]. */
    suspend fun readOpened(database: VaultDatabase): EntryWithDetails? =
        openedState.value?.let { database.dao().entry(it.entry.id) }

    /** Shows [loaded] together with the [entries] that were covered by its state. True when one that was open to all is shut now. */
    fun publish(loaded: Loaded, entries: List<EntryWithDetails>, openedNow: EntryWithDetails?): Boolean {
        val read = loaded.read
        record = read?.record
        grants.recordIs(record)
        val (covered, plain) = entries.filter { LockRules.canLock(it.entry.type.name) }.partition { it.entry.isCovered }
        val newlyShut = covered.any { it.entry.id in free }
        shut = covered.mapTo(HashSet()) { it.entry.id }
        free = plain.mapTo(HashSet()) { it.entry.id }
        _view.value = LockView(loaded.state, record?.takeIf { it.on }?.digits ?: 4, record?.takeIf { it.on }?.scramble ?: true,
            read?.manages == true, read?.managerDeviceId, loaded.waitingOn, tries.masterPasswordOnly(), loaded = true)
        val current = openedState.value
        if (current != null) {
            val id = current.entry.id
            // Gone, unlocked or turned off meanwhile: the lists have what there is to show.
            if (id !in shut || !grants.isOpen(id, host.session, record)) close(id)
            else if (openedNow != null && openedNow.entry.id == id) openedState.value = openedNow
        }
        changes.intValue++
        return newlyShut
    }

    // Opening

    /** What [item] asks for: a covered copy is shut, whatever else it says. */
    fun need(item: VaultEntry): LockNeed = if (item.isCovered || isShut(item)) _view.value.need.shut() else LockNeed.NOTHING

    fun needForPin(locked: Boolean): LockNeed = if (locked && LockRules.canLock(EntryType.PIN.name)) _view.value.need else LockNeed.NOTHING

    /** A covered copy never opens by itself, also in the moment before the lists follow a lock code that was turned off. */
    private fun LockNeed.shut() = if (this == LockNeed.NOTHING) LockNeed.MASTER_PASSWORD else this

    private fun isShut(entry: VaultEntry) = LockRules.isShut(entry.type.name, entry.network, LockCodeRules.state(record))

    /** Whether an editor or a draft holds a locked item: [id], or a new one with the mark ([network]). */
    fun guards(id: String?, type: EntryType, network: String): Boolean = LockRules.canLock(type.name) &&
        LockCodeRules.state(record) != LockState.OFF && (id == null || id !in free) && (network == LockRules.MARK || id != null && id in shut)

    /** [id] is open. Asked again by the screens whenever a grant changes. */
    fun isOpen(id: String): Boolean {
        changes.intValue
        return grants.isOpen(id, host.session, record)
    }

    /** [isOpen] without following it, from any thread: for the photo readers. */
    fun isOpenNow(id: String): Boolean = grants.isOpen(id, host.session, record)
    fun shutsNow(id: String): Boolean = id in shut

    /** Checks [code] for opening exactly [ids], and clears it. The answer's pass is good for one use. */
    suspend fun checkCode(ids: Set<String>, code: CharArray): LockAnswer {
        try {
            val session = host.session ?: return LockAnswer.NotChecked
            val asked = record?.takeIf { it.on } ?: return LockAnswer.NotChecked
            val answer = withContext(Dispatchers.Default) { LockPass.withCode(tries, asked, code, ids, session) }
            countTries()
            if (answer is LockAnswer.Passed && !keep(answer.pass, session, asked)) return LockAnswer.NotChecked
            return answer
        } finally { code.fill('\u0000') }
    }

    /** Checks the master password for opening exactly [ids], or, with null, for the lock code's settings. Clears [password]. */
    suspend fun checkPassword(ids: Set<String>?, password: CharArray): LockPasswordAnswer {
        val session = host.session
        val asked = record
        // Clears the password, and starts the count of wrong codes over when it is right ([masterPasswordRight]).
        val check = host.checkMasterPassword(password)
        if (check !is MasterPasswordCheck.Right) return LockPasswordAnswer.Refused(check)
        val pass = session?.let { if (ids == null) LockPass.forSettings(check.proof, it) else LockPass.withPassword(check.proof, ids, it, asked) }
        if (pass == null || !keep(pass, session, asked)) return LockPasswordAnswer.Refused(MasterPasswordCheck.NotChecked)
        return LockPasswordAnswer.Passed(pass)
    }

    /** Remembers [pass] until it is used, so leaving the app ends it. False when the vault locked or the code changed meanwhile. */
    private fun keep(pass: LockPass, session: ByteArray, asked: LockCodeRecord?): Boolean {
        if (host.session !== session || record != asked) { pass.end(); return false }
        passes += pass
        return true
    }

    /** The right master password was typed, here or at the lock screen: codes count again from the start. */
    fun masterPasswordRight() {
        tries.reset()
        countTries()
    }

    private fun countTries() { _view.value = _view.value.copy(masterPasswordOnly = tries.masterPasswordOnly()) }

    /** Opens a note, a question or a PIN's editor with a [pass] for exactly it. False when it doesn't open it. */
    suspend fun open(id: String, pass: LockPass): Boolean {
        val session = host.session ?: return false
        val database = host.database ?: return false
        val item = database.dao().entry(id)
        val pin = item?.entry?.type == EntryType.PIN
        passes -= pass
        if (item == null || host.session !== session ||
            !grants.open(pass, id, if (pin) LockGrants.Kind.PIN else LockGrants.Kind.ITEM, session, record)) return false
        if (!pin) {
            // One item at a time. A PIN's value isn't read here: that takes its own check.
            grants.keepOnly(LockGrants.Kind.ITEM, setOf(id))
            openedState.value = item
        }
        changes.intValue++
        return true
    }

    /** Opens the editor of a new item that was copied from a locked one. */
    fun openDraft(pass: LockPass): Boolean {
        val session = host.session ?: return false
        passes -= pass
        return grants.open(pass, NEW_ITEM, LockGrants.Kind.DRAFT, session, record).also { changes.intValue++ }
    }

    /** "Use as template" on the open item [from]: the new note holds its text, so it is open with it. */
    fun copyOpened(from: String) {
        host.session?.let { grants.extend(from, NEW_ITEM, it, record) }
        changes.intValue++
    }

    /** The new item [entry] is being saved from an open draft of a locked one: it is open under its own ID now. */
    fun keepDraftOpen(entry: VaultEntry): Boolean = entry.hasLockMark && entry.id !in shut && entry.id !in free && host.session?.let {
        grants.extend(NEW_ITEM, entry.id, it, record, LockGrants.Kind.ITEM)
    } == true

    /** After the save of [keepDraftOpen]'s item: its page shows it. */
    suspend fun showSaved(id: String) {
        val item = host.database?.dao()?.entry(id)
        if (item != null && isOpenNow(id)) { openedState.value = item; changes.intValue++ }
    }

    /** Uses up a [pass] for one PIN, whose stored row says that it is locked. */
    fun opensPin(id: String, pass: LockPass?): Boolean {
        val session = host.session ?: return false
        if (pass == null) return false
        passes -= pass
        return pass.take(setOf(id), session, record)
    }

    // Closing

    /** The items on screen are [ids]: every other note and question closes. */
    fun showing(ids: Set<String>) {
        grants.keepOnly(LockGrants.Kind.ITEM, ids)
        if (openedState.value?.entry?.id?.let { it !in ids } == true) openedState.value = null
        changes.intValue++
    }

    fun close(id: String) {
        grants.close(id)
        if (openedState.value?.entry?.id == id) openedState.value = null
        changes.intValue++
    }

    /** The app left the screen, other than to a picker or camera an item opened: everything closes. */
    fun closeAll() {
        passes.forEach(LockPass::end)
        passes.clear()
        grants.closeAll()
        openedState.value = null
        changes.intValue++
    }

    /** The vault locked: nothing is known anymore. */
    fun vaultLocked() {
        closeAll()
        record = null
        shut = emptySet()
        free = emptySet()
        _view.value = LockView()
    }

    // Guards

    /** Refuses a change of what the locked item [stored] holds, or its delete, unless it is open. */
    fun requireOpen(stored: VaultEntry) = require(!isShut(stored) || grants.isOpen(stored.id, host.session, record)) {
        "This item is locked. Open it with your lock code first."
    }

    /** Uses up [pass], which must be for exactly [ids]. Not needed while the lock code is turned off. */
    fun requirePass(ids: Set<String>, pass: LockPass?) {
        if (LockCodeRules.state(record) == LockState.OFF) return
        val session = requireNotNull(host.session) { "Vault is locked" }
        passes -= requireNotNull(pass) { "Enter your lock code first." }
        require(pass.take(ids, session, record)) { "Enter your lock code first." }
    }

    /** Whether the stored PIN row needs a pass before it is read. */
    fun shutsPin(stored: VaultEntry): Boolean = isShut(stored)

    // Commands

    /** Locks [ids]. Needs no code, but every other device must know the lock code. [names]: see [ItemLocks.set]. */
    suspend fun lock(ids: Set<String>, names: Map<String, String> = emptyMap()): Set<String> {
        val database = requireNotNull(host.database) { "Vault is locked" }
        val key = requireNotNull(host.session) { "Vault is locked" }.copyOf()
        try {
            require(_view.value.state == LockState.ON) { "Turn on the lock code in Settings first." }
            waitingLine(database, key)?.let { throw IllegalArgumentException(it) }
            return ItemLocks(database, identity, key).set(ids, locked = true, names = names)
        } finally { key.fill(0) }
    }

    /** Takes the lock off exactly the items [pass] was asked for. Without one only while the lock code is turned off. */
    suspend fun unlock(ids: Set<String>, pass: LockPass?): Set<String> {
        val database = requireNotNull(host.database) { "Vault is locked" }
        val session = requireNotNull(host.session) { "Vault is locked" }
        requirePass(ids, pass)
        val key = session.copyOf()
        try { return ItemLocks(database, identity, key).set(ids, locked = false) } finally { key.fill(0) }
    }

    /**
     * Turns the lock code on with [code], or changes it. [pass] is the settings', from the master password. Clears
     * [code]. True when it was on before.
     */
    suspend fun setCode(pass: LockPass, code: CharArray): Boolean = try {
        requireSettings(pass)
        var wasOn = false
        change { known, setAtMs ->
            wasOn = known?.on == true
            LockCodeRules.create(code, known?.takeIf { it.on }?.scramble ?: true, setAtMs,
                ByteArray(LockCodeRules.SALT_BYTES).also(SecureRandom()::nextBytes)) { digits, salt, iterations ->
                PasswordCrypto.derive(digits, salt, KdfParams.LEGACY.copy(iterations = iterations))
            }
        }
        done(pass)
        wasOn
    } finally { code.fill('\u0000') }

    /** Marked items open like any other then. Their marks stay, so turning it on again locks them again. */
    suspend fun turnOff(pass: LockPass) {
        requireSettings(pass)
        change { _, setAtMs -> LockCodeRecord.off(setAtMs) }
        done(pass)
    }

    /** The keypad's order. The managing device, and nothing more. */
    suspend fun setScramble(scramble: Boolean) =
        change { known, setAtMs -> requireNotNull(known) { "Turn on the lock code first." }.withScramble(scramble, setAtMs) }

    /** The settings are left: the master password is asked for again next time. */
    fun done(pass: LockPass) { pass.end(); passes -= pass }

    private fun requireSettings(pass: LockPass) = require(host.session?.let(pass::opensSettings) == true) { "Enter your master password again." }

    private suspend fun change(record: (LockCodeRecord?, Long) -> LockCodeRecord) {
        val database = requireNotNull(host.database) { "Vault is locked" }
        val key = requireNotNull(host.session) { "Vault is locked" }.copyOf()
        try {
            withContext(Dispatchers.IO) { LockCodeSync.set(app, database, store, key, change = record) }
        } finally { key.fill(0) }
    }

    private suspend fun waitingLine(database: VaultDatabase, key: ByteArray): String? = withContext(Dispatchers.IO) {
        if (LockCodeSync.read(app, database, key).others == 0) null
        else LockCodeRules.waitingLine(store.devicesWithoutLockCode() ?: listOf("your other devices"))
    }

    internal companion object {
        private const val WRONG_CODES = "lock_code_wrong"
        /** Stands for the item an editor adds: it has no ID before it is saved. */
        const val NEW_ITEM = "new-item"
    }
}
