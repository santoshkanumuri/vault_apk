"""Shared vectors for 2FA setup keys (SetupKey.kt, Windows authenticator_import.rs and src/lib/setupKey.ts).

`new`: what each app does with a key that is new or changed: the spelling it saves, or the problem it names.
`read`: the code both apps make from a key that is already saved, however it is spelled (null: it can't be read).
Writes setup-key-v1.json to the Android test resources; copy it unchanged to Windows src-tauri/fixtures/.
Run: python scripts/sync-vectors/setup_key.py
"""
import hashlib
import hmac
import json
import pathlib

LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
KEY = "JBSWY3DPEHPK3PXP"
LONG = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"


def bits_of(text):
    return "".join(format(LETTERS.index(letter), "05b") for letter in text)


def key_bytes(text):
    bits = bits_of(text)
    return bytes(int(bits[at:at + 8], 2) for at in range(0, len(bits) - 7, 8))


def zeroed(text):
    """The same key with the bits after its last whole byte set to zero."""
    bits = bits_of(text)
    whole = len(bits) // 8 * 8
    bits = bits[:whole] + "0" * (len(bits) - whole)
    return "".join(LETTERS[int(bits[at:at + 5], 2)] for at in range(0, len(bits), 5))


def code(text, algorithm, digits, period, time):
    digest = hmac.new(key_bytes(text), (time // period).to_bytes(8, "big"), getattr(hashlib, algorithm.lower())).digest()
    at = digest[-1] & 15
    return str((int.from_bytes(digest[at:at + 4], "big") & 0x7FFFFFFF) % 10 ** digits).zfill(digits)


new = [
    ("as sites show it", KEY, KEY),
    ("lower case in groups of four", "jbsw y3dp ehpk 3pxp", KEY),
    ("dashes and padding", " JBSW-Y3DP-EHPK-3PXP==== ", KEY),
    ("a no-break space, a tab and an en dash", "JBSW\u00a0Y3DP\tEHPK\u20133PXP\n", KEY),
    ("18 letters, nothing left over", KEY + "PA", KEY + "PA"),
    ("18 letters with bits left over", KEY + "PB", zeroed(KEY + "PB")),
    ("20 letters with bits left over", KEY + "PXPB", zeroed(KEY + "PXPB")),
    ("21 letters with a bit left over", KEY + "PXPAB", zeroed(KEY + "PXPAB")),
    ("26 letters, 16 random bytes and bits left over", "NBSWY3DPEB3W64TMMQQGK3TEMF", zeroed("NBSWY3DPEB3W64TMMQQGK3TEMF")),
    ("23 letters with bits left over", LONG[:22] + "H", zeroed(LONG[:22] + "H")),
    ("31 letters with bits left over", LONG[:30] + "J", zeroed(LONG[:30] + "J")),
    ("1024 letters", KEY * 64, KEY * 64),
]
refused = [
    ("empty", "", "invalid"),
    ("only spaces and padding", " - ==", "invalid"),
    ("a digit Base32 doesn't use", "JBSWY3DPEHPK3PX1", "invalid"),
    ("padding in the middle", "JBSWY3DP=EHPK3PXP", "invalid"),
    ("a letter outside A to Z", "JBSWY3DPEHPK3PX\u0130", "invalid"),
    ("a letter that only upper-cases to A to Z", "JBSWY3DPEHPK3PX\u017f", "invalid"),
    ("over 1024 letters", KEY * 64 + "JBSWY3DP", "invalid"),
    ("8 letters", "JBSWY3DP", "incomplete"),
    ("15 letters", KEY[:15], "incomplete"),
    ("17 letters", KEY + "P", "incomplete"),
    ("19 letters", KEY + "PXP", "incomplete"),
    ("22 letters", KEY + "PXPABC", "incomplete"),
    ("33 letters", LONG + "G", "incomplete"),
]
read = [
    ("a usual key", KEY, KEY, "SHA1", 6, 30, 59),
    ("RFC 6238, SHA1", LONG, LONG, "SHA1", 8, 30, 1111111109),
    ("groups in lower case, dashes and padding", "gezd-gnbv gy3t qojq gezd gnbv gy3t qojq====", LONG, "SHA1", 8, 30, 59),
    ("8 letters", "JBSWY3DP", "JBSWY3DP", "SHA1", 6, 30, 1234567890),
    ("2 letters", "MZ", "MZ", "SHA1", 6, 30, 1234567890),
    ("15 letters", KEY[:15], KEY[:15], "SHA1", 6, 30, 1234567890),
    ("17 letters", KEY + "P", KEY + "P", "SHA256", 6, 30, 1234567890),
    ("19 letters", KEY + "PXP", KEY + "PXP", "SHA512", 7, 60, 1234567890),
    ("bits left over", KEY + "PB", KEY + "PB", "SHA1", 6, 30, 1234567890),
    ("the same key with them zeroed", KEY + "PA", KEY + "PA", "SHA1", 6, 30, 1234567890),
    ("over 1024 letters", KEY * 64 + "JBSWY3DP", KEY * 64 + "JBSWY3DP", "SHA1", 6, 30, 1234567890),
]
unreadable = [("empty", ""), ("one letter", "A"), ("a digit Base32 doesn't use", "JBSWY3DPEHPK3PX1"), ("words", "not base32!")]

vectors = {
    "version": 1,
    "new": [{"name": name, "input": value, "saved": saved} for name, value, saved in new]
    + [{"name": name, "input": value, "problem": problem} for name, value, problem in refused],
    "read": [{"name": name, "secret": secret, "algorithm": algorithm, "digits": digits, "period": period, "time": time,
              "code": code(clean, algorithm, digits, period, time)}
             for name, secret, clean, algorithm, digits, period, time in read]
    + [{"name": name, "secret": secret, "algorithm": "SHA1", "digits": 6, "period": 30, "time": 59, "code": None}
       for name, secret in unreadable],
}
for item in vectors["new"]:
    if "saved" in item:
        assert key_bytes(item["saved"]) == key_bytes("".join(c for c in item["input"].upper() if c in LETTERS)), item["name"]

target = pathlib.Path(__file__).resolve().parents[2] / "app/src/test/resources/sync-vectors/setup-key-v1.json"
target.write_text(json.dumps(vectors, indent=2, ensure_ascii=True) + "\n", encoding="utf-8", newline="\n")
print(f"Wrote {target}")
