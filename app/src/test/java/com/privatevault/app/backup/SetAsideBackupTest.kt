package com.privatevault.app.backup

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** unknown-types-v1: a backup's items of a newer type are kept aside, carried by later backups and added after an update. */
class SetAsideBackupTest {
    private val known = setOf("CARD", "PASSWORD", "NOTE")

    private fun root() = JSONObject().put("version", 9)
        .put("entries", JSONArray()
            .put(JSONObject().put("id", "login").put("type", "PASSWORD").put("title", "Mail"))
            .put(JSONObject().put("id", "gym").put("type", "PASS").put("title", "Gym").put("primaryValue", "123"))
            .put(JSONObject().put("id", "bad").put("type", "pass").put("title", "Invalid type")))
        .put("groups", JSONArray()
            .put(JSONObject().put("id", "plain").put("name", "Travel").put("folderType", ""))
            .put(JSONObject().put("id", "cards").put("name", "Member cards").put("folderType", "PASS")))
        .put("links", JSONArray()
            .put(JSONObject().put("entryId", "login").put("groupId", "plain"))
            .put(JSONObject().put("entryId", "gym").put("groupId", "plain"))
            .put(JSONObject().put("entryId", "gym").put("groupId", "cards")))
        .put("photos", JSONArray()
            .put(JSONObject().put("id", "p1").put("entryId", "login").put("addedAt", 1))
            .put(JSONObject().put("id", "p2").put("entryId", "gym").put("addedAt", 2)))

    private fun ids(array: JSONArray, key: String = "id") = (0 until array.length()).map { array.getJSONObject(it).getString(key) }

    @Test fun splitsOutNewerItemsTheirFoldersLinksAndPhotos() {
        val root = root()
        val aside = SetAsideBackup.split(root, known)
        assertEquals(listOf("login", "bad"), ids(root.getJSONArray("entries")))
        assertEquals(listOf("plain"), ids(root.getJSONArray("groups")))
        assertEquals(listOf("login"), ids(root.getJSONArray("links"), "entryId"))
        assertEquals(listOf("p1"), ids(root.getJSONArray("photos")))
        assertEquals(listOf("gym"), ids(aside.entries))
        assertEquals(listOf("cards"), ids(aside.groups))
        assertEquals(2, aside.links.length())
        assertEquals(listOf("p2"), ids(aside.photos))
        assertEquals(1, aside.itemCount)
        // Untouched: the kept item is exactly what came.
        assertEquals("123", aside.entries.getJSONObject(0).getString("primaryValue"))
    }

    @Test fun nothingIsKeptAsideWhenEveryTypeIsKnown() {
        val root = root()
        assertTrue(SetAsideBackup.split(root, known + "PASS").isEmpty)
        assertEquals(3, root.getJSONArray("entries").length())
    }

    @Test fun laterBackupsCarryTheKeptItemsBackWithoutTheirFileNames() {
        val original = root()
        val aside = SetAsideBackup.split(original, known)
        aside.photos.getJSONObject(0).put("file", "setaside-x.vaultkeep")
        val restored = SetAsideBackup.Bundle.parse(aside.encode())
        val backup = JSONObject(original.toString())
        SetAsideBackup.merge(backup, restored)
        assertEquals(listOf("login", "bad", "gym"), ids(backup.getJSONArray("entries")))
        assertEquals(listOf("plain", "cards"), ids(backup.getJSONArray("groups")))
        assertEquals(3, backup.getJSONArray("links").length())
        assertEquals(listOf("p1", "p2"), ids(backup.getJSONArray("photos")))
        assertTrue(!backup.getJSONArray("photos").getJSONObject(1).has("file"))
        // Merging twice adds nothing: an ID the backup already has wins.
        SetAsideBackup.merge(backup, restored)
        assertEquals(3, backup.getJSONArray("entries").length())
        assertEquals(3, backup.getJSONArray("links").length())
        assertEquals(listOf("setaside-x.vaultkeep"), SetAsideBackup.photoFiles(restored))
    }

    @Test fun anUpdateTakesWhatItReadsAndKeepsTheRestAside() {
        val root = root()
        root.getJSONArray("entries").put(JSONObject().put("id", "future").put("type", "FUTURE").put("title", "Later"))
        val aside = SetAsideBackup.split(root, known)
        val (now, still) = SetAsideBackup.takeKnown(aside, known + "PASS")
        assertEquals(listOf("gym"), ids(now.entries))
        assertEquals(listOf("cards"), ids(now.groups))
        assertEquals(listOf("p2"), ids(now.photos))
        assertEquals(listOf("future"), ids(still.entries))
    }

    @Test fun aJoinCountsKeptItemsAsPresent() {
        val aside = SetAsideBackup.split(root(), known)
        assertEquals(setOf("entry" to "gym", "group" to "cards"), SetAsideBackup.present(aside))
        assertTrue(SetAsideBackup.present(SetAsideBackup.Bundle()).isEmpty())
    }

    @Test fun aBackupLeavesOutAKeptPhotoWhoseImageIsGone() {
        val aside = SetAsideBackup.split(root(), known)
        aside.photos.put(JSONObject().put("id", "p3").put("entryId", "gym").put("addedAt", 3))
        aside.photos.getJSONObject(0).put("file", "setaside-ok.vaultkeep")
        val kept = SetAsideBackup.withPhotos(aside) { it == "setaside-ok.vaultkeep" }
        assertEquals(listOf("p2"), ids(kept.photos))
        assertEquals(listOf("gym"), ids(kept.entries))
        assertTrue(SetAsideBackup.withPhotos(aside) { false }.photos.length() == 0)
    }
}
