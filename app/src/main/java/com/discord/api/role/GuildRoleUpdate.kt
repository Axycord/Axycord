package com.discord.api.role

import com.discord.nullserializable.NullSerializable

/** Only edited fields are sent; image/emoji removals are explicit JSON nulls. */
data class GuildRoleUpdate(
    val name: String? = null,
    val hoist: Boolean? = null,
    val mentionable: Boolean? = null,
    val color: Int? = null,
    val permissions: Long? = null,
    val icon: NullSerializable<String>? = null,
    val unicodeEmoji: NullSerializable<String>? = null,
    val colors: GuildRoleColors? = null,
)
