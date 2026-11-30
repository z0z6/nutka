package pl.nutka.app

import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.RSAPublicKeySpec

/**
 * Weryfikacja wydań yt-dlp podpisem OpenPGP jego autorów – bez zewnętrznych bibliotek.
 *
 * yt-dlp publikuje w każdym wydaniu plik SHA2-256SUMS oraz jego podpis SHA2-256SUMS.sig,
 * złożony kluczem „Simon Sawicki (yt-dlp signing key)” (RSA-4096,
 * odcisk AC0CBBE6848D6A873464AF4E57CF65933B5A7581, https://github.com/yt-dlp/yt-dlp/blob/master/public.key).
 * Klucz publiczny jest wbudowany w aplikację, więc podmiana plików po drodze (np. sfałszowanym
 * certyfikatem HTTPS) nie przejdzie: bez prywatnego klucza yt-dlp nie da się złożyć ważnego podpisu.
 *
 * Obsługiwany jest dokładnie ten format, którego używa yt-dlp: podpis v4, typ 0x00 (dane binarne),
 * RSA, SHA-256/384/512. Wszystko inne jest odrzucane.
 */
object YtDlpSignature {
    const val FINGERPRINT = "AC0CBBE6848D6A873464AF4E57CF65933B5A7581"

    // Pakiet klucza publicznego (v4) z public.key yt-dlp: data utworzenia i parametry RSA.
    private const val KEY_CREATED = 1677455406L // 2023-02-26
    private const val MODULUS_HEX =
        "F4AC5F738C63C0B74B6196DE42D5E6F371C0155FB35BD6FF9EA908E4F9611975" +
        "31135428375803399E002B947766FDF66ACD480EFA9018AC1EB418A7A0EDF7D4" +
        "0DFF92D1714A11975E44B61E01AAAA2A14A26D56A50E3BCE04ECEDBB75BAD3B1" +
        "CB113400A80EF04CFB88B765AA9A92FAD0D21CCABDBB2F1AA681D37798DBD9DA" +
        "22CEF9B3F49CA47F0BE3E013D1F8CADCB00DAD76CCCC7A3E66429D538E3AEE97" +
        "644166754C71750F5F143A9DF4B701298D8B0CE712628D6C698D185A26561EDC" +
        "D5A19BB590ECE39D2E458EAFF204724B2260C7EE93711E6EECFCF9DABABA6640" +
        "5B4316BBA4B7EDA58439E9294986AFF23FDC81EA1FF5FEF673E84B8BA2A90E47" +
        "A5B941F012BEE167E96A2120EF92E7BEE38F7D920F298C976BFD00ED0A233308" +
        "0EAC3F3CA334FE54290A92427E8A35D9EE01CD8E670169474A2BB7C320439823" +
        "ADCBC9CE905A41904E28057DF4945D61C308EF5A5CD84FDDE8EA15680632D094" +
        "B2B6E4709916B9663BAB9011CBFD391DB48CDCAE0353D7AAB67C66895D5643C9" +
        "D7B88F49809411BE1E4F4E49F2E4BB71AB3726AAF58EF538C705BAECD7804F10" +
        "EF5F717C4A2FF08505BCD70D2BEF02002B76AAA53289DC43FCA271395F2FAAB3" +
        "27C10A162A96D7840C4DD027E92BAE653A1D5C24E2227C284FB5A38EE14F28A7" +
        "6F7C7D463F86E7A9DCD39F32F10920C812D7F27CFB085FEF4623B26493FCD98D"
    private val EXPONENT = BigInteger("010001", 16)

    private val modulus = BigInteger(1, hex(MODULUS_HEX))

    private val publicKey: PublicKey by lazy {
        KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(modulus, EXPONENT))
    }

    /** Odcisk OpenPGP v4 wbudowanego klucza (SHA-1 pakietu klucza) – pozwala sprawdzić, że to klucz yt-dlp. */
    fun embeddedKeyFingerprint(): String {
        val body = java.io.ByteArrayOutputStream()
        body.write(4)
        body.write(u32(KEY_CREATED))
        body.write(1) // RSA
        body.write(mpi(modulus))
        body.write(mpi(EXPONENT))
        val b = body.toByteArray()
        val sha1 = MessageDigest.getInstance("SHA-1")
        sha1.update(byteArrayOf(0x99.toByte(), (b.size shr 8).toByte(), b.size.toByte()))
        return sha1.digest(b).joinToString("") { "%02X".format(it) }
    }

    /** Czy [signature] (odłączony podpis OpenPGP, format binarny) jest ważnym podpisem [data] kluczem yt-dlp. */
    fun verifyDetached(data: ByteArray, signature: ByteArray): Boolean = runCatching {
        val body = signaturePacketBody(signature)
        require(body.size >= 6 && body[0].toInt() == 4) { "nieobsługiwana wersja podpisu" }
        require(body[1].toInt() == 0x00) { "nieobsługiwany typ podpisu" }
        require(body[2].toInt() == 1) { "podpis nie jest RSA" }
        val algorithm = when (body[3].toInt()) {
            8 -> "SHA256withRSA"
            9 -> "SHA384withRSA"
            10 -> "SHA512withRSA"
            else -> error("nieobsługiwany skrót")
        }
        val hashedLen = u16(body, 4)
        val hashedEnd = 6 + hashedLen
        val unhashedLen = u16(body, hashedEnd)
        var p = hashedEnd + 2 + unhashedLen
        p += 2 // pierwsze 16 bitów skrótu (tylko podpowiedź, nie zabezpieczenie)
        val bits = u16(body, p)
        val len = (bits + 7) / 8
        val sigValue = body.copyOfRange(p + 2, p + 2 + len)
        require(p + 2 + len == body.size) { "nadmiarowe dane w podpisie" }
        val k = (modulus.bitLength() + 7) / 8
        require(sigValue.size <= k) { "za długi podpis" }
        val padded = ByteArray(k - sigValue.size) + sigValue

        val verifier = Signature.getInstance(algorithm)
        verifier.initVerify(publicKey)
        verifier.update(data)
        verifier.update(body, 0, hashedEnd)
        verifier.update(byteArrayOf(4, 0xFF.toByte()))
        verifier.update(u32(hashedEnd.toLong()))
        verifier.verify(padded)
    }.getOrDefault(false)

    /** Skrót SHA-256 pliku [name] z listy w formacie GNU („<hex>  <nazwa>”), albo null. */
    fun expectedSha256(sums: String, name: String): String? =
        sums.lineSequence()
            .map { it.trim() }
            .mapNotNull { line ->
                val m = Regex("^([0-9a-fA-F]{64}) [ *](.+)$").find(line) ?: return@mapNotNull null
                m.groupValues[1].lowercase() to m.groupValues[2]
            }
            .firstOrNull { it.second == name }
            ?.first

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Sprawdza komplet z wydania: podpis listy skrótów i skrót pliku [binary] o nazwie [name].
     * Rzuca wyjątek, gdy cokolwiek się nie zgadza.
     */
    fun requireVerified(binary: File, name: String, sums: ByteArray, signature: ByteArray) {
        check(verifyDetached(sums, signature)) { "nieważny podpis listy skrótów yt-dlp" }
        val expected = expectedSha256(String(sums, Charsets.UTF_8), name)
            ?: error("brak pliku $name na podpisanej liście skrótów")
        check(sha256Hex(binary) == expected) { "skrót pobranego pliku $name nie zgadza się z podpisaną listą" }
    }

    /** Treść pierwszego pakietu podpisu (tag 2) w formacie starym lub nowym. */
    private fun signaturePacketBody(b: ByteArray): ByteArray {
        require(b.isNotEmpty() && b[0].toInt() and 0x80 != 0) { "to nie jest binarny podpis OpenPGP" }
        val ctb = b[0].toInt() and 0xFF
        val tag: Int
        val len: Int
        var p: Int
        if (ctb and 0x40 != 0) {
            tag = ctb and 0x3F
            val l0 = b[1].toInt() and 0xFF
            when {
                l0 < 192 -> { len = l0; p = 2 }
                l0 < 224 -> { len = ((l0 - 192) shl 8) + (b[2].toInt() and 0xFF) + 192; p = 3 }
                l0 == 255 -> { len = u32int(b, 2); p = 6 }
                else -> error("nieobsługiwana długość pakietu")
            }
        } else {
            tag = (ctb shr 2) and 0x0F
            when (ctb and 3) {
                0 -> { len = b[1].toInt() and 0xFF; p = 2 }
                1 -> { len = u16(b, 1); p = 3 }
                2 -> { len = u32int(b, 1); p = 5 }
                else -> error("nieobsługiwana długość pakietu")
            }
        }
        require(tag == 2) { "pierwszy pakiet nie jest podpisem" }
        require(len >= 0 && p + len <= b.size) { "uszkodzony pakiet" }
        return b.copyOfRange(p, p + len)
    }

    private fun u16(b: ByteArray, i: Int): Int {
        require(i + 2 <= b.size) { "uszkodzony podpis" }
        return ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
    }

    private fun u32int(b: ByteArray, i: Int): Int {
        require(i + 4 <= b.size) { "uszkodzony podpis" }
        val v = ((b[i].toLong() and 0xFF) shl 24) or ((b[i + 1].toLong() and 0xFF) shl 16) or
            ((b[i + 2].toLong() and 0xFF) shl 8) or (b[i + 3].toLong() and 0xFF)
        require(v <= Int.MAX_VALUE) { "za duży pakiet" }
        return v.toInt()
    }

    private fun u32(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())

    private fun mpi(v: BigInteger): ByteArray {
        var bytes = v.toByteArray()
        if (bytes.size > 1 && bytes[0].toInt() == 0) bytes = bytes.copyOfRange(1, bytes.size)
        val bits = v.bitLength()
        return byteArrayOf((bits shr 8).toByte(), bits.toByte()) + bytes
    }

    private fun hex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
}
