package com.discord.widgets.settings.profile

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.drawable.GradientDrawable
import androidx.core.graphics.ColorUtils
import com.discord.api.user.AvatarDecorationData
import com.discord.api.user.Nameplate
import com.discord.i18n.I18nHooks
import com.discord.nullserializable.NullSerializable
import androidx.core.view.isVisible
import com.discord.stores.StoreStream
import com.discord.utilities.color.ColorCompat
import com.discord.utilities.displaynamestyles.DisplayNameStyleRenderer
import com.discord.utilities.displaynamestyles.DisplayNameStyleUtils
import com.discord.utilities.icon.IconUtils
import com.discord.utilities.user.UserUtils.getDisplayName
import com.discord.widgets.settings.premium.PremiumUpsellDialog
import com.discord.views.NameplateView
import com.discord.views.VitoImageView
import androidx.core.widget.doAfterTextChanged
import com.discord.R
import com.discord.app.AppFragment
import com.discord.app.MediaPickerRequest
import com.discord.app.AppScreenRouter
import com.discord.app.AppToast
import com.discord.utilities.user.UserUtils.displayName
import com.discord.app.appViewModels
import com.discord.media_picker.MediaPicker
import com.discord.utilities.images.MGImages
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.bindToComponentLifecycle
import com.discord.utilities.rx.withDimmer
import com.discord.utilities.rx.ui
import com.discord.utilities.textprocessing.AstRenderer
import com.discord.utilities.textprocessing.MessageRenderContext
import com.discord.widgets.user.Badge
import com.discord.widgets.user.badges.BadgeDirectoryViewModel
import com.discord.widgets.user.badges.WidgetBadgeCustomization
import com.discord.widgets.user.badges.asProfileBadge
import com.discord.widgets.user.badges.bindBadgeImage
import java.util.concurrent.atomic.AtomicBoolean
import java.io.File
import java.io.Serializable

class WidgetEditUserOrGuildMemberProfile : AppFragment(R.layout.widget_settings_user_profile) {
    private val guildId: Long? get() = arguments?.takeIf { it.containsKey(EXTRA_GUILD_ID) }?.getLong(EXTRA_GUILD_ID)
    private val viewModel: SettingsUserProfileViewModel by appViewModels { SettingsUserProfileViewModel(guildId) }
    private val discardConfirmed = AtomicBoolean()

    private val chooserResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        handleMediaPickerActivityResult(MediaPickerRequest.CHOOSER.requestCode, result.resultCode, result.data)
    }
    private val cropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        handleMediaPickerActivityResult(MediaPickerRequest.CROP.requestCode, result.resultCode, result.data)
    }

    private var _binding: com.discord.databinding.WidgetSettingsUserProfileBinding? = null
    private val binding get() = requireNotNull(_binding)
    private var bindingText = false
    private var uploadTarget: UploadTarget? = null
    private var avatarSelection: SelectedImage? = null
    private var bannerSelection: SelectedImage? = null
    private var avatarColorHex = DEFAULT_BANNER_COLOR
    private var badgeModel: BadgeDirectoryViewModel? = null
    private var previewedBadges: List<Badge>? = null


    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        uploadTarget = savedInstanceState?.getSerializable(STATE_UPLOAD_TARGET) as? UploadTarget
        avatarSelection = savedInstanceState?.getSerializable(STATE_AVATAR_SELECTION) as? SelectedImage
        bannerSelection = savedInstanceState?.getSerializable(STATE_BANNER_SELECTION) as? SelectedImage
        super.onViewCreated(view, savedInstanceState)
        val draft = savedInstanceState?.getSerializable(STATE_DRAFT) as? SettingsUserProfileViewModel.Draft
        draft?.let(viewModel::restoreDraft)
        avatarSelection?.let { restoreSelection(it, UploadTarget.AVATAR, draft) }
        bannerSelection?.let { restoreSelection(it, UploadTarget.BANNER, viewModel.draft() ?: draft) }
    }

    override fun onDestroyView() {
        binding.root.onInterceptTouchEvent = null
        _binding = null
        badgeModel = null
        previewedBadges = null
        super.onDestroyView()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        viewModel.draft()?.let { draft ->
            val avatarPending = draft.avatar is com.discord.nullserializable.NullSerializable.Value
            val bannerPending = draft.banner is com.discord.nullserializable.NullSerializable.Value
            outState.putSerializable(
                STATE_DRAFT,
                draft.copy(
                    avatar = if (avatarPending) null else draft.avatar,
                    banner = if (bannerPending) null else draft.banner,
                ),
            )
            if (avatarPending) avatarSelection?.let { outState.putSerializable(STATE_AVATAR_SELECTION, it) }
            if (bannerPending) bannerSelection?.let { outState.putSerializable(STATE_BANNER_SELECTION, it) }
        }
        uploadTarget?.let { outState.putSerializable(STATE_UPLOAD_TARGET, it) }
    }

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        _binding = com.discord.databinding.WidgetSettingsUserProfileBinding.bind(view)
        val ownProfile = guildId == null
        binding.profileBadgesHeader.isVisible = ownProfile
        binding.profileBadgesCard.isVisible = ownProfile
        if (ownProfile) {
            val owner = StoreStream.getUsers().getMe().id
            if (owner > 0) badgeModel = BadgeDirectoryViewModel.obtain(requireActivity(), owner)
            binding.profileBadgesRow.setOnClickListener {
                badgeModel?.takeIf { !it.requireViewState().ended }?.let {
                    WidgetBadgeCustomization.show(parentFragmentManager, it.userId)
                }
            }
            binding.profileBadgesPreview.setOnClickListener { binding.profileBadgesRow.performClick() }
            // The scrollable preview otherwise consumes taps before the containing row can open.
            (binding.profileBadgesPreview.parent as View).setOnClickListener { binding.profileBadgesRow.performClick() }
        }

        if (guildId == null) {
            setActionBarTitle(R.string.user_settings_user_profile)
            setActionBarSubtitle(R.string.user_settings)
        } else {
            setActionBarTitle(R.string.change_identity_server_profile)
        }
        setActionBarDisplayHomeAsUpEnabled()

        binding.setNicknameText.editText?.doAfterTextChanged {
            if (!bindingText) viewModel.updateNickname(it?.toString().orEmpty())
        }
        binding.setNicknameText.setEndIconOnClickListener { viewModel.updateNickname("") }
        binding.setDisplayNameText.editText?.doAfterTextChanged {
            if (!bindingText) viewModel.updateDisplayName(it?.toString().orEmpty())
        }
        binding.setDisplayNameText.setEndIconOnClickListener { viewModel.updateDisplayName("") }
        binding.setPronounsText.editText?.doAfterTextChanged {
            if (!bindingText) viewModel.updatePronouns(it?.toString().orEmpty())
        }
        binding.setPronounsText.setEndIconOnClickListener { viewModel.updatePronouns("") }
        binding.bioEditorTextInputField.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        binding.saveFab.setOnClickListener {
            setCurrentBioFromEditor()
            binding.dimmerView.setDimmed(true)
            viewModel.saveChanges(view.context)
        }
        binding.root.onInterceptTouchEvent = ::finishBioEditOutside
        binding.userSettingsProfileHeaderView.setOnAvatarRepresentativeColorUpdated { color -> avatarColorHex = colorHex(color) }
        binding.userSettingsProfileHeaderView.setOnBadgeClick(Badge.onBadgeClick(parentFragmentManager, requireContext()) {
            StoreStream.getUsers().getMe().id
        })
        parentFragmentManager.setFragmentResultListener(
            WidgetEditProfileBannerSheet.REQUEST_KEY,
            viewLifecycleOwner,
        ) { _, result ->
            when (result.getString(WidgetEditProfileBannerSheet.RESULT_ACTION)) {
                WidgetEditProfileBannerSheet.ACTION_CHANGE_IMAGE -> {
                    uploadTarget = UploadTarget.BANNER
                    openProfileMediaChooser()
                }
                WidgetEditProfileBannerSheet.ACTION_REMOVE_IMAGE -> {
                    bannerSelection = null
                    viewModel.updateBannerImage(null)
                }
                // Not gated: owning the effect is what matters, and the picker's own CTA handles
                // a lapsed subscription, exactly as for decorations and nameplates.
                WidgetEditProfileBannerSheet.ACTION_PROFILE_EFFECT ->
                    (viewModel.viewState as? SettingsUserProfileViewModel.ViewState.Loaded)?.let { loaded ->
                        WidgetEditCollectibleSheet.show(
                            parentFragmentManager,
                            WidgetEditCollectibleSheet.Kind.PROFILE_EFFECT,
                            loaded.guild?.id,
                            loaded.previewProfileEffect,
                        )
                    }
                WidgetEditProfileBannerSheet.ACTION_PROFILE_FRAME ->
                    (viewModel.viewState as? SettingsUserProfileViewModel.ViewState.Loaded)?.let { loaded ->
                        WidgetEditCollectibleSheet.show(
                            parentFragmentManager,
                            WidgetEditCollectibleSheet.Kind.PROFILE_FRAME,
                            loaded.guild?.id,
                            loaded.previewProfileFrame,
                        )
                    }
                WidgetEditProfileBannerSheet.ACTION_COLOR -> viewModel.updateBannerColor(
                    result.takeIf { it.getBoolean(WidgetEditProfileBannerSheet.RESULT_HAS_COLOR) }
                        ?.getInt(WidgetEditProfileBannerSheet.RESULT_COLOR)
                        ?.let(::colorHex),
                )
            }
        }
        parentFragmentManager.setFragmentResultListener(
            ProfileAvatarSelectorSheet.REQUEST_KEY,
            viewLifecycleOwner,
        ) { _, result ->
            val recentId = result.getString(ProfileAvatarSelectorSheet.RESULT_RECENT_AVATAR_ID)
            val recentHash = result.getString(ProfileAvatarSelectorSheet.RESULT_RECENT_AVATAR_HASH)
            if (recentId != null && recentHash != null) {
                avatarSelection = null
                val userId = (viewModel.viewState as? SettingsUserProfileViewModel.ViewState.Loaded)
                    ?.user?.id ?: return@setFragmentResultListener
                downloadRecentAvatar(userId, recentId, recentHash)
            } else if (result.getInt(ProfileAvatarSelectorSheet.RESULT_INDEX) == 0) {
                uploadTarget = UploadTarget.AVATAR
                openProfileMediaChooser()
            } else {
                avatarSelection = null
                viewModel.updateAvatar(null)
            }
        }
        parentFragmentManager.setFragmentResultListener(
            ProfileColorPickerDialog.REQUEST_KEY,
            viewLifecycleOwner,
        ) { _, result ->
            val index = when (result.getString(ProfileColorPickerDialog.RESULT_TARGET)) {
                THEME_TARGET_PRIMARY -> 0
                THEME_TARGET_ACCENT -> 1
                else -> return@setFragmentResultListener
            }
            if (!result.getBoolean(ProfileColorPickerDialog.RESULT_HAS_COLOR)) {
                return@setFragmentResultListener viewModel.resetThemeColors()
            }
            val loaded = viewModel.viewState as? SettingsUserProfileViewModel.ViewState.Loaded
                ?: return@setFragmentResultListener
            val (primary, accent) = effectiveThemeColors(loaded)
            val picked = result.getInt(ProfileColorPickerDialog.RESULT_COLOR)
            viewModel.updateThemeColors(
                if (index == 0) listOf(picked, accent) else listOf(primary, picked),
            )
        }
        WidgetEditCollectibleSheet.registerForResult(this) { kind, skuId ->
            when (kind) {
                WidgetEditCollectibleSheet.Kind.AVATAR_DECORATION -> viewModel.selectAvatarDecoration(skuId)
                WidgetEditCollectibleSheet.Kind.NAMEPLATE -> viewModel.selectNameplate(skuId)
                WidgetEditCollectibleSheet.Kind.PROFILE_EFFECT -> viewModel.selectProfileEffect(skuId)
                WidgetEditCollectibleSheet.Kind.PROFILE_FRAME -> viewModel.selectProfileFrame(skuId)
            }
        }
        WidgetPrimaryGuildSheet.bindResult(this) { guildId -> viewModel.selectPrimaryGuild(guildId) }
        childFragmentManager.setFragmentResultListener(
            ProfileDiscardChangesDialog.REQUEST_KEY,
            viewLifecycleOwner,
        ) { _, _ ->
            discardConfirmed.set(true)
            requireActivity().onBackPressed()
        }
    }

    /**
     * The server tag row, hidden unless some guild can actually lend one.
     *
     * The reference omits the row entirely rather than showing an empty picker, and the tag is an
     * account-wide identity, so it is absent from the per-guild profile editor too.
     */
    private fun renderPrimaryGuild(loaded: SettingsUserProfileViewModel.ViewState.Loaded) {
        val meId = loaded.user.id
        val eligible = if (loaded.guild != null) {
            emptyList()
        } else {
            WidgetPrimaryGuildSheet.eligibleGuilds(StoreStream.getGuilds().getGuilds().values) { guildId ->
                StoreStream.getGuilds().getMember(guildId, meId)?.pending == true
            }
        }
        val selectedId = loaded.selectedPrimaryGuildId
        val selected = eligible.firstOrNull { it.id == selectedId }
        binding.primaryGuildHeader.isVisible = eligible.isNotEmpty()
        binding.primaryGuildCard.isVisible = eligible.isNotEmpty()
        if (eligible.isEmpty()) return

        binding.primaryGuildIcon.isVisible = selected != null
        if (selected != null) {
            binding.primaryGuildIcon.setImageURI(IconUtils.getForGuild(selected.id, selected.icon))
        }
        binding.primaryGuildValue.text = selected?.name
            ?: getString(R.string.user_settings_primary_guild_tag_placeholder)
        binding.primaryGuildTagPreview.bind(selected?.asWornTag())
        binding.primaryGuildCard.setOnClickListener {
            WidgetPrimaryGuildSheet.show(parentFragmentManager, selectedId)
        }
    }

    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        badgeModel?.let { model ->
            model.observeViewState().ui(this).appSubscribe(WidgetEditUserOrGuildMemberProfile::class.java) { state ->
                val badges = when {
                    state.ended -> emptyList()
                    state.loaded -> state.badges.filter { !it.hidden }.take(6).map { it.asProfileBadge(model.userId) }
                    else -> state.fallbackBadges.take(6)
                }
                binding.userSettingsProfileHeaderView.previewBadges(model.userId, if (state.loaded || state.ended) badges else null)
                binding.profileBadgesRow.isEnabled = !state.saving && !state.ended
                if (previewedBadges != badges) {
                    previewedBadges = badges
                    binding.profileBadgesPreview.removeAllViews()
                    badges.forEach { badge ->
                        binding.profileBadgesPreview.addView(VitoImageView(requireContext()).apply {
                            contentDescription = badge.text
                            bindBadgeImage(this, badge, MGImages.DistinctChangeDetector())
                            // The entire preview is one control, as in the profile editor reference.
                            isClickable = false
                        }, android.widget.LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(8) })
                    }
                }
            }
            model.refresh()
        }
        viewModel.observeViewState().bindToComponentLifecycle(this)
            .appSubscribe(WidgetEditUserOrGuildMemberProfile::class.java, onNext = ::configureUI)
        viewModel.observeHeaderViewState().bindToComponentLifecycle(this)
            .appSubscribe(WidgetEditUserOrGuildMemberProfile::class.java) { state ->
                (state as? com.discord.widgets.user.profile.UserProfileHeaderViewModel.ViewState.Loaded)
                    ?.let { loaded ->
                        binding.userSettingsProfileHeaderView.updateViewState(loaded)
                        val colors = loaded.profileThemeColors(StoreStream.getUserSettingsSystem().isDarkTheme())
                        binding.profileBadgesHeader.setTextColor(colors?.textDefault ?: ColorCompat.getThemedColor(requireContext(), R.attr.colorHeaderPrimary))
                        binding.profileBadgesCard.setCardBackgroundColor(colors?.bodySurface ?: ColorCompat.getThemedColor(requireContext(), R.attr.colorBackgroundSecondary))
                        binding.profileBadgesRow.background = GradientDrawable().apply {
                            cornerRadius = dp(12).toFloat()
                            setColor(colors?.sectionOverlay ?: ColorCompat.getThemedColor(requireContext(), R.attr.colorBackgroundSecondary))
                            setStroke(dp(1), colors?.borderOverlay ?: ColorCompat.getThemedColor(requireContext(), R.attr.colorBackgroundModifierAccent))
                        }
                        binding.profileBadgesChevron.imageTintList = android.content.res.ColorStateList.valueOf(
                            colors?.textMuted ?: ColorCompat.getThemedColor(requireContext(), R.attr.colorInteractiveNormal))
                        // The profile renders the effect over the header, so the editor must too or
                        // an unsaved pick cannot be judged.
                        binding.userSettingsProfileEffect.bind(
                            loaded.profileEffect,
                            loaded.reducedMotionEnabled && !loaded.allowAnimationInReducedMotion,
                        )
                    }
            }
        viewModel.observeEvents().bindToComponentLifecycle(this)
            .appSubscribe(WidgetEditUserOrGuildMemberProfile::class.java) {
                binding.dimmerView.setDimmed(false)
            }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    /**
     * Primary and accent are written as one pair, so editing either sends both and the reset clears
     * both — the API has no way to express half a theme.
     */
    private fun configureThemeColors(loaded: SettingsUserProfileViewModel.ViewState.Loaded) {
        binding.themeColorsHeader.setCompoundDrawablesRelativeWithIntrinsicBounds(
            0, 0, R.drawable.ic_nitro_wheel_16dp, 0,
        )
        // Without Nitro the swatches would advertise avatar-derived colours the profile will never
        // use, so the section is the upsell instead of a preview of something unreachable.
        val canEdit = loaded.canEditThemeColors
        binding.themeColorsCard.visibility = visible(canEdit)
        binding.themeColorsUpsell.visibility = visible(!canEdit)
        binding.themeColorsUpsell.setOnClickListener { showPremiumRequired() }
        if (!canEdit) {
            binding.themeColorsReset.visibility = View.GONE
            return
        }
        val (primary, accent) = effectiveThemeColors(loaded)
        tintSwatch(binding.themeColorPrimary, primary)
        tintSwatch(binding.themeColorAccent, accent)
        binding.themeColorsReset.visibility = visible(loaded.previewThemeColors != null)
        binding.themeColorsReset.setOnClickListener { viewModel.resetThemeColors() }
        binding.themeColorPrimary.setOnClickListener { openThemeColorPicker(loaded, THEME_TARGET_PRIMARY, primary) }
        binding.themeColorAccent.setOnClickListener { openThemeColorPicker(loaded, THEME_TARGET_ACCENT, accent) }
    }

    /**
     * An unset theme shows what the profile actually renders, which the reference derives from the
     * avatar; a placeholder swatch would just look broken.
     */
    private fun effectiveThemeColors(loaded: SettingsUserProfileViewModel.ViewState.Loaded): Pair<Int, Int> {
        loaded.previewThemeColors?.takeIf { it.size == 2 }?.let { return it[0] to it[1] }
        val derived = runCatching { Color.parseColor(avatarColorHex) }
            .getOrDefault(ColorCompat.getThemedColor(requireContext(), R.attr.colorBackgroundAccent))
        return derived to darken(derived)
    }

    private fun darken(color: Int): Int = FloatArray(3)
        .also { ColorUtils.colorToHSL(color, it) }
        .also { it[2] = it[2] * ACCENT_LIGHTNESS_SCALE }
        .let(ColorUtils::HSLToColor)

    private fun openThemeColorPicker(
        loaded: SettingsUserProfileViewModel.ViewState.Loaded,
        target: String,
        initialColor: Int,
    ) {
        if (!loaded.canEditThemeColors) return showPremiumRequired()
        hideKeyboard()
        ProfileColorPickerDialog.show(parentFragmentManager, initialColor, target)
    }

    private fun tintSwatch(swatch: View, color: Int) {
        (swatch.background as? GradientDrawable)?.mutate()?.let { drawable ->
            (drawable as GradientDrawable).setColor(color or 0xFF000000.toInt())
            swatch.background = drawable
        }
    }

    /**
     * The row shows what the profile will end up with, so in a guild an inherited item still renders
     * and is only labelled as the default.
     */
    private fun configureCollectibles(loaded: SettingsUserProfileViewModel.ViewState.Loaded) {
        val inGuild = loaded.guild != null
        // Per-guild decorations and nameplates are premium-only on the API, so an ungated picker
        // would just earn a rejected save.
        val canEdit = loaded.canEditGuildProfile
        val badge = if (inGuild) R.drawable.ic_nitro_wheel_16dp else 0
        binding.avatarDecorationHeader.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, badge, 0)
        binding.nameplateHeader.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, badge, 0)
        val decoration = loaded.previewAvatarDecoration
        binding.avatarDecorationPreviewAvatar.setImageURI(IconUtils.getForUser(loaded.user))
        binding.avatarDecorationPreview.bind(decoration)
        binding.avatarDecorationValue.text = collectibleLabel(
            decoration,
            loaded.avatarDecorationName,
            isDefault = inGuild && loaded.currentAvatarDecoration.isInherited(loaded.savedAvatarDecoration),
        )
        binding.avatarDecorationCard.setOnClickListener {
            if (!canEdit) return@setOnClickListener showPremiumRequired()
            WidgetEditCollectibleSheet.show(
                parentFragmentManager,
                WidgetEditCollectibleSheet.Kind.AVATAR_DECORATION,
                loaded.guild?.id,
                loaded.currentAvatarDecoration.selectedSkuId(loaded.savedAvatarDecoration?.skuId),
            )
        }

        renderPrimaryGuild(loaded)

        val nameplate = loaded.previewNameplate
        binding.nameplatePreview.bind(nameplate, NameplateView.Placement.MEMBER_LIST, selected = true)
        binding.nameplateValue.text = collectibleLabel(
            nameplate,
            loaded.nameplateName,
            isDefault = inGuild && loaded.currentNameplate.isInherited(loaded.savedNameplate),
        )
        binding.nameplateCard.setOnClickListener {
            if (!canEdit) return@setOnClickListener showPremiumRequired()
            WidgetEditCollectibleSheet.show(
                parentFragmentManager,
                WidgetEditCollectibleSheet.Kind.NAMEPLATE,
                loaded.guild?.id,
                loaded.currentNameplate.selectedSkuId(loaded.savedNameplate?.skuId),
            )
        }

        configureDisplayNameStyles(loaded)
    }

    /**
     * The row that opens the display-name-style editor.
     *
     * Its own screen writes immediately rather than joining this screen's pending edit, so the row
     * only previews what is already saved. That is why it is bound from the loaded state each time
     * rather than from a pending value.
     */
    private fun configureDisplayNameStyles(loaded: SettingsUserProfileViewModel.ViewState.Loaded) {
        // Premium in both scopes, unlike a collectible: owning one lets you equip it account-wide
        // for free, but styling a name is itself the paid thing. `canEditGuildProfile` is always
        // true outside a guild, so gating on it left the account-wide row open to everyone.
        val canEdit = loaded.canEditThemeColors
        binding.displayNameStylesHeader.setCompoundDrawablesRelativeWithIntrinsicBounds(
            0, 0, R.drawable.ic_nitro_wheel_16dp, 0,
        )
        binding.displayNameStylesHeader.visibility = View.VISIBLE
        binding.displayNameStylesCard.visibility = View.VISIBLE
        val member = loaded.guild?.id?.let { StoreStream.getGuilds().getMember(it, loaded.user.id) }
        val styles = DisplayNameStyleUtils.resolveProfile(loaded.user, member, loaded.userProfile)
        binding.displayNameStylesRowPreview.text = loaded.user.getDisplayName(member?.nick)
        DisplayNameStyleRenderer.apply(
            binding.displayNameStylesRowPreview,
            styles,
            DisplayNameStyleRenderer.Mode.FULL,
            ColorCompat.getThemedColor(requireContext(), R.attr.colorHeaderPrimary),
        )
        binding.displayNameStylesCard.setOnClickListener {
            if (!canEdit) return@setOnClickListener showPremiumRequired()
            WidgetDisplayNameStyles.launch(requireContext(), loaded.guild?.id)
        }
    }

    /** Only "None" when nothing is equipped; an equipped-but-unnamed item is still loading. */
    private fun collectibleLabel(equipped: Any?, productName: String?, isDefault: Boolean): CharSequence {
        val label = productName ?: if (equipped == null) getString(R.string.avatar_decoration_none) else ""
        return if (isDefault && label.isNotEmpty()) {
            I18nHooks.format(requireContext(), R.string.collectibles_default_with_label, mapOf("label" to label))
        } else {
            label
        }
    }

    private fun <T> NullSerializable<T>?.isInherited(saved: T?) =
        this is NullSerializable.Null || (this == null && saved == null)

    private fun <T> NullSerializable<T>?.selectedSkuId(savedSkuId: Long?): Long? = when (this) {
        is NullSerializable.Null -> null
        null -> savedSkuId
        is NullSerializable.Value -> when (val item = value) {
            is AvatarDecorationData -> item.skuId
            is Nameplate -> item.skuId
            else -> null
        }
    }

    private fun configureUI(state: SettingsUserProfileViewModel.ViewState) {
        val loaded = state as SettingsUserProfileViewModel.ViewState.Loaded
        loaded.guild?.let { setActionBarSubtitle(it.name) }
        binding.guildProfileExplainerContainer.visibility = visible(loaded.guild != null)
        loaded.guild?.let {
            binding.guildMemberProfileHelpTextOverall.text = getString(R.string.change_identity_help_text_overall)
                .replace("{guildName}", it.name)
                .replace("!!", "")
        }

        configureThemeColors(loaded)
        configureCollectibles(loaded)

        binding.nickContainer.visibility = visible(loaded.guild != null)
        // The display name is account-wide, so it has no place on a per-guild profile.
        binding.displayNameContainer.visibility = visible(loaded.guild == null)
        binding.setDisplayNameText.placeholderText = loaded.user.username
        binding.setDisplayNameText.isEndIconVisible = !loaded.currentDisplayName.isNullOrEmpty()
        val globalName = loaded.currentDisplayName.orEmpty()
        if (binding.setDisplayNameText.editText?.text?.toString() != globalName) {
            bindingText = true
            binding.setDisplayNameText.editText?.setText(globalName)
            binding.setDisplayNameText.editText?.setSelection(globalName.length)
            bindingText = false
        }
        binding.setNicknameText.isEnabled = loaded.canEditNickname
        binding.setNicknameText.hint = getString(
            if (loaded.canEditNickname) R.string.nickname else R.string.change_identity_modal_change_nickname_disabled,
        )
        binding.setNicknameText.placeholderText = loaded.user.displayName
        binding.setNicknameText.isEndIconVisible = !loaded.currentNickname.isNullOrEmpty()
        val nick = loaded.currentNickname.orEmpty()
        if (binding.setNicknameText.editText?.text?.toString() != nick) {
            bindingText = true
            binding.setNicknameText.editText?.setText(nick)
            binding.setNicknameText.editText?.setSelection(nick.length)
            bindingText = false
        }

        // In a guild, a blank field falls back to the account-wide pronouns.
        binding.pronounsHelpText.visibility = visible(loaded.meMember != null)
        binding.setPronounsText.placeholderText = if (loaded.meMember != null && loaded.defaultPronouns.isNotEmpty()) {
            loaded.defaultPronouns
        } else {
            getString(R.string.axycord_pronouns_placeholder)
        }
        binding.setPronounsText.isEndIconVisible = !loaded.currentPronouns.isNullOrEmpty()
        val currentPronouns = loaded.currentPronouns.orEmpty()
        if (binding.setPronounsText.editText?.text?.toString() != currentPronouns) {
            bindingText = true
            binding.setPronounsText.editText?.setText(currentPronouns)
            binding.setPronounsText.editText?.setSelection(currentPronouns.length)
            bindingText = false
        }

        binding.bioHeader.setText(if (loaded.meMember == null) R.string.user_popout_about_me else R.string.change_identity_bio_header)
        // A per-server bio needs Nitro to *edit*; hiding the section entirely made the setting
        // look absent, so it stays visible and the tap explains itself instead.
        val canEditBio = loaded.canEditGuildProfile
        binding.bioHeader.setCompoundDrawablesRelativeWithIntrinsicBounds(
            0, 0, if (loaded.guild != null) R.drawable.ic_nitro_wheel_16dp else 0, 0,
        )
        binding.bioHeader.visibility = View.VISIBLE
        binding.bioHelpText.visibility = visible(loaded.guild != null)
        binding.bioEditorCard.visibility = visible(canEditBio && loaded.showBioEditor)
        binding.bioPreviewCard.visibility = visible(!canEditBio || !loaded.showBioEditor)
        binding.bioPreviewCard.setOnClickListener {
            if (canEditBio) viewModel.updateIsEditingBio(true) else showPremiumRequired()
        }
        binding.bioEditorTextInputFieldWrap.placeholderText = loaded.defaultBio.takeIf { loaded.guild != null }
        if (loaded.isEditingBio && binding.bioEditorTextInputField.text?.toString() != loaded.currentBio.orEmpty()) {
            binding.bioEditorTextInputField.setText(loaded.currentBio.orEmpty())
            binding.bioEditorTextInputField.setSelection(binding.bioEditorTextInputField.length())
            binding.bioEditorTextInputField.requestFocus()
            showKeyboard(binding.bioEditorTextInputFieldWrap)
        } else if (!loaded.showBioEditor) {
            loaded.bioAst?.let { ast ->
                binding.bioPreviewText.text = AstRenderer.render(
                    ast,
                    MessageRenderContext(
                        requireContext(),
                        loaded.user.id,
                        true,
                        spoilerOnClick = viewModel::handleBioIndexClicked,
                    ),
                )
            }
        }

        configureAvatar(loaded)
        binding.userSettingsProfileHeaderView.setOnBannerPress {
            if (loaded.canEditGuildProfile) configureBanner(loaded) else showPremiumRequired()
        }
        binding.saveFab.visibility = visible(loaded.showSaveFab)
        setOnBackPressed(handler = { handleBackPressed(loaded) })
    }

    private fun configureAvatar(state: SettingsUserProfileViewModel.ViewState.Loaded) {
        binding.userSettingsProfileHeaderView.setOnAvatarEdit {
            if (!state.canEditGuildProfile) return@setOnAvatarEdit showPremiumRequired()

            val options = buildList {
                add(
                    getString(
                        when {
                            state.meMember != null && state.hasAvatarForDisplay -> R.string.change_guild_member_avatar
                            state.meMember != null -> R.string.upload_guild_member_avatar
                            state.hasAvatarForDisplay -> R.string.user_settings_change_avatar
                            else -> R.string.user_settings_upload_avatar
                        },
                    ),
                )
                if (state.hasAvatarForDisplay) {
                    add(
                        getString(
                            if (state.meMember == null) R.string.user_settings_remove_avatar
                            else R.string.change_identity_modal_reset_primary_avatar,
                        ),
                    )
                }
            }
            ProfileAvatarSelectorSheet.show(
                parentFragmentManager,
                options.toTypedArray(),
                destructiveIndex = if (state.hasAvatarForDisplay) 1 else -1,
                userId = state.user.id,
            )
        }
    }

    /** A locked control explains what Nitro unlocks before offering the store. */
    private fun showPremiumRequired() = PremiumUpsellDialog.show(
        parentFragmentManager,
        if (guildId != null) {
            PremiumUpsellDialog.ValueProp.GUILD_IDENTITY
        } else {
            PremiumUpsellDialog.ValueProp.PROFILE_BANNER
        },
        PREMIUM_UPSELL_LOCATION,
    )

    private fun configureBanner(state: SettingsUserProfileViewModel.ViewState.Loaded) {
        WidgetEditProfileBannerSheet.show(
            guildId = guildId,
            defaultBannerColorHex = avatarColorHex,
            initialColorPreviewHex = state.nonDefaultColorPreviewHex,
            hasBannerImage = state.hasBannerImageForDisplay,
            profileEffectName = state.profileEffectName,
            profileFrameName = state.profileFrameName,
            fragmentManager = parentFragmentManager,
        )
    }

    private fun setCurrentBioFromEditor() {
        val state = viewModel.viewState as? SettingsUserProfileViewModel.ViewState.Loaded ?: return
        if (!state.isEditingBio) return
        viewModel.updateBio(binding.bioEditorTextInputField.text?.toString().orEmpty())
        viewModel.updateIsEditingBio(false)
        binding.bioEditorTextInputField.clearFocus()
        hideKeyboard(binding.bioEditorTextInputFieldWrap)
    }

    private fun finishBioEditOutside(event: MotionEvent?): Boolean {
        if (event?.actionMasked != MotionEvent.ACTION_UP && event?.actionMasked != MotionEvent.ACTION_CANCEL) return false
        val position = IntArray(2)
        binding.bioEditorTextInputFieldWrap.getLocationOnScreen(position)
        val outside = event.rawX !in position[0].toFloat()..(position[0] + binding.bioEditorTextInputFieldWrap.width).toFloat() ||
            event.rawY !in position[1].toFloat()..(position[1] + binding.bioEditorTextInputFieldWrap.height).toFloat()
        if (outside && binding.bioEditorCard.visibility == View.VISIBLE) setCurrentBioFromEditor()
        return false
    }

    private fun handleBackPressed(state: SettingsUserProfileViewModel.ViewState.Loaded): Boolean {
        if (state.isEditingBio) {
            setCurrentBioFromEditor()
            return true
        }
        if (!state.isDirty || discardConfirmed.get()) return false
        ProfileDiscardChangesDialog.show(childFragmentManager)
        return true
    }

    override fun onImageChosen(uri: Uri, mimeType: String) {
        val target = uploadTarget ?: return
        if (!mimeType.startsWith("image")) {
            uploadTarget = null
            AppToast.show(this, R.string.user_settings_image_upload_filetype_error)
        } else if (mimeType == "image/gif") {
            val size = runCatching { requireContext().contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }
                .getOrNull() ?: -1L
            if (size >= MAX_BANNER_FILE_SIZE_MB * 1024L * 1024L) {
                uploadTarget = null
                AppToast.show(
                    this,
                    getString(R.string.user_settings_image_upload_file_too_large)
                        .replace("{maxFileSizeMB}", MAX_BANNER_FILE_SIZE_MB.toString()),
                )
            } else {
                requestImageCrop(uri, target == UploadTarget.BANNER)
            }
        } else {
            requestImageCrop(uri, target == UploadTarget.BANNER)
        }
    }

    private fun requestImageCrop(uri: Uri, banner: Boolean) {
        MediaPicker.requestImageCrop(
            mediaPickerProvider(),
            uri,
            MediaPicker.CropTheme(Color.BLACK, Color.BLACK, Color.WHITE, Color.WHITE),
            aspectRatioX = if (banner) 5f else 1f,
            aspectRatioY = if (banner) 2f else 1f,
            maxOutputDimensionPx = if (banner) MAX_BANNER_IMAGE_SIZE else MAX_AVATAR_SIZE,
            onError = {
                uploadTarget = null
                AppToast.show(this, R.string.default_failure_to_perform_action_message)
            },
        )
    }

    override fun onImageCropped(uri: Uri, mimeType: String) {
        uploadTarget?.let { requestDataUrl(uri, if (mimeType == "image/gif") mimeType else "image/png", it) }
    }

    private fun requestDataUrl(uri: Uri, mimeType: String, target: UploadTarget) {
        MGImages.requestDataUrl(
            context,
            uri,
            mimeType,
            resultCallback = { data ->
                when (target) {
                    UploadTarget.AVATAR -> {
                        val state = viewModel.viewState as? SettingsUserProfileViewModel.ViewState.Loaded
                        if (data.startsWith("data:image/gif") && state?.canHaveAnimatedAvatars != true) {
                            AppToast.show(this, R.string.premium_required)
                        } else {
                            avatarSelection = SelectedImage(uri.toString(), mimeType)
                            viewModel.updateAvatar(data)
                        }
                    }
                    UploadTarget.BANNER -> {
                        bannerSelection = SelectedImage(uri.toString(), mimeType)
                        viewModel.updateBannerImage(data)
                    }
                }
                uploadTarget = null
            },
            onError = {
                uploadTarget = null
                AppToast.show(this, R.string.default_failure_to_perform_action_message)
            },
        )
    }

    private fun restoreSelection(
        selection: SelectedImage,
        target: UploadTarget,
        draft: SettingsUserProfileViewModel.Draft?,
    ) {
        val base = draft ?: return
        MGImages.requestDataUrl(
            context,
            Uri.parse(selection.uri),
            selection.mimeType,
            resultCallback = { data ->
                viewModel.restoreDraft(
                    when (target) {
                        UploadTarget.AVATAR -> base.copy(avatar = com.discord.nullserializable.NullSerializable.Value(data))
                        UploadTarget.BANNER -> base.copy(banner = com.discord.nullserializable.NullSerializable.Value(data))
                    },
                )
            },
            onError = { AppToast.show(this, R.string.default_failure_to_perform_action_message) },
        )
    }


    private fun openProfileMediaChooser() {
        requestMedia {
            MediaPicker.openMediaChooser(
                mediaPickerProvider(),
                getString(R.string.choose_an_application),
                "image/*",
            ) {
                uploadTarget = null
                AppToast.show(this, R.string.default_failure_to_perform_action_message)
            }
        }
    }

    private fun downloadRecentAvatar(userId: Long, avatarId: String, storageHash: String) {
        val url = IconUtils.getForArchivedUserAvatar(
            userId = userId,
            avatarId = avatarId,
            storageHash = storageHash,
            allowAnimation = true,
            size = MAX_AVATAR_SIZE,
        )
        val input = File(requireContext().cacheDir, RECENT_AVATAR_INPUT_FILE)
        MediaPicker.downloadRemoteImage(url, input)
            .ui(this)
            .withDimmer(binding.dimmerView, 0L)
            .appSubscribe(
                WidgetEditUserOrGuildMemberProfile::class.java,
                context = context,
                errorHandler = { AppToast.show(this, R.string.default_failure_to_perform_action_message) },
            ) { uri ->
                uploadTarget = UploadTarget.AVATAR
                requestImageCrop(uri, banner = false)
            }
    }

    private fun mediaPickerProvider() = object : MediaPicker.Provider {
        override fun requireContext() = this@WidgetEditUserOrGuildMemberProfile.requireContext()
        override fun getImageFile() = imageFile
        override fun startActivityForResult(intent: Intent, requestCode: Int) = when (requestCode) {
            MediaPickerRequest.CHOOSER.requestCode -> chooserResult.launch(intent)
            MediaPickerRequest.CROP.requestCode -> cropResult.launch(intent)
            else -> error("Unsupported profile media request code: $requestCode")
        }
    }

    companion object {
        private const val PREMIUM_UPSELL_LOCATION = "User Profile Edit"
        private const val THEME_TARGET_PRIMARY = "theme_primary"
        private const val THEME_TARGET_ACCENT = "theme_accent"
        private const val ACCENT_LIGHTNESS_SCALE = 0.7f
        const val MAX_AVATAR_SIZE = 1024
        const val MAX_BANNER_FILE_SIZE_MB = 30
        const val MAX_BANNER_IMAGE_SIZE = 1080
        private const val EXTRA_GUILD_ID = "com.discord.intent.extra.EXTRA_GUILD_ID"
        private const val DEFAULT_BANNER_COLOR = "#000000"
        private const val STATE_DRAFT = "profile_draft"
        private const val RECENT_AVATAR_INPUT_FILE = "recent-profile-avatar"
        private const val STATE_UPLOAD_TARGET = "profile_upload_target"
        private const val STATE_AVATAR_SELECTION = "profile_avatar_selection"
        private const val STATE_BANNER_SELECTION = "profile_banner_selection"

        fun launch(context: Context, guildId: Long? = null) {
            val extras = Intent().apply { guildId?.let { putExtra(EXTRA_GUILD_ID, it) } }
            AppScreenRouter.launch(context, WidgetEditUserOrGuildMemberProfile::class.java, extras)
        }

        private fun visible(value: Boolean) = if (value) View.VISIBLE else View.GONE
        private fun colorHex(color: Int) = String.format("#%06X", color and 0xFFFFFF)
    }

    private enum class UploadTarget : Serializable { AVATAR, BANNER }
    private data class SelectedImage(val uri: String, val mimeType: String) : Serializable
}
