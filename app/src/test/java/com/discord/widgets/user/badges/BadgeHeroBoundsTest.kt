package com.discord.widgets.user.badges

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BadgeHeroBoundsTest {
    @Test fun offsetTransparentArtCentersWithoutStretching() {
        val opaque = 0xff000000.toInt()
        val bounds = BadgeHeroBounds.visible(100, 90) { y, row ->
            row.fill(0)
            if (y in 4..23) row.fill(opaque, 10, 50)
        }!!
        assertEquals(BadgeHeroBounds.Bounds(10, 4, 50, 24), bounds)
        val placement = BadgeHeroBounds.fit(bounds, 100, scalable = true)
        assertEquals(5f, placement.left, .01f)
        assertEquals(27.5f, placement.top, .01f)
        assertEquals(90f, placement.right - placement.left, .01f)
        assertEquals(45f, placement.bottom - placement.top, .01f)
    }

    @Test fun smallRasterRemainsNativeButMovesToCenter() {
        val p = BadgeHeroBounds.fit(BadgeHeroBounds.Bounds(2, 3, 26, 15), 100, scalable = false)
        assertEquals(BadgeHeroBounds.Placement(38f, 44f, 62f, 56f), p)
    }

    @Test fun noVisiblePixelsReturnsNoDrawableBounds() {
        assertNull(BadgeHeroBounds.visible(15, 16) { _, pixels -> pixels.fill(0x00ff00ff) })
    }
}
