package com.discord.plugins

import android.content.Context
import java.io.File
import mmaarij.axycord.plugins.api.PLUGIN_API_LEVEL
import rx.Observable

/** Updates only the installed official SuperPlugin; this is not a general plugin installer. */
internal object SuperPluginUpdates {
    const val ID = "mmaarij123.axycord.superplugin"
    internal const val SIGNER = "8d73ef490a08d311c617b8ac38d30ae83fdcfb1cc003bb7082a3e806f2eb044c"
    private val releaseApk = Regex(
        "https://github\\.com/mmaarij123/SuperPlugin/releases/download/[a-zA-Z0-9][a-zA-Z0-9._-]*/SuperPlugin-[a-zA-Z0-9._-]+\\.apk",
    )

    data class Result(val entry: PluginIndex.Entry? = null, val blocked: Boolean = false)

    fun check(context: Context, installed: Long): Observable<Result> = PluginIndex.fetchFreshOfficial().map { catalog ->
        select(catalog, installed, PLUGIN_API_LEVEL) { PluginIndex.isSameSignerUpgrade(context, it) }
    }

    internal fun select(
        catalog: List<PluginIndex.Entry>,
        installed: Long,
        api: Int,
        canUpgrade: (PluginIndex.Entry) -> Boolean,
    ): Result {
        val official = catalog.filter { it.id == ID && it.packageName == ID }
        check(official.isNotEmpty()) { "SuperPlugin missing from catalog" }
        val newest = official.filter { it.versionCode > installed }
        if (newest.isEmpty()) return Result()
        val entry = newest.filter { supported(it, api) }.maxByOrNull { it.versionCode }
        return if (entry != null && canUpgrade(entry)) Result(entry) else Result(blocked = true)
    }

    fun download(context: Context, entry: PluginIndex.Entry): Observable<File> {
        require(supported(entry, PLUGIN_API_LEVEL))
        return PluginIndex.downloadUpdate(context, entry)
    }

    private fun supported(entry: PluginIndex.Entry, api: Int): Boolean =
        entry.id == ID && entry.packageName == ID && entry.variant == null &&
            !entry.versionName.isNullOrBlank() && entry.pluginApiMinimum in 1..api &&
            entry.normalizedSigner() == SIGNER && releaseApk.matches(entry.apkUrl.orEmpty())
}
