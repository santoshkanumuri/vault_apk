package com.privatevault.app.sync

import org.json.JSONObject

/**
 * The delete check of [IncomingEntryChangeApplier], kept apart so the JVM tests reach it.
 *
 * A delete carries `{"deleted":true}`; anything else makes it invalid and it is set aside. Kinds kept in the history
 * only ([STORED_ONLY]) are the exception: sync-schedule-v1 (and lock-code-v1, the same way) stores every change of its type, a delete or one with
 * another entity ID included, applies it with no effect and ignores it when the schedule is read, as Windows does.
 * Setting it aside would hold back every later change of its author here.
 */
internal object IncomingDeleteRules {
    val STORED_ONLY = setOf(PasswordHistorySyncRules.ENTITY_TYPE, SyncScheduleRules.ENTITY_TYPE, LockCodeRules.ENTITY_TYPE)

    /** Throws when [payload] is not a valid delete of [entityType]; does nothing for an upsert. */
    fun requireValid(entityType: String, kind: ChangeKind, payload: JSONObject) {
        if (kind != ChangeKind.DELETE || entityType in STORED_ONLY) return
        require(payload.getBoolean("deleted")) { "Invalid delete payload" }
    }
}
