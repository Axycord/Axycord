package com.discord.widgets.user

import com.discord.api.presence.ClientStatus
import com.discord.app.AppViewModel
import com.discord.models.domain.ModelCustomStatusSetting
import com.discord.models.domain.emoji.ModelEmojiUnicode
import com.discord.restapi.RestAPIInterface
import com.discord.stores.StoreStream
import com.discord.stores.StoreUserSettings
import com.discord.stores.UserSettings
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.computationLatest
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.widgets.user.profile.UserStatusPresenceCustomView
import rx.Observable

class WidgetUserStatusSheetViewModel(
    val storeUserSettings: StoreUserSettings = StoreStream.getUserSettings(),
    val restAPI: RestAPIInterface = RestAPI.api,
    storeObservable: Observable<ModelCustomStatusSetting> = storeUserSettings.observeCustomStatus(),
    private val placeholderEmoji: () -> ModelEmojiUnicode = ::getPlaceholderEmoji,
) : AppViewModel<WidgetUserStatusSheetViewModel.ViewState>(ViewState.Uninitialized) {

    init {
        storeObservable
            .computationLatest()
            .ui(this)
            .appSubscribe(WidgetUserStatusSheetViewModel::class.java, onNext = ::handleStoreState)
    }

    fun clearCustomStatus() {
        storeUserSettings.updateCustomStatus(null)
            .restSubscribeOn()
            .appSubscribe(WidgetUserStatusSheetViewModel::class.java) {}
    }

    fun setStatus(status: ClientStatus) = UserSettings.status.set(status)

    private fun handleStoreState(status: ModelCustomStatusSetting) {
        val customStatus = if (status == ModelCustomStatusSetting.CLEAR) {
            UserStatusPresenceCustomView.ViewState.WithPlaceholder(placeholderEmoji())
        } else {
            val emoji = if (status.emojiId != null || !status.emojiName.isNullOrEmpty()) {
                UserStatusPresenceCustomView.Emoji(
                    status.emojiId?.toString(),
                    status.emojiName,
                    status.emojiId?.let { StoreStream.getEmojis().getCustomEmojiInternal(it)?.isAnimated } == true,
                )
            } else null
            UserStatusPresenceCustomView.ViewState.WithStatus(emoji, status.text)
        }
        updateViewState(ViewState.Loaded(customStatus))
    }

    sealed class ViewState {
        object Uninitialized : ViewState()
        data class Loaded(
            val customStatusViewState: UserStatusPresenceCustomView.ViewState,
        ) : ViewState()
    }

    companion object {
        private val placeholderNames = arrayOf(
            "grinning",
            "grimacing",
            "grin",
            "joy",
            "smiley",
            "smile",
            "thinking",
            "flushed",
            "eggplant",
        )

        private fun getPlaceholderEmoji(): ModelEmojiUnicode {
            val emojis = StoreStream.getEmojis().unicodeEmojisNamesMap
            return emojis[placeholderNames.random()]
                ?: emojis.values.randomOrNull()
                ?: ModelEmojiUnicode(surrogates = "\uD83D\uDCAC")
        }
    }
}
