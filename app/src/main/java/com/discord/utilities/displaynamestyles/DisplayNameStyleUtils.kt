package com.discord.utilities.displaynamestyles

import com.discord.api.user.DisplayNameStyles
import com.discord.api.user.UserProfile
import com.discord.stores.StoreStream
import com.discord.models.member.GuildMember
import com.discord.models.user.User
import com.discord.api.user.User as ApiUser
import com.discord.utilities.feature.FeatureFlags

/** Which style a name should be drawn with, given where it is being drawn. */
object DisplayNameStyleUtils {

    /**
     * [guildMember]'s style if it has one, otherwise [user]'s.
     *
     * A per-server style replaces the account-wide one outright rather than filling in the fields
     * it leaves unset — the same rule the rest of the guild-member profile follows.
     */
    @JvmStatic
    fun resolve(user: User?, guildMember: GuildMember? = null): DisplayNameStyles? =
        guildMember?.displayNameStyles?.takeUnless { FeatureFlags.disableServerProfilesEnabled() }
            ?: user?.displayNameStyles

    /** Resolve the same user's profile response before the parallel user snapshot catches up. */
    internal fun resolveProfile(
        user: User,
        guildMember: GuildMember?,
        profile: UserProfile,
        disableServerProfiles: Boolean = FeatureFlags.disableServerProfilesEnabled(),
    ): DisplayNameStyles? {
        if (!disableServerProfiles) {
            val wireMember = profile.guildMember?.takeIf {
                it.user.id == user.id && (guildMember == null ||
                    profile.guildMemberProfile?.guildId == guildMember.guildId || it.guildId == guildMember.guildId)
            }
            if (wireMember?.displayNameStyles != null) {
                wireMember.displayNameStyles.value?.let { return it }
                // An explicit null removes the server override and falls through to the account.
            } else {
                guildMember?.displayNameStyles?.let { return it }
            }
        }
        if (profile.user.id == user.id) {
            profile.user.displayNameStyles?.let { return it.value }
        }
        return user.displayNameStyles
    }

    /**
     * The same rule for a caller holding the wire user rather than the model one.
     *
     * A message keeps its author in wire form, and converting one per bound row to read a single
     * field would allocate down the whole list.
     */
    @JvmStatic
    fun resolve(user: ApiUser?, guildMember: GuildMember? = null): DisplayNameStyles? =
        guildMember?.displayNameStyles?.takeUnless { FeatureFlags.disableServerProfilesEnabled() }
            ?: user?.let { wire ->
                // Older messages and DM recipients may omit the field. Explicit null clears it.
                if (wire.displayNameStyles != null) wire.displayNameStyles.value
                else StoreStream.getUsers().getUsers()[wire.id]?.displayNameStyles
            }
}
