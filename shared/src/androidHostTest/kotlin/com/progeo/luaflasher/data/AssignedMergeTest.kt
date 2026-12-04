package com.progeo.luaflasher.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The rule of [AssignedMerge]: what the phone has is never overwritten; a different one of the same name is "divergent". */
class AssignedMergeTest {
    private fun ref(serverId: String, version: Int) = AssignedRef(serverId, version, loadedAt = "2026-12-03T14:00:00+01:00")
    private fun own(id: String, name: String, content: String) = LocalEntry(id, name, content, null)
    private fun copy(id: String, name: String, content: String, serverId: String, version: Int) =
        LocalEntry(id, name, content, ref(serverId, version))
    private fun remote(serverId: String, name: String, content: String, version: Int = 1) = RemoteEntry(serverId, name, content, version)

    private var ids = 0
    private fun plan(local: List<LocalEntry<String>>, remote: List<RemoteEntry<String>>) =
        AssignedMerge.plan(local, remote) { "new-${++ids}" }

    @Test
    fun `a new assigned profile is added under the server's id`() {
        val r = remote("s1", "7011-01", "A")
        assertEquals(listOf(MergeStep.Add("s1", r)), plan(emptyList(), listOf(r)))
    }

    @Test
    fun `the phone's own profile of that name is not overwritten - the server copy is added next to it, divergent`() {
        val mine = own("p1", "7011-01", "mine")
        val r = remote("s1", "7011-01", "server")

        val steps = plan(listOf(mine), listOf(r))

        assertEquals(listOf(MergeStep.Add("s1", r)), steps)
        val after = listOf(mine, copy("s1", "7011-01", "server", "s1", 1))
        assertEquals(setOf("s1"), AssignedMerge.divergentIds(after))
    }

    @Test
    fun `the same configuration under the same name is not added twice`() {
        assertEquals(emptyList(), plan(listOf(own("p1", "7011-01", "A")), listOf(remote("s1", "7011-01", "A"))))
    }

    @Test
    fun `the server copy follows the server - a newer version replaces it`() {
        val r = remote("s1", "7011-01", "B", version = 2)
        assertEquals(
            listOf(MergeStep.Update("s1", r)),
            plan(listOf(copy("s1", "7011-01", "A", "s1", 1)), listOf(r)),
        )
        // Same version, same content: nothing to do.
        assertEquals(emptyList(), plan(listOf(copy("s1", "7011-01", "B", "s1", 2)), listOf(r)))
    }

    @Test
    fun `a copy edited on the phone is the phone's own - the server's newer version comes next to it`() {
        // Edited: the store dropped the reference (ProfileStore.save), the id stays the server's.
        val edited = own("s1", "7011-01", "edited")
        val r = remote("s1", "7011-01", "B", version = 2)

        val steps = plan(listOf(edited), listOf(r))

        assertEquals(listOf(MergeStep.Add("new-1", r)), steps)
    }

    @Test
    fun `an assignment taken back removes the unchanged copy - never the phone's own profiles`() {
        val steps = plan(listOf(copy("s1", "7011-01", "A", "s1", 1), own("p1", "7011-02", "B")), emptyList())
        assertEquals(listOf(MergeStep.Remove<String>("s1")), steps)
    }

    @Test
    fun `an own profile alone is never divergent`() {
        val all = listOf(own("p1", "7011-01", "A"), own("p2", "7011-01", "B"), copy("s1", "7011-02", "C", "s1", 1))
        assertEquals(emptySet(), AssignedMerge.divergentIds(all))
    }

    @Test
    fun `the answer of GET assigned is read - entries it can't read are skipped`() {
        val answer = Json.parseToJsonElement(
            """
            {"profiles": [
               {"id": "s1", "kind": "lua", "name": "7011-01", "version": 3, "updated_by": "m.monteur",
                "config": {"device": {"device_hash": "7011-01", "project_id": "7011"}}, "config_py": null},
               {"id": "s2", "kind": "m5", "name": "7011-M5", "version": 1, "config": null,
                "config_py": "PLATFORM_PROJECT_ID = \"7011\"\n"},
               {"id": "s3", "kind": "lua", "name": "broken", "version": 1, "config": null},
               {"kind": "lua"}
             ],
             "routers": [{"serial": "6009511745", "model": "RUT901", "assigned_at": "2026-12-03T14:00:00+01:00",
                          "credentials": {"username": "admin", "password": "Own12345"}}]}
            """.trimIndent(),
        ).jsonObject

        val parsed = AssignedSync.parse(answer)

        assertEquals(listOf("s1"), parsed.lua.map { it.serverId })
        assertEquals(3, parsed.lua.single().version)
        assertEquals("m.monteur", parsed.lua.single().updatedBy)
        assertEquals(JsonPrimitive("7011"), parsed.lua.single().content["device"]!!.jsonObject["project_id"])
        assertEquals(listOf("s2"), parsed.m5.map { it.serverId })
        val router = parsed.routers.single()
        assertEquals("6009511745", router.serial)
        assertEquals("Own12345", router.password)
        assertTrue(router.model == "RUT901")
    }
}
