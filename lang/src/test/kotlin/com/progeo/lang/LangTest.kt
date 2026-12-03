package com.progeo.lang

import org.junit.After
import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals

class LangTest {
    private val before = Locale.getDefault()

    @After
    fun restore() {
        Locale.setDefault(before)
        Lang.override = null
    }

    @Test
    fun `German phones get German, every other language English`() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("Hallo", tr("Hello", "Hallo"))
        Locale.setDefault(Locale("de", "AT"))
        assertEquals("Hallo", tr("Hello", "Hallo"))
        Locale.setDefault(Locale.FRANCE)
        assertEquals("Hello", tr("Hello", "Hallo"))
        Locale.setDefault(Locale.US)
        assertEquals("Hello", tr("Hello", "Hallo"))
    }

    @Test
    fun `the override wins and counts pick singular or plural`() {
        Locale.setDefault(Locale.US)
        Lang.override = Lang.GERMAN
        assertEquals("1 Profil", trCount(1, "profile", "profiles", "Profil", "Profile"))
        assertEquals("3 Profile", trCount(3, "profile", "profiles", "Profil", "Profile"))
        Lang.override = Lang.ENGLISH
        assertEquals("3 profiles", trCount(3, "profile", "profiles", "Profil", "Profile"))
    }
}
