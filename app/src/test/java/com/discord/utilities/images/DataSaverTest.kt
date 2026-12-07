package com.discord.utilities.images

import com.discord.utilities.cache.SharedPreferencesProvider
import com.discord.utilities.feature.ClientPreferenceSnapshotTest.MemoryPreferences
import com.discord.utilities.feature.ClientSettings
import com.discord.utilities.feature.FeatureFlags
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class DataSaverTest {
    @Before fun setup() = SharedPreferencesProvider.setInstanceForTesting(MemoryPreferences())
    @After fun cleanup() = SharedPreferencesProvider.setInstanceForTesting(null)

    @Test fun `loading stays unchanged until the mode is explicitly enabled`() {
        assertFalse(ClientSettings.dataSaver.default)
        assertFalse(DataSaver.holds("https://cdn.example/attachments/default.png"))
        FeatureFlags.setDataSaverEnabled(true)
        assertTrue(DataSaver.holds("https://cdn.example/attachments/opt-in.png"))
        assertFalse(DataSaver.holds("https://cdn.example/avatars/avatar.png"))
        assertFalse(DataSaver.holds(null))
    }

    @Test fun `explicitly loaded media remains revealed at another requested size`() {
        FeatureFlags.setDataSaverEnabled(true)
        val url = "https://cdn.example/attachments/${UUID.randomUUID()}.png"
        assertTrue(DataSaver.holds("$url?width=128"))
        DataSaver.reveal("$url?width=128")
        assertFalse(DataSaver.holds("$url?width=512&format=webp"))
    }

    @Test fun `long sessions retain only a bounded set of explicit loads`() {
        FeatureFlags.setDataSaverEnabled(true)
        val prefix = "https://cdn.example/attachments/${UUID.randomUUID()}/"
        repeat(1025) { DataSaver.reveal("$prefix$it.png") }
        assertTrue(DataSaver.holds("${prefix}0.png"))
        assertFalse(DataSaver.holds("${prefix}1024.png"))
    }
}
