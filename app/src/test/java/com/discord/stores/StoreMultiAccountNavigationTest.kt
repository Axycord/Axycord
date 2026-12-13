package com.discord.stores

import android.content.ContextWrapper
import android.content.SharedPreferences
import com.discord.stores.authentication.AccountTokens
import com.discord.utilities.rest.ClientBackend
import com.google.gson.Gson
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import rx.schedulers.Schedulers

class StoreMultiAccountNavigationTest {

    @Test
    fun `navigation survives a restart and is dropped with the account`() {
        val preferences = memoryPreferences()
        val saved = StoreMultiAccount.Navigation(setOf(-5L, 7L), mapOf(10L to 11L, 0L to 12L), listOf(0L, 10L))
        store(preferences).saveNavigation(1L, saved)

        val restarted = store(preferences)
        assertEquals(saved, restarted.getNavigation(1L))

        restarted.removeAccountInternal(1L)
        assertNull(store(preferences).getNavigation(1L))
    }

    @Test
    fun pendingSwitchOnlyReadsTokensForTheSelectedBackend() {
        val preferences = memoryPreferences()
        val custom = ClientBackend.Backend(
            "https://chat.example.org/api/", "https://cdn.example.org", "https://cdn.example.org",
            "wss://gw.example.org", "https://chat.example.org",
        )
        preferences.edit().putString(
            StoreMultiAccount.CACHE_KEY_ACCOUNTS,
            Gson().toJson(
                listOf(
                    StoreMultiAccount.Account(1L, "discord", null, 0, null),
                    StoreMultiAccount.Account(2L, "custom", null, 0, null, backend = custom),
                ),
            ),
        ).apply()
        val tokens = AccountTokens(preferences)
        tokens.put(1L, "fixture-discord")
        tokens.put(2L, "fixture-custom")
        tokens.put(3L, "fixture-orphan")

        assertEquals("fixture-discord", StoreMultiAccount.cachedTokenForBackend(preferences, 1L, null))
        assertEquals("fixture-custom", StoreMultiAccount.cachedTokenForBackend(preferences, 2L, custom))
        assertNull(StoreMultiAccount.cachedTokenForBackend(preferences, 1L, custom))
        assertNull(StoreMultiAccount.cachedTokenForBackend(preferences, 2L, null))
        assertNull(StoreMultiAccount.cachedTokenForBackend(preferences, 3L, null))
        assertEquals("fixture-discord", tokens.get(1L))
        assertEquals("fixture-custom", tokens.get(2L))
    }

    private fun store(preferences: SharedPreferences) =
        StoreMultiAccount(Dispatcher(Schedulers.immediate()), AccountTokens(preferences), preferences)
            .apply { init(ContextWrapper(null)) }

    private fun memoryPreferences(): SharedPreferences {
        val values = linkedMapOf<String, Any?>()
        lateinit var editor: Any
        editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { _, method, args ->
            when (method.name) {
                "putString" -> editor.also { values[args[0] as String] = args[1] }
                "remove" -> editor.also { values.remove(args[0] as String) }
                "commit" -> true
                "apply" -> null
                else -> editor
            }
        }
        return Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getString" -> values[args[0]] ?: args[1]
                "edit" -> editor
                else -> null
            }
        } as SharedPreferences
    }
}
