package com.privatevault.app.security

import java.util.Locale

/**
 * Which site a login belongs to for Password health's "different sites": the registrable domain of its website read
 * by the shared matching rule ([loginSiteOrigin]: https as typed, http as its https origin, a bare host given https),
 * so `http://example.com`, `https://example.com` and `https://www.example.com` are one site. A login without a usable
 * website goes by its name. Unlike [loginSiteKey] (Most used badges), an http website counts, so one login saved on
 * both http and https is not "reused".
 */
internal fun healthSiteKey(website: String, title: String): String =
    loginSiteOrigin(website)?.let(::registrableDomain) ?: ("name:" + title.trim().lowercase(Locale.ROOT))
