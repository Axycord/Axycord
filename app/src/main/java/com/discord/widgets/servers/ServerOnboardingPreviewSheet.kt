package com.discord.widgets.servers

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import com.discord.R
import com.discord.api.guild.onboarding.GuildOnboardingSettings
import com.discord.app.AppBottomSheet
import com.discord.databinding.ServerManagementSelectionItemBinding
import com.discord.databinding.ServerOnboardingEditorBinding

/** Interactive administrator preview. It never submits member responses or grants roles/channels. */
class ServerOnboardingPreviewSheet : AppBottomSheet() {
    private var bound: ServerOnboardingEditorBinding? = null
    private lateinit var settings: GuildOnboardingSettings
    private var index = 0
    private val selected = mutableSetOf<Long>()
    override fun getContentViewResId() = R.layout.server_onboarding_editor
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val b = ServerOnboardingEditorBinding.bind(view).also { bound = it }
        settings = OnboardingSettingsJson.gson.fromJson(argumentsOrDefault.getString("settings"), GuildOnboardingSettings::class.java)
        index = savedInstanceState?.getInt("index") ?: 0
        selected.addAll(savedInstanceState?.getLongArray("selected")?.toList().orEmpty())
        b.editorHeading.setText(R.string.server_management_preview)
        listOf(b.editorTitle, b.editorDescription, b.editorSingle, b.editorRequired, b.editorPrejoin, b.editorType,
            b.editorChannels, b.editorRoles, b.editorEmoji, b.editorAddAnswer, b.editorRemove).forEach { it.isVisible = false }
        b.editorCancel.setOnClickListener { dismiss() }
        b.editorSave.setOnClickListener {
            if (index >= settings.prompts.lastIndex) dismiss() else { index++; selected.clear(); render() }
        }
        render()
    }
    private fun render() {
        val b = bound ?: return
        val question = settings.prompts.getOrNull(index)
        b.editorCount.text = question?.title ?: getString(R.string.server_onboarding_no_questions)
        b.editorAnswers.removeAllViews()
        question?.options?.forEach { answer ->
            val row = ServerManagementSelectionItemBinding.inflate(layoutInflater, b.editorAnswers, false)
            row.root.setText(listOfNotNull(answer.emoji?.name, answer.title).joinToString(" "))
            row.root.setSubtext(answer.description)
            row.root.setChecked(answer.id in selected, false)
            row.root.setContainerClickListener {
                if (answer.id in selected) selected.remove(answer.id)
                else { if (question.singleSelect) selected.clear(); selected.add(answer.id) }
                render()
            }
            b.editorAnswers.addView(row.root)
        }
        b.editorSave.setText(if (index >= settings.prompts.lastIndex) R.string.done else R.string.next)
        b.editorSave.isEnabled = question == null || !question.required || selected.isNotEmpty()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("index", index); outState.putLongArray("selected", selected.toLongArray()); super.onSaveInstanceState(outState)
    }
    override fun onDestroyView() { bound = null; super.onDestroyView() }
    companion object {
        fun show(manager: FragmentManager, settings: GuildOnboardingSettings) {
            ServerOnboardingPreviewSheet().apply { arguments = bundleOf("settings" to OnboardingSettingsJson.gson.toJson(settings)) }
                .show(manager, ServerOnboardingPreviewSheet::class.java.name)
        }
    }
}
