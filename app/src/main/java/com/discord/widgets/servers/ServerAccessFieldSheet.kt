package com.discord.widgets.servers

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.setFragmentResult
import com.discord.R
import com.discord.api.guild.access.AccessField
import com.discord.app.AppBottomSheet
import com.discord.databinding.ServerManagementReorderItemBinding
import com.discord.databinding.ServerOnboardingEditorBinding
import com.discord.dialogs.SelectorDialog
import com.discord.widgets.notice.WidgetNoticeDialog

class ServerAccessFieldSheet : AppBottomSheet(true) {
    private var bound: ServerOnboardingEditorBinding? = null
    private lateinit var draft: AccessField
    override fun getContentViewResId() = R.layout.server_onboarding_editor
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val b = ServerOnboardingEditorBinding.bind(view).also { bound = it }
        draft = OnboardingSettingsJson.gson.fromJson(savedInstanceState?.getString("draft") ?: argumentsOrDefault.getString("draft"), AccessField::class.java)
        b.editorHeading.setText(R.string.server_access_field)
        b.editorTitle.hint = getString(R.string.title)
        b.editorTitle.editText?.filters = arrayOf(android.text.InputFilter.LengthFilter(300))
        b.editorTitle.editText?.setText(draft.label)
        b.editorDescription.editText?.setText(draft.description)
        b.editorTitle.editText?.doAfterTextChanged { draft = draft.copy(label = it.toString()); render() }
        b.editorDescription.editText?.doAfterTextChanged { draft = draft.copy(description = it?.toString()?.takeIf(String::isNotEmpty)); render() }
        listOf(b.editorSingle, b.editorPrejoin, b.editorChannels, b.editorRoles, b.editorEmoji, b.editorCount).forEach { it.isVisible = false }
        b.editorRequired.setChecked(draft.required, false)
        b.editorRequired.setContainerClickListener { draft = draft.copy(required = !draft.required); b.editorRequired.setChecked(draft.required, false) }
        b.editorType.setOnClickListener {
            val types = if (argumentsOrDefault.getBoolean("manual")) TYPES else listOf("TERMS")
            SelectorDialog.show(childFragmentManager, getString(R.string.server_access_field), types.map(::label).toTypedArray()) { index ->
                val type = types[index]
                draft = draft.copy(fieldType = type, values = if (type == "TERMS") draft.values.orEmpty() else null,
                    choices = if (type == "MULTIPLE_CHOICE") draft.choices.orEmpty() else null); render()
            }
        }
        b.editorAddAnswer.setText(R.string.server_access_add_item)
        b.editorAddAnswer.setOnClickListener { editItem(null) }
        b.editorSave.setOnClickListener { finish(false) }
        b.editorRemove.isVisible = argumentsOrDefault.getInt("index", -1) >= 0
        b.editorRemove.setOnClickListener { finish(true) }
        b.editorCancel.setOnClickListener { dismiss() }
        render()
    }
    private fun label(type: String) = getString(when (type) {
        "TERMS" -> R.string.server_access_rules
        "TEXT_INPUT" -> R.string.server_access_short_answer
        "PARAGRAPH" -> R.string.server_access_long_answer
        "MULTIPLE_CHOICE" -> R.string.server_access_multiple_choice
        else -> R.string.server_management_unavailable
    })
    private fun items() = if (draft.fieldType == "TERMS") draft.values.orEmpty() else draft.choices.orEmpty()
    private fun update(items: List<String>) { draft = if (draft.fieldType == "TERMS") draft.copy(values = items) else draft.copy(choices = items); render() }
    private fun editItem(index: Int?) {
        WidgetNoticeDialog.showInputModal(appActivity ?: return, getString(R.string.server_access_add_item), "", getString(R.string.description),
            initialText = index?.let { items().getOrNull(it) }, inputValidator = { text ->
                if (text.isBlank() || text.length > if (draft.fieldType == "TERMS") 300 else 150) getString(R.string.server_access_invalid) else null
            }, onOKClicked = { _, text ->
                val list = items().toMutableList()
                if (index == null) list.add(text) else if (index in list.indices) list[index] = text
                update(list)
            })
    }
    private fun render() {
        val b = bound ?: return
        b.editorType.text = label(draft.fieldType)
        val list = items()
        val hasItems = draft.fieldType in listOf("TERMS", "MULTIPLE_CHOICE")
        b.editorAnswers.isVisible = hasItems; b.editorAddAnswer.isVisible = hasItems
        b.editorAddAnswer.isEnabled = list.size < if (draft.fieldType == "TERMS") 16 else 8
        b.editorAnswers.removeAllViews()
        if (hasItems) list.forEachIndexed { index, text ->
            val row = ServerManagementReorderItemBinding.inflate(layoutInflater, b.editorAnswers, false)
            row.reorderTitle.text = text; row.reorderDescription.isVisible = false
            row.reorderTitle.setOnClickListener { editItem(index) }
            row.reorderUp.isEnabled = index > 0; row.reorderDown.isEnabled = index < list.lastIndex
            fun move(to: Int) { val copy = items().toMutableList(); if (to in copy.indices) { copy.add(to, copy.removeAt(index)); update(copy) } }
            row.reorderUp.setOnClickListener { move(index - 1) }; row.reorderDown.setOnClickListener { move(index + 1) }
            row.reorderRemove.setOnClickListener { update(items().filterIndexed { i, _ -> i != index }) }
            b.editorAnswers.addView(row.root)
        }
        b.editorSave.isEnabled = draft.valid()
        b.editorValidation.text = if (draft.valid()) "" else getString(R.string.server_access_invalid)
    }
    private fun finish(remove: Boolean) {
        if (!remove && !draft.valid()) return
        setFragmentResult(RESULT, bundleOf("index" to argumentsOrDefault.getInt("index", -1), "remove" to remove,
            "draft" to OnboardingSettingsJson.gson.toJson(draft)))
        dismiss()
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("draft", OnboardingSettingsJson.gson.toJson(draft)); super.onSaveInstanceState(outState) }
    override fun onDestroyView() { bound = null; super.onDestroyView() }
    companion object {
        const val RESULT = "server_access_field"
        private val TYPES = listOf("TERMS", "TEXT_INPUT", "PARAGRAPH", "MULTIPLE_CHOICE")
        fun show(manager: FragmentManager, field: AccessField, index: Int, manual: Boolean) = ServerAccessFieldSheet().apply {
            arguments = bundleOf("draft" to OnboardingSettingsJson.gson.toJson(field), "index" to index, "manual" to manual)
        }.show(manager, RESULT)
    }
}
