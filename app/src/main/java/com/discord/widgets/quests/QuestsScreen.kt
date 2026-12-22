package com.discord.widgets.quests

import com.discord.R

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.widget.ImageView
import android.graphics.drawable.RippleDrawable
import android.graphics.Color
import com.google.android.material.button.MaterialButton
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.discord.stores.StoreStream
import com.google.gson.JsonObject
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.DialogFragment
import com.discord.utilities.feature.NativeFeatureSession
import com.discord.widgets.notice.WidgetNoticeDialog
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import retrofit2.Call

internal class QuestsScreen(
    context: Context,
    private val session: NativeFeatureSession,
    private val dialogs: FragmentManager,
    private val openVideoPage: (Quest, QuestTask, Long) -> Unit,
) : LinearLayout(context) {
    private val api = QuestApi(session)
    private val request = QuestRequest(session)
    private val orbsRequest = QuestRequest(session)
    private val receiptRequest = QuestRequest(session)
    private val noticeTag = "axycord-quest-notice"
    private var retryReceipt: Runnable? = null
    private val palette = QuestPalette(context)
    private val active = palette.button(context, "Current")
    private val claimed = palette.button(context, "Claimed")
    private val refresh = android.widget.ImageButton(context).apply {
        setImageResource(R.drawable.ic_axycord_shop_refresh)
        imageTintList = ColorStateList.valueOf(palette.ink)
        contentDescription = "Refresh video quests"
        background = RippleDrawable(ColorStateList.valueOf(blend(palette.surface, palette.ink, 0.18)),
            surface(14), surface(14, Color.WHITE))
        scaleType = ImageView.ScaleType.CENTER
        minimumWidth = dp(48)
        minimumHeight = dp(48)
    }
    private val banner = TextView(context).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        setTextColor(palette.ink)
        typeface = palette.regular
        textSize = 14f
        background = surface(14)
    }
    private val orbsBalance = TextView(context).apply {
        typeface = palette.bold
        textSize = 16f
        gravity = Gravity.START
        setTextColor(palette.ink)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val overview = LinearLayout(context).apply {
        orientation = VERTICAL
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
            blend(palette.surface, palette.progress, 0.08), palette.surface,
        )).apply {
            cornerRadius = dp(22).toFloat()
            setStroke(dp(1), palette.border)
        }
        setPadding(dp(18), dp(18), dp(18), dp(18))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_axycord_quests)
                imageTintList = ColorStateList.valueOf(palette.progress)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LayoutParams(dp(28), dp(28)))
            addView(TextView(context).apply {
                text = "Video Quests"
                setTextColor(palette.ink)
                typeface = palette.bold
                textSize = 24f
                if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
        })
        label("Watch videos and earn rewards directly on mobile.", muted = true, top = 8)
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = surface(14, palette.surface)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_axycord_orbs)
                imageTintList = ColorStateList.valueOf(palette.progress)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LayoutParams(dp(24), dp(24)))
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                label("Your balance", size = 12f, muted = true, top = 0)
                addView(orbsBalance)
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
    }
    private val sectionTitle = TextView(context).apply {
        typeface = palette.bold
        textSize = 19f
        setTextColor(palette.ink)
        if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    }
    private val cards = LinearLayout(context).apply { orientation = VERTICAL }
    private var list: QuestList? = null
    private var history = false
    private var refreshOnReturn = false
    private var accountId: Long? = null
    private var lastBalance: Long? = null

    init {
        orientation = VERTICAL
        addView(overview)
        renderBalance()
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(LinearLayout(context).apply {
                background = surface(16)
                setPadding(dp(4), dp(4), dp(4), dp(4))
                listOf(active, claimed).forEachIndexed { index, button ->
                    (button as MaterialButton).cornerRadius = dp(12)
                    addView(button, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (index > 0) marginStart = dp(4)
                    })
                }
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(refresh, LayoutParams(dp(48), dp(48)).apply { marginStart = dp(10) })
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        addView(banner, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        addView(sectionTitle, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(16)
        })
        sectionTitle.visibility = View.GONE
        addView(cards)
        active.setOnClickListener { selectHistory(false) }
        claimed.setOnClickListener { selectHistory(true) }
        refresh.setOnClickListener { load() }
        updateButtons()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        load()
    }

    override fun onDetachedFromWindow() {
        (dialogs.findFragmentByTag(noticeTag) as? DialogFragment)?.dismissAllowingStateLoss()
        request.cancel()
        orbsRequest.cancel()
        receiptRequest.cancel()
        retryReceipt?.let(::removeCallbacks)
        retryReceipt = null
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus && refreshOnReturn) {
            refreshOnReturn = false
            load()
        }
    }

    private fun selectHistory(value: Boolean) {
        if (history == value || request.busy) return
        history = value
        list = null
        cards.removeAllViews()
        sectionTitle.visibility = View.GONE
        load()
    }

    private fun load() {
        if (request.busy || !isAttachedToWindow || !session.isActive) return
        val current = StoreStream.getUsers().getMe().id
        if (current != accountId) {
            accountId = current
            lastBalance = null
            renderBalance()
            list = null
            cards.removeAllViews()
            sectionTitle.visibility = View.GONE
        }
        refreshOrbs()
        perform(
            loading = "Loading quests…",
            makeCall = { if (history) api.claimed() else api.current() },
        ) { json ->
            list = readQuests(json, history)
            render()
        }
    }

    private fun refreshOrbs() {
        val expected = accountId ?: return
        if (!isAttachedToWindow) return
        orbsRequest.cancel()
        renderBalance(loading = lastBalance == null)
        orbsRequest.send(
            makeCall = { api.orbBalance() },
            onError = { renderBalance() },
        ) { payload ->
            if (StoreStream.getUsers().getMe().id == expected) {
                lastBalance = readOrbBalance(payload) ?: lastBalance
                renderBalance()
            }
        }
    }

    private fun renderBalance(loading: Boolean = false) {
        val balance = lastBalance
        orbsBalance.text = when {
            balance != null -> "${formatOrbs(balance)} Orbs"
            loading -> "Orbs …"
            else -> "Orbs —"
        }
        orbsBalance.contentDescription = when {
            balance != null -> "Orbs balance: ${formatOrbs(balance)}"
            loading -> "Loading Orbs balance"
            else -> "Orbs balance unavailable"
        }
    }

    private fun perform(
        loading: String,
        makeCall: () -> Call<JsonObject>,
        onSuccess: (JsonObject) -> Unit,
    ) {
        if (request.busy) return
        showMessage(loading)
        request.send(
            makeCall = makeCall,
            onError = { message ->
                updateButtons()
                showMessage(message)
            },
            onSuccess = { json ->
                if (StoreStream.getUsers().getMe().id != accountId) {
                    load()
                } else {
                    updateButtons()
                    onSuccess(json)
                }
            },
        )
        updateButtons()
    }

    private fun updateButtons() {
        active.isSelected = !history
        claimed.isSelected = history
        listOf(active, claimed).forEach { button ->
            button.setTextColor(if (button.isSelected) palette.progress else palette.ink)
            (button as MaterialButton).apply {
                backgroundTintList = ColorStateList.valueOf(if (isSelected) blend(palette.surface, palette.progress, 0.12) else palette.surface)
                strokeColor = ColorStateList.valueOf(if (isSelected) palette.progress else palette.border)
            }
        }
        // Selected tabs stay enabled/readable; selectHistory already ignores repeated taps.
        active.isEnabled = !request.busy
        claimed.isEnabled = !request.busy
        refresh.isEnabled = !request.busy
        refresh.alpha = if (request.busy) 0.5f else 1f
    }

    private fun showMessage(message: String?) {
        banner.text = message
        banner.visibility = if (message == null) View.GONE else View.VISIBLE
        banner.setPadding(dp(14), dp(10), dp(14), dp(10))
    }

    private fun render() {
        cards.removeAllViews()
        val data = list ?: return
        val now = System.currentTimeMillis()
        val visible = data.mobileVideoQuests(history, now)
        sectionTitle.text = if (history) "Claimed video quests" else "Available video quests"
        sectionTitle.visibility = if (visible.isEmpty()) View.GONE else View.VISIBLE
        val blockedUntil = data.blockedUntil?.takeIf { it > now }
        showMessage(when {
            visible.isEmpty() -> if (history) "No claimed video quests yet." else "No mobile video quests are currently available. Refresh to check again."
            blockedUntil != null -> "You can accept more quests after ${formatDate(blockedUntil)}."
            else -> null
        })
        visible.sortedWith(compareBy<Quest> { it.claimed }.thenByDescending { it.completed }
            .thenByDescending { it.enrolled }.thenBy { it.endsAt ?: Long.MAX_VALUE })
            .forEach { quest -> addQuestCard(quest, now, blockedUntil != null) }
    }

    private fun addQuestCard(quest: Quest, now: Long, enrollmentBlocked: Boolean) {
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = surface(22)
        }
        cards.addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })
        card.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            val icon = context.getDrawable(R.drawable.ic_axycord_quests)?.mutate()?.apply {
                setTint(palette.progress)
            }
            addView(QuestArtwork.thumbnail(context, quest.artwork, icon, palette.border, dp(68), dp(12)))
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                label("VIDEO QUEST", 12f, bold = true, muted = true, top = 0)
                label(quest.name, 19f, bold = true, top = 3)
                quest.game?.takeIf { it != quest.name }?.let { label(it, muted = true, top = 2) }
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
        })
        val state = when {
            quest.claimed -> "Reward claimed"
            quest.canClaim(now) -> "Ready to claim"
            quest.completed -> "Claim period ended"
            quest.startsAt != null && now < quest.startsAt -> "Upcoming"
            quest.endsAt != null && now >= quest.endsAt -> "Expired"
            quest.enrolled -> "In progress"
            else -> "Available"
        }
        card.addView(TextView(context).apply {
            text = state
            textSize = 13f
            typeface = palette.bold
            val stateFill = blend(palette.surface, if (quest.canClaim(now) || quest.claimed) palette.progress else palette.ink, 0.09)
            setTextColor(accessibleColor(if (quest.canClaim(now) || quest.claimed) palette.progress else palette.ink, stateFill))
            background = surface(12, stateFill)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        val deadline = if (quest.completed) quest.rewardEndsAt else quest.endsAt
        if (!quest.claimed) {
            deadline?.let { card.label(if (quest.completed) "Claim by ${formatDate(it)}" else "Ends ${formatDate(it)}", muted = true) }
        }
        if (quest.rewards.isNotEmpty() || quest.orbsClaimed != null) {
            card.addView(LinearLayout(context).apply {
                orientation = VERTICAL
                background = surface(14, blend(palette.surface, palette.progress, 0.045))
                setPadding(dp(12), dp(10), dp(12), dp(12))
                label("REWARD", 12f, bold = true, muted = true, top = 0)
                showRewards(quest)
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        }
        val tasks = if (quest.claimed) emptyList() else quest.mobileVideoTasks
        if (!quest.completed && tasks.size > 1) {
            card.label(if (quest.requiresAll) "Complete all tasks" else "Complete one task", bold = true)
        }
        tasks.forEach { task ->
            card.addView(LinearLayout(context).apply {
                orientation = VERTICAL
                background = surface(14, blend(palette.surface, palette.ink, 0.035))
                setPadding(dp(12), dp(10), dp(12), dp(12))
                label(task.label, 15f, bold = true, top = 0)
                task.instructions?.takeIf { it != task.label }?.let { label(it) }
                task.platformHint?.let { label(it, muted = true) }
                if (task.target > 0) {
                    val value = task.progress.coerceAtMost(task.target)
                    val text = if (task.isTimed) "${duration(value)} / ${duration(task.target)}" else "$value / ${task.target}"
                    label(text, muted = true, top = 8)
                    addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                        max = task.target
                        progress = value
                        progressTintList = ColorStateList.valueOf(palette.progress)
                        progressBackgroundTintList = ColorStateList.valueOf(palette.border)
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LayoutParams(LayoutParams.MATCH_PARENT, dp(10)).apply { topMargin = dp(4) })
                }
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
            if (quest.enrolled && !quest.completed && !quest.claimed && (quest.endsAt == null || now < quest.endsAt) &&
                task.isMobileVideo && task.videos.isNotEmpty() && task.target > task.progress
            ) {
                card.button("Watch video") { openVideo(quest, task) }
            }
        }
        when {
            quest.claimed && quest.rewards.any { it.isCode } -> card.button("View reward code") { showCode(quest) }
            quest.canClaim(now) -> quest.platforms.forEach { platform ->
                val platformName = when (platform) {
                    0 -> null
                    1 -> "Xbox"
                    2 -> "PlayStation"
                    3 -> "Switch"
                    4 -> "PC"
                    else -> return@forEach
                }
                card.button(platformName?.let { "Claim for $it" } ?: "Claim reward") { claim(quest, platform) }
            }
            quest.canEnroll(now) && !enrollmentBlocked -> card.button("Accept video quest") { enroll(quest) }
        }
    }

    private fun LinearLayout.showRewards(quest: Quest) {
        quest.orbsClaimed?.takeIf { quest.claimed }?.let { earned ->
            label("${formatOrbs(earned)} Orbs earned", bold = true)
        }
        quest.rewards.forEach { reward ->
            val orbs = reward.orbs
            when {
                orbs == null && reward.premiumOrbs != null && !quest.claimed ->
                    label("${formatOrbs(reward.premiumOrbs.toLong())} Orbs with eligible Nitro", bold = true)
                orbs == null -> label("Reward · ${reward.name}")
                quest.claimed && quest.orbsClaimed == null -> label("Orbs reward · amount unavailable")
                !quest.claimed -> {
                    val prefix = if (quest.completed) "Claim" else "Earn"
                    label("$prefix ${formatOrbs(orbs.toLong())} Orbs", bold = true)
                    reward.premiumOrbs?.takeIf { it > orbs }?.let { premium ->
                        label("${formatOrbs(premium.toLong())} Orbs with eligible Nitro", muted = true)
                    }
                }
            }
        }
    }

    private fun ensureCurrentAccount(): Boolean {
        if (session.isActive && StoreStream.getUsers().getMe().id == accountId) return true
        load()
        return false
    }

    private fun enroll(quest: Quest) {
        if (!ensureCurrentAccount() || !quest.canEnroll(System.currentTimeMillis())) return
        perform("Accepting quest…", { api.enroll(quest.id, quest.actionBody()) }) { json ->
            if (json.text("enrolled_at") == null) throw QuestException("Discord did not confirm enrollment.")
            updateQuest(quest.copy(enrolled = true))
            load()
        }
    }

    private fun claim(quest: Quest, platform: Int) {
        if (!ensureCurrentAccount() || !quest.canClaim(System.currentTimeMillis())) return
        perform("Claiming reward…", { api.claim(quest.id, quest.actionBody(platform)) }) { json ->
            if (json.text("claimed_at") == null) {
                val errors = json.get("errors")?.takeIf { it.isJsonArray }?.asJsonArray
                val firstError = errors?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject?.text("message")
                throw QuestException(firstError?.take(180) ?: "Discord did not confirm the reward claim.")
            }
            val amount = readOrbsClaimed(json)
            updateQuest(quest.copy(claimed = true, orbsClaimed = amount))
            showClaimReceipt(quest, amount)
            load()
        }
    }

    private fun showClaimReceipt(quest: Quest, amount: Long?) {
        val expected = accountId ?: return
        receiptRequest.cancel()
        retryReceipt?.let(::removeCallbacks)
        retryReceipt = null
        val hasOrbs = quest.rewards.any { it.orbs != null || it.premiumOrbs != null }
        val show = { claimedOrbs: Long? ->
            if (isAttachedToWindow && StoreStream.getUsers().getMe().id == expected) {
                val message = when {
                    claimedOrbs != null -> "You earned ${formatOrbs(claimedOrbs)} Orbs for ${quest.name}."
                    hasOrbs -> "Discord confirmed the claim. The Orbs amount is pending in Claimed."
                    else -> "Your reward for ${quest.name} is ready in Claimed."
                }
                notice("Reward claimed", message)
            }
        }
        if (amount != null || !hasOrbs) {
            show(amount)
            return
        }
        fun loadReceipt(mayRetry: Boolean) {
            if (!isAttachedToWindow || StoreStream.getUsers().getMe().id != expected) return
            receiptRequest.send({ api.claimed() }, { show(null) }) { payload ->
                val credited = readQuests(payload, history = true).quests.firstOrNull { it.id == quest.id }?.orbsClaimed
                if (credited == null && mayRetry) {
                    retryReceipt = Runnable { loadReceipt(mayRetry = false) }.also { postDelayed(it, 900L) }
                } else {
                    show(credited)
                    refreshOrbs()
                }
            }
        }
        loadReceipt(mayRetry = true)
    }

    private fun updateQuest(quest: Quest) {
        list = list?.let { data -> data.copy(quests = data.quests.map { if (it.id == quest.id) quest else it }) }
        render()
    }

    private fun showCode(quest: Quest) {
        if (!ensureCurrentAccount()) return
        perform("Loading reward code…", { api.rewardCode(quest.id) }) { json ->
            val code = json.text("code") ?: throw QuestException("This quest has no available reward code.")
            showMessage(null)
            notice("Reward code", code, "Copy code") {
                if (!session.isActive) return@notice
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Quest reward code", code))
                Toast.makeText(context, "Reward code copied", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openVideo(quest: Quest, task: QuestTask) {
        if (!ensureCurrentAccount()) return
        val expectedAccount = accountId ?: return
        refreshOnReturn = true
        openVideoPage(quest, task, expectedAccount)
    }

    private fun notice(title: String, message: String, action: String? = null, confirmed: () -> Unit = {}) {
        if (!session.isActive || dialogs.isStateSaved) return
        WidgetNoticeDialog.show(dialogs, headerText = title, bodyText = message,
            okText = action ?: context.getString(R.string.okay),
            cancelText = action?.let { context.getString(R.string.cancel) }, tag = noticeTag,
            listenerMap = mapOf(R.id.notice_ok to { if (session.isActive) confirmed() }))
    }

    private fun surface(radius: Int, fill: Int = palette.surface) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(fill)
        setStroke(dp(1), palette.border)
    }

    private fun LinearLayout.label(
        value: String, size: Float = 14f, bold: Boolean = false, muted: Boolean = false, top: Int = 6,
    ) {
        addView(TextView(context).apply {
            text = value
            textSize = size
            typeface = if (bold) palette.bold else palette.regular
            setTextColor(if (muted) palette.muted else palette.ink)
            includeFontPadding = false
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })
    }

    private fun LinearLayout.button(value: String, onClick: () -> Unit) {
        addView(palette.button(context, value, primary = true).apply {
            setOnClickListener { if (!request.busy) onClick() }
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
    }
}

internal fun View.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
internal fun duration(seconds: Int): String = String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
private fun formatDate(millis: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    .format(Date(millis))
private fun formatOrbs(amount: Long): String = NumberFormat.getIntegerInstance().format(amount)
