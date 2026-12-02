package com.discord.widgets.servers

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.TextView
import com.discord.R
import com.discord.api.channel.Channel
import com.discord.api.permission.Permission
import com.discord.app.AppBottomSheet
import com.discord.app.AppFragment
import com.discord.app.AppToast
import com.discord.app.appViewModels
import com.discord.databinding.WidgetServerSettingsOverviewAfkTimeoutBinding
import com.discord.databinding.WidgetServerSettingsOverviewBinding
import com.discord.dialogs.ImageUploadDialog
import com.discord.i18n.i18nPlural
import com.discord.media_picker.MediaPicker
import com.discord.models.guild.Guild
import com.discord.models.user.MeUser
import com.discord.nullserializable.NullSerializable
import com.discord.restapi.RestAPIParams
import com.discord.stores.StoreGuildProfiles
import com.discord.stores.StoreStream
import com.discord.utilities.icon.IconUtils
import com.discord.utilities.images.MGImages
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.utilities.view.extensions.setText
import com.discord.views.CheckedSetting
import com.discord.views.RadioManager
import com.discord.widgets.channels.WidgetChannelSelector
import com.discord.widgets.settings.SettingsNavigation
import com.discord.widgets.settings.SettingsStrings
import com.discord.widgets.settings.StatefulViews

/**
 * "Overview" server settings: name and icon, AFK channel and timeout, system channel and its
 * message flags, and the guild's default notification level.
 *
 * Reference: `com.discord.widgets.servers.WidgetServerSettingsOverview`. Every control writes into
 * [StatefulViews] rather than straight to the API, and one `PATCH /guilds/{id}` at the save FAB
 * commits the lot — so the screen has to keep rendering from the store without discarding pending
 * edits, which is exactly what `StatefulViews.get(id, serverValue)` provides.
 *
 * Two behaviours worth naming:
 * - **System-channel flags are stored inverted.** `systemChannelFlags` is a *suppression* bitmask, so
 *   a checked "send join messages" switch means the bit is **clear**.
 * - **"All messages" is disabled on a large guild.** Above Discord's member threshold the default
 *   notification level is forced to mentions-only, and the radio carries a tooltip saying why.
 *
 */
class WidgetServerSettingsOverview : AppFragment(R.layout.widget_server_settings_overview) {

    private val guildId: Long
        get() = arguments?.getLong(INTENT_EXTRA_GUILD_ID, INVALID_GUILD_ID)
            ?.takeIf { it != INVALID_GUILD_ID }
            ?: mostRecentIntent.getLongExtra(INTENT_EXTRA_GUILD_ID, INVALID_GUILD_ID)

    private val viewModel: ServerSettingsOverviewViewModel by appViewModels {
        ServerSettingsOverviewViewModel(guildId)
    }

    private val state = StatefulViews(
        R.id.overview_name,
        R.id.server_settings_overview_icon,
        R.id.afk_channel,
        R.id.afk_timeout_wrap,
        R.id.system_channel,
        R.id.system_channel_join,
        R.id.system_channel_join_replies,
        R.id.system_channel_boost,
        R.id.system_channel_guild_reminders,
        R.id.system_channel_role_subscription_purchase,
        R.id.system_channel_role_subscription_purchase_replies,
        R.id.system_channel_voice_hangout,
        R.id.premium_progress_bar,
        R.id.overview_description,
        R.id.upload_banner,
        R.id.upload_splash,
        STATE_ID_NOTIFICATION_DEFAULT,
    )

    private var hasOpenedAvatarPicker = false
    private var imageSelectedResult: ((String) -> Unit)? = null
    private var _binding: WidgetServerSettingsOverviewBinding? = null
    private val binding get() = requireNotNull(_binding)

    private lateinit var notificationRadios: RadioManager

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        _binding = WidgetServerSettingsOverviewBinding.bind(view)
        setActionBarDisplayHomeAsUpEnabled()
        setActionBarTitle(R.string.overview)
        retainInstance = true

        binding.header.iconLabel.text = SettingsStrings.render(
            view.context,
            R.string.minimum_size,
            "size" to MINIMUM_ICON_SIZE_PX,
        )
        notificationRadios = RadioManager(listOf(binding.notifications.serverSettingsOverviewNotificationAll, binding.notifications.serverSettingsOverviewNotificationOnlyMentions))

        binding.save.hide()
        state.setupUnsavedChangesConfirmation(this)
        state.setupTextWatcherWithSaveAction(this, binding.save, binding.header.overviewName, binding.description.overviewDescription)
        // The two channel rows and the timeout row are set by a picker, not typed into, so they are
        // registered as optional: a guild legitimately has no AFK or system channel.
        state.addOptionalFields(binding.afk.afkChannel, binding.systemChannel.systemChannel, binding.description.overviewDescription)
        WidgetChannelSelector.registerForResult(this, REQUEST_KEY_AFK_CHANNEL, allowNullChannel = true) { id, _ ->
            val channel = StoreStream.getChannels().getChannel(id)
            state.put(binding.afk.afkChannel.id, channel)
            configureAfkChannel(channel)
            state.configureSaveActionView(binding.save)
        }
        WidgetChannelSelector.registerForResult(this, REQUEST_KEY_SYSTEM_CHANNEL, allowNullChannel = true) { id, _ ->
            val channel = StoreStream.getChannels().getChannel(id)
            state.put(binding.systemChannel.systemChannel.id, channel)
            configureSystemChannel(channel)
            state.configureSaveActionView(binding.save)
        }
    }

    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        viewModel.observeViewState().ui(this).appSubscribe(
            WidgetServerSettingsOverview::class.java,
            onNext = ::configureUI,
        )
    }

    private fun configureUI(viewState: ServerSettingsOverviewViewModel.ViewState) {
        when (viewState) {
            is ServerSettingsOverviewViewModel.ViewState.Uninitialized -> Unit
            is ServerSettingsOverviewViewModel.ViewState.Unauthorized -> appActivity?.onBackPressed()
            is ServerSettingsOverviewViewModel.ViewState.Loaded -> configureLoaded(viewState)
        }
    }

    private fun configureLoaded(viewState: ServerSettingsOverviewViewModel.ViewState.Loaded) {
        val guild = viewState.guild
        setActionBarSubtitle(guild.name)

        configureIcon(guild)
        configureSplash(guild)
        configureBanner(guild)
        binding.header.overviewName.setText(state.get(binding.header.overviewName.id, guild.name))
        binding.description.overviewDescription.setText(state.get(binding.description.overviewDescription.id, guild.description.orEmpty()))
        configurePremiumProgressBar(guild)

        configureAfkChannel(state.get(binding.afk.afkChannel.id, viewState.afkChannel))
        binding.afk.afkChannelWrap.setOnClickListener {
            WidgetChannelSelector.launchForVoice(
                this,
                guild.id,
                REQUEST_KEY_AFK_CHANNEL,
                includeNoChannel = true,
                noChannelStringId = R.string.no_afk_channel,
            )
        }

        val afkTimeoutSeconds = state.get(binding.afk.afkTimeoutWrap.id, guild.afkTimeout)
        binding.afk.afkTimeout.text = afkTimeoutLabel(requireContext(), afkTimeoutSeconds)
        binding.afk.afkTimeoutWrap.setOnClickListener {
            AfkBottomSheet()
                .show(childFragmentManager, AfkBottomSheet::class.java.name)
        }

        val currentSystemChannel = state.get(binding.systemChannel.systemChannel.id, viewState.systemChannel)
        configureSystemChannel(currentSystemChannel)
        binding.systemChannel.systemChannelWrap.setOnClickListener {
            WidgetChannelSelector.launchForText(
                this,
                guild.id,
                REQUEST_KEY_SYSTEM_CHANNEL,
                includeNoChannel = true,
                noChannelStringId = R.string.no_system_channel,
            )
        }
        configureSystemChannelToggles(guild, currentSystemChannel != null, viewState.isCreatorMonetizable)

        configureNotificationRadios(
            selected = state.get(STATE_ID_NOTIFICATION_DEFAULT, guild.defaultMessageNotifications),
            isAboveNotifyAllSize = viewState.isAboveNotifyAllSize,
        )

        state.configureSaveActionView(binding.save)
        binding.save.setOnClickListener { saveChanges() }
    }

    private fun configureIcon(guild: Guild) {
        val original = IconUtils.getForGuild(guild, allowAnimation = true, size = ICON_SIZE_DP)
        val current = state.get(binding.header.serverSettingsOverviewIcon.id, original)
        if (!hasOpenedAvatarPicker && mostRecentIntent.getBooleanExtra(INTENT_EXTRA_OPEN_AVATAR_PICKER, false)) {
            openImagePicker { configureIcon(guild, it) }
        }
        binding.header.serverSettingsOverviewIcon.setOnClickListener { openImagePicker { configureIcon(guild, it) } }
        IconUtils.setIcon(binding.header.serverSettingsOverviewIcon, current, R.dimen.avatar_size_xxlarge)
        // The lettered fallback is a sibling of the image, not a placeholder inside it.
        binding.header.serverSettingsOverviewIconText.visibility = if (current.isNullOrBlank()) View.VISIBLE else View.GONE
        binding.header.serverSettingsOverviewIconText.text = guild.shortName
        binding.header.serverSettingsOverviewIconRemove.visibility = if (current.isNullOrBlank()) View.GONE else View.VISIBLE
        binding.header.serverSettingsOverviewIconRemove.setOnClickListener { configureIcon(guild, null) }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun configureIcon(guild: Guild, updated: String?) {
        state.put(binding.header.serverSettingsOverviewIcon.id, updated.orEmpty())
        configureIcon(guild)
        state.configureSaveActionView(binding.save)
    }

    /** iOS drops the whole section on an ineligible guild rather than showing a locked tile. */
    private fun configureSplash(guild: Guild) {
        val section = binding.uploadSplash.root
        if (!guild.canHaveSplash()) {
            section.visibility = View.GONE
            return
        }
        section.visibility = View.VISIBLE
        val image = binding.uploadSplash.uploadSplash
        val container = binding.uploadSplash.serverSettingsOverviewUploadSplashContainer
        val remove = binding.uploadSplash.serverSettingsOverviewUploadSplashRemove
        val current = state.get(image.id, IconUtils.getGuildSplashUrl(guild, resources.displayMetrics.widthPixels))
        IconUtils.setIcon(image, current)
        container.setOnClickListener {
            openImagePicker { value ->
                state.put(image.id, value)
                configureSplash(guild)
                state.configureSaveActionView(binding.save)
            }
        }
        remove.visibility = if (current.isNullOrBlank()) View.GONE else View.VISIBLE
        remove.setOnClickListener {
            state.put(image.id, "")
            configureSplash(guild)
            state.configureSaveActionView(binding.save)
        }
        binding.uploadSplash.uploadSplashUnlock.visibility = View.GONE
        binding.uploadSplash.uploadSplashNitroTier.visibility = View.GONE
    }

    private fun configureBanner(guild: Guild) {
        val section = binding.uploadBanner.root
        if (!guild.canHaveBanner()) {
            section.visibility = View.GONE
            return
        }
        section.visibility = View.VISIBLE
        val image = binding.uploadBanner.uploadBanner
        val container = binding.uploadBanner.serverSettingsOverviewUploadBannerContainer
        val remove = binding.uploadBanner.serverSettingsOverviewUploadBannerRemove
        val current = state.get(
            image.id,
            IconUtils.getBannerForGuild(guild, resources.displayMetrics.widthPixels, false),
        )
        IconUtils.setIcon(image, current)
        container.setOnClickListener {
            openImagePicker { value ->
                state.put(image.id, value)
                configureBanner(guild)
                state.configureSaveActionView(binding.save)
            }
        }
        remove.visibility = if (current.isNullOrBlank()) View.GONE else View.VISIBLE
        remove.setOnClickListener {
            state.put(image.id, "")
            configureBanner(guild)
            state.configureSaveActionView(binding.save)
        }
        binding.uploadBanner.uploadBannerUnlock.visibility = View.GONE
        binding.uploadBanner.uploadBannerNitroTier.visibility = View.GONE
        binding.uploadBanner.animatedBannerUpsell.root.visibility = View.GONE
    }

    private fun openImagePicker(onSelected: (String) -> Unit) {
        hasOpenedAvatarPicker = true
        imageSelectedResult = onSelected
        openMediaChooser()
    }

    override fun onImageChosen(uri: Uri, mimeType: String) {
        super.onImageChosen(uri, mimeType)
        ImageUploadDialog.show(
            parentFragmentManager,
            uri,
            mediaPickerProvider(),
            mimeType,
            imageSelectedResult,
            ImageUploadDialog.PreviewType.GUILD_AVATAR,
        )
    }

    override fun onImageCropped(uri: Uri, mimeType: String) {
        super.onImageCropped(uri, mimeType)
        MGImages.requestDataUrl(context, uri, mimeType, imageSelectedResult)
    }

    private fun mediaPickerProvider() = object : MediaPicker.Provider {
        override fun requireContext() = this@WidgetServerSettingsOverview.requireContext()
        override fun getImageFile() = imageFile
        @Suppress("DEPRECATION")
        override fun startActivityForResult(intent: Intent, requestCode: Int) =
            this@WidgetServerSettingsOverview.startActivityForResult(intent, requestCode)
    }

    private fun configureAfkChannel(channel: Channel?) {
        binding.afk.afkChannel.text = channel?.name ?: getString(R.string.no_afk_channel)
    }

    private fun configureSystemChannel(channel: Channel?) {
        binding.systemChannel.systemChannel.text = channel?.name ?: getString(R.string.no_system_channel)
    }

    /**
     * Binds the system-channel switches.
     *
     * `systemChannelFlags` suppresses messages, so each switch shows the **inverse** of its bit.
     * With no system channel there is nowhere to send them, and the reference disables all of them.
     * The two role-subscription rows only appear on a monetizable guild, or on one that already has
     * the bit set.
     */
    private fun configureSystemChannelToggles(
        guild: Guild,
        hasSystemChannel: Boolean,
        isCreatorMonetizable: Boolean,
    ) {
        fun show(toggle: CheckedSetting, flag: Int) {
            toggle.visibility =
                if (isCreatorMonetizable || (guild.systemChannelFlags and flag) != 0) View.VISIBLE
                else View.GONE
        }
        show(binding.systemChannel.systemChannelRoleSubscriptionPurchase, SYSTEM_CHANNEL_SUPPRESS_ROLE_SUBSCRIPTION_PURCHASE)
        show(
            binding.systemChannel.systemChannelRoleSubscriptionPurchaseReplies,
            SYSTEM_CHANNEL_SUPPRESS_ROLE_SUBSCRIPTION_PURCHASE_REPLIES,
        )

        SYSTEM_CHANNEL_TOGGLES.forEach { (viewId, flag) ->
            val toggle = systemChannelToggle(viewId)
            val enabledOnServer = (guild.systemChannelFlags and flag) == 0
            toggle.setChecked(state.get(viewId, enabledOnServer), false)
            if (hasSystemChannel) {
                toggle.alpha = 1f
                toggle.setContainerClickListener {
                    toggle.toggle()
                    state.put(viewId, toggle.isChecked())
                    state.configureSaveActionView(binding.save)
                }
            } else {
                toggle.setContainerClickListener(null)
                toggle.setDisabledTooltip(null)
            }
        }
    }

    private fun systemChannelToggle(id: Int): CheckedSetting = with(binding.systemChannel) {
        when (id) {
            R.id.system_channel_join -> systemChannelJoin
            R.id.system_channel_join_replies -> systemChannelJoinReplies
            R.id.system_channel_boost -> systemChannelBoost
            R.id.system_channel_guild_reminders -> systemChannelGuildReminders
            R.id.system_channel_role_subscription_purchase -> systemChannelRoleSubscriptionPurchase
            R.id.system_channel_role_subscription_purchase_replies -> systemChannelRoleSubscriptionPurchaseReplies
            R.id.system_channel_voice_hangout -> systemChannelVoiceHangout
            else -> error("Unknown system channel toggle")
        }
    }

    private fun configurePremiumProgressBar(guild: Guild) {
        binding.premiumProgressBar.premiumProgressBar.setChecked(
            state.get(binding.premiumProgressBar.premiumProgressBar.id, guild.premiumProgressBarEnabled),
            false,
        )
        binding.premiumProgressBar.premiumProgressBar.setContainerClickListener {
            binding.premiumProgressBar.premiumProgressBar.toggle()
            state.put(binding.premiumProgressBar.premiumProgressBar.id, binding.premiumProgressBar.premiumProgressBar.isChecked())
            state.configureSaveActionView(binding.save)
        }
    }

    private fun configureNotificationRadios(selected: Int, isAboveNotifyAllSize: Boolean) {
        val radios = listOf(
            binding.notifications.serverSettingsOverviewNotificationAll to NOTIFICATION_ALL_MESSAGES,
            binding.notifications.serverSettingsOverviewNotificationOnlyMentions to NOTIFICATION_ONLY_MENTIONS,
        )
        radios.forEach { (radio, level) ->
            // A guild past the member threshold may not default everyone to "all messages"; the
            // tooltip is the only thing that explains the greyed-out row.
            if (level == NOTIFICATION_ALL_MESSAGES && isAboveNotifyAllSize) {
                radio.setDisabledTooltip(R.string.large_guild_notify_all_messages_description)
            } else {
                radio.alpha = 1f
                radio.setContainerClickListener {
                    notificationRadios.setChecked(radio)
                    state.put(STATE_ID_NOTIFICATION_DEFAULT, level)
                    state.configureSaveActionView(binding.save)
                }
            }
            if (selected == level) notificationRadios.setChecked(radio)
        }
    }

    /** Only edited fields belong in a guild PATCH; omitted fields stay unchanged. */
    private fun saveChanges() {
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return
        val me = StoreStream.getUsers().getMe()
        if (!guild.isOwner(me.id) && !PermissionUtils.canAndIsElevated(
                Permission.MANAGE_GUILD,
                StoreStream.getPermissions().getGuildPermissions()[guildId],
                me.mfaEnabled,
                guild.mfaLevel,
            )) return

        RestAPI.api.updateGuild(guild.id, createUpdate(guild, state))
            .restSubscribeOn()
            .ui(this)
            .appSubscribe(WidgetServerSettingsOverview::class.java, context) {
                state.clear(clearDefaults = true)
                state.configureSaveActionView(binding.save)
                hideKeyboard()
                binding.serverSettingsOverviewScroll.fullScroll(View.FOCUS_UP)
                AppToast.show(this, R.string.server_settings_updated)
            }
    }

    /** The AFK timeout picker. Every option is a fixed value Discord accepts. */
    internal class AfkBottomSheet : AppBottomSheet() {

        override fun getContentViewResId(): Int =
            R.layout.widget_server_settings_overview_afk_timeout

        override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            val binding = WidgetServerSettingsOverviewAfkTimeoutBinding.bind(view)
            listOf(
                binding.serverSettingsOverviewAfkTimeout01,
                binding.serverSettingsOverviewAfkTimeout05,
                binding.serverSettingsOverviewAfkTimeout15,
                binding.serverSettingsOverviewAfkTimeout30,
                binding.serverSettingsOverviewAfkTimeout60,
            ).forEachIndexed { index, row ->
                val seconds = AFK_TIMEOUT_SECONDS[index]
                row.text = afkTimeoutLabel(view.context, seconds)
                row.setOnClickListener {
                    // The host owns the pending value, so the sheet only reports the pick.
                    (parentFragment as? WidgetServerSettingsOverview)?.onAfkTimeoutPicked(seconds)
                    dismiss()
                }
            }
        }

    }

    /**
     * Records a pick from [AfkBottomSheet].
     *
     * The sheet reports back through the child fragment manager rather than a captured lambda, so a
     * sheet that survives a configuration change still reaches the recreated screen.
     */
    internal fun onAfkTimeoutPicked(seconds: Int) {
        state.put(binding.afk.afkTimeoutWrap.id, seconds)
        binding.afk.afkTimeout.text = afkTimeoutLabel(requireContext(), seconds)
        state.configureSaveActionView(binding.save)
    }

    /** Exact 126.21 state shape retained for the nested JVM contract. */
    internal class Model(
        val guild: Guild,
        me: MeUser,
        val afkChannelModel: Channel?,
        val systemChannelModel: Channel?,
        permissions: Long?,
        guildProfile: StoreGuildProfiles.GuildProfileData?,
    ) {
        val isOwner = guild.isOwner(me.id)
        val canManage = isOwner || PermissionUtils.canAndIsElevated(
            Permission.MANAGE_GUILD,
            permissions,
            me.mfaEnabled,
            guild.mfaLevel,
        )
        private val approximateMemberCount = guildProfile?.data?.approximateMemberCount
        val isAboveNotifyAllSize =
            approximateMemberCount != null &&
                approximateMemberCount > ServerSettingsOverviewViewModel.NOTIFY_ALL_MEMBER_LIMIT

        companion object
    }

    companion object {
        /** Matches `avatar_size_xxlarge`, which is what the editor draws it at. */
        private const val ICON_SIZE_DP = 80

        private const val INTENT_EXTRA_GUILD_ID = "INTENT_EXTRA_GUILD_ID"
        private const val INTENT_EXTRA_OPEN_AVATAR_PICKER = "INTENT_EXTRA_OPEN_AVATAR_PICKER"
        private const val INVALID_GUILD_ID = -1L
        private const val REQUEST_KEY_AFK_CHANNEL = "REQUEST_KEY_AFK_CHANNEL"
        private const val REQUEST_KEY_SYSTEM_CHANNEL = "REQUEST_KEY_SYSTEM_CHANNEL"

        /**
         * The default-notification radios are not a single view, so [StatefulViews] needs a key that
         * is not a view id. The reference uses this exact literal.
         */
        private const val STATE_ID_NOTIFICATION_DEFAULT = 90001

        private const val MINIMUM_ICON_SIZE_PX = "128"

        /** `systemChannelFlags` bits — each one *suppresses* a kind of system message. */
        private const val SYSTEM_CHANNEL_SUPPRESS_JOIN_NOTIFICATIONS = 1
        private const val SYSTEM_CHANNEL_SUPPRESS_PREMIUM_SUBSCRIPTIONS = 2
        private const val SYSTEM_CHANNEL_SUPPRESS_GUILD_REMINDERS = 4
        private const val SYSTEM_CHANNEL_SUPPRESS_JOIN_NOTIFICATION_REPLIES = 8
        private const val SYSTEM_CHANNEL_SUPPRESS_ROLE_SUBSCRIPTION_PURCHASE = 16
        private const val SYSTEM_CHANNEL_SUPPRESS_ROLE_SUBSCRIPTION_PURCHASE_REPLIES = 32
        private const val SYSTEM_CHANNEL_SUPPRESS_VOICE_SESSION = 512

        private val SYSTEM_CHANNEL_TOGGLES = listOf(
            R.id.system_channel_join to SYSTEM_CHANNEL_SUPPRESS_JOIN_NOTIFICATIONS,
            R.id.system_channel_join_replies to SYSTEM_CHANNEL_SUPPRESS_JOIN_NOTIFICATION_REPLIES,
            R.id.system_channel_boost to SYSTEM_CHANNEL_SUPPRESS_PREMIUM_SUBSCRIPTIONS,
            R.id.system_channel_guild_reminders to SYSTEM_CHANNEL_SUPPRESS_GUILD_REMINDERS,
            R.id.system_channel_role_subscription_purchase to
                SYSTEM_CHANNEL_SUPPRESS_ROLE_SUBSCRIPTION_PURCHASE,
            R.id.system_channel_role_subscription_purchase_replies to
                SYSTEM_CHANNEL_SUPPRESS_ROLE_SUBSCRIPTION_PURCHASE_REPLIES,
            R.id.system_channel_voice_hangout to SYSTEM_CHANNEL_SUPPRESS_VOICE_SESSION,
        )

        private const val NOTIFICATION_ALL_MESSAGES = 0
        private const val NOTIFICATION_ONLY_MENTIONS = 1

        /** The AFK timeouts Discord offers, in the row order the sheet's layout declares. */
        private val AFK_TIMEOUT_SECONDS = listOf(60, 300, 900, 1800, 3600)

        internal fun createUpdate(guild: Guild, state: StatefulViews): RestAPIParams.UpdateGuild {
            fun <T> nullableChange(id: Int, value: T?): NullSerializable<T>? =
                if (!state.hasChanged(id)) null
                else value?.let { NullSerializable.Value(it) } ?: NullSerializable.Null()

            fun imageChange(id: Int) = nullableChange(
                id, state.getIfChanged<String>(id)?.takeIf { it.isNotBlank() },
            )

            var flags = guild.systemChannelFlags
            SYSTEM_CHANNEL_TOGGLES.forEach { (id, flag) ->
                state.getIfChanged<Boolean>(id)?.let { enabled ->
                    flags = if (enabled) flags and flag.inv() else flags or flag
                }
            }
            return RestAPIParams.UpdateGuild(
                afkChannelId = nullableChange(R.id.afk_channel, state.getIfChanged<Channel>(R.id.afk_channel)?.id),
                afkTimeout = state.getIfChanged(R.id.afk_timeout_wrap),
                systemChannelId = nullableChange(R.id.system_channel, state.getIfChanged<Channel>(R.id.system_channel)?.id),
                defaultMessageNotifications = state.getIfChanged(STATE_ID_NOTIFICATION_DEFAULT),
                icon = imageChange(R.id.server_settings_overview_icon),
                name = state.getIfChanged<String>(R.id.overview_name)?.trim(),
                splash = imageChange(R.id.upload_splash),
                banner = imageChange(R.id.upload_banner),
                systemChannelFlags = flags.takeIf { SYSTEM_CHANNEL_TOGGLES.any { state.hasChanged(it.first) } },
                description = state.getIfChanged<String>(R.id.overview_description)?.trim(),
                premiumProgressBarEnabled = state.getIfChanged(R.id.premium_progress_bar),
            )
        }

        /** The label for an AFK timeout, or `""` for a value Discord does not offer. */
        internal fun afkTimeoutLabel(context: Context, seconds: Int): CharSequence = when (seconds) {
            60 -> context.i18nPlural(R.plurals.duration_minutes_minutes, 1, "minutes" to 1)
            300 -> context.i18nPlural(R.plurals.duration_minutes_minutes, 5, "minutes" to 5)
            900 -> context.i18nPlural(R.plurals.duration_minutes_minutes, 15, "minutes" to 15)
            1800 -> context.i18nPlural(R.plurals.duration_minutes_minutes, 30, "minutes" to 30)
            3600 -> context.i18nPlural(R.plurals.duration_hours_hours, 1, "hours" to 1)
            else -> ""
        }

        fun newInstance(guildId: Long) = WidgetServerSettingsOverview().apply {
            arguments = Bundle().apply { putLong(INTENT_EXTRA_GUILD_ID, guildId) }
        }

        @JvmOverloads
        fun launch(context: Context, guildId: Long, openAvatarPicker: Boolean = false) {
            StoreStream.getAnalytics().onGuildSettingsPaneViewed("OVERVIEW", guildId)
            SettingsNavigation.launch(
                context,
                WidgetServerSettingsOverview::class.java,
                Intent()
                    .putExtra(INTENT_EXTRA_GUILD_ID, guildId)
                    .putExtra(INTENT_EXTRA_OPEN_AVATAR_PICKER, openAvatarPicker),
            )
        }
    }
}
