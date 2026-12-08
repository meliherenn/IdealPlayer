package com.idealplayer.app.core.connected

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.data.repository.validateConnectedSetupPayload
import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Test

class ConnectedSetupCryptoTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Test
    fun `hkdf sha256 matches RFC 5869 test case 1`() {
        val ikm = hexToBytes("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b")
        val salt = hexToBytes("000102030405060708090a0b0c")
        val info = hexToBytes("f0f1f2f3f4f5f6f7f8f9")
        val expectedPrk = "077709362c2e32df0ddc3f0dc47bba6390b6c73bb50f9c3122ec844ad7c2b3e5"
        val expectedOkm = "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"

        val prk = HkdfSha256.extract(salt = salt, ikm = ikm)
        val okm = HkdfSha256.expand(prk = prk, info = info, length = 42)
        val derived = HkdfSha256.deriveKey(ikm = ikm, salt = salt, info = info, length = 42)

        assertThat(prk.toHex()).isEqualTo(expectedPrk)
        assertThat(okm.toHex()).isEqualTo(expectedOkm)
        assertThat(derived.toHex()).isEqualTo(expectedOkm)
    }

    @Test
    fun `hkdf sha256 matches RFC 5869 test case 3 with empty salt and info`() {
        val ikm = hexToBytes("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b")
        val expectedPrk = "19ef24a32c717b167f33a91d6f648bdf96596776afdb6377ac434c1c293ccb04"
        val expectedOkm = "8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8"

        val prk = HkdfSha256.extract(salt = ByteArray(0), ikm = ikm)
        val okm = HkdfSha256.deriveKey(ikm = ikm, salt = ByteArray(0), info = ByteArray(0), length = 42)

        assertThat(prk.toHex()).isEqualTo(expectedPrk)
        assertThat(okm.toHex()).isEqualTo(expectedOkm)
    }

    @Test
    fun `base64url encode and strict decode round-trips and rejects non-canonical input`() {
        val sample = byteArrayOf(0x00, 0x10, 0x83.toByte(), 0x10, 0x51, 0x87.toByte(), 0xFF.toByte(), 0xFE.toByte())
        val encoded = ConnectedSetupCrypto.base64UrlEncode(sample)

        assertThat(encoded).doesNotContain("=")
        assertThat(encoded).doesNotContain("+")
        assertThat(encoded).doesNotContain("/")
        assertThat(ConnectedSetupCrypto.base64UrlDecodeStrict(encoded)).isEqualTo(sample)

        for (bad in listOf("", "A", "abc=", "ab+c", "ab/c", "ab c", "AB")) {
            // "AB" has non-zero unused trailing bits (000000 000001 -> canonical is "AA")
            val error = runCatching { ConnectedSetupCrypto.base64UrlDecodeStrict(bad) }.exceptionOrNull()
            assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        }
    }

    @Test
    fun `uncompressed P-256 point encoding round-trips and rejects invalid or off-curve points`() {
        val keyPair = ConnectedSetupCrypto.generateP256KeyPair()
        val publicKey = keyPair.public as ECPublicKey
        val encoded = ConnectedSetupCrypto.encodeUncompressedPoint(publicKey)

        assertThat(encoded.size).isEqualTo(65)
        assertThat(encoded[0]).isEqualTo(0x04.toByte())

        val decoded = ConnectedSetupCrypto.decodeUncompressedPoint(encoded)
        assertThat(decoded.w).isEqualTo(publicKey.w)

        // Check bigIntegerToFixed32Bytes with leading zero bytes and MSB=1
        val small = ConnectedSetupCrypto.bigIntegerToFixed32Bytes(BigInteger.valueOf(0x1234))
        assertThat(small.size).isEqualTo(32)
        assertThat(small[0]).isEqualTo(0.toByte())
        assertThat(small[30]).isEqualTo(0x12.toByte())
        assertThat(small[31]).isEqualTo(0x34.toByte())

        val highBit = ConnectedSetupCrypto.bigIntegerToFixed32Bytes(
            BigInteger(1, ByteArray(32) { 0xFF.toByte() })
        )
        assertThat(highBit.size).isEqualTo(32)
        assertThat(highBit[0]).isEqualTo(0xFF.toByte())

        // Off-curve point (0x04 || 0..0)
        val offCurve = ByteArray(65).apply { this[0] = 0x04 }
        assertThat(runCatching { ConnectedSetupCrypto.decodeUncompressedPoint(offCurve) }.isFailure).isTrue()

        // Compressed point prefix (0x02) rejected
        val compressedPrefix = encoded.copyOf().apply { this[0] = 0x02 }
        assertThat(runCatching { ConnectedSetupCrypto.decodeUncompressedPoint(compressedPrefix) }.isFailure).isTrue()

        // Truncated point rejected
        assertThat(runCatching { ConnectedSetupCrypto.decodeUncompressedPoint(encoded.copyOf(64)) }.isFailure).isTrue()
    }

    @Test
    fun `fingerprint produces 6 pairing-alphabet characters deterministically`() {
        val keyPair1 = ConnectedSetupCrypto.generateP256KeyPair()
        val keyPair2 = ConnectedSetupCrypto.generateP256KeyPair()
        val raw1 = ConnectedSetupCrypto.encodeUncompressedPoint(keyPair1.public as ECPublicKey)
        val raw2 = ConnectedSetupCrypto.encodeUncompressedPoint(keyPair2.public as ECPublicKey)

        val fp1a = ConnectedSetupCrypto.computePublicKeyFingerprint(raw1)
        val fp1b = ConnectedSetupCrypto.computePublicKeyFingerprint(raw1)
        val fp2 = ConnectedSetupCrypto.computePublicKeyFingerprint(raw2)

        assertThat(fp1a).hasLength(CONNECTED_PAIRING_FINGERPRINT_LENGTH)
        assertThat(fp1a).isEqualTo(fp1b)
        assertThat(fp1a.all { it in CONNECTED_PAIRING_ALPHABET }).isTrue()
        assertThat(fp2).hasLength(CONNECTED_PAIRING_FINGERPRINT_LENGTH)
        assertThat(fp2).isNotEqualTo(fp1a)
    }

    @Test
    fun `envelope encrypt and decrypt round-trips and rejects tampered ciphertext, IV, AAD, and wrong key`() {
        val tvKeyPair = ConnectedSetupCrypto.generateP256KeyPair()
        val wrongTvKeyPair = ConnectedSetupCrypto.generateP256KeyPair()
        val pairingCode = "A7K9Q2BC"
        val plaintext = """{"version":2,"source":"connected-idealplayer","pairingCode":"A7K9Q2BC"}"""
            .toByteArray(Charsets.UTF_8)

        val envelope = ConnectedSetupCrypto.encryptEnvelope(
            tvPublicKey = tvKeyPair.public as ECPublicKey,
            pairingCode = pairingCode,
            plainJsonBytes = plaintext
        )

        val decrypted = ConnectedSetupCrypto.decryptEnvelope(
            tvPrivateKey = tvKeyPair.private as ECPrivateKey,
            pairingCode = pairingCode,
            envelope = envelope
        )
        assertThat(decrypted).isEqualTo(plaintext)

        // Tampered ciphertext
        val tamperedCt = ConnectedSetupCrypto.base64UrlDecodeStrict(envelope.ciphertext)
        tamperedCt[0] = (tamperedCt[0].toInt() xor 0xFF).toByte()
        assertThat(
            runCatching {
                ConnectedSetupCrypto.decryptEnvelope(
                    tvKeyPair.private as ECPrivateKey,
                    pairingCode,
                    envelope.copy(ciphertext = ConnectedSetupCrypto.base64UrlEncode(tamperedCt))
                )
            }.exceptionOrNull()
        ).isInstanceOf(GeneralSecurityException::class.java)

        // Tampered IV
        val tamperedIv = ConnectedSetupCrypto.base64UrlDecodeStrict(envelope.iv)
        tamperedIv[0] = (tamperedIv[0].toInt() xor 0x01).toByte()
        assertThat(
            runCatching {
                ConnectedSetupCrypto.decryptEnvelope(
                    tvKeyPair.private as ECPrivateKey,
                    pairingCode,
                    envelope.copy(iv = ConnectedSetupCrypto.base64UrlEncode(tamperedIv))
                )
            }.exceptionOrNull()
        ).isInstanceOf(GeneralSecurityException::class.java)

        // Wrong pairing code (mismatches both HKDF salt and AES-GCM AAD)
        assertThat(
            runCatching {
                ConnectedSetupCrypto.decryptEnvelope(
                    tvKeyPair.private as ECPrivateKey,
                    "B7K9Q2BC",
                    envelope
                )
            }.exceptionOrNull()
        ).isInstanceOf(GeneralSecurityException::class.java)

        // Wrong TV private key
        assertThat(
            runCatching {
                ConnectedSetupCrypto.decryptEnvelope(
                    wrongTvKeyPair.private as ECPrivateKey,
                    pairingCode,
                    envelope
                )
            }.exceptionOrNull()
        ).isInstanceOf(GeneralSecurityException::class.java)
    }

    @Test
    fun `bounded gunzip rejects payloads exceeding max decompression limit`() {
        val largeRepetitive = ByteArray(1024 * 128) { 'A'.code.toByte() }
        val compressed = ConnectedSetupCrypto.gzipCompress(largeRepetitive)
        assertThat(compressed.size).isLessThan(1024)

        val error = runCatching {
            ConnectedSetupCrypto.gzipDecompressBounded(compressed, maxBytes = 4096)
        }.exceptionOrNull()
        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `cross-language WebCrypto vector decrypts identically on JVM JCA`() {
        val stream = requireNotNull(
            javaClass.classLoader?.getResourceAsStream("connected_setup_v2_vector.json")
        ) { "Missing connected_setup_v2_vector.json test resource" }
        val vector = json.decodeFromString(
            CrossLanguageVector.serializer(),
            stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        )

        // 1. Verify TV public key decoding and 6-char fingerprint match Node/WebCrypto
        val tvPubRaw = ConnectedSetupCrypto.base64UrlDecodeStrict(vector.tvPublicKey)
        val tvPubKey = ConnectedSetupCrypto.decodeUncompressedPoint(tvPubRaw)
        assertThat(ConnectedSetupCrypto.base64UrlEncode(ConnectedSetupCrypto.encodeUncompressedPoint(tvPubKey)))
            .isEqualTo(vector.tvPublicKey)
        assertThat(ConnectedSetupCrypto.computePublicKeyFingerprint(tvPubRaw))
            .isEqualTo(vector.tvFingerprint)

        // 2. Import TV private key from PKCS#8 and verify ECDH shared secret + HKDF AES key
        val tvPrivateBytes = ConnectedSetupCrypto.base64UrlDecodeStrict(vector.tvPrivateKeyPkcs8)
        val tvPrivateKey = KeyFactory.getInstance("EC")
            .generatePrivate(PKCS8EncodedKeySpec(tvPrivateBytes)) as ECPrivateKey
        val webPubKey = ConnectedSetupCrypto.decodeUncompressedPoint(
            ConnectedSetupCrypto.base64UrlDecodeStrict(vector.webEphemeralPublicKey)
        )

        val sharedSecret = ConnectedSetupCrypto.deriveEcdhSharedSecret(tvPrivateKey, webPubKey)
        assertThat(sharedSecret.toHex()).isEqualTo(vector.sharedSecretHex)

        val aesKey = ConnectedSetupCrypto.deriveAesKey(sharedSecret, vector.pairingCode)
        assertThat(aesKey.toHex()).isEqualTo(vector.aesKeyHex)

        // 3. Full envelope decrypt + gunzip + payload validation
        val decryptedBytes = ConnectedSetupCrypto.decryptEnvelope(
            tvPrivateKey = tvPrivateKey,
            pairingCode = vector.pairingCode,
            envelope = vector.envelope
        )
        val decodedPayload = json.decodeFromString(
            ConnectedSetupPayload.serializer(),
            decryptedBytes.toString(Charsets.UTF_8)
        )
        assertThat(decodedPayload).isEqualTo(vector.expectedPayload)

        val draft = validateConnectedSetupPayload(vector.pairingCode, decodedPayload)
        assertThat(draft.playlist.name).isEqualTo("Salon Synthetic List")
        assertThat(draft.playlist.type).isEqualTo(PlaylistType.XTREAM_CODES)
        assertThat(draft.playlist.serverUrl).isEqualTo("https://portal.example.test:8443")
        assertThat(draft.playlist.username).isEqualTo("synthetic_user")
        assertThat(draft.playlist.password).isEqualTo("synthetic-pass-01")
        assertThat(draft.toConfirmation().sourceHost).isEqualTo("portal.example.test")
    }

    @Serializable
    private data class CrossLanguageVector(
        val pairingCode: String,
        val tvPrivateKeyPkcs8: String,
        val tvPublicKey: String,
        val tvFingerprint: String,
        val webEphemeralPublicKey: String,
        val sharedSecretHex: String,
        val aesKeyHex: String,
        val envelope: ConnectedPairingEnvelope,
        val expectedPayload: ConnectedSetupPayload
    )

    private fun hexToBytes(hex: String): ByteArray {
        require(hex.length % 2 == 0)
        return ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
