package com.discord.widgets.servers

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.setFragmentResult
import androidx.recyclerview.widget.LinearLayoutManager
import com.discord.R
import com.discord.api.channel.Channel
import com.discord.api.channel.getDisplayName
import com.discord.app.AppBottomSheet
import com.discord.databinding.ServerManagementChannelItemBinding
import com.discord.databinding.ServerManagementSelectionSheetBinding
import com.discord.stores.StoreStream
import com.discord.utilities.drawable.getThemedDrawableRes
import com.discord.utilities.guilds.GuildManagementEligibility
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.ui
import com.discord.utilities.views.SimpleRecyclerAdapter

/** Category selection never alters overwrites; private/ineligible channels remain locked. */
class ServerManagementChannelPicker : AppBottomSheet(true) {
    private var bound: ServerManagementSelectionSheetBinding? = null
    private val selected = linkedSetOf<Long>()
    private var channels: List<Channel> = emptyList()
    private var adapter: SimpleRecyclerAdapter<Row, Holder>? = null
    private val guildId get() = argumentsOrDefault.getLong("guild")
    private val mode get() = argumentsOrDefault.getInt("mode")
    private val limit get() = argumentsOrDefault.getInt("limit", Int.MAX_VALUE)
    private var query = ""
    override fun getContentViewResId() = R.layout.server_management_selection_sheet

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = ServerManagementSelectionSheetBinding.bind(view).also { bound = it }
        selected.clear()
        selected.addAll((savedInstanceState?.getLongArray("selected") ?: argumentsOrDefault.getLongArray("selected"))?.toList().orEmpty())
        binding.selectionTitle.text = getString(R.string.channel_select)
        adapter = SimpleRecyclerAdapter(emptyList()) { inflater, parent ->
            Holder(ServerManagementChannelItemBinding.inflate(inflater, parent, false))
        }.also { binding.selectionList.adapter = it }
        binding.selectionList.layoutManager = LinearLayoutManager(requireContext())
        binding.selectionSearch.editText?.doAfterTextChanged { query = it.toString(); render() }
        binding.selectionApply.isVisible = limit != 1
        binding.selectionApply.setOnClickListener { finish() }
        ServerSettingsOverviewViewModel.observeStoreState(guildId).ui(this).appSubscribe(javaClass) { state ->
            if (!state.canManage) dismiss() else { channels = state.guildChannels; render() }
        }
    }

    private fun eligible(channel: Channel) = when (mode) {
        RESOURCE -> GuildManagementEligibility.resourceChannel(guildId, channel)
        CHATTABLE -> GuildManagementEligibility.chattableChannel(guildId, channel)
        else -> GuildManagementEligibility.publicChannel(guildId, channel)
    }

    private fun render() {
        val options = channels.filter { it.type in if (mode == RESOURCE) listOf(Channel.GUILD_TEXT) else if (mode == PUBLIC_TEXT)
            listOf(Channel.GUILD_TEXT, Channel.GUILD_ANNOUNCEMENT, Channel.GUILD_FORUM, Channel.GUILD_MEDIA) else
            listOf(Channel.GUILD_TEXT, Channel.GUILD_ANNOUNCEMENT, Channel.GUILD_VOICE, Channel.GUILD_STAGE_VOICE, Channel.GUILD_FORUM, Channel.GUILD_MEDIA) }
        val categories = channels.filter { it.type == Channel.CATEGORY }.sortedBy { it.position }
        val grouped = options.groupBy { it.parentId }
        val order = listOf(0L to getString(R.string.server_management_uncategorized)) + categories.map { it.id to it.getDisplayName() }
        val rows = mutableListOf<Row>()
        order.forEach { (parentId, label) ->
            val group = grouped[parentId].orEmpty().sortedWith(compareBy({ it.position }, { it.id }))
            val visible = group.filter { it.getDisplayName().contains(query, true) || label.contains(query, true) }
            if (visible.isNotEmpty()) {
                rows.add(Row(parentId, label, null, group.filter(::eligible).map { it.id }))
                rows.addAll(visible.map { Row(it.id, it.getDisplayName(), it) })
            }
        }
        selected.filter { id -> channels.none { it.id == id } }.forEach {
            rows.add(Row(it, getString(R.string.server_management_missing_channel, it), null, missing = true))
        }
        adapter?.setData(rows)
    }

    private data class Row(val id: Long, val label: String, val channel: Channel?, val categoryIds: List<Long> = emptyList(), val missing: Boolean = false)

    private inner class Holder(private val row: ServerManagementChannelItemBinding) : SimpleRecyclerAdapter.ViewHolder<Row>(row.root) {
        override fun bind(data: Row) {
            val header = data.channel == null && !data.missing
            val checked = if (header) data.categoryIds.isNotEmpty() && data.categoryIds.all(selected::contains) else data.id in selected
            row.channelIcon.isVisible = !header
            data.channel?.let { channel ->
                val attr = when (channel.type) {
                    Channel.GUILD_VOICE -> R.attr.ic_volume_up
                    Channel.GUILD_STAGE_VOICE -> R.attr.ic_channel_stage
                    else -> R.attr.ic_channel_text
                }
                row.channelIcon.setImageResource(row.root.getThemedDrawableRes(attr))
            }
            row.channelChoice.setText(if (header && limit != 1) getString(R.string.server_management_category_all, data.label) else data.label)
            row.channelChoice.setChecked(checked, false)
            row.channelChoice.setButtonVisibility(!header || limit != 1)
            val allowed = data.channel?.let(::eligible) == true
            row.channelChoice.setSubtext(if (!header && !allowed) getString(if (mode == RESOURCE)
                R.string.server_management_resource_locked else R.string.server_management_channel_locked) else null)
            if (header && limit == 1 || !header && !allowed && !checked || header && data.categoryIds.isEmpty()) {
                row.channelChoice.setDisabledTooltip(if (header) null else getString(R.string.server_management_channel_locked))
            } else row.channelChoice.setContainerClickListener {
                if (header) {
                    if (checked) selected.removeAll(data.categoryIds.toSet())
                    else selected.addAll(data.categoryIds.take((limit - selected.size).coerceAtLeast(0)))
                } else if (data.id in selected) selected.remove(data.id)
                else if (limit == 1) { selected.clear(); selected.add(data.id); finish(); return@setContainerClickListener }
                else if (selected.size < limit) selected.add(data.id)
                render()
            }
        }
    }
    private fun finish() {
        setFragmentResult(argumentsOrDefault.getString("request").orEmpty(), bundleOf(ServerManagementSelectionSheet.RESULT_IDS to selected.toLongArray()))
        dismiss()
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putLongArray("selected", selected.toLongArray()); super.onSaveInstanceState(outState) }
    override fun onDestroyView() { bound?.selectionList?.adapter = null; adapter = null; bound = null; super.onDestroyView() }

    companion object {
        const val PUBLIC = 0
        const val CHATTABLE = 1
        const val RESOURCE = 2
        const val PUBLIC_TEXT = 3
        fun show(manager: FragmentManager, request: String, guildId: Long, selected: List<Long>, mode: Int = PUBLIC, limit: Int = Int.MAX_VALUE) {
            if (manager.findFragmentByTag(request) != null) return
            ServerManagementChannelPicker().apply { arguments = bundleOf("guild" to guildId, "request" to request,
                "selected" to selected.toLongArray(), "mode" to mode, "limit" to limit) }.show(manager, request)
        }
    }
}
