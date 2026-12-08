package app.iqamahub.widget

import android.content.Context
import app.iqamahub.alarms.Alarms
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The weather line on the widget with the cards: "47°F, clear · H 48° L 34°". The page hands over its own reading when the
 * app is open; between visits the widget fetches it every hour from Open-Meteo, the same free source as the page
 * (weather.js), in the page's units and with its words for each weather code.
 */
object Weather {
    /** A reading older than this is not shown: better no weather than old weather. */
    private const val STALE_MS = 3 * 3600_000L

    private fun store(ctx: Context) = ctx.createDeviceProtectedStorageContext().getSharedPreferences("widgets", Context.MODE_PRIVATE)

    fun line(ctx: Context): String? {
        val p = store(ctx)
        return p.getString("wx", null)?.takeIf { System.currentTimeMillis() - p.getLong("wxAt", 0) < STALE_MS }
    }

    private fun save(ctx: Context, line: String) = store(ctx).edit().putString("wx", line).putLong("wxAt", System.currentTimeMillis()).apply()

    /** The page's reading, from its hand-over: weather.now = {temp, unit, words, hi, lo}. */
    fun fromPage(ctx: Context, json: String) {
        try {
            val n = JSONObject(json).getJSONObject("weather").getJSONObject("now")
            save(ctx, WidgetPlan.weatherLine(n.getDouble("temp"), n.getString("unit"), n.optString("words"),
                n.optDouble("hi").takeIf { !it.isNaN() }, n.optDouble("lo").takeIf { !it.isNaN() }))
        } catch (e: Exception) {
            // no reading on the page yet: the hourly fetch fills it
        }
    }

    /** Fetches the weather for the page's place. Network: call off the main thread. Any failure keeps the last line. */
    fun fetch(ctx: Context) {
        try {
            val o = JSONObject(Alarms.plan(ctx) ?: return)
            val c = o.getJSONObject("carry")
            val w = o.getJSONObject("weather")
            val unit = w.optString("units", "F")
            val url = URL("https://api.open-meteo.com/v1/forecast?latitude=${c.getDouble("lat")}&longitude=${c.getDouble("lng")}" +
                "&timezone=auto&forecast_days=1&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min" +
                "&temperature_unit=${if (unit == "F") "fahrenheit" else "celsius"}")
            val http = (url.openConnection() as HttpURLConnection).apply { connectTimeout = 10_000; readTimeout = 10_000 }
            val j = try { JSONObject(http.inputStream.bufferedReader().use { it.readText() }) } finally { http.disconnect() }
            val now = j.getJSONObject("current")
            val day = j.optJSONObject("daily")
            val first = { k: String -> day?.optJSONArray(k)?.optDouble(0)?.takeIf { !it.isNaN() } }
            val words = w.optJSONObject("words")?.optString(now.optInt("weather_code", -1).toString()).orEmpty()
            save(ctx, WidgetPlan.weatherLine(now.getDouble("temperature_2m"), unit, words, first("temperature_2m_max"), first("temperature_2m_min")))
        } catch (e: Exception) {
            // offline, or an older page with no place or units: keep what was there
        }
    }
}
