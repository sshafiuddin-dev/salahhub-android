package app.iqamahub.car

import org.json.JSONArray
import org.json.JSONObject

/** One recitation set by one reciter (a riwayah and a style): where its files are and which surahs it has. */
data class Moshaf(val id: Int, val reciterId: Int, val reciter: String, val style: String, val rewaya: Int, val server: String, val surahs: List<Int>)
data class Reciter(val id: Int, val name: String, val letter: String, val moshaf: List<Int>)
data class Catalog(val surahs: Map<Int, String>, val reciters: List<Reciter>, val moshaf: Map<Int, Moshaf>, val hafs: Int?)

/** A playlist: tracks ("moshaf:surah"), or surahs whose reciter is picked when it plays (kind "surahs"). */
data class Playlist(val id: String, val name: String, val tracks: List<String>, val surahs: List<Int>?, val riwaya: Int?)
/** What the page hands over (quran.js toApp): favourite reciters and recitations, playlists, the chosen riwayah ("all", an id, or "hafs"). */
data class Library(val favR: List<Int>, val favT: List<String>, val lists: List<Playlist>, val riwaya: String, val shuffle: Boolean = false, val rate: Float = 1f)

/** A row in the car: a folder (browsable) or something to play. */
data class Node(val id: String, val title: String, val sub: String, val playable: Boolean)
/** A track to play: its id, address, and the two lines the car shows. */
data class Track(val id: String, val url: String, val title: String, val sub: String)

/**
 * The Quran in the car, with no Android in it so it can be tested: mp3quran's lists read as the web app reads them
 * (buildCatalog in quran-logic.js), the car's folders, and the queue for whatever is played.
 *
 * Folder and item ids: "fav", "fav/r:<reciter>", "lists", "list:<id>", "rec", "rec/<letter>", "r:<reciter>", "m:<moshaf>";
 * playable ids end in "t:<moshaf>:<surah>" (that track) or, in a surah playlist, "s:<surah>" (a reciter picked then).
 */
object CarQuran {
    fun catalog(suwar: String, reciters: String, riwayat: String): Catalog {
        val surahs = sortedMapOf<Int, String>()
        val s = JSONObject(suwar).optJSONArray("suwar") ?: JSONArray()
        for (i in 0 until s.length()) s.getJSONObject(i).let { x -> x.optInt("id").takeIf { it in 1..114 }?.let { surahs[it] = x.optString("name").trim().ifEmpty { "Surah $it" } } }
        val moshaf = linkedMapOf<Int, Moshaf>()
        val list = ArrayList<Reciter>()
        val r = JSONObject(reciters).optJSONArray("reciters") ?: JSONArray()
        for (i in 0 until r.length()) {
            val rc = r.getJSONObject(i)
            val name = rc.optString("name").trim()
            val ids = ArrayList<Int>()
            val ms = rc.optJSONArray("moshaf") ?: JSONArray()
            for (j in 0 until ms.length()) {
                val m = ms.getJSONObject(j)
                val nums = m.optString("surah_list").split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..114 }.distinct().sorted()
                val server = m.optString("server")
                if (server.isEmpty() || nums.isEmpty() || !m.has("id")) continue
                val parts = m.optString("name").split(" - ")
                val style = (listOf(parts[0].replace(Regex("^Rewayat\\s+", RegexOption.IGNORE_CASE), "").trim()) + parts.drop(1).map { it.trim() }).filter { it.isNotEmpty() }.joinToString(" · ")
                val id = m.getInt("id")
                moshaf[id] = Moshaf(id, rc.optInt("id"), name, style, m.optInt("rewaya_id"), server.replace(Regex("^http:"), "https:").trimEnd('/') + "/", nums)
                ids += id
            }
            if (ids.isNotEmpty()) list += Reciter(rc.optInt("id"), name, (rc.optString("letter").trim().ifEmpty { name }.firstOrNull() ?: '#').uppercaseChar().toString(), ids)
        }
        val w = JSONObject(riwayat).optJSONArray("riwayat") ?: JSONArray()
        val hafs = (0 until w.length()).map { w.getJSONObject(it) }
            .firstOrNull { val n = it.optString("name"); Regex("^(Rewayat\\s+)?hafs\\b", RegexOption.IGNORE_CASE).containsMatchIn(n) && Regex("assem|asim", RegexOption.IGNORE_CASE).containsMatchIn(n) }?.optInt("id")
        return Catalog(surahs, list.sortedBy { it.name }, moshaf, hafs)
    }

    fun library(json: String?): Library = try {
        val o = JSONObject(json ?: "")
        val ints = { a: JSONArray? -> (0 until (a?.length() ?: 0)).mapNotNull { a!!.opt(it) as? Int } }
        val strs = { a: JSONArray? -> (0 until (a?.length() ?: 0)).mapNotNull { (a!!.opt(it) as? String)?.takeIf { s -> TRACK.matches(s) } } }
        val lists = o.optJSONArray("lists")
        Library(ints(o.optJSONArray("favR")), strs(o.optJSONArray("favT")), (0 until (lists?.length() ?: 0)).map { lists!!.getJSONObject(it) }.map { l ->
            val surahs = if (l.optString("kind") == "surahs") ints(l.optJSONArray("surahs")).filter { it in 1..114 } else null
            Playlist(l.optString("id"), l.optString("name"), strs(l.optJSONArray("tracks")), surahs, (l.opt("riwaya") as? Int))
        }, o.opt("riwaya")?.toString() ?: "hafs", o.optBoolean("shuffle"), speed(o.optDouble("rate", 1.0)))
    } catch (e: Exception) {
        Library(emptyList(), emptyList(), emptyList(), "hafs")
    }

    val TRACK = Regex("^\\d+:\\d{1,3}$")

    fun speed(r: Double): Float = if (r.isFinite()) r.coerceIn(0.5, 2.0).toFloat() else 1f

    /** The phone player's queue ({queue: [{id, url, title, sub}], at}), mp3quran recitations only; null if nothing usable. */
    fun phoneQueue(o: JSONObject): Pair<List<Track>, Int>? {
        val a = o.optJSONArray("queue") ?: return null
        val all = (0 until minOf(a.length(), 400)).map { i ->
            a.optJSONObject(i)?.let { t -> Track(t.optString("id"), t.optString("url"), t.optString("title").take(120), t.optString("sub").take(120)) }
                ?.takeIf { TRACK.matches(it.id) && CarFiles.allowed(it.url) }
        }
        val asked = all.getOrNull(o.optInt("at")) ?: return null // never start on a different surah from the one asked for
        val q = all.filterNotNull()
        return q to q.indexOf(asked)
    }

    /** Shuffle, as the phone's player: the picked track first, the others in a new order. */
    fun shuffled(q: List<Track>, at: Int): Pair<List<Track>, Int> =
        if (at !in q.indices) q to at else (listOf(q[at]) + q.filterIndexed { i, _ -> i != at }.shuffled()) to 0

    /** With no connection: the first of the list from [from], stepping by [dir], that [has] a file; null if none. */
    fun nextKept(size: Int, from: Int, dir: Int, wrap: Boolean, has: (Int) -> Boolean): Int? =
        (0 until size).map { from + it * dir }.map { if (wrap) Math.floorMod(it, size) else it }.firstOrNull { it in 0 until size && has(it) }

    /** How long to wait before trying a dropped recitation again (ms); null after the last try. */
    fun retryWait(attempt: Int): Long? = longArrayOf(3_000, 8_000, 20_000, 40_000).getOrNull(attempt)

    /**
     * Where to carry on from: the car's own last place ([car], from CarService.keep), or the phone's Quran player's
     * (its `last` in the page's library, [library]) when that is newer, in the car's form. Places kept before "when" count as oldest.
     */
    fun newerLast(car: JSONObject?, library: String?): JSONObject? {
        val p = try { JSONObject(library ?: "").optJSONObject("last") } catch (e: Exception) { null } ?: return car
        val id = p.optString("id").takeIf { TRACK.matches(it) } ?: return car
        if (p.optLong("w") <= (car?.optLong("when") ?: -1L)) return car
        val ids = (0 until (p.optJSONArray("queue")?.length() ?: 0)).mapNotNull { p.optJSONArray("queue")!!.optString(it).takeIf { s -> TRACK.matches(s) } }
            .ifEmpty { listOf(id) }.let { if (id in it) it else listOf(id) }
        return JSONObject().put("ids", JSONArray(ids)).put("at", ids.indexOf(id)).put("pos", (p.optDouble("t", 0.0) * 1000).toLong())
            .put("dur", (p.optDouble("d", 0.0) * 1000).toLong()).put("title", p.optString("title")).put("sub", p.optString("sub"))
            .put("when", p.optLong("w")).put("phone", true)
    }

    /** The riwayah to list reciters under: the one chosen on the page ("hafs" until the page knew Hafs's id), or all. */
    private fun riwaya(c: Catalog, lib: Library): Int? = when (lib.riwaya) {
        "all" -> null
        "hafs" -> c.hafs
        else -> lib.riwaya.toIntOrNull()
    }

    fun track(c: Catalog, id: String): Track? {
        val (m, s) = id.split(':').map { it.toIntOrNull() ?: return null }
        val ms = c.moshaf[m] ?: return null
        if (s !in ms.surahs) return null
        return Track(id, ms.server + s.toString().padStart(3, '0') + ".mp3", "$s. ${c.surahs[s] ?: "Surah $s"}", "${ms.reciter} · ${ms.style}")
    }

    /**
     * The same surah by the next reciter (Android Auto's Next reciter button), in the same riwayah, A to Z, and round again.
     * Only favourite reciters while any of them has it; everyone only when none does. Null when no one else has it.
     */
    fun nextReciter(c: Catalog, lib: Library, id: String): Track? {
        val (m, s) = id.split(':').map { it.toIntOrNull() ?: return null }
        val cur = c.moshaf[m] ?: return null
        val has = c.reciters.mapNotNull { r -> r.moshaf.mapNotNull { c.moshaf[it] }.firstOrNull { s in it.surahs && it.rewaya == cur.rewaya } }
        val pool = has.filter { it.reciterId in lib.favR }.ifEmpty { has }
        if (pool.isEmpty()) return null
        val next = pool[(pool.indexOfFirst { it.reciterId == cur.reciterId } + 1) % pool.size] // not in the pool (not a favourite): the first
        return if (next.reciterId == cur.reciterId) null else track(c, "${next.id}:$s")
    }

    // ---- Asking by voice: "Hey Google, play Surah Al-Mulk by Alafasi on IqamaHub" (CarService.onPlayFromSearch) ----
    sealed class Voice {
        data class Surah(val n: Int, val reciter: Int?) : Voice()
        object Continue : Voice()
        object Prayer : Voice()
        object Unknown : Voice()
    }

    private val ARTICLES = setOf("al", "an", "at", "as", "ar", "ad", "az", "ash", "adh", "ath", "aal", "el", "ul")
    private val FILLER = setOf("play", "surah", "surat", "sura", "soorah", "the", "quran", "chapter", "on", "iqamahub", "iqama", "hub", "please", "recitation", "of")
    private fun words(t: String) = t.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
    /** A name as speech recognition might spell it: no article, letters only, doubled letters once ("Ya-Seen", "yasin" → "yasin", "yasen"). */
    private fun key(ws: List<String>) = (if (ws.size > 1 && ws[0] in ARTICLES) ws.drop(1) else ws).joinToString("").replace(Regex("(.)\\1+"), "$1")
    private fun distance(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]; d[0] = i
            for (j in 1..b.length) { val t = d[j]; d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1); prev = t }
        }
        return d[b.length]
    }

    /** What a spoken request asks for. Nothing said ("play IqamaHub"): carry on. A surah by name or number, maybe "by" a reciter. */
    fun voice(c: Catalog?, query: String?): Voice {
        val all = words(query ?: "")
        if (all.isEmpty() || all.any { it in setOf("continue", "resume") } || "carry on" in all.joinToString(" ")) return Voice.Continue
        val by = all.indexOf("by")
        val ask = (if (by >= 0) all.take(by) else all).filter { it !in FILLER }
        val who = if (by >= 0) all.drop(by + 1).filter { it !in FILLER } else emptyList()
        val surah = ask.singleOrNull()?.toIntOrNull()?.takeIf { it in 1..114 } ?: c?.let { cat ->
            val k = key(ask).takeIf { it.length >= 3 } ?: return@let null
            cat.surahs.entries.map { (n, name) -> n to distance(k, key(words(name))) }.minByOrNull { it.second }
                ?.takeIf { it.second <= maxOf(1, k.length / 4) }?.first // a few letters off for a long name, one for a short
        }
        if (surah == null) return if (ask.any { it in setOf("prayer", "prayers", "salah", "salat", "adhan", "azan", "athan", "iqamah", "times", "next") }) Voice.Prayer else Voice.Unknown
        val reciter = if (who.isEmpty() || c == null) null else c.reciters.map { r ->
            val name = words(r.name).map { it.replace(Regex("(.)\\1+"), "$1") }
            r.id to who.count { w -> val x = w.replace(Regex("(.)\\1+"), "$1"); name.any { distance(x, it) <= (if (x.length > 4) 1 else 0) } }
        }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
        return Voice.Surah(surah, reciter)
    }

    /**
     * What plays for a spoken surah: the reciter asked for, else a favourite reciter who has it, else any in the chosen
     * riwayah (A to Z); their surahs from it on, as tapping it in their folder would.
     */
    fun surahQueue(c: Catalog, lib: Library, n: Int, reciter: Int?): Pair<List<Track>, Int> {
        val rw = riwaya(c, lib)
        val has = c.reciters.flatMap { r -> r.moshaf.mapNotNull { c.moshaf[it] } }.filter { n in it.surahs }
        val inRw = has.filter { rw == null || it.rewaya == rw }
        val ms = (if (reciter != null) has.filter { it.reciterId == reciter }.let { m -> m.filter { it in inRw }.ifEmpty { m } } else emptyList())
            .ifEmpty { inRw.filter { it.reciterId in lib.favR } }.ifEmpty { inRw }.ifEmpty { has }.firstOrNull() ?: return emptyList<Track>() to 0
        val tracks = ms.surahs.sorted().mapNotNull { track(c, "${ms.id}:$it") }
        return tracks to tracks.indexOfFirst { it.id == "${ms.id}:$n" }.coerceAtLeast(0)
    }

    /**
     * The car's search: the best-matching surah (played by a favourite reciter, id "q:<surah>"), recitations of it with
     * favourite reciters first, then reciters whose name matches. Rows are ordinary folder ids, so they play as anywhere else.
     */
    fun search(c: Catalog, lib: Library, query: String): List<Node> {
        val ws = words(query).filter { it !in FILLER }
        if (ws.isEmpty()) return emptyList()
        val out = ArrayList<Node>()
        (voice(c, query) as? Voice.Surah)?.let { v ->
            val name = "${v.n}. ${c.surahs[v.n] ?: "Surah ${v.n}"}"
            out += Node("q:${v.n}", name, "Plays by your favorite reciter", true)
            val rw = riwaya(c, lib)
            c.reciters.sortedBy { if (it.id in lib.favR) 0 else 1 }.flatMap { r -> r.moshaf.mapNotNull { c.moshaf[it] } }
                .filter { v.n in it.surahs && (rw == null || it.rewaya == rw) && (v.reciter == null || it.reciterId == v.reciter) }.take(6)
                .forEach { m -> track(c, "${m.id}:${v.n}")?.let { t -> out += Node("m:${m.id}/t:${t.id}", t.title, t.sub, true) } }
        }
        val names = ws.map { it.replace(Regex("(.)\\1+"), "$1") }.filter { it.length >= 3 }
        c.reciters.filter { r -> val rn = words(r.name).map { it.replace(Regex("(.)\\1+"), "$1") }; names.any { q -> rn.any { it.startsWith(q) || (q.length > 4 && distance(q, it) <= 1) } } }
            .take(6).forEach { out += Node("r:${it.id}", it.name, "Reciter", false) }
        return out
    }

    // ---- For the car's rows and buttons (CarService) ----
    private val MADANI = setOf(2, 3, 4, 5, 8, 9, 13, 22, 24, 33, 47, 48, 49, 55, 57, 58, 59, 60, 61, 62, 63, 64, 65, 66, 76, 98, 99, 110)
    /** As the web player (quran-art.js): the Kaaba painting for a Makki surah, Masjid an-Nabawi for a Madani one. */
    fun isMakki(surah: Int) = surah !in MADANI

    /** The surah a playable item or track id is for: "…t:<moshaf>:<surah>", "…s:<surah>" or "<moshaf>:<surah>". */
    fun surahOf(id: String): Int? = id.substringAfterLast(':').toIntOrNull()

    /** How far into a recitation: 0 not started, 1 part listened, 2 listened (the last 5% counts as the end). */
    fun status(pos: Long, dur: Long): Int = when { dur <= 0 || pos <= 0 -> 0; pos >= dur * 0.95 -> 2; else -> 1 }

    /** "6:40": minutes and seconds. */
    fun clock(ms: Long) = (ms / 1000).let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }

    /** "6:40 of 9:12", the row's part-listened line. */
    fun progressText(pos: Long, dur: Long) = "${clock(pos)} of ${clock(dur)}"

    /** What plays after track [at] of [size] ends: Repeat off (0) goes on and stops at the end; this surah (1); the list (2). -1: stop. */
    fun after(mode: Int, at: Int, size: Int): Int = when (mode) {
        1 -> at
        2 -> if (size == 0) -1 else (at + 1) % size
        else -> if (at + 1 < size) at + 1 else -1
    }

    /** A reciter tile's colour, the same as the web player's (quran-art.js artColor: FNV-1a of the lower-case name). */
    val INKS = longArrayOf(0xFF0F6E56, 0xFF993C1D, 0xFF3C3489, 0xFF3B6D11, 0xFF72243E, 0xFF185FA5, 0xFF854F0B, 0xFF0C447C)
    fun ink(name: String): Int {
        var h = 2166136261L
        for (cp in name.lowercase().codePoints()) { h = h xor cp.toLong(); h = (h * 16777619L) and 0xFFFFFFFFL }
        return INKS[(h % INKS.size).toInt()].toInt()
    }

    /** A heart's [id]: a recitation ("101:2", favT) or, as "r:20", a reciter (favR, numbers). */
    private fun flip(o: JSONObject, id: String, on: Boolean?): Boolean {
        val reciter = id.startsWith("r:")
        val key = if (reciter) "favR" else "favT"
        val item: Any = if (reciter) id.removePrefix("r:").toInt() else id
        val list = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.get(it) } }.orEmpty()
        val now = on ?: (item !in list)
        o.put(key, JSONArray(if (!now) list - item else if (item in list) list else list + item))
        return now
    }

    /** The page's library with [id] added to or taken out of the favourites: the car's hearts. */
    fun toggleFav(json: String?, id: String): Pair<String, Boolean> {
        val o = try { JSONObject(json ?: "{}") } catch (e: Exception) { JSONObject() }
        val on = flip(o, id, null)
        return o.toString() to on
    }

    /** [json], the page's library, with the car's heart taps it has not taken yet ([ops]: [[id, on], ...]) applied over it. */
    fun withFavs(json: String, ops: String?): String = try {
        val o = JSONObject(json)
        val changes = JSONArray(ops ?: "[]")
        for (i in 0 until changes.length()) changes.getJSONArray(i).let { flip(o, it.getString(0), it.getBoolean(1)) }
        o.toString()
    } catch (e: Exception) { json }

    private fun trackNode(c: Catalog, prefix: String, id: String) = track(c, id)?.let { Node("$prefix/t:$id", it.title, it.sub, true) }

    private fun count(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

    /** The rows of a folder. */
    fun children(c: Catalog, lib: Library, parent: String): List<Node> {
        val rw = riwaya(c, lib)
        val inRiwaya = { m: Moshaf -> rw == null || m.rewaya == rw }
        return when {
            parent == "fav" -> lib.favT.mapNotNull { trackNode(c, "fav", it) } +
                lib.favR.mapNotNull { id -> c.reciters.firstOrNull { it.id == id } }.map { Node("fav/r:${it.id}", it.name, "Favorite reciter", false) }
            parent == "lists" -> lib.lists.map { Node("list:${it.id}", it.name, if (it.surahs != null) "${count(it.surahs.size, "surah")}, reciters picked for you" else count(it.tracks.size, "recitation"), false) }
            parent.startsWith("list:") -> lib.lists.firstOrNull { it.id == parent.removePrefix("list:") }?.let { l ->
                l.surahs?.map { s -> Node("$parent/s:$s", "$s. ${c.surahs[s] ?: "Surah $s"}", "A reciter is picked when it plays", true) }
                    ?: l.tracks.mapNotNull { trackNode(c, parent, it) }
            }.orEmpty()
            parent == "rec" -> c.reciters.filter { r -> r.moshaf.any { inRiwaya(c.moshaf.getValue(it)) } }.map { it.letter }.distinct().map { Node("rec/$it", it, "Reciters", false) }
            parent.startsWith("rec/") -> c.reciters.filter { it.letter == parent.removePrefix("rec/") && it.moshaf.any { m -> inRiwaya(c.moshaf.getValue(m)) } }
                .map { Node("r:${it.id}", it.name, "", false) }
            parent.startsWith("r:") || parent.startsWith("fav/r:") -> {
                val r = c.reciters.firstOrNull { it.id == parent.substringAfter("r:").toIntOrNull() } ?: return emptyList()
                // a favourite reciter shows every recitation of his; under Reciters only the chosen riwayah's
                val ms = r.moshaf.map { c.moshaf.getValue(it) }.filter { parent.startsWith("fav/") || inRiwaya(it) }
                if (ms.size == 1) children(c, lib, "m:${ms[0].id}") // one recitation: straight to its surahs
                else ms.map { Node("m:${it.id}", it.style, "${it.surahs.size} surahs", false) }
            }
            parent.startsWith("m:") -> c.moshaf[parent.removePrefix("m:").toIntOrNull()]?.let { m ->
                m.surahs.mapNotNull { s -> trackNode(c, parent, "${m.id}:$s") }
            }.orEmpty()
            else -> emptyList()
        }
    }

    /**
     * What plays for an item: the tracks of the folder it is in, from it on, as the web app queues a list or a reciter.
     * In a surah playlist each surah gets a reciter of the playlist's riwayah who has it: a favourite if one does, else any.
     */
    fun queue(c: Catalog, lib: Library, mediaId: String, pick: (List<Moshaf>) -> Moshaf = { it.random() }): Pair<List<Track>, Int> {
        val parent = mediaId.substringBeforeLast('/', "")
        val leaf = mediaId.substringAfterLast('/')
        if (leaf.startsWith("s:")) {
            val l = lib.lists.firstOrNull { "list:${it.id}" == parent } ?: return emptyList<Track>() to 0
            val rw = l.riwaya ?: riwaya(c, lib)
            val tracks = l.surahs.orEmpty().mapNotNull { s ->
                val all = c.moshaf.values.filter { s in it.surahs && (rw == null || it.rewaya == rw) }
                val favs = all.filter { it.reciterId in lib.favR }
                (favs.ifEmpty { all }).takeIf { it.isNotEmpty() }?.let { track(c, "${pick(it).id}:$s") }
            }
            val at = l.surahs.orEmpty().filter { s -> tracks.any { it.id.substringAfter(':') == s.toString() } }.indexOf(leaf.removePrefix("s:").toIntOrNull())
            return tracks to at.coerceAtLeast(0)
        }
        val ids = children(c, lib, parent).filter { it.playable }.map { it.id }
        val tracks = ids.mapNotNull { track(c, it.substringAfterLast("t:")) }
        return tracks to tracks.indexOfFirst { it.id == leaf.removePrefix("t:") }.coerceAtLeast(0)
    }
}
