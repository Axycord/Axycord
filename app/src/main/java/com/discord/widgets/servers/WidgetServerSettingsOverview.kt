package com.discord.widgets.servers

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.discord.R
import com.discord.api.channel.Channel
import com.discord.api.guild.GuildFeature
import com.discord.api.guild.profile.GuildProfile
import com.discord.api.guild.profile.GuildProfileUpdate
import com.discord.api.permission.Permission
import com.discord.app.AppBottomSheet
import com.discord.app.AppFragment
import com.discord.app.AppToast
import com.discord.app.appViewModels
import com.discord.databinding.WidgetServerSettingsOverviewAfkTimeoutBinding
import com.discord.databinding.WidgetServerSettingsOverviewBinding
import com.discord.databinding.ServerProfileTraitItemBinding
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
import com.discord.utilities.guilds.GuildFeatureUpdates
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.utilities.view.extensions.setText
import com.discord.views.CheckedSetting
import com.discord.views.RadioManager
import com.discord.widgets.channels.WidgetChannelSelector
import com.discord.widgets.chat.input.emoji.WidgetEmojiPickerSheet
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
    private val section get() = arguments?.getInt(INTENT_EXTRA_SECTION)
        ?: mostRecentIntent.getIntExtra(INTENT_EXTRA_SECTION, SECTION_PROFILE)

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
        R.id.profile_preset,
        R.id.profile_traits,
        R.id.profile_private,
        R.id.engagement_activity,
        STATE_ID_NOTIFICATION_DEFAULT,
    )

    private var hasOpenedAvatarPicker = false
    private var imageSelectedResult: ((String) -> Unit)? = null
    private var animatedImageAllowed = true
    private var imagePreviewType = ImageUploadDialog.PreviewType.GUILD_AVATAR
    private var _binding: WidgetServerSettingsOverviewBinding? = null
    private val binding get() = requireNotNull(_binding)
    private var profile: GuildProfile? = null
    private var profileAttempted = false
    private var rawFeatures: List<String>? = null
    private var featuresAttempted = false
    private var busy = false
    private var accountId = 0L
    private var lastModel: ServerSettingsOverviewViewModel.ViewState.Loaded? = null

    private lateinit var notificationRadios: RadioManager

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        _binding = WidgetServerSettingsOverviewBinding.bind(view)
        setActionBarDisplayHomeAsUpEnabled()
        setActionBarTitle(when (section) {
            SECTION_ENGAGEMENT -> R.string.server_engagement_page
            SECTION_BOOST -> R.string.server_boost_perks_page
            else -> R.string.server_profile_page
        })
        retainInstance = true
        if (accountId == 0L) accountId = StoreStream.getUsers().getMe().id
        binding.profileContent.isVisible = section == SECTION_PROFILE
        binding.engagementContent.isVisible = section == SECTION_ENGAGEMENT
        binding.boostContent.isVisible = section == SECTION_BOOST
        binding.header.overviewName.editText?.filters = arrayOf(android.text.InputFilter.LengthFilter(100))
        binding.description.overviewDescription.editText?.filters = arrayOf(android.text.InputFilter.LengthFilter(300))
        binding.profileReload.setOnClickListener { loadProfile() }
        binding.overviewReset.setOnClickListener {
            state.clear(true)
            lastModel?.let(::configureLoaded)
        }
        parentFragmentManager.setFragmentResultListener(PROFILE_PRESET_REQUEST, viewLifecycleOwner) { _, result ->
            val index = result.getLongArray(ServerManagementSelectionSheet.RESULT_IDS)?.firstOrNull()?.toInt() ?: return@setFragmentResultListener
            if (!busy && index in 0..PROFILE_PRESETS.size) {
                state.put(R.id.profile_preset, PROFILE_PRESETS.getOrNull(index - 1)?.second)
                configureProfileCustomization()
            }
        }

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
            configureAfkTimeoutEnabled(channel != null)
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
        StoreStream.getUsers().observeMe().ui(this).appSubscribe(javaClass) {
            if (it.id != accountId) {
                state.clear(true)
                profile = null
                rawFeatures = null
                appActivity?.onBackPressed()
            }
        }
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
        lastModel = viewState
        val guild = viewState.guild
        setActionBarSubtitle(guild.name)

        configureIcon(guild)
        configureSplash(guild)
        configureBanner(guild)
        binding.header.overviewName.setText(state.get(binding.header.overviewName.id, guild.name))
        binding.description.overviewDescription.setText(state.get(binding.description.overviewDescription.id, guild.description.orEmpty()))
        configurePremiumProgressBar(guild)
        binding.boostStatus.text = getString(R.string.server_profile_status, guild.premiumSubscriptionCount, guild.premiumTier)
        binding.boostVanity.text = if (guild.canHaveVanityURL()) {
            guild.vanityUrlCode?.let { "discord.gg/$it" } ?: getString(R.string.vanity_url)
        } else getString(R.string.server_profile_unlock)
        binding.boostVanity.setOnClickListener {
            if (guild.canHaveVanityURL()) WidgetServerSettingsVanityUrl.launch(it.context, guild.id)
            else com.discord.widgets.servers.guildboost.WidgetGuildBoost.create(it.context, guild.id)
        }
        if (section == SECTION_PROFILE) {
            if (!profileAttempted) loadProfile()
            configureProfileCustomization()
        }
        if (section == SECTION_ENGAGEMENT) configureEngagementFeatures()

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
            if (state.get<Channel?>(R.id.afk_channel, viewState.afkChannel) != null) {
                AfkBottomSheet().show(childFragmentManager, AfkBottomSheet::class.java.name)
            }
        }
        configureAfkTimeoutEnabled(state.get<Channel?>(R.id.afk_channel, viewState.afkChannel) != null)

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
        setBusy(busy)
    }

    private fun loadProfile() {
        if (busy || StoreStream.getUsers().getMe().id != accountId) return
        profileAttempted = true
        binding.profileReload.isVisible = false
        RestAPI.api.getGuildProfile(guildId).restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass,
            context = context, errorHandler = {
                binding.profileError.isVisible = true
                binding.profileReload.isVisible = true
                configureProfileCustomization()
            }, onNext = {
                profile = it
                binding.profileError.isVisible = false
                configureProfileCustomization()
            })
    }

    private fun configureProfileCustomization() {
        val data = profile
        val custom = binding.profileCustomization
        custom.root.isVisible = data != null
        binding.profilePrivate.isVisible = data != null
        if (data == null) return
        val color = state.get<String?>(R.id.profile_preset, data.brandColorPrimary)
        custom.profilePreset.text = PROFILE_PRESETS.firstOrNull { it.second.equals(color, true) }?.first
            ?: color?.let { getString(R.string.server_profile_custom_color, it) } ?: getString(R.string.server_profile_preset_default)
        val parsedColor = color?.let { runCatching { Color.parseColor(it) }.getOrNull() }
        custom.profilePresetPreview.isVisible = parsedColor != null
        if (parsedColor != null) custom.profilePresetPreview.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(parsedColor, Color.rgb(Color.red(parsedColor) / 2, Color.green(parsedColor) / 2, Color.blue(parsedColor) / 2)))
        custom.profilePreset.setOnClickListener {
            ServerManagementSelectionSheet.show(parentFragmentManager, PROFILE_PRESET_REQUEST, getString(R.string.server_profile_banner),
                listOf(0L to getString(R.string.server_profile_preset_default)) + PROFILE_PRESETS.mapIndexed { i, preset -> (i + 1).toLong() to preset.first })
        }
        val traits = state.get(R.id.profile_traits, data.traits.orEmpty().sortedBy { it.position })
        custom.profileTraits.removeAllViews()
        traits.forEachIndexed { index, trait ->
            val row = ServerProfileTraitItemBinding.inflate(layoutInflater, custom.profileTraits, false)
            row.traitLabel.editText?.setText(trait.label)
            row.traitLabel.editText?.doAfterTextChanged { value ->
                updateTrait(index, { it.copy(label = value.toString()) }, render = false)
            }
            row.traitEmoji.text = trait.emojiName?.takeIf { it.isNotEmpty() } ?: getString(R.string.emoji)
            row.traitEmojiImage.isVisible = trait.emojiId != null
            trait.emojiId?.let { id -> IconUtils.setIcon(row.traitEmojiImage,
                com.discord.models.domain.emoji.ModelEmojiCustom.getImageUri(id, trait.emojiAnimated, 32)) }
            row.traitEmojiImage.setOnClickListener { row.traitEmoji.performClick() }
            row.traitEmoji.setOnClickListener {
                WidgetEmojiPickerSheet.show(parentFragmentManager, forReaction = false) { emoji ->
                    if (_binding != null && StoreStream.getUsers().getMe().id == accountId) updateTrait(index,
                        { it.copy(emojiId = emoji.id?.toLongOrNull(), emojiName = emoji.name, emojiAnimated = emoji.animated) })
                }
            }
            row.traitRemove.setOnClickListener {
                val current = state.get(R.id.profile_traits, data.traits.orEmpty())
                state.put(R.id.profile_traits, current.filterIndexed { i, _ -> i != index }.mapIndexed { i, value -> value.copy(position = i) })
                configureProfileCustomization()
            }
            custom.profileTraits.addView(row.root)
        }
        custom.profileAddTrait.isEnabled = traits.size < 5 && !busy
        custom.profileAddTrait.setOnClickListener {
            val current = state.get(R.id.profile_traits, data.traits.orEmpty())
            if (current.size < 5) {
                state.put(R.id.profile_traits, current + GuildProfile.Trait(null, null, false, "", current.size))
                configureProfileCustomization()
            }
        }
        val visibility = state.get(R.id.profile_private, data.visibility)
        binding.profilePrivate.setChecked(visibility == 2, false)
        binding.profilePrivate.setContainerClickListener {
            state.put(R.id.profile_private, if (visibility == 2) 1 else 2)
            configureProfileCustomization()
        }
        state.configureSaveActionView(binding.save)
    }

    private fun updateTrait(index: Int, update: (GuildProfile.Trait) -> GuildProfile.Trait, render: Boolean = true) {
        val data = profile ?: return
        val traits = state.get(R.id.profile_traits, data.traits.orEmpty().sortedBy { it.position })
        if (index !in traits.indices || busy) return
        state.put(R.id.profile_traits, traits.mapIndexed { i, trait -> if (i == index) update(trait) else trait })
        if (render) configureProfileCustomization() else state.configureSaveActionView(binding.save)
    }

    private fun configureAfkTimeoutEnabled(enabled: Boolean) {
        binding.afk.afkTimeoutWrap.isEnabled = enabled && !busy
        binding.afk.afkTimeoutWrap.alpha = if (enabled) 1f else 0.4f
    }

    private fun configureEngagementFeatures() {
        if (!featuresAttempted) {
            featuresAttempted = true
            RestAPI.api.getGuildFeatureSnapshot(guildId).restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass,
                errorHandler = { rawFeatures = null; configureEngagementFeatures() }, onNext = {
                    rawFeatures = it.features
                    configureEngagementFeatures()
                })
        }
        val features = rawFeatures
        val known = features != null && features.any { it == ACTIVITY_ENABLED || it == ACTIVITY_DISABLED }
        binding.engagementActivity.setButtonVisibility(known)
        if (known) {
            binding.engagementActivity.setSubtext(null)
            binding.engagementActivity.setChecked(state.get(R.id.engagement_activity, ACTIVITY_ENABLED in features.orEmpty()), false)
            binding.engagementActivity.setContainerClickListener {
                binding.engagementActivity.toggle()
                state.put(R.id.engagement_activity, binding.engagementActivity.isChecked)
                state.configureSaveActionView(binding.save)
            }
        } else {
            binding.engagementActivity.setSubtext(getString(R.string.server_engagement_unavailable))
            binding.engagementActivity.setDisabledTooltip(R.string.server_engagement_unavailable)
        }
        // No verified mutable Hub-tab field is exposed by the current backend/config gates.
        binding.engagementHub.setButtonVisibility(false)
        binding.engagementHub.setSubtext(getString(R.string.server_engagement_unavailable))
        binding.engagementHub.setDisabledTooltip(R.string.server_engagement_unavailable)
    }

    private fun setBusy(value: Boolean) {
        busy = value
        fun View.enableTree(enabled: Boolean) {
            isEnabled = enabled
            if (this is ViewGroup) for (index in 0 until childCount) getChildAt(index).enableTree(enabled)
        }
        listOf(binding.profileContent, binding.engagementContent, binding.boostContent).forEach { it.enableTree(!value) }
        binding.save.isEnabled = !value
        binding.overviewReset.isEnabled = !value
        lastModel?.let { configureAfkTimeoutEnabled(state.get<Channel?>(R.id.afk_channel, it.afkChannel) != null) }
    }

    private fun configureIcon(guild: Guild) {
        val original = IconUtils.getForGuild(guild, allowAnimation = true, size = ICON_SIZE_DP)
        val current = state.get(binding.header.serverSettingsOverviewIcon.id, original)
        if (!hasOpenedAvatarPicker && mostRecentIntent.getBooleanExtra(INTENT_EXTRA_OPEN_AVATAR_PICKER, false)) {
            openImagePicker(guild.hasFeature(GuildFeature.ANIMATED_ICON)) { configureIcon(guild, it) }
        }
        binding.header.serverSettingsOverviewIcon.setOnClickListener {
            openImagePicker(guild.hasFeature(GuildFeature.ANIMATED_ICON)) { configureIcon(guild, it) }
        }
        IconUtils.setIcon(binding.header.serverSettingsOverviewIcon, current, R.dimen.avatar_size_xxlarge)
        // The lettered fallback is a sibling of the image, not a placeholder inside it.
        binding.header.serverSettingsOverviewIconText.visibility = if (current.isNullOrBlank()) View.VISIBLE else View.GONE
        binding.header.serverSettingsOverviewIconText.text = guild.shortName
        binding.header.serverSettingsOverviewIconRemove.visibility = if (current.isNullOrBlank()) View.GONE else View.VISIBLE
        binding.header.serverSettingsOverviewIconRemove.setOnClickListener { configureIcon(guild, null) }
    }

    override fun onDestroyView() {
        busy = false
        profileAttempted = profile != null
        featuresAttempted = rawFeatures != null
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
            section.visibility = View.VISIBLE
            IconUtils.setIcon(binding.uploadSplash.uploadSplash, IconUtils.getGuildSplashUrl(guild, resources.displayMetrics.widthPixels))
            binding.uploadSplash.uploadSplashUnlock.visibility = View.VISIBLE
            binding.uploadSplash.uploadSplashUnlock.setText(R.string.server_profile_unlock)
            binding.uploadSplash.serverSettingsOverviewUploadSplashFab.visibility = View.GONE
            binding.uploadSplash.serverSettingsOverviewUploadSplashRemove.visibility = View.GONE
            binding.uploadSplash.serverSettingsOverviewUploadSplashContainer.setOnClickListener {
                com.discord.widgets.servers.guildboost.WidgetGuildBoost.create(it.context, guildId)
            }
            return
        }
        section.visibility = View.VISIBLE
        binding.uploadSplash.serverSettingsOverviewUploadSplashFab.visibility = View.VISIBLE
        val image = binding.uploadSplash.uploadSplash
        val container = binding.uploadSplash.serverSettingsOverviewUploadSplashContainer
        val remove = binding.uploadSplash.serverSettingsOverviewUploadSplashRemove
        val current = state.get(image.id, IconUtils.getGuildSplashUrl(guild, resources.displayMetrics.widthPixels))
        IconUtils.setIcon(image, current)
        container.setOnClickListener {
            openImagePicker(false, ImageUploadDialog.PreviewType.SERVER_BANNER) { value ->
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
            section.visibility = View.VISIBLE
            IconUtils.setIcon(binding.uploadBanner.uploadBanner, IconUtils.getBannerForGuild(guild, resources.displayMetrics.widthPixels, true))
            binding.uploadBanner.uploadBannerUnlock.visibility = View.VISIBLE
            binding.uploadBanner.uploadBannerUnlock.setText(R.string.server_profile_unlock)
            binding.uploadBanner.uploadBannerFab.visibility = View.GONE
            binding.uploadBanner.serverSettingsOverviewUploadBannerRemove.visibility = View.GONE
            binding.uploadBanner.animatedBannerUpsell.root.visibility = View.GONE
            binding.uploadBanner.serverSettingsOverviewUploadBannerContainer.setOnClickListener {
                com.discord.widgets.servers.guildboost.WidgetGuildBoost.create(it.context, guildId)
            }
            return
        }
        section.visibility = View.VISIBLE
        binding.uploadBanner.uploadBannerFab.visibility = View.VISIBLE
        val image = binding.uploadBanner.uploadBanner
        val container = binding.uploadBanner.serverSettingsOverviewUploadBannerContainer
        val remove = binding.uploadBanner.serverSettingsOverviewUploadBannerRemove
        val current = state.get(
            image.id,
            IconUtils.getBannerForGuild(guild, resources.displayMetrics.widthPixels, true),
        )
        IconUtils.setIcon(image, current)
        container.setOnClickListener {
            openImagePicker(guild.hasFeature(GuildFeature.ANIMATED_BANNER), ImageUploadDialog.PreviewType.SERVER_BANNER) { value ->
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

    private fun openImagePicker(allowAnimated: Boolean = true,
        previewType: ImageUploadDialog.PreviewType = ImageUploadDialog.PreviewType.GUILD_AVATAR,
        onSelected: (String) -> Unit) {
        hasOpenedAvatarPicker = true
        animatedImageAllowed = allowAnimated
        imagePreviewType = previewType
        imageSelectedResult = onSelected
        openMediaChooser()
    }

    override fun onImageChosen(uri: Uri, mimeType: String) {
        super.onImageChosen(uri, mimeType)
        if (!animatedImageAllowed && mimeType.equals("image/gif", true)) {
            android.widget.Toast.makeText(requireContext(), R.string.server_profile_animated_locked, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        ImageUploadDialog.show(
            parentFragmentManager,
            uri,
            mediaPickerProvider(),
            mimeType,
            imageSelectedResult,
            imagePreviewType,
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
        if (busy || StoreStream.getUsers().getMe().id != accountId) return
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return
        val me = StoreStream.getUsers().getMe()
        if (!guild.isOwner(me.id) && !PermissionUtils.canAndIsElevated(
                Permission.MANAGE_GUILD,
                StoreStream.getPermissions().getGuildPermissions()[guildId],
                me.mfaEnabled,
                guild.mfaLevel,
            )) return

        val profileBody = if (section == SECTION_PROFILE && profile != null) GuildProfileUpdate(
            name = state.getIfChanged<String>(R.id.overview_name)?.trim(),
            icon = if (state.hasChanged(R.id.server_settings_overview_icon)) {
                state.getIfChanged<String>(R.id.server_settings_overview_icon)?.takeIf { it.isNotBlank() }
                    ?.let { NullSerializable.Value(it) } ?: NullSerializable.Null()
            } else null,
            description = state.getIfChanged<String>(R.id.overview_description)?.trim(),
            brandColorPrimary = if (state.hasChanged(R.id.profile_preset)) {
                state.getIfChanged<String>(R.id.profile_preset)?.let { NullSerializable.Value(it) } ?: NullSerializable.Null()
            } else null,
            traits = state.getIfChanged<List<GuildProfile.Trait>>(R.id.profile_traits)?.mapIndexed { index, trait -> trait.copy(position = index) },
            visibility = state.getIfChanged(R.id.profile_private),
        ) else null
        val validation = runCatching { profileBody?.validate() }.exceptionOrNull()
        if (validation != null) {
            android.widget.Toast.makeText(requireContext(), validation.message, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val activity = state.getIfChanged<Boolean>(R.id.engagement_activity)
        val operation = if (profileBody != null) RestAPI.api.updateGuildProfileSettings(guildId, profileBody)
            .map { it as GuildProfile? }
        else {
            val changes = createUpdate(guild, state)
            val request = if (activity != null) GuildFeatureUpdates.updateCurrent(guildId,
                enable = setOf(if (activity) ACTIVITY_ENABLED else ACTIVITY_DISABLED),
                disable = setOf(if (activity) ACTIVITY_DISABLED else ACTIVITY_ENABLED), settings = changes)
            else RestAPI.api.updateGuild(guildId, changes)
            request?.map { null as GuildProfile? } ?: return
        }
        setBusy(true)
        operation.restSubscribeOn(retry = false)
            .ui(this)
            .appSubscribe(WidgetServerSettingsOverview::class.java, context = context,
                onTerminated = { if (_binding != null) setBusy(false) else busy = false }, onNext = { updatedProfile ->
                if (updatedProfile != null) profile = updatedProfile
                if (activity != null) rawFeatures = rawFeatures.orEmpty().filterNot { it == ACTIVITY_ENABLED || it == ACTIVITY_DISABLED } +
                    if (activity) ACTIVITY_ENABLED else ACTIVITY_DISABLED
                state.clear(clearDefaults = true)
                if (section == SECTION_PROFILE) configureProfileCustomization()
                if (section == SECTION_ENGAGEMENT) configureEngagementFeatures()
                state.configureSaveActionView(binding.save)
                hideKeyboard()
                binding.serverSettingsOverviewScroll.fullScroll(View.FOCUS_UP)
                AppToast.show(this, R.string.server_settings_updated)
            })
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
        const val SECTION_PROFILE = 0
        const val SECTION_ENGAGEMENT = 1
        const val SECTION_BOOST = 2
        private const val INTENT_EXTRA_SECTION = "SERVER_SETTINGS_SECTION"
        private const val PROFILE_PRESET_REQUEST = "server_profile_banner_preset"
        private const val ACTIVITY_ENABLED = "ACTIVITY_FEED_ENABLED_BY_USER"
        private const val ACTIVITY_DISABLED = "ACTIVITY_FEED_DISABLED_BY_USER"
        // Discord's profile brand presets are content colors, independent of the application theme.
        private val PROFILE_PRESETS = listOf("Soul" to "#ff1c90", "Volcano" to "#e81d1e", "Marsh" to "#e86e1d",
            "Thunder" to "#e8c02f", "Rising" to "#71368a", "Zephyr" to "#029FFC", "Cascade" to "#4fe2ca",
            "Earth" to "#406601", "Boulder" to "#272727")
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

        private const val MINIMUM_ICON_SIZE_PX = "512"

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
        fun launch(context: Context, guildId: Long, openAvatarPicker: Boolean = false, section: Int = SECTION_PROFILE) {
            StoreStream.getAnalytics().onGuildSettingsPaneViewed("OVERVIEW", guildId)
            SettingsNavigation.launch(
                context,
                WidgetServerSettingsOverview::class.java,
                Intent()
                    .putExtra(INTENT_EXTRA_GUILD_ID, guildId)
                    .putExtra(INTENT_EXTRA_OPEN_AVATAR_PICKER, openAvatarPicker)
                    .putExtra(INTENT_EXTRA_SECTION, section),
            )
        }
    }
}
