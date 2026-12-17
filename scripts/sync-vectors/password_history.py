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
- A device writes a change only for its own actions (a password it replaced, a Clear, a restore, a login
  deleted for good) and once for what it kept before this protocol; never because a change arrived (no echo).
  It writes only while every other active member announced "password-history-v1". It writes nothing for a
  login in Recently deleted, and nothing for a login it does not have, except the clear below.
- Clocks (SPEC-password-history-fixes.md). Writing: a password replaced here is stamped
  max(now, this login's clearedAt + 1); a Clear is stamped max(clearedAt, newest replacedAt it holds), never
  the clock, so it removes exactly what the device showed. A login deleted for good gets such a Clear with an
  empty list. Reading, with L = now + 1 day: a received value is first normalized, then a clearedAt at or
  after L is ignored (0) and a password replaced after L is left out. So a clear never removes a password
  replaced on a device that had already received it (clocks within a day), and a device whose clock is far
  ahead cannot wipe or flood the other devices' lists.
- The writer leaves out what a receiver would refuse (an empty password, more than 4096 code points, a time
  outside 0 to 2^53 - 1) and writes at most 10. A receiver keeps an unreadable change in the chain and
  ignores it, so it never holds back that device's later changes.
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
MAX_AHEAD = 86_400_000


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


def received(value, now):
    """What a device takes from a received value at its clock `now` (Unix ms)."""
    limit = min(now + MAX_AHEAD, MAX_TIME)
    passwords = normalize(value["clearedAt"], value["passwords"])
    cleared = value["clearedAt"] if value["clearedAt"] < limit else 0
    return {"clearedAt": cleared, "passwords": normalize(cleared, [p for p in passwords if p["replacedAt"] <= limit])}


def stamp_replaced(now, cleared_at):
    return min(max(now, cleared_at + 1), MAX_TIME)


def stamp_clear(cleared_at, times):
    return max([cleared_at] + list(times))


def writable(value):
    """What a device writes of its own list: nothing a receiver would refuse, at most 10."""
    cleared = min(max(value["clearedAt"], 0), MAX_TIME)
    keep = [p for p in value["passwords"] if 1 <= len(p["password"]) <= MAX_PASSWORD_CODE_POINTS and 0 <= p["replacedAt"] <= MAX_TIME]
    return {"clearedAt": cleared, "passwords": normalize(cleared, keep)}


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

    # Clocks. "now" is the receiving or writing device's clock.
    now = 1_700_000_000_000
    day = MAX_AHEAD
    received_cases = [
        {"name": "ordinary times are kept", "now": now,
         "value": history(now - 5, ("a", now - 1), ("b", now - 9)), "result": history(now - 5, ("a", now - 1))},
        {"name": "a clear less than a day ahead counts", "now": now,
         "value": history(now + day - 1, ("a", now + day)), "result": history(now + day - 1, ("a", now + day))},
        {"name": "a clear a day or more ahead is ignored", "now": now,
         "value": history(now + day, ("a", now + day - 7)), "result": history(0)},
        {"name": "a far-future clear wipes nothing", "now": now,
         "value": history(MAX_TIME), "result": history(0)},
        {"name": "a password replaced more than a day ahead is left out", "now": now,
         "value": history(0, ("a", MAX_TIME), ("b", now + day + 1), ("c", now + day), ("d", now)),
         "result": history(0, ("c", now + day), ("d", now))},
        {"name": "the value's own clear applies first", "now": now,
         "value": history(now + 3 * day, ("a", now + 2 * day), ("b", now - 1)), "result": history(0)},
    ]
    for c in received_cases:
        assert received(c["value"], c["now"]) == c["result"], c["name"]
    stamps = {
        "replaced": [
            {"name": "now", "now": now, "clearedAt": now - 10, "result": now},
            {"name": "never cleared", "now": now, "clearedAt": 0, "result": now},
            {"name": "after a clear stamped ahead of this clock", "now": now, "clearedAt": now + 500, "result": now + 501},
            {"name": "never beyond the largest time", "now": now, "clearedAt": MAX_TIME, "result": MAX_TIME},
        ],
        "clear": [
            {"name": "the newest password shown", "clearedAt": 0, "replacedAt": [now - 3, now - 9], "result": now - 3},
            {"name": "even one stamped ahead of this clock", "clearedAt": 0, "replacedAt": [now + 700, now - 9], "result": now + 700},
            {"name": "never before the last clear", "clearedAt": now + 900, "replacedAt": [], "result": now + 900},
        ],
    }
    for c in stamps["replaced"]:
        assert stamp_replaced(c["now"], c["clearedAt"]) == c["result"], c["name"]
    for c in stamps["clear"]:
        assert stamp_clear(c["clearedAt"], c["replacedAt"]) == c["result"], c["name"]
    eleven = [(f"pw-{n:02d}", 100 + n) for n in range(11)]
    writable_cases = [
        {"name": "a password receivers refuse is left out",
         "value": history(0, ("x" * (MAX_PASSWORD_CODE_POINTS + 1), 9), ("", 8), ("ok", 7)), "result": history(0, ("ok", 7))},
        {"name": "the longest password receivers take stays",
         "value": history(0, ("y" * MAX_PASSWORD_CODE_POINTS, 9)), "result": history(0, ("y" * MAX_PASSWORD_CODE_POINTS, 9))},
        {"name": "at most ten, the newest",
         "value": history(0, *eleven), "result": history(0, *reversed(eleven[1:]))},
        {"name": "times outside the range are left out",
         "value": history(-4, ("neg", -1), ("big", MAX_TIME + 1), ("ok", 3)), "result": history(0, ("ok", 3))},
    ]
    for c in writable_cases:
        assert writable(c["value"]) == c["result"], c["name"]
        assert len(c["result"]["passwords"]) <= LIMIT and all(1 <= len(p["password"]) <= MAX_PASSWORD_CODE_POINTS for p in c["result"]["passwords"])

    # The clock rule, replayed with skewed clocks. A replaces p1 and clears; B receives the clear, then replaces
    # p2; C receives both. "Good" clocks are within 12 hours of real time; A's may be anything.
    good = [-12 * 3_600_000, -60_000, 0, 60_000, 12 * 3_600_000]
    for _ in range(5000):
        a = now + rng.choice(good + [-3 * day, 3 * day, 10 * day])
        b, c = now + rng.choice(good), now + rng.choice(good)
        lag = rng.randrange(0, 3_600_000)
        a_list = history(0, ("p0", a - 90), ("p1", a - 50))
        clear = {"clearedAt": stamp_clear(0, [p["replacedAt"] for p in a_list["passwords"]]), "passwords": []}
        a_state = merge(a_list, clear)
        assert a_state["passwords"] == [], "a clear removes everything the device showed"
        b_state = received(a_list, b)
        b_state = merge(b_state, received(clear, b + lag))
        if any(p["password"] == "p1" for p in received(a_list, b)["passwords"]):
            assert b_state["passwords"] == [], "and everything another device took from it"
        b_value = history(b_state["clearedAt"], ("p2", stamp_replaced(b + lag, b_state["clearedAt"])))
        c_state = merge(merge(received(a_list, c), received(clear, c + 2 * lag)), received(b_value, c + 2 * lag))
        assert [p["password"] for p in c_state["passwords"]] == ["p2"], (a, b, c, lag)
        if a - now in good:
            a_state = merge(a_state, received(b_value, a + 3 * lag))
            assert [p["password"] for p in a_state["passwords"]] == ["p2"], (a, b, c, lag)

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
        "maxAheadMillis": MAX_AHEAD,
        "received": received_cases,
        "stamps": stamps,
        "writable": writable_cases,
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
