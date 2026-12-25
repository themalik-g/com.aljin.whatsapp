package com.aljin.whatsapp

import com.aljin.whatsapp.data.bridge.BotSettingsState
import com.aljin.whatsapp.data.bridge.BridgeConnectionState
import com.aljin.whatsapp.data.db.ChatEntity
import com.aljin.whatsapp.data.db.MessageEntity
import org.junit.Assert.*
import org.junit.Test

class BridgeModelsTest {

    @Test
    fun defaultsMatchLiteStealthSpec() {
        val settings = BotSettingsState()
        assertEquals(".", settings.prefix)
        assertTrue(settings.ghostOn)
        assertFalse(settings.alwaysOnline)
        assertFalse(settings.readReceipts)
        assertTrue(settings.androidUa)
        assertFalse(settings.autoJoinCommunity)
        assertFalse(settings.syncFullHistory)
    }

    @Test
    fun chatAndMessageEntitiesHoldGhostAndPeekFlags() {
        val chat = ChatEntity(jid = "923001234567@s.whatsapp.net", name = "Test", isGroup = false)
        assertFalse(chat.isGroup)

        val msg = MessageEntity(
            id = "MSG1",
            chatJid = chat.jid,
            senderJid = chat.jid,
            senderName = "Test",
            fromMe = false,
            timestamp = 1700000000000L,
            text = "original secret",
            isDeleted = true,
            isRecoveredByGhost = true,
            isViewOnce = true,
            isViewOnceRevealed = true
        )
        assertTrue(msg.isRecoveredByGhost)
        assertTrue(msg.isViewOnceRevealed)
        assertEquals("idle", BridgeConnectionState().connection)
    }
}
