package app.iqamahub.car

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File

/**
 * Recitations kept on the phone for the car, so they play with no signal: every surah the car plays, and those asked for
 * (Download for the car, or a download in the phone's Quran player). Android's DownloadManager fetches them, so a download
 * carries on with the app closed. A file counts once its download has finished; until then the car streams it.
 * The phone's Quran tab uses the same files (list, remove). When space runs short, surahs kept only because they were
 * played go, the longest unplayed first; those asked for stay.
 */
object CarFiles {
    private fun dir(ctx: Context) = File(ctx.getExternalFilesDir(null), "quran").apply { mkdirs() }
    private fun file(ctx: Context, id: String) = File(dir(ctx), id.replace(':', '_') + ".mp3")
    private fun pending(ctx: Context) = ctx.getSharedPreferences("carfiles", Context.MODE_PRIVATE) // track id → download id, while it runs
    private fun dm(ctx: Context) = ctx.getSystemService(DownloadManager::class.java)
    private fun pinPrefs(ctx: Context) = ctx.getSharedPreferences("carpins", Context.MODE_PRIVATE)
    private const val RESERVE = 300_000_000L // left free on the device

    private fun idOf(f: File) = f.name.removeSuffix(".mp3").replace('_', ':')

    /** Surahs asked for, never removed to make room. The first time, everything already there: it may have been asked for. */
    private fun pins(ctx: Context): Set<String> = pinPrefs(ctx).getStringSet("ids", null)
        ?: dir(ctx).listFiles().orEmpty().map { idOf(it) }.toSet().also { pinPrefs(ctx).edit().putStringSet("ids", it).apply() }

    private fun pin(ctx: Context, ids: Set<String>) = pinPrefs(ctx).edit().putStringSet("ids", ids).apply()

    /** Which of [files] (id to bytes, longest unplayed first) to remove to free [short] bytes, leaving [pinned]. */
    fun toEvict(files: List<Pair<String, Long>>, pinned: Set<String>, short: Long): List<String> {
        var left = short
        return files.filter { it.first !in pinned }.takeWhile { (_, bytes) -> (left > 0).also { left -= bytes } }.map { it.first }
    }

    private fun makeRoom(ctx: Context) {
        val short = RESERVE - dir(ctx).usableSpace
        if (short <= 0) return
        val old = dir(ctx).listFiles().orEmpty().filter { !pending(ctx).contains(idOf(it)) }.sortedBy { it.lastModified() }
        toEvict(old.map { idOf(it) to it.length() }, pins(ctx), short).forEach { file(ctx, it).delete() }
    }

    /** Everything kept or on its way, for the phone's Quran tab: {id: {bytes}} or, while downloading, {id: {got, total}}. */
    fun list(ctx: Context): JSONObject {
        val out = JSONObject()
        for (id in pending(ctx).all.keys.toList()) {
            if (local(ctx, id) != null) continue // finished, and now off the pending list
            val dl = pending(ctx).getLong(id, -1)
            if (dl < 0) continue // failed
            dm(ctx).query(DownloadManager.Query().setFilterById(dl))?.use { c ->
                if (c.moveToFirst()) out.put(id, JSONObject().put("got", c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)))
                    .put("total", c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))))
            }
        }
        val running = pending(ctx).all.keys
        dir(ctx).listFiles().orEmpty().filter { idOf(it) !in running && it.length() > 0 }.forEach { out.put(idOf(it), JSONObject().put("bytes", it.length())) }
        return out
    }

    fun remove(ctx: Context, ids: List<String>) {
        for (id in ids) {
            val dl = pending(ctx).getLong(id, -1)
            if (dl >= 0) try { dm(ctx).remove(dl) } catch (e: Exception) {}
            pending(ctx).edit().remove(id).apply()
            file(ctx, id).delete()
        }
        pin(ctx, pins(ctx) - ids.toSet())
    }

    /** Only recitation files from mp3quran.net are fetched: the page names them, and a page is not trusted with other addresses. */
    fun allowed(url: String) = Regex("^https://([a-z0-9-]+\\.)*mp3quran\\.net/[^\\s]+\\.mp3$").matches(url)

    /** The finished file for track [id] ("moshaf:surah"), or null. */
    fun local(ctx: Context, id: String): File? {
        val f = file(ctx, id)
        val p = pending(ctx)
        val dl = p.getLong(id, -1)
        if (dl >= 0) {
            val status = dm(ctx).query(DownloadManager.Query().setFilterById(dl))?.use { c -> if (c.moveToFirst()) c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) else DownloadManager.STATUS_FAILED }
            when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> p.edit().remove(id).apply()
                DownloadManager.STATUS_FAILED -> { p.edit().remove(id).apply(); f.delete(); return null }
                else -> return null // still downloading
            }
        }
        return f.takeIf { it.exists() && it.length() > 0 }
    }

    /** Fetches each of [tracks] not kept or on its way. [quiet]: a surah kept because it was played, with no download notification. */
    fun download(ctx: Context, tracks: List<Track>, quiet: Boolean = false): Int {
        var n = 0
        val pinned = pins(ctx) // read before anything new arrives
        if (quiet) makeRoom(ctx) else pin(ctx, pinned + tracks.filter { allowed(it.url) }.map { it.id })
        for (t in tracks) {
            if (!allowed(t.url) || local(ctx, t.id) != null || pending(ctx).contains(t.id)) continue
            val req = DownloadManager.Request(Uri.parse(t.url)).setDestinationUri(Uri.fromFile(file(ctx, t.id)))
                .setTitle(t.title).setDescription(t.sub)
                .setNotificationVisibility(if (quiet) DownloadManager.Request.VISIBILITY_HIDDEN else DownloadManager.Request.VISIBILITY_VISIBLE)
            try { pending(ctx).edit().putLong(t.id, dm(ctx).enqueue(req)).apply(); n++ } catch (e: Exception) {}
        }
        return n
    }

    /** How many finished files there are, and their size in bytes, for the phone's Quran › Downloads. */
    fun usage(ctx: Context): Pair<Int, Long> {
        val p = pending(ctx).all.keys
        val fs = dir(ctx).listFiles().orEmpty().filter { idOf(it) !in p }
        return fs.size to fs.sumOf { it.length() }
    }

    /** Removes every file kept for the car, and stops the downloads still running. */
    fun clear(ctx: Context) {
        val ids = pending(ctx).all.values.mapNotNull { it as? Long }.toLongArray()
        if (ids.isNotEmpty()) try { dm(ctx).remove(*ids) } catch (e: Exception) {}
        pending(ctx).edit().clear().apply()
        pin(ctx, emptySet())
        dir(ctx).listFiles()?.forEach { it.delete() }
    }
}
