package com.privatevault.app.autofill

import android.text.InputType
import org.junit.Assert.*
import org.junit.Test

class LoginFormClassifierTest {
    private fun login(vararg roots: FormNode, browser: Boolean = false) = classifyLoginForm(roots.toList(), browser)

    // ---- native apps -----------------------------------------------------------------------------------------------

    @Test fun nativeUsernameRecognizedByViewIdAlone() {
        val form = login(appScreen(appInput(0, idEntry = "login_username"), appInput(1, PASSWORD_INPUT, idEntry = "pass")))!!
        assertEquals(0, form.username); assertEquals(1, form.password)
        assertNull(form.otp); assertNull(form.origin); assertTrue(form.newPasswords.isEmpty()); assertFalse(form.embeddedWebView)
    }

    @Test fun nativeUsernameRecognizedByHintText() {
        assertEquals(0, login(appScreen(appInput(0, hint = "Email or phone"), appInput(1, PASSWORD_INPUT)))!!.username)
        assertEquals(0, login(appScreen(appInput(0, hint = "Enter your user ID"), appInput(1, PASSWORD_INPUT)))!!.username)
        assertEquals(0, login(appScreen(appInput(0, idEntry = "et_account_name"), appInput(1, PASSWORD_INPUT)))!!.username)
    }

    @Test fun nativeNegativeTokensVetoUsernameAndFallback() {
        listOf("confirm_email" to null, "search_login" to null, null to "Promo code", null to "First name", null to "Billing email",
            "login_password_box" to null).forEach { (entry, hint) ->
            val form = login(appScreen(appInput(0, idEntry = entry, hint = hint), appInput(1, PASSWORD_INPUT)))!!
            assertNull("$entry/$hint", form.username)
            assertEquals(1, form.password)
        }
        // An e-mail typed box named as a confirmation is not the account either.
        assertNull(login(appScreen(appInput(0, EMAIL_INPUT, idEntry = "confirm_email"), appInput(1, PASSWORD_INPUT)))!!.username)
        assertEquals(0, login(appScreen(appInput(0, EMAIL_INPUT), appInput(1, PASSWORD_INPUT)))!!.username)
    }

    @Test fun nativeUsernameNeedsPlainSingleLineText() {
        val multiline = TEXT_INPUT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        assertNull(login(appScreen(appInput(0, multiline, idEntry = "username"), appInput(1, PASSWORD_INPUT)))!!.username)
        assertNull(login(appScreen(appInput(0, InputType.TYPE_CLASS_NUMBER, idEntry = "username"), appInput(1, PASSWORD_INPUT)))!!.username)
        assertNull(login(appScreen(appInput(0, InputType.TYPE_CLASS_PHONE, idEntry = "username"), appInput(1, PASSWORD_INPUT)))!!.username)
    }

    @Test fun nativeExplicitOtherPurposeStopsTextGuessing() {
        val form = login(appScreen(appInput(0, idEntry = "username", hints = listOf("name")), appInput(1, PASSWORD_INPUT)))!!
        assertNull(form.username)
    }

    @Test fun lonePasswordFallsBackToNearestPrecedingTextInput() {
        val form = login(appScreen(appInput(0, idEntry = "field_one"), appInput(1, idEntry = "field_two", hint = "Enter ID"),
            appLabel("Password"), appInput(2, PASSWORD_INPUT)))!!
        assertEquals(1, form.username); assertEquals(2, form.password)
        // The guess is marked so a save asks the user to confirm the account name.
        assertTrue(form.usernameGuessed)
        assertFalse(login(appScreen(appInput(0, idEntry = "username"), appInput(1, PASSWORD_INPUT)))!!.usernameGuessed)
    }

    @Test fun fallbackNeverTakesServerOrWorkspaceBoxes() {
        listOf("server" to null, "workspace_url" to null, "et_domain" to null, null to "Company", null to "Host name", null to "Tenant ID")
            .forEach { (id, hint) ->
                val form = login(appScreen(appInput(0, idEntry = id, hint = hint), appInput(1, PASSWORD_INPUT)))!!
                assertNull("$id $hint", form.username)
            }
    }

    @Test fun fallbackSkipsInvisibleDisabledAndNonInputs() {
        val form = login(appScreen(appInput(0, idEntry = "field_one"), appInput(1, visible = false), appInput(2, enabled = false),
            appLabel("x"), appInput(3, PASSWORD_INPUT)))!!
        assertEquals(0, form.username)
    }

    @Test fun fallbackStopsAtNearestInputThatIsNotPlain() {
        // The nearest input is a phone box: do not look past it for something older.
        assertNull(login(appScreen(appInput(0, idEntry = "field_one"), appInput(1, InputType.TYPE_CLASS_PHONE),
            appInput(2, PASSWORD_INPUT)))!!.username)
        assertNull(login(appScreen(appInput(0, idEntry = "field_one"), appInput(1, TEXT_INPUT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME),
            appInput(2, PASSWORD_INPUT)))!!.username)
        assertNull(login(appScreen(appInput(0, idEntry = "field_one"), appInput(1, TEXT_INPUT or InputType.TYPE_TEXT_FLAG_MULTI_LINE),
            appInput(2, PASSWORD_INPUT)))!!.username)
    }

    @Test fun fallbackRefusesFieldsWithAnotherPurpose() {
        listOf(listOf("name"), listOf("tel"), listOf("address-line1"), listOf("cc-number"),
            listOf("postalCode")).forEach { hints ->
            assertNull("$hints", login(appScreen(appInput(0, hints = hints), appInput(1, PASSWORD_INPUT)))!!.username)
        }
        listOf("search_box", "coupon", "message", "comment_text").forEach { entry ->
            assertNull(entry, login(appScreen(appInput(0, idEntry = entry), appInput(1, PASSWORD_INPUT)))!!.username)
        }
    }

    @Test fun fallbackIsLimitedToTheSameWindow() {
        val form = login(appScreen(appInput(0, idEntry = "field_one")), appScreen(appInput(1, PASSWORD_INPUT)))!!
        assertNull(form.username); assertEquals(1, form.password)
    }

    @Test fun severalNativeCandidatesPickTheNearestBeforeThePassword() {
        val form = login(appScreen(appInput(0, idEntry = "email"), appInput(1, idEntry = "username"), appInput(2, PASSWORD_INPUT)))!!
        assertEquals(1, form.username)
    }

    @Test fun usernameAfterThePasswordIsUsedOnlyWhenUnique() {
        assertEquals(2, login(appScreen(appInput(0, PASSWORD_INPUT), appInput(2, idEntry = "username")))!!.username)
        assertNull(login(appScreen(appInput(0, PASSWORD_INPUT), appInput(1, idEntry = "username"), appInput(2, idEntry = "email")))!!.username)
    }

    @Test fun visiblePasswordVariationIsAPassword() {
        val visible = TEXT_INPUT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        val form = login(appScreen(appInput(0, idEntry = "username"), appInput(1, visible)))!!
        assertEquals(1, form.password); assertEquals(0, form.username)
    }

    @Test fun numericPinIsAPasswordOnlyInTheNumberClass() {
        val pin = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        assertEquals(0, login(appScreen(appInput(0, pin)))!!.password)
        // Flagged so a lone PIN screen gets no save prompt; a text password does not carry the flag.
        assertTrue(login(appScreen(appInput(0, pin)))!!.pinPassword)
        assertFalse(login(appScreen(appInput(0, PASSWORD_INPUT)))!!.pinPassword)
        // 0x10 is TEXT_VARIATION_URI in the text class.
        assertEquals(InputType.TYPE_NUMBER_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_URI)
        assertNull(login(appScreen(appInput(0, TEXT_INPUT or InputType.TYPE_TEXT_VARIATION_URI))))
        assertNull(login(appScreen(appInput(0, InputType.TYPE_CLASS_NUMBER))))
    }

    @Test fun webPasswordVariationIsStillAPassword() {
        assertEquals(0, login(appScreen(appInput(0, TEXT_INPUT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)))!!.password)
    }

    @Test fun nativeHintsAreMatchedCaseInsensitively() {
        val form = login(appScreen(appInput(0, hints = listOf("USERNAME")), appInput(1, hints = listOf("Password"))))!!
        assertEquals(0, form.username); assertEquals(1, form.password)
        assertEquals(0, login(appScreen(appInput(0, hints = listOf("CURRENT-PASSWORD"))))!!.password)
        assertEquals(0, login(appScreen(appInput(0, hints = listOf("2FAAPPOTPCODE"))))!!.otp)
    }

    @Test fun nativeNewPasswordHintIsAnAppSignUp() {
        // An app's own sign-up screen: its new password is offered for saving to the app (the form has no website).
        listOf("newPassword", "new-password", "NEWPASSWORD").forEach {
            val form = login(appScreen(appInput(0, EMAIL_INPUT, idEntry = "email"), appInput(1, PASSWORD_INPUT, hints = listOf(it))))
            assertEquals(it, listOf(1), form!!.newPasswords); assertNull(it, form.password); assertNull(it, form.origin)
            assertEquals(it, 0, form.username)
        }
        val account = login(appScreen(appInput(0, hints = listOf("newUsername")), appInput(1, PASSWORD_INPUT)))!!
        assertEquals(0, account.username); assertEquals(1, account.password)
        // An invisible node carrying the hint is no field, and no longer spoils the form.
        val hidden = login(appScreen(appInput(0, hints = listOf("newPassword"), visible = false), appInput(1, PASSWORD_INPUT)))!!
        assertEquals(1, hidden.password); assertTrue(hidden.newPasswords.isEmpty())
    }

    @Test fun nativeSignUpWithAConfirmationField() {
        // The usual shape of an app's sign-up: name, e-mail, password, and the password again.
        val byId = login(appScreen(appInput(0, idEntry = "full_name"), appInput(1, EMAIL_INPUT, idEntry = "email"),
            appInput(2, PASSWORD_INPUT, idEntry = "password"), appInput(3, PASSWORD_INPUT, idEntry = "confirm_password")))!!
        assertNull(byId.password); assertEquals(listOf(2, 3), byId.newPasswords); assertEquals(1, byId.username)
        listOf("et_confirm_password", "repeatPassword", "password_again", "password2", "etRePassword", "reenterPassword").forEach {
            val form = login(appScreen(appInput(0, PASSWORD_INPUT, idEntry = "password"), appInput(1, PASSWORD_INPUT, idEntry = it)))
            assertEquals(it, listOf(0, 1), form!!.newPasswords)
        }
        // Compose and cross-platform screens often have no resource id, only the hint shown in the field.
        val byHint = login(appScreen(appInput(0, EMAIL_INPUT, hint = "Email"), appInput(1, PASSWORD_INPUT, hint = "Create a password"),
            appInput(2, PASSWORD_INPUT, hint = "Re-enter password")))!!
        assertEquals(listOf(1, 2), byHint.newPasswords); assertEquals(0, byHint.username)
        val hinted = login(appScreen(appInput(0, PASSWORD_INPUT, hints = listOf("newPassword")),
            appInput(1, PASSWORD_INPUT, hints = listOf("newPassword"))))!!
        assertEquals(listOf(0, 1), hinted.newPasswords)
    }

    @Test fun nativeChangePasswordScreens() {
        val labelled = login(appScreen(appInput(0, PASSWORD_INPUT, idEntry = "current"), appInput(1, PASSWORD_INPUT, idEntry = "new")))!!
        assertEquals(0, labelled.password); assertEquals(listOf(1), labelled.newPasswords)
        val full = login(appScreen(appInput(0, PASSWORD_INPUT, hint = "Old password"), appInput(1, PASSWORD_INPUT, hint = "New password"),
            appInput(2, PASSWORD_INPUT, hint = "Confirm new password")))!!
        assertEquals(0, full.password); assertEquals(listOf(1, 2), full.newPasswords)
    }

    @Test fun nativeAppsNeverGuessBetweenUnnamedPasswordFields() {
        assertNull(login(appScreen(appInput(0, PASSWORD_INPUT), appInput(1, PASSWORD_INPUT))))
        assertNull(login(appScreen(appInput(0, PASSWORD_INPUT), appInput(1, PASSWORD_INPUT), appInput(2, PASSWORD_INPUT))))
        // A plain box beside one named only "new" could be an unlabelled change form.
        assertNull(login(appScreen(appInput(0, PASSWORD_INPUT, idEntry = "password"), appInput(1, PASSWORD_INPUT, idEntry = "new_password"))))
        // A lone field is the current password unless the app marks it as new.
        assertEquals(0, login(appScreen(appInput(0, PASSWORD_INPUT, idEntry = "new_password")))!!.password)
    }

    @Test fun nativeNewPasswordThenAnUnnamedRepeat() {
        val form = login(appScreen(appInput(0, EMAIL_INPUT), appInput(1, PASSWORD_INPUT, hints = listOf("newPassword")),
            appInput(2, PASSWORD_INPUT)))!!
        assertEquals(listOf(1, 2), form.newPasswords); assertNull(form.password); assertEquals(0, form.username)
        listOf("conf_password", "password_verification", "cpassword", "cPassword", "passconf").forEach {
            assertEquals(it, listOf(0, 1), login(appScreen(appInput(0, PASSWORD_INPUT, idEntry = "password"),
                appInput(1, PASSWORD_INPUT, idEntry = it)))!!.newPasswords)
        }
    }

    @Test fun wordsInsideOtherWordsAreNoConfirmation() {
        // A bank's second secret ("securePassword", "storePassword") is no repeat box, in an app or on a page.
        listOf("securePassword", "restorePassword", "storepassword").forEach {
            assertNull(it, login(appScreen(appInput(0, PASSWORD_INPUT, idEntry = "password"), appInput(1, PASSWORD_INPUT, idEntry = it))))
            assertNull(it, login(webPage(htmlForm(htmlInput(0, type = "password", name = "password"),
                htmlInput(1, type = "password", name = it))), browser = true))
        }
        // A label must name a password, and only a name may end in "2".
        assertNull(login(webPage(htmlForm(htmlInput(0, type = "password", name = "password"),
            htmlInput(1, type = "password", ariaLabel = "Verify with your PIN"))), browser = true))
        assertNull(login(appScreen(appInput(0, PASSWORD_INPUT, hint = "Password"), appInput(1, PASSWORD_INPUT, hint = "MPIN (step 2)"))))
        // A lone login box reads by its name and hint, never by its placeholder.
        assertEquals(0, login(webPage(htmlForm(htmlInput(0, type = "email"),
            htmlInput(1, type = "password", placeholder = "New password? Choose one"))), browser = true)!!.username)
        assertEquals(1, login(webPage(htmlForm(htmlInput(0, type = "email"),
            htmlInput(1, type = "password", placeholder = "New password? Choose one"))), browser = true)!!.password)
    }

    @Test fun confirmationLabelsInOtherLanguages() {
        listOf("Passwort wiederholen", "Repetir contraseña", "Confirmar contraseña", "Confirmez le mot de passe",
            "Ripeti la password", "Herhaal wachtwoord").forEach {
            assertEquals(it, listOf(1, 2), login(appScreen(appInput(0, EMAIL_INPUT), appInput(1, PASSWORD_INPUT, hint = "x"),
                appInput(2, PASSWORD_INPUT, hint = it)))!!.newPasswords)
        }
    }

    @Test fun mixedAppAndWebViewScreens() {
        // A native sign-up beside a WebView (an ad, say) is still the app's own sign-up.
        val native = login(appScreen(appInput(0, EMAIL_INPUT), appInput(1, PASSWORD_INPUT, hints = listOf("newPassword")),
            webPage(domain = "ads.example.com")))!!
        assertEquals(listOf(1), native.newPasswords); assertNull(native.origin)
        // A WebView page asking for a new password, even in a hidden box, still spoils the screen.
        assertNull(login(appScreen(appInput(0, EMAIL_INPUT), appInput(1, PASSWORD_INPUT),
            webPage(htmlForm(htmlInput(2, type = "password", autocomplete = "new-password", visible = false))))))
    }

    @Test fun theUnverifiedFallbackReadsANativeSignUpButTheServiceDropsIt() {
        // The service's loginAnswer gives such a page no suggestion and no save (LoginSavePlanTest).
        val form = classifyLoginForm(listOf(appScreen(appInput(0, PASSWORD_INPUT, hints = listOf("newPassword"), focused = true))),
            browser = false, lenient = true)!!
        assertEquals(listOf(0), form.newPasswords); assertNull(form.origin)
    }

    @Test fun anAppWebViewPageStillGetsOneCurrentPasswordAtMost() {
        assertNull(login(appScreen(webPage(htmlForm(htmlInput(0, type = "password", name = "password"),
            htmlInput(1, type = "password", name = "password_confirmation"))))))
    }

    @Test fun nativeUsernameWithoutPasswordIsNotAForm() {
        assertNull(login(appScreen(appInput(0, idEntry = "username"))))
        assertNull(login(appScreen(appInput(0, EMAIL_INPUT))))
    }

    @Test fun nativeOtpByHintAndByViewId() {
        val byHint = login(appScreen(appInput(0, InputType.TYPE_CLASS_NUMBER, hints = listOf("2faAppOTPCode"))))!!
        assertEquals(0, byHint.otp); assertNull(byHint.password)
        assertEquals(0, login(appScreen(appInput(0, InputType.TYPE_CLASS_NUMBER, idEntry = "et_otp")))!!.otp)
        assertEquals(0, login(appScreen(appInput(0, TEXT_INPUT, idEntry = "verification_code_input")))!!.otp)
        assertEquals(0, login(appScreen(appInput(0, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, idEntry = "totp")))!!.otp)
    }

    @Test fun nativeOtpIgnoresSmsHintsAndNegativeNames() {
        assertNull(login(appScreen(appInput(0, InputType.TYPE_CLASS_NUMBER, hints = listOf("smsOTPCode")))))
        assertNull(login(appScreen(appInput(0, InputType.TYPE_CLASS_NUMBER, hints = listOf("emailOTPCode")))))
        assertNull(login(appScreen(appInput(0, InputType.TYPE_CLASS_NUMBER, idEntry = "search_otp"))))
        assertNull(login(appScreen(appInput(0, InputType.TYPE_CLASS_NUMBER, idEntry = "promo_otp"))))
        assertNull(login(appScreen(appInput(0, TEXT_INPUT, idEntry = "otp", hints = listOf("postalCode")))))
    }

    @Test fun maskedNativeFieldsAreCodesOnlyWhenTheIdIsAWord() {
        val pin = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        listOf("et_otp", "etOtp", "otp", "totp_field", "two_factor", "etTwoFactor", "verification_code").forEach {
            assertEquals(it, 0, login(appScreen(appInput(0, pin, idEntry = it)))?.otp)
        }
        // "otp" hides inside these ids; a password-masked box with such an id is still a password.
        listOf("root_password", "hot_password", "pilot_pin", "etotp", "spotpicker").forEach {
            val form = login(appScreen(appInput(0, pin, idEntry = it)))!!
            assertNull(it, form.otp); assertEquals(it, 0, form.password)
        }
        // Unmasked boxes need the word too: "footprint" and "root_path" only contain the letters.
        assertEquals(0, login(appScreen(appInput(0, TEXT_INPUT, idEntry = "et_otp")))!!.otp)
        listOf("etotp", "footprint", "root_path").forEach { assertNull(it, login(appScreen(appInput(0, TEXT_INPUT, idEntry = it)))) }
    }

    @Test fun aFormWithACodeAndALoginFillsOneFactorAtATime() {
        // Outside the code field: the login, never the code.
        val login = login(appScreen(appInput(0, hints = listOf("2faAppOTPCode")), appInput(1, PASSWORD_INPUT)))!!
        assertEquals(1, login.password); assertNull(login.otp)
        // An app's account box and a code, with no password: not a sign-in Nuvori fills outside the code field.
        assertNull(login(appScreen(appInput(0, hints = listOf("2faAppOTPCode")), appInput(1, idEntry = "username"))))
        // In the code field: the code alone.
        val code = login(appScreen(appInput(0, hints = listOf("2faAppOTPCode"), focused = true), appInput(1, PASSWORD_INPUT)))!!
        assertEquals(0, code.otp); assertNull(code.password); assertNull(code.username)
        // autofill.me "login-totp": username, current password and one-time code in one web form.
        val page = { focus: Int -> webPage(htmlForm(htmlInput(0, autocomplete = "username", focused = focus == 0),
            htmlInput(1, type = "password", autocomplete = "current-password", focused = focus == 1),
            htmlInput(2, autocomplete = "one-time-code", focused = focus == 2))) }
        val web = login(page(0), browser = true)!!
        assertEquals(0, web.username); assertEquals(1, web.password); assertNull(web.otp)
        assertEquals(2, login(page(2), browser = true)!!.otp)
        // Two code fields in one form stay refused.
        assertNull(login(appScreen(appInput(0, hints = listOf("2faAppOTPCode")), appInput(1, hints = listOf("2faAppOTPCode")))))
    }

    @Test fun invisibleOrDisabledFieldsAreIgnored() {
        val form = login(appScreen(appInput(0, PASSWORD_INPUT, visible = false), appInput(1, PASSWORD_INPUT, enabled = false),
            appInput(2, PASSWORD_INPUT)))!!
        assertEquals(2, form.password)
        // A hidden parent hides its children.
        val hidden = FormNode(null, visible = false, children = listOf(appInput(0, PASSWORD_INPUT)))
        assertNull(login(appScreen(hidden)))
    }

    // ---- embedded web views ---------------------------------------------------------------------------------------

    @Test fun embeddedWebViewFormFillsWithoutAnOrigin() {
        val form = login(appScreen(webPage(htmlForm(htmlInput(0, autocomplete = "username"),
            htmlInput(1, type = "password", autocomplete = "current-password")), domain = "fill.dev")))!!
        assertEquals(0, form.username); assertEquals(1, form.password)
        assertTrue(form.embeddedWebView); assertNull(form.origin)
        // The one https site the WebView reported: a picker hint, never an origin.
        assertEquals("https://fill.dev", form.embeddedSite)
    }

    @Test fun embeddedSiteHintOnlyForOneHttpsSite() {
        val fields = htmlForm(htmlInput(0, autocomplete = "username"), htmlInput(1, type = "password"))
        assertEquals("https://accounts.example.com",
            login(appScreen(webPage(fields, domain = "accounts.example.com")))!!.embeddedSite)
        // Username-only and code steps carry it too.
        assertEquals("https://fill.dev", login(appScreen(webPage(htmlForm(htmlInput(0, name = "username")), domain = "fill.dev")))!!.embeddedSite)
        assertEquals("https://fill.dev", login(appScreen(webPage(htmlForm(htmlInput(0, name = "otp")), domain = "fill.dev")))!!.embeddedSite)
        // A site without a scheme is not an https site: still fills, with no hint.
        val schemeless = login(appScreen(FormNode(null, htmlTag = "html", webDomain = "fill.dev", webScheme = null,
            className = "android.webkit.WebView", children = listOf(fields))))!!
        assertNull(schemeless.embeddedSite); assertNull(schemeless.origin)
        // A schemeless second domain beside the https one: no single site, no hint.
        val mixed = login(appScreen(webPage(fields, domain = "fill.dev"), FormNode(null, webDomain = "other.dev", webScheme = null)))!!
        assertNull(mixed.embeddedSite)
        // A native screen has no hint and no origin.
        val native = login(appScreen(appInput(0, idEntry = "username"), appInput(1, PASSWORD_INPUT)))!!
        assertNull(native.embeddedSite); assertFalse(native.embeddedWebView)
        // A trusted browser gets an origin, never a hint.
        assertNull(login(webPage(fields), browser = true)!!.embeddedSite)
    }

    @Test fun embeddedWebViewWithTwoOriginsIsRefused() {
        val form = htmlForm(htmlInput(0, autocomplete = "username"), htmlInput(1, type = "password"))
        assertNull(login(appScreen(webPage(form, domain = "a.example.com"), webPage(domain = "b.example.com"))))
        assertNull(login(appScreen(webPage(form, domain = "fill.dev", scheme = "http"))))
    }

    @Test fun embeddedWebViewNewPasswordHintIsUnsafe() {
        assertNull(login(appScreen(webPage(htmlForm(htmlInput(0, type = "password", autocomplete = "new-password"))))))
    }

    @Test fun embeddedWebViewKeepsOnlyTheCredentialForm() {
        val form = login(appScreen(webPage(htmlForm(htmlInput(0, type = "email", name = "newsletter")),
            htmlForm(htmlInput(1, name = "username"), htmlInput(2, type = "password")))))!!
        assertEquals(1, form.username); assertEquals(2, form.password)
    }

    @Test fun embeddedWebViewUsernameOnlyNeedsOneCandidate() {
        assertEquals(0, login(appScreen(webPage(htmlForm(htmlInput(0, name = "username")))))!!.username)
        assertNull(login(appScreen(webPage(htmlForm(htmlInput(0, name = "username")), htmlForm(htmlInput(1, type = "email"))))))
    }

    // ---- trusted browsers ----------------------------------------------------------------------------------------

    @Test fun loginFormIsChosenOverASearchAndNewsletterForm() {
        val page = webPage(
            htmlForm(htmlInput(0, type = "search", name = "q")),
            htmlForm(htmlInput(1, type = "email", name = "newsletter")),
            htmlForm(htmlInput(2, name = "username"), htmlInput(3, type = "password", name = "password")))
        val form = login(page, browser = true)!!
        assertEquals(2, form.username); assertEquals(3, form.password)
        assertEquals("https://example.com", form.origin); assertFalse(form.embeddedWebView)
    }

    @Test fun nearbyFieldsOutsideTheCredentialFormAreNeverUsed() {
        val page = webPage(htmlInput(0, name = "username"), htmlForm(htmlInput(1, type = "password")))
        val form = login(page, browser = true)!!
        assertNull(form.username); assertEquals(1, form.password)
    }

    @Test fun twoFormsWithPasswordsAreResolvedByFocus() {
        fun page(focus: Int?) = webPage(
            htmlForm(htmlInput(0, name = "username", focused = focus == 0), htmlInput(1, type = "password", focused = focus == 1)),
            htmlForm(htmlInput(2, name = "email", focused = focus == 2), htmlInput(3, type = "password", name = "pw", focused = focus == 3)))
        assertNull(login(page(null), browser = true))
        login(page(1), browser = true)!!.let { assertEquals(0, it.username); assertEquals(1, it.password) }
        login(page(3), browser = true)!!.let { assertEquals(2, it.username); assertEquals(3, it.password) }
        // The focus may sit on the username box instead of the password box.
        login(page(2), browser = true)!!.let { assertEquals(2, it.username); assertEquals(3, it.password) }
        // Focus on something outside both forms decides nothing.
        assertNull(login(webPage(htmlInput(9, focused = true),
            htmlForm(htmlInput(1, type = "password")), htmlForm(htmlInput(3, type = "password"))), browser = true))
    }

    @Test fun passwordAndCodeFormsTogetherNeedFocus() {
        val unfocused = webPage(htmlForm(htmlInput(0, type = "password")), htmlForm(htmlInput(1, name = "otp")))
        assertNull(login(unfocused, browser = true))
        val focused = webPage(htmlForm(htmlInput(0, type = "password")), htmlForm(htmlInput(1, name = "otp", focused = true)))
        assertEquals(1, login(focused, browser = true)!!.otp)
    }

    @Test fun registrationIsRecognizedFromAConfirmationFieldName() {
        val form = login(webPage(htmlForm(htmlInput(0, type = "email", name = "email"),
            htmlInput(1, type = "password", name = "password"),
            htmlInput(2, type = "password", name = "password_confirmation"))), browser = true)!!
        assertNull(form.password); assertEquals(listOf(1, 2), form.newPasswords); assertEquals(0, form.username)
    }

    @Test fun registrationFromExplicitHintsAndEveryNewWord() {
        val explicit = login(webPage(htmlForm(htmlInput(0, type = "password", autocomplete = "new-password"),
            htmlInput(1, type = "password", autocomplete = "new-password"))), browser = true)!!
        assertEquals(listOf(0, 1), explicit.newPasswords); assertNull(explicit.password)
        listOf("confirm", "repeat_password", "retype", "verify_password", "password_again", "password2").forEach {
            val form = login(webPage(htmlForm(htmlInput(0, type = "password", name = "pw"), htmlInput(1, type = "password", name = it))), browser = true)
            assertEquals(it, listOf(0, 1), form!!.newPasswords)
        }
    }

    @Test fun changePasswordHasCurrentPlusTwoNew() {
        val labelled = login(webPage(htmlForm(htmlInput(0, type = "password", name = "current_password"),
            htmlInput(1, type = "password", name = "new_password"), htmlInput(2, type = "password", name = "confirm_new_password"))),
            browser = true)!!
        assertEquals(0, labelled.password); assertEquals(listOf(1, 2), labelled.newPasswords)
        val unlabelled = login(webPage(htmlForm(htmlInput(0, type = "password", name = "password"),
            htmlInput(1, type = "password", autocomplete = "new-password"), htmlInput(2, type = "password", name = "password_confirm"))),
            browser = true)!!
        assertEquals(0, unlabelled.password); assertEquals(listOf(1, 2), unlabelled.newPasswords)
        val hinted = login(webPage(htmlForm(htmlInput(0, type = "password", autocomplete = "current-password"),
            htmlInput(1, type = "password", autocomplete = "new-password"), htmlInput(2, type = "password", autocomplete = "new-password"))),
            browser = true)!!
        assertEquals(0, hinted.password); assertEquals(listOf(1, 2), hinted.newPasswords)
    }

    @Test fun currentPlusOneNewOnlyWhenTheFirstIsCurrent() {
        val form = login(webPage(htmlForm(htmlInput(0, type = "password", name = "old_password"),
            htmlInput(1, type = "password", name = "new_password"))), browser = true)!!
        assertEquals(0, form.password); assertEquals(listOf(1), form.newPasswords)
        val hinted = login(webPage(htmlForm(htmlInput(0, type = "password", autocomplete = "current-password"),
            htmlInput(1, type = "password", autocomplete = "new-password"))), browser = true)!!
        assertEquals(0, hinted.password); assertEquals(listOf(1), hinted.newPasswords)
        // A plain box beside one marked only "new" could be an unlabelled change form: never guess.
        assertNull(login(webPage(htmlForm(htmlInput(0, type = "password", name = "password"),
            htmlInput(1, type = "password", autocomplete = "new-password"))), browser = true))
        assertNull(login(webPage(htmlForm(htmlInput(0, type = "password", name = "pw"),
            htmlInput(1, type = "password", name = "newpass"))), browser = true))
    }

    @Test fun registrationIsRecognizedFromAConfirmationLabel() {
        // Many sign-up pages name no field: the placeholder or the aria-label says which box repeats the password.
        val byPlaceholder = login(webPage(htmlForm(htmlInput(0, type = "email"), htmlInput(1, type = "password", placeholder = "Password"),
            htmlInput(2, type = "password", placeholder = "Confirm password"))), browser = true)!!
        assertNull(byPlaceholder.password); assertEquals(listOf(1, 2), byPlaceholder.newPasswords); assertEquals(0, byPlaceholder.username)
        val byLabel = login(webPage(htmlForm(htmlInput(0, type = "password"),
            FormNode(1, htmlTag = "input", htmlAttributes = mapOf("type" to "password", "label" to "Confirm password"))
        )), browser = true)!!
        assertEquals(listOf(0, 1), byLabel.newPasswords)
        val byAriaLabel = login(webPage(htmlForm(htmlInput(0, type = "password"),
            htmlInput(1, type = "password", ariaLabel = "Re-enter your password"))), browser = true)!!
        assertEquals(listOf(0, 1), byAriaLabel.newPasswords)
        listOf("repassword", "reenter_password", "re-password").forEach {
            assertEquals(it, listOf(0, 1), login(webPage(htmlForm(htmlInput(0, type = "password", name = "password"),
                htmlInput(1, type = "password", name = it))), browser = true)!!.newPasswords)
        }
        val change = login(webPage(htmlForm(htmlInput(0, type = "password", name = "current_password"),
            htmlInput(1, type = "password", name = "new_password"), htmlInput(2, type = "password", placeholder = "Repeat new password"))),
            browser = true)!!
        assertEquals(0, change.password); assertEquals(listOf(1, 2), change.newPasswords)
        // Two password boxes with nothing to tell them apart stay unread.
        assertNull(login(webPage(htmlForm(htmlInput(0, type = "password"), htmlInput(1, type = "password"))), browser = true))
        assertNull(login(webPage(htmlForm(htmlInput(0, type = "password", placeholder = "Password"),
            htmlInput(1, type = "password", placeholder = "PIN"))), browser = true))
    }

    @Test fun aLoneNewPasswordFieldIsNew() {
        val hinted = login(webPage(htmlForm(htmlInput(0, type = "password", autocomplete = "new-password"))), browser = true)!!
        assertNull(hinted.password); assertEquals(listOf(0), hinted.newPasswords)
        val named = login(webPage(htmlForm(htmlInput(0, type = "password", name = "new_password"))), browser = true)!!
        assertEquals(listOf(0), named.newPasswords)
    }

    @Test fun ambiguousPasswordCombinationsAreRefused() {
        fun pw(id: Int, name: String) = htmlInput(id, type = "password", name = name)
        listOf(
            listOf(pw(0, "a"), pw(1, "b")),                                      // two unlabelled
            listOf(pw(0, "new_password"), pw(1, "b")),                          // new then unlabelled
            listOf(pw(0, "old_password"), pw(1, "current")),                    // two current
            listOf(pw(0, "a"), pw(1, "b"), pw(2, "c")),
            listOf(pw(0, "new_a"), pw(1, "new_b"), pw(2, "new_c")),
            listOf(pw(0, "a"), pw(1, "b"), pw(2, "new_c")),
            listOf(pw(0, "a"), pw(1, "new_b"), pw(2, "new_c"), pw(3, "new_d")),   // four
            listOf(pw(0, "a"), pw(1, "b"), pw(2, "c"), pw(3, "d")),
        ).forEach { fields -> assertNull(login(webPage(htmlForm(*fields.toTypedArray())), browser = true)) }
    }

    @Test fun nameBasedNewPasswordsNeverApplyOutsideTrustedBrowsers() {
        val form = webPage(htmlForm(htmlInput(0, type = "password", name = "password"), htmlInput(1, type = "password", name = "confirm_password")))
        assertNull(login(appScreen(form)))
        assertEquals(listOf(0, 1), login(form, browser = true)!!.newPasswords)
    }

    @Test fun browserRejectsUntrustedOriginsAndFramesWithoutAnOrigin() {
        val fields = htmlForm(htmlInput(0, name = "username"), htmlInput(1, type = "password"))
        assertNotNull(login(webPage(fields), browser = true))
        // A frame that reports no origin of its own never inherits the page's: its fields have none.
        assertNull(login(webPage(FormNode(null, htmlTag = "iframe", children = listOf(fields))), browser = true))
        assertNull(login(webPage(FormNode(null, htmlTag = "FRAME", children = listOf(fields))), browser = true))
        assertNull(login(webPage(fields, scheme = "http"), browser = true))
        assertNull(login(webPage(fields, domain = "localhost"), browser = true))
        assertNull(login(webPage(fields, domain = "user@evil.example"), browser = true))
        assertNull(login(FormNode(null, webDomain = "example.com", webScheme = null, children = listOf(fields)), browser = true))
    }

    // ---- frames in trusted browsers ------------------------------------------------------------------------------

    private fun frame(vararg children: FormNode, domain: String? = null, scheme: String? = "https", tag: String = "iframe") =
        FormNode(null, htmlTag = tag, webDomain = domain, webScheme = domain?.let { scheme }, children = children.toList())

    @Test fun frameAndNodesOfOtherOriginsWithoutFieldsAreIgnored() {
        val fields = htmlForm(htmlInput(0, name = "username"), htmlInput(1, type = "password"))
        listOf(
            webPage(fields, frame(domain = "ads.example.net")),                         // ad frame from another origin
            webPage(fields, frame()),                                                   // empty frame, no origin
            webPage(fields, frame(tag = "FRAME")),
            webPage(fields, frame(FormNode(null, htmlTag = "div"), domain = "tracker.example", scheme = "http")),
            webPage(fields, webSchemeless()),
            webPage(fields, webPage(domain = "other.example.com")),
            webPage(fields, webPage(domain = "login.example.com")),
        ).forEach { page ->
            val form = login(page, browser = true)!!
            assertEquals(0, form.username); assertEquals(1, form.password)
            // An https subdomain is a different origin, never a suffix match: the page origin stays exact.
            assertEquals("https://example.com", form.origin); assertNull(form.embeddedSite)
        }
    }

    @Test fun loginInsideACrossOriginFrameUsesTheFrameOrigin() {
        val page = webPage(htmlForm(htmlInput(9, type = "search", name = "q")),
            frame(htmlForm(htmlInput(0, autocomplete = "username"), htmlInput(1, type = "password")), domain = "login.idp.example"))
        val form = login(page, browser = true)!!
        assertEquals(0, form.username); assertEquals(1, form.password)
        assertEquals("https://login.idp.example", form.origin)
        // A frame's own nested frames keep their own origin too.
        val nested = webPage(frame(frame(htmlForm(htmlInput(0, type = "password")), domain = "b.example"), domain = "a.example"))
        assertEquals("https://b.example", login(nested, browser = true)!!.origin)
    }

    @Test fun roleFieldsOfOneGroupInTwoOriginsAreRefused() {
        // A frame inside the page's form: the account box is the page's, the password box is the frame's.
        val page = webPage(htmlForm(htmlInput(0, autocomplete = "username"),
            frame(htmlInput(1, type = "password"), domain = "other.example")))
        assertNull(login(page, browser = true))
        // Loose fields of one window share a group, whichever document holds them.
        val loose = webPage(htmlInput(0, name = "username"), frame(htmlInput(1, type = "password"), domain = "other.example"))
        assertNull(login(loose, browser = true))
    }

    @Test fun credentialGroupsInTwoOriginsNeedFocus() {
        fun page(focus: Int?) = webPage(htmlForm(htmlInput(0, name = "username", focused = focus == 0),
            htmlInput(1, type = "password", focused = focus == 1)),
            frame(htmlForm(htmlInput(2, name = "email", focused = focus == 2), htmlInput(3, type = "password", focused = focus == 3)),
                domain = "widget.example"))
        assertNull(login(page(null), browser = true))
        login(page(1), browser = true)!!.let { assertEquals(1, it.password); assertEquals("https://example.com", it.origin) }
        login(page(2), browser = true)!!.let {
            assertEquals(2, it.username); assertEquals(3, it.password); assertEquals("https://widget.example", it.origin)
        }
    }

    @Test fun nonHttpsFrameWithCredentialFieldsIsRefused() {
        val fields = htmlForm(htmlInput(0, name = "username"), htmlInput(1, type = "password"))
        assertNull(login(webPage(frame(fields, domain = "login.example", scheme = "http")), browser = true))
        assertNull(login(webPage(frame(fields, domain = "login.example", scheme = null)), browser = true))
        // Credential fields elsewhere on the page do not rescue a credential field in an http frame.
        assertNull(login(webPage(fields, frame(htmlForm(htmlInput(2, type = "password")), domain = "x.example", scheme = "http")),
            browser = true))
        // Nothing under an http document fills, even an https frame it embeds.
        assertNull(login(webPage(frame(fields, domain = "login.example"), scheme = "http"), browser = true))
    }

    @Test fun framesInsideAnAppWebViewStayUnsafe() {
        val fields = htmlForm(htmlInput(0, autocomplete = "username"), htmlInput(1, type = "password"))
        assertNull(login(appScreen(webPage(fields, frame(domain = "ads.example.net")))))
        assertNull(login(appScreen(webPage(frame(fields, domain = "example.com")))))
        assertNull(login(appScreen(webPage(fields, frame()))))
    }

    private fun webSchemeless() = FormNode(null, webDomain = "example.com", webScheme = null)

    @Test fun browserNeedsExactlyOneOriginAndCredentialsInsideIt() {
        val fields = htmlForm(htmlInput(0, name = "username"), htmlInput(1, type = "password"))
        assertNull(login(FormNode(null, children = listOf(fields)), browser = true))
        val outside = FormNode(null, children = listOf(webPage(htmlForm(htmlInput(0, type = "password"))),
            htmlForm(htmlInput(1, type = "password"))))
        assertNull(login(outside, browser = true))
    }

    @Test fun unsafeFormsStayUnsafeWhateverThePageHolds() {
        val fields = htmlForm(htmlInput(0, name = "username"), htmlInput(1, type = "password"))
        val tooDeep = (0..40).fold(htmlInput(2, name = "x")) { inner, _ -> FormNode(null, children = listOf(inner)) }
        assertNull(login(webPage(fields, tooDeep), browser = true))
        val wide = (0 until 1998).map { FormNode(null) }
        assertNotNull(login(webPage(fields, *wide.toTypedArray().copyOfRange(0, 1990)), browser = true))
        assertNull(login(webPage(fields, *wide.toTypedArray()), browser = true))
    }

    @Test fun depthBoundIsFortyLevels() {
        fun nest(levels: Int) = (1..levels).fold(htmlInput(0, type = "password")) { inner, _ -> FormNode(null, children = listOf(inner)) }
        // The page root is depth 0, so a field nested N levels below it sits at depth N + 1.
        assertNotNull(login(webPage(nest(39)), browser = true))
        assertNull(login(webPage(nest(40)), browser = true))
    }

    @Test fun cardFieldsAreNeverLoginFields() {
        assertNull(login(webPage(htmlForm(htmlInput(0, type = "password", name = "cvv", autocomplete = "cc-csc"))), browser = true))
        assertNull(login(webPage(htmlForm(htmlInput(0, type = "tel", name = "otp", autocomplete = "cc-number"))), browser = true))
        assertNull(login(appScreen(appInput(0, PASSWORD_INPUT, hints = listOf("creditCardSecurityCode")))))
        // A card box on the same page does not disturb a real login form.
        val form = login(webPage(htmlForm(htmlInput(0, name = "username"), htmlInput(1, type = "password"),
            htmlInput(2, type = "password", autocomplete = "cc-csc"))), browser = true)!!
        assertEquals(1, form.password)
    }

    @Test fun hiddenInputsNeverCount() {
        assertNull(login(webPage(htmlForm(htmlInput(0, type = "hidden", name = "password", autocomplete = "current-password"))), browser = true))
        assertNull(login(webPage(htmlForm(htmlInput(0, type = "hidden", name = "otp"))), browser = true))
        assertNull(login(webPage(htmlForm(htmlInput(0, type = "hidden", name = "username"))), browser = true))
        val form = login(webPage(htmlForm(htmlInput(0, name = "username"), htmlInput(1, type = "hidden", name = "token"),
            htmlInput(2, type = "password"))), browser = true)!!
        assertEquals(0, form.username); assertEquals(2, form.password)
    }

    @Test fun browserOtpByExactNames() {
        listOf("otp", "totp", "otp_code", "TOTP-code", "one_time_code", "one-time-password", "two_factor", "twoFactorCode", "2fa",
            "2fa_code", "mfa", "mfa-code", "auth_code", "authenticationCode", "authenticator_code", "verification_code",
            "approvals_code").forEach {
            val form = login(webPage(htmlForm(htmlInput(0, name = it))), browser = true)
            assertEquals(it, 0, form?.otp)
        }
        assertEquals(0, login(webPage(htmlForm(htmlInput(0, name = "x", elementId = "otp", type = "tel"))), browser = true)!!.otp)
        assertEquals(0, login(webPage(htmlForm(htmlInput(0, name = "x", autocomplete = "one-time-code"))), browser = true)!!.otp)
        assertEquals(0, login(webPage(htmlForm(htmlInput(0, name = "x", autocomplete = "ONE-TIME-CODE"))), browser = true)!!.otp)
    }

    @Test fun browserOtpIsNotGuessedFromSimilarNames() {
        listOf("code", "otp_token_hint", "promo_code", "search", "zip", "email_otp_sent", "sms_code").forEach {
            assertNull(it, login(webPage(htmlForm(htmlInput(0, name = it))), browser = true))
        }
        // Explicit purposes win over the name.
        assertNull(login(webPage(htmlForm(htmlInput(0, name = "otp", autocomplete = "postal-code"))), browser = true))
        assertNull(login(webPage(htmlForm(htmlInput(0, name = "otp", type = "checkbox"))), browser = true))
        assertNull(login(webPage(htmlForm(htmlInput(0, name = "x", hints = listOf("smsOTPCode")))), browser = true))
    }

    @Test fun maskedCodeBoxNamedOtpIsACode() {
        assertEquals(0, login(webPage(htmlForm(htmlInput(0, type = "password", name = "otp"))), browser = true)!!.otp)
        // ... but an explicit password hint still makes it a password.
        assertEquals(0, login(webPage(htmlForm(htmlInput(0, type = "password", name = "otp", autocomplete = "current-password"))),
            browser = true)!!.password)
    }

    @Test fun browserOtpBesideAPasswordFillsThePasswordOutsideTheCodeField() {
        val password = login(webPage(htmlForm(htmlInput(0, name = "otp"), htmlInput(1, type = "password"))), browser = true)!!
        assertEquals(1, password.password); assertNull(password.otp)
        // An account box and a code with no password: nothing outside the code field.
        assertNull(login(webPage(htmlForm(htmlInput(0, name = "username"), htmlInput(1, name = "otp"))), browser = true))
        // A reset form (code from an e-mail, then a new password): the new password, never the code.
        val reset = login(webPage(htmlForm(htmlInput(0, name = "otp"), htmlInput(1, type = "password", autocomplete = "new-password"))), browser = true)!!
        assertEquals(listOf(1), reset.newPasswords); assertNull(reset.otp)
        // A different, unfocused-irrelevant form with an e-mail field does not block a code screen.
        val form = login(webPage(htmlForm(htmlInput(0, type = "email", name = "newsletter")), htmlForm(htmlInput(1, name = "otp"))), browser = true)!!
        assertEquals(1, form.otp)
    }

    @Test fun twoCodeFieldsInOneFormAreRefused() {
        assertNull(login(webPage(htmlForm(htmlInput(0, name = "otp"), htmlInput(1, name = "totp"))), browser = true))
    }

    @Test fun browserUsernameNamesAndCaseInsensitiveHints() {
        listOf("user", "loginid", "login_name", "accountName", "account", "username_or_email", "emailOrUsername", "email-or-phone",
            "phoneOrEmail", "identifier", "signin_id", "j_username", "session[username_or_email]").forEach {
            val form = login(webPage(htmlForm(htmlInput(0, name = it), htmlInput(1, type = "password"))), browser = true)
            assertEquals(it, 0, form!!.username)
        }
        val hinted = login(webPage(htmlForm(htmlInput(0, autocomplete = "Username"), htmlInput(1, type = "password", autocomplete = "Current-Password"))),
            browser = true)!!
        assertEquals(0, hinted.username); assertEquals(1, hinted.password)
        val qualified = login(webPage(htmlForm(htmlInput(0, autocomplete = "section-login username webauthn"),
            htmlInput(1, type = "password", autocomplete = "section-login current-password webauthn"))), browser = true)!!
        assertEquals(0, qualified.username); assertEquals(1, qualified.password)
    }

    @Test fun nonAccountNamesAreNotUsernames() {
        listOf("billing_email", "username_confirmation", "name", "firstname", "search", "coupon", "city").forEach {
            val form = login(webPage(htmlForm(htmlInput(9, name = it), htmlInput(1, type = "password", name = "pass"))), browser = true)
            // The nearest-input fallback must also refuse these: they name another purpose.
            assertNull(it, form!!.username)
        }
        // Many sites sign in with a phone number, so the fallback accepts that box (shared with the extension).
        val phone = login(webPage(htmlForm(htmlInput(9, name = "phone"), htmlInput(1, type = "password", name = "pass"))), browser = true)
        assertEquals(9, phone!!.username)
    }

    @Test fun severalBrowserCandidatesPickTheNearestBeforeThePassword() {
        val form = login(webPage(htmlForm(htmlInput(0, name = "username"), htmlInput(1, type = "email"), htmlInput(2, type = "password"))),
            browser = true)!!
        assertEquals(1, form.username)
        val after = login(webPage(htmlForm(htmlInput(2, type = "password"), htmlInput(0, name = "username"), htmlInput(1, type = "email"))),
            browser = true)!!
        assertNull(after.username)
    }

    @Test fun browserFallbackUsesTheNearestPlainInputInTheSameForm() {
        val form = login(webPage(htmlForm(htmlInput(0, name = "email_field_x", type = "text"), htmlInput(1, name = "uid_field", type = "text"),
            htmlInput(2, type = "password"))), browser = true)!!
        assertEquals(1, form.username)
        // The nearest input is a search box, so there is no fallback at all.
        assertNull(login(webPage(htmlForm(htmlInput(0, name = "uid_field"), htmlInput(1, type = "search", name = "q"),
            htmlInput(2, type = "password"))), browser = true)!!.username)
        // Another form's field never counts.
        assertNull(login(webPage(htmlForm(htmlInput(0, name = "uid_field")), htmlForm(htmlInput(2, type = "password"))), browser = true)!!.username)
        // A field with its own purpose is not guessed to be the account.
        assertNull(login(webPage(htmlForm(htmlInput(0, name = "uid_field", autocomplete = "tel"), htmlInput(2, type = "password"))),
            browser = true)!!.username)
        assertNull(login(webPage(htmlForm(htmlInput(0, name = "uid_field", type = "tel"), htmlInput(2, type = "password"))),
            browser = true)!!.username)
        assertNull(login(webPage(htmlForm(htmlInput(0, name = "uid_field", placeholder = "Search"), htmlInput(2, type = "password"))),
            browser = true)!!.username)
    }

    @Test fun fieldsSplitAcrossTwoOriginsAreNeverCombined() {
        val page = FormNode(null, children = listOf(
            webPage(htmlInput(0, name = "uid_field"), domain = "other.example.com"),
            webPage(htmlInput(1, type = "password"))))
        // The password fills for its own origin; the other origin's box is never taken as its account.
        val form = login(page, browser = true)!!
        assertNull(form.username); assertEquals(1, form.password); assertEquals("https://example.com", form.origin)
    }

    @Test fun fallbackIsSkippedWhenThereIsMoreThanOnePassword() {
        val form = login(webPage(htmlForm(htmlInput(0, name = "uid_field"), htmlInput(1, type = "password", name = "password"),
            htmlInput(2, type = "password", name = "password_confirm"))), browser = true)!!
        assertNull(form.username); assertEquals(listOf(1, 2), form.newPasswords)
    }

    @Test fun browserUsernameOnlyStepNeedsExactlyOneCandidate() {
        val one = login(webPage(htmlForm(htmlInput(0, name = "username"))), browser = true)!!
        assertEquals(0, one.username); assertNull(one.password)
        assertNull(login(webPage(htmlForm(htmlInput(0, name = "username"), htmlInput(1, name = "email"))), browser = true))
        assertNull(login(webPage(htmlForm(htmlInput(0, name = "q", type = "search"))), browser = true))
        // A text box with no name is not guessed in the absence of a password.
        assertNull(login(webPage(htmlForm(htmlInput(0, name = "uid_field"))), browser = true))
    }

    @Test fun browserUsernameStepIgnoresHiddenCopiesAndFollowsFocus() {
        // autofill.me "login-duplicate-username": the visible email box and a hidden j_username copy for the next step.
        val hidden = FormNode(1, htmlTag = "input", htmlAttributes = mapOf("type" to "text", "name" to "j_username",
            "autocomplete" to "username", "hidden" to ""))
        val step = login(webPage(htmlForm(htmlInput(0, type = "email", name = "email", autocomplete = "username")), htmlForm(hidden)),
            browser = true)!!
        assertEquals(0, step.username); assertNull(step.password)
        // Two visible account boxes: the one the user is in, never a guess.
        assertEquals(1, login(webPage(htmlForm(htmlInput(0, name = "username"), htmlInput(1, name = "email", focused = true))),
            browser = true)!!.username)
        assertNull(login(webPage(htmlForm(htmlInput(0, name = "username"), htmlInput(1, name = "email"))), browser = true))
    }

    @Test fun browserFieldsWithoutExactIdentificationAreIgnored() {
        assertNull(login(webPage(htmlForm(htmlInput(0, type = "text", name = "firstname"))), browser = true))
        assertNull(login(webPage(htmlForm(htmlInput(0, type = "checkbox", name = "remember"), htmlInput(1, type = "submit"))), browser = true))
    }

    @Test fun passwordFieldInputTypesCountInsideWebViews() {
        assertEquals(0, login(webPage(htmlForm(htmlInput(0, type = null, inputType = PASSWORD_INPUT))), browser = true)!!.password)
    }

    @Test fun emptyOrFieldlessStructuresAreNotForms() {
        assertNull(login())
        assertNull(login(appScreen(appLabel("hello"))))
        assertNull(login(webPage(), browser = true))
    }

    @Test fun fieldsWithoutAutofillIdsAreSkipped() {
        val noId = FormNode(null, inputType = PASSWORD_INPUT)
        assertNull(login(appScreen(noId)))
    }

    // ---- "unverified" fallback: offered where the user is, never with an origin ------------------------------------

    private fun lenient(vararg roots: FormNode) = classifyLoginForm(roots.toList(), browser = false, lenient = true)

    @Test fun theFallbackFillsANonHttpsPageOrAFrameOnlyWhereTheUserIs() {
        val focusedForm = { focus: Boolean -> htmlForm(htmlInput(0, name = "username", focused = focus), htmlInput(1, type = "password")) }
        // A router's admin page (http): nothing verified, but the user is in the username field.
        assertNull(login(webPage(focusedForm(true), scheme = "http"), browser = true))
        val http = lenient(webPage(focusedForm(true), scheme = "http"))!!
        assertEquals(0, http.username); assertEquals(1, http.password)
        assertNull("never an origin", http.origin)
        // A WebView with a sign-in frame: refused for an app, offered by the fallback.
        val framed = appScreen(webPage(frame(focusedForm(true), domain = "login.example")))
        assertNull(login(framed))
        assertEquals(1, lenient(framed)!!.password)
        assertNull(lenient(framed)!!.origin)
        // Not in the form: nothing.
        assertNull(lenient(webPage(focusedForm(false), scheme = "http")))
        assertNull(lenient(appScreen(webPage(frame(focusedForm(false), domain = "login.example")))))
    }

    @Test fun theFallbackNeverRunsAsABrowserAndStillRefusesNewPasswordsAndMixedFactors() {
        val page = webPage(htmlForm(htmlInput(0, name = "username", focused = true), htmlInput(1, type = "password")), scheme = "http")
        assertNull(classifyLoginForm(listOf(page), browser = true, lenient = true))
        assertNull(lenient(webPage(htmlForm(htmlInput(0, name = "username", focused = true), htmlInput(1, type = "password", autocomplete = "new-password")), scheme = "http")))
        assertNull(lenient(webPage(htmlForm(htmlInput(0, type = "password", focused = true), htmlInput(1, autocomplete = "one-time-code")), scheme = "http")))
    }

    @Test fun anIdentifierStepFallbackNeedsTheFocusOnIt() {
        assertEquals(0, lenient(webPage(htmlInput(0, autocomplete = "username", focused = true), scheme = "http"))!!.username)
        assertNull(lenient(webPage(htmlInput(0, autocomplete = "username"), scheme = "http")))
    }
}
