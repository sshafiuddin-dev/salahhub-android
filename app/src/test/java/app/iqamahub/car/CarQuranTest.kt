package app.iqamahub.car

import org.json.JSONObject
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarQuranTest {
    // mp3quran's three lists, cut down: two reciters, one with two recitations in two riwayat
    private val c = CarQuran.catalog(
        """{"suwar":[{"id":1,"name":"Al-Fatihah"},{"id":2,"name":"Al-Baqarah"},{"id":112,"name":"Al-Ikhlas"},{"id":12,"name":"Yusuf"}]}""",
        """{"reciters":[
          {"id":10,"name":"Mishary Alafasi","letter":"M","moshaf":[
            {"id":101,"name":"Rewayat Hafs A'n Assem - Murattal","server":"http://server8.mp3quran.net/afs","surah_list":"1,2,112,12","rewaya_id":1},
            {"id":102,"name":"Rewayat Warsh A'n Nafi' - Murattal","server":"https://server8.mp3quran.net/afs_warsh/","surah_list":"1","rewaya_id":2}]},
          {"id":20,"name":"Abdulbasit","letter":"A","moshaf":[
            {"id":201,"name":"Rewayat Hafs A'n Assem - Mujawwad","server":"https://server7.mp3quran.net/basit/","surah_list":"1,112","rewaya_id":1}]},
          {"id":30,"name":"No files","moshaf":[{"id":301,"name":"x","server":"","surah_list":"1","rewaya_id":1}]}]}""",
        """{"riwayat":[{"id":1,"name":"Rewayat Hafs A'n Assem"},{"id":2,"name":"Rewayat Warsh A'n Nafi'"}]}""")
    private val lib = CarQuran.library("""{"favR":[20],"favT":["101:2","999:1"],"riwaya":"hafs",
        "lists":[{"id":"a1","name":"Morning","tracks":["101:1","201:112"]},{"id":"b2","name":"Short","kind":"surahs","riwaya":null,"surahs":[12,112]}]}""")

    @Test fun readsTheListsAsTheWebAppDoes() {
        assertEquals(1, c.hafs)
        assertEquals(listOf("Abdulbasit", "Mishary Alafasi"), c.reciters.map { it.name }) // sorted, the one with no files left out
        assertEquals("Hafs A'n Assem · Murattal", c.moshaf.getValue(101).style)
        assertEquals("https://server8.mp3quran.net/afs/112.mp3", CarQuran.track(c, "101:112")!!.url) // https, slash, 3 digits
    }

    @Test fun favouritesAndPlaylists() {
        assertEquals(listOf("fav/t:101:2", "fav/r:20"), CarQuran.children(c, lib, "fav").map { it.id }) // an unknown track is left out
        assertEquals(listOf("2. Al-Baqarah"), CarQuran.children(c, lib, "fav").filter { it.playable }.map { it.title })
        assertEquals(listOf("list:a1/t:101:1", "list:a1/t:201:112"), CarQuran.children(c, lib, "list:a1").map { it.id })
        assertEquals(listOf("list:b2/s:12", "list:b2/s:112"), CarQuran.children(c, lib, "list:b2").map { it.id })
    }

    @Test fun askingByVoice() {
        val v = { q: String? -> CarQuran.voice(c, q) }
        assertEquals(CarQuran.Voice.Surah(112, null), v("surah ikhlas"))
        assertEquals(CarQuran.Voice.Surah(112, null), v("Surat Al-Ikhlaas"))
        assertEquals(CarQuran.Voice.Surah(1, 10), v("play al fatiha by mishary"))
        assertEquals(CarQuran.Voice.Surah(12, 20), v("yousuf by abdulbasit")) // a near spelling of the surah
        assertEquals(CarQuran.Voice.Surah(112, null), v("112"))
        assertEquals(CarQuran.Voice.Continue, v(""))
        assertEquals(CarQuran.Voice.Continue, v("continue the quran"))
        assertEquals(CarQuran.Voice.Prayer, v("next prayer"))
        assertEquals(CarQuran.Voice.Unknown, v("pizza"))
        // a spoken surah plays from a favourite reciter (Abdulbasit, 20) when none is named; a named one when he has it
        assertEquals("201:112", CarQuran.surahQueue(c, lib, 112, null).let { (q, i) -> q[i].id })
        assertEquals("101:112", CarQuran.surahQueue(c, lib, 112, 10).let { (q, i) -> q[i].id })
        assertEquals("101:12", CarQuran.surahQueue(c, lib, 12, 20).let { (q, i) -> q[i].id }) // Abdulbasit has no Yusuf: someone who does
    }

    @Test fun searchInTheCar() {
        // the surah by a favourite, then recitations (favourite Abdulbasit first), then no reciter named "ikhlas"
        assertEquals(listOf("q:112", "m:201/t:201:112", "m:101/t:101:112"), CarQuran.search(c, lib, "al ikhlas").map { it.id })
        assertEquals(listOf("r:10"), CarQuran.search(c, lib, "mishary").map { it.id })
        assertEquals(emptyList<String>(), CarQuran.search(c, lib, "surah").map { it.id })
    }

    @Test fun onlyRecitationFilesAreKeptForTheCar() {
        assertTrue(CarFiles.allowed("https://server8.mp3quran.net/afs/067.mp3"))
        assertTrue(!CarFiles.allowed("http://server8.mp3quran.net/afs/067.mp3")) // not over plain http
        assertTrue(!CarFiles.allowed("https://mp3quran.net.evil.com/x.mp3"))
        assertTrue(!CarFiles.allowed("https://example.com/067.mp3"))
    }

    @Test fun forTheCarsRowsAndButtons() {
        assertEquals(listOf(true, false, true), listOf(1, 64, 67).map { CarQuran.isMakki(it) })
        assertEquals(64, CarQuran.surahOf("fav/t:101:64")); assertEquals(12, CarQuran.surahOf("list:b2/s:12"))
        assertEquals(listOf(0, 1, 2, 0), listOf(0L to 100L, 40L to 100L, 96L to 100L, 5L to 0L).map { (p, d) -> CarQuran.status(p, d) })
        assertEquals("6:40 of 9:12", CarQuran.progressText(400_000, 552_000))
        assertEquals(listOf(1, -1, 2, 0, 0), listOf(CarQuran.after(0, 0, 3), CarQuran.after(0, 2, 3), CarQuran.after(1, 2, 3), CarQuran.after(2, 2, 3), CarQuran.after(2, 0, 1)))
        assertEquals(CarQuran.INKS[7].toInt(), CarQuran.ink("Mishary Alafasi")) // as the web player: FNV-1a of "mishary alafasi" % 8 = 7
        val (j, on) = CarQuran.toggleFav("""{"favR":[20],"favT":["101:2"]}""", "201:1")
        assertTrue(on); assertEquals(listOf("101:2", "201:1"), CarQuran.library(j).favT)
        val (j2, on2) = CarQuran.toggleFav(j, "101:2")
        assertTrue(!on2); assertEquals(listOf("201:1"), CarQuran.library(j2).favT); assertEquals(listOf(20), CarQuran.library(j2).favR)
    }

    @Test fun carHeartsOutliveAnOlderLibraryFromThePage() {
        val j = CarQuran.withFavs("""{"favT":["101:2","101:3"],"riwaya":"all"}""", """[["201:1",true],["101:2",false],["101:3",true]]""")
        assertEquals(listOf("101:3", "201:1"), CarQuran.library(j).favT); assertEquals("all", CarQuran.library(j).riwaya)
        assertEquals("""{"favT":[]}""", CarQuran.withFavs("""{"favT":[]}""", null))
    }

    @Test fun carHeartsAReciter() {
        val (j, on) = CarQuran.toggleFav("""{"favR":[20],"favT":["101:2"]}""", "r:10")
        assertTrue(on); assertEquals(listOf(20, 10), CarQuran.library(j).favR); assertEquals(listOf("101:2"), CarQuran.library(j).favT)
        assertTrue(!CarQuran.toggleFav(j, "r:20").second)
        assertEquals(listOf(10), CarQuran.library(CarQuran.withFavs("""{"favR":[20]}""", """[["r:10",true],["r:20",false]]""")).favR)
    }

    @Test fun nextReciterForTheSameSurah() {
        // Hafs, surah 1, the favourite is Abdulbasit (201): from Mishary (101, not a favourite) the first favourite; from the only favourite, no one
        assertEquals("201:1", CarQuran.nextReciter(c, lib, "101:1")!!.id)
        assertEquals(null, CarQuran.nextReciter(c, lib, "201:1"))
        assertEquals(null, CarQuran.nextReciter(c, lib, "101:2")) // no one else has Al-Baqarah
        assertEquals(null, CarQuran.nextReciter(c, lib, "102:1")) // the only Warsh recitation
    }

    @Test fun nextReciterGoesRoundTheFavouritesOnly() {
        val both = CarQuran.library("""{"favR":[10,20]}""")
        assertEquals("201:1", CarQuran.nextReciter(c, both, "101:1")!!.id) // Abdulbasit, then back to Mishary
        assertEquals("101:1", CarQuran.nextReciter(c, both, "201:1")!!.id)
        val one = CarQuran.library("""{"favR":[20]}""")
        assertEquals("201:112", CarQuran.nextReciter(c, one, "101:112")!!.id) // stays with the favourite, not on to Mishary
        assertEquals(null, CarQuran.nextReciter(c, one, "201:112"))
        // no favourite has Yusuf: everyone, A to Z (here only Mishary, so no one else)
        assertEquals(null, CarQuran.nextReciter(c, one, "101:12"))
        assertEquals("101:112", CarQuran.nextReciter(c, CarQuran.library("""{"favR":[]}"""), "201:112")!!.id) // no favourites at all: everyone in turn
    }

    @Test fun recitersByLetterInTheChosenRiwayah() {
        assertEquals(listOf("rec/A", "rec/M"), CarQuran.children(c, lib, "rec").map { it.id })
        // Hafs chosen: Mishary's Warsh is not listed, so his one Hafs recitation opens straight to its surahs
        assertEquals(4, CarQuran.children(c, lib, "r:10").size)
        assertTrue(CarQuran.children(c, lib, "r:10").all { it.playable })
        // as a favourite, all of a reciter's recitations
        assertEquals(2, CarQuran.children(c, lib, "fav/r:20").size) // his one recitation, straight to its 2 surahs
    }

    @Test fun queuesFromThePlayedItemOn() {
        val (q, at) = CarQuran.queue(c, lib, "m:101/t:101:112")
        assertEquals(listOf("101:1", "101:2", "101:12", "101:112"), q.map { it.id })
        assertEquals(3, at)
        val (l, i) = CarQuran.queue(c, lib, "list:a1/t:201:112")
        assertEquals(listOf("101:1", "201:112") to 1, l.map { it.id } to i)
    }

    @Test fun aSurahPlaylistPicksAFavouriteReciterWhenOneHasIt() {
        // Yusuf: only Mishary has it; Al-Ikhlas: Abdulbasit is a favourite, so he is picked over Mishary
        val (q, at) = CarQuran.queue(c, lib, "list:b2/s:112") { it.first() }
        assertEquals(listOf("101:12", "201:112"), q.map { it.id })
        assertEquals(1, at)
    }

    @Test fun carriesOnFromWhicheverPlayedLast() {
        val car = org.json.JSONObject().put("ids", org.json.JSONArray(listOf("101:1"))).put("at", 0).put("pos", 5000).put("when", 2000)
        val phone = { w: Long -> """{"favR":[],"last":{"id":"201:112","t":61.5,"d":120,"w":$w,"title":"112. Al-Ikhlas","sub":"Abdulbasit","queue":["201:1","201:112"]}}""" }
        assertEquals(car, CarQuran.newerLast(car, phone(1000))) // the car played last
        val p = CarQuran.newerLast(car, phone(3000))!! // the phone played last: in the car's form
        assertEquals(listOf("201:1", "201:112"), (0 until 2).map { p.getJSONArray("ids").getString(it) })
        assertEquals(1, p.getInt("at")); assertEquals(61500L, p.getLong("pos")); assertEquals(120000L, p.getLong("dur"))
        assertEquals(car, CarQuran.newerLast(car, """{"favR":[]}""")) // a phone that never played
        assertEquals("201:112", CarQuran.newerLast(null, phone(1))!!.getJSONArray("ids").getString(1))
    }

    @Test fun phoneQueueTakesOnlyMp3quranRecitations() {
        fun t(id: String, url: String = "https://server8.mp3quran.net/a/001.mp3") = JSONObject().put("id", id).put("url", url).put("title", "1. Al-Fatihah").put("sub", "x")
        val o = JSONObject().put("queue", org.json.JSONArray().put(t("bad")).put(t("1:1")).put(t("1:2", "https://evil.example/a.mp3")).put(t("1:3"))).put("at", 3)
        val (q, at) = CarQuran.phoneQueue(o)!!
        assertEquals(listOf("1:1", "1:3"), q.map { it.id })
        assertEquals(1, at)
        assertNull(CarQuran.phoneQueue(o.put("at", 2)))
        assertNull(CarQuran.phoneQueue(JSONObject()))
    }

    @Test fun speedShuffleAndRetry() {
        val lib = CarQuran.library("{\"shuffle\":true,\"rate\":9}")
        assertEquals(true, lib.shuffle)
        assertEquals(2f, lib.rate, 0f)
        assertEquals(1f, CarQuran.library("{}").rate, 0f)
        val q = (1..20).map { Track("1:$it", "", "", "") }
        val (s, at) = CarQuran.shuffled(q, 5)
        assertEquals("1:6", s[at].id)
        assertEquals(q.map { it.id }.toSet(), s.map { it.id }.toSet())
        assertEquals(3_000L, CarQuran.retryWait(0))
        assertNull(CarQuran.retryWait(4))
    }

    @Test fun offlineSkipAndRoom() {
        val kept = setOf(0, 3)
        assertEquals(3, CarQuran.nextKept(5, 1, 1, false) { it in kept })
        assertEquals(null, CarQuran.nextKept(5, 4, 1, false) { it in kept })
        assertEquals(0, CarQuran.nextKept(5, 4, 1, true) { it in kept })
        assertEquals(0, CarQuran.nextKept(5, 2, -1, false) { it in kept })
        val files = listOf("1:1" to 10L, "1:2" to 10L, "1:3" to 10L)
        assertEquals(listOf("1:2", "1:3"), CarFiles.toEvict(files, setOf("1:1"), 15))
        assertEquals(emptyList<String>(), CarFiles.toEvict(files, emptySet(), 0))
    }
}
