package com.discord.widgets.user.badges

import android.os.Bundle
import com.discord.stores.StoreStream
import java.security.MessageDigest

/** Route snapshots are tied to the opening account/session, including after process restoration. */
internal object BadgeSession {
    const val USER_ID = "badge_user_id"
    private const val ACCOUNT_ID = "badge_account_id"
    private const val SESSION = "badge_session"

    fun fingerprint(token: String?) = MessageDigest.getInstance("SHA-256")
        .digest(token.orEmpty().toByteArray()).joinToString("") { "%02x".format(it) }

    fun arguments(userId: Long): Bundle = Bundle().apply {
        putLong(USER_ID, userId)
        putLong(ACCOUNT_ID, StoreStream.getUsers().getMe().id)
        putString(SESSION, fingerprint(StoreStream.getAuthentication().getAuthState()?.token))
    }

    fun current(args: Bundle): Boolean = matches(args.getLong(ACCOUNT_ID), args.getString(SESSION),
        StoreStream.getUsers().getMe().id, StoreStream.getAuthentication().getAuthState()?.token)

    internal fun matches(savedOwner: Long, savedSession: String?, owner: Long, token: String?) =
        owner > 0 && savedOwner == owner && !token.isNullOrEmpty() && savedSession == fingerprint(token)
}
