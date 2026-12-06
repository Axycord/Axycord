package com.discord.widgets.servers.community

import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.discord.app.producerViewModelFactory
import com.discord.stores.StoreStream

/** The page and confirmation share state only for this guild and account. */
internal fun Fragment.communityOverviewViewModel(guildId: () -> Long) = lazy {
    val id = guildId()
    ViewModelProvider(requireActivity(), producerViewModelFactory { WidgetServerSettingsCommunityOverviewViewModel(id) })
        .get("community:$id:${StoreStream.getUsers().getMe().id}", WidgetServerSettingsCommunityOverviewViewModel::class.java)
}
