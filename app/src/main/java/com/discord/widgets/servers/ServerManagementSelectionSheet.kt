package com.discord.widgets.servers

import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.core.os.bundleOf
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.setFragmentResult
import androidx.recyclerview.widget.LinearLayoutManager
import com.discord.R
import com.discord.app.AppBottomSheet
import com.discord.databinding.ServerManagementSelectionItemBinding
import com.discord.databinding.ServerManagementSelectionSheetBinding
import com.discord.utilities.views.SimpleRecyclerAdapter

/** Searchable native picker; result/state contains IDs, never a captured Fragment callback. */
class ServerManagementSelectionSheet : AppBottomSheet(true) {
    private val selected = linkedSetOf<Long>()
    private var bound: ServerManagementSelectionSheetBinding? = null
    override fun getContentViewResId() = R.layout.server_management_selection_sheet

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = ServerManagementSelectionSheetBinding.bind(view).also { bound = it }
        val args = argumentsOrDefault
        val ids = args.getLongArray("ids") ?: longArrayOf()
        val labels = args.getStringArray("labels").orEmpty()
        selected.clear()
        selected.addAll((savedInstanceState?.getLongArray("selected") ?: args.getLongArray("selected") ?: longArrayOf()).toList())
        val availableIds = ids.toSet()
        val options = ids.zip(labels.toList()) + selected.filterNot { it in availableIds }
            .map { it to getString(R.string.server_management_unavailable_item, it) }
        val limit = args.getInt("limit", 1)
        binding.selectionTitle.text = args.getString("title")
        val adapter = SimpleRecyclerAdapter(options) { inflater, parent ->
            val row = ServerManagementSelectionItemBinding.inflate(inflater, parent, false)
            object : SimpleRecyclerAdapter.ViewHolder<Pair<Long, String>>(row.root) {
                override fun bind(data: Pair<Long, String>) {
                    row.root.setText(data.second)
                    row.root.setChecked(data.first in selected, false)
                    if (data.first !in availableIds && data.first !in selected) {
                        row.root.setDisabledTooltip(R.string.server_management_unavailable)
                        return
                    }
                    row.root.setContainerClickListener {
                        if (limit == 1) {
                            selected.clear()
                            selected.add(data.first)
                            finish()
                        } else if (data.first in selected) {
                            selected.remove(data.first)
                            row.root.setChecked(false, false)
                        } else if (selected.size < limit) {
                            selected.add(data.first)
                            row.root.setChecked(true, false)
                        } else Toast.makeText(requireContext(), getString(R.string.server_management_selection_limit, limit), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        binding.selectionList.layoutManager = LinearLayoutManager(requireContext())
        binding.selectionList.adapter = adapter
        binding.selectionSearch.editText?.doAfterTextChanged { query ->
            adapter.setData(options.filter { it.second.contains(query.toString(), ignoreCase = true) })
        }
        binding.selectionApply.visibility = if (limit == 1) View.GONE else View.VISIBLE
        binding.selectionApply.setOnClickListener { finish() }
    }

    private fun finish() {
        setFragmentResult(argumentsOrDefault.getString("request").orEmpty(), bundleOf(RESULT_IDS to selected.toLongArray()))
        dismiss()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLongArray("selected", selected.toLongArray())
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        bound?.selectionList?.adapter = null
        bound = null
        super.onDestroyView()
    }

    companion object {
        const val RESULT_IDS = "selected_ids"
        fun show(manager: FragmentManager, request: String, title: String,
            options: List<Pair<Long, String>>, selected: List<Long> = emptyList(), limit: Int = 1) {
            if (manager.findFragmentByTag(request) != null) return
            ServerManagementSelectionSheet().apply {
                arguments = bundleOf("request" to request, "title" to title,
                    "ids" to options.map { it.first }.toLongArray(), "labels" to options.map { it.second }.toTypedArray(),
                    "selected" to selected.toLongArray(), "limit" to limit)
            }.show(manager, request)
        }
    }
}
