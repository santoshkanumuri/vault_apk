package com.privatevault.app.data

/** One row of [VaultDao.passwordChangeTimes]: a login and the newest time this phone kept a replaced password for it. */
data class PasswordChangeTime(val entryId: String, val replacedAt: Long)
