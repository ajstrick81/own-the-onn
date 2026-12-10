package com.cleanframe.onn

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.util.Log
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Plays a Living photos aerial behind the tiles: muted, looping, full screen,
 * on a SurfaceView under the (transparent) WebView.
 *
 * Aerials are DOWNLOADED IN FULL to the TV before they play. Each day's
 * clips (2K HEVC, about 140-200 MB each) are fetched one at a time in the background
 * by [download]; an aerial whose file isn't complete yet keeps showing its
 * still frame, and starts playing by itself once it is. Playback then reads
 * only from local storage, so it never stalls on the network. Clips that
 * leave the day's set are deleted, so storage holds about one day's worth.
 *
 * The files live in the app's private storage (not the cache folder, which
 * Android may empty under pressure), and are deleted when Living photos is
 * switched off.
 */
@OptIn(UnstableApi::class)
class AerialPlayer(
    private val context: Context,
    private val surface: SurfaceView,
    private val onPlaying: (Boolean) -> Unit
) {
    private var player: ExoPlayer? = null
    /** What the page asked for. */
    private var requested: String? = null
    /** What is actually loaded in the player: [requested], once it is on disk. */
    private var url: String? = null
    private var resumed = false

    /**
     * Frames released in a row at a steady pace since the current clip was
     * loaded. Written on the playback thread; reset from the main thread.
     * On coffey the first frame after a seek is followed by a ~0.85 s stall
     * and a few uneven frames, so the page keeps the still photo up until
     * playback has settled (see [STEADY_FRAMES]) rather than at first frame.
     */
    @Volatile private var steady = 0
    @Volatile private var lastReleaseNs = 0L

    /** Where each aerial was left, so a rotation back to it carries on instead of restarting. */
    private val positions = HashMap<String, Long>()

    init {
        synchronized(players) { players += this }
    }

    /** Show this aerial, or none. Main thread only. */
    fun show(videoUrl: String?) {
        requested = videoUrl?.takeIf { allowed(it) }
        apply()
    }

    private fun apply() {
        val wanted = requested?.takeIf { isDownloaded(context, it) }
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
        steady = 0
        lastReleaseNs = 0L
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
        synchronized(players) { players -= this }
        player?.release()
        player = null
        url = null
    }

    private fun create(): ExoPlayer {
        // Local reads only: a file that is somehow incomplete fails and falls
        // back to the still frame, instead of quietly streaming.
        val local = CacheDataSource.Factory()
            .setCache(store(context))
            .setUpstreamDataSourceFactory(null)
        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(local))
            .build().apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                setVideoSurfaceView(surface)
                // Reveal only once frames arrive at an even pace, so the
                // start-up stall happens behind the still photo.
                setVideoFrameMetadataListener { _, releaseNs, _, _ ->
                    val even = lastReleaseNs != 0L && releaseNs - lastReleaseNs < STEADY_GAP_NS
                    lastReleaseNs = releaseNs
                    steady = if (even) steady + 1 else 0
                    if (steady == STEADY_FRAMES) main.post { if (url != null) onPlaying(true) }
                }
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        Log.w(TAG, "Aerial failed; keeping the still frame", error)
                        url = null
                        onPlaying(false)
                    }
                })
            }
    }

    companion object {
        private const val TAG = "CleanFrameAerial"
        private const val DIR = "aerials"
        /** Free space to leave on the TV after a clip is saved. */
        private const val KEEP_FREE = 1_000L shl 20
        /** Frames in a row, each within [STEADY_GAP_NS] of the last, before the video is shown. */
        private const val STEADY_FRAMES = 12
        private const val STEADY_GAP_NS = 45_000_000L

        private val main = Handler(Looper.getMainLooper())
        private val downloader = Executors.newSingleThreadExecutor()
        private val players = HashSet<AerialPlayer>()
        private val lock = Any()

        @Volatile private var shared: SimpleCache? = null
        @Volatile private var writer: CacheWriter? = null
        @Volatile private var cancelled = false

        // Progress, for the Settings row.
        @Volatile private var downloading: String? = null
        @Volatile private var percent = 0
        @Volatile private var problem = ""

        private fun allowed(u: String) = runCatching { Uri.parse(u) }.getOrNull()
            ?.let { it.scheme == "https" && it.host == "sylvan.apple.com" } == true

        /** One store per process: SimpleCache refuses a second instance on the same folder. */
        private fun store(c: Context): SimpleCache = shared ?: synchronized(lock) {
            shared ?: run {
                // Earlier builds kept a streaming cache in cacheDir; it is no longer used.
                File(c.applicationContext.cacheDir, DIR).deleteRecursively()
                SimpleCache(
                    File(c.applicationContext.filesDir, DIR),
                    NoOpCacheEvictor(), // nothing is evicted mid-day; download() prunes old clips
                    StandaloneDatabaseProvider(c.applicationContext)
                ).also { shared = it }
            }
        }

        fun isDownloaded(c: Context, url: String): Boolean {
            val cache = store(c)
            val length = ContentMetadata.getContentLength(cache.getContentMetadata(url))
            return length > 0 && cache.isCached(url, 0, length)
        }

        /**
         * Download each of today's aerials in full, one at a time, then delete
         * clips that are no longer in the set. Safe to call often: it does
         * nothing while a download is running or when everything is on disk.
         */
        fun download(c: Context, urls: List<String>) {
            val app = c.applicationContext
            val wanted = urls.filter { allowed(it) }.distinct()
            synchronized(lock) {
                if (downloading != null) return
                downloading = ""
            }
            downloader.execute {
                cancelled = false
                problem = ""
                val cache = store(app)
                try {
                    for (u in wanted) {
                        if (cancelled) break
                        if (isDownloaded(app, u)) continue
                        downloading = u
                        percent = 0
                        LivingPhotos.changed()
                        if (!save(app, cache, u)) break
                        Log.i(TAG, "Saved aerial $u")
                        main.post { synchronized(players) { players.toList() }.forEach { it.apply() } }
                    }
                    // Today's set is complete: drop yesterday's clips.
                    if (!cancelled && wanted.all { isDownloaded(app, it) }) {
                        cache.keys.toList().filter { it !in wanted }.forEach { runCatching { cache.removeResource(it) } }
                    }
                } finally {
                    downloading = null
                    LivingPhotos.changed()
                }
            }
        }

        /** Fetch one clip into the store. A stopped download resumes where it left off next time. */
        private fun save(app: Context, cache: SimpleCache, u: String): Boolean {
            val upstream = DefaultHttpDataSource.Factory()
                .setUserAgent(LivingPhotos.USER_AGENT)
                .setAllowCrossProtocolRedirects(false)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(30_000)
            val source = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstream)
                .createDataSource()
            var shown = -1
            val w = CacheWriter(source, DataSpec(Uri.parse(u)), null) { length, cached, _ ->
                if (length > 0) {
                    // Never fill the TV: stop if the rest wouldn't leave KEEP_FREE.
                    if (StatFs(app.filesDir.path).availableBytes - (length - cached) < KEEP_FREE) {
                        problem = "Not enough storage to save the aerials."
                        writer?.cancel()
                    }
                    percent = (cached * 100 / length).toInt()
                    if (percent / 10 != shown) { shown = percent / 10; LivingPhotos.changed() }
                }
            }
            writer = w
            return try {
                w.cache()
                true
            } catch (t: Throwable) {
                Log.w(TAG, "Aerial download stopped: $u", t)
                if (problem.startsWith("Not enough")) runCatching { cache.removeResource(u) }
                else if (!cancelled) problem = "Couldn’t save an aerial. Will try again later."
                false
            } finally {
                writer = null
            }
        }

        /** `{ total, ready, downloading, percent, error }` for today's aerials. */
        fun progress(c: Context, urls: List<String>): JSONObject {
            val ready = urls.count { runCatching { isDownloaded(c, it) }.getOrDefault(false) }
            return JSONObject()
                .put("total", urls.size)
                .put("ready", ready)
                .put("downloading", !downloading.isNullOrEmpty())
                .put("percent", percent)
                .put("error", problem)
        }

        /** Turning Living photos off stops any download and deletes every saved aerial. */
        fun clearCache(c: Context) {
            cancelled = true
            writer?.cancel()
            val app = c.applicationContext
            downloader.execute {
                synchronized(lock) {
                    val cache = shared
                    if (cache != null) cache.keys.toList().forEach { runCatching { cache.removeResource(it) } }
                    else File(app.filesDir, DIR).deleteRecursively()
                    File(app.cacheDir, DIR).deleteRecursively()
                }
                problem = ""
            }
        }
    }
}
