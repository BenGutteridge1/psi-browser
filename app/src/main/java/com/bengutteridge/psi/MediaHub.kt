package com.bengutteridge.psi

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.MediaSession

/**
 * Bridges the page's media (GeckoView MediaSession) to Android's media session, so the
 * notification, lock screen and headset buttons control the video in the page.
 */
@UnstableApi
object MediaHub {
    private var app: Context? = null
    private var media: MediaSession? = null
    var activeSession: GeckoSession? = null
        private set
    var isPrivate = false
        private set
    var playing = false
        private set

    private var title: String? = null
    private var artist: String? = null
    /** Cover art for the lock screen, notification and OPPO's Fluid Cloud: the page's own, else a video frame. */
    @Volatile private var artwork: ByteArray? = null
    private var artworkFromPage = false

    private fun encode(bmp: android.graphics.Bitmap, then: (ByteArray) -> Unit) = Thread {
        val scaled = if (bmp.width > 512) android.graphics.Bitmap.createScaledBitmap(bmp, 512, (512f * bmp.height / bmp.width).toInt().coerceAtLeast(1), true) else bmp
        val out = java.io.ByteArrayOutputStream()
        scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 86, out)
        val bytes = out.toByteArray()
        android.os.Handler(android.os.Looper.getMainLooper()).post { then(bytes) }
    }.start()

    /** A frame of the playing video, used when the page gives no artwork. */
    fun offerFrame(bmp: android.graphics.Bitmap) {
        if (artworkFromPage || isPrivate) return
        encode(bmp) { if (!artworkFromPage) { artwork = it; player.refresh() } }
    }
    private var durationMs = 0L
    private var positionMs = 0L
    private var positionAt = 0L
    private var rate = 1f
    private var controller: ListenableFuture<MediaController>? = null

    val player: BridgePlayer by lazy { BridgePlayer() }

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** One delegate per GeckoSession; [private] hides metadata from the lock screen. */
    fun delegateFor(private: Boolean) = object : MediaSession.Delegate {
        override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
            Log.i(TAG, "media activated private=$private")
            activeSession = session; media = mediaSession; isPrivate = private
            ensureServiceConnected()
            player.refresh()
        }

        override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
            if (media !== mediaSession) return
            Log.i(TAG, "media deactivated")
            media = null; activeSession = null; playing = false; artwork = null; artworkFromPage = false
            abandonFocus()
            player.refresh()
        }

        override fun onMetadata(session: GeckoSession, mediaSession: MediaSession, meta: MediaSession.Metadata) {
            val changed = title != meta.title
            title = meta.title; artist = meta.artist ?: meta.album
            if (changed) { artwork = null; artworkFromPage = false }
            meta.artwork?.getBitmap(512)?.accept({ bmp ->
                if (bmp != null && title == meta.title) encode(bmp) { artwork = it; artworkFromPage = true; player.refresh() }
            }, { })
            player.refresh()
        }

        override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
            activeSession = session; media = mediaSession; isPrivate = private
            playing = true
            positionAt = SystemClock.elapsedRealtime()
            ensureServiceConnected(); requestFocus()
            Log.i(TAG, "media play")
            player.refresh()
        }

        override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
            if (media !== mediaSession) return
            positionMs = currentPosition(); playing = false
            Log.i(TAG, "media pause at $positionMs")
            player.refresh()
        }

        override fun onStop(session: GeckoSession, mediaSession: MediaSession) = onPause(session, mediaSession)

        override fun onPositionState(session: GeckoSession, mediaSession: MediaSession, state: MediaSession.PositionState) {
            if (media !== mediaSession) return
            durationMs = (state.duration * 1000).toLong().coerceAtLeast(0)
            positionMs = (state.position * 1000).toLong()
            positionAt = SystemClock.elapsedRealtime()
            rate = state.playbackRate.toFloat()
            player.refresh()
        }
    }

    fun currentPosition(): Long =
        if (!playing) positionMs else positionMs + ((SystemClock.elapsedRealtime() - positionAt) * rate).toLong()

    private fun ensureServiceConnected() {
        val ctx = app ?: return
        if (controller != null) return
        // Connecting a controller starts PsiMediaService; Media3 makes it a foreground
        // service as soon as the player reports playing. This happens while Psi is on screen.
        controller = MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PsiMediaService::class.java))).buildAsync()
    }

    // --- audio focus and headphones ---
    private var focusRequest: AudioFocusRequest? = null
    private var noisyRegistered = false
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            Log.i(TAG, "audio becoming noisy: pause")
            media?.pause()
        }
    }

    private fun requestFocus() {
        val ctx = app ?: return
        val am = ctx.getSystemService(AudioManager::class.java)
        val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setOnAudioFocusChangeListener { change ->
                val m = media ?: return@setOnAudioFocusChangeListener
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> m.notifySystemAudioFocusChange(MediaSession.SYSTEM_AUDIO_FOCUS_PERMANENT_LOSS)
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                        m.notifySystemAudioFocusChange(MediaSession.SYSTEM_AUDIO_FOCUS_TRANSIENT_LOSS)
                    AudioManager.AUDIOFOCUS_GAIN -> m.notifySystemAudioFocusChange(MediaSession.SYSTEM_AUDIO_FOCUS_GAIN)
                }
            }.build().also { focusRequest = it }
        am.requestAudioFocus(req)
        if (!noisyRegistered) {
            ctx.registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), Context.RECEIVER_NOT_EXPORTED)
            noisyRegistered = true
        }
    }

    private fun abandonFocus() {
        val ctx = app ?: return
        focusRequest?.let { ctx.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        if (noisyRegistered) { ctx.unregisterReceiver(noisy); noisyRegistered = false }
    }

    /** What Android's media controls see. Commands are forwarded to the page. */
    class BridgePlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        fun refresh() = invalidateState()

        override fun getState(): State {
            val hasMedia = media != null
            val commands = Player.Commands.Builder().addAll(
                Player.COMMAND_PLAY_PAUSE, Player.COMMAND_STOP,
                Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_METADATA, Player.COMMAND_GET_TIMELINE
            ).build()
            val builder = State.Builder()
                .setAvailableCommands(commands)
                .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
                .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
            if (!hasMedia) return builder.setPlaybackState(Player.STATE_IDLE).build()

            val meta = if (isPrivate) MediaMetadata.Builder().setTitle("Private tab").setArtist("Psi").build()
            else MediaMetadata.Builder().setTitle(title ?: "Playing in Psi").setArtist(artist)
                .apply { artwork?.let { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) } }.build()
            val item = MediaItemData.Builder("page-media")
                .setMediaItem(MediaItem.Builder().setMediaId("page-media").build())
                .setMediaMetadata(meta)
                .setDurationUs(if (durationMs > 0) durationMs * 1000 else androidx.media3.common.C.TIME_UNSET)
                .setIsSeekable(durationMs > 0)
                .build()
            return builder
                .setPlaybackState(Player.STATE_READY)
                .setPlaylist(listOf(item))
                .setContentPositionMs(
                    if (playing) PositionSupplier.getExtrapolating(currentPosition(), rate)
                    else PositionSupplier.getConstant(currentPosition())
                )
                .build()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            if (playWhenReady) media?.play() else media?.pause()
            return Futures.immediateVoidFuture()
        }

        override fun handleStop(): ListenableFuture<*> {
            media?.pause()
            return Futures.immediateVoidFuture()
        }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
            media?.seekTo(positionMs.coerceAtLeast(0) / 1000.0, false)
            return Futures.immediateVoidFuture()
        }
    }
}
