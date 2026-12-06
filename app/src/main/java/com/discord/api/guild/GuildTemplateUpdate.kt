package com.discord.api.guild

/** Discord's template metadata contract. Empty descriptions explicitly clear the field. */
data class GuildTemplateUpdate(val name: String? = null, val description: String? = null) {
    fun validate() {
        require(name == null || name.length in 1..100) { "Template title must contain 1–100 characters." }
        require(description == null || description.length <= 120) { "Template description must contain at most 120 characters." }
    }
}
