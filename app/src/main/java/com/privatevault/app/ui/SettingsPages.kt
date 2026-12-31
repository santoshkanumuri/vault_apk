package com.privatevault.app

/**
 * The names of the Settings pages. Settings opens on a page by name from many places (Help, search, the
 * Home banners, the file-picker resume, the Quick Settings tile), so the names stay as they were; the
 * title a page shows comes from its string resource. A name that a page no longer has (Cards and NFC)
 * opens the page that holds its setting now.
 */
internal object SettingsPages {
    const val SECURITY = "Security"
    const val LOCK_CODE = "Lock code"
    const val WAYS_BACK_IN = "Ways back in"
    const val RECOVERY_KIT = "Recovery Kit"
    const val CONFIRM_INTERVAL = "Confirm interval"
    const val AUTOFILL = "Autofill and codes"
    const val QUICK_COPY = "Quick copy"
    const val PASSKEYS = "Passkeys"
    const val DEVICES = "Android devices"
    const val WATCH = "Watch codes"
    const val BACKUP = "Backup and import"
    const val IMPORT = "Import"
    const val IMPORT_CODES = "Import authenticator codes"
    const val EXPORT = "Export"
    const val PASSWORD_TOOLS = "Password tools"
    const val RECENTLY_DELETED = "Recently deleted"
    const val APPEARANCE = "Appearance"
    const val HOME_LAYOUT = "Home and bottom bar"
    const val HELP = "Help"
    const val ABOUT = "About"
    const val CHECK_FOR_UPDATES = "Check for updates"
    const val SIGN_INS = "Sign-ins"
    const val WIDGET = "Home screen widget"

    /** Pages that were merged into another one. Confirm interval is a dialog on Lock & unlock now. */
    private val moved = mapOf("Cards and NFC" to AUTOFILL, CONFIRM_INTERVAL to SECURITY)

    /** The page to show for [page]: itself, or the page that holds its settings now. */
    fun canonical(page: String?): String? = page?.let { moved[it] ?: it }

    /** The page Back returns to from [page]; null is the Settings list. */
    fun parent(page: String?): String? = when (page) {
        IMPORT_CODES -> IMPORT
        CHECK_FOR_UPDATES -> ABOUT
        else -> null
    }
}
