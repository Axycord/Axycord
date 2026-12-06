package com.discord.api.role

import com.discord.nullserializable.NullSerializable

/** Only edited fields are sent; image/emoji removals are explicit JSON nulls. */
data class GuildRoleSettingsUpdate(
    val name: String? = null,
    val hoist: Boolean? = null,
    val mentionable: Boolean? = null,
    val color: Int? = null,
    val permissions: Long? = null,
    val icon: NullSerializable<String>? = null,
    val unicodeEmoji: NullSerializable<String>? = null,
    val colors: GuildRoleColorsUpdate? = null,
) {
    fun rebasePermissions(previous: Long, current: Long): GuildRoleSettingsUpdate {
        val target = permissions ?: return this
        val changed = previous xor target
        return copy(permissions = (current and changed.inv()) or (target and changed))
    }
}

/** Every color slot is explicit so switching from holographic to gradient/solid clears old slots. */
data class GuildRoleColorsUpdate(val primaryColor: Int, val secondaryColor: NullSerializable<Int>, val tertiaryColor: NullSerializable<Int>) {
    constructor(primary: Int, secondary: Int?, tertiary: Int?) : this(primary,
        secondary?.let { NullSerializable.Value(it) } ?: NullSerializable.Null(),
        tertiary?.let { NullSerializable.Value(it) } ?: NullSerializable.Null())
}
