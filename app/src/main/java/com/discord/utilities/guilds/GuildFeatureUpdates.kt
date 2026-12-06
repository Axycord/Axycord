package com.discord.utilities.guilds

import com.discord.api.guild.Guild
import com.discord.api.guild.GuildFeaturePatch
import com.discord.restapi.RestAPIInterface
import com.discord.restapi.RestAPIParams
import com.discord.api.permission.Permission
import com.discord.stores.StoreStream
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rest.RestAPI
import rx.Observable

/** Read the current string set immediately before a feature change; never reconstruct it from enums. */
object GuildFeatureUpdates {
    fun updateCurrent(
        guildId: Long,
        enable: Set<String> = emptySet(),
        disable: Set<String> = emptySet(),
        settings: RestAPIParams.UpdateGuild? = null,
        disableCommunity: RestAPIParams.DisableCommunity? = null,
        requiredPermission: Long = Permission.MANAGE_GUILD,
    ): Observable<Guild>? {
        val api = RestAPI.apiOrNull ?: return null
        val accountId = StoreStream.getUsers().getMe().id
        return update(api, guildId, enable, disable, settings, disableCommunity) {
            val me = StoreStream.getUsers().getMe()
            val guild = StoreStream.getGuilds().getGuild(guildId)
            me.id == accountId && guild != null && PermissionUtils.canAndIsElevated(requiredPermission,
                StoreStream.getPermissions().getGuildPermissions()[guildId], me.mfaEnabled, guild.mfaLevel)
        }
    }

    fun update(
        api: RestAPIInterface,
        guildId: Long,
        enable: Set<String> = emptySet(),
        disable: Set<String> = emptySet(),
        settings: RestAPIParams.UpdateGuild? = null,
        disableCommunity: RestAPIParams.DisableCommunity? = null,
        canWrite: () -> Boolean = { true },
    ): Observable<Guild> {
        require(enable.intersect(disable).isEmpty())
        return api.getGuildFeatureSnapshot(guildId).flatMap { snapshot ->
            val current = snapshot.features
                ?: return@flatMap Observable.error<Guild>(IllegalStateException("Server features are unavailable. Reload before saving."))
            if (!canWrite()) return@flatMap Observable.error<Guild>(IllegalStateException("Server access changed. Reopen server settings."))
            api.updateGuildFeatures(guildId, GuildFeaturePatch(
                (current.filterNot { it in disable } + enable).distinct(), settings, disableCommunity,
            ))
        }
    }
}
