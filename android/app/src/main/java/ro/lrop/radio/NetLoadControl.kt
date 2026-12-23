package ro.lrop.radio

import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection

/**
 * Când pornește sunetul: pe Wi-Fi după 0,5 s în buffer (ca până acum, pornire rapidă); pe date mobile
 * (în mașină) după 2 s, iar după o întrerupere după 4 s – pornește puțin mai târziu, dar sughițurile
 * rețelei nu se mai aud. Unde scurte (uber://): 1 s pe Wi-Fi, 2 s după o întrerupere. Restul îl face DefaultLoadControl (delegat explicit: metodele implicite ale
 * interfeței Java nu trec prin „by” și ExoPlayer le-ar găsi neimplementate).
 */
@UnstableApi
class NetLoadControl(private val d: DefaultLoadControl) : LoadControl {
    override fun onPrepared(playerId: PlayerId) = d.onPrepared(playerId)
    override fun onTracksSelected(parameters: LoadControl.Parameters, trackGroups: TrackGroupArray, trackSelections: Array<out ExoTrackSelection?>) =
        d.onTracksSelected(parameters, trackGroups, trackSelections)
    override fun onStopped(playerId: PlayerId) = d.onStopped(playerId)
    override fun onReleased(playerId: PlayerId) = d.onReleased(playerId)
    override fun getAllocator() = d.allocator
    override fun getBackBufferDurationUs(playerId: PlayerId) = d.getBackBufferDurationUs(playerId)
    override fun retainBackBufferFromKeyframe(playerId: PlayerId) = d.retainBackBufferFromKeyframe(playerId)
    override fun shouldContinueLoading(parameters: LoadControl.Parameters) = d.shouldContinueLoading(parameters)
    override fun shouldContinuePreloading(timeline: Timeline, mediaPeriodId: MediaSource.MediaPeriodId, bufferedDurationUs: Long) =
        d.shouldContinuePreloading(timeline, mediaPeriodId, bufferedDurationUs)

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        if (!Net.metered()) {
            if (!isSw(parameters)) return d.shouldStartPlayback(parameters)
            return parameters.bufferedDurationUs >= (if (parameters.rebuffering) SW_REBUFFER_MS else SW_START_MS) * 1000
        }
        val needUs = (if (parameters.rebuffering) REBUFFER_SLOW_MS else START_SLOW_MS) * 1000
        return parameters.bufferedDurationUs >= needUs
    }

    private fun isSw(p: LoadControl.Parameters): Boolean = runCatching {
        val w = p.timeline.getPeriodByUid(p.mediaPeriodId.periodUid, Timeline.Period()).windowIndex
        p.timeline.getWindow(w, Timeline.Window()).mediaItem.localConfiguration?.uri?.scheme == "uber"
    }.getOrDefault(false)

    companion object {
        const val SW_START_MS = 1_000L
        const val SW_REBUFFER_MS = 2_000L
        const val START_SLOW_MS = 2_000L
        const val REBUFFER_SLOW_MS = 4_000L
    }
}
