package com.discord.widgets.servers

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.setFragmentResult
import com.discord.R
import com.discord.api.guild.GuildOnboardingEmoji
import com.discord.api.guild.guide.GuideTask
import com.discord.api.guild.guide.GuideResource
import com.discord.app.AppBottomSheet
import com.discord.databinding.ServerOnboardingEditorBinding
import com.discord.stores.StoreStream
import com.discord.utilities.guilds.GuildManagementEligibility
import com.discord.widgets.chat.input.emoji.WidgetEmojiPickerSheet
import com.google.gson.JsonElement

internal data class GuideNodeEditorState(val channelId: Long, val title: String, val description: String,
    val actionType: Int?, val emoji: GuildOnboardingEmoji?, val icon: String?, val extra: Map<String, JsonElement>) {
    fun task() = GuideTask(channelId, requireNotNull(actionType), title, description, emoji, icon, extra)
    fun resource() = GuideResource(channelId, title, description, emoji, icon, extra)
}

class ServerGuideNodeEditorSheet : AppBottomSheet(true) {
    private var bound: ServerOnboardingEditorBinding? = null
    private lateinit var draft: GuideNodeEditorState
    private val guildId get() = argumentsOrDefault.getLong("guild")
    override fun getContentViewResId() = R.layout.server_onboarding_editor
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val b = ServerOnboardingEditorBinding.bind(view).also { bound = it }
        draft = OnboardingSettingsJson.gson.fromJson(savedInstanceState?.getString("draft") ?: argumentsOrDefault.getString("draft"), GuideNodeEditorState::class.java)
        b.editorHeading.setText(if (draft.actionType == null) R.string.server_guide_edit_resource else R.string.server_guide_edit_task)
        b.editorTitle.hint = getString(R.string.title)
        b.editorTitle.editText?.filters = arrayOf(android.text.InputFilter.LengthFilter(60))
        b.editorDescription.editText?.filters = arrayOf(android.text.InputFilter.LengthFilter(200))
        b.editorTitle.editText?.setText(draft.title)
        b.editorDescription.editText?.setText(draft.description)
        b.editorTitle.editText?.doAfterTextChanged { draft = draft.copy(title = it.toString()); render() }
        b.editorDescription.editText?.doAfterTextChanged { draft = draft.copy(description = it.toString()); render() }
        listOf(b.editorSingle, b.editorRequired, b.editorPrejoin, b.editorRoles, b.editorCount, b.editorAnswers, b.editorAddAnswer).forEach { it.isVisible = false }
        b.editorChannels.setOnClickListener {
            ServerManagementChannelPicker.show(childFragmentManager, CHANNEL, guildId, listOf(draft.channelId).filter { it > 0 },
                if (draft.actionType == null) ServerManagementChannelPicker.RESOURCE else ServerManagementChannelPicker.PUBLIC_TEXT, 1)
        }
        b.editorType.isVisible = draft.actionType != null
        b.editorType.setOnClickListener {
            ServerManagementSelectionSheet.show(childFragmentManager, TYPE, getString(R.string.server_automod_actions),
                listOf(0L to getString(R.string.server_guide_view_channel), 1L to getString(R.string.server_guide_chat_channel)), listOf(draft.actionType?.toLong() ?: 0))
        }
        childFragmentManager.setFragmentResultListener(CHANNEL, viewLifecycleOwner) { _, result ->
            result.getLongArray(ServerManagementSelectionSheet.RESULT_IDS)?.firstOrNull()?.let { draft = draft.copy(channelId = it); render() }
        }
        childFragmentManager.setFragmentResultListener(TYPE, viewLifecycleOwner) { _, result ->
            result.getLongArray(ServerManagementSelectionSheet.RESULT_IDS)?.firstOrNull()?.toInt()?.takeIf { it in 0..1 }?.let { draft = draft.copy(actionType = it); render() }
        }
        b.editorEmoji.setOnClickListener {
            WidgetEmojiPickerSheet.show(childFragmentManager, forReaction = false) { emoji ->
                draft = draft.copy(emoji = GuildOnboardingEmoji(emoji.id?.toLongOrNull(), emoji.name, emoji.animated)); render()
            }
        }
        b.editorEmoji.setOnLongClickListener { draft = draft.copy(emoji = null); render(); true }
        b.editorImage.setOnClickListener { finish(image = 1) }
        b.editorRemoveImage.setOnClickListener { finish(image = 2) }
        b.editorSave.setOnClickListener { finish() }
        b.editorCancel.setOnClickListener { dismiss() }
        b.editorRemove.isVisible = argumentsOrDefault.getBoolean("existing")
        b.editorRemove.setOnClickListener { finish(remove = true) }
        render()
    }
    private fun valid(): Boolean {
        val channel = StoreStream.getChannels().getChannel(draft.channelId) ?: return false
        return draft.title.isNotBlank() && draft.title.length <= 60 && draft.description.length <= 200 && when (draft.actionType) {
            null -> GuildManagementEligibility.resourceChannel(guildId, channel)
            0 -> GuildManagementEligibility.publicChannel(guildId, channel)
            1 -> GuildManagementEligibility.chattableChannel(guildId, channel)
            else -> false
        }
    }
    private fun render() {
        val b = bound ?: return
        b.editorChannels.text = StoreStream.getChannels().getChannel(draft.channelId)?.name ?: getString(R.string.server_guide_select_channel)
        b.editorType.setText(if (draft.actionType == 1) R.string.server_guide_chat_channel else R.string.server_guide_view_channel)
        b.editorEmoji.text = draft.emoji?.name ?: getString(R.string.emoji)
        val saved = draft.channelId in (argumentsOrDefault.getLongArray("saved")?.toSet().orEmpty())
        b.editorImage.isVisible = saved
        b.editorRemoveImage.isVisible = saved && draft.icon != null
        b.editorImageHelp.isVisible = !saved
        b.editorSave.isEnabled = valid()
        b.editorValidation.text = if (valid()) "" else getString(if (draft.actionType == null) R.string.server_guide_invalid_resource else R.string.server_guide_invalid_task)
    }
    private fun finish(remove: Boolean = false, image: Int = 0) {
        if (!remove && !valid()) return
        setFragmentResult(argumentsOrDefault.getString("request").orEmpty(), bundleOf("draft" to OnboardingSettingsJson.gson.toJson(draft),
            "previous" to argumentsOrDefault.getLong("previous"), "remove" to remove, "image" to image))
        dismiss()
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("draft", OnboardingSettingsJson.gson.toJson(draft)); super.onSaveInstanceState(outState) }
    override fun onDestroyView() { bound = null; super.onDestroyView() }
    companion object {
        private const val CHANNEL = "guide_node_channel"
        private const val TYPE = "guide_node_type"
        internal fun show(manager: FragmentManager, request: String, guildId: Long, node: GuideNodeEditorState, existing: Boolean, saved: List<Long>) {
            if (manager.findFragmentByTag(request) != null) return
            ServerGuideNodeEditorSheet().apply { arguments = bundleOf("guild" to guildId, "request" to request,
                "draft" to OnboardingSettingsJson.gson.toJson(node), "previous" to node.channelId,
                "existing" to existing, "saved" to saved.toLongArray()) }.show(manager, request)
        }
    }
}
