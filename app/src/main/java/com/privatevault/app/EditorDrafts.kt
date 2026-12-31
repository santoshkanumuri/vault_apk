package com.privatevault.app

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.privatevault.app.autofill.AutofillProfile
import com.privatevault.app.data.CardKind
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.drafts.DraftCipher
import com.privatevault.app.drafts.DraftField
import com.privatevault.app.drafts.DraftLockWarning
import com.privatevault.app.drafts.DraftText
import com.privatevault.app.drafts.EditorDraftData
import com.privatevault.app.drafts.KeptDraft
import com.privatevault.app.drafts.SealedDraftFile
import com.privatevault.app.lock.LockRules
import com.privatevault.app.lock.isCovered
import com.privatevault.app.notes.RichNoteDocument
import com.privatevault.app.notes.RichNoteEditorState
import com.privatevault.app.notes.RichNotes
import kotlinx.coroutines.delay

/**
 * The item editor's draft, held by [VaultViewModel] rather than the screen (review AND-1 and AND-3).
 *
 * - Which editor is open ([editing], [adding]) and what it holds live here, so a screen that Android rebuilds
 *   (a language change, or any change the manifest doesn't handle itself) reopens the editor with the same text.
 *   Nothing goes into the system's saved state.
 * - [lock] closes the editor and wipes the draft from memory. When it had changes, it is first sealed with
 *   [DraftCipher] under the vault key and kept in memory and in [SealedDraftFile]; the next unlock ([unlocked])
 *   offers it once ([offer]), and [restore] or [forgetSaved] answer. Until then nothing newer is kept over it
 *   ([KeptDraft]), and a site's setup link waits ([settled]).
 * - Typing in the editor counts as activity ([typed]), and [waitForLock] warns before an inactivity lock.
 *
 * Main thread only.
 */
internal class EditorDrafts(
    file: SealedDraftFile,
    /** Typing in the editor: resets the inactivity timer. */
    private val typed: () -> Unit,
    /** A draft was kept at lock. */
    private val kept: () -> Unit,
    /** Whether the lock code guards an item: its ID (null for a new one), type and mark ([com.privatevault.app.lock.VaultLocks.guards]). */
    private val guarded: (String?, EntryType, String) -> Boolean,
) {
    private val editingState = TargetState<VaultEntry?>(null)
    private val addingState = TargetState<EntryType?>(null)
    /** The saved item the editor edits. VaultHome reads and sets it as it did its own state. */
    val editing: MutableState<VaultEntry?> get() = editingState
    /** The type of the new item the editor adds. */
    val adding: MutableState<EntryType?> get() = addingState
    private var draft: EditorDraft? = null
    /** What a new note's draft starts with after "Use as template" ([addNoteFrom]); taken by the next [draftFor]. */
    private var seed: Map<String, String>? = null

    private val offerState = mutableStateOf<EditorDraftData?>(null)
    /** A draft kept at the last lock, offered once after unlock. */
    val offer: State<EditorDraftData?> get() = offerState
    private val checkedState = mutableStateOf(false)
    /** After an unlock, true once a kept draft was looked for and any [offer] was answered. */
    val settled: Boolean get() = checkedState.value && offerState.value == null
    private val restoresState = mutableIntStateOf(0)
    /** Counts restores and [addBlankNote], so an editor that was open for the same kind of item is built again on the new draft. */
    val restores: Int get() = restoresState.intValue
    /** The open editor holds something that isn't saved. */
    val openHasUnsavedWork: Boolean get() = draft?.hasUnsavedWork == true
    private val warningState = mutableStateOf(false)
    /** True in the last seconds before an inactivity lock while the editor holds unsaved work. */
    val lockWarning: State<Boolean> get() = warningState
    private var warningRun = 0

    private val saved = KeptDraft(file)
    /** The kept draft holds a locked item's text: it is in memory only, and shown only after the lock code. */
    private var keptGuarded = false
    /** The [offer] is of a locked item: its name isn't shown, and [restore] waits for the lock code. */
    val offerGuarded: Boolean get() = offerState.value?.let { keptGuarded || isGuarded(it) } == true

    /** The open editor, as VaultHome keys it: `key(addType, editing?.id)`. */
    private fun target() = "${addingState.value?.name}|${editingState.value?.id}"

    /** The draft of the open editor, made on first use. */
    fun draftFor(existing: VaultEntry?, type: EntryType): EditorDraft {
        val target = target()
        draft?.takeIf { it.target == target }?.let { return it }
        val start = seed?.takeIf { existing == null && type == EntryType.NOTE }.orEmpty()
        seed = null
        return EditorDraft(target, existing?.id, type, start, typed).also { draft = it }
    }

    /**
     * "Use as template": opens the editor for a new note holding [title] and [document] (spec note-templates.md). Nothing
     * is saved until Save, and the draft is kept through a lock like any other. The copy of a [locked] note is locked.
     */
    fun addNoteFrom(title: String, document: RichNoteDocument, locked: Boolean = false) {
        // The note page shows its menu only while no editor is open; never replace one that is.
        if (addingState.value != null || editingState.value != null) return
        // A note too long for the formatting format still copies its text, as a draft would keep it.
        val json = runCatching { RichNotes.encode(document) }.getOrDefault("")
        draft = null
        seed = mapOf("title" to title, EditorDraft.NOTE_PLAIN to RichNotes.plainText(document), EditorDraft.NOTE_JSON to json) +
            if (locked) mapOf(EditorDraft.NETWORK to LockRules.MARK) else emptyMap()
        addingState.value = EntryType.NOTE
    }

    /**
     * Opens the editor for a new, empty note: New note on the home screen widget. An editor that is open is replaced, so
     * ask about unsaved work first. Counted in [restores], so an open new note is built again too, without its text.
     */
    fun addBlankNote() {
        draft = null
        seed = null
        editingState.reset(null)
        addingState.reset(EntryType.NOTE)
        restoresState.intValue++
    }

    /**
     * The vault locks. Call while the vault key still exists. A draft with changes is sealed and kept unless [keep] is
     * false (a restored backup replaced the vault); then anything kept is deleted too.
     */
    fun lock(vaultKey: ByteArray?, keep: Boolean) {
        endWarning()
        // An offer not answered yet stays sealed for the next unlock.
        offerState.value = null
        val open = draft
        draft = null
        seed = null
        editingState.reset(null)
        addingState.reset(null)
        when {
            !keep -> forgetSaved()
            vaultKey != null && open != null && open.hasChanges -> if (seal(open, vaultKey, asCopy = false)) kept()
            else -> dropCopy()
        }
        saved.locked()
        checkedState.value = false
    }

    /** The vault is open again: a kept draft becomes the [offer]. One that doesn't open with this key is deleted. */
    fun unlocked(vaultKey: ByteArray) {
        checkedState.value = true
        val stored = saved.find() ?: return
        val plain = runCatching { DraftCipher.open(stored, vaultKey) }.getOrNull()
        val data = plain?.let { try { EditorDraftData.decode(it) } finally { it.fill(0) } }
        if (data == null || EntryType.entries.none { it.name == data.type }) { forgetSaved(); return }
        if (isGuarded(data)) { keptGuarded = true; saved.leaveFile() }
        offerState.value = data
    }

    /**
     * Opens the editor with the offered draft. Returns true when the item was deleted meanwhile, so the changes open
     * as a new item. [opened]: the locked item the draft edits, opened with the lock code; without it, its draft stays kept.
     */
    fun restore(entries: List<EntryWithDetails>, opened: EntryWithDetails? = null): Boolean {
        val data = offerState.value ?: return false
        val type = EntryType.entries.first { it.name == data.type }
        val existing = data.entryId?.let { id -> (opened?.takeIf { it.entry.id == id } ?: entries.firstOrNull { it.entry.id == id })
            ?.entry?.takeIf { it.type == type } }
        // The editor must never start from a covered copy: its blanks would look like what the item holds.
        if (existing?.isCovered == true) return false
        forgetSaved()
        editingState.reset(existing)
        addingState.reset(if (existing == null) type else null)
        draft = EditorDraft(target(), existing?.id, type, data.fieldsToRestore(existing != null), typed)
        restoresState.intValue++
        return data.entryId != null && existing == null
    }

    /** Deletes the kept draft and its offer: Discard, a new master password, leaving the sync group. */
    fun forgetSaved() {
        offerState.value = null
        keptGuarded = false
        saved.forget()
    }

    private fun isGuarded(data: EditorDraftData): Boolean {
        val type = EntryType.entries.firstOrNull { it.name == data.type } ?: return false
        return guarded(data.entryId, type, data.fields[EditorDraft.NETWORK].orEmpty())
    }

    /** The app goes to the background while unlocked: keep a sealed copy, in case Android closes the app before it locks. */
    fun keepCopy(vaultKey: ByteArray) {
        val open = draft ?: return
        if (open.hasChanges) seal(open, vaultKey, asCopy = true)
    }

    /** Back in the app, still unlocked: the copy from [keepCopy] isn't needed. */
    fun dropCopy() = saved.dropCopy()

    /** Waits [remainingMs] for an inactivity lock, warning [DraftLockWarning.LEAD_MS] ahead while there's unsaved work. */
    suspend fun waitForLock(remainingMs: Long) {
        val run = ++warningRun
        warningState.value = false
        try {
            val (quiet, lead) = DraftLockWarning.plan(remainingMs)
            delay(quiet)
            if (lead > 0 && draft?.hasUnsavedWork == true) warningState.value = true
            delay(lead)
        } finally {
            if (run == warningRun) warningState.value = false
        }
    }

    private fun endWarning() {
        warningRun++
        warningState.value = false
    }

    /** False when nothing was kept: the draft couldn't be sealed, or an earlier one still waits for its answer. */
    private fun seal(open: EditorDraft, vaultKey: ByteArray, asCopy: Boolean): Boolean {
        if (saved.waiting) return false
        val data = runCatching { open.data() }.getOrNull() ?: return false
        val locked = isGuarded(data)
        val plain = runCatching { data.encode() }.getOrNull() ?: return false
        val bytes = try { runCatching { DraftCipher.seal(plain, vaultKey) }.getOrNull() } finally { plain.fill(0) }
            ?: return false
        return saved.keep(bytes, asCopy, memoryOnly = locked).also { if (it) keptGuarded = locked }
    }

    /** VaultHome's editor state. Opening another item or closing the editor drops the draft. */
    private inner class TargetState<T>(initial: T) : MutableState<T> {
        private val state = mutableStateOf(initial)
        override var value: T
            get() = state.value
            set(next) {
                state.value = next
                if (draft?.target != target()) draft = null
            }
        override fun component1(): T = value
        override fun component2(): (T) -> Unit = { value = it }
        /** Sets the value and keeps [draft]: for [lock] and [restore], which set the draft themselves. */
        fun reset(next: T) { state.value = next }
    }
}

/**
 * One editor's fields. [keep] stands in for `remember { mutableStateOf(...) }`: it returns the same state for the
 * same [key] for as long as the editor is open. Restored values come first; a value that doesn't read back uses
 * the initial one.
 */
internal class EditorDraft(
    val target: String,
    private val entryId: String?,
    private val type: EntryType,
    private val restored: Map<String, String>,
    private val typed: () -> Unit,
) {
    private class Field<T>(val state: MutableState<T>, val encode: (T) -> String, val initial: String) {
        val changed: Boolean get() = encode(state.value) != initial
        fun draftField(key: String) = DraftField(key, encode(state.value), initial)
    }

    private val fields = LinkedHashMap<String, Field<*>>()
    /** Keys restored only together ([together]). */
    private val sets = mutableListOf<Set<String>>()
    /** The rich note being edited, if this is a note. */
    var noteState: RichNoteEditorState? = null
        private set
    private var noteBaseline: RichNoteDocument? = null
    /** Photos added so far (set by [KeepDraftEffects]). They are counted, not kept. */
    internal var photos: SnapshotStateList<DraftPhoto>? = null

    @Suppress("UNCHECKED_CAST")
    fun <T> keep(key: String, encode: (T) -> String, decode: (String) -> T?, initial: () -> T): MutableState<T> {
        (fields[key] as Field<T>?)?.let { return it.state }
        val start = initial()
        val state = TypingState(restored[key]?.let(decode) ?: start, typed)
        fields[key] = Field(state, encode, encode(start))
        return state
    }

    /** A text field. A restored value that [accept] refuses (it points at something deleted meanwhile) isn't used. */
    fun text(key: String, accept: (String) -> Boolean = { true }, initial: () -> String): MutableState<String> =
        keep(key, { it }, { it.takeIf(accept) }, initial)

    /** Fields restored only as a set: see [EditorDraftData.of]. */
    fun together(vararg keys: String) {
        val set = keys.toSet()
        if (set !in sets) sets += set
    }
    /** Ids of groups and folders, compared in sorted order. Restored ids not in [known] (deleted meanwhile) are left out, so the item still saves. */
    fun ids(key: String, known: Set<String>, initial: () -> Set<String>): MutableState<Set<String>> =
        keep(key, { DraftText.joinIds(it.sorted()) }, { text -> DraftText.splitIds(text)?.filterTo(LinkedHashSet()) { it in known } }, initial)
    fun cardKind(initial: () -> CardKind): MutableState<CardKind> =
        keep("cardKind", { it.name }, { name -> CardKind.entries.firstOrNull { it.name == name } }, initial)
    fun profile(initial: () -> AutofillProfile): MutableState<AutofillProfile> =
        keep("profile", { it.encode() }, { AutofillProfile.decode(it) }, initial)
    fun color(initial: () -> Long): MutableState<Long> = keep("color", { it.toString() }, { it.toLongOrNull() }, initial)

    /** The rich note editor for a note ([enabled]), opened on [plain] and [json] or on the restored note. */
    fun note(enabled: Boolean, plain: String, json: String): RichNoteEditorState? {
        if (!enabled) return null
        noteState?.let { return it }
        val saved = RichNoteEditorState.forNote(plain, json)
        noteBaseline = saved.document()
        val restoredPlain = restored[NOTE_PLAIN]
        val state = if (restoredPlain == null) saved else RichNoteEditorState.forNote(restoredPlain, restored[NOTE_JSON].orEmpty())
        noteState = state
        return state
    }

    /** A change in the rich note: activity, like typing in a field. */
    fun noteEdited() = typed()

    private fun noteChanged(): Boolean = noteState?.let { it.document() != noteBaseline } ?: false

    /** Something differs from what the editor first showed: worth keeping through a lock. */
    val hasChanges: Boolean get() = fields.values.any { it.changed } || noteChanged()

    /** [hasChanges], or photos waiting to be saved: worth a warning before an inactivity lock. */
    val hasUnsavedWork: Boolean get() = hasChanges || (photos?.size ?: 0) > 0

    fun data(): EditorDraftData {
        val list = fields.map { (key, field) -> field.draftField(key) }.toMutableList()
        noteState?.let { state ->
            // Photos added in the editor aren't kept through a lock, so their places in the text aren't either.
            val now = state.document().let { document ->
                val unsaved = photos?.map { it.id }.orEmpty()
                if (unsaved.isEmpty()) document else RichNotes.withoutPhotos(document, unsaved)
            }
            val changed = now != noteBaseline
            val plain = RichNotes.plainText(now)
            // A note too long for the formatting format keeps its text.
            val json = runCatching { RichNotes.encode(now) }.getOrDefault("")
            list += DraftField(NOTE_PLAIN, plain, changed)
            list += DraftField(NOTE_JSON, json, changed)
        }
        return EditorDraftData.of(entryId, type.name, list, photos?.size ?: 0, sets)
    }

    internal companion object {
        const val NOTE_PLAIN = "note.plain"
        const val NOTE_JSON = "note.json"
        const val NETWORK = "network"
    }
}

/** A field's state that also reports typing, so the inactivity timer counts it like a touch (review AND-3). */
private class TypingState<T>(initial: T, private val typed: () -> Unit) : MutableState<T> {
    private val state = mutableStateOf(initial)
    override var value: T
        get() = state.value
        set(next) {
            if (next == state.value) return
            state.value = next
            typed()
        }
    override fun component1(): T = value
    override fun component2(): (T) -> Unit = { value = it }
}
