package com.discord.widgets.settings

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.fragment.app.setFragmentResultListener
import com.discord.R
import com.discord.api.user.TypingIndicatorEmoji
import com.discord.api.user.TypingIndicatorStyle
import com.discord.api.user.User
import com.discord.app.AppFragment
import com.discord.databinding.WidgetSettingsTypingIndicatorBinding
import com.discord.stores.StoreStream
import com.discord.utilities.color.ColorCompat
import com.discord.utilities.feature.FeatureSessionGuard
import com.discord.utilities.rest.ClientBackend
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.user.UserUtils.getDisplayName
import com.discord.views.typing.TypingIndicatorEmojiView
import com.discord.views.typing.TypingIndicatorPresentation
import com.discord.widgets.chat.input.emoji.WidgetEmojiPickerSheet
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import rx.android.schedulers.AndroidSchedulers
import rx.subscriptions.CompositeSubscription

class WidgetSettingsTypingIndicator : AppFragment(R.layout.widget_settings_typing_indicator) {
    private var binding: WidgetSettingsTypingIndicatorBinding? = null
    private var request: Call<User>? = null
    private var token: String? = null
    private var ownerId: Long = 0L
    private var guard: FeatureSessionGuard? = null
    private var subscriptions = CompositeSubscription()
    private var saved = TypingIndicatorStyle.DEFAULT
    private var draft = TypingIndicatorStyle.DEFAULT
    private var loaded = false
    private var eligible = false
    private var expanded = false
    private var closed = false
    private var retry = false
    private var status: String? = null
    private var restoredOwner = 0L
    private var restoredDraft: TypingIndicatorStyle? = null
    private val slots = mutableListOf<TypingIndicatorEmojiView>()
    private val slotContainers = mutableListOf<FrameLayout>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restoredOwner = savedInstanceState?.getLong(STATE_OWNER) ?: 0L
        restoredDraft = savedInstanceState?.getSerializable(STATE_DRAFT) as? TypingIndicatorStyle
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong(STATE_OWNER, ownerId)
        outState.putSerializable(STATE_DRAFT, draft)
        super.onSaveInstanceState(outState)
    }

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        setActionBarTitle(R.string.axycord_typing_indicator_title)
        setActionBarSubtitle(R.string.user_settings)
        setActionBarDisplayHomeAsUpEnabled()
        SettingsNavigation.bindBack(this)
        val bound = WidgetSettingsTypingIndicatorBinding.bind(view)
        binding = bound
        val me = StoreStream.getUsers().getMeWithoutDeveloperOverrides()
        ownerId = me.id
        token = StoreStream.getAuthentication().getAuthState()?.token
        guard = FeatureSessionGuard(ownerId, token)
        closed = false
        loaded = false
        eligible = TypingIndicatorEditor.canSave(me.premiumTier)
        saved = me.typingIndicatorStyle?.normalized() ?: TypingIndicatorStyle.DEFAULT
        draft = restoredDraft?.takeIf { restoredOwner == ownerId }?.normalized() ?: saved
        slots.clear()
        slotContainers.clear()
        repeat(3) { index ->
            val emoji = TypingIndicatorEmojiView(requireContext())
            val box = FrameLayout(requireContext()).apply {
                val fill = ColorCompat.getThemedColor(context, R.attr.colorBackgroundPrimary)
                val stroke = ColorCompat.getThemedColor(context, R.attr.colorBackgroundModifierAccent)
                fun shape(color: Int) = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat(); setColor(color); setStroke(dp(1), stroke)
                }
                background = RippleDrawable(ColorStateList.valueOf(stroke), shape(fill), shape(Color.WHITE))
                isFocusable = true
                contentDescription = getString(R.string.axycord_typing_choose_emoji, index + 1)
                addView(emoji, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER))
                setOnClickListener {
                    if (request == null && sessionActive()) WidgetEmojiPickerSheet.showForTypingIndicator(parentFragmentManager, index)
                }
            }
            bound.typingSlots.addView(box, LinearLayout.LayoutParams(0, dp(64), 1f).apply {
                if (index > 0) marginStart = dp(8)
            })
            slots += emoji
            slotContainers += box
        }
        bound.typingAnimationRow.setOnClickListener {
            WidgetTypingIndicatorChoiceSheet.show(parentFragmentManager, true, draft.motion, intArrayOf(0, 1, 2, 3), draft)
        }
        bound.typingTextRow.setOnClickListener {
            WidgetTypingIndicatorChoiceSheet.show(parentFragmentManager, false, draft.suggestion,
                TypingIndicatorEditor.suggestions(expanded, saved.suggestion), draft)
        }
        bound.typingSurprise.setOnClickListener {
            val emojis = chooseSurpriseEmojis()
            select(TypingIndicatorStyle(emojis, (1..3).random(),
                TypingIndicatorEditor.suggestions(expanded, saved.suggestion).filter { it != 0 }.random()))
        }
        bound.typingReset.setOnClickListener { select(TypingIndicatorStyle.DEFAULT) }
        bound.typingApply.setOnClickListener { save() }
        bound.typingRetry.setOnClickListener { refresh(preserveDraft = true) }

        setFragmentResultListener(WidgetTypingIndicatorChoiceSheet.RESULT) { _, result ->
            if (request != null || !sessionActive()) return@setFragmentResultListener
            val value = result.getInt(WidgetTypingIndicatorChoiceSheet.ARG_SELECTED)
            if (result.getBoolean(WidgetTypingIndicatorChoiceSheet.ARG_ANIMATION)) {
                if (value in 0..3) select(draft.copy(animation = value))
            } else if (value in TypingIndicatorEditor.suggestions(expanded, saved.suggestion)) {
                select(draft.copy(typingSuggestion = value))
            }
        }
        setFragmentResultListener(WidgetEmojiPickerSheet.TYPING_EMOJI_RESULT) { _, result ->
            if (request != null || !sessionActive()) return@setFragmentResultListener
            val slot = result.getInt(WidgetEmojiPickerSheet.TYPING_EMOJI_SLOT, -1)
            val id = result.getString(WidgetEmojiPickerSheet.TYPING_EMOJI_ID)
            val emoji = TypingIndicatorEmoji(customEmojiId = id, unicodeEmoji = if (id == null)
                result.getString(WidgetEmojiPickerSheet.TYPING_EMOJI_NAME) else null,
                animated = result.getBoolean(WidgetEmojiPickerSheet.TYPING_EMOJI_ANIMATED))
            if (slot !in 0..2 || !isAvailable(emoji)) {
                message(R.string.axycord_typing_emoji_unavailable)
                return@setFragmentResultListener
            }
            val existing = draft.displayEmojis
            // Discord initially fills all three slots with the first emoji. Later edits can keep
            // that initial combination or replace one slot with a different selection.
            if (existing.isNotEmpty() && existing[slot].forRequest() != emoji.forRequest() &&
                existing.withIndex().any { it.index != slot && it.value.forRequest() == emoji.forRequest() }) {
                message(R.string.axycord_typing_emoji_duplicate)
                return@setFragmentResultListener
            }
            select(TypingIndicatorEditor.withEmoji(draft, slot, emoji))
        }

        subscriptions = CompositeSubscription()
        subscriptions.add(StoreStream.getUsers().observeMeId().observeOn(AndroidSchedulers.mainThread()).subscribe {
            if (it != ownerId) endSession()
        })
        subscriptions.add(StoreStream.getAuthentication().observeAuthState().observeOn(AndroidSchedulers.mainThread()).subscribe {
            if (it?.token != token) endSession()
        })
        subscriptions.add(StoreStream.getExperiments().observeUserExperiment(EXPANDED_PRESETS)
            .observeOn(AndroidSchedulers.mainThread()).subscribe {
                expanded = it?.isOverride == false && it.bucket == 1
                render()
            })
        render()
        refresh(preserveDraft = restoredDraft != null && restoredOwner == ownerId)
        restoredDraft = null
    }

    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        render()
    }

    /** Surprise Me prefers genuine server emoji rather than the fixed Unicode sample pool. */
    private fun chooseSurpriseEmojis(): List<TypingIndicatorEmoji> {
        val me = StoreStream.getUsers().getMeWithoutDeveloperOverrides()
        val customs = if (TypingIndicatorEditor.canSave(me.premiumTier)) {
            StoreStream.getCustomEmojis().getAllGuildEmoji().values.asSequence().flatMap { it.values.asSequence() }
                .filter { custom -> canUseCustom(custom, me.id) }
                .map { TypingIndicatorEmoji(customEmojiId = it.id.toString(), animated = it.isAnimated) }
                .distinctBy { it.customEmojiId }.toList()
        } else emptyList()
        return TypingIndicatorEditor.surpriseEmojis(customs,
            RANDOM_EMOJIS.map { TypingIndicatorEmoji(unicodeEmoji = it) })
    }

    private fun canUseCustom(custom: com.discord.models.domain.emoji.ModelEmojiCustom, userId: Long): Boolean {
        if (custom.available == false || StoreStream.getGuilds().getGuild(custom.guildId) == null) return false
        return custom.roles.isEmpty() || StoreStream.getGuilds().getMembers()[custom.guildId]?.get(userId)
            ?.getRoles().orEmpty().any(custom.roles::contains)
    }

    private fun isAvailable(emoji: TypingIndicatorEmoji): Boolean {
        if (!emoji.valid) return false
        val id = emoji.customEmojiId?.toLongOrNull() ?: return true
        val me = StoreStream.getUsers().getMeWithoutDeveloperOverrides()
        if (me.id != ownerId || !TypingIndicatorEditor.canSave(me.premiumTier)) return false
        // Fake Nitro's local availability and promo override are never authorization to save an emoji.
        val custom = StoreStream.getCustomEmojis().getAllGuildEmoji().values.firstNotNullOfOrNull { it[id] } ?: return false
        return canUseCustom(custom, me.id)
    }

    private fun select(value: TypingIndicatorStyle) {
        if (request != null || !sessionActive()) return
        // Keep the chosen animation in the draft before the first emoji is picked.
        draft = value
        status = null
        render()
    }

    private fun sessionActive(): Boolean = !closed && guard?.permits(true, ClientBackend.isDiscord,
        StoreStream.getUsers().getMe().id, StoreStream.getAuthentication().getAuthState()?.token) == true

    private fun canSave() = loaded && eligible && sessionActive() &&
        TypingIndicatorEditor.canSave(StoreStream.getUsers().getMeWithoutDeveloperOverrides().premiumTier)

    private fun refresh(preserveDraft: Boolean, expected: TypingIndicatorStyle? = null) {
        if (!ClientBackend.isDiscord) {
            message(R.string.axycord_typing_unsupported)
            return
        }
        if (!sessionActive()) { endSession(); return }
        val captured = token ?: return
        requestAccount(RestAPI.api.getTypingIndicatorAccount(captured), getString(R.string.axycord_typing_loading)) { user ->
            val actual = user.typingIndicatorStyle?.value?.normalized() ?: TypingIndicatorStyle.DEFAULT
            eligible = user.premiumType?.let(TypingIndicatorEditor::canSave) ?: eligible
            loaded = true
            saved = actual
            StoreStream.getUsers().applyConfirmedTypingStyle(ownerId, captured, actual.takeIf { it.hasCustomization })
            if (expected != null) {
                if (TypingIndicatorEditor.equivalent(actual, expected)) {
                    draft = actual
                    status = getString(R.string.axycord_typing_saved)
                } else status = getString(R.string.axycord_typing_error)
            } else {
                if (!preserveDraft) draft = saved
                status = null
            }
        }
    }

    private fun save() {
        if (request != null || !canSave() || TypingIndicatorEditor.equivalent(saved, draft)) return
        if (draft.suggestion !in TypingIndicatorEditor.suggestions(expanded, saved.suggestion)) return
        // A previously saved emoji can remain in the server-confirmed style even if the local
        // guild catalog has not loaded it. New selections must pass the genuine picker checks.
        if (draft.displayEmojis.any { item ->
                saved.displayEmojis.none { it.forRequest() == item.forRequest() } && !isAvailable(item)
            }) {
            message(R.string.axycord_typing_emoji_unavailable); return
        }
        val requested = draft.normalized()
        val captured = token ?: return
        requestAccount(RestAPI.api.patchTypingIndicator(captured, TypingIndicatorEditor.patch(requested)),
            getString(R.string.axycord_typing_loading)) { user ->
            // Do not assume an omitted style or a 200 is confirmation. GET the accepted user
            // state when the response doesn't carry the field.
            val wrapper = user.typingIndicatorStyle
            if (wrapper == null) {
                refresh(preserveDraft = true, expected = requested)
            } else {
                val actual = wrapper.value?.normalized() ?: TypingIndicatorStyle.DEFAULT
                saved = actual
                StoreStream.getUsers().applyConfirmedTypingStyle(ownerId, captured, actual.takeIf { it.hasCustomization })
                if (TypingIndicatorEditor.equivalent(actual, requested)) {
                    draft = actual
                    status = getString(R.string.axycord_typing_saved)
                } else status = getString(R.string.axycord_typing_error)
            }
        }
    }

    private fun requestAccount(call: Call<User>, progress: String, success: (User) -> Unit) {
        if (request != null || !sessionActive()) return
        request = call; retry = false; status = progress; render()
        try { call.enqueue(object : Callback<User> {
            override fun onResponse(call: Call<User>, response: Response<User>) {
                if (request !== call) { response.errorBody()?.close(); return }
                request = null
                if (!sessionActive()) { response.errorBody()?.close(); endSession(); return }
                val body = response.body()
                if (response.isSuccessful && body != null && body.id == ownerId) {
                    success(body)
                } else {
                    val captchaRequired = response.errorBody()?.use { error ->
                        runCatching { com.google.gson.JsonParser.parseString(error.string()).asJsonObject.has("captcha_key") }.getOrDefault(false)
                    } == true
                    retry = true
                    status = getString(if (captchaRequired) R.string.axycord_typing_verification else when (response.code()) {
                        429 -> R.string.axycord_typing_rate_limit
                        403 -> R.string.axycord_typing_error
                        else -> R.string.axycord_typing_error
                    })
                }
                render()
            }

            override fun onFailure(call: Call<User>, error: Throwable) {
                if (request !== call || call.isCanceled) return
                request = null
                if (!sessionActive()) { endSession(); return }
                retry = true; status = getString(R.string.axycord_typing_error); render()
            }
        }) } catch (_: Exception) {
            request = null; retry = true; status = getString(R.string.axycord_typing_error); render()
        }
    }

    private fun endSession() {
        closed = true
        request?.cancel(); request = null
        guard?.close(); eligible = false; loaded = false; retry = false
        binding?.let { status = getString(R.string.axycord_typing_session_ended); render() }
    }

    private fun message(res: Int) { status = getString(res); render() }

    private fun render() {
        val bound = binding ?: return
        val live = sessionActive()
        val enabled = live && request == null
        val emoji = draft.displayEmojis
        slots.forEachIndexed { index, slot -> slot.bind(emoji.getOrNull(index), false, 34) }
        slotContainers.forEachIndexed { index, box ->
            box.isEnabled = enabled
            val selection = emoji.getOrNull(index)
            box.contentDescription = getString(R.string.axycord_typing_choose_emoji, index + 1) +
                (selection?.unicodeEmoji?.let { ": $it" } ?: selection?.customEmojiId?.let { ": custom emoji" }.orEmpty())
        }
        val custom = bound.typingPreviewEmoji.bind(draft)
        bound.typingPreviewDots.visibility = if (custom) View.GONE else View.VISIBLE
        if (custom) bound.typingPreviewDots.stop() else bound.typingPreviewDots.start()
        val me = StoreStream.getUsers().getMe()
        bound.typingPreviewText.text = TypingIndicatorPresentation.status(requireContext(), me.getDisplayName(), draft.suggestion)
        bound.typingAnimationLabel.text = TypingIndicatorPresentation.animation(requireContext(), draft.motion)
        bound.typingTextLabel.text = TypingIndicatorPresentation.shortStatus(requireContext(), draft.suggestion)
        bound.typingPremiumNotice.visibility = if (eligible) View.GONE else View.VISIBLE
        bound.typingAnimationRow.isEnabled = enabled
        bound.typingTextRow.isEnabled = enabled
        bound.typingSurprise.isEnabled = enabled
        bound.typingReset.isEnabled = enabled && (draft.hasCustomization || draft.motion != 0)
        bound.typingApply.isEnabled = enabled && canSave() && !TypingIndicatorEditor.equivalent(saved, draft)
        bound.typingStatus.text = status.orEmpty()
        bound.typingStatus.visibility = if (status.isNullOrBlank()) View.GONE else View.VISIBLE
        bound.typingRetry.visibility = if (retry && live) View.VISIBLE else View.GONE
        bound.typingRetry.isEnabled = enabled
    }

    override fun onStop() {
        binding?.typingPreviewDots?.stop()
        binding?.typingPreviewEmoji?.bind(null)
        super.onStop()
    }

    override fun onDestroyView() {
        request?.cancel(); request = null
        subscriptions.unsubscribe()
        guard?.close(); guard = null; token = null
        binding?.typingPreviewEmoji?.bind(null)
        binding = null
        slots.clear(); slotContainers.clear()
        super.onDestroyView()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXPANDED_PRESETS = "2026-11-cti-new-presets"
        private const val STATE_OWNER = "typing_owner"
        private const val STATE_DRAFT = "typing_draft"
        private val RANDOM_EMOJIS = listOf("⭐", "✨", "💬", "🌙", "🌈", "🎵", "🐱", "💜", "🦋", "🔥", "🎮", "☕")
    }
}
