package com.cleanframe.onn

import android.content.Context
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader

/**
 * Serves Living photos at the paths upstream's main.js already builds for any
 * wallpaper id: `assets/wallpapers/<id>.jpg`, `-thumb.jpg`, `-panel.jpg` and
 * `assets/materials/<id>-*.jpg`.
 *
 * Registered on `/assets/web/assets/` ahead of the APK's AssetsPathHandler.
 * WebViewAssetLoader tries the next handler when one returns null, so every
 * name that isn't `living-*` falls through to the bundled assets untouched.
 */
class LivingPathHandler(private val context: Context) : WebViewAssetLoader.PathHandler {

    override fun handle(path: String): WebResourceResponse? {
        val folder = path.substringBeforeLast('/', "")
        if (folder != "wallpapers" && folder != "materials") return null
        val name = path.substringAfterLast('/')
        if (!name.startsWith(LivingPhotos.ID_PREFIX)) return null
        val file = LivingPhotos.file(context, name) ?: return null
        return WebResourceResponse("image/jpeg", null, file.inputStream()).apply {
            // Slots are reused when the set refreshes; never serve a stale one.
            responseHeaders = mapOf("Cache-Control" to "no-store")
        }
    }
}
