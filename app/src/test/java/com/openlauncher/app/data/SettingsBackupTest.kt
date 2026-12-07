package com.openlauncher.app.data

import androidx.datastore.preferences.core.*
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsBackupTest {
    @Test fun everyTypeSurvivesARoundTrip() {
        val p = preferencesOf(
            booleanPreferencesKey("b") to true,
            intPreferencesKey("i") to -6736587,          // ARGB accent: negative int
            longPreferencesKey("l") to Long.MAX_VALUE,     // past a double's exact range
            floatPreferencesKey("f") to 1.3f,
            doublePreferencesKey("d") to 0.1,
            stringPreferencesKey("s") to """[{"id":"CLOCK"}]""",
            stringSetPreferencesKey("ss") to setOf("com.tw.bt", "com.tw.radio")
        )
        assertEquals(p, mutablePreferencesOf(*decodePrefs(encodePrefs(p)).toTypedArray()))
    }

    // backup() skips a copy identical to the newest, by comparing this text
    @Test fun sameSettingsGiveTheSameText() {
        val a = preferencesOf(intPreferencesKey("x") to 1, booleanPreferencesKey("a") to true,
            stringSetPreferencesKey("s") to linkedSetOf("b", "a"))
        val b = preferencesOf(stringSetPreferencesKey("s") to linkedSetOf("a", "b"),
            booleanPreferencesKey("a") to true, intPreferencesKey("x") to 1)
        assertEquals(encodePrefs(a), encodePrefs(b))
    }
}
