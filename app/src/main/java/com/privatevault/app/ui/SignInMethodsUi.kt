package com.privatevault.app

import androidx.compose.ui.res.stringResource
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.FilledTonalButton
import com.privatevault.app.controls.TextButton
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.SignInMethod

/** White ink on dark brand colors, near-black on light ones; the same rule as Windows `ProviderMark`. */
internal fun signInMarkInk(rgb: Int): Int = if (SiteIconLogic.glyphIsWhite(rgb)) 0xFFFFFFFF.toInt() else 0xFF111111.toInt()

/** The sign-in badge: Lucide's log-in arrow (ISC) in a 24 x 24 view box, white on [SIGN_IN_BADGE_GREEN]. */
internal val SIGN_IN_BADGE_PATHS = listOf("m10 17 5-5-5-5", "M15 12H3", "M15 3h4a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-4")
internal const val SIGN_IN_BADGE_GREEN = 0xFF2E7034.toInt()

/**
 * The provider's mark (Simple Icons, CC0) or its letter tile, in its brand color. Decorative: the text next to it, or
 * the row's description, names the provider. Near-black tiles get a hairline so they stay visible in dark mode.
 * [badge]: a round sign-in arrow on the lower right corner, ringed in the surface color. It says "you signed in with
 * this provider" without words, the same mark as in Nuvori for Windows and its browser extension. [ring]: the color
 * behind the mark, so the badge stands apart from the tile.
 */
@Composable
internal fun ProviderMark(provider: String, modifier: Modifier = Modifier, size: Dp = 32.dp, badge: Boolean = false,
    ring: Color = MaterialTheme.colorScheme.raised) {
    if (!badge) { ProviderTile(provider, modifier, size); return }
    Box(modifier.size(size).clearAndSetSemantics { }) {
        ProviderTile(provider, Modifier, size)
        val side = (size * .5f).coerceAtLeast(12.dp)
        Box(Modifier.align(Alignment.BottomEnd).offset(side / 3, side / 3).size(side + 4.dp).clip(CircleShape)
            .background(ring).padding(2.dp).clip(CircleShape).background(Color(SIGN_IN_BADGE_GREEN)),
            contentAlignment = Alignment.Center) {
            Icon(NuvoriIcons.LogIn, contentDescription = null, tint = Color.White, modifier = Modifier.size(side * .7f))
        }
    }
}

@Composable
private fun ProviderTile(provider: String, modifier: Modifier, size: Dp) {
    val mark = SignInMarks.of(provider)
    val shape = RoundedCornerShape(size / 4)
    val ink = Color(signInMarkInk(mark.rgb))
    var box = modifier.size(size).clip(shape).background(Color(0xFF000000.toInt() or mark.rgb))
    if (SiteIconLogic.luminance(mark.rgb) < 0.02 || SiteIconLogic.needsBorder(mark.rgb))
        box = box.border(1.dp, MaterialTheme.colorScheme.hairline, shape)
    Box(box.clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        val path = mark.path
        val squares = mark.squares
        if (squares != null) Canvas(Modifier.size(size * .6f)) {
            val k = this.size.minDimension / 24f
            squares.forEachIndexed { i, rgb ->
                val (x, y) = SignInMarks.SQUARES[i]
                drawRect(Color(0xFF000000.toInt() or rgb), Offset(x * k, y * k),
                    androidx.compose.ui.geometry.Size(SignInMarks.SQUARE_SIZE * k, SignInMarks.SQUARE_SIZE * k))
            }
        } else if (path != null) {
            val glyph = remember(path) { SiteIcons.path(path) }
            Canvas(Modifier.size(size * .6f)) {
                val k = this.size.minDimension / 24f
                withTransform({ scale(k, k, pivot = Offset.Zero) }) { drawPath(glyph, ink) }
            }
        } else Text(mark.letter ?: provider.take(1).uppercase(), color = ink, fontWeight = FontWeight.Bold,
            fontSize = (size.value * .44f).sp, maxLines = 1)
    }
}

/**
 * The same mark as a bitmap of [px] square pixels, for autofill suggestions (they take no Compose content). With
 * [badge], the tile shrinks to 84 % and the sign-in badge takes the lower right corner, with a clear gap around it, so it
 * reads on the menu's light or dark background alike.
 */
internal fun signInMarkBitmap(provider: String, px: Int, badge: Boolean = false): Bitmap {
    if (!badge) return signInTileBitmap(provider, px)
    val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawBitmap(signInTileBitmap(provider, (px * .84f).toInt().coerceAtLeast(1)), 0f, 0f, null)
    val radius = px * .23f
    val center = px - radius
    canvas.drawCircle(center, center, radius + px * .05f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR) })
    canvas.drawCircle(center, center, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SIGN_IN_BADGE_GREEN })
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 3f
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    val glyph = radius * 1.3f
    canvas.save()
    canvas.translate(center - glyph / 2, center - glyph / 2)
    canvas.scale(glyph / 24f, glyph / 24f)
    SIGN_IN_BADGE_PATHS.forEach { canvas.drawPath(SiteIcons.path(it).asAndroidPath(), stroke) }
    canvas.restore()
    return bitmap
}

private fun signInTileBitmap(provider: String, px: Int): Bitmap {
    val mark = SignInMarks.of(provider)
    val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() or mark.rgb }
    val radius = px / 4f
    canvas.drawRoundRect(RectF(0f, 0f, px.toFloat(), px.toFloat()), radius, radius, fill)
    val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = signInMarkInk(mark.rgb) }
    val path = mark.path
    val squares = mark.squares
    if (squares != null) {
        val k = px * .6f / 24f
        val square = Paint(Paint.ANTI_ALIAS_FLAG)
        squares.forEachIndexed { i, rgb ->
            val (x, y) = SignInMarks.SQUARES[i]
            square.color = 0xFF000000.toInt() or rgb
            val left = px * .2f + x * k
            val top = px * .2f + y * k
            canvas.drawRect(left, top, left + SignInMarks.SQUARE_SIZE * k, top + SignInMarks.SQUARE_SIZE * k, square)
        }
    } else if (path != null) {
        // The Compose parser, like the tile: Simple Icons paths use compact arc flags ("0 00-4.8"), which
        // androidx.core's PathParser rejects (Discord threw ArrayIndexOutOfBounds inside the autofill service).
        val glyph = SiteIcons.path(path).asAndroidPath()
        val scale = px * .6f / 24f
        canvas.save()
        canvas.translate(px * .2f, px * .2f)
        canvas.scale(scale, scale)
        canvas.drawPath(glyph, ink)
        canvas.restore()
    } else {
        val letter = mark.letter ?: provider.take(1).uppercase()
        ink.textSize = px * (if (letter.length > 1) .40f else .48f)
        ink.isFakeBoldText = true
        ink.textAlign = Paint.Align.CENTER
        val bounds = android.graphics.Rect().also { ink.getTextBounds(letter, 0, letter.length, it) }
        canvas.drawText(letter, px / 2f, px / 2f + bounds.height() / 2f, ink)
    }
    return bitmap
}

/**
 * One remembered method: the provider's mark with the sign-in badge, the account (the provider's name when the account
 * is not known), last use and count, and an optional forget action. The mark names the provider; the description says
 * it in words for screen readers.
 */
@Composable
private fun SignInMethodRow(method: SignInMethod, now: Long, onForget: (() -> Unit)?, compact: Boolean = false) {
    val name = SignInMarks.name(method.provider)
    val uses = if (method.useCount == 1L) "1 time" else "${method.useCount} times"
    val lastUsed = "Last used ${relativeTime(method.lastUsedAt, now)}" + if (compact) "" else " · $uses"
    Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 44.dp else 56.dp)
        .padding(horizontal = if (compact) 0.dp else 16.dp, vertical = if (compact) 4.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        ProviderMark(method.provider, size = if (compact) 28.dp else 32.dp, badge = true)
        Column(Modifier.weight(1f).clearAndSetSemantics {
            contentDescription = SignInMethodsLogic.spoken(method) + ". $lastUsed"
        }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(method.account.ifEmpty { name }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(lastUsed, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        if (onForget != null) IconButton(onClick = onForget, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Delete, contentDescription = stringResource(R.string.forget_on, name.toString(), method.site.toString()),
                tint = MaterialTheme.colorScheme.error)
        }
    }
}

/**
 * Sign-ins: which "Continue with <provider>" button, and which account, the user used on each site. Nuvori for
 * Windows remembers them through the browser extension; sync brings them here. Grouped by site, under one row of
 * filters ("All providers ▾", "All accounts ▾"); Search everything finds a site. Forgetting one deletes it on every
 * device.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SignInMethodsPage(viewModel: VaultViewModel) {
    val items by viewModel.signInMethods.collectAsStateWithLifecycle()
    var provider by rememberSaveable { mutableStateOf("") }
    var account by rememberSaveable { mutableStateOf("") }
    var forget by remember { mutableStateOf<SignInMethod?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(60_000); now = System.currentTimeMillis() } }
    val groups = remember(items, provider, account) { SignInMethodsLogic.groupBySite(items, provider, account) }
    val providers = remember(items) { SignInMethodsLogic.providersOf(items) }
    val accounts = remember(items) { SignInMethodsLogic.accountsOf(items) }

    // One line, and the rest (where these come from, what is kept) behind (i).
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.pages_signins_intro), Modifier.weight(1f).padding(start = 4.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        InfoButton(SettingsInfo(stringResource(R.string.pages_signins_title), infoText(
            stringResource(R.string.when_you_sign_in_to_a_site_with_google_a),
            stringResource(R.string.on_your_pc_sign_in_to_a_site_with_contin),
            stringResource(R.string.kept_in_your_encrypted_vault_nuvori_neve))))
    }
    if (items.isEmpty()) {
        HairlineCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TintedIcon(NuvoriIcons.LogIn, tint(EntryType.PASSWORD.tintIndex), size = 48.dp)
                Text(stringResource(R.string.no_sign_in_methods_yet), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Text(stringResource(R.string.pages_signins_empty),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
    } else {
        // One row of filters, each a chip with a menu: 40 dp to look at, 48 dp to touch.
        if (providers.size > 1 || accounts.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (providers.size > 1) {
                val allProviders = stringResource(R.string.filter_all_providers)
                FilterMenuChip(stringResource(R.string.filter_provider), if (provider.isEmpty()) allProviders else SignInMarks.name(provider),
                    provider.isNotEmpty()) { close ->
                    FilterMenuChoice(allProviders, provider.isEmpty(), { close(); provider = "" }, trailing = items.size.toString())
                    providers.forEach { id ->
                        val count = items.count { it.provider == id }
                        FilterMenuChoice(SignInMarks.name(id), provider == id, { close(); provider = id },
                            description = "${SignInMarks.name(id)}, $count", leading = { ProviderMark(id, size = 18.dp) },
                            trailing = count.toString())
                    }
                }
            }
            if (accounts.isNotEmpty()) {
                val allAccounts = stringResource(R.string.all_accounts)
                val notKnown = stringResource(R.string.account_not_known)
                FilterMenuChip(stringResource(R.string.filter_account), when (account) {
                    "" -> allAccounts
                    SignInMethodsLogic.NO_ACCOUNT -> notKnown
                    else -> account
                }, account.isNotEmpty()) { close ->
                    FilterMenuChoice(allAccounts, account.isEmpty(), { close(); account = "" })
                    accounts.forEach { value -> FilterMenuChoice(value, account == value, { close(); account = value }) }
                    if (items.any { it.account.isEmpty() }) FilterMenuChoice(notKnown, account == SignInMethodsLogic.NO_ACCOUNT,
                        { close(); account = SignInMethodsLogic.NO_ACCOUNT })
                }
            }
        }
        if (groups.isEmpty()) {
            HairlineCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TintedIcon(NuvoriIcons.Search, tint(0), size = 48.dp)
                    Text(stringResource(R.string.no_matches), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.filter_no_match_body), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    FilledTonalButton(onClick = { provider = ""; account = "" }, shape = NuvoriShapes.Control) { Text(stringResource(R.string.clear_filters)) }
                }
            }
        } else {
            val methods = groups.sumOf { it.methods.size }
            Text("${groups.size} ${if (groups.size == 1) "site" else "sites"} · $methods ${if (methods == 1) "sign-in method" else "sign-in methods"}",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            groups.forEach { group ->
                // Search everything opens this page with the chosen site in view.
                HairlineCard(Modifier.fillMaxWidth().then(searchReveal(SearchTarget.SignIn(group.site)))) {
                    Column {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            NuvoriAvatar(group.site, size = 28.dp, site = group.site)
                            Text(group.site, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
                        group.methods.forEachIndexed { index, method ->
                            if (index > 0) HorizontalDivider(Modifier.padding(start = 60.dp), color = MaterialTheme.colorScheme.hairline)
                            SignInMethodRow(method, now, onForget = { forget = method })
                        }
                    }
                }
            }
        }
    }
    forget?.let { method ->
        val who = if (method.account.isEmpty()) "" else " (${method.account})"
        AlertDialog(onDismissRequest = { forget = null },
            title = { Text(stringResource(R.string.forget_on_2, (SignInMarks.name(method.provider)).toString(), who.toString(), method.site.toString())) },
            text = { Text(stringResource(R.string.nuvori_stops_reminding_you_about_it_on_a)) },
            confirmButton = {
                Button(onClick = { viewModel.deleteSignInMethod(method); forget = null },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError)) { Text(stringResource(R.string.forget)) }
            },
            dismissButton = { TextButton(onClick = { forget = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

/**
 * A login's detail screen: the sign-in methods remembered for its site (same registrable domain). Nothing when there
 * are none, so logins without them look as before.
 */
@Composable
internal fun LoginSignInMethods(viewModel: VaultViewModel, loginUrl: String, modifier: Modifier = Modifier, openAll: (() -> Unit)? = null) {
    val items by viewModel.signInMethods.collectAsStateWithLifecycle()
    val methods = remember(items, loginUrl) { SignInMethodsLogic.forLogin(items, loginUrl) }
    if (methods.isEmpty()) return
    val now = remember(methods) { System.currentTimeMillis() }
    HairlineCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.also_signs_in_with), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { heading() })
            methods.take(4).forEach { SignInMethodRow(it, now, onForget = null, compact = true) }
            if (openAll != null) TextButton(onClick = openAll, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.all_sign_in_methods)) }
        }
    }
}

/**
 * The account picker's sign-in reminder for this site, above the logins: the provider's mark with the sign-in badge and
 * the account. Information only: it has no action and fills nothing.
 */
@Composable
internal fun SignInReminderNote(method: SignInMethod) {
    val description = com.privatevault.app.autofill.SignInReminders.note(method)
    Surface(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description },
        color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = NuvoriShapes.Card) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ProviderMark(method.provider, size = 28.dp, badge = true, ring = MaterialTheme.colorScheme.secondaryContainer)
            Spacer(Modifier.width(2.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(com.privatevault.app.autofill.SignInReminders.title(method), style = MaterialTheme.typography.titleSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.you_may_not_need_a_password_here_use_tha), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
