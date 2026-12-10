package com.cleanframe.onn

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Living photos: an opt-in, daily-refreshed set of wallpapers, weighted
 * towards nature, landscape and architecture.
 *
 *  - NASA Image and Video Library: Earth from orbit (mountains, glaciers,
 *    deserts, coasts). NASA imagery is generally not copyrighted.
 *  - Bing's photo of the day and Windows Spotlight: Microsoft's curated
 *    photographs of places, with place and photographer. Copyright their
 *    photographers; shown on the owner's TV as Microsoft serves them, never
 *    copied into this repository.
 *  - Apple's aerial videos: slow-motion landscapes and cityscapes, played
 *    behind the tiles by [AerialPlayer]. Only a still frame is rendered here,
 *    for the glass materials and the picker.
 *
 * The idea, and these sources, come from Aura (github.com/cookedzera/aura-tv,
 * MIT). No Aura code or images are copied; this is written for CleanFrame's
 * wallpaper format.
 *
 * OFF BY DEFAULT. Until the owner turns it on in Settings > Background, this
 * class makes no network request at all, and CleanFrame stays as offline as
 * the bundled build. Turning it off deletes the downloaded set.
 *
 * Upstream's wallpaper format needs seven JPEGs per wallpaper: the photo, a
 * thumbnail, a small blurred panel, and four "materials" (blur, frost, clear,
 * soft) that upstream pre-renders offline. Here they are rendered on the TV
 * from each download, and served by [LivingPathHandler] under the same paths
 * main.js already uses, so upstream's wallpaper code is reused unchanged.
 */
object LivingPhotos {

    const val ID_PREFIX = "living-"

    private const val TAG = "CleanFrameLiving"
    private const val PREFS = "living_photos"
    private const val KEY_ON = "enabled"
    private const val KEY_UPDATED = "updated"
    private const val KEY_ATTEMPT = "attempt"
    private const val KEY_ERROR = "error"
    /** Owner's "keep this set": no daily refresh until cleared (or the feature is switched off). */
    private const val KEY_HOLD = "hold"

    private const val REFRESH_MS = 24L * 60 * 60 * 1000
    private const val RETRY_MS = 30L * 60 * 1000
    const val USER_AGENT = "CleanFrame-onn (Android TV home screen)"
    private const val MAX_IMAGE_BYTES = 12 shl 20
    private const val MAX_JSON_BYTES = 4 shl 20

    /** How many of each kind one refresh aims for. Architecture is weighted up on purpose. */
    private const val NASA_EARTH = 2
    private const val BING = 7
    private const val SPOTLIGHT = 4
    private const val AERIALS = 6

    private val SUFFIXES = listOf(
        "", "-thumb", "-panel", "-study-soft", "-field-blur", "-field-clear", "-field-frost"
    )
    private val SERVED_NAME = Regex("""^living-\d{1,2}(-thumb|-panel|-study-soft|-field-blur|-field-clear|-field-frost)?\.jpg$""")

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var busy = false

    /** Set by HomeActivity: called on the main thread when the set appears, changes or goes. */
    @Volatile var onChanged: (() -> Unit)? = null

    // ------------------------------------------------------------------ state

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(c: Context): Boolean = prefs(c).getBoolean(KEY_ON, false)

    fun held(c: Context): Boolean = prefs(c).getBoolean(KEY_HOLD, false)

    /** Keep the current set as it is (true), or go back to a new set each day (false). */
    fun setHeld(c: Context, hold: Boolean) {
        prefs(c).edit().putBoolean(KEY_HOLD, hold).apply()
        Log.i(TAG, if (hold) "Holding the current set" else "Back to a new set daily")
        notifyChanged()
    }

    private fun root(c: Context) = File(c.filesDir, "living")
    private fun current(c: Context) = File(root(c), "current")

    /** The image behind a served name such as `living-3-field-blur.jpg`, or null. */
    fun file(c: Context, name: String): File? {
        if (!SERVED_NAME.matches(name) || !enabled(c)) return null
        return File(current(c), name).takeIf { it.isFile }
    }

    /** Catalog entries in upstream's wallpaper shape, or `[]` while off or empty. */
    fun catalog(c: Context): String {
        if (!enabled(c)) return "[]"
        val f = File(current(c), "catalog.json")
        return runCatching { f.readText() }.getOrNull() ?: "[]"
    }

    /** Every aerial in the current set. */
    private fun videoUrls(c: Context): List<String> {
        val list = runCatching { JSONArray(catalog(c)) }.getOrNull() ?: return emptyList()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it)?.optString("video")?.takeIf { v -> v.isNotEmpty() } }
    }

    /** The aerial video behind a Living wallpaper id, or null if it is a still photo (or unknown). */
    fun videoUrl(c: Context, id: String?): String? {
        if (id.isNullOrEmpty() || !id.startsWith(ID_PREFIX)) return null
        val list = runCatching { JSONArray(catalog(c)) }.getOrNull() ?: return null
        for (i in 0 until list.length()) {
            val e = list.optJSONObject(i) ?: continue
            if (e.optString("id") == id) return e.optString("video").takeIf { it.startsWith("https://sylvan.apple.com/") }
        }
        return null
    }

    fun status(c: Context): String {
        val p = prefs(c)
        val count = runCatching { JSONArray(catalog(c)).length() }.getOrDefault(0)
        return JSONObject()
            .put("enabled", enabled(c))
            .put("busy", busy)
            .put("held", held(c))
            .put("count", count)
            .put("updated", p.getLong(KEY_UPDATED, 0L))
            .put("error", p.getString(KEY_ERROR, "") ?: "")
            .put("aerials", AerialPlayer.progress(c, if (enabled(c)) videoUrls(c) else emptyList()))
            .toString()
    }

    fun setEnabled(c: Context, on: Boolean) {
        val app = c.applicationContext
        prefs(app).edit().putBoolean(KEY_ON, on).remove(KEY_ERROR).remove(KEY_ATTEMPT).remove(KEY_HOLD).apply()
        if (on) {
            refreshIfDue(app, force = true)
        } else {
            worker.execute {
                root(app).deleteRecursively()
                AerialPlayer.clearCache(app)
                prefs(app).edit().remove(KEY_UPDATED).apply()
                notifyChanged()
            }
        }
    }

    /**
     * Refresh in the background when the set is a day old, or empty. A failed
     * attempt waits half an hour before trying again, so a TV with no internet
     * isn't retrying on every visit to Home.
     */
    fun refreshIfDue(c: Context, force: Boolean = false) {
        val app = c.applicationContext
        if (!enabled(app) || busy) return
        // Finish saving today's aerials (resumes an interrupted download).
        AerialPlayer.download(app, videoUrls(app))
        val p = prefs(app)
        val now = System.currentTimeMillis()
        val empty = !File(current(app), "catalog.json").isFile
        // A held set is kept as it is; only an empty one is ever refetched.
        if (held(app) && !empty && !force) return
        val due = force || empty && now - p.getLong(KEY_ATTEMPT, 0L) > RETRY_MS ||
            now - p.getLong(KEY_UPDATED, 0L) > REFRESH_MS && now - p.getLong(KEY_ATTEMPT, 0L) > RETRY_MS
        if (!due) return
        busy = true
        p.edit().putLong(KEY_ATTEMPT, now).apply()
        notifyChanged()
        worker.execute {
            try {
                refresh(app)
            } catch (t: Throwable) {
                Log.w(TAG, "Refresh failed", t)
                prefs(app).edit().putString(KEY_ERROR, "Couldn’t reach the photo collections. Will try again later.").apply()
            } finally {
                busy = false
                notifyChanged()
                // Save the new set's aerials to the TV, one at a time.
                AerialPlayer.download(app, videoUrls(app))
            }
        }
    }

    /** For AerialPlayer's download progress. */
    fun changed() = notifyChanged()

    private fun notifyChanged() {
        main.post { onChanged?.invoke() }
    }

    /**
     * Owner tooling (debug builds, via HomeActivity): add these aerials, by
     * their URL in res/raw/aerials.json, to the current set as it stands, and
     * save them to the TV. Unknown URLs and ones already in the set are skipped.
     */
    fun addAerials(c: Context, urls: List<String>) {
        val app = c.applicationContext
        if (!enabled(app) || urls.isEmpty()) return
        worker.execute {
            try {
                val dir = current(app)
                val cat = File(dir, "catalog.json")
                val list = JSONArray(cat.readText())
                val have = (0 until list.length()).mapNotNull { list.optJSONObject(it)?.optString("video") }.toSet()
                var next = (0 until list.length()).maxOfOrNull {
                    list.optJSONObject(it)?.optString("id")?.removePrefix(ID_PREFIX)?.toIntOrNull() ?: 0
                }?.plus(1) ?: 1
                val known = aerialList(app).associateBy { it.optString("url") }
                var added = 0
                for (url in urls.distinct()) {
                    val v = known[url]
                    if (v == null || url in have) { Log.w(TAG, "Not adding $url (unknown or already in the set)"); continue }
                    if (next > 99) break
                    val pick = aerialPick(v)
                    val id = "$ID_PREFIX$next"
                    val metrics = runCatching { render(pick, id, dir) }
                        .onFailure { Log.w(TAG, "Couldn't add $url", it) }.getOrNull() ?: continue
                    list.put(entry(id, Rendered(pick, metrics)))
                    next++; added++
                }
                if (added > 0) {
                    val tmp = File(dir, "catalog.json.tmp")
                    tmp.writeText(list.toString())
                    if (!tmp.renameTo(cat)) throw IllegalStateException("Could not update the catalog")
                    Log.i(TAG, "Added $added aerial(s); set is now ${list.length()}")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Adding aerials failed", t)
            } finally {
                notifyChanged()
                AerialPlayer.download(app, videoUrls(app))
            }
        }
    }

    // ---------------------------------------------------------------- refresh

    private class Pick(
        val title: String,
        val credit: String,
        val source: String,
        val theme: String,
        val url: String,
        val place: String = "",
        /** Set for an aerial: [url] is then the video, and only a still frame is rendered. */
        val video: Boolean = false
    )

    private class Rendered(val pick: Pick, val metrics: Metrics)

    private fun refresh(c: Context) {
        val seen = HashSet<String>()
        val picks = ArrayList<Pick>()
        // Each source is independent: one being down still yields a set.
        runCatching { picks += nasa(seen, NASA_EARTH) }
            .onFailure { Log.w(TAG, "NASA failed", it) }
        runCatching { picks += bing(seen, BING) }
            .onFailure { Log.w(TAG, "Bing failed", it) }
        runCatching { picks += spotlight(seen, SPOTLIGHT) }
            .onFailure { Log.w(TAG, "Spotlight failed", it) }
        runCatching { picks += aerials(c, AERIALS) }
            .onFailure { Log.w(TAG, "Aerials failed", it) }

        val next = File(root(c), "next").apply { deleteRecursively(); mkdirs() }
        val done = ArrayList<Rendered>()
        for (pick in interleave(picks)) {
            val n = done.size + 1
            val metrics = runCatching { render(pick, "$ID_PREFIX$n", next) }
                .onFailure { Log.w(TAG, "Skipped ${pick.url}", it) }
                .getOrNull() ?: continue
            done += Rendered(pick, metrics)
        }
        if (done.isEmpty()) {
            next.deleteRecursively()
            prefs(c).edit().putString(KEY_ERROR, "Couldn’t fetch any photos. Will try again later.").apply()
            return
        }

        val entries = JSONArray()
        done.forEachIndexed { i, r -> entries.put(entry("$ID_PREFIX${i + 1}", r)) }
        File(next, "catalog.json").writeText(entries.toString())

        // Swap the finished set in whole, so the page never sees half of one.
        val cur = current(c)
        val old = File(root(c), "old").apply { deleteRecursively() }
        if (cur.exists() && !cur.renameTo(old)) cur.deleteRecursively()
        if (!next.renameTo(cur)) throw IllegalStateException("Could not install the new photo set")
        old.deleteRecursively()
        prefs(c).edit()
            .putLong(KEY_UPDATED, System.currentTimeMillis())
            .remove(KEY_ERROR)
            .apply()
        Log.i(TAG, "Installed ${done.size} living photos")
    }

    /** Alternate sources and themes so neighbouring wallpapers differ. */
    private fun interleave(picks: List<Pick>): List<Pick> {
        val groups = picks.groupBy { it.source + "|" + it.theme }.values.map { ArrayDeque(it) }
        val out = ArrayList<Pick>()
        while (groups.any { it.isNotEmpty() }) groups.forEach { g -> g.removeFirstOrNull()?.let(out::add) }
        return out
    }

    private fun entry(id: String, r: Rendered): JSONObject {
        val m = r.metrics
        return JSONObject()
            .put("id", id)
            .put("name", r.pick.title)
            .put("src", "assets/wallpapers/$id.jpg")
            .put("thumb", "assets/wallpapers/$id-thumb.jpg")
            .put("tone", m.tone)
            .put("ut", JSONObject().put("tr", m.topRight).put("br", m.bottom))
            .put("frostVeil", m.frostVeil)
            .put("listColumn", 0)
            .put("dockQuiet", false)
            .put("clockMist", false)
            .put("living", true)
            .put("theme", r.pick.theme)
            .put("source", r.pick.source)
            .put("credit", r.pick.credit)
            .put("place", r.pick.place)
            .apply { if (r.pick.video) put("video", r.pick.url) }
    }

    // ------------------------------------------------------------------- NASA

    /** Places that photograph well from orbit. */
    private val NASA_SEARCH = listOf(
        "Himalayas", "Patagonia", "Andes", "Alps", "Torres del Paine", "glacier",
        "Sahara", "Namib", "Grand Canyon", "Bahamas", "Iceland", "Rocky Mountains",
        "Great Barrier Reef", "Tibetan Plateau", "fjord", "Lake Baikal", "Atacama"
    )

    /** Real photographs of Earth: astronaut photography and Landsat natural colour. */
    private val NASA_PHOTO = Regex(
        """astronaut|International Space Station|Expedition \d|Landsat|Operational Land Imager|Earth observation""",
        RegexOption.IGNORE_CASE
    )
    private val NASA_EXCLUDE = Regex(
        """chart|\bmaps?\b|diagram|graph|team|crew members|meeting|portrait|artist|illustration|logo|briefing|damage|\btest|inspection|ceremony|visit|award|radar|\bmodel|lecture|poster|mosaic|simulat|false.colou?r|infrared|stereo|anaglyph|3-?D|jupiter|saturn|\bmars\b|moon|\bio\b|europa|titan|hubble|nebula|galaxy|sulfur|aerosol|cyclone|data|science|experiment|droplet""",
        RegexOption.IGNORE_CASE
    )

    /** Ground photos from NASA centres (KSC-2013-1587 and the like): people and hardware, not places. */
    private val NASA_GROUND = Regex("""^(KSC|JSC|GRC|AFRC|ARC|LRC|LaRC|MSFC|SSC|HQ|GSFC|JPL|S\d{2})[-_ ]""", RegexOption.IGNORE_CASE)

    private fun nasa(seen: MutableSet<String>, want: Int): List<Pick> {
        val out = ArrayList<Pick>()
        for (term in NASA_SEARCH.shuffled()) {
            if (out.size >= want) break
            val page = 1 + Random.nextInt(2)
            val url = "https://images-api.nasa.gov/search?media_type=image&page_size=100&page=$page&q=" + enc(term)
            val items = JSONObject(getText(url)).optJSONObject("collection")?.optJSONArray("items") ?: continue
            val candidates = (0 until items.length()).mapNotNull { items.optJSONObject(it) }.shuffled()
            for (item in candidates) {
                if (out.size >= want) break
                val meta = item.optJSONArray("data")?.optJSONObject(0) ?: continue
                val nasaId = meta.optString("nasa_id")
                val title = meta.optString("title").trim()
                val desc = meta.optString("description").take(600)
                if (nasaId.isEmpty() || "n:$nasaId" in seen) continue
                if (NASA_GROUND.containsMatchIn(title) || NASA_GROUND.containsMatchIn(nasaId)) continue
                if (NASA_EXCLUDE.containsMatchIn("$title $desc") || !NASA_PHOTO.containsMatchIn("$title $desc")) continue
                seen += "n:$nasaId"
                val e = enc(nasaId).replace("+", "%20")
                // A frame number such as "iss070e097638" makes a poor name.
                val name = if (Regex("""^[a-z]{2,4}\d{2,3}e\d+$""", RegexOption.IGNORE_CASE).matches(title) || title.isEmpty())
                    "$term from orbit" else shorten(title)
                out += Pick(
                    title = name,
                    credit = "NASA" + (meta.optString("center").takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    source = "NASA",
                    theme = "nature",
                    url = "https://images-assets.nasa.gov/image/$e/$e~large.jpg"
                )
                break // one per place, for variety
            }
            pause()
        }
        return out
    }

    // ------------------------------------------------- Bing and Spotlight

    /** Microsoft's sets lean to places; skip the days a photo is mainly an animal. */
    private val ANIMAL = Regex(
        """\b(bears?|penguins?|owls?|fox(es)?|birds?|deer|whales?|dolphins?|seals?|puffins?|kittens?|cats?|dogs?|puppies|elephants?|giraffes?|monkeys?|lions?|tigers?|wolf|wolves|butterfl\w+|frogs?|turtles?|squirrels?|otters?|leopards?|cheetahs?|zebras?|koalas?|pandas?|flamingos?|pelicans?|eagles?|hummingbirds?|bees?|insects?|sloths?|lemurs?|beavers?|moose|bison|reindeer|caribou|macaques?|gorillas?|orangutans?|jellyfish|octopus|sharks?|crabs?)\b""",
        RegexOption.IGNORE_CASE
    )

    private fun bing(seen: MutableSet<String>, want: Int): List<Pick> {
        val out = ArrayList<Pick>()
        // The archive reaches back 15 days in two pages (idx 0-7 and 7-14);
        // the second page is optional, so one failing still yields photos.
        val days = ArrayList<JSONObject>()
        for (idx in listOf(0, 7)) {
            val page = runCatching {
                JSONObject(getText("https://www.bing.com/HPImageArchive.aspx?format=js&idx=$idx&n=8&mkt=en-US"))
                    .optJSONArray("images")
            }.onFailure { if (idx == 0) throw it }.getOrNull() ?: continue
            for (i in 0 until page.length()) page.optJSONObject(i)?.let { o ->
                if (days.none { it.optString("urlbase") == o.optString("urlbase") }) days += o
            }
            if (idx == 0) pause()
        }
        for (o in days.shuffled()) {
            if (out.size >= want) break
            val base = o.optString("urlbase")
            val copyright = o.optString("copyright")
            if (!base.startsWith("/th?id=") || "b:$base" in seen) continue
            // "Fisherman's Bastion overlooking the Danube, Budapest, Hungary (© ZoltanGabor/Getty Images)"
            val place = copyright.substringBefore(" (©").trim()
            val who = copyright.substringAfter("(©", "").removeSuffix(")").trim()
            if (place.isEmpty() || ANIMAL.containsMatchIn(place)) continue
            seen += "b:$base"
            out += Pick(
                title = shorten(o.optString("title").ifBlank { place }),
                credit = (if (who.isEmpty()) "" else "Photo © $who · ") + "Bing",
                source = "Bing",
                theme = "place",
                url = "https://www.bing.com${base}_UHD.jpg",
                place = shorten(place, 90)
            )
        }
        return out
    }

    private fun spotlight(seen: MutableSet<String>, want: Int): List<Pick> {
        val out = ArrayList<Pick>()
        repeat(2) {
            if (out.size >= want) return out
            val items = JSONObject(getText(
                "https://fd.api.iris.microsoft.com/v4/api/selection?placement=88000820&bcnt=4&fmt=json&country=US&locale=en-US"
            )).optJSONObject("batchrsp")?.optJSONArray("items") ?: return out
            for (i in 0 until items.length()) {
                if (out.size >= want) break
                val ad = runCatching { JSONObject(items.optJSONObject(i)?.optString("item").orEmpty()).optJSONObject("ad") }
                    .getOrNull() ?: continue
                val url = ad.optJSONObject("landscapeImage")?.optString("asset").orEmpty()
                if (!url.startsWith("https://") || "s:$url" in seen) continue
                // "Tsumekizaki Lighthouse, Japan\r\n© d3_plus ... / Getty Images\r\nRight-click to learn more"
                val place = ad.optString("iconHoverText").lineSequence().firstOrNull()?.trim().orEmpty()
                val who = ad.optString("copyright").removePrefix("©").trim()
                if (place.isEmpty() || ANIMAL.containsMatchIn(place)) continue
                seen += "s:$url"
                out += Pick(
                    title = shorten(ad.optString("title").ifBlank { place }),
                    credit = (if (who.isEmpty()) "" else "Photo © $who · ") + "Windows Spotlight",
                    source = "Windows Spotlight",
                    theme = "place",
                    url = url,
                    place = shorten(place, 90)
                )
            }
            pause()
        }
        return out
    }

    // ------------------------------------------------------------ aerials

    /** Apple's landscape and cityscape aerials (res/raw/aerials.json). */
    private fun aerialList(c: Context): List<JSONObject> {
        val list = c.resources.openRawResource(R.raw.aerials).bufferedReader().use { JSONObject(it.readText()) }
            .optJSONArray("videos") ?: return emptyList()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .filter { it.optString("url").startsWith("https://sylvan.apple.com/") }
    }

    private fun aerialPick(v: JSONObject) = Pick(
        title = v.optString("label") + if (v.optString("time") == "night") " at night" else " from above",
        credit = "Aerial video · Apple",
        source = "Apple aerials",
        theme = if (v.optString("type") == "cityscape") "architecture" else "nature",
        url = v.optString("url"),
        video = true
    )

    /** [AERIALS] aerials, different places each, rotating day to day. */
    private fun aerials(c: Context, want: Int): List<Pick> {
        val out = ArrayList<Pick>()
        val places = HashSet<String>()
        for (v in aerialList(c).shuffled()) {
            if (out.size >= want) break
            if (!places.add(v.optString("label"))) continue
            out += aerialPick(v)
        }
        return out
    }

    /**
     * A still from an aerial without downloading it. Apple's .mov files keep
     * their index (moov) at the end, so fetch the first few megabytes and the
     * last two into a sparse file at their real offsets: about 10 MB of a
     * 250 MB clip is then a valid file for MediaMetadataRetriever.
     */
    private fun aerialStill(url: String, dir: File): Bitmap {
        val tmp = File(dir, "aerial.tmp")
        try {
            val head = getRange(url, 0, AERIAL_HEAD - 1)
            val total = head.second
            require(total > AERIAL_HEAD + AERIAL_TAIL) { "unexpected length $total" }
            val tail = getRange(url, total - AERIAL_TAIL, total - 1).first
            java.io.RandomAccessFile(tmp, "rw").use { f ->
                f.setLength(total)
                f.seek(0); f.write(head.first)
                f.seek(total - AERIAL_TAIL); f.write(tail)
            }
            val mmr = android.media.MediaMetadataRetriever()
            try {
                mmr.setDataSource(tmp.absolutePath)
                return mmr.getFrameAtTime(4_000_000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: throw IllegalArgumentException("no frame")
            } finally {
                runCatching { mmr.release() }
            }
        } finally {
            tmp.delete()
        }
    }

    private const val AERIAL_HEAD = 8L shl 20
    private const val AERIAL_TAIL = 2L shl 20

    // -------------------------------------------------------------- rendering

    private class Metrics(val tone: String, val topRight: String, val bottom: String, val frostVeil: Double)

    /**
     * Download one image and write its seven files. Throws if the image is
     * missing, too small or the wrong shape, so the caller simply skips it.
     */
    private fun render(pick: Pick, id: String, dir: File): Metrics {
        if (pick.video) return renderBitmap(aerialStill(pick.url, dir), id, dir)
        val bytes = getBytes(pick.url, MAX_IMAGE_BYTES)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        require(w >= 1200 && h > 0) { "too small: ${w}x$h" }
        val ratio = w / h.toFloat()
        require(ratio in 1.3f..2.2f) { "not landscape-framed: $ratio" }

        var sample = 1
        while (w / (sample * 2) >= 1920 && h / (sample * 2) >= 1080) sample *= 2
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }) ?: throw IllegalArgumentException("undecodable")

        return renderBitmap(src, id, dir)
    }

    /** Write the seven files for one wallpaper from its full-size picture, and measure its ink. */
    private fun renderBitmap(src: Bitmap, id: String, dir: File): Metrics {
        val photo = cover(src, 1920, 1080)
        if (photo !== src) src.recycle()
        try {
            save(photo, File(dir, "$id.jpg"), 88)
            save(photo, File(dir, "$id-field-clear.jpg"), 85)
            cover(photo, 512, 288).also { save(it, File(dir, "$id-thumb.jpg"), 85); it.recycle() }

            soften(photo, 240, 5, 1920, 1080, Color.TRANSPARENT).also {
                save(it, File(dir, "$id-field-blur.jpg"), 82); it.recycle()
            }
            soften(photo, 160, 5, 1920, 1080, Color.argb(56, 255, 255, 255)).also {
                save(it, File(dir, "$id-field-frost.jpg"), 82); it.recycle()
            }
            soften(photo, 240, 3, 1920, 1080, Color.argb(140, 22, 32, 42)).also {
                save(it, File(dir, "$id-study-soft.jpg"), 82); it.recycle()
            }
            soften(photo, 80, 3, 320, 180, Color.argb(90, 0, 0, 0)).also {
                save(it, File(dir, "$id-panel.jpg"), 80); it.recycle()
            }
            check(SUFFIXES.all { File(dir, "$id$it.jpg").length() > 0 }) { "incomplete set" }
            return measure(photo)
        } finally {
            photo.recycle()
        }
    }

    /** Centre-crop to the target's aspect ratio, then scale to it. */
    private fun cover(src: Bitmap, tw: Int, th: Int): Bitmap {
        val scale = max(tw / src.width.toFloat(), th / src.height.toFloat())
        val cw = min(src.width, Math.round(tw / scale))
        val ch = min(src.height, Math.round(th / scale))
        val x = (src.width - cw) / 2
        val y = (src.height - ch) / 2
        val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, Rect(x, y, x + cw, y + ch), Rect(0, 0, tw, th), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /**
     * A soft-focus copy: shrink, box-blur three times (close to a Gaussian),
     * scale back up with filtering, then lay a tint over it. Working small keeps
     * this to a few milliseconds even on the S905X5M.
     */
    private fun soften(src: Bitmap, smallW: Int, radius: Int, outW: Int, outH: Int, tint: Int): Bitmap {
        val smallH = max(1, smallW * src.height / src.width)
        val small = Bitmap.createScaledBitmap(src, smallW, smallH, true)
        val px = IntArray(smallW * smallH)
        small.getPixels(px, 0, smallW, 0, 0, smallW, smallH)
        if (small !== src) small.recycle()
        repeat(3) {
            boxBlur(px, smallW, smallH, radius, horizontal = true)
            boxBlur(px, smallW, smallH, radius, horizontal = false)
        }
        val blurred = Bitmap.createBitmap(px, smallW, smallH, Bitmap.Config.ARGB_8888)
        val out = Bitmap.createScaledBitmap(blurred, outW, outH, true).let {
            if (it.isMutable) it else it.copy(Bitmap.Config.ARGB_8888, true).also { m -> it.recycle() }
        }
        if (blurred !== out) blurred.recycle()
        if (Color.alpha(tint) > 0) Canvas(out).drawColor(tint)
        return out
    }

    private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val buf = IntArray(len)
        val span = 2 * r + 1
        for (line in 0 until lines) {
            fun at(i: Int): Int {
                val k = i.coerceIn(0, len - 1)
                return if (horizontal) px[line * w + k] else px[k * w + line]
            }
            var rs = 0; var gs = 0; var bs = 0
            for (i in -r..r) { val p = at(i); rs += p shr 16 and 255; gs += p shr 8 and 255; bs += p and 255 }
            for (i in 0 until len) {
                buf[i] = (0xFF shl 24) or ((rs / span) shl 16) or ((gs / span) shl 8) or (bs / span)
                val add = at(i + r + 1); val sub = at(i - r)
                rs += (add shr 16 and 255) - (sub shr 16 and 255)
                gs += (add shr 8 and 255) - (sub shr 8 and 255)
                bs += (add and 255) - (sub and 255)
            }
            for (i in 0 until len) if (horizontal) px[line * w + i] = buf[i] else px[i * w + line] = buf[i]
        }
    }

    /**
     * Pick upstream's ink settings from how bright the photo is where text
     * sits: the clock and controls (top right) and the dock (bottom third).
     * "dark" ink on bright areas, "mist" (light ink on a soft underlay) in
     * the middle, "light" ink on dark areas.
     */
    private fun measure(photo: Bitmap): Metrics {
        val s = Bitmap.createScaledBitmap(photo, 64, 36, true)
        fun lum(x0: Int, y0: Int, x1: Int, y1: Int): Double {
            var sum = 0.0; var n = 0
            for (y in y0 until y1) for (x in x0 until x1) {
                val p = s.getPixel(x, y)
                sum += 0.2126 * Color.red(p) + 0.7152 * Color.green(p) + 0.0722 * Color.blue(p); n++
            }
            return sum / n / 255.0
        }
        val all = lum(0, 0, 64, 36)
        val tr = lum(38, 0, 64, 10)
        val bottom = lum(0, 24, 64, 36)
        s.recycle()
        fun ink(l: Double) = when { l > 0.66 -> "dark"; l > 0.44 -> "mist"; else -> "light" }
        return Metrics(
            tone = if (all > 0.58) "dark" else "light",
            topRight = ink(tr),
            bottom = ink(bottom),
            frostVeil = when { all > 0.62 -> 0.36; all > 0.48 -> 0.20; else -> 0.12 }
        )
    }

    private fun save(b: Bitmap, f: File, quality: Int) {
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.JPEG, quality, it) }
    }

    // ------------------------------------------------------------------- HTTP

    /** Only these hosts are ever contacted, and only over HTTPS. */
    val ALLOWED_HOSTS = setOf(
        "images-api.nasa.gov",
        "images-assets.nasa.gov",
        "www.bing.com",
        "fd.api.iris.microsoft.com",
        "res.public.onecdn.static.microsoft",
        "sylvan.apple.com"
    )

    private fun getText(url: String): String = String(getBytes(url, MAX_JSON_BYTES), Charsets.UTF_8)

    private fun getBytes(url: String, limit: Int): ByteArray = fetch(url, limit, null).first

    /** Bytes [from]..[to] of a file, and the file's total length from Content-Range. */
    private fun getRange(url: String, from: Long, to: Long): Pair<ByteArray, Long> {
        val (bytes, total) = fetch(url, (to - from + 1).toInt() + 1, "bytes=$from-$to")
        require(bytes.size.toLong() == to - from + 1 && total > 0) { "short range" }
        return bytes to total
    }

    private fun fetch(url: String, limit: Int, range: String?): Pair<ByteArray, Long> {
        val u = URL(url)
        require(u.protocol == "https" && u.host in ALLOWED_HOSTS) { "host not allowed: ${u.host}" }
        val conn = u.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (range != null) conn.setRequestProperty("Range", range)
            val code = conn.responseCode
            if (code != (if (range != null) 206 else 200)) throw java.io.IOException("HTTP $code for ${u.host}")
            val total = conn.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: -1L
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > limit) throw java.io.IOException("response too large")
                }
                return out.toByteArray() to total
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun shorten(s: String, max: Int = 48): String {
        val clean = s.replace(Regex("""\s+"""), " ").trim()
        return if (clean.length <= max) clean else clean.take(max - 1).trimEnd(' ', ',', ';', ':') + "…"
    }

    /** Be gentle with the public APIs. */
    private fun pause() = Thread.sleep(300)
}
