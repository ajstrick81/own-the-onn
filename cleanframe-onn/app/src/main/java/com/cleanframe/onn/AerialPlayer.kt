package com.cleanframe.onn

import android.content.Context
import android.net.Uri
import android.util.Log
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.io.File

/**
 * Plays a Living photos aerial behind the tiles: muted, looping, full screen,
 * on a SurfaceView under the (transparent) WebView.
 *
 * The page asks for it through DeviceBridge.setBackdrop() whenever the shown
 * wallpaper changes, and is told when the first frame is up, so it can fade
 * its still frame out only once the video is really there.
 *
 * Video is cached on disk as it streams (LRU, [CACHE_BYTES]), so an 8-minute
 * clip that loops costs its download once; after that it plays from storage.
 * Plays only while Home is in the foreground.
 */
@OptIn(UnstableApi::class)
class AerialPlayer(
    private val context: Context,
    private val surface: SurfaceView,
    private val onPlaying: (Boolean) -> Unit
) {
    private var player: ExoPlayer? = null
    private var url: String? = null
    private var resumed = false

    /** Where each aerial was left, so a rotation back to it carries on instead of restarting. */
    private val positions = HashMap<String, Long>()

    /** Show this aerial, or none. Main thread only. */
    fun show(videoUrl: String?) {
        val wanted = videoUrl?.takeIf {
            runCatching { Uri.parse(it) }.getOrNull()?.let { u -> u.scheme == "https" && u.host == "sylvan.apple.com" } == true
        }
        if (wanted == url) return
        url?.let { old -> player?.let { p -> positions[old] = p.currentPosition } }
        url = wanted
        if (wanted == null) {
            player?.let { it.stop(); it.clearMediaItems() }
            onPlaying(false)
            return
        }
        val p = player ?: create().also { player = it }
        onPlaying(false)
        p.setMediaItem(MediaItem.fromUri(wanted), positions[wanted] ?: 0L)
        p.prepare()
        p.playWhenReady = resumed
    }

    fun onResume() {
        resumed = true
        player?.let { if (url != null) it.playWhenReady = true }
    }

    fun onPause() {
        resumed = false
        player?.playWhenReady = false
    }

    fun release() {
        player?.release()
        player = null
        url = null
    }

    private fun create(): ExoPlayer {
        val upstream = DefaultHttpDataSource.Factory()
            .setUserAgent(LivingPhotos.USER_AGENT)
            .setAllowCrossProtocolRedirects(false)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
        val cached = CacheDataSource.Factory()
            .setCache(cache(context))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(cached))
            .build().apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                setVideoSurfaceView(surface)
                addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() = onPlaying(true)
                    override fun onPlayerError(error: PlaybackException) {
                        Log.w(TAG, "Aerial failed; keeping the still frame", error)
                        // Forget the url so the next show() of it tries again.
                        url = null
                        onPlaying(false)
                    }
                })
            }
    }

    companion object {
        private const val TAG = "CleanFrameAerial"
        private const val CACHE_BYTES = 1_500L shl 20

        @Volatile private var shared: SimpleCache? = null

        /** One cache per process: SimpleCache refuses a second instance on the same folder. */
        private fun cache(c: Context): SimpleCache = shared ?: synchronized(this) {
            shared ?: SimpleCache(
                File(c.applicationContext.cacheDir, "aerials"),
                LeastRecentlyUsedCacheEvictor(CACHE_BYTES),
                StandaloneDatabaseProvider(c.applicationContext)
            ).also { shared = it }
        }

        /** Turning Living photos off removes the cached videos too. */
        fun clearCache(c: Context) {
            synchronized(this) {
                val cache = shared
                if (cache != null) cache.keys.toList().forEach { runCatching { cache.removeResource(it) } }
                else File(c.applicationContext.cacheDir, "aerials").deleteRecursively()
            }
        }
    }
}
