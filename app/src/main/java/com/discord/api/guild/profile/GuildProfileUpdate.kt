package com.discord.api.guild.profile

import com.discord.nullserializable.NullSerializable

/** Sparse profile settings. Tag/badge fields are deliberately absent from this editor's writes. */
data class GuildProfileUpdate(
    val name: String? = null,
    val icon: NullSerializable<String>? = null,
    val description: String? = null,
    val brandColorPrimary: NullSerializable<String>? = null,
    val traits: List<GuildProfile.Trait>? = null,
    val visibility: Int? = null,
) {
    fun validate() {
        require(name == null || name.length in 2..100) { "Server name must contain 2–100 characters" }
        require(description == null || description.length <= 300) { "Description can contain up to 300 characters" }
        require(traits == null || traits.size <= 5 && traits.all { it.label.isNotBlank() }) { "Add up to five traits with a label" }
        require(visibility == null || visibility in 1..3)
    }
}
