package com.discord.widgets.chat.input.emoji

import com.discord.api.message.reaction.MessageReactionEmoji
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickReactionLabelTest {
    @Test fun unicodeIsShownAsAGlyphAndCustomAsAShortcode() {
        val unicode = "\uD83D\uDC40"
        assertEquals(unicode, QuickReactionPreference.labelForSelection("unicode:$unicode") { null })
        assertEquals(unicode, QuickReactionPreference.labelForPicked(MessageReactionEmoji(null, unicode, false)))
        assertEquals(":meow:", QuickReactionPreference.labelForSelection("custom:12") { if (it == 12L) "meow" else null })
        assertEquals(":meow:", QuickReactionPreference.labelForPicked(MessageReactionEmoji("12", "meow", true)))
        assertNull(QuickReactionPreference.labelForSelection("custom:99") { null })
        assertNull(QuickReactionPreference.labelForSelection("custom:invalid") { error("Unexpected lookup") })
    }
}
