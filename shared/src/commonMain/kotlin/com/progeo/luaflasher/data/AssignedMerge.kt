package com.progeo.luaflasher.data

import kotlinx.serialization.Serializable

/**
 * A profile staff assigned to this user on the server (portal: /staff/flasher/), as loaded by
 * [AssignedSync]. Set only while the phone's copy is the server's: editing it on the phone makes it
 * the phone's own profile (the stores drop the reference), so a later check never overwrites it.
 */
@Serializable
data class AssignedRef(
    /** The profile's id on the server. */
    val serverId: String,
    /** The server's version of the content on the phone. */
    val version: Int,
    val updatedAt: String? = null,
    val updatedBy: String? = null,
    /** When the phone loaded this version (ISO time). */
    val loadedAt: String,
)

/** A profile on the phone, as [AssignedMerge] sees it ([content]: compared with equals). */
data class LocalEntry<T>(val id: String, val name: String, val content: T, val assigned: AssignedRef?)

/** A profile assigned on the server. */
data class RemoteEntry<T>(
    val serverId: String,
    val name: String,
    val content: T,
    val version: Int,
    val updatedAt: String? = null,
    val updatedBy: String? = null,
)

sealed interface MergeStep<T> {
    /** A new server copy under [localId]. */
    data class Add<T>(val localId: String, val remote: RemoteEntry<T>) : MergeStep<T>

    /** The server copy [localId] (unchanged on the phone) gets the server's newer state. */
    data class Update<T>(val localId: String, val remote: RemoteEntry<T>) : MergeStep<T>

    /** The server copy [localId] is no longer assigned (and unchanged on the phone). */
    data class Remove<T>(val localId: String) : MergeStep<T>
}

/** What a check changed on the phone. */
data class MergeSummary(val added: Int = 0, val updated: Int = 0, val removed: Int = 0) {
    operator fun plus(other: MergeSummary) =
        MergeSummary(added + other.added, updated + other.updated, removed + other.removed)

    val changed: Boolean get() = added + updated + removed > 0
}

/**
 * How assigned profiles reach the phone's profiles. The rule: **a profile the phone already has is
 * never overwritten.**
 *
 * - The server copy of an assigned profile (its [AssignedRef]) follows the server: newer versions
 *   replace it, a removed assignment removes it. It is the server's, not the phone's: a copy edited
 *   on the phone no longer has an [AssignedRef] and is left alone.
 * - An assigned profile whose name a profile of the phone already has: with the same content
 *   nothing is added; with other content the server copy is added next to it and is
 *   **divergent** ([isDivergent]) - the phone's profile stays as it is.
 */
object AssignedMerge {

    fun <T> plan(local: List<LocalEntry<T>>, remote: List<RemoteEntry<T>>, newId: () -> String): List<MergeStep<T>> {
        val steps = ArrayList<MergeStep<T>>()
        val usedIds = local.map { it.id }.toMutableSet()
        val assignedIds = remote.map { it.serverId }.toSet()
        for (r in remote.distinctBy { it.serverId }) {
            val copy = local.firstOrNull { it.assigned?.serverId == r.serverId }
            if (copy != null) {
                if (copy.assigned?.version != r.version || copy.name != r.name || copy.content != r.content) {
                    steps += MergeStep.Update(copy.id, r)
                }
                continue
            }
            // The phone has this configuration under this name already: nothing to add.
            if (local.any { it.assigned == null && it.name == r.name && it.content == r.content }) continue
            val id = if (r.serverId !in usedIds) r.serverId else newId()
            usedIds += id
            steps += MergeStep.Add(id, r)
        }
        for (l in local) {
            val ref = l.assigned ?: continue
            if (ref.serverId !in assignedIds) steps += MergeStep.Remove(l.id)
        }
        return steps
    }

    /**
     * A server copy that differs from another profile of the same name on the phone - shown as
     * "divergent": the phone's own profile was kept, the server's configuration is not the same.
     */
    fun <T> isDivergent(entry: LocalEntry<T>, all: List<LocalEntry<T>>): Boolean =
        entry.assigned != null && all.any { it.id != entry.id && it.name == entry.name && it.content != entry.content }

    fun <T> divergentIds(all: List<LocalEntry<T>>): Set<String> =
        all.filter { isDivergent(it, all) }.map { it.id }.toSet()

    fun <T> summary(steps: List<MergeStep<T>>) = MergeSummary(
        added = steps.count { it is MergeStep.Add },
        updated = steps.count { it is MergeStep.Update },
        removed = steps.count { it is MergeStep.Remove },
    )
}
