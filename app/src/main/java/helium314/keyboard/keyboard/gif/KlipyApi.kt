// SPDX-License-Identifier: GPL-3.0-only
// BoltBoard: minimal client for the KLIPY GIF API (https://docs.klipy.com).
// The API key is NOT part of this source: each user enters their own key in BoltBoard settings,
// and it is only stored in the app's private preferences on the device.
package helium314.keyboard.keyboard.gif

import android.content.Context
import androidx.core.content.edit
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID

data class GifItem(
    val slug: String,
    val title: String,
    val previewUrl: String,
    val previewWidth: Int,
    val previewHeight: Int,
    val sendUrl: String,
)

data class GifPage(val items: List<GifItem>, val hasNext: Boolean)

class KlipyException(message: String) : IOException(message)

object KlipyApi {
    private const val BASE = "https://api.klipy.com/api/v1/"
    const val PER_PAGE = 24
    private val KEY_REGEX = Regex("[A-Za-z0-9_-]+")

    fun apiKey(context: Context): String? =
        context.prefs().getString(Settings.PREF_KLIPY_API_KEY, null)?.trim()?.takeIf { it.matches(KEY_REGEX) }

    private fun customerId(context: Context): String {
        val prefs = context.prefs()
        prefs.getString(Settings.PREF_KLIPY_CUSTOMER_ID, null)?.let { return it }
        val id = UUID.randomUUID().toString()
        prefs.edit { putString(Settings.PREF_KLIPY_CUSTOMER_ID, id) }
        return id
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Blocking; call from a background thread. [query] blank = trending. */
    fun fetch(context: Context, query: String, page: Int): GifPage {
        val key = apiKey(context) ?: throw KlipyException("No API key")
        val q = query.trim()
        val endpoint = if (q.isEmpty()) "trending" else "search"
        val sb = StringBuilder(BASE).append(key).append("/gifs/").append(endpoint)
            .append("?page=").append(page)
            .append("&per_page=").append(PER_PAGE)
            .append("&customer_id=").append(enc(customerId(context)))
            .append("&locale=").append(enc(Locale.getDefault().language))
            .append("&format_filter=gif,webp")
        if (q.isNotEmpty()) sb.append("&q=").append(enc(q))
        val json = JSONObject(request(sb.toString(), null))
        if (!json.optBoolean("result", false)) throw KlipyException(errorMessage(json))
        val data = json.optJSONObject("data") ?: return GifPage(emptyList(), false)
        val arr = data.optJSONArray("data") ?: return GifPage(emptyList(), false)
        val items = ArrayList<GifItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("type") == "ad") continue
            val file = o.optJSONObject("file") ?: continue
            val preview = pick(file, listOf("sm", "xs", "md"), listOf("webp", "gif")) ?: continue
            val send = pick(file, listOf("md", "sm", "hd"), listOf("gif")) ?: continue
            items.add(GifItem(o.optString("slug"), o.optString("title"), preview.optString("url"),
                preview.optInt("width", 1), preview.optInt("height", 1), send.optString("url")))
        }
        return GifPage(items, data.optBoolean("has_next", false))
    }

    private fun pick(file: JSONObject, sizes: List<String>, formats: List<String>): JSONObject? {
        for (size in sizes) {
            val s = file.optJSONObject(size) ?: continue
            for (f in formats) {
                val x = s.optJSONObject(f) ?: continue
                if (x.optString("url").startsWith("https://")) return x
            }
        }
        return null
    }

    private fun errorMessage(json: JSONObject): String {
        json.optJSONObject("errors")?.let { e ->
            e.optJSONArray("message")?.let { if (it.length() > 0) return it.optString(0) }
            e.optString("message").takeIf { it.isNotBlank() }?.let { return it }
        }
        return json.optString("message").ifBlank { "Request failed" }
    }

    /** Tells KLIPY a GIF was shared (required by their terms, improves results). Best effort. */
    fun registerShare(context: Context, slug: String, query: String) {
        val key = apiKey(context) ?: return
        try {
            val body = JSONObject().put("customer_id", customerId(context)).put("q", query).toString()
            request("$BASE$key/gifs/share/${enc(slug)}", body)
        } catch (_: Exception) { }
    }

    fun download(url: String, target: File) {
        if (!url.startsWith("https://")) throw KlipyException("Bad URL")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 20000
        try {
            if (conn.responseCode !in 200..299) throw KlipyException("HTTP ${conn.responseCode}")
            target.parentFile?.mkdirs()
            val tmp = File(target.path + ".part")
            conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(target)) throw KlipyException("Could not save file")
        } finally {
            conn.disconnect()
        }
    }

    private fun request(url: String, postBody: String?): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 15000
        conn.setRequestProperty("Accept", "application/json")
        try {
            if (postBody != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(postBody.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val msg = try { errorMessage(JSONObject(text)) } catch (_: Exception) { "HTTP $code" }
                throw KlipyException(msg)
            }
            return text
        } finally {
            conn.disconnect()
        }
    }
}
