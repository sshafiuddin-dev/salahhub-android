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
data class Library(val favR: List<Int>, val favT: List<String>, val lists: List<Playlist>, val riwaya: String)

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
        }, o.opt("riwaya")?.toString() ?: "hafs")
    } catch (e: Exception) {
        Library(emptyList(), emptyList(), emptyList(), "hafs")
    }

    private val TRACK = Regex("^\\d+:\\d{1,3}$")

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
     * The same surah by the next reciter (Android Auto's Next reciter button): one who has it in the same riwayah,
     * favourite reciters first, then the rest A to Z, and round again. Null when no one else has it.
     */
    fun nextReciter(c: Catalog, lib: Library, id: String): Track? {
        val (m, s) = id.split(':').map { it.toIntOrNull() ?: return null }
        val cur = c.moshaf[m] ?: return null
        val all = c.reciters.sortedBy { if (it.id in lib.favR) 0 else 1 } // stable: each group keeps its A to Z
            .flatMap { r -> r.moshaf.mapNotNull { c.moshaf[it] } }.filter { s in it.surahs && it.rewaya == cur.rewaya }
        val from = all.indexOfFirst { it.id == m }
        val next = (1..all.size).map { all[(from + it).mod(all.size)] }.firstOrNull { it.reciterId != cur.reciterId } ?: return null
        return track(c, "${next.id}:$s")
    }

    private fun trackNode(c: Catalog, prefix: String, id: String) = track(c, id)?.let { Node("$prefix/t:$id", it.title, it.sub, true) }

    /** The rows of a folder. */
    fun children(c: Catalog, lib: Library, parent: String): List<Node> {
        val rw = riwaya(c, lib)
        val inRiwaya = { m: Moshaf -> rw == null || m.rewaya == rw }
        return when {
            parent == "fav" -> lib.favT.mapNotNull { trackNode(c, "fav", it) } +
                lib.favR.mapNotNull { id -> c.reciters.firstOrNull { it.id == id } }.map { Node("fav/r:${it.id}", it.name, "Favourite reciter", false) }
            parent == "lists" -> lib.lists.map { Node("list:${it.id}", it.name, if (it.surahs != null) "${it.surahs.size} surahs, reciters picked for you" else "${it.tracks.size} recitations", false) }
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
