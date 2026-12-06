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
import com.discord.api.guild.onboarding.OnboardingAnswer
import com.discord.api.guild.onboarding.OnboardingQuestion
import com.discord.app.AppBottomSheet
import com.discord.databinding.ServerManagementReorderItemBinding
import com.discord.databinding.ServerOnboardingEditorBinding
import com.discord.models.domain.NonceGenerator
import com.discord.utilities.guilds.GuildManagementEligibility
import com.discord.widgets.chat.input.emoji.WidgetEmojiPickerSheet
import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder

internal object OnboardingSettingsJson {
    val gson = GsonBuilder().setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).create()
}

/** A question is staged in this sheet; no backend mutation occurs before the parent Save. */
class ServerOnboardingQuestionSheet : AppBottomSheet(true) {
    private var bound: ServerOnboardingEditorBinding? = null
    private lateinit var draft: OnboardingQuestion
    private val guildId get() = argumentsOrDefault.getLong("guild")
    override fun getContentViewResId() = R.layout.server_onboarding_editor
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val b = ServerOnboardingEditorBinding.bind(view).also { bound = it }
        draft = OnboardingSettingsJson.gson.fromJson(savedInstanceState?.getString("draft") ?: argumentsOrDefault.getString("draft"), OnboardingQuestion::class.java)
        b.editorHeading.setText(R.string.server_onboarding_question_title)
        b.editorTitle.hint = getString(R.string.server_onboarding_question_title)
        b.editorTitle.editText?.setText(draft.title)
        b.editorTitle.editText?.doAfterTextChanged { draft = draft.copy(title = it.toString()); validate() }
        listOf(b.editorDescription, b.editorChannels, b.editorRoles, b.editorEmoji).forEach { it.isVisible = false }
        b.editorSingle.setContainerClickListener { draft = draft.copy(singleSelect = !draft.singleSelect); flags() }
        b.editorRequired.setContainerClickListener { draft = draft.copy(required = !draft.required); flags() }
        b.editorPrejoin.setContainerClickListener { draft = draft.copy(inOnboarding = !draft.inOnboarding); flags() }
        b.editorType.setOnClickListener {
            ServerManagementSelectionSheet.show(childFragmentManager, TYPE_RESULT, getString(R.string.server_onboarding_question_type),
                listOf(0L to getString(R.string.server_onboarding_multiple_choice), 1L to getString(R.string.server_onboarding_dropdown)), listOf(draft.type.toLong()))
        }
        childFragmentManager.setFragmentResultListener(TYPE_RESULT, viewLifecycleOwner) { _, result ->
            result.getLongArray(ServerManagementSelectionSheet.RESULT_IDS)?.firstOrNull()?.toInt()?.takeIf { it in 0..1 }?.let {
                draft = draft.copy(type = it); flags()
            }
        }
        b.editorAddAnswer.setOnClickListener { editAnswer(null) }
        b.editorSave.setOnClickListener { if (runCatching { draft.validate() }.isSuccess) finish(false) }
        b.editorCancel.setOnClickListener { dismiss() }
        b.editorRemove.setOnClickListener { finish(true) }
        b.editorRemove.isVisible = argumentsOrDefault.getBoolean("existing")
        childFragmentManager.setFragmentResultListener(ANSWER_RESULT, viewLifecycleOwner) { _, result ->
            val answer = OnboardingSettingsJson.gson.fromJson(result.getString("draft"), OnboardingAnswer::class.java)
            val options = draft.options.filterNot { it.id == answer.id }.toMutableList()
            if (!result.getBoolean("remove")) {
                val index = draft.options.indexOfFirst { it.id == answer.id }
                if (index < 0) options.add(answer) else options.add(index.coerceAtMost(options.size), answer)
            }
            draft = draft.copy(options = options)
            renderAnswers()
        }
        flags(); renderAnswers()
    }
    private fun flags() {
        val b = bound ?: return
        b.editorSingle.setChecked(draft.singleSelect, false)
        b.editorRequired.setChecked(draft.required, false)
        b.editorPrejoin.setChecked(draft.inOnboarding, false)
        b.editorType.setText(if (draft.type == 1) R.string.server_onboarding_dropdown else R.string.server_onboarding_multiple_choice)
    }
    private fun editAnswer(answer: OnboardingAnswer?) = ServerOnboardingAnswerSheet.show(childFragmentManager, ANSWER_RESULT, guildId,
        answer ?: OnboardingAnswer(NonceGenerator.computeNonce(), ""), answer != null)
    private fun renderAnswers() {
        val b = bound ?: return
        b.editorCount.text = getString(R.string.server_onboarding_answers, draft.options.size)
        b.editorAnswers.removeAllViews()
        draft.options.forEachIndexed { index, answer ->
            val row = ServerManagementReorderItemBinding.inflate(layoutInflater, b.editorAnswers, false)
            row.reorderTitle.text = answer.title
            row.reorderDescription.text = answer.description
            row.root.setOnClickListener { editAnswer(answer) }
            row.reorderUp.isEnabled = index > 0
            row.reorderDown.isEnabled = index < draft.options.lastIndex
            row.reorderUp.setOnClickListener { reorder(index, index - 1) }
            row.reorderDown.setOnClickListener { reorder(index, index + 1) }
            row.reorderRemove.setOnClickListener { draft = draft.copy(options = draft.options.filterNot { it.id == answer.id }); renderAnswers() }
            b.editorAnswers.addView(row.root)
        }
        validate()
    }
    private fun reorder(from: Int, to: Int) {
        val options = draft.options.toMutableList()
        if (from !in options.indices || to !in options.indices) return
        options.add(to, options.removeAt(from)); draft = draft.copy(options = options); renderAnswers()
    }
    private fun validate() {
        val error = runCatching { draft.validate() }.exceptionOrNull()?.message.orEmpty()
        bound?.editorValidation?.text = error
        bound?.editorSave?.isEnabled = error.isEmpty()
    }
    private fun finish(remove: Boolean) {
        setFragmentResult(argumentsOrDefault.getString("request").orEmpty(), bundleOf("draft" to OnboardingSettingsJson.gson.toJson(draft), "remove" to remove))
        dismiss()
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("draft", OnboardingSettingsJson.gson.toJson(draft)); super.onSaveInstanceState(outState) }
    override fun onDestroyView() { bound = null; super.onDestroyView() }
    companion object {
        private const val ANSWER_RESULT = "onboarding_edit_answer"
        private const val TYPE_RESULT = "onboarding_question_type"
        fun show(manager: FragmentManager, request: String, guildId: Long, question: OnboardingQuestion, existing: Boolean) {
            if (manager.findFragmentByTag(request) != null) return
            ServerOnboardingQuestionSheet().apply { arguments = bundleOf("guild" to guildId, "request" to request,
                "draft" to OnboardingSettingsJson.gson.toJson(question), "existing" to existing) }.show(manager, request)
        }
    }
}

class ServerOnboardingAnswerSheet : AppBottomSheet(true) {
    private var bound: ServerOnboardingEditorBinding? = null
    private lateinit var draft: OnboardingAnswer
    private val guildId get() = argumentsOrDefault.getLong("guild")
    override fun getContentViewResId() = R.layout.server_onboarding_editor
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val b = ServerOnboardingEditorBinding.bind(view).also { bound = it }
        draft = OnboardingSettingsJson.gson.fromJson(savedInstanceState?.getString("draft") ?: argumentsOrDefault.getString("draft"), OnboardingAnswer::class.java)
        b.editorHeading.setText(R.string.server_onboarding_answer_title)
        b.editorTitle.hint = getString(R.string.server_onboarding_answer_title)
        b.editorTitle.editText?.setText(draft.title)
        b.editorDescription.editText?.setText(draft.description)
        b.editorTitle.editText?.doAfterTextChanged { draft = draft.copy(title = it.toString()); validate() }
        b.editorDescription.editText?.doAfterTextChanged { draft = draft.copy(description = it.toString()); validate() }
        listOf(b.editorSingle, b.editorRequired, b.editorPrejoin, b.editorType, b.editorCount, b.editorAnswers, b.editorAddAnswer).forEach { it.isVisible = false }
        b.editorChannels.setOnClickListener { ServerManagementChannelPicker.show(childFragmentManager, CHANNEL_RESULT, guildId, draft.channelIds) }
        b.editorRoles.setOnClickListener {
            ServerManagementSelectionSheet.show(childFragmentManager, ROLE_RESULT, getString(R.string.roles),
                GuildManagementEligibility.assignableRoles(guildId).map { it.id to it.name }, draft.roleIds, Int.MAX_VALUE)
        }
        b.editorEmoji.setOnClickListener {
            WidgetEmojiPickerSheet.show(childFragmentManager, forReaction = false) { emoji ->
                draft = draft.copy(emoji = GuildOnboardingEmoji(emoji.id?.toLongOrNull(), emoji.name, emoji.animated)); selections()
            }
        }
        b.editorEmoji.setOnLongClickListener { draft = draft.copy(emoji = null); selections(); true }
        b.editorSave.setOnClickListener { if (runCatching { draft.validate() }.isSuccess) finish(false) }
        b.editorCancel.setOnClickListener { dismiss() }
        b.editorRemove.isVisible = argumentsOrDefault.getBoolean("existing")
        b.editorRemove.setOnClickListener { finish(true) }
        listOf(CHANNEL_RESULT, ROLE_RESULT).forEach { key -> childFragmentManager.setFragmentResultListener(key, viewLifecycleOwner) { _, result ->
            val ids = result.getLongArray(ServerManagementSelectionSheet.RESULT_IDS)?.toList().orEmpty()
            draft = if (key == CHANNEL_RESULT) draft.copy(channelIds = ids) else draft.copy(roleIds = ids)
            selections()
        } }
        selections(); validate()
    }
    private fun selections() {
        bound?.editorChannels?.text = getString(R.string.server_onboarding_channels, draft.channelIds.size)
        bound?.editorRoles?.text = getString(R.string.server_onboarding_roles, draft.roleIds.size)
        bound?.editorEmoji?.text = draft.emoji?.name ?: getString(R.string.emoji)
    }
    private fun validate() {
        val error = runCatching { draft.validate() }.exceptionOrNull()?.message.orEmpty()
        bound?.editorValidation?.text = error; bound?.editorSave?.isEnabled = error.isEmpty()
    }
    private fun finish(remove: Boolean) {
        setFragmentResult(argumentsOrDefault.getString("request").orEmpty(), bundleOf("draft" to OnboardingSettingsJson.gson.toJson(draft), "remove" to remove))
        dismiss()
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("draft", OnboardingSettingsJson.gson.toJson(draft)); super.onSaveInstanceState(outState) }
    override fun onDestroyView() { bound = null; super.onDestroyView() }
    companion object {
        private const val CHANNEL_RESULT = "onboarding_answer_channels"
        private const val ROLE_RESULT = "onboarding_answer_roles"
        fun show(manager: FragmentManager, request: String, guildId: Long, answer: OnboardingAnswer, existing: Boolean) {
            if (manager.findFragmentByTag(request) != null) return
            ServerOnboardingAnswerSheet().apply { arguments = bundleOf("guild" to guildId, "request" to request,
                "draft" to OnboardingSettingsJson.gson.toJson(answer), "existing" to existing) }.show(manager, request)
        }
    }
}
