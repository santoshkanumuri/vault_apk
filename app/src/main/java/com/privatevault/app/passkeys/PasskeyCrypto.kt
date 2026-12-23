package com.privatevault.app.passkeys

import com.privatevault.app.data.VaultPasskey
import com.privatevault.app.security.httpsOrigin
import com.webauthn4j.converter.AttestationObjectConverter
import com.webauthn4j.converter.AuthenticatorDataConverter
import com.webauthn4j.converter.util.ObjectConverter
import com.webauthn4j.data.attestation.AttestationObject
import com.webauthn4j.data.attestation.authenticator.*
import com.webauthn4j.data.attestation.statement.NoneAttestationStatement
import com.webauthn4j.data.extension.authenticator.RegistrationExtensionAuthenticatorOutput
import com.webauthn4j.data.extension.authenticator.AuthenticationExtensionAuthenticatorOutput
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.*
import java.security.interfaces.ECPublicKey
import java.security.interfaces.ECPrivateKey
import java.security.spec.*
import java.util.Base64

/** ES256 resident credentials. WebAuthn4J encodes authenticator/attestation data; JCA generates and signs keys. */
internal object PasskeyCrypto {
    private val converter = ObjectConverter()
    fun encode(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    fun decode(value: String): ByteArray {
        require(value.length <= 8192 && value.matches(Regex("[A-Za-z0-9_-]+")))
        return Base64.getUrlDecoder().decode(value).also { require(encode(it) == value) }
    }
    /**
     * A base64url value from a website or app. WebAuthn JSON has no padding, but some servers add it, and Google's
     * provider accepts it; so padding ("=" or "==") is allowed here. Stored values still use [decode].
     */
    fun decodeRequest(value: String): ByteArray = decode(value.removeSuffix("==").removeSuffix("="))
    /** The same credential ID with or without padding. */
    private fun sameId(requested: String, stored: String) = requested.trimEnd('=') == stored
    fun request(json: String, origin: String, create: Boolean): JSONObject {
        require(json.length <= 65536) { "The request is too large" }
        require(httpsOrigin(origin) == origin || origin.matches(Regex("android:apk-key-hash:[A-Za-z0-9_-]{43}"))) {
            "The requesting app or website couldn't be identified"
        }
        val input = JSONObject(json)
        require(runCatching { decodeRequest(input.getString("challenge")).size in 16..1024 }.getOrDefault(false)) {
            "The challenge is missing or not valid"
        }
        val rp = (if (create) input.optJSONObject("rp")?.optString("id") else input.optString("rpId")).orEmpty()
        require(rp.isNotEmpty()) { "The request doesn't name a website (RP ID)" }
        // Which callers may use this RP ID (origin under it, related origins, Digital Asset Links for apps) is
        // checked before this, by passkeyOrigin / PasskeyCallerCheck; here only the RP ID's shape.
        require(httpsOrigin("https://$rp") == "https://$rp") { "The website ($rp) isn't a valid site name" }
        if (create) {
            val algorithms = input.optJSONArray("pubKeyCredParams") ?: org.json.JSONArray()
            require((0 until algorithms.length()).any { algorithms.optJSONObject(it)?.let { p -> p.optString("type") == "public-key" && p.optInt("alg") == -7 } == true }) {
                "The site doesn't accept ES256 keys, the only kind Nuvori makes"
            }
            val user = input.optJSONObject("user")
            require(user != null && runCatching { decodeRequest(user.getString("id")).size in 1..64 }.getOrDefault(false)) {
                "The user ID is missing or longer than 64 bytes"
            }
            // WebAuthn allows an empty account name; Nuvori shows the display name or the site instead.
            require(user.optString("name").length <= 1024) { "The account name is too long" }
            require(input.optString("attestation", "none") in setOf("none", "indirect", "direct")) {
                "Enterprise attestation is not supported"
            }
        }
        return input
    }
    fun matches(key: VaultPasskey, input: JSONObject): Boolean {
        if (key.rpId != input.getString("rpId")) return false
        val allowed = input.optJSONArray("allowCredentials") ?: return true
        return allowed.length() == 0 || (0 until allowed.length()).any {
            allowed.getJSONObject(it).let { item -> item.optString("type") == "public-key" && sameId(item.optString("id"), key.id) }
        }
    }
    fun excluded(key: VaultPasskey, input: JSONObject): Boolean {
        val excluded = input.optJSONArray("excludeCredentials") ?: return false
        return key.rpId == input.getJSONObject("rp").getString("id") && (0 until excluded.length()).any {
            sameId(excluded.getJSONObject(it).optString("id"), key.id)
        }
    }
    /** clientDataJSON carries the challenge as unpadded base64url, as browsers send it. */
    private fun clientData(input: JSONObject, origin: String, create: Boolean) = JSONObject()
        .put("type", if (create) "webauthn.create" else "webauthn.get").put("challenge", encode(decodeRequest(input.getString("challenge"))))
        .put("origin", origin).put("crossOrigin", false).toString().toByteArray()
    fun create(input: JSONObject, origin: String, clientHash: ByteArray?): Pair<VaultPasskey, String> {
        request(input.toString(), origin, true)
        require(clientHash == null || clientHash.size == 32)
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val id = ByteArray(32).also(SecureRandom()::nextBytes)
        val user = input.getJSONObject("user")
        val rpId = input.getJSONObject("rp").getString("id")
        val name = user.optString("name").trim().ifEmpty { user.optString("displayName").trim().ifEmpty { rpId } }.take(1024)
        // The user handle is stored unpadded, as passkeys from other providers are.
        val key = VaultPasskey(encode(id), rpId, encode(decodeRequest(user.getString("id"))), name,
            user.optString("displayName").trim().ifEmpty { name }.take(1024), encode(pair.private.encoded), encode(pair.public.encoded))
        val attested = AttestedCredentialData(AAGUID.ZERO, id, EC2COSEKey.create(pair.public as ECPublicKey,
            com.webauthn4j.data.attestation.statement.COSEAlgorithmIdentifier.ES256))
        // UP + UV + backup eligible + attested credential. No signature counter, safe across restored copies.
        val data = AuthenticatorData<RegistrationExtensionAuthenticatorOutput>(sha256(key.rpId.toByteArray()), 0x4d.toByte(), 0, attested)
        val bytes = AttestationObjectConverter(converter).convertToBytes(AttestationObject(data, NoneAttestationStatement()))
        val response = JSONObject().put("clientDataJSON", if (clientHash == null) encode(clientData(input, origin, true)) else encode("{}".toByteArray()))
            .put("attestationObject", encode(bytes)).put("transports", JSONArray().put("internal"))
            .put("publicKeyAlgorithm", -7).put("publicKey", key.publicKey)
            .put("authenticatorData", encode(AuthenticatorDataConverter(converter).convert(data)))
        val extensions = JSONObject()
        if (input.optJSONObject("extensions")?.optBoolean("credProps") == true) extensions.put("credProps", JSONObject().put("rk", true))
        return key to credential(key.id, response).put("clientExtensionResults", extensions).toString()
    }
    fun sign(key: VaultPasskey, input: JSONObject, origin: String, clientHash: ByteArray?): String {
        request(input.toString(), origin, false)
        require(matches(key, input) && (clientHash == null || clientHash.size == 32))
        val client = clientData(input, origin, false)
        val data = AuthenticatorData<AuthenticationExtensionAuthenticatorOutput>(sha256(key.rpId.toByteArray()), 0x0d.toByte(), 0)
        val auth = AuthenticatorDataConverter(converter).convert(data)
        val privateBytes = decode(key.privateKey)
        val signature = try {
            Signature.getInstance("SHA256withECDSA").run {
                initSign(KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(privateBytes)))
                update(auth); update(clientHash ?: sha256(client)); sign()
            }
        } finally { privateBytes.fill(0) }
        return credential(key.id, JSONObject().put("clientDataJSON", if (clientHash == null) encode(client) else encode("{}".toByteArray()))
            .put("authenticatorData", encode(auth)).put("signature", encode(signature)).put("userHandle", key.userHandle)).toString()
    }
    fun validateStored(key: VaultPasskey) {
        require(httpsOrigin("https://${key.rpId}") == "https://${key.rpId}" && URI("https://${key.rpId}").host == key.rpId)
        validateKey(key)
    }
    /**
     * A passkey from another device or a backup. A PC made some for sites [request] doesn't take, like localhost or a
     * name with an underscore: this phone never offers one, but refusing it would hold back every later change of that PC.
     */
    fun validateReceived(key: VaultPasskey) {
        require(key.rpId.matches(Regex("[a-z0-9._-]+")))
        validateKey(key)
    }
    private fun validateKey(key: VaultPasskey) {
        require(decode(key.id).size in 1..1023 && decode(key.userHandle).size in 1..64)
        require(key.username.length in 1..1024 && key.displayName.length <= 1024)
        val public = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decode(key.publicKey))) as ECPublicKey
        val expected = AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }.getParameterSpec(ECParameterSpec::class.java)
        require(public.params.curve == expected.curve && public.params.generator == expected.generator &&
            public.params.order == expected.order && public.params.cofactor == expected.cofactor)
        val secret = decode(key.privateKey)
        try {
            val private = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(secret))
            val proof = Signature.getInstance("SHA256withECDSA").run { initSign(private); update(byteArrayOf(1, 2, 3)); sign() }
            require(Signature.getInstance("SHA256withECDSA").run { initVerify(public); update(byteArrayOf(1, 2, 3)); verify(proof) })
        } finally { secret.fill(0) }
    }
    fun importCxf(credentialId: String, rpId: String, userHandle: String, username: String,
        displayName: String, privateKey: String, createdAt: Long): VaultPasskey? {
        val privateBytes = decode(privateKey)
        try {
            val info = org.bouncycastle.asn1.pkcs.PrivateKeyInfo.getInstance(privateBytes)
            if (info.privateKeyAlgorithm.algorithm != org.bouncycastle.asn1.x9.X9ObjectIdentifiers.id_ecPublicKey ||
                info.privateKeyAlgorithm.parameters?.toASN1Primitive() != org.bouncycastle.asn1.x9.X9ObjectIdentifiers.prime256v1) return null
            val factory = KeyFactory.getInstance("EC")
            val private = factory.generatePrivate(PKCS8EncodedKeySpec(privateBytes)) as ECPrivateKey
            val expected = AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
                .getParameterSpec(ECParameterSpec::class.java)
            require(private.params.curve == expected.curve && private.params.generator == expected.generator &&
                private.params.order == expected.order && private.params.cofactor == expected.cofactor)
            val bc = org.bouncycastle.jce.ECNamedCurveTable.getParameterSpec("secp256r1")
            val point = bc.g.multiply(private.s).normalize()
            val public = factory.generatePublic(ECPublicKeySpec(
                ECPoint(point.affineXCoord.toBigInteger(), point.affineYCoord.toBigInteger()), private.params
            ))
            return VaultPasskey(credentialId, rpId, userHandle, username, displayName,
                privateKey, encode(public.encoded), createdAt).also(::validateStored)
        } finally {
            privateBytes.fill(0)
        }
    }
    private fun credential(id: String, response: JSONObject) = JSONObject().put("id", id).put("rawId", id)
        .put("type", "public-key").put("authenticatorAttachment", "platform").put("response", response).put("clientExtensionResults", JSONObject())
    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
}
