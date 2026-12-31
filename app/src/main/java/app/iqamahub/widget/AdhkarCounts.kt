package app.iqamahub.widget

import android.content.Context
import org.json.JSONObject

/**
 * The counts the widget shows and the dhikr it is on. The page keeps the real counts (counter.js) and sends them whenever they change
 * ([set]); a tap on the widget is kept here as well, as pending, until the page asks for it ([take]) and merges it. Both
 * are per count day, so a new day starts from nothing.
 */
object Counts {
    private fun prefs(ctx: Context) = ctx.createDeviceProtectedStorageContext().getSharedPreferences("adhkar", Context.MODE_PRIVATE)

    private fun read(ctx: Context, name: String, day: String): JSONObject {
        val p = prefs(ctx)
        if (p.getString("${name}_day", "") != day) return JSONObject()
        return try { JSONObject(p.getString(name, "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
    }

    private fun write(ctx: Context, name: String, day: String, c: JSONObject) = prefs(ctx).edit().putString(name, c.toString()).putString("${name}_day", day).apply()

    fun of(ctx: Context, day: String, key: String): Int = read(ctx, "c", day).optInt(key)

    /** One tap: one more, up to [n]. The count shown follows at once; the page gets it with [take]. */
    fun tap(ctx: Context, day: String, key: String, n: Int): Int {
        val c = read(ctx, "c", day)
        val now = c.optInt(key)
        if (day.isEmpty() || now >= n) return now
        c.put(key, now + 1)
        write(ctx, "c", day, c)
        write(ctx, "pend", day, read(ctx, "pend", day).put(key, now + 1))
        return now + 1
    }

    /** The page's counts, {"day":…,"c":{…}}: they replace ours (so "Again" in the tab shows here), except taps it has not taken yet. */
    fun set(ctx: Context, json: String) {
        val o = try { JSONObject(json) } catch (e: Exception) { return }
        val day = o.optString("day")
        val c = o.optJSONObject("c") ?: return
        if (day.isEmpty()) return
        val pend = read(ctx, "pend", day)
        for (k in pend.keys()) if (pend.optInt(k) > c.optInt(k)) c.put(k, pend.optInt(k))
        write(ctx, "c", day, c)
    }

    /** The taps since the page last asked, as {"day":…,"c":{…}}, or "" when there are none. */
    fun take(ctx: Context): String {
        val p = prefs(ctx)
        val day = p.getString("pend_day", "") ?: ""
        val pend = read(ctx, "pend", day)
        if (day.isEmpty() || pend.length() == 0) return ""
        p.edit().remove("pend").remove("pend_day").apply()
        return JSONObject().put("day", day).put("c", pend).toString()
    }

    /** Which dhikr of the set the widget is on, starting again at the first one for each set and day. */
    fun position(ctx: Context, ak: AkNow): Int {
        val p = prefs(ctx)
        val id = "${ak.day}/${ak.key}"
        if (p.getString("pos_id", "") != id) { p.edit().putString("pos_id", id).putInt("pos", 0).apply(); return 0 }
        return p.getInt("pos", 0).coerceIn(0, ak.items.size - 1)
    }

    fun move(ctx: Context, ak: AkNow, by: Int) {
        val n = ak.items.size
        prefs(ctx).edit().putInt("pos", (position(ctx, ak) + by + n) % n).apply()
    }
}
