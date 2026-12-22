package com.privatevault.app.backup

import com.privatevault.app.sync.ItemTypes
import org.json.JSONArray
import org.json.JSONObject

/**
 * unknown-types-v1: the items of a backup or a pairing copy that this app version doesn't read (an item of a newer
 * type, a folder of a newer type, and their links and photos). A restore keeps them aside, as they came, instead of
 * failing; they aren't shown, every later backup carries them, and an update that reads their type adds them
 * (`SetAsideStore`). Released builds refused the whole file.
 *
 * Pure: works on the backup's `vault.json` objects, so it is unit-tested on the JVM.
 */
internal object SetAsideBackup {
    /** The kept-aside parts, in the backup's own format. A photo also names its kept image file (`file`). */
    class Bundle(val entries: JSONArray = JSONArray(), val groups: JSONArray = JSONArray(),
        val links: JSONArray = JSONArray(), val photos: JSONArray = JSONArray()) {
        val isEmpty: Boolean get() = entries.length() == 0 && groups.length() == 0 && links.length() == 0 && photos.length() == 0
        val itemCount: Int get() = entries.length()

        fun encode(): String = JSONObject().put("version", 1).put("entries", entries).put("groups", groups)
            .put("links", links).put("photos", photos).toString()

        companion object {
            fun parse(text: String): Bundle {
                val o = JSONObject(text)
                require(o.getInt("version") == 1) { "Unsupported set-aside items" }
                return Bundle(o.getJSONArray("entries"), o.getJSONArray("groups"), o.getJSONArray("links"), o.getJSONArray("photos"))
            }
        }
    }

    /**
     * Takes out of [root] (a backup's `vault.json`) the entries and folders of a well-formed type that [known] doesn't
     * hold, the links that touch them and their entries' photos, and returns them. An invalid type is left in, so
     * the backup's own checks still refuse it.
     */
    fun split(root: JSONObject, known: Set<String>): Bundle {
        val entries = root.optJSONArray("entries") ?: return Bundle()
        val groups = root.optJSONArray("groups") ?: JSONArray()
        val links = root.optJSONArray("links") ?: JSONArray()
        val photos = root.optJSONArray("photos") ?: JSONArray()
        val (asideEntries, keptEntries) = partition(entries) { ItemTypes.isSetAside(it.opt("type") as? String, known) }
        val (asideGroups, keptGroups) = partition(groups) {
            ItemTypes.isSetAside((it.opt("folderType") as? String)?.takeIf(String::isNotEmpty), known)
        }
        if (asideEntries.isEmpty() && asideGroups.isEmpty()) return Bundle()
        val entryIds = asideEntries.mapTo(hashSetOf()) { it.optString("id") }
        val groupIds = asideGroups.mapTo(hashSetOf()) { it.optString("id") }
        val (asideLinks, keptLinks) = partition(links) { it.optString("entryId") in entryIds || it.optString("groupId") in groupIds }
        val (asidePhotos, keptPhotos) = partition(photos) { it.optString("entryId") in entryIds }
        root.put("entries", JSONArray(keptEntries)).put("groups", JSONArray(keptGroups))
            .put("links", JSONArray(keptLinks)).put("photos", JSONArray(keptPhotos))
        return Bundle(JSONArray(asideEntries), JSONArray(asideGroups), JSONArray(asideLinks), JSONArray(asidePhotos))
    }

    /**
     * Adds [bundle] back into [root] for a backup or a pairing copy, without its `file` names. An item whose ID the
     * root already holds stays out, and so do its links and photos.
     */
    fun merge(root: JSONObject, bundle: Bundle) {
        fun ids(name: String) = objects(root.optJSONArray(name) ?: JSONArray()).mapTo(hashSetOf()) { it.optString("id") }
        val entryIds = ids("entries")
        val groupIds = ids("groups")
        val photoIds = ids("photos")
        val addedEntries = objects(bundle.entries).filter { it.optString("id") !in entryIds }
        val addedGroups = objects(bundle.groups).filter { it.optString("id") !in groupIds }
        val allEntries = entryIds + addedEntries.map { it.optString("id") }
        val allGroups = groupIds + addedGroups.map { it.optString("id") }
        val added = addedEntries.mapTo(hashSetOf()) { it.optString("id") }
        val addedGroupIds = addedGroups.mapTo(hashSetOf()) { it.optString("id") }
        val existingLinks = objects(root.optJSONArray("links") ?: JSONArray())
            .mapTo(hashSetOf()) { it.optString("entryId") to it.optString("groupId") }
        fun append(name: String, items: List<JSONObject>) {
            val array = root.optJSONArray(name) ?: JSONArray().also { root.put(name, it) }
            items.forEach(array::put)
        }
        append("entries", addedEntries)
        append("groups", addedGroups)
        append("links", objects(bundle.links).filter {
            val pair = it.optString("entryId") to it.optString("groupId")
            (pair.first in added || pair.second in addedGroupIds) && pair.first in allEntries && pair.second in allGroups &&
                pair !in existingLinks
        })
        append("photos", objects(bundle.photos).filter { it.optString("entryId") in added && it.optString("id") !in photoIds }
            .map { photo -> JSONObject(photo.toString()).apply { remove("file") } })
    }

    /** Splits [bundle] into what [known] reads now (to add to the vault) and what stays aside. */
    fun takeKnown(bundle: Bundle, known: Set<String>): Pair<Bundle, Bundle> {
        val root = JSONObject().put("entries", JSONArray(bundle.entries.toString())).put("groups", JSONArray(bundle.groups.toString()))
            .put("links", JSONArray(bundle.links.toString())).put("photos", JSONArray(bundle.photos.toString()))
        val stillAside = split(root, known)
        return Bundle(root.getJSONArray("entries"), root.getJSONArray("groups"), root.getJSONArray("links"),
            root.getJSONArray("photos")) to stillAside
    }

    /** [bundle] with only the photos whose kept image file [readable] accepts. */
    fun withPhotos(bundle: Bundle, readable: (String) -> Boolean): Bundle = Bundle(bundle.entries, bundle.groups, bundle.links,
        JSONArray(objects(bundle.photos).filter { photo -> (photo.opt("file") as? String)?.takeIf(String::isNotBlank)?.let(readable) == true }))

    /** The items and folders [bundle] keeps, as ("entry" or "group", ID), for a pairing copy's witness check. */
    fun present(bundle: Bundle): Set<Pair<String, String>> =
        (objects(bundle.entries).map { "entry" to it.optString("id") } + objects(bundle.groups).map { "group" to it.optString("id") }).toSet()

    /** The kept image files [bundle] names. */
    fun photoFiles(bundle: Bundle): List<String> = objects(bundle.photos).mapNotNull { (it.opt("file") as? String)?.takeIf(String::isNotBlank) }

    private fun objects(array: JSONArray): List<JSONObject> = (0 until array.length()).mapNotNull { array.optJSONObject(it) }

    private fun partition(array: JSONArray, aside: (JSONObject) -> Boolean): Pair<List<JSONObject>, List<Any>> {
        val asideItems = mutableListOf<JSONObject>()
        val kept = mutableListOf<Any>()
        // Anything that isn't an object stays in place for the backup's own checks.
        for (index in 0 until array.length()) {
            val item = array.get(index)
            if (item is JSONObject && aside(item)) asideItems += item else kept += item
        }
        return asideItems to kept
    }
}
