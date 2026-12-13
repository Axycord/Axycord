package com.discord.widgets.share

import com.discord.api.channel.Channel
import com.discord.api.permission.Permission
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetIncomingShareTest {
    @Test
    fun sendRequiresARecipientAndContent() {
        assertFalse(WidgetIncomingShare.canSend(false, "hello", 0))
        assertFalse(WidgetIncomingShare.canSend(true, "  ", 0))
        assertTrue(WidgetIncomingShare.canSend(true, "hello", 0))
        assertTrue(WidgetIncomingShare.canSend(true, "", 1))
        assertTrue(WidgetIncomingShare.canSend(true, "", 0, forwarding = true))
    }

    @Test
    fun guildDestinationsWaitForPermissionsAndRequireAttachmentAccess() {
        val sendable = Permission.VIEW_CHANNEL or Permission.SEND_MESSAGES
        assertFalse(WidgetIncomingShare.canSendInChannel(1, Channel.GUILD_TEXT, null))
        assertFalse(WidgetIncomingShare.canSendInChannel(1, Channel.GUILD_TEXT, Permission.SEND_MESSAGES))
        assertTrue(WidgetIncomingShare.canSendInChannel(1, Channel.GUILD_TEXT, sendable))
        assertFalse(WidgetIncomingShare.canSendInChannel(1, Channel.GUILD_TEXT, sendable, hasAttachments = true))
        assertTrue(WidgetIncomingShare.canSendInChannel(1, Channel.GUILD_TEXT, sendable or Permission.ATTACH_FILES, hasAttachments = true))
        assertTrue(WidgetIncomingShare.canSendInChannel(0, Channel.DM, null, hasAttachments = true))
    }
}
