package pl.nutka.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Podpis prawdziwego wydania yt-dlp 2026.11.23 (pliki w src/test/resources/ytdlp). */
class YtDlpSignatureTest {
    private fun res(name: String) = javaClass.getResourceAsStream("/ytdlp/$name")!!.readBytes()
    private val sums = res("SHA2-256SUMS")
    private val sig = res("SHA2-256SUMS.sig")

    @Test fun embeddedKeyIsYtDlpKey() =
        assertEquals(YtDlpSignature.FINGERPRINT, YtDlpSignature.embeddedKeyFingerprint())

    @Test fun realReleaseVerifies() = assertTrue(YtDlpSignature.verifyDetached(sums, sig))

    @Test fun tamperedSumsRejected() {
        val t = sums.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertFalse(YtDlpSignature.verifyDetached(t, sig))
    }

    @Test fun tamperedSignatureRejected() {
        val t = sig.copyOf().also { it[it.size - 5] = (it[it.size - 5].toInt() xor 1).toByte() }
        assertFalse(YtDlpSignature.verifyDetached(sums, t))
    }

    @Test fun garbageRejected() {
        assertFalse(YtDlpSignature.verifyDetached(sums, ByteArray(0)))
        assertFalse(YtDlpSignature.verifyDetached(sums, ByteArray(600) { 0x89.toByte() }))
    }

    @Test fun sumsLookup() = assertEquals(
        "e8665ed64d6b9172773e812f891fb707a0cb1ee8d9ef4fc1acb00cabee4c5256",
        YtDlpSignature.expectedSha256(String(sums), "yt-dlp"),
    )
}
