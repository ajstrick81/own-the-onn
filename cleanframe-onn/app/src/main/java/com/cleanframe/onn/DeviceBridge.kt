package com.cleanframe.onn

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Android half of CleanFrame's platform seam.
 *
 * Upstream `app/device.js` exposes nine methods on `window.FrameDevice`, backed
 * by Tizen's `tizen.application` / `tizen.tvwindow` APIs. This class provides the
 * equivalent capabilities for Google TV, and `assets/platform/device.js` adapts
 * them back into the exact `FrameDevice` shape so `main.js` is untouched.
 *
 * Every method is invoked by WebView on a private binder thread, never the main
 * thread. Reads of PackageManager are thread-safe; anything that starts an
 * Activity is posted to the main looper, so results are reported by resolving
 * the Intent up front rather than by waiting on the launch itself.
 */
class DeviceBridge(
    private val context: Context,
    /** Called on the main thread with the aerial to play behind the page, or null. */
    private val onBackdrop: (String?) -> Unit = {}
) {

    private val main = Handler(Looper.getMainLooper())
    private val pm: PackageManager get() = context.packageManager

    /** Hidden from the grid: this launcher, and the stock launcher it replaces. */
    private val suppressed = setOf(
        BuildConfig.APPLICATION_ID,
        "com.google.android.apps.tv.launcherx",
        "com.google.android.tvlauncher",
        "com.google.android.tungsten.setupwraith"
    )

    /**
     * Upstream brand ids mapped to the packages that serve that brand on
     * Google TV. A brand can have several: regional builds and repackaged
     * variants are common on these boxes, so matching only the stock package
     * silently loses the brand glyph.
     */
    private val brandPackages = mapOf(
        "netflix" to listOf("com.netflix.ninja", "com.netflix.ninja.clone"),
        "youtube" to listOf("com.google.android.youtube.tv", "org.smarttube.stable"),
        "disneyplus" to listOf("com.disney.disneyplus"),
        "primevideo" to listOf("com.amazon.amazonvideo.livingroom"),
        "appletv" to listOf("com.apple.atve.androidtv.appletv"),
        "applemusic" to listOf("com.apple.android.music"),
        "spotify" to listOf("com.spotify.tv.android"),
        "stremio" to listOf("com.stremio.one"),
        "tubi" to listOf("com.tubitv"),
        "hbomax" to listOf("com.wbd.stream")
    )

    /** Reverse map, so a discovered package can be tagged with its brand icon. */
    private val packageBrands: Map<String, String> =
        brandPackages.entries.flatMap { (brand, pkgs) -> pkgs.map { it to brand } }.toMap()

    // ---------------------------------------------------------------- discovery

    /**
     * Installed, launchable apps as a JSON array of
     * `{ appId, name, brand, icon, rank }` -- the shape upstream's `apps()`
     * resolves with. Leanback entries rank ahead of phone-only ones, which is
     * the closest analogue to upstream's primary/streaming/other tiers.
     */
    @JavascriptInterface
    fun listApps(): String {
        val out = JSONArray()
        val seen = HashSet<String>()

        fun collect(category: String, baseRank: Int) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
            // Flags MUST stay 0. MATCH_DEFAULT_ONLY restricts results to
            // activities declaring CATEGORY_DEFAULT, and launcher entries
            // normally declare only MAIN + LAUNCHER/LEANBACK_LAUNCHER. On the
            // reference unit that flag returned 9 of 29 installed TV apps --
            // Netflix, Prime Video, Disney+, Paramount+, ESPN and Apple TV were
            // all silently dropped, with no error anywhere.
            for (info in pm.queryIntentActivities(intent, 0)) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg in suppressed || !seen.add(pkg)) continue
                val label = runCatching { info.loadLabel(pm).toString() }
                    .getOrNull()?.takeIf { it.isNotBlank() } ?: continue
                val brand = packageBrands[pkg] ?: ""
                out.put(
                    JSONObject()
                        .put("appId", pkg)
                        .put("name", label)
                        .put("brand", brand)
                        // Served by IconPathHandler rather than inlined as a
                        // data: URI, to keep the JS payload small on a slow box.
                        // Must stay ROOT-RELATIVE: main.js safeIcon() accepts
                        // only ^/[^/], file:/// or wgt-package:/// and silently
                        // drops an absolute https URL.
                        .put("icon", "/icon/$pkg.png")
                        .put("rank", if (brand.isNotEmpty()) baseRank else baseRank + 10)
                )
            }
        }

        collect(Intent.CATEGORY_LEANBACK_LAUNCHER, 0)
        collect(Intent.CATEGORY_LAUNCHER, 20)
        return out.toString()
    }

    // ------------------------------------------------------------------ launch

    /** Launch by package name. Returns an empty string on success, else a JSON error. */
    @JavascriptInterface
    fun launchPackage(packageName: String?): String {
        if (packageName.isNullOrBlank()) return error("This app has no launch target.")
        val intent = leanbackOrMainIntent(packageName)
            ?: return error(
                "That app is not installed on this device.",
                "CleanFrame found no launcher entry for $packageName."
            )
        return start(intent)
    }

    /**
     * Launch by upstream brand id, mapping Samsung brands to Google TV
     * packages. A brand may list several candidates, so the first one actually
     * installed wins.
     */
    @JavascriptInterface
    fun launchBrand(brand: String?): String {
        val candidates = brandPackages[brand] ?: return error("This app has no launch target.")
        val pkg = candidates.firstOrNull { leanbackOrMainIntent(it) != null }
            ?: return error(
                "That app is not installed on this device.",
                "Tried: " + candidates.joinToString(", ")
            )
        return launchPackage(pkg)
    }

    /** The system home screen this launcher replaces, as an explicit escape hatch. */
    @JavascriptInterface
    fun openSystemHome(): String {
        for (pkg in listOf("com.google.android.apps.tv.launcherx", "com.google.android.tvlauncher")) {
            val intent = leanbackOrMainIntent(pkg) ?: continue
            // Tell HomeGuardService this visit is deliberate, so it does not
            // pull CleanFrame straight back over the stock home screen.
            HomeGuard.stockHomeAllowed = true
            return start(intent)
        }
        return error(
            "The Google TV home screen is not available.",
            "Its launcher package may be disabled on this device."
        )
    }

    /** Android TV settings, in place of Samsung's `com.samsung.tv.coba.setting`. */
    @JavascriptInterface
    fun openSettings(): String {
        val candidates = listOf(
            Intent(Settings.ACTION_SETTINGS),
            Intent("com.android.tv.settings.ACTION_SETTINGS")
        )
        for (intent in candidates) {
            if (intent.resolveActivity(pm) != null) return start(intent)
        }
        return error("The TV settings screen could not be opened.")
    }

    /**
     * Nearest analogue to Samsung Art Mode: the Google TV screensaver settings.
     *
     * The Onn is a streamer with no Art Mode and no panel of its own, so this
     * deliberately opens the ambient/screensaver configuration rather than
     * pretending to enter a display mode that does not exist here.
     */
    @JavascriptInterface
    fun openAmbient(): String {
        val candidates = listOf(
            // Google TV's own Ambient mode screen. coffey has this and neither
            // of the AOSP actions below (checked 2026-11-11).
            Intent("com.google.android.tv.settings.ambient"),
            Intent("android.settings.DREAM_SETTINGS"),
            Intent(Settings.ACTION_DISPLAY_SETTINGS)
        )
        for (intent in candidates) {
            if (intent.resolveActivity(pm) != null) return start(intent)
        }
        return error(
            "This device has no ambient screen setting.",
            "The Onn streamer has no Art Mode equivalent."
        )
    }

    // ------------------------------------------------------------------ inputs

    /**
     * Always an empty list.
     *
     * Upstream switches the TV's HDMI inputs through `tizen.tvwindow`. The Onn
     * 4K Plus is an HDMI *source* with no inputs of its own, so there is nothing
     * to enumerate. device.js reads the empty list and hides the inputs row.
     */
    @JavascriptInterface
    fun listSources(): String = JSONArray().toString()

    // ---------------------------------------------------------- living photos

    /** Living photos in upstream's wallpaper shape; `[]` while off. Read once at page load. */
    @JavascriptInterface
    fun livingCatalog(): String = LivingPhotos.catalog(context)

    /** `{ enabled, busy, count, updated, error }` for the Settings row. */
    @JavascriptInterface
    fun livingStatus(): String = LivingPhotos.status(context)

    /**
     * The wallpaper now shown, from living.js. A Living aerial starts playing
     * behind the page; anything else stops it.
     */
    @JavascriptInterface
    fun setBackdrop(id: String?) {
        val url = LivingPhotos.videoUrl(context, id)
        main.post { onBackdrop(url) }
    }

    /** The owner's opt-in switch. On fetches a set now; off deletes it. */
    @JavascriptInterface
    fun setLiving(on: Boolean): String {
        LivingPhotos.setEnabled(context, on)
        return LivingPhotos.status(context)
    }

    // ----------------------------------------------------------------- helpers

    /** Prefer a leanback entry, fall back to the phone launcher entry. */
    private fun leanbackOrMainIntent(packageName: String): Intent? {
        runCatching { pm.getLeanbackLaunchIntentForPackage(packageName) }
            .getOrNull()?.let { return it }
        runCatching { pm.getLaunchIntentForPackage(packageName) }
            .getOrNull()?.let { return it }
        return null
    }

    /**
     * Post an Activity start to the main thread.
     *
     * Resolvability is checked synchronously so the caller gets a truthful
     * answer without the WebView thread blocking on the launch itself.
     */
    private fun start(intent: Intent): String {
        if (intent.resolveActivity(pm) == null) {
            return error("That screen is not available on this device.")
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        main.post {
            runCatching { context.startActivity(intent) }
                .onFailure { Log.w(TAG, "Launch failed for " + (intent.action ?: "component"), it) }
        }
        return ""
    }

    private fun error(message: String, detail: String? = null): String =
        JSONObject().put("message", message).apply {
            if (detail != null) put("detail", detail)
        }.toString()

    private companion object {
        const val TAG = "CleanFrameBridge"
    }
}
