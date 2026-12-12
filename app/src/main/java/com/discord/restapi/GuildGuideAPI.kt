package com.discord.restapi

import com.discord.api.guild.guide.GuildGuideCompletions
import com.discord.api.guild.guide.GuildGuideMetadata
import com.discord.api.guild.guide.GuildGuideSettings
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import rx.Observable

/** Member-facing endpoints; guide configuration stays in Discord's admin UI. */
interface GuildGuideAPI {
    @GET("guilds/{guildId}/new-member-welcome")
    fun getGuildGuide(@Path("guildId") guildId: Long): Observable<Response<GuildGuideSettings>>

    @GET("guilds/{guildId}/new-member-actions")
    fun getGuildGuideCompletions(@Path("guildId") guildId: Long): Observable<Response<GuildGuideCompletions>>

    @POST("guilds/{guildId}/new-member-action/{channelId}")
    fun completeGuildGuideTask(
        @Path("guildId") guildId: Long,
        @Path("channelId") channelId: Long,
    ): Observable<Response<GuildGuideCompletions>>

    @GET("guilds/{guildId}")
    fun getGuildGuideMetadata(
        @Path("guildId") guildId: Long,
        @Query("with_counts") withCounts: Boolean = true,
    ): Observable<GuildGuideMetadata>
}
