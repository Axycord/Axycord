package com.discord.widgets.user.badges

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout

/** Grid columns determine the tile size, including narrow screens and split-screen windows. */
class BadgeTileView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY))
    }
}
