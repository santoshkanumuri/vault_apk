"""Writes the shared test vectors of the vault's background Wi-Fi schedule (`sync-schedule-v1`).

    python scripts/sync-vectors/sync_schedule.py [path/to/card_app_windows]

Output: app/src/test/resources/sync-vectors/sync-schedule-v1.json, and with a Windows path also
src-tauri/fixtures/sync-schedule-v1.json there (the same bytes). Both apps test against the file.
Never edit the JSON by hand: change this script and run it again. The output is deterministic.

Rules (Android SyncScheduleRules.kt):
- Entity type "sync_schedule", entity id = the vault id, always an upsert. A delete, or another
  entity id, makes the change invalid.
- Plaintext: one strict JSON object (no NaN, comments or trailing data) with an object
  "syncSchedule" holding "everyWindows" (1, 2 or 4) and "setAtMs" (0 <= T < 2^53), both JSON
  integers written plainly (no sign, fraction or exponent). Extra keys are ignored at both levels.
  Anything else is invalid: the change is set aside.
- Which value counts: among valid changes whose author is the managing device of the current
  membership head, the greatest setAtMs, then the greatest change hash in UTF-8 byte order. No such
  change: the value this device last saw as current; never seen one: 1 (every 15 minutes).
"""
import json
import pathlib
import re
import sys

HERE = pathlib.Path(__file__).resolve().parent
ANDROID = HERE.parent.parent
NAME = "sync-schedule-v1.json"
OUT = ANDROID / "app/src/test/resources/sync-vectors" / NAME

FEATURE = "sync-schedule-v1"
ENTITY_TYPE = "sync_schedule"
CHOICES = [1, 2, 4]
DEFAULT = 1
MAX = (1 << 53) - 1
PLAIN = re.compile(r"0|[1-9][0-9]{0,15}")


class Bad:
    """A number not written as a plain integer: never a valid value, but fine under an ignored key."""


def _reject_constant(_):
    raise ValueError("NaN and Infinity are not JSON")


def parse(plaintext):
    """The (everyWindows, setAtMs) of a payload, or None when it is invalid."""
    try:
        body = json.loads(plaintext, parse_int=lambda s: int(s) if PLAIN.fullmatch(s) else Bad(),
                          parse_float=lambda s: Bad(), parse_constant=_reject_constant)
    except ValueError:
        return None
    if not isinstance(body, dict) or not isinstance(body.get("syncSchedule"), dict):
        return None
    schedule = body["syncSchedule"]
    every, set_at = schedule.get("everyWindows"), schedule.get("setAtMs")
    for value in (every, set_at):
        if type(value) is not int or value > MAX:
            return None
    if every not in CHOICES:
        return None
    return every, set_at


def read(vault_id, entity_id, upsert, plaintext):
    return parse(plaintext) if upsert and entity_id == vault_id else None


def current(candidates, manager):
    """The hash of the change that counts, or None."""
    mine = [c for c in candidates if manager is not None and c["author"] == manager]
    if not mine:
        return None
    return max(mine, key=lambda c: (c["setAtMs"], c["hash"].encode("utf-8")))["hash"]


def current_every(candidates, manager, last_seen):
    winner = current(candidates, manager)
    if winner is not None:
        return next(c["everyWindows"] for c in candidates if c["hash"] == winner)
    return last_seen if last_seen in CHOICES else DEFAULT


def payload(every, set_at):
    return json.dumps({"syncSchedule": {"everyWindows": every, "setAtMs": set_at}}, separators=(",", ":"))


PARSE = [
    ("every 15 minutes", payload(1, 1797456000000)),
    ("every 30 minutes", payload(2, 1797456000000)),
    ("every hour", payload(4, 1797456000000)),
    ("set at zero", payload(1, 0)),
    ("set at the largest time", payload(4, MAX)),
    ("keys in another order", '{"syncSchedule":{"setAtMs":5,"everyWindows":2}}'),
    ("extra keys are ignored", '{"v":2,"syncSchedule":{"everyWindows":2,"setAtMs":7,"note":"x"},"z":[1.5,null]}'),
    ("extra fraction under an ignored key", '{"syncSchedule":{"everyWindows":4,"setAtMs":7,"x":2.5}}'),
    ("whitespace around", ' \n{ "syncSchedule" : { "everyWindows" : 1 , "setAtMs" : 3 } }\n'),
    ("every 3 windows", payload(3, 1)),
    ("every 0 windows", payload(0, 1)),
    ("every 8 windows", payload(8, 1)),
    ("negative every", '{"syncSchedule":{"everyWindows":-1,"setAtMs":1}}'),
    ("every as fraction", '{"syncSchedule":{"everyWindows":2.0,"setAtMs":1}}'),
    ("every with exponent", '{"syncSchedule":{"everyWindows":2e0,"setAtMs":1}}'),
    ("every as string", '{"syncSchedule":{"everyWindows":"2","setAtMs":1}}'),
    ("every as boolean", '{"syncSchedule":{"everyWindows":true,"setAtMs":1}}'),
    ("every null", '{"syncSchedule":{"everyWindows":null,"setAtMs":1}}'),
    ("every with leading zero", '{"syncSchedule":{"everyWindows":02,"setAtMs":1}}'),
    ("every missing", '{"syncSchedule":{"setAtMs":1}}'),
    ("set at missing", '{"syncSchedule":{"everyWindows":1}}'),
    ("set at negative", '{"syncSchedule":{"everyWindows":1,"setAtMs":-5}}'),
    ("set at minus zero", '{"syncSchedule":{"everyWindows":1,"setAtMs":-0}}'),
    ("set at 2^53", payload(1, MAX + 1)),
    ("set at fraction", '{"syncSchedule":{"everyWindows":1,"setAtMs":1.5}}'),
    ("set at as string", '{"syncSchedule":{"everyWindows":1,"setAtMs":"1"}}'),
    ("schedule missing", '{"everyWindows":1,"setAtMs":1}'),
    ("schedule null", '{"syncSchedule":null}'),
    ("schedule as array", '{"syncSchedule":[1,1]}'),
    ("schedule as string", '{"syncSchedule":"1"}'),
    ("top level array", '[{"syncSchedule":{"everyWindows":1,"setAtMs":1}}]'),
    ("trailing data", payload(1, 1) + "{}"),
    ("trailing comma", '{"syncSchedule":{"everyWindows":1,"setAtMs":1},}'),
    ("single quotes", "{'syncSchedule':{'everyWindows':1,'setAtMs':1}}"),
    ("bare names", '{syncSchedule:{everyWindows:1,setAtMs:1}}'),
    ("comment", '{"syncSchedule":{"everyWindows":1,"setAtMs":1}/*x*/}'),
    ("NaN under an ignored key", '{"syncSchedule":{"everyWindows":1,"setAtMs":1},"x":NaN}'),
    ("not JSON", "every 15 minutes"),
    ("empty", ""),
]

VAULT = "6f1c8a52-3c1e-4b8e-9a51-0d2f7f0c9e11"
OK = payload(2, 1797456000000)
READ = [
    ("upsert of the vault", VAULT, VAULT, True, OK),
    ("delete of the vault", VAULT, VAULT, False, OK),
    ("upsert of another id", VAULT, "vault", True, OK),
    ("upsert of a device id", VAULT, "Wm9vbS1kZXZpY2UtaWQtMDAwMDAwMDAwMDAwMDA", True, OK),
    ("upsert of the vault, bad payload", VAULT, VAULT, True, payload(3, 1)),
]

MANAGER = "device-manager"
OTHER = "device-other"
FORMER = "device-former-manager"
H = ["%064x" % (0xA0 + i) for i in range(8)]


def candidate(author, hash_, every, set_at):
    return {"author": author, "hash": hash_, "everyWindows": every, "setAtMs": set_at}


CURRENT = [
    ("nothing held, never seen one", [], MANAGER, None),
    ("nothing held, last seen 30 minutes", [], MANAGER, 2),
    ("nothing held, last seen an invalid value", [], MANAGER, 3),
    ("one from the managing device", [candidate(MANAGER, H[0], 4, 100)], MANAGER, None),
    ("one from the managing device beats last seen", [candidate(MANAGER, H[0], 1, 100)], MANAGER, 4),
    ("only another member's change", [candidate(OTHER, H[0], 4, 100)], MANAGER, None),
    ("another member's change is ignored, last seen kept", [candidate(OTHER, H[0], 4, 100)], MANAGER, 2),
    ("a later change from another member loses", [candidate(MANAGER, H[0], 2, 100), candidate(OTHER, H[1], 4, 900)],
     MANAGER, None),
    ("a former managing device's later change loses", [candidate(FORMER, H[0], 4, 900), candidate(MANAGER, H[1], 2, 100)],
     MANAGER, None),
    ("after a transfer, only the former managing device's change: last seen",
     [candidate(FORMER, H[0], 4, 900)], MANAGER, 4),
    ("greatest setAtMs wins", [candidate(MANAGER, H[0], 4, 300), candidate(MANAGER, H[1], 1, 200),
                               candidate(MANAGER, H[2], 2, 100)], MANAGER, None),
    ("greatest setAtMs wins whatever the order", [candidate(MANAGER, H[2], 2, 100), candidate(MANAGER, H[1], 1, 200),
                                                   candidate(MANAGER, H[0], 4, 300)], MANAGER, None),
    ("same time: greater hash wins", [candidate(MANAGER, H[3], 4, 500), candidate(MANAGER, H[5], 2, 500)], MANAGER, None),
    ("same time: hashes compare as UTF-8 bytes",
     [candidate(MANAGER, "\uff61", 2, 500), candidate(MANAGER, "\U0001f600", 4, 500)], MANAGER, None),
    ("same time: a longer hash with the same start wins",
     [candidate(MANAGER, "ab", 2, 500), candidate(MANAGER, "abc", 4, 500)], MANAGER, None),
    ("no managing device", [candidate(MANAGER, H[0], 4, 100)], None, 2),
    ("the largest time", [candidate(MANAGER, H[0], 1, MAX), candidate(MANAGER, H[1], 4, MAX - 1)], MANAGER, None),
]

GATE = [
    ("no other devices", [], {}, []),
    ("every other device announced it", ["a", "b"],
     {"a": ["appearance-v1", FEATURE], "b": [FEATURE]}, []),
    ("one device on an older build", ["a", "b"], {"a": [FEATURE], "b": ["appearance-v1", "master-password-v1"]}, ["b"]),
    ("a device that announced nothing", ["a", "b"], {"a": [FEATURE]}, ["b"]),
    ("none announced it", ["a", "b"], {}, ["a", "b"]),
    ("a similar name does not count", ["a"], {"a": ["sync-schedule-v2", "sync-windows-v1"]}, ["a"]),
]


def main():
    parse_cases = []
    for name, plaintext in PARSE:
        result = parse(plaintext)
        case = {"name": name, "plaintext": plaintext, "valid": result is not None}
        if result is not None:
            case["everyWindows"], case["setAtMs"] = result
        parse_cases.append(case)
    read_cases = [{"name": name, "vaultId": vault, "entityId": entity, "upsert": upsert, "plaintext": text,
                   "valid": read(vault, entity, upsert, text) is not None}
                  for name, vault, entity, upsert, text in READ]
    current_cases = [{"name": name, "candidates": candidates, "manager": manager, "lastSeen": last_seen,
                      "expectedHash": current(candidates, manager),
                      "expectedEveryWindows": current_every(candidates, manager, last_seen)}
                     for name, candidates, manager, last_seen in CURRENT]
    gate_cases = [{"name": name, "otherActive": others, "announced": announced,
                   "withoutFeature": [d for d in others if FEATURE not in announced.get(d, [])]}
                  for name, others, announced, _ in GATE]
    for (name, _, _, expected), case in zip(GATE, gate_cases):
        assert case["withoutFeature"] == expected, name
    document = {
        "feature": FEATURE,
        "entityType": ENTITY_TYPE,
        "everyChoices": CHOICES,
        "defaultEveryWindows": DEFAULT,
        "maxSetAtMs": MAX,
        "parse": parse_cases,
        "read": read_cases,
        "current": current_cases,
        "gate": gate_cases,
    }
    text = json.dumps(document, indent=2, sort_keys=False) + "\n"
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(text)
    if len(sys.argv) > 1:
        target = pathlib.Path(sys.argv[1]) / "src-tauri/fixtures" / NAME
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text)


if __name__ == "__main__":
    main()
