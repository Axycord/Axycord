package com.discord.views.guildboost

import android.content.Context
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.CharacterStyle
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import com.discord.R
import com.discord.api.premium.PremiumTier
import com.discord.databinding.ViewPremiumUpsellInfoBinding
import com.discord.utilities.color.ColorCompat
import java.text.NumberFormat
import java.util.Currency

class GuildBoostSubscriptionUpsellView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
    private val binding = ViewPremiumUpsellInfoBinding.inflate(LayoutInflater.from(context), this, true)

    fun configure(userPremiumTier: PremiumTier, showBlurb: Boolean) {
        binding.viewPremiumUpsellInfoSubheadingBlurb.visibility = if (showBlurb) View.VISIBLE else View.GONE
        val originalPrice = formatUsd(BOOST_PRICE_CENTS)
        val discountedPrice = formatUsd((BOOST_PRICE_CENTS * (1 - BOOST_DISCOUNT)).toInt())
        val discount = NumberFormat.getPercentInstance().format(BOOST_DISCOUNT)
        val basePrice = styled(
            context.getString(R.string.guild_settings_premium_upsell_subheading)
                .replace("{price}", originalPrice),
        )
        val extraPrice = styled(
            context.getString(R.string.guild_settings_premium_upsell_subheading_extra_android)
                .replace("{price}", discountedPrice)
                .replace("{originalPrice}", originalPrice),
        )

        when (userPremiumTier) {
            PremiumTier.NONE, PremiumTier.PREMIUM_GUILD_SUBSCRIPTION_ONLY, PremiumTier.TIER_0 -> {
                binding.viewPremiumUpsellInfoSubheading.text = basePrice
                binding.viewPremiumUpsellInfoSubheadingPrice.visibility = View.GONE
            }
            PremiumTier.TIER_1 -> {
                binding.viewPremiumUpsellInfoSubheading.text = context.getString(
                    R.string.guild_settings_premium_upsell_subheading_tier_1_mobile,
                ).replace("{discountPercent}", discount)
                binding.viewPremiumUpsellInfoSubheadingPrice.text = extraPrice
                binding.viewPremiumUpsellInfoSubheadingPrice.visibility = View.VISIBLE
            }
            PremiumTier.TIER_2 -> {
                binding.viewPremiumUpsellInfoSubheading.text = context.getString(
                    R.string.guild_settings_premium_upsell_subheading_tier_2_mobile,
                ).replace("{freeSubscriptionCount}", FREE_BOOST_COUNT.toString())
                    .replace("{discountPercent}", discount)
                binding.viewPremiumUpsellInfoSubheadingPrice.text = extraPrice
                binding.viewPremiumUpsellInfoSubheadingPrice.visibility = View.VISIBLE
            }
        }
    }

    private fun formatUsd(cents: Int): String {
        val locale = resources.configuration.locale
        return NumberFormat.getCurrencyInstance(locale).apply {
            currency = Currency.getInstance("USD")
        }.format(cents / 100f)
    }

    private fun styled(source: String): CharSequence {
        val text = SpannableStringBuilder(
            source.replace("$[", "").replace("](originalPriceHook)", "").replace("!!", ""),
        )
        applyMarkup(text, BOLD_PATTERN) { StyleSpan(Typeface.BOLD) }
        applyMarkup(text, STRIKETHROUGH_PATTERN) {
            arrayOf<CharacterStyle>(StrikethroughSpan(), ForegroundColorSpan(ColorCompat.getThemedColor(context, R.attr.colorHeaderSecondary)))
        }
        return text
    }

    private fun applyMarkup(text: SpannableStringBuilder, pattern: Regex, spans: () -> Any) {
        while (true) {
            val match = pattern.find(text) ?: return
            val value = match.groupValues[1]
            text.replace(match.range.first, match.range.last + 1, value)
            val span = spans()
            (if (span is Array<*>) span.filterNotNull() else listOf(span)).forEach {
                text.setSpan(
                    it,
                    match.range.first,
                    match.range.first + value.length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }
    }

    private companion object {
        const val BOOST_PRICE_CENTS = 499
        const val FREE_BOOST_COUNT = 2
        const val BOOST_DISCOUNT = 0.3

        private val BOLD_PATTERN = Regex("\\*\\*(.+?)\\*\\*")
        private val STRIKETHROUGH_PATTERN = Regex("~~(.+?)~~")
    }
}
