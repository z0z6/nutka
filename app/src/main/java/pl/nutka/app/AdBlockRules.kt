package pl.nutka.app

/**
 * Reguły blokowania reklam – czysty Kotlin (bez Androida), żeby dało się je testować na JVM.
 *
 * Trzy poziomy:
 *  1. [BUILT_IN_HOSTS] – wbudowane serwery reklamowe, działają od pierwszego uruchomienia,
 *  2. adresy reklamowe samego YouTube/Google ([isFirstPartyAd]) – np. /pagead/, /api/stats/ads,
 *  3. domeny z list filtrów (EasyList, Peter Lowe, Polskie Filtry) pobieranych automatycznie.
 *
 * Domeny potrzebne do działania YouTube ([PROTECTED_HOSTS]) nigdy nie są blokowane przez listy
 * pobrane z internetu – błąd na liście nie może zepsuć odtwarzania.
 */
object AdBlockRules {

    val BUILT_IN_HOSTS: Set<String> = setOf(
        // Google / YouTube – reklamy wideo i banery
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "googletagservices.com",
        "adservice.google.com",
        "imasdk.googleapis.com",
        "ads.youtube.com",
        "2mdn.net",
        "admob.com",
        // popularne sieci reklamowe
        "adnxs.com",
        "adsrvr.org",
        "amazon-adsystem.com",
        "criteo.com",
        "criteo.net",
        "taboola.com",
        "outbrain.com",
        "rubiconproject.com",
        "pubmatic.com",
        "openx.net",
        "casalemedia.com",
        "moatads.com",
        "serving-sys.com",
        "smartadserver.com",
        "teads.tv",
        "adform.net",
        "adocean.pl",
        "popads.net",
        "propellerads.com",
        "exoclick.com",
        "adsterra.com",
        "media.net",
        "33across.com",
        "sharethrough.com",
        "yieldmo.com",
        "zedo.com",
    )

    /** Domeny, których listy z internetu nie mogą zablokować (YouTube musi działać). */
    val PROTECTED_HOSTS: Set<String> = setOf(
        "youtube.com",
        "youtu.be",
        "youtube-nocookie.com",
        "googlevideo.com",
        "ytimg.com",
        "ggpht.com",
        "google.com",
        "google.pl",
        "gstatic.com",
        "googleapis.com",
        "googleusercontent.com",
        "github.com",
        "githubusercontent.com",
        "easylist.to",
        "yoyo.org",
    )

    private val YOUTUBE_HOSTS = setOf("youtube.com", "youtube-nocookie.com")

    /** Ścieżki, pod którymi YouTube serwuje reklamy i ich liczniki z własnej domeny. */
    private val YOUTUBE_AD_PATHS = listOf(
        "/pagead/",
        "/api/stats/ads",
        "/ptracking",
        "/get_midroll_info",
        "/youtubei/v1/player/ad_break",
        "/pcs/activeview",
    )

    private val GOOGLE_AD_PATHS = listOf("/pagead/", "/ads/", "/adsense/")

    /** Czy adres [url] należy zablokować. [listHosts] – domeny z pobranych list filtrów. */
    fun isBlocked(url: String, listHosts: Set<String>): Boolean {
        val (host, path) = hostAndPath(url) ?: return false
        if (isFirstPartyAd(host, path)) return true
        if (matchesDomain(host, BUILT_IN_HOSTS)) return true
        if (matchesDomain(host, PROTECTED_HOSTS)) return false
        return listHosts.isNotEmpty() && matchesDomain(host, listHosts)
    }

    fun isFirstPartyAd(host: String, path: String): Boolean = when {
        matchesDomain(host, YOUTUBE_HOSTS) -> YOUTUBE_AD_PATHS.any { path.startsWith(it) }
        host == "google.com" || host.endsWith(".google.com") -> GOOGLE_AD_PATHS.any { path.startsWith(it) }
        else -> false
    }

    /** Czy [host] to jedna z domen [domains] albo jej poddomena (ads.example.com → example.com). */
    fun matchesDomain(host: String, domains: Set<String>): Boolean {
        var h = host
        while (true) {
            if (h in domains) return true
            val dot = h.indexOf('.')
            if (dot < 0 || dot == h.length - 1) return false
            h = h.substring(dot + 1)
        }
    }

    /**
     * Wyciąga host (małymi literami, bez portu) i ścieżkę z adresu http(s).
     * Własny parser, bo java.net.URI odrzuca część adresów YouTube (np. znaki „|” w zapytaniu).
     */
    fun hostAndPath(url: String): Pair<String, String>? {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = url.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return null
        val rest = url.substring(schemeEnd + 3)
        val authEnd = rest.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) rest.length else it }
        var authority = rest.substring(0, authEnd)
        authority = authority.substringAfterLast('@')
        val host = (if (authority.startsWith("[")) authority.substringBefore(']') + "]" else authority.substringBefore(':'))
            .lowercase().trimEnd('.')
        if (host.isEmpty()) return null
        val afterAuth = rest.substring(authEnd)
        val path = if (afterAuth.startsWith("/")) {
            afterAuth.substring(0, afterAuth.indexOfAny(charArrayOf('?', '#')).let { if (it < 0) afterAuth.length else it })
        } else "/"
        return host to path
    }

    private val DOMAIN = Regex("""^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*\.[a-z]{2,}$""")
    private val ABP_RULE = Regex("""^\|\|([^/^$*|]+)\^(?:\$(.+))?$""")
    private val HOSTS_LINE = Regex("""^(?:0\.0\.0\.0|127\.0\.0\.1|::1?)\s+(\S+)""")

    /** Opcje reguł, które nie zawężają reguły do konkretnych stron – takie reguły bierzemy jako całą domenę. */
    private val SAFE_OPTIONS = setOf(
        "third-party", "3p", "all", "script", "image", "subdocument", "xmlhttprequest", "media",
        "popup", "document", "doc", "ping", "other", "object", "stylesheet", "font", "websocket",
        "important",
    )

    /**
     * Wyciąga domeny z listy filtrów: format Adblock Plus (`||domena^`, `||domena^$third-party`),
     * plik hosts (`0.0.0.0 domena`) albo zwykła lista (jedna domena w linii).
     * Reguły wyjątków, kosmetyczne, ze ścieżką lub z opcjami domain= są pomijane.
     * Domeny chronione ([PROTECTED_HOSTS]) i ich poddomeny są odrzucane.
     */
    fun parseList(text: String): Set<String> {
        val out = HashSet<String>()
        // W listach Adblock Plus linia bez „||” to wzorzec fragmentu adresu, a nie domena.
        val abpFormat = text.trimStart().startsWith("[Adblock") || text.contains("\n||")
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line[0] == '!' || line[0] == '[' || line[0] == '#' || line.startsWith("@@")) return@forEach
            val candidate: String? = when {
                line.startsWith("||") -> ABP_RULE.matchEntire(line)?.let { m ->
                    val opts = m.groupValues[2]
                    if (opts.isEmpty() || opts.split(',').all { it.trim().lowercase() in SAFE_OPTIONS }) m.groupValues[1] else null
                }
                HOSTS_LINE.containsMatchIn(line) -> HOSTS_LINE.find(line)?.groupValues?.get(1)
                !abpFormat && ' ' !in line && '\t' !in line -> line
                else -> null
            }
            val domain = candidate?.lowercase()?.trimEnd('.') ?: return@forEach
            if (domain.length > 253 || !DOMAIN.matches(domain)) return@forEach
            if (matchesDomain(domain, PROTECTED_HOSTS)) return@forEach
            out += domain
        }
        return out
    }
}
