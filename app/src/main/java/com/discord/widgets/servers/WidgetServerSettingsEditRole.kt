package com.discord.widgets.servers

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.discord.databinding.WidgetEditRoleBinding
import com.discord.api.role.GuildRoleSettingsUpdate
import com.discord.api.role.GuildRoleColorsUpdate
import com.discord.nullserializable.NullSerializable
import com.discord.dialogs.ImageUploadDialog
import com.discord.media_picker.MediaPicker
import com.discord.utilities.images.MGImages
import com.discord.widgets.chat.input.emoji.WidgetEmojiPickerSheet
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.discord.R
import com.discord.api.guild.GuildFeature
import com.discord.api.permission.Permission
import com.discord.api.role.GuildRole
import com.discord.app.AppFragment
import com.discord.models.guild.Guild
import com.discord.models.member.GuildMember
import com.discord.models.user.MeUser
import com.discord.restapi.RestAPIParams
import com.discord.stores.StoreStream
import com.discord.utilities.color.ColorCompat
import com.discord.utilities.guilds.RoleUtils
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.computationLatest
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.views.CheckedSetting
import com.discord.widgets.roles.RoleIconView
import com.discord.widgets.servers.role_members.WidgetServerSettingsRoleMembers
import com.discord.widgets.settings.SettingsNavigation
import com.discord.widgets.settings.StatefulViews
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.textfield.TextInputLayout
import rx.Observable

class WidgetServerSettingsEditRole : AppFragment(R.layout.widget_edit_role) {
    private val guildId get() = argument(INTENT_EXTRA_GUILD_ID)
    private val roleId get() = argument(INTENT_EXTRA_ROLE_ID)
    private val state = StatefulViews(R.id.edit_role_name)
    private var bound: WidgetEditRoleBinding? = null
    private val binding get() = requireNotNull(bound)
    private val roleName get() = binding.editRoleName
    private val save get() = binding.editRoleSave
    private var busy = false
    private var accountId = 0L
    private var gradientPicker = false
    private var currentModel: Model? = null

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        retainInstance = true
        setActionBarDisplayHomeAsUpEnabled()
        bound = WidgetEditRoleBinding.bind(view)
        if (accountId == 0L) accountId = StoreStream.getUsers().getMe().id
        state.setupUnsavedChangesConfirmation(this)
        state.setupTextWatcherWithSaveAction(this, save, roleName)
        save.hide()
        parentFragmentManager.setFragmentResultListener(
            RoleColorPickerDialog.REQUEST_KEY,
            viewLifecycleOwner,
        ) { _, result ->
            currentModel?.let { model ->
                val colors = result.getIntArray(RoleColorPickerDialog.RESULT_COLORS)
                if (gradientPicker && colors != null && colors.size >= 2) {
                    patchFields(model, GuildRoleSettingsUpdate(colors = GuildRoleColorsUpdate(colors[0], colors[1], null)))
                } else {
                    val color = result.getInt(RoleColorPickerDialog.RESULT_COLOR)
                    if (StoreStream.getGuilds().getGuild(guildId)?.hasFeature(GuildFeature.ENHANCED_ROLE_COLORS) == true)
                        patchFields(model, GuildRoleSettingsUpdate(colors = GuildRoleColorsUpdate(color, null, null)))
                    else patchRole(model, RestAPIParams.Role(color = color))
                }
                gradientPicker = false
            }
        }
    }

    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        Model.observe(guildId, roleId).computationLatest().ui(this).appSubscribe(javaClass) { configureUI(it) }
    }

    override fun onDestroyView() {
        currentModel = null
        bound = null
        busy = false
        super.onDestroyView()
    }

    private fun configureUI(model: Model?) {
        currentModel = model
        if (StoreStream.getUsers().getMe().id != accountId || model == null) {
            appActivity?.finish()
            return
        }
        setupMenu(model)
        setupActionBar(model)
        setupName(model)
        setupColor(model)
        setupRoleIcon(model)
        setupBooleanSettings(model)
        setupMembers(model)
        setupPermissions(model)
        state.configureSaveActionView(save)
    }

    private fun setupActionBar(model: Model) {
        val toolbar = appActivity?.toolbar ?: return
        val roleColor = RoleUtils.getRoleColor(
            model.role,
            requireContext(),
            ColorCompat.getThemedColor(requireContext(), R.attr.color_brand),
        )
        val statusBarColor = if (RoleUtils.isDefaultColor(model.role)) {
            ColorCompat.getThemedColor(this, R.attr.color_brand_460)
        } else {
            val hsv = FloatArray(3)
            Color.colorToHSV(roleColor, hsv)
            hsv[2] *= 0.5f
            Color.HSVToColor(hsv)
        }
        val isDark = ColorCompat.isColorDark(roleColor)
        val foreground = ColorCompat.getColor(
            requireContext(),
            if (isDark) R.color.primary_100 else R.color.primary_500,
        )
        ColorCompat.setStatusBarColor(this, statusBarColor, isDark)
        setActionBarDisplayHomeAsUpEnabled()
        fun colored(text: String) = SpannableStringBuilder(text).apply {
            setSpan(ForegroundColorSpan(foreground), 0, length, 0)
        }
        setActionBarTitle(colored(getString(R.string.form_label_role_settings)))
        setActionBarSubtitle(colored(model.role.name))
        toolbar.setBackgroundColor(roleColor)
        toolbar.navigationIcon?.colorFilter = PorterDuffColorFilter(foreground, PorterDuff.Mode.SRC_ATOP)
        toolbar.overflowIcon?.colorFilter = PorterDuffColorFilter(foreground, PorterDuff.Mode.SRC_ATOP)
    }

    private fun setupMenu(model: Model) {
        setActionBarOptionsMenu(
            if (model.canManage() && !model.isEveryoneRole && !model.role.managed) {
                R.menu.menu_edit_role
            } else {
                R.menu.menu_empty
            },
            onSelected = { item ->
                if (item.itemId == R.id.menu_edit_role_delete) deleteRole(model)
            },
        )
    }

    private fun setupName(model: Model) {
        val displayed = state.get(R.id.edit_role_name, model.role.name)
        if (roleName.editText?.text?.toString() != displayed) roleName.editText?.setText(displayed)
        val overlay = binding.roleSettingsEditNameDisabledOverlay
        if (model.canManage() && !model.isEveryoneRole) {
            overlay.visibility = View.GONE
            overlay.setOnClickListener(null)
        } else {
            overlay.visibility = View.VISIBLE
            overlay.setOnClickListener { showLockMessage(model, everyoneLocked = true) }
        }
        save.setOnClickListener {
            val name = roleName.editText?.text?.toString().orEmpty().trim()
            if (name.isEmpty()) {
                Toast.makeText(requireContext(), R.string.form_label_role_enter_name, Toast.LENGTH_SHORT).show()
            } else {
                patchRole(model, RestAPIParams.Role(name = name))
                hideKeyboard()
            }
        }
    }

    private fun setupColor(model: Model) {
        val swatch = binding.roleSettingsCurrentColorDisplay
        swatch.background = ContextCompat.getDrawable(requireContext(), R.drawable.drawable_circle_white_1)
            ?.mutate()?.apply {
                colorFilter = PorterDuffColorFilter(
                    RoleUtils.getRoleColor(model.role, requireContext()),
                    PorterDuff.Mode.SRC_ATOP,
                )
            }
        val container = binding.roleSettingsColorSelectorContainer
        val overlay = binding.roleSettingsColorDisabledOverlay
        if (model.canManage() && !model.isEveryoneRole) {
            overlay.visibility = View.GONE
            overlay.setOnClickListener(null)
            container.setOnClickListener { launchColorPicker(model) }
        } else {
            overlay.visibility = View.VISIBLE
            overlay.setOnClickListener { showLockMessage(model, everyoneLocked = true) }
            container.setOnClickListener(null)
        }
    }

    private fun launchColorPicker(model: Model) {
        RoleColorPickerDialog.newInstance(RoleUtils.getRoleColor(model.role, requireContext()))
            .show(parentFragmentManager, DIALOG_TAG_COLOR_PICKER)
        hideKeyboard()
    }

    private fun setupRoleIcon(model: Model) {
        val guild = StoreStream.getGuilds().getGuild(guildId)
        val eligible = guild?.hasFeature(GuildFeature.ROLE_ICONS) == true && !model.isEveryoneRole
        val editable = eligible && model.canManage()
        binding.roleSettingsRoleIconHeader.visibility = (!model.isEveryoneRole).visibility
        binding.roleSettingsRoleIconDivider.visibility = (!model.isEveryoneRole).visibility
        binding.roleSettingsIconContainer.visibility = (!model.isEveryoneRole).visibility
        binding.roleSettingsRoleIcon.setRole(model.role, model.guildId)
        binding.roleIconUpload.isEnabled = editable && !busy
        binding.roleIconEmoji.isEnabled = editable && !busy
        binding.roleIconRemove.isEnabled = editable && !busy && (model.role.icon != null || model.role.unicodeEmoji != null)
        binding.roleIconHelp.visibility = (!eligible && !model.isEveryoneRole).visibility
        binding.roleIconUpload.setOnClickListener { if (!busy) openMediaChooser() }
        binding.roleIconEmoji.setOnClickListener {
            WidgetEmojiPickerSheet.show(parentFragmentManager, forReaction = false) { emoji ->
                if (emoji.id == null && !emoji.name.isNullOrBlank()) patchFields(model, GuildRoleSettingsUpdate(icon = NullSerializable.Null(), unicodeEmoji = NullSerializable.Value(requireNotNull(emoji.name))))
            }
        }
        binding.roleIconRemove.setOnClickListener {
            patchFields(model, GuildRoleSettingsUpdate(icon = NullSerializable.Null(), unicodeEmoji = NullSerializable.Null()))
        }
        val enhanced = guild?.hasFeature(GuildFeature.ENHANCED_ROLE_COLORS) == true && !model.isEveryoneRole
        binding.roleStyleGradient.isEnabled = enhanced && model.canManage() && !busy
        binding.roleStyleHolographic.isEnabled = binding.roleStyleGradient.isEnabled
        binding.roleStyleGradient.setOnClickListener {
            gradientPicker = true
            RoleColorPickerDialog.showMulti(parentFragmentManager,
                listOf(model.role.colors?.primaryColor ?: model.role.color, model.role.colors?.secondaryColor ?: model.role.color))
        }
        binding.roleStyleHolographic.setOnClickListener {
            patchFields(model, GuildRoleSettingsUpdate(colors = GuildRoleColorsUpdate(11127295, 16759788, 16761760)))
        }
    }
    override fun onImageChosen(uri: Uri, mimeType: String) {
        super.onImageChosen(uri, mimeType)
        ImageUploadDialog.show(parentFragmentManager, uri, object : MediaPicker.Provider {
            override fun requireContext() = this@WidgetServerSettingsEditRole.requireContext()
            override fun getImageFile() = imageFile
            override fun startActivityForResult(intent: Intent, requestCode: Int) = this@WidgetServerSettingsEditRole.startActivityForResult(intent, requestCode)
        }, mimeType, { uploadIcon(it) }, ImageUploadDialog.PreviewType.GUILD_SUBSCRIPTION_ROLE_AVATAR)
    }
    override fun onImageCropped(uri: Uri, mimeType: String) {
        super.onImageCropped(uri, mimeType)
        MGImages.requestDataUrl(context, uri, mimeType, { uploadIcon(it) })
    }
    private fun uploadIcon(data: String) {
        currentModel?.let { patchFields(it, GuildRoleSettingsUpdate(icon = NullSerializable.Value(data), unicodeEmoji = NullSerializable.Null())) }
    }

    /** `@everyone` holds every member implicitly, so it has no membership to manage. */
    private fun setupMembers(model: Model) {
        val row = binding.roleSettingsMembers
        val isEveryone = model.role.id == model.guildId
        row.visibility = if (isEveryone) View.GONE else View.VISIBLE
        row.setOnClickListener {
            WidgetServerSettingsRoleMembers.launch(requireContext(), model.guildId, model.role.id)
        }
    }

    private fun setupBooleanSettings(model: Model) {
        bindBooleanSetting(
            R.id.role_settings_hoist_checkedsetting,
            model.role.hoist,
            model,
        ) { role, value -> role.hoist = value }
        bindBooleanSetting(
            R.id.role_settings_mentionable_checkedsetting,
            model.role.mentionable,
            model,
        ) { role, value -> role.mentionable = value }
    }

    private fun bindBooleanSetting(
        viewId: Int,
        checked: Boolean,
        model: Model,
        mutate: (RestAPIParams.Role, Boolean) -> Unit,
    ) {
        val setting = binding.root.findViewById<CheckedSetting>(viewId)
        setting.setChecked(checked, false)
        if (model.canManage() && !model.isEveryoneRole) {
            setting.setContainerClickListener {
                roleName.clearFocus()
                patchRole(model, RestAPIParams.Role().apply { mutate(this, !checked) })
            }
        } else {
            setting.setDisabledTooltip(lockMessage(model, everyoneLocked = true))
        }
    }

    private fun setupPermissions(model: Model) {
        PERMISSIONS.forEach { (viewId, permission) ->
            val setting = binding.root.findViewById<CheckedSetting>(viewId)
            val checked = PermissionUtils.can(permission, model.role.permissions)
            setting.setChecked(checked, false)
            val ownsPermission = PermissionUtils.can(permission, model.myPermissions)
            when (model.manageStatus) {
                ManageStatus.CAN_MANAGE_CONDITIONAL -> if (!ownsPermission || model.isSingular(permission) && checked) {
                    setting.setDisabledTooltip(
                        if (ownsPermission) R.string.help_role_locked_mine
                        else R.string.help_missing_manage_roles_permission,
                    )
                } else enablePermission(setting, model, permission)

                ManageStatus.CAN_MANAGE_ADMIN -> if (!model.owner && permission == Permission.ADMINISTRATOR && model.isSingular(permission)) {
                    setting.setDisabledTooltip(R.string.help_role_locked_mine)
                } else enablePermission(setting, model, permission)

                else -> setting.setDisabledTooltip(lockMessage(model, everyoneLocked = false))
            }
            if (permission == Permission.VIEW_GUILD_ANALYTICS) {
                setting.visibility = model.isCommunityServer.visibility
            }
            // Official messages only exist on a verified guild, so the permission is meaningless
            // anywhere else.
            if (permission == Permission.MANAGE_OFFICIAL_MESSAGES) {
                setting.visibility = model.isVerifiedServer.visibility
            }
        }
    }

    private fun enablePermission(setting: CheckedSetting, model: Model, permission: Long) {
        setting.setContainerClickListener {
            roleName.clearFocus()
            patchRole(
                model,
                RestAPIParams.Role(permissions = model.role.permissions xor permission),
            )
        }
    }

    private fun freshModel(): Observable<Model?> = RestAPI.api.getGuildRolesForManagement(guildId).map { values ->
        val guild = StoreStream.getGuilds().getGuild(guildId)
        val me = StoreStream.getUsers().getMe()
        val member = StoreStream.getGuilds().getMembers()[guildId]?.get(me.id)
        val roles = values.associateBy { it.id }
        val permissions = guild?.let { PermissionUtils.computeGuildPermissions(me.id, guildId, it.ownerId, member, roles) }
        Model.create(guildId, roleId, me, guild, member, roles, permissions)
    }
    override fun onPause() { busy = false; super.onPause() }

    private fun patchRole(model: Model, body: RestAPIParams.Role) {
        // Apply only the selected permission bits to the newest role snapshot.
        val changedBits = body.permissions?.let { it xor model.role.permissions }
        patchFields(model, GuildRoleSettingsUpdate(name = body.name, hoist = body.hoist, mentionable = body.mentionable,
            color = body.color, permissions = body.permissions), changedBits)
    }
    private fun patchFields(model: Model, body: GuildRoleSettingsUpdate, changedBits: Long? = null) {
        if (busy || StoreStream.getUsers().getMe().id != accountId) return
        busy = true
        freshModel().flatMap { latest ->
            if (StoreStream.getUsers().getMe().id != accountId || latest?.canManage() != true || latest.role.managed)
                return@flatMap Observable.error<Void?>(IllegalStateException(getString(R.string.help_missing_manage_roles_permission)))
            if (latest.isEveryoneRole && (body.name != null || body.hoist != null || body.mentionable != null || body.color != null || body.icon != null || body.unicodeEmoji != null || body.colors != null))
                return@flatMap Observable.empty<Void?>()
            val guild = StoreStream.getGuilds().getGuild(guildId)
            if ((body.icon != null || body.unicodeEmoji != null) && guild?.hasFeature(GuildFeature.ROLE_ICONS) != true ||
                body.colors != null && guild?.hasFeature(GuildFeature.ENHANCED_ROLE_COLORS) != true)
                return@flatMap Observable.error<Void?>(IllegalStateException(getString(R.string.role_style_unavailable)))
            val permissions = changedBits?.let { bits ->
                if (!PermissionUtils.can(Permission.ADMINISTRATOR, latest.myPermissions) && !latest.owner && !PermissionUtils.can(bits, latest.myPermissions))
                    throw IllegalStateException(getString(R.string.help_missing_manage_roles_permission))
                val target = requireNotNull(body.permissions)
                if (!latest.owner && PERMISSIONS.values.any { bit -> bits and bit != 0L &&
                    latest.isSingular(bit) && PermissionUtils.can(bit, latest.role.permissions) &&
                    (latest.manageStatus == ManageStatus.CAN_MANAGE_CONDITIONAL || bit == Permission.ADMINISTRATOR) })
                    throw IllegalStateException(getString(R.string.help_role_locked_mine))
                body.rebasePermissions(model.role.permissions, latest.role.permissions).permissions
            }
            RestAPI.api.updateRoleFields(guildId, roleId, if (permissions == null) body else body.copy(permissions = permissions))
        }.restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass, context = context,
            onTerminated = { busy = false }, onNext = {})
    }
    private fun deleteRole(model: Model) {
        if (busy || model.isEveryoneRole || StoreStream.getUsers().getMe().id != accountId) return
        busy = true
        freshModel().flatMap { latest ->
            if (StoreStream.getUsers().getMe().id != accountId || latest?.canManage() != true || latest.role.managed)
                Observable.error<Void?>(IllegalStateException(getString(R.string.help_role_locked)))
            else RestAPI.api.deleteRole(guildId, roleId)
        }.restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass, context = context,
            onTerminated = { busy = false }, onCompleted = { appActivity?.onBackPressed() }, onNext = {})
    }

    private fun showLockMessage(model: Model, everyoneLocked: Boolean) {
        Toast.makeText(requireContext(), lockMessage(model, everyoneLocked), Toast.LENGTH_SHORT).show()
    }

    private fun lockMessage(model: Model, everyoneLocked: Boolean): String = when {
        everyoneLocked && model.isEveryoneRole -> getString(R.string.form_label_disabled_for_everyone)
        model.manageStatus == ManageStatus.NO_MANAGE_ROLES_PERMISSION ->
            getString(R.string.help_missing_manage_roles_permission)
        model.manageStatus == ManageStatus.LOCKED_HIGHER -> getString(R.string.help_role_locked)
        model.manageStatus == ManageStatus.LOCKED_HIGHEST -> getString(R.string.help_role_locked_mine)
        model.manageStatus == ManageStatus.USER_NOT_ELEVATED -> getString(R.string.two_fa_guild_mfa_warning_ios)
        else -> ""
    }

    private fun argument(key: String): Long = arguments?.getLong(key, INVALID_ID)
        ?.takeIf { it != INVALID_ID }
        ?: mostRecentIntent.getLongExtra(key, INVALID_ID)

    private val Boolean.visibility get() = if (this) View.VISIBLE else View.GONE

    data class Model(
        val owner: Boolean,
        val guildId: Long,
        val role: GuildRole,
        val manageStatus: ManageStatus?,
        val myPermissions: Long?,
        val myPermissionsFromOtherRoles: Long,
        val isCommunityServer: Boolean,
        val isVerifiedServer: Boolean,
    ) {
        val isEveryoneRole get() = role.id == guildId
        fun canManage() = !role.managed && (manageStatus == ManageStatus.CAN_MANAGE_CONDITIONAL ||
            manageStatus == ManageStatus.CAN_MANAGE_ADMIN)
        fun isSingular(permission: Long) = !owner && myPermissionsFromOtherRoles and permission != permission

        enum class ManageStatus {
            NO_MANAGE_ROLES_PERMISSION,
            LOCKED_HIGHER,
            LOCKED_HIGHEST,
            USER_NOT_ELEVATED,
            CAN_MANAGE_CONDITIONAL,
            CAN_MANAGE_ADMIN,
        }

        companion object {
            fun observe(guildId: Long, roleId: Long): Observable<Model?> =
                StoreStream.getUsers().observeMe().flatMap { me ->
                    Observable.combineLatest(
                        StoreStream.getGuilds().observeGuild(guildId),
                        StoreStream.getGuilds().observeComputed(guildId),
                        StoreStream.getGuilds().observeRoles(guildId),
                        StoreStream.getPermissions().observePermissionsForGuild(guildId),
                    ) { guild, members, roles, permissions ->
                        create(
                            guildId,
                            roleId,
                            me,
                            guild,
                            members[me.id],
                            roles,
                            permissions,
                        )
                    }
                }.distinctUntilChanged()

            @Suppress("LongParameterList")
            internal fun create(
                guildId: Long,
                roleId: Long,
                me: MeUser,
                guild: Guild?,
                member: GuildMember?,
                roles: Map<Long, GuildRole>,
                permissions: Long?,
            ): Model? {
                val role = roles[roleId] ?: return null
                if (guild == null || member == null) return null
                val owner = guild.ownerId == me.id
                val elevated = PermissionUtils.isElevated(me.mfaEnabled, guild.mfaLevel)
                val highestRole = RoleUtils.getHighestRole(roles, member)
                return Model(
                    owner,
                    guildId,
                    role,
                    manageStatus(owner, elevated, permissions, highestRole, role),
                    permissions,
                    permissionsWithoutRole(member.getRoles(), roles, roleId, guildId),
                    GuildFeature.COMMUNITY in guild.features,
                    GuildFeature.VERIFIED in guild.features,
                )
            }

            internal fun manageStatus(
                owner: Boolean,
                elevated: Boolean,
                permissions: Long?,
                highestRole: GuildRole?,
                role: GuildRole,
            ): ManageStatus = when {
                !elevated -> ManageStatus.USER_NOT_ELEVATED
                owner || PermissionUtils.can(Permission.ADMINISTRATOR, permissions) &&
                    RoleUtils.rankIsHigher(highestRole, role) && elevated -> ManageStatus.CAN_MANAGE_ADMIN
                RoleUtils.rankIsHigher(role, highestRole) -> ManageStatus.LOCKED_HIGHER
                RoleUtils.rankEquals(highestRole, role) -> ManageStatus.LOCKED_HIGHEST
                PermissionUtils.can(Permission.MANAGE_ROLES, permissions) && elevated ->
                    ManageStatus.CAN_MANAGE_CONDITIONAL
                !elevated -> ManageStatus.USER_NOT_ELEVATED
                else -> ManageStatus.NO_MANAGE_ROLES_PERMISSION
            }

            internal fun permissionsWithoutRole(
                roleIds: Collection<Long>,
                roles: Map<Long, GuildRole>,
                ignoredRoleId: Long,
                guildId: Long,
            ): Long = roleIds.asSequence()
                .plus(guildId)
                .filter { it != ignoredRoleId }
                .mapNotNull(roles::get)
                .fold(0L) { permissions, role -> permissions or role.permissions }
        }
    }

    object ManageStatus {
        val NO_MANAGE_ROLES_PERMISSION = Model.ManageStatus.NO_MANAGE_ROLES_PERMISSION
        val LOCKED_HIGHER = Model.ManageStatus.LOCKED_HIGHER
        val LOCKED_HIGHEST = Model.ManageStatus.LOCKED_HIGHEST
        val USER_NOT_ELEVATED = Model.ManageStatus.USER_NOT_ELEVATED
        val CAN_MANAGE_CONDITIONAL = Model.ManageStatus.CAN_MANAGE_CONDITIONAL
        val CAN_MANAGE_ADMIN = Model.ManageStatus.CAN_MANAGE_ADMIN
    }

    companion object {
        private const val DIALOG_TAG_COLOR_PICKER = "DIALOG_TAG_COLOR_PICKER"
        private const val INTENT_EXTRA_GUILD_ID = "INTENT_EXTRA_GUILD_ID"
        private const val INTENT_EXTRA_ROLE_ID = "INTENT_EXTRA_ROLE_ID"
        private const val INVALID_ID = -1L

        private val PERMISSIONS = mapOf(
            R.id.role_settings_create_instant_invite to Permission.CREATE_INSTANT_INVITE,
            R.id.role_settings_kick_members to Permission.KICK_MEMBERS,
            R.id.role_settings_ban_members to Permission.BAN_MEMBERS,
            R.id.role_settings_administrator to Permission.ADMINISTRATOR,
            R.id.role_settings_manage_channels to Permission.MANAGE_CHANNELS,
            R.id.role_settings_manage_server to Permission.MANAGE_GUILD,
            R.id.role_settings_add_reactions to Permission.ADD_REACTIONS,
            R.id.role_settings_view_audit_log to Permission.VIEW_AUDIT_LOG,
            R.id.role_settings_priority_speaker to Permission.PRIORITY_SPEAKER,
            R.id.role_settings_voice_video to Permission.STREAM,
            R.id.role_settings_read_messages to Permission.VIEW_CHANNEL,
            R.id.role_settings_send_messages to Permission.SEND_MESSAGES,
            R.id.role_settings_send_tts_messages to Permission.SEND_TTS_MESSAGES,
            R.id.role_settings_manage_messages to Permission.MANAGE_MESSAGES,
            R.id.role_settings_bypass_slowmode to Permission.BYPASS_SLOWMODE,
            R.id.role_settings_embed_links to Permission.EMBED_LINKS,
            R.id.role_settings_attach_files to Permission.ATTACH_FILES,
            R.id.role_settings_read_message_history to Permission.READ_MESSAGE_HISTORY,
            R.id.role_settings_mention_everyone to Permission.MENTION_EVERYONE,
            R.id.role_settings_use_external_emojis to Permission.USE_EXTERNAL_EMOJIS,
            R.id.role_settings_view_guild_analytics to Permission.VIEW_GUILD_ANALYTICS,
            R.id.role_settings_voice_connect to Permission.CONNECT,
            R.id.role_settings_voice_speak to Permission.SPEAK,
            R.id.role_settings_voice_mute_members to Permission.MUTE_MEMBERS,
            R.id.role_settings_voice_deafen_members to Permission.DEAFEN_MEMBERS,
            R.id.role_settings_voice_move_members to Permission.MOVE_MEMBERS,
            R.id.role_settings_voice_use_voice_activity to Permission.USE_VAD,
            R.id.role_settings_change_nickname to Permission.CHANGE_NICKNAME,
            R.id.role_settings_manage_nicknames to Permission.MANAGE_NICKNAMES,
            R.id.role_settings_manage_roles to Permission.MANAGE_ROLES,
            R.id.role_settings_manage_webhooks to Permission.MANAGE_WEBHOOKS,
            R.id.role_settings_manage_expressions to Permission.MANAGE_GUILD_EXPRESSIONS,
            R.id.role_settings_use_application_commands to Permission.USE_APPLICATION_COMMANDS,
            R.id.role_settings_request_to_speak to Permission.REQUEST_TO_SPEAK,
            R.id.role_settings_manage_events to Permission.MANAGE_EVENTS,
            R.id.role_settings_manage_threads to Permission.MANAGE_THREADS,
            R.id.role_settings_create_public_threads to Permission.CREATE_PUBLIC_THREADS,
            R.id.role_settings_create_private_threads to Permission.CREATE_PRIVATE_THREADS,
            R.id.role_settings_use_external_stickers to Permission.USE_EXTERNAL_STICKERS,
            R.id.role_settings_send_messages_in_threads to Permission.SEND_MESSAGES_IN_THREADS,
            R.id.role_settings_moderate_member to Permission.MODERATE_MEMBERS,
            R.id.role_settings_view_creator_monetization_analytics to
                Permission.VIEW_CREATOR_MONETIZATION_ANALYTICS,
            R.id.role_settings_use_soundboard to Permission.USE_SOUNDBOARD,
            R.id.role_settings_create_expressions to Permission.CREATE_GUILD_EXPRESSIONS,
            R.id.role_settings_create_events to Permission.CREATE_EVENTS,
            R.id.role_settings_use_external_sounds to Permission.USE_EXTERNAL_SOUNDS,
            R.id.role_settings_send_voice_messages to Permission.SEND_VOICE_MESSAGES,
            R.id.role_settings_set_voice_channel_status to Permission.SET_VOICE_CHANNEL_STATUS,
            R.id.role_settings_send_polls to Permission.SEND_POLLS,
            R.id.role_settings_use_embedded_activities to Permission.USE_EMBEDDED_ACTIVITIES,
            R.id.role_settings_use_external_apps to Permission.USE_EXTERNAL_APPS,
            R.id.role_settings_pin_messages to Permission.PIN_MESSAGES,
            R.id.role_settings_manage_official_messages to Permission.MANAGE_OFFICIAL_MESSAGES,
        )

        fun launch(guildId: Long, roleId: Long, context: Context) {
            SettingsNavigation.launch(
                context,
                WidgetServerSettingsEditRole::class.java,
                Intent()
                    .putExtra(INTENT_EXTRA_GUILD_ID, guildId)
                    .putExtra(INTENT_EXTRA_ROLE_ID, roleId),
            )
        }
    }
}
