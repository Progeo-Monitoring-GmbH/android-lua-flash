package com.progeo.luaflasher.data

import com.progeo.lang.Lang
import com.progeo.luaflasher.core.FlasherException
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals

/** The app speaks German on a German phone and English elsewhere (Lang.kt); unit tests run in English. */
class LanguageTest {
    private val assigned = AssignedRef("server-7011", 3, loadedAt = "2026-12-03T14:00:00+01:00")

    @After
    fun restore() {
        Lang.override = null
    }

    @Test
    fun `an assigned profile is labelled in the phone's language`() {
        val profile = Profile(name = "7011-01", assigned = assigned)
        Lang.override = Lang.ENGLISH
        assertEquals("7011-01 (assigned v3 · divergent)", profile.pickerLabel(divergent = true))
        Lang.override = Lang.GERMAN
        assertEquals("7011-01 (zugewiesen v3 · abweichend)", profile.pickerLabel(divergent = true))
        assertEquals("7011-01 (zugewiesen v3)", profile.pickerLabel(divergent = false))
    }

    @Test
    fun `a message is built in the language active when it is raised`() {
        Lang.override = Lang.GERMAN
        val german: FlasherException = NetworkException("timeout")
        Lang.override = Lang.ENGLISH
        val english: FlasherException = NetworkException("timeout")
        assertEquals("Der Release-Server ist nicht erreichbar. Prüf das Netzwerk und versuch es erneut.", german.userMessage)
        assertEquals("The release server cannot be reached. Check the network and retry.", english.userMessage)
    }
}
