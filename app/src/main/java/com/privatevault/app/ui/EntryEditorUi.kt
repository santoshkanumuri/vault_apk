package com.privatevault.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.autofill.AutofillProfile
import com.privatevault.app.autofill.autofillProfile
import com.privatevault.app.cards.OtherCardBarcode
import com.privatevault.app.cards.OtherCardRules
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.CardKind
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.forms.nameToSave
import com.privatevault.app.forms.siteName
import com.privatevault.app.lock.LockRules
import com.privatevault.app.notes.NoteMentions
import com.privatevault.app.notes.RichNoteFallbackNotice
import com.privatevault.app.notes.RichNoteSource
import com.privatevault.app.notes.RichNoteToolbar
import com.privatevault.app.notes.RichNoteTooLargeException
import com.privatevault.app.notes.RichNotes
import com.privatevault.app.notes.rememberRichNotePalette
import com.privatevault.app.notes.richNoteEditorItems
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/*
 * Add and edit for passwords, security questions, autofill details and notes, in the same shape as the card screen:
 * the fields that matter first, in titled sections; notes, photos, tags, folder and groups folded under More details;
 * Save in the top bar, the one main action. Save is always there to press: a missing field is named beside it, a
 * banner says what to fix, and focus moves to the first one. A password can take its name from its website and a
 * question from its question. The fields live in the view model's draft (EditorDrafts), so typing survives the
 * phone turning and the vault locking. The saved fields are the ones this editor has always saved.
 */

@Composable
internal fun EntryEditor(existing: VaultEntry?, type: EntryType, groups: List<VaultGroup>, initialGroups: Set<String>, viewModel: VaultViewModel, onDismiss: () -> Unit, onSave: (VaultEntry, Set<String>, List<DraftPhoto>) -> Unit) {
    val photoDraft = rememberPhotoDraftEditor(viewModel)
    val vaultEntries by viewModel.entries.collectAsStateWithLifecycle()
    val reduceMotion = rememberReduceMotion()
    // The fields live in the view model's draft, not in the screen (EditorDrafts).
    val draft = viewModel.editorDrafts.draftFor(existing, type)
    var title by draft.text("title") { existing?.title.orEmpty() }
    var primary by draft.text("primary") { existing?.primaryValue.orEmpty() }
    var secondary by draft.text("secondary") { existing?.secondaryValue.orEmpty() }
    var tertiary by draft.text("tertiary") { existing?.tertiaryValue.orEmpty() }
    // An other card keeps its barcode format here (OtherCardRules); a new one starts with Code 128.
    var fourth by draft.text("fourth") { existing?.fourthValue ?: if (type == EntryType.PASS) OtherCardBarcode.CODE_128.token else "" }
    val cardKind by draft.cardKind { existing?.cardKind ?: CardKind.CREDIT }
    var network by draft.text("network") { existing?.network.orEmpty() }
    // Linked apps and their signing certificates are kept and restored as a pair.
    draft.together("linkedApps", "autofillSignatures")
    var loginApps by draft.text("linkedApps") { existing?.linkedApps.orEmpty() }
    var loginSignatures by draft.text("autofillSignatures") { existing?.autofillSignatures.orEmpty() }
    var loginOrigins by draft.text("autofillOrigins") { existing?.autofillOrigins.orEmpty() }
    // A restored link to an authenticator deleted meanwhile is dropped, so the login still saves.
    var linkedCode by draft.text("linkedCode", accept = { id -> id.isBlank() ||
        vaultEntries.any { it.entry.id == id && it.entry.type == EntryType.AUTHENTICATOR } }) { existing?.linkedAuthenticatorId.orEmpty() }
    var notes by draft.text("notes") { existing?.notes.orEmpty() }
    // Notes are edited as rich text: formatting in fourthValue, plain text in notes (docs/RICH-NOTES-PLAN.md).
    val noteState = draft.note(type == EntryType.NOTE, existing?.notes.orEmpty(), existing?.fourthValue.orEmpty())
    KeepDraftEffects(draft, photoDraft, noteState)
    val noteEmpty by remember(noteState) { derivedStateOf { noteState?.isEmpty ?: true } }
    val notePalette = rememberRichNotePalette()
    var noteError by remember { mutableStateOf<String?>(null) }
    // A new note offers templates while its body is empty, or still exactly the template last picked: then another
    // can replace it. Anything typed, or a body emptied again (Undo, clearing it), keeps or brings back the plain rule.
    var pickedTitle by rememberSaveable { mutableStateOf<String?>(null) }
    var pickedPlain by rememberSaveable { mutableStateOf<String?>(null) }
    val offerTemplates by remember(noteState) { derivedStateOf {
        existing == null && noteState != null &&
            (noteState.isEmpty || pickedPlain?.let { RichNotes.plainText(noteState.document()) == it } == true)
    } }
    var profile by draft.profile { existing?.autofillProfile() ?: AutofillProfile() }
    var tags by draft.text("tags") { existing?.tags.orEmpty() }
    var selectedGroups by draft.ids("groups", groups.mapTo(HashSet()) { it.id }) { initialGroups }
    val colors = remember(existing?.id) {
        colorsByUsage(viewModel.entries.value.filter { it.entry.type == EntryType.CARD }.groupingBy { it.entry.color }.eachCount())
    }
    var color by draft.color { existing?.color ?: colors.first().value }

    // Screen state only: nothing typed. Kept when the phone turns.
    var tried by rememberSaveable { mutableStateOf(false) }
    var moreOpen by rememberSaveable {
        mutableStateOf(existing != null && (existing.notes.isNotBlank() && type != EntryType.NOTE || existing.tags.isNotBlank() ||
            initialGroups.isNotEmpty() || (type == EntryType.PASSWORD && existing.autofillOrigins.isNotBlank())))
    }
    var showGenerator by remember { mutableStateOf(false) }
    var pickingMention by rememberSaveable { mutableStateOf(false) }

    val site = siteName(tertiary)
    val nameFallback = when (type) { EntryType.PASSWORD -> site; EntryType.QUESTION -> primary; EntryType.PASS -> network.trim(); else -> "" }
    // A question that was called by its question goes by the new one (LockRules.questionName).
    val typedName = if (type == EntryType.QUESTION && existing != null)
        LockRules.questionName(title, existing.title, existing.primaryValue, primary) else title
    val name = nameToSave(typedName, nameFallback)
    val titleError = tried && name.isEmpty()
    val passwordError = tried && type == EntryType.PASSWORD && secondary.isBlank()
    val questionError = tried && type == EntryType.QUESTION && primary.isBlank()
    val answerError = tried && type == EntryType.QUESTION && secondary.isBlank()
    val profileError = tried && type == EntryType.AUTOFILL && !profile.hasValue
    val noteBodyError = tried && type == EntryType.NOTE && noteEmpty
    // An other card's number must fit its barcode (OtherCardRules), or the card would show a barcode it can't draw.
    val formatInvalid = type == EntryType.PASS && primary.isNotBlank() &&
        OtherCardBarcode.of(fourth)?.let { !OtherCardRules.fits(it, primary) } == true
    val formatError = tried && formatInvalid
    val anyError = titleError || passwordError || questionError || answerError || profileError || noteBodyError || formatError

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val titleFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }
    val questionFocus = remember { FocusRequester() }
    val answerFocus = remember { FocusRequester() }
    val profileFocus = remember { FocusRequester() }
    val save: () -> Unit = save@{
        tried = true
        val nameMissing = name.isEmpty()
        val first = when {
            type == EntryType.PASSWORD && secondary.isBlank() -> passwordFocus
            type == EntryType.QUESTION && primary.isBlank() -> questionFocus
            type == EntryType.QUESTION && secondary.isBlank() -> answerFocus
            nameMissing -> titleFocus
            type == EntryType.AUTOFILL && !profile.hasValue -> profileFocus
            type == EntryType.NOTE && noteEmpty -> null
            formatInvalid -> null
            else -> return@save finish(existing, type, name, primary, secondary, tertiary, fourth, cardKind, network, notes, tags,
                color, loginApps, loginSignatures, loginOrigins, linkedCode, profile, noteState, selectedGroups, photoDraft,
                titleOf = { id -> vaultEntries.firstOrNull { it.entry.id == id }?.entry?.title },
                onError = { noteError = it }, onSave = onSave)
        }
        scope.launch {
            listState.animateScrollToItem(0)
            yield()
            if (first != null) runCatching { first.requestFocus() }
        }
    }

    val isNew = existing == null
    val (heading, saveLabel) = when (type) {
        EntryType.PASSWORD -> (if (isNew) R.string.ef_add_password else R.string.ef_edit_password) to R.string.ef_save_password
        EntryType.QUESTION -> (if (isNew) R.string.ef_add_question else R.string.ef_edit_question) to R.string.ef_save_question
        EntryType.AUTOFILL -> (if (isNew) R.string.ef_add_profile else R.string.ef_edit_profile) to R.string.ef_save_profile
        EntryType.PASS -> (if (isNew) R.string.oc_add else R.string.oc_edit) to R.string.oc_save
        else -> (if (isNew) R.string.ef_add_note else R.string.ef_edit_note) to R.string.ef_save_note
    }
    val saveText = stringResource(if (isNew) saveLabel else R.string.ef_save_changes)
    val moreHint = stringResource(when (type) {
        EntryType.PASSWORD -> R.string.ef_more_hint_login
        EntryType.NOTE -> R.string.ef_more_hint_note
        EntryType.PASS -> R.string.oc_more_hint
        else -> R.string.ef_more_hint
    })
    val fieldShape = NuvoriShapes.Control
    // A locked item's fields wait for the code again once the app was left. What was typed stays in the draft, in memory.
    val shut = rememberEditorShut(viewModel, existing?.id, type, network)

    BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        if (shut) ShutEditor(viewModel, existing?.id, onDismiss)
        else Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().fillMaxHeight()) {
            EditorTopBar(stringResource(heading), saveText, !photoDraft.busy, save, onDismiss)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (anyError) item(key = "problems") { StatusBanner(StatusKind.ERROR, stringResource(R.string.ef_error_fields)) }
                when (type) {
                    EntryType.PASSWORD -> {
                        item(key = "sign-in") {
                            EditorSection(stringResource(R.string.ef_section_sign_in)) {
                                OutlinedTextField(tertiary, { tertiary = it }, label = { Text(stringResource(R.string.ef_website)) },
                                    placeholder = { Text("https://example.com") }, singleLine = true, shape = fieldShape,
                                    // Only when it matters: a website that isn't https won't be offered in browsers.
                                    supportingText = if (tertiary.isNotBlank() && !tertiary.trim().startsWith("https://", ignoreCase = true)) {
                                        { Text(stringResource(R.string.use_the_exact_https_website_for_browser)) }
                                    } else null,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrect = false, imeAction = ImeAction.Next),
                                    modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(primary, { primary = it }, label = { Text(stringResource(R.string.ef_username)) },
                                    singleLine = true, shape = fieldShape,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrect = false, imeAction = ImeAction.Next),
                                    modifier = Modifier.fillMaxWidth())
                                // Generate sits in the password field, beside Show.
                                SecretField(stringResource(R.string.password), secondary,
                                    error = if (passwordError) stringResource(R.string.ef_error_password) else null,
                                    supporting = passwordReuseHint(existing?.id, secondary, tertiary, title, vaultEntries),
                                    modifier = Modifier.focusRequester(passwordFocus),
                                    action = {
                                        IconButton(onClick = { showGenerator = true }) {
                                            Icon(GeneratePasswordIcon, contentDescription = stringResource(R.string.generate_password))
                                        }
                                    }) { secondary = it }
                            }
                        }
                        item(key = "name") {
                            EditorSection(stringResource(R.string.ef_section_name), Modifier.padding(top = 8.dp)) {
                                NameField(title, { title = it }, placeholder = site.ifEmpty { stringResource(R.string.ef_name_placeholder) },
                                    hint = if (site.isNotEmpty() && title.isBlank()) stringResource(R.string.ef_name_hint_site, site) else null,
                                    error = if (titleError) stringResource(R.string.ef_error_name_or_site) else null, focus = titleFocus)
                            }
                        }
                        item(key = "apps") {
                            EditorSection(stringResource(R.string.ef_section_apps_codes), Modifier.padding(top = 8.dp)) {
                                LoginOptions(loginApps, loginSignatures, linkedCode,
                                    vaultEntries.map { it.entry }.filter { it.type == EntryType.AUTHENTICATOR },
                                    onApps = { apps, signatures -> loginApps = apps; loginSignatures = signatures },
                                    onCode = { linkedCode = it }, onGenerated = { secondary = it }, showGenerate = false)
                            }
                        }
                    }
                    EntryType.QUESTION -> item(key = "question") {
                        EditorSection(stringResource(R.string.ef_section_question)) {
                            OutlinedTextField(primary, { primary = it }, label = { Text(stringResource(R.string.security_question)) },
                                isError = questionError, shape = fieldShape,
                                supportingText = if (questionError) {{ Text(stringResource(R.string.ef_error_question)) }} else null,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                                modifier = Modifier.fillMaxWidth().focusRequester(questionFocus))
                            SecretField(stringResource(R.string.answer), secondary,
                                error = if (answerError) stringResource(R.string.ef_error_answer) else null,
                                modifier = Modifier.focusRequester(answerFocus)) { secondary = it }
                            NameField(title, { title = it }, placeholder = stringResource(R.string.ef_question_name_placeholder),
                                hint = if (primary.isNotBlank() && title.isBlank()) stringResource(R.string.ef_name_hint_question) else null,
                                error = if (titleError) stringResource(R.string.ef_error_name) else null, focus = titleFocus)
                        }
                    }
                    EntryType.AUTOFILL -> {
                        item(key = "profile") {
                            val profileSection = stringResource(R.string.ef_section_profile)
                            EditorSection(profileSection, info = SettingsInfo(profileSection, stringResource(R.string.sc_editor_profile_hint))) {
                                NameField(title, { title = it }, label = stringResource(R.string.ef_profile_name),
                                    placeholder = stringResource(R.string.ef_profile_name_placeholder),
                                    hint = null,
                                    error = if (titleError) stringResource(R.string.ef_error_name) else null, focus = titleFocus)
                                if (profileError) StatusBanner(StatusKind.ERROR, stringResource(R.string.ef_error_profile_empty))
                            }
                        }
                        item(key = "contact") {
                            EditorSection(stringResource(R.string.ef_section_contact), Modifier.padding(top = 8.dp)) {
                                ProfileField(profile.name, R.string.full_name, Modifier.focusRequester(profileFocus),
                                    KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next)) { profile = profile.copy(name = it) }
                                ProfileField(profile.email, R.string.email, Modifier,
                                    KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrect = false, imeAction = ImeAction.Next)) { profile = profile.copy(email = it) }
                                ProfileField(profile.phone, R.string.mobile_number, Modifier,
                                    KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next)) { profile = profile.copy(phone = it) }
                                BirthDateField(profile.birthDate) { profile = profile.copy(birthDate = it) }
                            }
                        }
                        item(key = "address") {
                            val words = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next)
                            EditorSection(stringResource(R.string.ef_section_address), Modifier.padding(top = 8.dp)) {
                                ProfileField(profile.address1, R.string.address_line_1, Modifier, words) { profile = profile.copy(address1 = it) }
                                ProfileField(profile.address2, R.string.address_line_2, Modifier, words) { profile = profile.copy(address2 = it) }
                                ProfileField(profile.unit, R.string.flat_or_unit_number, Modifier, words) { profile = profile.copy(unit = it) }
                                ProfileField(profile.city, R.string.city, Modifier, words) { profile = profile.copy(city = it) }
                                ProfileField(profile.state, R.string.state_or_region, Modifier, words) { profile = profile.copy(state = it) }
                                ProfileField(profile.postalCode, R.string.pin_or_postal_code, Modifier,
                                    KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Next)) { profile = profile.copy(postalCode = it) }
                                ProfileField(profile.country, R.string.country, Modifier,
                                    KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done)) { profile = profile.copy(country = it) }
                            }
                        }
                    }
                    EntryType.PASS -> item(key = "other-card") {
                        OtherCardEditorFields(title, { title = it }, network, { network = it }, primary, { primary = it },
                            fourth, { fourth = it }, secondary, { secondary = it }, tertiary, { tertiary = it }, color, { color = it },
                            titleError = titleError, formatError = formatError, titleFocus = titleFocus)
                    }
                    else -> item(key = "note") {
                        EditorSection(stringResource(R.string.ef_section_note)) {
                            NameField(title, { title = it }, label = stringResource(R.string.ef_note_title), placeholder = null, hint = null,
                                error = if (titleError) stringResource(R.string.ef_error_note_title) else null, focus = titleFocus)
                        }
                    }
                }
                if (noteState != null) {
                    if (offerTemplates) item(key = "note-templates") {
                        NoteTemplateStart { template ->
                            if (title.isBlank() || title == pickedTitle) title = template.title
                            noteState.startFrom(template.document)
                            pickedTitle = template.title
                            pickedPlain = RichNotes.plainText(template.document)
                        }
                    }
                    if (noteState.source == RichNoteSource.DIVERGED || noteState.source == RichNoteSource.NEWER_VERSION)
                        item(key = "note-notice") { RichNoteFallbackNotice(noteState.source) }
                    // Photos placed in the text: the note's saved ones, or ones added here and saved with it.
                    val savedPhotos = (viewModel.locks.opened.value?.takeIf { it.entry.id == existing?.id }
                        ?: vaultEntries.firstOrNull { it.entry.id == existing?.id })?.photos.orEmpty()
                    richNoteEditorItems(noteState, notePalette) { photoId, remove ->
                        NoteEditorPhoto(photoId, savedPhotos, photoDraft.photos, viewModel, remove)
                    }
                    if (noteBodyError) item(key = "note-empty") { StatusBanner(StatusKind.ERROR, stringResource(R.string.ef_error_note_empty)) }
                }
                item(key = "more") {
                    Box(Modifier.padding(top = 8.dp)) {
                        MoreDetails(moreOpen, moreHint, reduceMotion, onToggle = { moreOpen = !moreOpen }) {
                            if (type == EntryType.PASSWORD) LinkedWebsitesEditor(tertiary, loginOrigins) { loginOrigins = it }
                            if (noteState == null) OutlinedTextField(notes, { notes = it }, label = { Text(stringResource(R.string.notes)) },
                                minLines = 2, shape = fieldShape,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                modifier = Modifier.fillMaxWidth())
                            PhotoDraftControls(photoDraft, viewModel, onRemoved = { draft -> noteState?.removePhoto(draft.id) })
                            OutlinedTextField(tags, { tags = it }, label = { Text(stringResource(R.string.tags)) },
                                placeholder = { Text(stringResource(R.string.travel_business_banking)) }, singleLine = true, shape = fieldShape,
                                modifier = Modifier.fillMaxWidth())
                            FolderChoice(groups.filter { it.folderType == type }, groups, selectedGroups) { selectedGroups = it }
                            GroupsField(groups, selectedGroups, name, viewModel) { selectedGroups = it }
                        }
                    }
                }
            }
            if (noteState != null) RichNoteToolbar(noteState, onPhoto = onPhoto@{ camera ->
                if (photoDraft.busy) return@onPhoto
                // The next photo from the picker or camera goes after the caret's line, and is saved with the note.
                photoDraft.placing = { draft -> noteState.insertPhoto(draft.id) }
                if (camera) photoDraft.addFromCamera() else photoDraft.addFromGallery()
            }, onMention = { pickingMention = true })
        }
    }
    // Mention an item: the search screen, items only, never this note (NoteMentionPickerUi.kt).
    if (pickingMention && !shut && noteState != null) NoteMentionPicker(vaultEntries, exclude = existing?.id,
        onPick = { entry -> pickingMention = false; noteState.insertMention(entry.id, entry.title) },
        onDismiss = { pickingMention = false })
    if (showGenerator) PasswordGeneratorDialog(onDismiss = { showGenerator = false }) { secondary = it; showGenerator = false }
    if (!shut) noteError?.let { message ->
        AlertDialog(onDismissRequest = { noteError = null }, title = { Text(stringResource(R.string.note_not_saved)) }, text = { Text(message) },
            confirmButton = { TextButton(onClick = { noteError = null }) { Text(stringResource(R.string.ok)) } })
    }
}

/** Builds the item from the form, with the same fields this editor has always saved, and hands it to [onSave]. */
private fun finish(existing: VaultEntry?, type: EntryType, name: String, primary: String, secondary: String, tertiary: String,
    fourth: String, cardKind: CardKind, network: String, notes: String, tags: String, color: Long, loginApps: String,
    loginSignatures: String, loginOrigins: String, linkedCode: String, profile: AutofillProfile,
    noteState: com.privatevault.app.notes.RichNoteEditorState?, groups: Set<String>, photoDraft: PhotoDraftEditorState,
    titleOf: (String) -> String?, onError: (String?) -> Unit, onSave: (VaultEntry, Set<String>, List<DraftPhoto>) -> Unit) {
    val edited = (existing ?: VaultEntry(type = type, title = name)).copy(title = name,
        primaryValue = if (type == EntryType.AUTOFILL) profile.encode() else primary.trim(), secondaryValue = secondary,
        tertiaryValue = tertiary.trim(), fourthValue = fourth.trim(), cardKind = cardKind, network = network.trim(), notes = notes.trim(),
        tags = tags.trim(), color = color, linkedApps = loginApps, autofillSignatures = loginSignatures, autofillOrigins = loginOrigins,
        linkedAuthenticatorId = linkedCode)
    // Each mention is saved with its item's current name (spec note-mentions.md, section 3).
    val saved = if (noteState == null) edited else try { RichNotes.applyTo(edited, NoteMentions.withCurrentNames(noteState.document(), titleOf)) }
        catch (error: RichNoteTooLargeException) { onError(error.message); null }
    if (saved != null) onSave(saved, groups, photoDraft.takeForSave())
}

/** An item's name: optional where something else can name it ([hint] says what), with its problem beside it. */
@Composable
private fun NameField(value: String, onValue: (String) -> Unit, label: String = stringResource(R.string.ef_name), placeholder: String?,
    hint: String?, error: String?, focus: FocusRequester) {
    val helper = error ?: hint
    OutlinedTextField(value, { onValue(it.take(300)) }, label = { Text(label) },
        placeholder = if (placeholder != null) {{ Text(placeholder) }} else null, singleLine = true, isError = error != null,
        supportingText = if (helper != null) {{ Text(helper) }} else null, shape = NuvoriShapes.Control,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth().focusRequester(focus))
}

/** One field of autofill details. */
/**
 * A birth date picked from a calendar and kept as "YYYY-MM-DD" (UTC midnight, so no time zone shifts the day), the form
 * Windows and the browser extension read. The field shows it in the phone's language; Clear removes it.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun BirthDateField(value: String, onValue: (String) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val presses = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    LaunchedEffect(presses) {
        presses.interactions.collect { if (it is androidx.compose.foundation.interaction.PressInteraction.Release) picking = true }
    }
    OutlinedTextField(com.privatevault.app.autofill.birthDateLabel(value), {}, readOnly = true, singleLine = true,
        label = { Text(stringResource(R.string.birth_date)) }, shape = NuvoriShapes.Control, interactionSource = presses,
        trailingIcon = if (value.isNotBlank()) {
            { IconButton(onClick = { onValue("") }) { Icon(NuvoriIcons.Close, contentDescription = stringResource(R.string.clear)) } }
        } else null,
        modifier = Modifier.fillMaxWidth().semantics { onClick(label = null) { picking = true; true } })
    if (!picking) return
    val now = System.currentTimeMillis()
    val thisYear = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).get(java.util.Calendar.YEAR)
    val state = androidx.compose.material3.rememberDatePickerState(
        initialSelectedDateMillis = com.privatevault.app.autofill.birthDateMillis(value), yearRange = 1900..thisYear,
        selectableDates = object : androidx.compose.material3.SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= now
        })
    androidx.compose.material3.DatePickerDialog(onDismissRequest = { picking = false },
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { millis ->
                    val day = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = millis }
                    onValue("%04d-%02d-%02d".format(java.util.Locale.ROOT, day.get(java.util.Calendar.YEAR),
                        day.get(java.util.Calendar.MONTH) + 1, day.get(java.util.Calendar.DAY_OF_MONTH)))
                }
                picking = false
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.cancel)) } },
    ) { androidx.compose.material3.DatePicker(state, title = { Text(stringResource(R.string.choose_birth_date), Modifier.padding(start = 24.dp, top = 16.dp)) }) }
}

@Composable
private fun ProfileField(value: String, label: Int, modifier: Modifier, keyboard: KeyboardOptions, onValue: (String) -> Unit) {
    OutlinedTextField(value, onValue, label = { Text(stringResource(label)) }, singleLine = true, shape = NuvoriShapes.Control,
        keyboardOptions = keyboard, modifier = modifier.fillMaxWidth())
}
