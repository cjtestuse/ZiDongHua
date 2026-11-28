package com.xm.zidonghua.core.base

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.*
import org.junit.Test

class PreferencesEnumTests {
    private enum class Mode { FIRST, SECOND }
    private val key = stringPreferencesKey("mode")
    @Test fun `missing and unknown enum values permit caller defaults`() {
        assertNull(mutablePreferencesOf().getEnum<Mode>(key))
        assertNull(mutablePreferencesOf(key to "REMOVED_VALUE").getEnum<Mode>(key))
        assertNull(mutablePreferencesOf(key to "").getEnum<Mode>(key))
    }
    @Test fun `known enum values round trip without changing semantics`() {
        val preferences = mutablePreferencesOf()
        preferences.setEnum(key, Mode.SECOND)
        assertEquals(Mode.SECOND, preferences.getEnum<Mode>(key))
        assertEquals("SECOND", preferences[key])
    }
}
