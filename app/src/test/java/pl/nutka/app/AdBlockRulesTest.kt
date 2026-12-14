package pl.nutka.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockRulesTest {
    private val none = emptySet<String>()

    @Test
    fun blokujeWbudowaneSerweryReklam() {
        assertTrue(AdBlockRules.isBlocked("https://googleads.g.doubleclick.net/pagead/id", none))
        assertTrue(AdBlockRules.isBlocked("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", none))
        assertTrue(AdBlockRules.isBlocked("https://imasdk.googleapis.com/js/sdkloader/ima3.js", none))
        assertTrue(AdBlockRules.isBlocked("https://static.doubleclick.net/instream/ad_status.js", none))
    }

    @Test
    fun blokujeReklamyZDomenyYoutube() {
        assertTrue(AdBlockRules.isBlocked("https://m.youtube.com/pagead/viewthroughconversion/1?x=1", none))
        assertTrue(AdBlockRules.isBlocked("https://www.youtube.com/api/stats/ads?ver=2", none))
        assertTrue(AdBlockRules.isBlocked("https://www.youtube.com/ptracking?pltype=adhost", none))
        assertTrue(AdBlockRules.isBlocked("https://m.youtube.com/get_midroll_info?ei=1", none))
        assertTrue(AdBlockRules.isBlocked("https://www.google.com/pagead/1p-user-list/1", none))
    }

    @Test
    fun nieBlokujeYoutube() {
        val ok = listOf(
            "https://m.youtube.com/",
            "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://m.youtube.com/youtubei/v1/player?key=x",
            "https://m.youtube.com/api/stats/watchtime?x=1",
            "https://rr3---sn-x.googlevideo.com/videoplayback?expire=1&itag=18",
            "https://i.ytimg.com/vi/abc/hqdefault.jpg",
            "https://yt3.ggpht.com/abc=s88",
            "https://www.gstatic.com/x.js",
            "https://accounts.google.com/ServiceLogin",
        )
        ok.forEach { assertFalse(it, AdBlockRules.isBlocked(it, setOf("example-ads.com"))) }
    }

    @Test
    fun listaZInternetuNieMozeZablokowacYoutube() {
        // nawet gdyby lista zawierała domenę YouTube, parsowanie ją odrzuci…
        val parsed = AdBlockRules.parseList("[Adblock Plus 2.0]\n||youtube.com^\n||googlevideo.com^\n||ads.example.com^\n")
        assertEquals(setOf("ads.example.com"), parsed)
        // …a dopasowanie i tak chroni domeny YouTube
        assertFalse(AdBlockRules.isBlocked("https://m.youtube.com/watch?v=x", setOf("youtube.com")))
    }

    @Test
    fun parsujeEasyList() {
        val list = """
            [Adblock Plus 2.0]
            ! Title: EasyList
            ||adserver^
            ||ads.example.com^
            ||tracker.example.net^${'$'}third-party
            ||banner.example.org^${'$'}script,image
            ||onlysome.example.com^${'$'}domain=foo.com
            ||path.example.com/ads/
            @@||allowed.example.com^
            example.com##.ad-banner
            /banner/ads/*
            -ad-banner.
            ad.example.pl
        """.trimIndent()
        assertEquals(
            setOf("ads.example.com", "tracker.example.net", "banner.example.org"),
            AdBlockRules.parseList(list),
        )
    }

    @Test
    fun parsujeHostsIZwyklaListe() {
        val hosts = "# komentarz\n0.0.0.0 ads.one.com\n127.0.0.1 ads.two.com # x\n0.0.0.0 localhost\n"
        assertEquals(setOf("ads.one.com", "ads.two.com"), AdBlockRules.parseList(hosts))
        val plain = "ads.three.com\nADS.FOUR.COM\n\nnot a domain\n"
        assertEquals(setOf("ads.three.com", "ads.four.com"), AdBlockRules.parseList(plain))
    }

    @Test
    fun dopasowujePoddomeny() {
        val set = setOf("ads.example.com")
        assertTrue(AdBlockRules.isBlocked("https://x.ads.example.com/a.js", set))
        assertTrue(AdBlockRules.isBlocked("http://ads.example.com:8080/a.js", set))
        assertFalse(AdBlockRules.isBlocked("https://example.com/a.js", set))
        assertFalse(AdBlockRules.isBlocked("https://notads.example.com/a.js", set))
    }

    @Test
    fun parserAdresow() {
        assertEquals("m.youtube.com" to "/watch", AdBlockRules.hostAndPath("https://M.YouTube.com/watch?v=x|y#t"))
        assertEquals("example.com" to "/", AdBlockRules.hostAndPath("https://user@example.com:443?q"))
        assertNull(AdBlockRules.hostAndPath("data:text/html,abc"))
        assertNull(AdBlockRules.hostAndPath("blob:https://m.youtube.com/abc"))
        assertFalse(AdBlockRules.isBlocked("not a url", setOf("x.com")))
    }
}
