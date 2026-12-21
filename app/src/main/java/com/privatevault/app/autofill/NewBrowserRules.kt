package com.privatevault.app.autofill

/**
 * "Brave is new on this phone" (FILL-1). After an unlock, a browser from [thirdPartyModeBrowsers] that Nuvori hasn't
 * announced yet, and that fills with its own autofill (its "Autofill using another service" is off), gets one
 * dismissible prompt that opens its own setting. Once per browser; after that it lives in Settings > Autofill.
 * Device-local: the announced packages stay on this phone and nothing syncs. Pure, so the JVM tests run it.
 */
internal object NewBrowserRules {
    /** What one check decided: the browser to prompt for (recorded when the prompt shows), and those to record now. */
    data class Decision(val prompt: String?, val record: Set<String>)

    /**
     * The installed browsers worth asking about. [announced] is null before the first check: then none, as every
     * browser already on the phone is recorded quietly ([firstRun]) and only browsers installed later get a prompt.
     */
    fun candidates(installed: List<String>, announced: Set<String>?): List<String> =
        if (announced == null) emptyList() else installed.filter { it !in announced }

    /** The first check records the browsers already installed, without a prompt. */
    fun firstRun(installed: List<String>): Set<String> = installed.toSet()

    /**
     * [answers]: each candidate's setting, in [thirdPartyModeBrowsers] order. [verified]: Nuvori trusts its signing
     * certificate. [canOpen]: its autofill settings page can be opened.
     * - Off (fills with its own autofill), verified and openable: the first one gets the prompt.
     * - Already using Android Autofill, or off but unverified (Chrome Beta) or not openable: recorded quietly.
     * - Can't tell: nothing yet; the next unlock asks again.
     */
    fun decide(answers: List<Pair<String, BrowserAutofillMode>>, verified: (String) -> Boolean, canOpen: (String) -> Boolean): Decision {
        var prompt: String? = null
        val record = LinkedHashSet<String>()
        for ((pkg, mode) in answers) when (mode) {
            BrowserAutofillMode.ANDROID_AUTOFILL -> record += pkg
            BrowserAutofillMode.BROWSER_OWN ->
                if (!verified(pkg) || !canOpen(pkg)) record += pkg
                else if (prompt == null) prompt = pkg
            BrowserAutofillMode.UNKNOWN -> Unit
        }
        return Decision(prompt, record)
    }
}
