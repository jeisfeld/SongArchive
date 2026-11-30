package de.jeisfeld.songarchive.audio

import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AudioNotificationCommandsTest {
    @Test
    fun activeNotificationKeepsNavigationEvenWhenThePlayerHasOnlyOneItem() {
        val singleItemCommands = Player.Commands.Builder()
            .add(Player.COMMAND_PLAY_PAUSE)
            .add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            .build()

        val notificationCommands = singleItemCommands.withNotificationNavigation(hasRecording = true)

        assertTrue(notificationCommands.contains(Player.COMMAND_SEEK_TO_PREVIOUS))
        assertTrue(notificationCommands.contains(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))
        assertTrue(notificationCommands.contains(Player.COMMAND_SEEK_TO_NEXT))
        assertTrue(notificationCommands.contains(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        assertTrue(notificationCommands.contains(Player.COMMAND_PLAY_PAUSE))
        assertTrue(notificationCommands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
        assertEquals(singleItemCommands, notificationCommands.withNotificationNavigation(hasRecording = false))
    }
}
