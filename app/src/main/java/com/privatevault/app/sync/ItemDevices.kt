package com.privatevault.app.sync

/**
 * "On your devices" under an item (rule `item-devices-v1`, the same as Windows `src/lib/itemDevices.ts`;
 * shared vectors `sync-vectors/item-devices-v1.json`). Display only: it reads what sync already stores
 * and sends nothing.
 *
 * The item's current state is explained by one held change whose record version EQUALS it, its
 * witness (the change history compaction and enrollment checkpoints always keep, [KeepSet] rule 2).
 * Another active device has that change when its verified progress shows it applied the witness's
 * author up to the witness's sequence. A device that never reported is "not checked yet", and when
 * no held change explains the state, the line says nothing, so it never claims what it can't know.
 * Removed devices aren't counted; the watch isn't a sync member.
 */
internal object ItemDevicesRules {
    /** One held change of the item, without its payload. [counters] is its record version. */
    data class Held(val deviceId: String, val sequence: Long, val delete: Boolean, val counters: Map<String, Long>,
        val at: Long)

    data class Member(val deviceId: String, val name: String, val active: Boolean)

    /** The change that made the item what it is here. */
    data class Witness(val deviceId: String, val sequence: Long, val at: Long)

    enum class Has { YES, NOT_YET, NOT_CHECKED }

    data class Device(val deviceId: String, val name: String, val has: Has)

    /**
     * [changedHere]: the witness is this device's own change; otherwise [changedBy] is its author's name,
     * null when the author is no member this device knows. [devices]: the other active devices that
     * matter, sorted by name ignoring case, then by device ID (the author is left out: it has its own change).
     */
    data class Result(val changedHere: Boolean, val changedBy: String?, val at: Long, val devices: List<Device>) {
        val has get() = devices.filter { it.has == Has.YES }.map { it.name }
        val missing get() = devices.filter { it.has == Has.NOT_YET }.map { it.name }
        val notChecked get() = devices.filter { it.has == Has.NOT_CHECKED }.map { it.name }
        /** Every active device has it (true too when the author and this device are the only ones). */
        val all get() = devices.all { it.has == Has.YES }
        /** Info tone: a device has reported and doesn't have it yet. */
        val waiting get() = devices.any { it.has == Has.NOT_YET }
    }

    /** The held upsert whose version equals [state], the same tie-break as [KeepSet]; null when none does. */
    fun witness(state: Map<String, Long>?, changes: List<Held>): Witness? {
        if (state == null) return null
        return changes.filter { !it.delete && sameVersion(it.counters, state) }
            .maxWithOrNull(Comparator<Held> { left, right -> utf8Compare(left.deviceId, right.deviceId) }
                .thenBy { it.sequence })
            ?.let { Witness(it.deviceId, it.sequence, it.at) }
    }

    /**
     * The line's facts, or null when there's nothing honest to say: outside a sync group (no other active
     * device) or when no held change explains the item's state. [applied]: per active peer that has
     * reported verified progress, the head it applied of each author; a peer missing here never reported.
     */
    fun result(localId: String, members: List<Member>, state: Map<String, Long>?, changes: List<Held>,
        applied: Map<String, Map<String, Long>>): Result? {
        val active = members.filter { it.active && it.deviceId != localId }
        if (active.isEmpty()) return null
        val witness = witness(state, changes) ?: return null
        val author = members.firstOrNull { it.deviceId == witness.deviceId }
        val devices = active.filter { it.deviceId != witness.deviceId }.map { member ->
            val progress = applied[member.deviceId]
            val has = when {
                progress == null -> Has.NOT_CHECKED
                (progress[witness.deviceId] ?: 0L) >= witness.sequence -> Has.YES
                else -> Has.NOT_YET
            }
            Device(member.deviceId, member.name, has)
        }.sortedWith(Comparator<Device> { left, right -> left.name.compareTo(right.name, ignoreCase = true) }
            // Two devices with the same name keep one order on both apps.
            .thenComparator { left, right -> utf8Compare(left.deviceId, right.deviceId) })
        val here = witness.deviceId == localId
        return Result(here, if (here) null else author?.name, witness.at, devices)
    }

    /** The words of the line ([clause]); Android reads them from `strings_on_your_devices.xml`. */
    interface Words {
        fun allDevices(): String
        /** "on Laptop", "on Laptop and Tablet", "on 3 devices". */
        fun on(names: String): String
        /** "Laptop hasn't got it yet" ([count] 1), "Laptop and Tablet haven't got it yet". */
        fun notYet(names: String, count: Int): String
        fun notChecked(names: String): String
        fun two(first: String, second: String): String
        fun devices(count: Int): String
    }

    /** One name, two joined with "and", or a count from three. */
    fun names(list: List<String>, words: Words): String = when (list.size) {
        1 -> list[0]
        2 -> words.two(list[0], list[1])
        else -> words.devices(list.size)
    }

    /**
     * The device part of the line: "on all your devices" when every active device has it and there are none
     * or at least three to name; otherwise who has it, who hasn't yet and who wasn't checked, in that order.
     */
    fun clause(result: Result, words: Words): String {
        if (result.all && (result.devices.isEmpty() || result.devices.size >= 3)) return words.allDevices()
        val parts = mutableListOf<String>()
        result.has.takeIf { it.isNotEmpty() }?.let { parts += words.on(names(it, words)) }
        result.missing.takeIf { it.isNotEmpty() }?.let { parts += words.notYet(names(it, words), it.size) }
        result.notChecked.takeIf { it.isNotEmpty() }?.let { parts += words.notChecked(names(it, words)) }
        return parts.joinToString(" · ")
    }

    private fun sameVersion(left: Map<String, Long>, right: Map<String, Long>): Boolean =
        (left.keys + right.keys).all { (left[it] ?: 0L) == (right[it] ?: 0L) }

    private fun utf8Compare(left: String, right: String): Int {
        val a = left.toByteArray(Charsets.UTF_8)
        val b = right.toByteArray(Charsets.UTF_8)
        for (index in 0 until minOf(a.size, b.size)) {
            val compared = (a[index].toInt() and 0xff) - (b[index].toInt() and 0xff)
            if (compared != 0) return compared
        }
        return a.size - b.size
    }
}
