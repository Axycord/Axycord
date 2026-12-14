package com.discord.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SuperPluginUpdatesTest {
    private val current = PluginIndex.Entry(
        id = SuperPluginUpdates.ID, packageName = SuperPluginUpdates.ID, name = "SuperPlugin",
        versionCode = 5, versionName = "3.0", pluginApiMinimum = 3,
        apkUrl = "https://github.com/mmaarij123/SuperPlugin/releases/download/v3.0/SuperPlugin-3.0.apk",
        signerSha256 = SuperPluginUpdates.SIGNER, sha256 = "a".repeat(64), size = 100,
    )

    @Test fun findsPublishedUpdateForOldInstallation() {
        val next = current.copy(versionCode = 6, versionName = "3.1")
        assertEquals(next, SuperPluginUpdates.select(listOf(current, next), 4, 3) { true }.entry)
    }

    @Test fun neverDowngradesOrReinstalls() {
        for (installed in listOf(5L, 6L)) {
            val result = SuperPluginUpdates.select(listOf(current), installed, 3) { error("No upgrade") }
            assertNull(result.entry)
            assertFalse(result.blocked)
        }
    }

    @Test fun requiresOfficialListing() {
        for (unrelated in listOf(current.copy(id = "other"), current.copy(packageName = "other.plugin"))) {
            assertThrows(IllegalStateException::class.java) {
                SuperPluginUpdates.select(listOf(unrelated), 4, 3) { true }
            }
        }
    }

    @Test fun rejectsWrongSignerSourcesAndUnsupportedVersions() {
        for (invalid in listOf(
            current.copy(signerSha256 = "f".repeat(64)),
            current.copy(apkUrl = "https://example.com/SuperPlugin.apk"),
            current.copy(apkUrl = "https://github.com/mmaarij123/SuperPlugin/releases/download/../SuperPlugin-3.0.apk"),
            current.copy(pluginApiMinimum = 4),
            current.copy(variant = "other"),
        )) {
            val result = SuperPluginUpdates.select(listOf(invalid), 4, 3) { error("Not an eligible update") }
            assertNull(result.entry)
            assertTrue(result.blocked)
        }
    }

    @Test fun rejectsAnInstalledCopyWithADifferentSigner() {
        val result = SuperPluginUpdates.select(listOf(current), 4, 3) { false }
        assertNull(result.entry)
        assertTrue(result.blocked)
    }
}
