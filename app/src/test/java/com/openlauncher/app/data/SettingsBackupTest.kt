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
}
