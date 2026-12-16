"""Writes the shared test vectors of sync protocol `password-history-v1`: previous passwords of logins.

    python scripts/sync-vectors/password_history.py [path/to/vault_apk_windows]

Output: app/src/test/resources/sync-vectors/password-history-v1.json, and with a Windows path also
src-tauri/fixtures/password-history-v1.json there (the same bytes). Both apps test against the file.
Never edit the JSON by hand: change this script and run it again. The output is deterministic.

Protocol (Android PasswordHistorySyncRules.kt, Windows password_history_sync.rs):
- Entity type "password_history", one entity per login. Upserts only: a delete is invalid and set aside.
- Entity id: the first 32 lowercase hex characters of
  HMAC-SHA256(content key, "nuvori-sync-password-history-id-v1:" + entry id). Entity ids travel in plain text.
- Upsert plaintext {"passwordHistory":{"entryId","clearedAt","passwords":[{"password","replacedAt"}]}};
  times are Unix milliseconds (JSON integers, 0 to 2^53 - 1). Other keys are ignored. The receiver recomputes
  the id and refuses a mismatch. The entry id is 1 to 128 code points without control characters. At most
  10 passwords; each 1 to 4096 code points. Duplicates are allowed.
- Encrypted like every entity: AES-256-GCM, key HMAC-SHA256(content key, "nuvori-sync-payload-key-v1"),
  AAD "nuvori-sync-password_history-v1:<vaultId>:<mutationId>:<entityId>".
- One value per login, never a conflict to review. Every change merges into what the device has (a join):
  clearedAt = max; the passwords of both, a password replaced at or before clearedAt dropped, each password
  once with its latest replacedAt, newest first (ties: UTF-8 bytes ascending), the first 10 kept. The merge
  is commutative, associative and idempotent, so the order changes arrive in never matters.
- "Clear" sets clearedAt to the time of the clear, so a cleared password never comes back from a device that
  had not heard of the clear yet.
- When a device applies a received entry change that replaces a login's password, it keeps the old password
  with replacedAt = that change's occurredAtUtc (not the time it arrived). A clear written after the change
  then removes it on every device, whatever order they hear them in.
- A device writes a change only for its own actions (a password it replaced, a Clear, a restore) and once
  for what it kept before this protocol; never because a change arrived (no echo). It writes only while every
  other active member announced "password-history-v1".
"""
import base64
import hashlib
import hmac
import itertools
import json
import pathlib
import random
import sys

from cryptography.hazmat.primitives.ciphers.aead import AESGCM

HERE = pathlib.Path(__file__).resolve().parent
ANDROID = HERE.parent.parent
OUT = ANDROID / "app/src/test/resources/sync-vectors/password-history-v1.json"

CONTENT_KEY = bytes(range(32))
VAULT_ID = "vault-password-history-test"
MUTATION_ID = "0b6c2f8e-41d7-4a93-8e25-7c1f9d3a6b54"
NONCE = bytes(range(1, 13))
ID_PREFIX = "nuvori-sync-password-history-id-v1:"
ENTITY_TYPE = "password_history"
FEATURE = "password-history-v1"
LIMIT = 10
MAX_PASSWORD_CODE_POINTS = 4096
MAX_ENTRY_ID_CHARS = 128
MAX_TIME = 2 ** 53 - 1


def entity_id(entry_id: str) -> str:
    return hmac.new(CONTENT_KEY, (ID_PREFIX + entry_id).encode(), hashlib.sha256).hexdigest()[:32]


def encrypt(plaintext: str, eid: str) -> str:
    payload_key = hmac.new(CONTENT_KEY, b"nuvori-sync-payload-key-v1", hashlib.sha256).digest()
    aad = f"nuvori-sync-{ENTITY_TYPE}-v1:{VAULT_ID}:{MUTATION_ID}:{eid}".encode()
    return base64.urlsafe_b64encode(AESGCM(payload_key).encrypt(NONCE, plaintext.encode(), aad)).decode().rstrip("=")


def valid_entry_id(entry_id) -> bool:
    """1 to 128 code points, no control characters (U+0000 to U+001F, U+007F to U+009F)."""
    return isinstance(entry_id, str) and 1 <= len(entry_id) <= MAX_ENTRY_ID_CHARS and \
        not any(ord(c) < 0x20 or 0x7F <= ord(c) <= 0x9F for c in entry_id)


def normalize(cleared_at: int, passwords) -> list:
    """The canonical list: after clearedAt, each password once at its latest time, newest first, at most 10."""
    latest = {}
    for item in passwords:
        if item["replacedAt"] <= cleared_at:
            continue
        if item["password"] not in latest or latest[item["password"]] < item["replacedAt"]:
            latest[item["password"]] = item["replacedAt"]
    ordered = sorted(latest.items(), key=lambda pair: (-pair[1], pair[0].encode()))
    return [{"password": password, "replacedAt": at} for password, at in ordered[:LIMIT]]


def merge(a, b):
    cleared = max(a["clearedAt"], b["clearedAt"])
    return {"clearedAt": cleared, "passwords": normalize(cleared, a["passwords"] + b["passwords"])}


def history(cleared, *pairs):
    return {"clearedAt": cleared, "passwords": [{"password": p, "replacedAt": t} for p, t in pairs]}


def body(entry_id, cleared, passwords, **extra) -> str:
    fields = {"entryId": entry_id, "clearedAt": cleared, "passwords": passwords}
    fields.update(extra)
    return json.dumps({"passwordHistory": fields}, separators=(",", ":"), ensure_ascii=False)


def item(password, at):
    return {"password": password, "replacedAt": at}


def main():
    entry = "5a0c1e2d-7b3f-4c9a-8d61-2e4f9b7a0c13"
    eid = entity_id(entry)
    id_cases = [{"entryId": e, "entityId": entity_id(e)} for e in
                [entry, "login-a", "5A0C1E2D-7B3F-4C9A-8D61-2E4F9B7A0C13", "a" * MAX_ENTRY_ID_CHARS]]
    assert id_cases[0]["entityId"] != id_cases[2]["entityId"], "entry ids are case-sensitive"

    def case(name, plaintext, entity, kind="upsert", expected=None):
        result = {"name": name, "kind": kind, "entityId": entity, "plaintext": plaintext,
                  "payloadCiphertext": encrypt(plaintext, entity), "payloadNonce": base64.urlsafe_b64encode(NONCE).decode()}
        if expected is None:
            result["valid"] = False
        else:
            result["valid"] = True
            result["expected"] = {"entryId": expected[0], "clearedAt": expected[1], "passwords": expected[2]}
        return result

    two = [item("hunter2", 1_700_000_200_000), item("correct horse", 1_700_000_100_000)]
    ten = [item(f"pw-{n:02d}", 1_700_000_000_000 + n) for n in range(10)]
    cases = [
        case("valid upsert", body(entry, 0, two), eid, expected=(entry, 0, two)),
        case("empty list after a clear", body(entry, 1_700_000_300_000, []), eid, expected=(entry, 1_700_000_300_000, [])),
        case("ten passwords", body(entry, 0, ten), eid, expected=(entry, 0, ten)),
        case("extra keys are ignored", json.dumps({"passwordHistory": {"entryId": entry, "clearedAt": 0, "passwords":
             [dict(two[0], note="x"), two[1]], "v": 2}, "w": 1}, separators=(",", ":")), eid, expected=(entry, 0, two)),
        case("unicode and long password", body(entry, 0, [item("pässwörd 🔑 " + "x" * 4084, 5)]), eid,
             expected=(entry, 0, [item("pässwörd 🔑 " + "x" * 4084, 5)])),
        case("duplicates are allowed", body(entry, 0, [item("a", 5), item("a", 7)]), eid,
             expected=(entry, 0, [item("a", 5), item("a", 7)])),
        case("entity id of another login", body("login-a", 0, two), eid),
        case("eleven passwords", body(entry, 0, ten + [item("pw-10", 1)]), eid),
        case("empty password", body(entry, 0, [item("", 5)]), eid),
        case("password too long", body(entry, 0, [item("x" * (MAX_PASSWORD_CODE_POINTS + 1), 5)]), eid),
        case("negative time", body(entry, 0, [item("a", -1)]), eid),
        case("time beyond 2^53 - 1", body(entry, 0, [item("a", MAX_TIME + 1)]), eid),
        case("time is a string", body(entry, 0, [item("a", "5")]), eid),
        case("time is a fraction", body(entry, 0, [{"password": "a", "replacedAt": 5.5}]), eid),
        case("clearedAt missing", json.dumps({"passwordHistory": {"entryId": entry, "passwords": []}}, separators=(",", ":")), eid),
        case("clearedAt negative", body(entry, -1, []), eid),
        case("passwords not a list", body(entry, 0, {"a": 1}), eid),
        case("password not a string", body(entry, 0, [{"password": 7, "replacedAt": 5}]), eid),
        case("empty entry id", body("", 0, []), entity_id("")),
        case("entry id with a line break", body("a\nb", 0, []), entity_id("a\nb")),
        case("entry id too long", body("a" * (MAX_ENTRY_ID_CHARS + 1), 0, []), entity_id("a" * (MAX_ENTRY_ID_CHARS + 1))),
        case("missing passwordHistory", json.dumps({"history": {}}, separators=(",", ":")), eid),
        case("a delete is never valid", json.dumps({"deleted": True}, separators=(",", ":")), eid, kind="delete"),
    ]
    for c in cases:
        if c["valid"]:
            assert valid_entry_id(c["expected"]["entryId"])

    merges = [
        {"name": "union, newest first",
         "current": history(0, ("old", 100), ("older", 50)), "incoming": history(0, ("new", 200)),
         "merged": history(0, ("new", 200), ("old", 100), ("older", 50))},
        {"name": "same password keeps its latest time",
         "current": history(0, ("a", 100)), "incoming": history(0, ("a", 300), ("b", 200)),
         "merged": history(0, ("a", 300), ("b", 200))},
        {"name": "a clear removes what was replaced before it, on both sides",
         "current": history(0, ("a", 100), ("b", 200)), "incoming": history(150, ("c", 300)),
         "merged": history(150, ("c", 300), ("b", 200))},
        {"name": "replaced at the instant of the clear is cleared",
         "current": history(0, ("a", 150)), "incoming": history(150),
         "merged": history(150)},
        {"name": "the later clear counts",
         "current": history(500, ("z", 600)), "incoming": history(100, ("a", 200), ("y", 700)),
         "merged": history(500, ("y", 700), ("z", 600))},
        {"name": "at most ten, oldest dropped",
         "current": history(0, *[(f"p{n}", 10 + n) for n in range(8)]), "incoming": history(0, *[(f"q{n}", 100 + n) for n in range(5)]),
         "merged": history(0, *[(f"q{n}", 100 + n) for n in reversed(range(5))], *[(f"p{n}", 10 + n) for n in reversed(range(3, 8))])},
        {"name": "equal times order by UTF-8 bytes",
         "current": history(0, ("é", 5), ("z", 5)), "incoming": history(0, ("Z", 5), ("\U0001F511", 5), ("Ａ", 5)),
         "merged": history(0, ("Z", 5), ("z", 5), ("é", 5), ("Ａ", 5), ("\U0001F511", 5))},
        {"name": "duplicates inside one side collapse",
         "current": history(0, ("a", 1), ("a", 3)), "incoming": history(0),
         "merged": history(0, ("a", 3))},
    ]
    for m in merges:
        assert merge(m["current"], m["incoming"]) == m["merged"], m["name"]
        assert merge(m["incoming"], m["current"]) == m["merged"], m["name"] + " (other order)"

    # The merge is a join: commutative, associative, idempotent, also at the 10-item cap.
    rng = random.Random(7)
    words = [f"w{n}" for n in range(16)] + ["é", "\U0001F511"]

    def random_history():
        return {"clearedAt": rng.choice([0, 0, 0, 20, 40]),
                "passwords": normalize(0, [item(rng.choice(words), rng.randrange(1, 60)) for _ in range(rng.randrange(0, 14))])}

    for _ in range(3000):
        a, b, c = random_history(), random_history(), random_history()
        a = merge(a, history(a["clearedAt"]))
        assert merge(a, b) == merge(b, a)
        assert merge(merge(a, b), c) == merge(a, merge(b, c))
        assert merge(a, a) == a

    # Replays a story on three devices in every delivery order. "capture" is a received entry change: the
    # old password is kept at the change's occurredAt. Every order ends with the same list on every device.
    story = {
        "name": "phone changes the password twice, then clears; the PC changes it once more",
        "changes": [
            {"id": "phone-1", "device": "phone", "after": [], "value": history(0, ("p1", 1000))},
            {"id": "phone-2", "device": "phone", "after": ["phone-1"], "value": history(0, ("p2", 2000), ("p1", 1000))},
            {"id": "phone-3", "device": "phone", "after": ["phone-2"], "value": history(2500)},
            {"id": "pc-1", "device": "pc", "after": ["phone-2"], "value": history(0, ("p3", 3000), ("p2", 2000), ("p1", 1000))},
        ],
        "converged": history(2500, ("p3", 3000)),
    }
    changes = story["changes"]
    for order in itertools.permutations(changes):
        state = history(0)
        for change in order:
            state = merge(state, change["value"])
        assert state == story["converged"], [c["id"] for c in order]

    vectors = {
        "format": "nuvori-sync-password-history-vectors",
        "version": 1,
        "feature": FEATURE,
        "entityType": ENTITY_TYPE,
        "idPrefix": ID_PREFIX,
        "contentKeyHex": CONTENT_KEY.hex(),
        "vaultId": VAULT_ID,
        "mutationId": MUTATION_ID,
        "limit": LIMIT,
        "maxPasswordCodePoints": MAX_PASSWORD_CODE_POINTS,
        "maxEntryIdChars": MAX_ENTRY_ID_CHARS,
        "maxTime": MAX_TIME,
        "entityIds": id_cases,
        "cases": cases,
        "merges": merges,
        "story": story,
    }
    text = json.dumps(vectors, indent=2, ensure_ascii=True) + "\n"
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(text, encoding="utf-8", newline="\n")
    print("wrote", OUT, len(text), "bytes")
    if len(sys.argv) > 1:
        windows = pathlib.Path(sys.argv[1]).resolve() / "src-tauri/fixtures/password-history-v1.json"
        windows.write_text(text, encoding="utf-8", newline="\n")
        print("wrote", windows)


if __name__ == "__main__":
    main()
