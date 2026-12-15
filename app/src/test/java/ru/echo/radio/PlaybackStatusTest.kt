package ru.echo.radio

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackStatusTest {
    private fun resolve(state: Int, suppression: Int = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
        ready: Boolean = true, error: Boolean = false) = PlaybackStatus.resolve(
        isPlaying = false, playWhenReady = ready, state = state, suppression = suppression,
        hasError = error, configured = true)

    @Test fun endedStreamIsNotReportedAsSystemPause() {
        assertEquals(PlaybackStatus.RECONNECTING, resolve(Player.STATE_ENDED))
        assertEquals(PlaybackStatus.ENDED, resolve(Player.STATE_ENDED, ready = false))
    }

    @Test fun idleDuringStartMeansConnecting() {
        assertEquals(PlaybackStatus.CONNECTING, resolve(Player.STATE_IDLE))
    }

    @Test fun systemPauseRequiresActualSuppression() {
        assertEquals(PlaybackStatus.AUDIO_FOCUS, resolve(Player.STATE_READY,
            Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS))
        assertEquals(PlaybackStatus.WAITING, resolve(Player.STATE_READY))
    }

    @Test fun bufferingAndNetworkErrorsHaveTheirOwnStates() {
        assertEquals(PlaybackStatus.BUFFERING, resolve(Player.STATE_BUFFERING))
        assertEquals(PlaybackStatus.RECONNECTING, resolve(Player.STATE_IDLE, error = true))
        assertEquals(PlaybackStatus.ERROR, resolve(Player.STATE_IDLE, ready = false, error = true))
    }
}
