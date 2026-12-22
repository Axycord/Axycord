package com.discord.utilities.feature

import com.discord.utilities.cache.SharedPreferencesProvider
import android.content.SharedPreferences
import rx.Observable
import rx.subscriptions.Subscriptions

object FeatureFlags {
    fun componentsV2FixEnabled() = enabled(ClientSettings.componentsV2Fix)
    fun setComponentsV2FixEnabled(enabled: Boolean) = setEnabled(ClientSettings.componentsV2Fix, enabled)
    fun activeNowEnabled() = enabled(ClientSettings.activeNow)
    fun setActiveNowEnabled(enabled: Boolean) = setEnabled(ClientSettings.activeNow, enabled)

    internal fun observeActiveNowEnabled() = observeEnabled(ClientSettings.activeNow)

    fun iconPackEnabled() = enabled(ClientSettings.iconPackEnabled)
    fun setIconPackEnabled(enabled: Boolean) = setEnabled(ClientSettings.iconPackEnabled, enabled)
    fun iconPackSelection(): String = normalizeIconPack(
        SharedPreferencesProvider.getOrNull()?.let(ClientSettings.iconPackSelection::get),
    )
    fun setIconPackSelection(selection: String) =
        ClientSettings.iconPackSelection.set(SharedPreferencesProvider.get(), normalizeIconPack(selection))
    fun activeIconPack(): String? = iconPackSelection().takeIf { iconPackEnabled() && it != "default" }
    fun minimalIconsEnabled() = activeIconPack() == "minimal"
    internal val iconPackSelections = listOf("default", "minimal", "duotone", "solid", "rounded", "glass")
    internal fun normalizeIconPack(selection: String?): String =
        selection?.takeIf(iconPackSelections::contains) ?: "default"

    fun latexRendererEnabled() = enabled(ClientSettings.latexRenderer)
    fun setLatexRendererEnabled(enabled: Boolean) = setEnabled(ClientSettings.latexRenderer, enabled)
    internal fun observeLatexRendererEnabled() = observeEnabled(ClientSettings.latexRenderer)

    fun codeSyntaxHighlightingEnabled() = enabled(ClientSettings.codeSyntaxHighlighting)
    fun setCodeSyntaxHighlightingEnabled(enabled: Boolean) = setEnabled(ClientSettings.codeSyntaxHighlighting, enabled)
    internal fun observeCodeSyntaxHighlightingEnabled() = observeEnabled(ClientSettings.codeSyntaxHighlighting)

    private fun observeEnabled(setting: ClientSettings.BooleanSetting): Observable<Boolean> = Observable.defer {
        val preferences = SharedPreferencesProvider.getOrNull()
        if (preferences == null) Observable.just(setting.default)
        else Observable.create<Boolean> { subscriber ->
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (!subscriber.isUnsubscribed && (key == null || key == setting.key)) {
                    subscriber.onNext(setting.get(preferences))
                }
            }
            preferences.registerOnSharedPreferenceChangeListener(listener)
            subscriber.add(Subscriptions.create { preferences.unregisterOnSharedPreferenceChangeListener(listener) })
            if (!subscriber.isUnsubscribed) subscriber.onNext(setting.get(preferences))
        }
    }.distinctUntilChanged()

    fun orbsShopEnabled() = enabled(ClientSettings.orbsShop)
    fun setOrbsShopEnabled(enabled: Boolean) = setEnabled(ClientSettings.orbsShop, enabled)
    fun questsEnabled() = enabled(ClientSettings.quests)
    fun setQuestsEnabled(enabled: Boolean) = setEnabled(ClientSettings.quests, enabled)
    fun friendsCallShortcutEnabled() = enabled(ClientSettings.friendsCallShortcut)
    fun setFriendsCallShortcutEnabled(enabled: Boolean) = setEnabled(ClientSettings.friendsCallShortcut, enabled)
    fun friendsChatShortcutEnabled() = enabled(ClientSettings.friendsChatShortcut)
    fun setFriendsChatShortcutEnabled(enabled: Boolean) = setEnabled(ClientSettings.friendsChatShortcut, enabled)
    fun leftSwipeToReplyEnabled() = enabled(ClientSettings.leftSwipeToReply)
    fun setLeftSwipeToReplyEnabled(enabled: Boolean) = setEnabled(ClientSettings.leftSwipeToReply, enabled)
    fun doubleTapToReactEnabled() = enabled(ClientSettings.doubleTapToReact)
    fun setDoubleTapToReactEnabled(enabled: Boolean) = setExclusiveGesture(ClientSettings.doubleTapToReact, ClientSettings.tapTap, enabled)
    fun voiceMessagesEnabled() = enabled(ClientSettings.voiceMessages)
    fun setVoiceMessagesEnabled(enabled: Boolean) = setEnabled(ClientSettings.voiceMessages, enabled)
    // Prefer reactions if an old backup has both gestures enabled.
    fun tapTapEnabled() = enabled(ClientSettings.tapTap) && !doubleTapToReactEnabled()
    fun setTapTapEnabled(enabled: Boolean) = setExclusiveGesture(ClientSettings.tapTap, ClientSettings.doubleTapToReact, enabled)
    fun tapTapReplyOwnEnabled() = enabled(ClientSettings.tapTapReplyOwn)
    fun setTapTapReplyOwnEnabled(enabled: Boolean) = setEnabled(ClientSettings.tapTapReplyOwn, enabled)
    fun noReplyPingEnabled() = enabled(ClientSettings.noReplyPing)
    fun setNoReplyPingEnabled(enabled: Boolean) = setEnabled(ClientSettings.noReplyPing, enabled)
    fun fetchUncachedUsersEnabled() = enabled(ClientSettings.fetchUncachedUsers)
    fun setFetchUncachedUsersEnabled(enabled: Boolean) = setEnabled(ClientSettings.fetchUncachedUsers, enabled)
    fun viewProfileImagesEnabled() = enabled(ClientSettings.viewProfileImages)
    fun setViewProfileImagesEnabled(enabled: Boolean) = setEnabled(ClientSettings.viewProfileImages, enabled)
    fun disableServerProfilesEnabled() = enabled(ClientSettings.disableServerProfiles)
    /** Read through [com.discord.stores.Favorites.isEnabled]; set only through `Favorites.setEnabled`. */
    fun favoritesServerEnabled() = enabled(ClientSettings.favoritesServer)
    fun setFavoritesServerEnabled(enabled: Boolean) = setEnabled(ClientSettings.favoritesServer, enabled)
    fun setDisableServerProfilesEnabled(enabled: Boolean) = setEnabled(ClientSettings.disableServerProfiles, enabled)
    fun chatboxCustomizationsEnabled() = enabled(ClientSettings.chatboxCustomizations)
    fun setChatboxCustomizationsEnabled(enabled: Boolean) = setEnabled(ClientSettings.chatboxCustomizations, enabled)
    fun dmListCustomizationsEnabled() = enabled(ClientSettings.dmListCustomizations)
    fun setDmListCustomizationsEnabled(enabled: Boolean) = setEnabled(ClientSettings.dmListCustomizations, enabled)
    fun channelSidebarCustomizationsEnabled() = enabled(ClientSettings.channelSidebarCustomizations)
    fun setChannelSidebarCustomizationsEnabled(enabled: Boolean) = setEnabled(ClientSettings.channelSidebarCustomizations, enabled)
    fun footerCustomizationsEnabled() = enabled(ClientSettings.footerCustomizations)
    fun setFooterCustomizationsEnabled(enabled: Boolean) = setEnabled(ClientSettings.footerCustomizations, enabled)
    fun profilePopoutCustomizationsEnabled() = enabled(ClientSettings.profilePopoutCustomizations)
    fun setProfilePopoutCustomizationsEnabled(enabled: Boolean) = setEnabled(ClientSettings.profilePopoutCustomizations, enabled)
    fun profileTabCustomizationsEnabled() = enabled(ClientSettings.profileTabCustomizations)
    fun setProfileTabCustomizationsEnabled(enabled: Boolean) = setEnabled(ClientSettings.profileTabCustomizations, enabled)
    fun headerCustomizationsEnabled() = enabled(ClientSettings.headerCustomizations)
    fun setHeaderCustomizationsEnabled(enabled: Boolean) = setEnabled(ClientSettings.headerCustomizations, enabled)
    fun typingUserAvatarsEnabled() = enabled(ClientSettings.typingUserAvatars)
    fun setTypingUserAvatarsEnabled(enabled: Boolean) = setEnabled(ClientSettings.typingUserAvatars, enabled)
    fun whoReactedEnabled() = enabled(ClientSettings.whoReacted)
    fun setWhoReactedEnabled(enabled: Boolean) = setEnabled(ClientSettings.whoReacted, enabled)
    fun hideSuggestedChannelsEnabled() = enabled(ClientSettings.hideSuggestedChannels)
    fun setHideSuggestedChannelsEnabled(enabled: Boolean) = setEnabled(ClientSettings.hideSuggestedChannels, enabled)
    fun hideBlockedMessagesEnabled() = enabled(ClientSettings.hideBlockedMessages)
    fun setHideBlockedMessagesEnabled(enabled: Boolean) = setEnabled(ClientSettings.hideBlockedMessages, enabled)
    fun hideIgnoredMessagesEnabled() = enabled(ClientSettings.hideIgnoredMessages)
    fun setHideIgnoredMessagesEnabled(enabled: Boolean) = setEnabled(ClientSettings.hideIgnoredMessages, enabled)
    fun chatStatusIndicatorsEnabled() = enabled(ClientSettings.chatStatusIndicators)
    fun setChatStatusIndicatorsEnabled(enabled: Boolean) = setEnabled(ClientSettings.chatStatusIndicators, enabled)
    fun headerStatusIndicatorsEnabled() = enabled(ClientSettings.headerStatusIndicators)
    fun setHeaderStatusIndicatorsEnabled(enabled: Boolean) = setEnabled(ClientSettings.headerStatusIndicators, enabled)
    fun moreGifProvidersEnabled() = enabled(ClientSettings.moreGifProviders)
    fun setMoreGifProvidersEnabled(enabled: Boolean) = setEnabled(ClientSettings.moreGifProviders, enabled)
    fun gifUrlToInputEnabled() = enabled(ClientSettings.gifUrlToInput)
    fun setGifUrlToInputEnabled(enabled: Boolean) = setEnabled(ClientSettings.gifUrlToInput, enabled)
    fun quickMessageActionsEnabled() = enabled(ClientSettings.quickMessageActions)
    fun copyInlineCodeEnabled() = enabled(ClientSettings.copyInlineCode)
    fun setCopyInlineCodeEnabled(enabled: Boolean) = setEnabled(ClientSettings.copyInlineCode, enabled)
    fun mediaMosaicEnabled() = enabled(ClientSettings.mediaMosaic)
    fun setMediaMosaicEnabled(enabled: Boolean) = setEnabled(ClientSettings.mediaMosaic, enabled)
    fun dataSaverEnabled() = enabled(ClientSettings.dataSaver)
    fun setDataSaverEnabled(enabled: Boolean) = setEnabled(ClientSettings.dataSaver, enabled)
    fun dataSaverMeteredOnly() = enabled(ClientSettings.dataSaverMeteredOnly)
    fun setDataSaverMeteredOnly(enabled: Boolean) = setEnabled(ClientSettings.dataSaverMeteredOnly, enabled)
    fun skipDeleteConfirmationEnabled() = enabled(ClientSettings.skipDeleteConfirmation)
    fun setSkipDeleteConfirmationEnabled(enabled: Boolean) =
        setEnabled(ClientSettings.skipDeleteConfirmation, enabled)
    fun setQuickMessageActionsEnabled(enabled: Boolean) = setEnabled(ClientSettings.quickMessageActions, enabled)
    fun messageCustomizationsEnabled() = enabled(ClientSettings.messageCustomizations)
    fun setMessageCustomizationsEnabled(enabled: Boolean) = setEnabled(ClientSettings.messageCustomizations, enabled)
    fun messageLimitCounterEnabled() = enabled(ClientSettings.messageLimitCounter)
    fun setMessageLimitCounterEnabled(enabled: Boolean) = setEnabled(ClientSettings.messageLimitCounter, enabled)
    fun avatarDecorationsEnabled() = enabled(ClientSettings.avatarDecorations)
    fun setAvatarDecorationsEnabled(enabled: Boolean) = setEnabled(ClientSettings.avatarDecorations, enabled)
    fun nameplatesEnabled() = enabled(ClientSettings.nameplates)
    fun setNameplatesEnabled(enabled: Boolean) = setEnabled(ClientSettings.nameplates, enabled)
    fun profileEffectsEnabled() = enabled(ClientSettings.profileEffects)
    fun setProfileEffectsEnabled(enabled: Boolean) = setEnabled(ClientSettings.profileEffects, enabled)
    fun profileFramesEnabled() = enabled(ClientSettings.profileFrames)
    fun setProfileFramesEnabled(enabled: Boolean) = setEnabled(ClientSettings.profileFrames, enabled)
    fun nitroSpoofEnabled() = enabled(ClientSettings.nitroSpoof)
    fun setNitroSpoofEnabled(enabled: Boolean) = setEnabled(ClientSettings.nitroSpoof, enabled)
    fun silentTypingEnabled() = enabled(ClientSettings.silentTyping)
    fun setSilentTypingEnabled(enabled: Boolean) = setEnabled(ClientSettings.silentTyping, enabled)
    fun capitalizeSentencesEnabled() = enabled(ClientSettings.capitalizeSentences)
    fun setCapitalizeSentencesEnabled(enabled: Boolean) = setEnabled(ClientSettings.capitalizeSentences, enabled)
    fun smoothKeyboardEnabled() = enabled(ClientSettings.smoothKeyboard)
    fun setSmoothKeyboardEnabled(enabled: Boolean) = setEnabled(ClientSettings.smoothKeyboard, enabled)
    fun maximumRefreshRateEnabled() = enabled(ClientSettings.maximumRefreshRate)
    fun setMaximumRefreshRateEnabled(enabled: Boolean) = setEnabled(ClientSettings.maximumRefreshRate, enabled)
    fun folderIconOnlyEnabled() = enabled(ClientSettings.folderIconOnly)
    fun setFolderIconOnlyEnabled(enabled: Boolean) = setEnabled(ClientSettings.folderIconOnly, enabled)
    fun legacyUiEnabled() = enabled(ClientSettings.legacyUi)
    fun setLegacyUiEnabled(enabled: Boolean) = setEnabled(ClientSettings.legacyUi, enabled)
    fun readableRoleColorsEnabled() = enabled(ClientSettings.readableRoleColors)
    fun setReadableRoleColorsEnabled(enabled: Boolean) = setEnabled(ClientSettings.readableRoleColors, enabled)
    fun cloudSettingsBackupEnabled() = enabled(ClientSettings.cloudSettingsBackup)
    fun setCloudSettingsBackupEnabled(enabled: Boolean) = setEnabled(ClientSettings.cloudSettingsBackup, enabled)

    private fun setExclusiveGesture(
        setting: ClientSettings.BooleanSetting,
        other: ClientSettings.BooleanSetting,
        enabled: Boolean,
    ) {
        val preferences = SharedPreferencesProvider.get()
        val editor = preferences.edit().putBoolean(setting.key, enabled)
        if (enabled && other.get(preferences)) editor.putBoolean(other.key, false)
        editor.apply()
    }

    private fun enabled(setting: ClientSettings.Setting<Boolean>) =
        SharedPreferencesProvider.getOrNull()?.let(setting::get) ?: setting.default

    private fun setEnabled(setting: ClientSettings.Setting<Boolean>, enabled: Boolean) =
        setting.set(SharedPreferencesProvider.get(), enabled)
}
