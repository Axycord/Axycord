package com.discord.api.channel

import com.discord.nullserializable.NullSerializable

data class VoiceChannelUpdate(
    val name: String? = null,
    val topic: String? = null,
    val nsfw: Boolean? = null,
    val userLimit: Int? = null,
    val bitrate: Int? = null,
    val rtcRegion: NullSerializable<String>? = null,
    val videoQualityMode: Int? = null,
    val rateLimitPerUser: Int? = null,
)
