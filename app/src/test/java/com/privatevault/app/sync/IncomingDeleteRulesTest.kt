package com.privatevault.app.sync

import org.json.JSONObject
import org.junit.Assert.assertThrows
import org.junit.Test

/** sync-schedule-v1: every change of the schedule type is stored and applied with no effect, a delete included. */
class IncomingDeleteRulesTest {
    @Test fun aScheduleDeleteIsAppliedWithNoEffect() {
        // The applier reads no payload for this type: an empty object, as it passes.
        IncomingDeleteRules.requireValid(SyncScheduleRules.ENTITY_TYPE, ChangeKind.DELETE, JSONObject())
        IncomingDeleteRules.requireValid(SyncScheduleRules.ENTITY_TYPE, ChangeKind.DELETE, JSONObject().put("deleted", false))
        IncomingDeleteRules.requireValid(SyncScheduleRules.ENTITY_TYPE, ChangeKind.UPSERT, JSONObject())
    }

    @Test fun aPreviousPasswordsDeleteIsStoredAndIgnored() {
        IncomingDeleteRules.requireValid(PasswordHistorySyncRules.ENTITY_TYPE, ChangeKind.DELETE, JSONObject())
    }

    @Test fun otherDeletesStillNeedTheMarker() {
        IncomingDeleteRules.requireValid("entry", ChangeKind.DELETE, JSONObject().put("deleted", true))
        assertThrows(IllegalArgumentException::class.java) {
            IncomingDeleteRules.requireValid("entry", ChangeKind.DELETE, JSONObject().put("deleted", false))
        }
        assertThrows(Exception::class.java) { IncomingDeleteRules.requireValid("group", ChangeKind.DELETE, JSONObject()) }
        // An upsert is checked elsewhere.
        IncomingDeleteRules.requireValid("entry", ChangeKind.UPSERT, JSONObject())
    }
}
